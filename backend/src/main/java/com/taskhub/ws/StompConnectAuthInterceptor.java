package com.taskhub.ws;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * STOMP CONNECT 级身份校验（纵深防御）：
 * 正常情况下 /ws/** 的 HTTP 握手已被 SecurityConfig + JwtAuthenticationFilter 拦截（未登录 401），
 * WebSocket 传输的用户由握手时的 Authentication 注入。这里再校验一次 CONNECT：
 * 无法确认登录身份的连接直接拒绝，客户端不会收到 CONNECTED。
 */
@Component
@Slf4j
public class StompConnectAuthInterceptor implements ChannelInterceptor {

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() != StompCommand.CONNECT) {
            return message;
        }

        if (accessor.getUser() instanceof Authentication authentication && isValid(authentication)) {
            return message;
        }

        // SockJS http 传输（xhr 等）不走 WebSocket 握手，CONNECT 帧在其 POST 请求线程处理，
        // 此时 SecurityContext 已由 JwtAuthenticationFilter 依据 ?token= 填充。
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (isValid(auth)) {
            accessor.setUser(auth);
            return message;
        }

        log.warn("Rejected unauthenticated STOMP CONNECT session={}", accessor.getSessionId());
        throw new IllegalArgumentException("WebSocket 连接未认证");
    }

    private boolean isValid(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof LoginUser;
    }
}
