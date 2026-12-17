package com.taskhub.ai.taskupdate;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai/task-updates")
@RequiredArgsConstructor
public class AiTaskUpdateController {
    private final AiTaskUpdateService service;
    @Value("${taskhub.ai.task-update-enabled:${TASKHUB_AI_TASK_UPDATE_ENABLED:false}}")
    private boolean enabled;

    @PostMapping("/preview")
    public ApiResponse<AiTaskUpdateService.Preview> preview(@RequestBody Request request, Authentication auth) {
        if (!enabled) return ApiResponse.error(503, "任务更新未开启");
        try {
            if (request == null) return ApiResponse.error(400, "请填写要更新的任务");
            return ApiResponse.success(service.preview(request.projectId(), request.text(), request.taskId(), actor(auth), admin(auth)));
        } catch (AiTaskUpdateService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    @PostMapping("/{draftId}/commit")
    public ApiResponse<AiTaskUpdateService.Receipt> commit(@PathVariable String draftId, Authentication auth) {
        if (!enabled) return ApiResponse.error(503, "任务更新未开启");
        try {
            return ApiResponse.success(service.commit(draftId, actor(auth), admin(auth)));
        } catch (AiTaskUpdateService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    private static String actor(Authentication auth) {
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LoginUser user) return user.memberId();
        throw new AiTaskUpdateService.Rejected(401, "请先登录");
    }

    private static boolean admin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    public record Request(String projectId, String text, String taskId) {}
}
