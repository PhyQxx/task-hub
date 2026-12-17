package com.taskhub.ai.admin;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import com.taskhub.vo.ApiResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/ai")
public class AiModelAdminController {
    private final AiModelConfig config;
    private final BoundedModelGateway gateway;
    private final ObjectMapper json;
    public AiModelAdminController(AiModelConfig config, BoundedModelGateway gateway, ObjectMapper json) {
        this.config = config;
        this.gateway = gateway;
        this.json = json;
    }
    @GetMapping("/config")
    public ApiResponse<AiModelConfig.Config> read(Authentication user) {
        if (!admin(user)) return ApiResponse.error(403,"仅系统管理员可查看 AI 配置");
        return ApiResponse.success(config.read());
    }
    @PutMapping("/config")
    public ApiResponse<AiModelConfig.Config> save(@RequestBody AiModelConfig.Update input, Authentication user) {
        if (!admin(user)) return ApiResponse.error(403,"仅系统管理员可更改 AI 配置");
        if (!config.valid(input)) return ApiResponse.error(400,"配置无效或不符合环境授权范围");
        try {
            if (config.update(input) != 1) return ApiResponse.error(409,"配置版本已变化，或切换服务商前未清空原授权");
            return ApiResponse.success(config.read());
        } catch (IllegalArgumentException invalid) {
            return ApiResponse.error(400,"请确认 API 地址已被批准且当前地址有可用凭据");
        } catch (DataAccessException unavailable) {
            return ApiResponse.error(503,"AI 配置尚未初始化或不可用");
        }
    }
    @GetMapping("/metrics")
    public ApiResponse<BoundedModelGateway.Metrics> metrics(Authentication user) {
        if (!admin(user)) return ApiResponse.error(403,"仅系统管理员可查看调用统计");
        return ApiResponse.success(gateway.metrics());
    }
    @PostMapping("/test-connection")
    public ApiResponse<Connectivity> test(Authentication user) {
        if (!admin(user)) return ApiResponse.error(403, "仅系统管理员可测试模型配置");
        var active = config.read();
        if (!active.available() || !active.enabled() || !active.environmentEnabled() || !active.endpointAllowed() || !active.credentialConfigured()
                || active.scenes().isEmpty() || active.projects().isEmpty())
            return ApiResponse.error(503, "请先保存已启用的模型、场景与获准项目");
        long start = System.nanoTime();
        // Select an allowed scope for budget checks, but the provider receives only a fixed synthetic ping.
        var response = gateway.complete(active.scenes().iterator().next(), active.projects().iterator().next(),
                "Connectivity validation: return only JSON {\"ok\":true}.",
                json.valueToTree(Map.of("synthetic", "ping")), active.version());
        long elapsed = java.time.Duration.ofNanos(System.nanoTime() - start).toMillis();
        return ApiResponse.success(new Connectivity(
                response.filter(value -> value.isObject() && value.size() == 1
                        && value.path("ok").isBoolean() && value.path("ok").asBoolean()).isPresent(), elapsed));
    }

    public record Connectivity(boolean ok, long elapsedMs) {}

    private boolean admin(Authentication user) {
        return user != null && user.isAuthenticated() && user.getPrincipal() instanceof LoginUser &&
            user.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
