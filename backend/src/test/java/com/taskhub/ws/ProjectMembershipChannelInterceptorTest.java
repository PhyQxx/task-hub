package com.taskhub.ws;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.entity.Member;
import com.taskhub.mapper.MemberMapper;
import com.taskhub.mapper.ProjectMemberMapper;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectMembershipChannelInterceptorTest {
    private final MemberMapper members = mock(MemberMapper.class);
    private final ProjectMemberMapper links = mock(ProjectMemberMapper.class);
    private final ProjectMembershipChannelInterceptor gate = new ProjectMembershipChannelInterceptor(members, links);

    private Message<byte[]> frame(StompCommand command, String destination) {
        var h = StompHeaderAccessor.create(command);
        h.setSessionId("sample-session");
        h.setUser(new UsernamePasswordAuthenticationToken(new LoginUser("m1", "合成成员", "user"), null, List.of()));
        if (destination != null) h.setDestination(destination);
        return MessageBuilder.createMessage(new byte[0], h.getMessageHeaders());
    }

    @Test
    void checksScopedAndRevokedMembershipOnOutboundMessages() {
        var member = new Member();
        member.setIsActive(1);
        member.setRole("user");
        when(members.findByMemberId("m1")).thenReturn(member);
        when(links.existsMember("P1", "m1")).thenReturn(true, true, false);
        gate.preSend(frame(StompCommand.CONNECT, null), null);
        var valid = frame(StompCommand.SUBSCRIBE, "/topic/project/P1");
        assertThat(gate.preSend(valid, null)).isSameAs(valid);

        var h = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        h.setSessionId("sample-session");
        h.setDestination("/topic/project/P1");
        var outbound = MessageBuilder.createMessage(new byte[0], h.getMessageHeaders());
        assertThat(gate.outbound().preSend(outbound, null)).isSameAs(outbound);
        assertThat(gate.outbound().preSend(outbound, null)).isNull();
    }

    @Test
    void deniesProjectSubscriptionWithoutMembershipAndAllowsCurrentAdmin() {
        var member = new Member();
        member.setIsActive(1);
        member.setRole("user");
        when(members.findByMemberId("m1")).thenReturn(member);
        gate.preSend(frame(StompCommand.CONNECT, null), null);
        var denied = frame(StompCommand.SUBSCRIBE, "/topic/project/P2");
        assertThatThrownBy(() -> gate.preSend(denied, null)).isInstanceOf(IllegalArgumentException.class);
        member.setRole("admin");
        assertThat(gate.preSend(denied, null)).isSameAs(denied);
        gate.preSend(frame(StompCommand.DISCONNECT, null), null);
        assertThatThrownBy(() -> gate.preSend(denied, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
