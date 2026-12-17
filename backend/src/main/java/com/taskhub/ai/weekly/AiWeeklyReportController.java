package com.taskhub.ai.weekly;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.vo.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai/weekly-report")
public class AiWeeklyReportController {
    private final AiWeeklyReportService service;
    private final boolean enabled;

    public AiWeeklyReportController(AiWeeklyReportService service,
            @Value("${taskhub.ai.weekly-report-enabled:${TASKHUB_AI_WEEKLY_REPORT_ENABLED:false}}") boolean enabled) {
        this.service = service;
        this.enabled = enabled;
    }

    @PostMapping("/preview")
    public ApiResponse<AiWeeklyReportService.Report> preview(@RequestBody Request request, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof LoginUser user))
            return ApiResponse.error(401, "请先登录");
        if (!enabled) return ApiResponse.error(503, "项目周报未开启");
        if (request == null) return ApiResponse.error(400, "请选择项目和周报受众");
        boolean admin = auth.getAuthorities().stream().anyMatch(x -> "ROLE_ADMIN".equals(x.getAuthority()));
        try {
            return ApiResponse.success(service.preview(request.projectId(), request.weekStart(), request.audience(), user.memberId(), admin));
        } catch (AiWeeklyReportService.Rejected e) {
            return ApiResponse.error(e.code, e.getMessage());
        }
    }

    public record Request(String projectId, String weekStart, String audience) {}
}
