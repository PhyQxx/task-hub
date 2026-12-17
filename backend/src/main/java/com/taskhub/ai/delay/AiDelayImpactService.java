package com.taskhub.ai.delay;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AiDelayImpactService {
    static final int MAX_TASKS = 1_000, MAX_EDGES = 5_000;
    static final Set<String> ACTIVE = Set.of("TODO", "PENDING", "IN_PROGRESS", "BLOCKED");
    static final Set<String> TYPES = Set.of("FS", "SS", "FF", "SF");
    private final JdbcTemplate db;

    public AiDelayImpactService(JdbcTemplate db) { this.db = db; }

    public record Source(String taskId, String title, LocalDate originalStart, LocalDate originalEnd,
                         LocalDate projectedStart, LocalDate projectedEnd) {}
    public record Affected(String taskId, String title, LocalDate originalStart, LocalDate originalEnd,
                           LocalDate projectedStart, LocalDate projectedEnd, int delayWorkdays, List<String> viaTaskIds) {}
    public record Milestone(String taskId, String title, LocalDate targetDate, LocalDate projectedDate, int delayWorkdays) {}
    public record Result(String projectId, int delayWorkdays, Source source, List<Affected> affected,
                         List<Milestone> milestones, List<String> warnings) {}

    public record ChangedTask(String taskId, String title, LocalDate scenarioAEnd, LocalDate scenarioBEnd,
                              int extraWorkdays) {}
    public record ChangedMilestone(String taskId, String title, LocalDate targetDate, LocalDate scenarioAProjectedDate,
                                   LocalDate scenarioBProjectedDate, int scenarioADelayWorkdays, int scenarioBDelayWorkdays) {}
    public record Comparison(String projectId, String taskId, Result scenarioA, Result scenarioB,
                             List<ChangedTask> changedTasks, List<ChangedMilestone> changedMilestones, List<String> warnings) {}

    record Snapshot(List<Task> tasks, List<Edge> edges) {}
    record Task(String id, String title, String status, LocalDate start, LocalDate end, boolean milestone, LocalDate target) {}
    record Edge(String predecessor, String successor, String type) {}
    record Window(LocalDate start, LocalDate end) {}

    static final class Rejected extends RuntimeException {
        final int code;
        Rejected(int code, String message) { super(message); this.code = code; }
    }

    @Transactional(readOnly = true)
    public Result preview(String project, String source, int delay, String actor, boolean admin) {
        validateDelay(delay);
        Snapshot snapshot = readSnapshot(project,source,actor,admin,false);
        return simulate(project,source,delay,snapshot.tasks(),snapshot.edges());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Comparison compare(String project, String source, int delayA, int delayB, String actor, boolean admin) {
        validateDelay(delayA);
        validateDelay(delayB);
        if (delayA == delayB) throw new Rejected(400, "方案 A 和方案 B 的延期工作日不能相同");
        Snapshot snapshot = readSnapshot(project,source,actor,admin,false);
        Result a = simulate(project,source,delayA,snapshot.tasks(),snapshot.edges());
        Result b = simulate(project,source,delayB,snapshot.tasks(),snapshot.edges());
        return differences(a,b);
    }

    static void validateDelay(int value) {
        if (value < 1 || value > 30) throw new Rejected(400, "延期工作日必须是 1 到 30 的整数");
    }

    Snapshot readSnapshot(String project, String source, String actor, boolean admin, boolean staffOnly) {
        if (!validId(project) || !validId(source)) throw new Rejected(400, "请选择有效的项目和任务");
        if (!validId(actor)) throw new Rejected(401, "请先登录");
        boolean authorized = Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM projects p WHERE p.project_id=? AND EXISTS (
                SELECT 1 FROM members m WHERE m.member_id=? AND m.is_active=1 AND (
                    (?=1 AND LOWER(TRIM(m.role))='admin') OR EXISTS (
                        SELECT 1 FROM project_members pm WHERE pm.project_id=p.project_id
                        AND pm.member_id=m.member_id AND (pm.role IN ('owner','member') OR (?=0 AND pm.role='viewer'))
                    )
                )))
            """, Boolean.class, project, actor, admin ? 1 : 0, staffOnly ? 1 : 0));
        if (!authorized) throw new Rejected(403, "无权限查看该项目的延期影响");

        List<Task> tasks = db.query("""
            SELECT task_id,title,status,start_date,end_date,is_milestone,milestone_date
            FROM tasks WHERE project_id=? AND task_id IS NOT NULL ORDER BY task_id LIMIT ?
            """, (rs, row) -> new Task(rs.getString(1), Objects.toString(rs.getString(2), "未命名任务"), rs.getString(3),
                rs.getObject(4,LocalDate.class), rs.getObject(5,LocalDate.class), rs.getInt(6) != 0,
                rs.getObject(7,LocalDate.class)), project, MAX_TASKS + 1);
        if (tasks.size() > MAX_TASKS) throw new Rejected(422, "项目任务超过 1000 条，无法完整试算");
        if (tasks.stream().noneMatch(t -> t.id().equals(source))) throw new Rejected(404, "当前项目找不到该任务");
        List<Edge> edges = db.query("""
            SELECT predecessor.task_id,successor.task_id,d.dependency_type
            FROM task_dependencies d
            JOIN tasks predecessor ON predecessor.task_id=d.depends_on AND predecessor.project_id=?
            JOIN tasks successor ON successor.task_id=d.task_id AND successor.project_id=?
            ORDER BY predecessor.task_id,successor.task_id,d.id LIMIT ?
            """, (rs, row) -> new Edge(rs.getString(1), rs.getString(2), rs.getString(3)), project, project, MAX_EDGES + 1);
        if (edges.size() > MAX_EDGES) throw new Rejected(422, "项目依赖超过 5000 条，无法完整试算");
        return new Snapshot(List.copyOf(tasks),List.copyOf(edges));
    }

    private static Comparison differences(Result a, Result b) {
        Map<String,Affected> affectedA = new HashMap<>(), affectedB = new HashMap<>();
        a.affected().forEach(t -> affectedA.put(t.taskId(),t));
        b.affected().forEach(t -> affectedB.put(t.taskId(),t));
        Set<String> taskIds = new TreeSet<>(affectedA.keySet());
        taskIds.addAll(affectedB.keySet());
        List<ChangedTask> changedTasks = new ArrayList<>();
        for (String id : taskIds) {
            Affected taskA = affectedA.get(id), taskB = affectedB.get(id), original = taskA != null ? taskA : taskB;
            LocalDate endA = taskA == null ? original.originalEnd() : taskA.projectedEnd();
            LocalDate endB = taskB == null ? original.originalEnd() : taskB.projectedEnd();
            int extra = (taskB == null ? 0 : taskB.delayWorkdays()) - (taskA == null ? 0 : taskA.delayWorkdays());
            if (!endA.equals(endB)) changedTasks.add(new ChangedTask(id,original.title(),endA,endB,extra));
        }

        Map<String,Milestone> breaches = new TreeMap<>();
        a.milestones().forEach(m -> breaches.put(m.taskId(),m));
        b.milestones().forEach(m -> breaches.put(m.taskId(),m));
        List<ChangedMilestone> changedMilestones = new ArrayList<>();
        for (Milestone m : breaches.values()) {
            LocalDate endA = projectedMilestone(a,affectedA,affectedB,m.taskId());
            LocalDate endB = projectedMilestone(b,affectedB,affectedA,m.taskId());
            if (!endA.equals(endB)) changedMilestones.add(new ChangedMilestone(m.taskId(),m.title(),m.targetDate(),
                    endA,endB,workdaysToReach(m.targetDate(),endA),workdaysToReach(m.targetDate(),endB)));
        }
        Set<String> warnings = new LinkedHashSet<>(a.warnings());
        warnings.addAll(b.warnings());
        return new Comparison(a.projectId(),a.source().taskId(),a,b,List.copyOf(changedTasks),
                List.copyOf(changedMilestones),List.copyOf(warnings));
    }

    private static LocalDate projectedMilestone(Result scenario, Map<String,Affected> current,
                                                Map<String,Affected> other, String id) {
        if (scenario.source().taskId().equals(id)) return scenario.source().projectedEnd();
        Affected affected = current.get(id);
        return affected == null ? other.get(id).originalEnd() : affected.projectedEnd();
    }

    private static boolean validId(String id) { return id != null && !id.isBlank() && id.length() <= 64; }

    static Result simulate(String project, String source, int delay, List<Task> tasks, List<Edge> edges) {
        return simulate(project,source,delay,tasks,edges,null,null);
    }

    static Result simulate(String project, String source, int delay, List<Task> tasks, List<Edge> edges,
                           String overrideId, Window override) {
        Map<String,Task> map = new HashMap<>();
        tasks.forEach(t -> map.put(t.id(),t));
        Task root = map.get(source);
        if (!active(root.status())) throw new Rejected(422, "已完成或状态未知的任务不能作为延期起点");
        if (root.end() == null || (root.start() != null && root.start().isAfter(root.end())))
            throw new Rejected(422, "起点缺少有效的结束日期，无法试算");

        Map<String,List<Edge>> in = new HashMap<>(), out = new HashMap<>();
        for (Edge e : edges) {
            if (!map.containsKey(e.predecessor()) || !map.containsKey(e.successor())) continue;
            in.computeIfAbsent(e.successor(), k -> new ArrayList<>()).add(e);
            out.computeIfAbsent(e.predecessor(), k -> new ArrayList<>()).add(e);
        }
        List<String> order = reachableOrder(source, in, out);
        Map<String,Window> projected = new HashMap<>();
        List<Affected> affected = new ArrayList<>();
        List<Milestone> milestones = new ArrayList<>();
        Set<String> warnings = new LinkedHashSet<>();
        warnings.add("仅试算，不修改排期。工作日为周一至周五，不考虑法定假日、人员容量和跨项目依赖。");
        warnings.add("FS 为前置结束后的下一个工作日；SS、FF、SF 使用对应日期当天。只计算新增影响，不修复已有排期冲突。");
        Window rootWindow = new Window(root.start(), plusWorkdays(root.end(),delay));
        projected.put(source,rootWindow);
        if (root.start()==null) warnings.add("起点缺少开始日期；仍可模拟结束延期，不能据此传播开始日期。");
        if ("BLOCKED".equals(root.status())) warnings.add("起点当前已阻塞；试算仅反映日期变化，不能解除阻塞。");
        recordMilestone(root,rootWindow,milestones,warnings);

        for (String id : order) {
            if (id.equals(source)) continue;
            var target = map.get(id);
            if (id.equals(overrideId)) {
                projected.put(id,override);
                affected.add(new Affected(id,target.title(),target.start(),target.end(),override.start(),override.end(),0,List.of()));
                continue;
            }
            var incoming = in.getOrDefault(id,List.of());
            if (incoming.stream().noneMatch(e -> projected.containsKey(e.predecessor()))) continue;
            if (!active(target.status())) {
                warnings.add("部分依赖通向已完成或状态未知的任务；未移动这些任务，也未沿其日期变化继续传播。");
                continue;
            }
            if (target.start() == null || target.end() == null || target.start().isAfter(target.end())
                    || !workday(target.start()) || !workday(target.end())) {
                warnings.add("部分下游任务缺少有效的工作日起止日期；这些路径未传播，结果可能不完整。");
                continue;
            }
            int baseline = 0, scenario = 0;
            Set<String> via = new TreeSet<>();
            for (Edge e : incoming) {
                boolean changed = projected.containsKey(e.predecessor());
                if (e.type() == null || !TYPES.contains(e.type())) {
                    warnings.add("部分相关依赖类型不支持，相关约束未参与，结果可能不完整。");
                    continue;
                }
                Task pred = map.get(e.predecessor());
                Window before = new Window(pred.start(),pred.end());
                LocalDate original = required(e.type(),before);
                LocalDate changedDue = required(e.type(),projected.getOrDefault(e.predecessor(),before));
                if (original == null || changedDue == null) {
                    warnings.add("部分前置任务缺少依赖所需日期，相关约束未参与，结果可能不完整。");
                    continue;
                }
                LocalDate anchor = e.type().endsWith("S") ? target.start() : target.end();
                int oldShift = workdaysToReach(anchor,original);
                int newShift = workdaysToReach(anchor,changedDue);
                baseline = Math.max(baseline,oldShift);
                if (newShift > scenario) { scenario = newShift; via.clear(); }
                if (changed && newShift == scenario && newShift > oldShift) via.add(e.predecessor());
            }
            int shift = scenario - baseline;
            if (shift <= 0) continue;
            Window next = new Window(plusWorkdays(target.start(),shift),plusWorkdays(target.end(),shift));
            projected.put(id,next);
            affected.add(new Affected(id,target.title(),target.start(),target.end(),next.start(),next.end(),shift,List.copyOf(via)));
            if ("BLOCKED".equals(target.status())) warnings.add("有下游任务当前已阻塞；表中日期为假设结果，不能解除阻塞。");
            recordMilestone(target,next,milestones,warnings);
        }
        warnings.add("仅检查带固定目标日期且受影响的任务型里程碑，不推测独立里程碑。");
        return new Result(project, delay, new Source(source,root.title(),root.start(),root.end(),rootWindow.start(),rootWindow.end()),
                List.copyOf(affected),List.copyOf(milestones),List.copyOf(warnings));
    }

    static boolean active(String status) { return status != null && ACTIVE.contains(status); }

    private static List<String> reachableOrder(String source, Map<String,List<Edge>> in, Map<String,List<Edge>> out) {
        Set<String> reachable = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        reachable.add(source);
        queue.add(source);
        while (!queue.isEmpty()) for (Edge e : out.getOrDefault(queue.remove(),List.of()))
            if (reachable.add(e.successor())) queue.add(e.successor());
        Map<String,Integer> indegree = new HashMap<>();
        PriorityQueue<String> ready = new PriorityQueue<>();
        for (String id : reachable) {
            int degree = (int) in.getOrDefault(id,List.of()).stream().filter(e -> reachable.contains(e.predecessor())).count();
            indegree.put(id,degree);
            if (degree == 0) ready.add(id);
        }
        List<String> order = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            order.add(id);
            for (Edge e : out.getOrDefault(id,List.of()))
                if (indegree.merge(e.successor(),-1,Integer::sum) == 0) ready.add(e.successor());
        }
        if (order.size() != reachable.size()) throw new Rejected(422, "起点下游存在循环依赖，无法可靠试算；请先修复依赖");
        return order;
    }

    static LocalDate required(String type, Window predecessor) {
        if (type.charAt(0)=='S') return predecessor.start();
        return predecessor.end()==null || "FF".equals(type) ? predecessor.end() : plusWorkdays(predecessor.end(),1);
    }

    private static void recordMilestone(Task task,Window next,List<Milestone> result,Set<String> warnings) {
        if (!task.milestone()) return;
        if (task.target()==null) {
            warnings.add("部分受影响的任务型里程碑没有固定目标日期，无法判断是否超期。");
        } else if (next.end().isAfter(task.target())) {
            result.add(new Milestone(task.id(),task.title(),task.target(),next.end(),workdaysToReach(task.target(),next.end())));
            if (task.end().isAfter(task.target())) warnings.add("有里程碑在试算前已超期；里程碑延期天数按固定目标计算。");
        }
    }

    static boolean workday(LocalDate date) { return date.getDayOfWeek().getValue() <= 5; }

    static LocalDate plusWorkdays(LocalDate from, int businessDays) {
        if (businessDays == 0) return from;
        LocalDate result = from;
        while (!workday(result)) result = result.minusDays(1);
        result = result.plusWeeks(businessDays / 5);
        for (int i = 0; i < businessDays % 5; i++) {
            do { result = result.plusDays(1); } while (!workday(result));
        }
        return result;
    }

    private static int workdaysToReach(LocalDate from, LocalDate to) {
        if (!to.isAfter(from)) return 0;
        long days = ChronoUnit.DAYS.between(from,to);
        int result = Math.toIntExact(days / 7 * 5);
        for (int i = 1; i <= days % 7; i++) if (workday(from.plusDays(i))) result++;
        // A non-working required date cannot be reached by moving a working-day anchor to that weekend.
        return result + (workday(to) ? 0 : 1);
    }
}
