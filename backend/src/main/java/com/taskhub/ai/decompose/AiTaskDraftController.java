package com.taskhub.ai.decompose;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiTaskDraftController {
    private final AiTaskDraftService service;
    @Value("${taskhub.ai.decompose-enabled:${TASKHUB_AI_DECOMPOSE_ENABLED:false}}")
    private boolean enabled;

    @PostMapping("/tasks/decompose")
    public ApiResponse<AiTaskDraftService.Preview> preview(@RequestBody Request request, Authentication auth) {
        if (!enabled) return ApiResponse.error(503, "任务拆解未开启");
        try {
            return ApiResponse.success(service.preview(request.projectId(), request.prompt(), actor(auth), admin(auth)));
        } catch (AiTaskDraftService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    @PostMapping("/drafts/{draftId}/commit")
    public ApiResponse<AiTaskDraftService.Receipt> commit(@PathVariable String draftId, Authentication auth) {
        if (!enabled) return ApiResponse.error(503, "任务拆解未开启");
        try {
            return ApiResponse.success(service.commit(draftId, actor(auth), admin(auth)));
        } catch (AiTaskDraftService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    private static String actor(Authentication auth) {
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LoginUser user) return user.memberId();
        throw new AiTaskDraftService.Rejected(401, "请先登录");
    }

    private static boolean admin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(x -> "ROLE_ADMIN".equals(x.getAuthority()));
    }

    public record Request(String projectId, String prompt) {}
}
