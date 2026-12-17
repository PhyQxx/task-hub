package com.taskhub.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.jwtAuthenticationEntryPoint = jwtAuthenticationEntryPoint;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // 未登录（无 token / token 无效或过期）统一返回 401，前端据此跳回登录页
            .exceptionHandling(ex -> ex.authenticationEntryPoint(jwtAuthenticationEntryPoint))
            .authorizeHttpRequests(auth -> auth
                // 白名单：登录、注册、Swagger
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll()
                .requestMatchers("/error").permitAll()

                // ====== WebSocket 握手校验身份 ======
                // SockJS 握手（/ws/info、/ws/{server}/{session}/{transport}）无法携带
                // Authorization 头，JwtAuthenticationFilter 额外支持 ?token= 查询参数；
                // 未登录或身份无效的握手在这里被拒绝（401）。
                .requestMatchers("/ws/**").authenticated()

                // ====== 管理员专属操作 ======
                .requestMatchers("/api/admin/ai/**").hasRole("ADMIN")
                // 项目管理（创建、删除）
                .requestMatchers(HttpMethod.POST, "/api/projects").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/projects/**").hasRole("ADMIN")
                // 项目成员管理
                .requestMatchers(HttpMethod.POST, "/api/projects/*/members").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/projects/*/members/**").hasRole("ADMIN")
                // 任务删除与依赖关系写入（与 DELETE /api/tasks/dependencies、POST/DELETE /api/gantt/links 一致，仅管理员）
                .requestMatchers(HttpMethod.DELETE, "/api/tasks/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/tasks/dependencies").hasRole("ADMIN")
                // 甘特图依赖关系管理
                .requestMatchers(HttpMethod.POST, "/api/gantt/links").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/gantt/links").hasRole("ADMIN")
                // 智能排程
                .requestMatchers(HttpMethod.POST, "/api/tasks/reorder").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/tasks/batch-schedule").hasRole("ADMIN")
                // 里程碑管理
                .requestMatchers(HttpMethod.POST, "/api/milestones").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/milestones/**").hasRole("ADMIN")
                // 成员管理（新增、编辑、删除均仅管理员）
                .requestMatchers(HttpMethod.POST, "/api/members").hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/members/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/members/**").hasRole("ADMIN")

                // ====== 认证用户可用（读 + 普通写） ======
                .requestMatchers("/api/**").authenticated()

                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
