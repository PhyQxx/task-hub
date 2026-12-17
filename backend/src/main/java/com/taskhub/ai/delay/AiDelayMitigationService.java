package com.taskhub.ai.delay;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.taskhub.ai.delay.AiDelayImpactService.*;

@Service
public class AiDelayMitigationService {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final int HORIZON = 84, MAX_MEMBERS = 200;
    private static final double EPS = 0.0000001;
    private final JdbcTemplate db;
    private final AiDelayImpactService delay;

    public AiDelayMitigationService(JdbcTemplate db,AiDelayImpactService delay) {
        this.db = db;
        this.delay = delay;
    }

    public record CandidateTask(String taskId, String title, String assigneeId, String assigneeName, Double remainingHours) {}
    public record Member(String memberId, String name, Double weeklyCapacity) {}
    public record Options(String projectId, String taskId, List<CandidateTask> tasks, List<Member> members, List<String> warnings) {}
    public record MilestoneComparison(String taskId, String title, LocalDate targetDate, LocalDate baselineDate, LocalDate mitigatedDate) {}
    public record Load(String memberId, String name, Double weeklyCapacity, Double baselineHours, Double mitigatedHours) {}
    public record Preview(String projectId,String taskId,String targetTaskId,String taskTitle,String originalAssigneeName,
                          String newAssigneeName,Double remainingHours,LocalDate baselineEnd,LocalDate mitigatedEnd,
                          List<MilestoneComparison> milestones,List<Load> loads,List<String> warnings,boolean conclusive,
                          LocalDate windowStart,LocalDate windowEnd) {}

    private record Work(String id,String member,Double estimate,Double actual,Integer progress) {
        Double remaining() {
            if (estimate==null || actual==null || estimate<0 || actual<0) return null;
            return Math.max(0,estimate-actual);
        }
    }
    private record Context(Snapshot graph,Map<String,Task> tasks,Map<String,Work> work,Map<String,Member> members,
                           Result plain,Map<String,Window> plainDates,Set<String> milestoneChain,List<CandidateTask> options) {}
    private record Allocation(Window dates,Map<LocalDate,Double> occupied) {}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Options options(String project,String source,int days,String actor,boolean admin) {
        Context c=context(project,source,days,actor,admin);
        var warnings=new ArrayList<>(c.plain().warnings().stream().filter(w->!w.startsWith("仅试算，不修改排期。")).toList());
        warnings.add("只列出本项目中尚未开始、已分派且位于超期里程碑依赖链上的受影响任务；不自动推荐或调整负责人。");
        if(c.options().isEmpty()) warnings.add("当前没有满足条件的可试算任务。");
        return new Options(project,source,c.options(),List.copyOf(c.members().values()),List.copyOf(warnings));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preview preview(String project,String source,int days,String targetId,String nextId,String actor,boolean admin) {
        Context c=context(project,source,days,actor,admin);
        CandidateTask target=c.options().stream().filter(t->t.taskId().equals(targetId)).findFirst()
                .orElseThrow(()->new Rejected(422,"当前任务不符合本项目的延期应对条件"));
        Member original=c.members().get(target.assigneeId()), next=nextId==null?null:c.members().get(nextId);
        if (original==null || next==null || next.memberId().equals(original.memberId()))
            throw new Rejected(422,"请选择与当前负责人不同的本项目有效成员");
        LocalDate start=LocalDate.now(SHANGHAI), end=start.plusDays(HORIZON-1);
        var warnings=new ArrayList<>(c.plain().warnings().stream().filter(w->!w.startsWith("仅试算，不修改排期。")).toList());
        warnings.add("仅试算，不修改排期。两案从同一依赖允许日期起估算，按周容量除以五分配每日容量；只计本项目。其他任务剩余工时均摊到其余工作日，不含节假日、技能与外部工作。");
        warnings.add("未登记工时的零时长里程碑视为日期标记，不占容量。");
        warnings.add("窗口是北京时间今天起连续 84 个自然日，结果是容量条件下的推演，不是承诺日期。");
        try {
            if (target.remainingHours()==null || target.remainingHours()<=EPS
                    || original.weeklyCapacity()==null || next.weeklyCapacity()==null)
                throw new Inconclusive("缺少有效的剩余工时或负责人周容量，不能得出结论。");
            Task task=c.tasks().get(targetId);
            LocalDate earliest=task.start().isAfter(start)?task.start():start;
            LocalDate finishFloor=earliest;
            for(Edge e:c.graph().edges()) if(e.successor().equals(targetId)) {
                LocalDate required=e.type()!=null && TYPES.contains(e.type())?required(e.type(),c.plainDates().get(e.predecessor())):null;
                if(required==null) throw new Inconclusive("所选任务的前置依赖缺少可核实日期或类型。");
                if(e.type().endsWith("S") && required.isAfter(earliest)) earliest=required;
                if(e.type().endsWith("F") && required.isAfter(finishFloor)) finishFloor=required;
            }
            List<Member> people=List.of(original,next);
            Map<String,Map<LocalDate,Double>> initial=reservations(c,c.plainDates(),people,targetId,start,end);
            Allocation a=allocate(earliest,finishFloor,end,target.remainingHours(),original,initial.get(original.memberId()));
            Allocation b=allocate(earliest,finishFloor,end,target.remainingHours(),next,initial.get(next.memberId()));
            Result runA=simulate(project,source,days,c.graph().tasks(),c.graph().edges(),targetId,a.dates());
            Result runB=simulate(project,source,days,c.graph().tasks(),c.graph().edges(),targetId,b.dates());
            Map<String,Window> datesA=windows(c.tasks(),runA),datesB=windows(c.tasks(),runB);
            verifyDependencies(c,source,targetId,datesA,datesB);
            var loadA=reservations(c,datesA,people,targetId,start,end);
            var loadB=reservations(c,datesB,people,targetId,start,end);
            verifyCapacity(a,original,loadA.get(original.memberId()));
            verifyCapacity(b,next,loadB.get(next.memberId()));
            List<Load> loads=people.stream().map(p->new Load(p.memberId(),p.name(),p.weeklyCapacity(),
                    sum(loadA.get(p.memberId()))+(p==original?target.remainingHours():0),
                    sum(loadB.get(p.memberId()))+(p==next?target.remainingHours():0))).toList();
            Set<String> downstream=descendants(c.graph(),targetId);
            List<MilestoneComparison> milestones=c.plain().milestones().stream()
                    .filter(m->c.milestoneChain().contains(m.taskId()) && downstream.contains(m.taskId()))
                    .map(m->new MilestoneComparison(m.taskId(),m.title(),m.targetDate(),datesA.get(m.taskId()).end(),datesB.get(m.taskId()).end()))
                    .toList();
            if(milestones.stream().anyMatch(m->m.baselineDate().isAfter(end)||m.mitigatedDate().isAfter(end)))
                throw new Inconclusive("受影响里程碑超出比较窗口，无法可靠比较。");
            return new Preview(project,source,targetId,target.title(),original.name(),next.name(),target.remainingHours(),
                    a.dates().end(),b.dates().end(),milestones,loads,List.copyOf(warnings),true,start,end);
        } catch (Inconclusive e) {
            warnings.add(e.getMessage());
            return new Preview(project,source,targetId,target.title(),original.name(),next.name(),target.remainingHours(),
                    null,null,List.of(),List.of(),List.copyOf(warnings),false,start,end);
        }
    }

    private Context context(String project,String source,int days,String actor,boolean admin) {
        validateDelay(days);
        Snapshot graph=delay.readSnapshot(project,source,actor,admin,true);
        Result plain=simulate(project,source,days,graph.tasks(),graph.edges());
        Map<String,Task> tasks=new HashMap<>();
        graph.tasks().forEach(t->tasks.put(t.id(),t));
        Map<String,Work> work=new HashMap<>();
        db.query("""
            SELECT task_id,assignee_id,estimated_hours,actual_hours,progress FROM tasks
            WHERE project_id=? AND task_id IS NOT NULL ORDER BY task_id LIMIT ?
            """,(rs,i)->new Work(rs.getString(1),rs.getString(2),number(rs.getObject(3)),number(rs.getObject(4)),
                    rs.getObject(5,Integer.class)),project,MAX_TASKS+1).forEach(w->work.put(w.id(),w));
        List<Member> eligible=db.query("""
            SELECT m.member_id,m.nickname,m.weekly_capacity FROM members m
            WHERE m.is_active=1 AND EXISTS (
                SELECT 1 FROM project_members pm WHERE pm.project_id=? AND pm.member_id=m.member_id AND pm.role IN ('owner','member')
            ) ORDER BY m.member_id LIMIT ?
            """,(rs,i)->new Member(rs.getString(1),Objects.toString(rs.getString(2),"未命名成员"),positive(rs.getObject(3))),
                project,MAX_MEMBERS+1);
        if(eligible.size()>MAX_MEMBERS) throw new Rejected(422,"项目成员超过 200，无法完整试算");
        Map<String,Member> members=new LinkedHashMap<>();
        eligible.forEach(m->members.put(m.memberId(),m));
        Map<String,Window> dates=windows(tasks,plain);
        Set<String> chain=ancestors(graph,tasks,source,plain.milestones().stream().map(Milestone::taskId).toList());
        var candidates=new ArrayList<CandidateTask>();
        for (Affected a:plain.affected()) {
            Task t=tasks.get(a.taskId()); Work w=work.get(a.taskId());
            if (t.milestone() || !chain.contains(t.id()) || !("TODO".equals(t.status())||"PENDING".equals(t.status()))
                    || w==null || w.progress()!=null && w.progress()!=0 || w.actual()!=null && w.actual()!=0) continue;
            Member assignee=members.get(w.member());
            if(assignee!=null) candidates.add(new CandidateTask(t.id(),t.title(),assignee.memberId(),assignee.name(),w.remaining()));
        }
        return new Context(graph,tasks,work,members,plain,dates,chain,List.copyOf(candidates));
    }

    private static Set<String> ancestors(Snapshot graph,Map<String,Task> tasks,String source,List<String> ends) {
        Map<String,List<Edge>> incoming=new HashMap<>();
        graph.edges().forEach(e->incoming.computeIfAbsent(e.successor(),x->new ArrayList<>()).add(e));
        Set<String> seen=new HashSet<>(ends);
        Deque<String> queue=new ArrayDeque<>(ends);
        while(!queue.isEmpty()) {
            String id=queue.remove();
            if(id.equals(source)) continue;
            for(Edge e:incoming.getOrDefault(id,List.of())) {
                Task t=tasks.get(e.predecessor());
                if(t!=null && active(t.status()) && e.type()!=null && TYPES.contains(e.type()) && seen.add(t.id())) queue.add(t.id());
            }
        }
        return seen;
    }

    private static Set<String> descendants(Snapshot graph,String start) {
        Map<String,List<String>> outgoing=new HashMap<>();
        graph.edges().forEach(e->outgoing.computeIfAbsent(e.predecessor(),x->new ArrayList<>()).add(e.successor()));
        Set<String> seen=new HashSet<>();
        Deque<String> queue=new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while(!queue.isEmpty()) for(String next:outgoing.getOrDefault(queue.remove(),List.of())) if(seen.add(next)) queue.add(next);
        return seen;
    }

    private static Map<String,Window> windows(Map<String,Task> tasks,Result result) {
        Map<String,Window> dates=new HashMap<>();
        tasks.forEach((id,t)->dates.put(id,new Window(t.start(),t.end())));
        dates.put(result.source().taskId(),new Window(result.source().projectedStart(),result.source().projectedEnd()));
        result.affected().forEach(t->dates.put(t.taskId(),new Window(t.projectedStart(),t.projectedEnd())));
        return dates;
    }

    private static Map<String,Map<LocalDate,Double>> reservations(Context c,Map<String,Window> dates,List<Member> members,
                                                                  String targetId,LocalDate from,LocalDate to) {
        Map<String,Map<LocalDate,Double>> output=new LinkedHashMap<>();
        members.forEach(m->output.put(m.memberId(),new HashMap<>()));
        for(Work w:c.work().values()) {
            Map<LocalDate,Double> reserved=output.get(w.member());
            if(reserved==null || w.id().equals(targetId)) continue;
            Task t=c.tasks().get(w.id());
            if(t==null || "DONE".equals(t.status())) continue;
            if(!active(t.status())) throw new Inconclusive("有人存在状态未知的本项目任务，无法核实负载。");
            Window d=dates.get(w.id());
            if(t.milestone() && t.start()!=null && t.start().equals(t.end())
                    && (w.estimate()==null || w.estimate()==0) && (w.actual()==null || w.actual()==0)) continue;
            Double hours=w.remaining();
            if(hours!=null && hours<=EPS) continue;
            if(d==null || d.start()==null || d.end()==null || d.end().isBefore(d.start()) || d.end().isBefore(from))
                throw new Inconclusive("有人存在无有效排期或已超期未完成的本项目任务，无法核实负载。");
            if(d.start().isAfter(to)) continue;
            if(hours==null) throw new Inconclusive("窗口内其他本项目任务缺少有效剩余工时，无法核实负载。");
            LocalDate first=d.start().isBefore(from)?from:d.start();
            long span=ChronoUnit.DAYS.between(first,d.end())+1;
            if(span>366) throw new Inconclusive("有相关任务的排期超出可核实范围。");
            long workdays=span/7*5;
            for(int i=0;i<span%7;i++) if(workday(first.plusDays(i))) workdays++;
            if(workdays==0) throw new Inconclusive("有相关任务的排期未包含工作日。");
            double daily=hours/workdays;
            for(LocalDate day=first; !day.isAfter(d.end())&&!day.isAfter(to); day=day.plusDays(1))
                if(workday(day)) reserved.merge(day,daily,Double::sum);
        }
        return output;
    }

    private static Allocation allocate(LocalDate earliest,LocalDate floor,LocalDate horizon,double effort,Member p,Map<LocalDate,Double> load) {
        double left=effort, cap=p.weeklyCapacity()/5;
        LocalDate begin=null,finish=null;
        Map<LocalDate,Double> occupied=new LinkedHashMap<>();
        for(LocalDate day=earliest;!day.isAfter(horizon);day=day.plusDays(1)) {
            if(!workday(day)) continue;
            if(left<=EPS) {
                if(!day.isBefore(floor)) { finish=day;break; }
                continue;
            }
            double spend=Math.min(left,Math.max(0,cap-load.getOrDefault(day,0d)));
            if(spend<=EPS) continue;
            if(begin==null) begin=day;
            occupied.put(day,spend);
            left-=spend;
            if(left<=EPS && !day.isBefore(floor)) {finish=day;break;}
        }
        if(begin==null || finish==null) throw new Inconclusive("至少一位负责人的可核实容量不足，或完工超出比较窗口。");
        return new Allocation(new Window(begin,finish),Map.copyOf(occupied));
    }

    private static void verifyCapacity(Allocation slot,Member person,Map<LocalDate,Double> others) {
        double cap=person.weeklyCapacity()/5;
        if(slot.occupied().entrySet().stream().anyMatch(e->e.getValue()+others.getOrDefault(e.getKey(),0d)>cap+EPS))
            throw new Inconclusive("下游日期变化导致负责人预计负载重叠，无法确认该比较。");
    }

    private static void verifyDependencies(Context c,String source,String target,Map<String,Window> a,Map<String,Window> b) {
        Set<String> local=descendants(c.graph(),target);
        local.retainAll(c.milestoneChain());
        var upstream=ancestors(c.graph(),c.tasks(),source,List.of(target));
        upstream.retainAll(descendants(c.graph(),source));
        local.addAll(upstream);
        for(Edge e:c.graph().edges()) {
            if(e.successor().equals(source) || !local.contains(e.successor())) continue;
            if(e.type()==null || !TYPES.contains(e.type()) || !legal(e,a) || !legal(e,b))
                throw new Inconclusive("到里程碑的相关路径含缺失、未知或仍不满足的依赖，不能断定影响。");
        }
    }

    private static boolean legal(Edge e,Map<String,Window> dates) {
        LocalDate limit=required(e.type(),dates.get(e.predecessor()));
        Window target=dates.get(e.successor());
        LocalDate anchor=e.type().endsWith("S")?target.start():target.end();
        return limit!=null && anchor!=null && !anchor.isBefore(limit);
    }

    private static double sum(Map<LocalDate,Double> values) { return values.values().stream().mapToDouble(Double::doubleValue).sum(); }
    private static Double number(Object value) {
        return value instanceof Number n && Double.isFinite(n.doubleValue())?n.doubleValue():null;
    }
    private static Double positive(Object value) {Double n=number(value);return n!=null&&n>0?n:null;}
    private static final class Inconclusive extends RuntimeException { Inconclusive(String message) {super(message);} }
}
