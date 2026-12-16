package com.taskhub.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.support.SecurityIntegrationTestBase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 第 5 项验收：WebSocket 握手校验身份，未登录或身份无效的连接被拒绝。
 * - HTTP 层：/ws/info（SockJS 握手第一步）无 token / 坏 token → 401，有效 token → 200
 * - STOMP 层：websocket 传输不带 token 无法建立连接；带有效 token 可 CONNECTED
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=" + SecurityIntegrationTestBase.H2_URL,
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "spring.sql.init.continue-on-error=false",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebSocketHandshakeAuthTest extends SecurityIntegrationTestBase {

    private static final long CONNECT_TIMEOUT_SECONDS = 10;

    @LocalServerPort
    private int port;
    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private StompConnectAuthInterceptor stompConnectAuthInterceptor;
    @Autowired
    private com.taskhub.util.JwtUtils jwtUtils;

    private String validToken;

    @BeforeAll
    void setUpSession() throws Exception {
        seedBaseData();
        // 通过真实登录接口换取 token（必须显式声明 JSON 内容类型，否则 415）
        var headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        String body = restTemplate.postForObject("/api/auth/login",
                new org.springframework.http.HttpEntity<>(
                        "{\"phone\":\"" + USER_PHONE + "\",\"password\":\"" + TEST_PASSWORD + "\"}", headers),
                String.class);
        JsonNode json = objectMapper.readTree(body);
        assertThat(json.path("code").asInt()).as("登录应成功：%s", body).isZero();
        validToken = json.path("data").path("token").asText();
        assertThat(validToken).as("登录应返回非空 token").isNotBlank();
    }

    @Test
    @DisplayName("SockJS 握手 /ws/info：无 token → 401")
    void sockjs_info_without_token_rejected() {
        var response = restTemplate.getForEntity("/ws/info", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    @DisplayName("SockJS 握手 /ws/info：无效 token → 401")
    void sockjs_info_with_invalid_token_rejected() {
        var response = restTemplate.getForEntity("/ws/info?token=not-a-jwt", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    @DisplayName("SockJS 握手 /ws/info：已停用成员（is_active=0）的既有 token → 401")
    void sockjs_info_with_disabled_member_token_rejected() {
        String disabledToken = jwtUtils.generateToken(DISABLED_MEMBER_ID, "停用测试成员", "user");
        var response = restTemplate.getForEntity("/ws/info?token=" + disabledToken, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    @DisplayName("SockJS 握手 /ws/info：有效 token → 200")
    void sockjs_info_with_valid_token_accepted() {
        var response = restTemplate.getForEntity("/ws/info?token=" + validToken, String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("websocket");
    }

    @Test
    @DisplayName("SockJS 握手 /api/ws/info：无 token → 401，有效 token → 200")
    void api_ws_sockjs_info_auth() {
        var unauth = restTemplate.getForEntity("/api/ws/info", String.class);
        assertThat(unauth.getStatusCode().value()).isEqualTo(401);

        var ok = restTemplate.getForEntity("/api/ws/info?token=" + validToken, String.class);
        assertThat(ok.getStatusCode().value()).isEqualTo(200);
        assertThat(ok.getBody()).contains("websocket");
    }

    @Test
    @DisplayName("未登录的 WebSocket 传输连接被拒绝（HTTP 401）")
    void websocket_transport_without_token_rejected() {
        CompletableFuture<StompSession> connected = connectRawTransport(null);
        assertThatThrownBy(() -> connected.get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasMessageContaining("401");
    }

    @Test
    @DisplayName("无效 token 的 WebSocket 传输连接被拒绝（HTTP 401）")
    void websocket_transport_with_invalid_token_rejected() {
        CompletableFuture<StompSession> connected = connectRawTransport("not-a-jwt");
        assertThatThrownBy(() -> connected.get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasMessageContaining("401");
    }

    @Test
    @DisplayName("未登录的 SockJS 客户端握手被拒绝")
    void sockjs_client_without_token_rejected() {
        CompletableFuture<StompSession> connected = connectSockJs(null);
        assertThatThrownBy(() -> connected.get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class);
    }

    @Test
    @DisplayName("STOMP CONNECT 拦截器纵深防御：无认证身份的 CONNECT 帧被拒绝")
    void stomp_connect_interceptor_rejects_unauthenticated_connect() {
        var accessor = org.springframework.messaging.simp.stomp.StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId("unauth-sess");
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertThatThrownBy(() -> stompConnectAuthInterceptor.preSend(message, (m, t) -> true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未认证");
    }

    @Test
    @DisplayName("携带有效 token 的 SockJS + STOMP 连接收到 CONNECTED 并可收发项目频道消息")
    void websocket_transport_with_valid_token_connects() throws Exception {
        StompSession session = connectSockJs(validToken).get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            assertThat(session.isConnected()).isTrue();

            CompletableFuture<Map<?, ?>> received = new CompletableFuture<>();
            session.subscribe("/topic/project/" + PROJECT_ID, new StompFrameHandler() {
                @Override
                public Type getPayloadType(StompHeaders headers) {
                    return Map.class;
                }

                @Override
                public void handleFrame(StompHeaders headers, Object payload) {
                    received.complete((Map<?, ?>) payload);
                }
            });
            // 等待简单代理注册订阅后再发送消息，避免 clientInboundChannel 并发竞态
            Thread.sleep(150);
            session.send("/app/ws/subscribe/" + PROJECT_ID, Map.of("ping", true));

            Map<?, ?> body = received.get(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertThat(body.get("type")).isEqualTo("SUBSCRIBED");
            assertThat(body.get("projectId")).isEqualTo(PROJECT_ID);
        } finally {
            session.disconnect();
        }
    }

    /**
     * 使用标准 SockJsClient（与浏览器 new SockJS('/ws?token=...') 协议完全一致：
     * 先请求 /ws/info?token=...，再通过 SockJS 帧封装建立 WebSocket + STOMP 会话）。
     */
    private CompletableFuture<StompSession> connectSockJs(String token) {
        SockJsClient sockJsClient = new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient())));
        WebSocketStompClient stompClient = new WebSocketStompClient(sockJsClient);
        stompClient.setMessageConverter(new MappingJackson2MessageConverter());

        CompletableFuture<StompSession> connected = new CompletableFuture<>();
        String query = token != null ? "?token=" + token : "";
        String url = "http://127.0.0.1:" + port + "/ws" + query;

        stompClient.connectAsync(url, new StompSessionHandlerAdapter() {
            @Override
            public void afterConnected(StompSession session, StompHeaders connectedHeaders) {
                connected.complete(session);
            }

            @Override
            public void handleTransportError(StompSession session, Throwable ex) {
                connected.completeExceptionally(ex);
            }
        });
        return connected;
    }

    /**
     * 直连 SockJS 的 websocket 传输路径 /ws/{server}/{session}/websocket，
     * 验证绕过 /ws/info 直接发起升级握手时也会在 HTTP 握手阶段被 401 拦截。
     */
    private CompletableFuture<StompSession> connectRawTransport(String token) {
        WebSocketStompClient stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        CompletableFuture<StompSession> connected = new CompletableFuture<>();

        String query = token != null ? "?token=" + token : "";
        URI uri = URI.create("ws://127.0.0.1:" + port + "/ws/548/permfix-test-session/websocket" + query);

        stompClient.connectAsync(uri.toString(), new StompSessionHandlerAdapter() {
            @Override
            public void afterConnected(StompSession session, StompHeaders connectedHeaders) {
                connected.complete(session);
            }

            @Override
            public void handleTransportError(StompSession session, Throwable ex) {
                connected.completeExceptionally(ex);
            }
        });

        return connected;
    }
}
