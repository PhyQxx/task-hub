package com.taskhub.ai;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AiCapabilityController {
    private final boolean workLogDraft;
    private final boolean projectRisk;
    private final boolean decompose;
    private final boolean schedule;
    private final boolean copilot;
    private final boolean taskUpdate;
    private final boolean weeklyReport;
    private final boolean delayImpact;
    private final boolean delayMitigation;

    public AiCapabilityController(
            @Value("${taskhub.ai.worklog-enabled:${TASKHUB_AI_WORKLOG_ENABLED:false}}") boolean workLogDraft,
            @Value("${taskhub.ai.risk-enabled:${TASKHUB_AI_RISK_ENABLED:false}}") boolean projectRisk,
            @Value("${taskhub.ai.decompose-enabled:${TASKHUB_AI_DECOMPOSE_ENABLED:false}}") boolean decompose,
            @Value("${taskhub.ai.schedule-enabled:${TASKHUB_AI_SCHEDULE_ENABLED:false}}") boolean schedule,
            @Value("${taskhub.ai.copilot-enabled:${TASKHUB_AI_COPILOT_ENABLED:false}}") boolean copilot,
            @Value("${taskhub.ai.task-update-enabled:${TASKHUB_AI_TASK_UPDATE_ENABLED:false}}") boolean taskUpdate,
            @Value("${taskhub.ai.weekly-report-enabled:${TASKHUB_AI_WEEKLY_REPORT_ENABLED:false}}") boolean weeklyReport,
            @Value("${taskhub.ai.delay-impact-enabled:${TASKHUB_AI_DELAY_IMPACT_ENABLED:false}}") boolean delayImpact,
            @Value("${taskhub.ai.delay-mitigation-enabled:${TASKHUB_AI_DELAY_MITIGATION_ENABLED:false}}") boolean delayMitigation) {
        this.workLogDraft = workLogDraft;
        this.projectRisk = projectRisk;
        this.decompose = decompose;
        this.schedule = schedule;
        this.copilot = copilot;
        this.taskUpdate = taskUpdate;
        this.weeklyReport = weeklyReport;
        this.delayImpact = delayImpact;
        this.delayMitigation = delayImpact && delayMitigation;
    }

    @GetMapping("/capabilities")
    public ApiResponse<Capabilities> capabilities(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof LoginUser)) {
            return ApiResponse.error(401, "请先登录");
        }
        return ApiResponse.success(new Capabilities(workLogDraft, projectRisk, decompose, schedule, copilot, taskUpdate, weeklyReport, delayImpact, delayImpact, delayMitigation));
    }

    public record Capabilities(boolean workLogDraft, boolean projectRisk, boolean decompose, boolean schedule, boolean copilot, boolean taskUpdate,
                               boolean weeklyReport, boolean delayImpact, boolean delayCompare, boolean delayMitigation) {}
}
