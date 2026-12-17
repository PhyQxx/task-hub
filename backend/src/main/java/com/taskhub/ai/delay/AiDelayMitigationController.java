package com.taskhub.ai.delay;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai/delay-impact/mitigation")
public class AiDelayMitigationController {
    private final AiDelayMitigationService service;
    private final boolean enabled;

    public AiDelayMitigationController(AiDelayMitigationService service,
        @Value("${taskhub.ai.delay-impact-enabled:${TASKHUB_AI_DELAY_IMPACT_ENABLED:false}}") boolean delay,
        @Value("${taskhub.ai.delay-mitigation-enabled:${TASKHUB_AI_DELAY_MITIGATION_ENABLED:false}}") boolean mitigation) {
        this.service = service;
        this.enabled = delay && mitigation;
    }

    public record Request(String projectId, String taskId, JsonNode delayWorkdays, String targetTaskId, String newAssigneeId) {}

    @PostMapping("/options")
    public ApiResponse<AiDelayMitigationService.Options> options(@RequestBody Request request, Authentication auth) {
        return act(request,auth,(days,actor,admin) -> service.options(request.projectId(),request.taskId(),days,actor,admin));
    }

    @PostMapping("/preview")
    public ApiResponse<AiDelayMitigationService.Preview> preview(@RequestBody Request request, Authentication auth) {
        return act(request,auth,(days,actor,admin) -> service.preview(request.projectId(),request.taskId(),days,
                request.targetTaskId(),request.newAssigneeId(),actor,admin));
    }

    @FunctionalInterface
    private interface Work<T> { T run(int days,String actor,boolean admin); }

    private <T> ApiResponse<T> act(Request request, Authentication auth, Work<T> run) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(401,"请先登录");
        if (!enabled) return ApiResponse.error(503,"延期应对建议未开启");
        if (request == null || request.delayWorkdays() == null || !request.delayWorkdays().isIntegralNumber()
                || !request.delayWorkdays().canConvertToInt()) return ApiResponse.error(400,"延期工作日必须是 1 到 30 的整数");
        int days=request.delayWorkdays().intValue();
        boolean admin=auth.getAuthorities().stream().anyMatch(a->"ROLE_ADMIN".equals(a.getAuthority()));
        try {
            return ApiResponse.success(run.run(days,user.memberId(),admin));
        } catch (AiDelayImpactService.Rejected e) {
            return ApiResponse.error(e.code,e.getMessage());
        }
    }
}
