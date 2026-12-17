package com.taskhub.ws;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.mapper.MemberMapper;
import com.taskhub.mapper.ProjectMemberMapper;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Authenticate project subscriptions and re-check live membership before delivering project events. */
@Component
public class ProjectMembershipChannelInterceptor implements ChannelInterceptor {
    private static final String TOPIC = "/topic/project/";
    private static final String SUBSCRIBE_PING = "/app/ws/subscribe/";
    private final MemberMapper members;
    private final ProjectMemberMapper memberships;
    private final Map<String, String> memberBySession = new ConcurrentHashMap<>();

    public ProjectMembershipChannelInterceptor(MemberMapper members, ProjectMemberMapper memberships) {
        this.members = members;
        this.memberships = memberships;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var frame = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (frame == null) return message;
        String sessionId = frame.getSessionId();
        if (frame.getCommand() == StompCommand.CONNECT || frame.getCommand() == StompCommand.STOMP) {
            if (sessionId != null && frame.getUser() instanceof Authentication auth && auth.isAuthenticated()
                    && auth.getPrincipal() instanceof LoginUser user) {
                memberBySession.put(sessionId, user.memberId());
            }
            return message;
        }
        if (frame.getCommand() == StompCommand.DISCONNECT) {
            if (sessionId != null) memberBySession.remove(sessionId);
            return message;
        }
        String destination = frame.getDestination();
        if (destination == null) return message;
        if (frame.getCommand() == StompCommand.SEND && (destination.startsWith("/topic/") || destination.startsWith("/queue/"))) {
            throw new IllegalArgumentException("不允许客户端直接发布系统通知");
        }
        if ((frame.getCommand() == StompCommand.SUBSCRIBE && destination.startsWith(TOPIC))
                || (frame.getCommand() == StompCommand.SEND && destination.startsWith(SUBSCRIBE_PING))) {
            String prefix = frame.getCommand() == StompCommand.SUBSCRIBE ? TOPIC : SUBSCRIBE_PING;
            if (!mayReceive(sessionId, destination.substring(prefix.length()))) {
                throw new IllegalArgumentException("无权订阅该项目的实时通知");
            }
        }
        return message;
    }

    public ChannelInterceptor outbound() {
        return new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                var headers = message.getHeaders();
                String destination = SimpMessageHeaderAccessor.getDestination(headers);
                if (SimpMessageHeaderAccessor.getMessageType(headers) != SimpMessageType.MESSAGE
                        || destination == null || !destination.startsWith(TOPIC)) return message;
                return mayReceive(SimpMessageHeaderAccessor.getSessionId(headers), destination.substring(TOPIC.length()))
                        ? message : null;
            }
        };
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        memberBySession.remove(event.getSessionId());
    }

    private boolean mayReceive(String sessionId, String projectId) {
        if (sessionId == null || !projectId.matches("[A-Za-z0-9_-]{1,64}")) return false;
        String memberId = memberBySession.get(sessionId);
        if (memberId == null) return false;
        var member = members.findByMemberId(memberId);
        if (member == null || !Integer.valueOf(1).equals(member.getIsActive())) return false;
        return "admin".equalsIgnoreCase(member.getRole()) || memberships.existsMember(projectId, memberId);
    }
}
