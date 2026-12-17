package com.taskhub.ai.worklog;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.service.ProjectPermissionService;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/ai/work-logs")
public class WorkLogDraftController {
    private final ProjectPermissionService permissions;
    private final WorkLogDraftMapper mapper;
    private final boolean enabled;
    private final ObjectProvider<WorkLogDraftFormatter> formatter;
    private final Set<String> modelProjects;

    public WorkLogDraftController(ProjectPermissionService permissions, WorkLogDraftMapper mapper,
            @Value("${taskhub.ai.worklog-enabled:${TASKHUB_AI_WORKLOG_ENABLED:false}}") boolean enabled,
            ObjectProvider<WorkLogDraftFormatter> formatter,
            @Value("${taskhub.ai.worklog-model-projects:${TASKHUB_AI_WORKLOG_MODEL_PROJECTS:}}") String modelProjects) {
        this.permissions = permissions;
        this.mapper = mapper;
        this.enabled = enabled;
        this.formatter = formatter;
        this.modelProjects = Arrays.stream(modelProjects.split(",")).map(String::trim)
                .filter(WorkLogDraftController::validId).collect(Collectors.toUnmodifiableSet());
    }

    @PostMapping("/draft")
    public ApiResponse<Draft> draft(@RequestBody DraftRequest body, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(401, "请先登录");
        if (!enabled) return ApiResponse.error(503, "日志草稿功能未启用");
        if (body == null || !validId(body.projectId()) || (body.taskId() != null && !validId(body.taskId()))
                || body.logDate() == null || !body.logDate().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            return ApiResponse.error(400, "项目、任务或日志日期不正确");
        LocalDate date;
        try { date = LocalDate.parse(body.logDate()); }
        catch (DateTimeParseException invalid) { return ApiResponse.error(400, "日志日期不正确"); }
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!permissions.canEdit(body.projectId(), user.memberId(), admin))
            return ApiResponse.error(403, "无权为该项目生成日志草稿");
        if (body.taskId() != null && mapper.countTask(body.projectId(), body.taskId()) != 1)
            return ApiResponse.error(404, "该项目中未找到任务");
        var logs = mapper.logs(body.projectId(), body.taskId(), user.memberId(), date);
        var history = mapper.history(body.projectId(), body.taskId(), user.memberId(), date.atStartOfDay(), date.plusDays(1).atStartOfDay());
        Draft rules = render(logs, history);
        // The formatter only receives bounded history labels, never account/task IDs,
        // raw comments or user-entered log text. Preserve existing authored facts.
        if (modelProjects.contains(body.projectId()) && !"no_data".equals(rules.mode()) && !history.isEmpty()
                && logs.stream().noneMatch(log -> !clean(log.todayDone()).isEmpty())) {
            try {
                var optionalFormatter = formatter.getIfUnique();
                if (optionalFormatter != null) {
                    List<String> evidence = rules.sources().stream()
                            .filter(source -> "task_history".equals(source.kind()))
                            .map(Source::label).limit(20).toList();
                    if (!evidence.isEmpty()) {
                        String result = optionalFormatter.formatToday(date, evidence).orElse("");
                        if (!result.isBlank() && result.length() <= 1500)
                            return ApiResponse.success(new Draft("model", result.strip(),
                                    rules.tomorrowPlan(), rules.blockedReason(), rules.sources()));
                    }
                }
            } catch (RuntimeException unavailable) {
                // The deterministic draft remains usable; never log evidence or provider payload.
            }
        }
        return ApiResponse.success(rules);
    }

    static Draft render(List<WorkLogDraftMapper.LogFact> logs, List<WorkLogDraftMapper.HistoryFact> history) {
        var done = new LinkedHashSet<String>();
        var plan = new LinkedHashSet<String>();
        var blocked = new LinkedHashSet<String>();
        var sources = new LinkedHashSet<Source>();
        for (var log : logs) {
            String title = clean(log.title());
            boolean used = add(done, log.todayDone()) | add(plan, log.tomorrowPlan()) | add(blocked, log.blockedReason());
            if (used) sources.add(new Source("work_log", "本人日志：" + title, log.taskId()));
        }
        for (var event : history) {
            String action = switch (event.action()) {
                case "create" -> "创建任务";
                case "update" -> "更新任务";
                case "status_change" -> "修改任务状态";
                default -> "";
            };
            if (!action.isEmpty() && !clean(event.title()).isEmpty() && done.size() < 20) {
                done.add(action + "「" + clean(event.title()) + "」");
                sources.add(new Source("task_history", action + "：" + clean(event.title()), event.taskId()));
            }
        }
        return new Draft(sources.isEmpty() ? "no_data" : "rules", join(done), join(plan), join(blocked), List.copyOf(sources));
    }

    private static boolean validId(String value) { return value != null && value.matches("[A-Za-z0-9_-]{1,64}"); }
    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cc}\\p{Cf}]+", " ").strip();
    }
    private static boolean add(Set<String> result, String value) {
        String text = clean(value);
        return !text.isEmpty() && result.add(text);
    }
    private static String join(Set<String> values) {
        return values.stream().collect(StringBuilder::new, (out, value) -> {
            if (out.length() + value.length() + 3 <= 1500) {
                if (!out.isEmpty()) out.append('\n');
                out.append("• ").append(value);
            }
        }, StringBuilder::append).toString();
    }

    public record DraftRequest(String projectId, String taskId, String logDate) {}
    public record Draft(String mode, String todayDone, String tomorrowPlan, String blockedReason, List<Source> sources) {}
    public record Source(String kind, String label, String taskId) {}
}
