package com.taskhub.ai.risk;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.entity.*;
import com.taskhub.mapper.*;
import com.taskhub.service.ProjectPermissionService;
import com.taskhub.vo.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/ai/projects")
public class ProjectRiskController {
    private final ProjectMapper projects;
    private final ProjectPermissionService permissions;
    private final TaskMapper tasks;
    private final TaskDependencyMapper dependencies;
    private final ProjectMemberMapper memberships;
    private final MemberMapper members;

    @Value("${taskhub.ai.risk-enabled:${TASKHUB_AI_RISK_ENABLED:false}}")
    private boolean enabled;

    @GetMapping("/{projectId}/risk-scan")
    @Transactional(readOnly = true)
    public ApiResponse<Result> scan(@PathVariable String projectId, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(403, "无权限查看项目风险");
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        String role = admin ? "owner" : permissions.getRole(projectId, user.memberId());
        if (role == null || !Set.of("owner", "member", "viewer").contains(role))
            return ApiResponse.error(403, "无权限查看项目风险");
        if (!enabled) return ApiResponse.error(503, "项目风险扫描未开启");
        if (!projects.exists(Wrappers.<Project>lambdaQuery().eq(Project::getProjectId, projectId)))
            return ApiResponse.error(404, "项目不存在");

        List<Task> projectTasks = tasks.selectList(Wrappers.<Task>lambdaQuery()
            .eq(Task::getProjectId, projectId).orderByAsc(Task::getTaskId).last("LIMIT 1001"));
        if (projectTasks.size() > 1000) return ApiResponse.error(400, "项目超过风险扫描上限（1000 项任务）");
        Set<String> taskIds = new HashSet<>();
        Set<String> assignees = new HashSet<>();
        for (Task task : projectTasks) {
            if (task.getTaskId() != null) taskIds.add(task.getTaskId());
            if (task.getAssigneeId() != null) assignees.add(task.getAssigneeId());
        }
        List<TaskDependency> edges = taskIds.isEmpty() ? List.of() : dependencies.selectList(
            Wrappers.<TaskDependency>lambdaQuery().in(TaskDependency::getTaskId, taskIds)
                .in(TaskDependency::getDependsOn, taskIds).last("LIMIT 5001"));
        if (edges.size() > 5000) return ApiResponse.error(400, "项目超过风险扫描上限（5000 条依赖）");

        Map<String, Member> eligible = new TreeMap<>();
        if (!assignees.isEmpty()) {
            Set<String> memberIds = new HashSet<>(memberships.selectList(Wrappers.<ProjectMember>lambdaQuery()
                .eq(ProjectMember::getProjectId, projectId).in(ProjectMember::getMemberId, assignees))
                .stream().map(ProjectMember::getMemberId).toList());
            if (!memberIds.isEmpty()) members.selectList(Wrappers.<Member>lambdaQuery()
                .select(Member::getMemberId, Member::getNickname, Member::getWeeklyCapacity)
                .eq(Member::getIsActive, 1).in(Member::getMemberId, memberIds))
                .forEach(m -> eligible.put(m.getMemberId(), m));
        }
        var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        return ApiResponse.success(new Result(projectId, today, analyze(projectTasks, edges, eligible, today)));
    }

    record Result(String projectId, LocalDate asOf, List<Risk> items) {}
    record Risk(String kind, String level, String title, String detail, String taskId,
                String memberName, List<String> affectedTaskIds) {}

    static List<Risk> analyze(List<Task> tasks, List<TaskDependency> edges, Map<String, Member> members, LocalDate today) {
        List<Risk> risks = new ArrayList<>();
        Map<String, Task> byId = new TreeMap<>();
        tasks.forEach(t -> { if (t.getTaskId() != null) byId.put(t.getTaskId(), t); });
        Map<String, Set<String>> downstream = new HashMap<>();
        for (var edge : edges) {
            if (edge.getTaskId() != null && edge.getDependsOn() != null && byId.containsKey(edge.getDependsOn())
                && byId.containsKey(edge.getTaskId()))
                downstream.computeIfAbsent(edge.getDependsOn(), ignored -> new TreeSet<>()).add(edge.getTaskId());
        }
        for (Task task : byId.values()) {
            if (!active(task)) continue;
            boolean overdue = task.getEndDate() != null && task.getEndDate().isBefore(today);
            if (!overdue && !"BLOCKED".equals(task.getStatus())) continue;
            String id = task.getTaskId();
            if (overdue) risks.add(new Risk("OVERDUE", "HIGH", "任务已逾期",
                label(task) + "截止日期为 " + task.getEndDate(), id, null, List.of()));
            Set<String> seen = new HashSet<>();
            seen.add(id);
            Queue<String> pending = new ArrayDeque<>();
            pending.add(id);
            List<String> affected = new ArrayList<>();
            while (!pending.isEmpty()) for (String next : downstream.getOrDefault(pending.remove(), Set.of())) {
                if (seen.add(next) && active(byId.get(next))) {
                    pending.add(next);
                    affected.add(next);
                }
            }
            if (!affected.isEmpty()) risks.add(new Risk("BLOCKED_DEPENDENCY", "HIGH", "前置任务延误影响",
                label(task) + "存在 " + affected.size() + " 项未完成的下游依赖；不是关键路径计算。",
                id, null, List.copyOf(affected.subList(0, Math.min(affected.size(), 30)))));
        }

        // Current and next ISO-style work week; partial current week uses remaining days only.
        LocalDate monday = today.with(DayOfWeek.MONDAY);
        for (int week = 0; week < 2; week++) {
            LocalDate start = week == 0 ? today : monday.plusWeeks(1);
            LocalDate end = monday.plusWeeks(week).plusDays(4);
            long workDays = weekdays(start, end);
            if (workDays == 0) continue;
            Map<String, Double> load = new HashMap<>();
            for (Task task : byId.values()) {
                String assignee = task.getAssigneeId();
                LocalDate begin = task.getStartDate(), due = task.getEndDate();
                Float hours = task.getEstimatedHours();
                if (!active(task) || assignee == null || !members.containsKey(assignee) || hours == null
                    || !Float.isFinite(hours) || hours <= 0 || begin == null || due == null
                    || begin.isAfter(end) || due.isBefore(start)) continue;
                long totalDays = weekdays(begin, due);
                long overlap = weekdays(begin.isBefore(start) ? start : begin, due.isAfter(end) ? end : due);
                if (totalDays > 0 && overlap > 0) load.merge(assignee, (double) hours * overlap / totalDays, Double::sum);
            }
            for (var member : members.entrySet()) {
                Float cap = member.getValue().getWeeklyCapacity();
                if (cap == null || !Float.isFinite(cap) || cap <= 0) continue;
                double ratio = load.getOrDefault(member.getKey(), 0d) / (cap * workDays / 5d);
                if (ratio >= 0.90) risks.add(new Risk("CAPACITY", ratio > 1 ? "HIGH" : "MEDIUM", "项目内排期接近容量",
                    start + " 至 " + end + " 的预计负载为 " + Math.round(ratio * 100)
                        + "%（仅本项目，周一至周五等比分摊，未计节假日）。",
                    null, member.getValue().getNickname(), List.of()));
            }
        }
        risks.sort(Comparator.comparing(Risk::level).thenComparing(Risk::kind));
        return List.copyOf(risks.subList(0, Math.min(100, risks.size())));
    }

    private static boolean active(Task task) {
        return task != null && task.getStatus() != null && Set.of("TODO", "PENDING", "IN_PROGRESS", "BLOCKED")
            .contains(task.getStatus());
    }

    private static String label(Task task) {
        return task.getTitle() == null || task.getTitle().isBlank() ? "该任务" : "「" + task.getTitle() + "」";
    }

    static long weekdays(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) return 0;
        long days = end.toEpochDay() - start.toEpochDay() + 1;
        long result = days / 7 * 5;
        for (int i = 0; i < days % 7; i++) if ((start.getDayOfWeek().getValue() - 1 + i) % 7 < 5) result++;
        return result;
    }
}
