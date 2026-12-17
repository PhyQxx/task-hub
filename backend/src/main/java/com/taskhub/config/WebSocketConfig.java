package com.taskhub.config;

import com.taskhub.ws.StompConnectAuthInterceptor;
import com.taskhub.ws.ProjectMembershipChannelInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.security.Principal;
import java.util.Map;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompConnectAuthInterceptor stompConnectAuthInterceptor;

    private final ProjectMembershipChannelInterceptor projectMembership;

    public WebSocketConfig(StompConnectAuthInterceptor stompConnectAuthInterceptor,
                           ProjectMembershipChannelInterceptor projectMembership) {
        this.stompConnectAuthInterceptor = stompConnectAuthInterceptor;
        this.projectMembership = projectMembership;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .setHandshakeHandler(new AuthenticatedPrincipalHandshakeHandler())
                .withSockJS();
        registry.addEndpoint("/api/ws")
                .setAllowedOriginPatterns("*")
                .setHandshakeHandler(new AuthenticatedPrincipalHandshakeHandler())
                .withSockJS();
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        // CONNECT 必须能确认登录身份（握手已由 SecurityConfig 的 /ws/** authenticated() 拦截）
        registration.interceptors(stompConnectAuthInterceptor, projectMembership);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(projectMembership.outbound());
    }

    /**
     * 把 HTTP 握手请求中由 JwtAuthenticationFilter 建立的 Authentication
     * （浏览器 WS 无法带 Authorization 头，token 走 ?token= 查询参数）注入为 STOMP 会话用户，
     * 供后续消息层鉴权使用；未认证的握手在到达这里之前已被拒绝。
     */
    private static class AuthenticatedPrincipalHandshakeHandler extends DefaultHandshakeHandler {

        @Override
        protected Principal determineUser(ServerHttpRequest request, WebSocketHandler wsHandler,
                                          Map<String, Object> attributes) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.isAuthenticated()) {
                return authentication;
            }
            return super.determineUser(request, wsHandler, attributes);
        }
    }
}
