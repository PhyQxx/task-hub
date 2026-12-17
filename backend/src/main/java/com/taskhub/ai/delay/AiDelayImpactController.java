package com.taskhub.ai.delay;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai/delay-impact")
public class AiDelayImpactController {
    private final AiDelayImpactService service;
    private final boolean enabled;

    public AiDelayImpactController(AiDelayImpactService service,
            @Value("${taskhub.ai.delay-impact-enabled:${TASKHUB_AI_DELAY_IMPACT_ENABLED:false}}") boolean enabled) {
        this.service = service;
        this.enabled = enabled;
    }

    @PostMapping("/preview")
    public ApiResponse<AiDelayImpactService.Result> preview(@RequestBody Request request, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(401, "请先登录");
        if (!enabled) return ApiResponse.error(503, "延期影响试算未开启");
        if (request == null || !validInteger(request.delayWorkdays()))
            return ApiResponse.error(400, "延期工作日必须是 1 到 30 的整数");
        boolean admin = auth.getAuthorities().stream().anyMatch(x -> "ROLE_ADMIN".equals(x.getAuthority()));
        try {
            return ApiResponse.success(service.preview(request.projectId(), request.taskId(),
                    request.delayWorkdays().intValue(), user.memberId(), admin));
        } catch (AiDelayImpactService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    @PostMapping("/compare")
    public ApiResponse<AiDelayImpactService.Comparison> compare(@RequestBody CompareRequest request, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(401, "请先登录");
        if (!enabled) return ApiResponse.error(503, "延期影响试算未开启");
        if (request == null || !validInteger(request.delayWorkdaysA()) || !validInteger(request.delayWorkdaysB()))
            return ApiResponse.error(400, "两个方案的延期工作日都必须是 1 到 30 的整数");
        boolean admin = auth.getAuthorities().stream().anyMatch(x -> "ROLE_ADMIN".equals(x.getAuthority()));
        try {
            return ApiResponse.success(service.compare(request.projectId(),request.taskId(),
                    request.delayWorkdaysA().intValue(),request.delayWorkdaysB().intValue(),user.memberId(),admin));
        } catch (AiDelayImpactService.Rejected e) {
            return ApiResponse.error(e.code,e.getMessage());
        }
    }

    private static boolean validInteger(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt();
    }

    public record CompareRequest(String projectId, String taskId, JsonNode delayWorkdaysA, JsonNode delayWorkdaysB) {}
    public record Request(String projectId, String taskId, JsonNode delayWorkdays) {}
}
