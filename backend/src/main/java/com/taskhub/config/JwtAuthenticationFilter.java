package com.taskhub.config;

import com.taskhub.entity.Member;
import com.taskhub.mapper.MemberMapper;
import com.taskhub.util.JwtUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Principal;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtils jwtUtils;
    private final MemberMapper memberMapper;

    public JwtAuthenticationFilter(JwtUtils jwtUtils, MemberMapper memberMapper) {
        this.jwtUtils = jwtUtils;
        this.memberMapper = memberMapper;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        // A completed SSE request re-enters the servlet on another thread. Re-authenticate
        // from the original HTTP request rather than weakening ASYNC access rules.
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String token = extractToken(request);

        if (StringUtils.hasText(token) && jwtUtils.validateToken(token)) {
            String memberId = jwtUtils.getMemberIdFromToken(token);

            // 校验用户是否仍存在且处于启用状态（已删除或已停用均拒绝认证 → 401）
            Member member = memberMapper.findByMemberId(memberId);
            if (member == null || Integer.valueOf(0).equals(member.getIsActive())) {
                filterChain.doFilter(request, response);
                return;
            }

            // 以数据库最新角色与昵称为准（不再信赖旧 Token Claim 中的 role/nickname），
            // 确保管理员被降权为 user 后旧 JWT 立即失去 ROLE_ADMIN 及敏感字段查看权。
            String role = StringUtils.hasText(member.getRole()) ? member.getRole().trim() : "user";
            String nickname = member.getNickname() != null ? member.getNickname() : "";

            List<SimpleGrantedAuthority> authorities = List.of(
                    new SimpleGrantedAuthority("ROLE_" + role.toUpperCase())
            );

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            new LoginUser(memberId, nickname, role),
                            null,
                            authorities
                    );

            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        // WebSocket 握手是浏览器发起的升级请求，无法携带 Authorization 头，
        // 仅对 /ws/**、/api/ws/** 额外支持 ?token= 查询参数（SockJS 各传输均会透传查询参数）。
        if (isWebSocketHandshake(request)) {
            String queryToken = request.getParameter("token");
            if (StringUtils.hasText(queryToken)) {
                return queryToken;
            }
        }
        return null;
    }

    private boolean isWebSocketHandshake(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && (uri.startsWith("/ws/") || uri.equals("/ws")
                || uri.startsWith("/api/ws/") || uri.equals("/api/ws"));
    }

    // 登录用户信息（实现 Principal，使 Authentication.getName() / Principal.getName() 稳定返回纯 memberId）
    public record LoginUser(String memberId, String nickname, String role) implements Principal {
        @Override
        public String getName() {
            return memberId;
        }
    }
}
