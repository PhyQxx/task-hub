package com.taskhub.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.entity.Member;
import com.taskhub.entity.Task;
import com.taskhub.support.SecurityIntegrationTestBase;
import com.taskhub.util.JwtUtils;
import com.taskhub.util.TaskIdGenerator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 权限与敏感数据修复的接口级验收：
 * 1. 管理接口仅管理员可用（非管理员 403）
 * 2. 成员接口响应不含密码字段；敏感字段（phone/email）仅管理员可见
 * 3. 新增成员可登录、可删除，库内为 BCrypt 哈希
 * 4. 未登录返回 401
 */
@SpringBootTest(properties = {
        "spring.datasource.url=" + SecurityIntegrationTestBase.H2_URL,
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "spring.sql.init.continue-on-error=false",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl",
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiSecurityIntegrationTest extends SecurityIntegrationTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtUtils jwtUtils;
    @MockBean
    private TaskIdGenerator taskIdGenerator;

    private String adminToken;
    private String userToken;
    private String ownerToken;
    private String viewerToken;
    private String outsiderToken;
    private final AtomicInteger idSeq = new AtomicInteger(100);

    @BeforeAll
    void setUpAccounts() throws Exception {
        seedBaseData();
        adminToken = loginAndGetToken(ADMIN_PHONE, TEST_PASSWORD);
        userToken = loginAndGetToken(USER_PHONE, TEST_PASSWORD);
        ownerToken = loginAndGetToken(OWNER_PHONE, TEST_PASSWORD);
        viewerToken = loginAndGetToken(VIEWER_PHONE, TEST_PASSWORD);
        outsiderToken = loginAndGetToken(OUTSIDER_PHONE, TEST_PASSWORD);
    }

    @BeforeEach
    void stubIdGenerator() {
        when(taskIdGenerator.nextTaskId()).thenAnswer(inv -> "TT-TEST-" + idSeq.incrementAndGet());
        when(taskIdGenerator.nextWorkLogId()).thenAnswer(inv -> "WL-TEST-" + idSeq.incrementAndGet());
        when(taskIdGenerator.nextProjectId()).thenAnswer(inv -> "PRJ-TEST-" + idSeq.incrementAndGet());
        when(taskIdGenerator.nextCommentId()).thenAnswer(inv -> "CM-TEST-" + idSeq.incrementAndGet());
    }

    // ====== 第 4 项：未登录返回 401 ======

    @Test
    @DisplayName("未登录访问管理页背后的读接口返回 401")
    void unauthenticated_requests_return_401() throws Exception {
        for (String url : new String[]{
                "/api/members", "/api/members/roles", "/api/members/role/admin",
                "/api/tasks/all", "/api/projects", "/api/work-logs", "/api/gantt/all",
                "/api/members/" + ADMIN_MEMBER_ID + "/tasks"}) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("未登录调用管理写接口返回 401")
    void unauthenticated_write_requests_return_401() throws Exception {
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"x\",\"phone\":\"13800009999\",\"password\":\"Pw123456!\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/members/" + USER_MEMBER_ID)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/tasks/" + TASK_ID)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/milestones")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID + "\",\"name\":\"m\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("无效 token 返回 401 及 UTF-8 JSON 提示（便于前端跳回登录页）")
    void invalid_token_returns_401() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/members").header("Authorization", "Bearer invalid.token.value"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(result.getResponse().getContentType()).contains("UTF-8");
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(body.path("code").asInt()).isEqualTo(401);
        assertThat(body.path("message").asText()).isEqualTo("未登录或登录已过期");
    }

    @Test
    @DisplayName("登录/注册白名单保持公开：/api/auth/me 未登录仍为 200")
    void auth_whitelist_stays_public() throws Exception {
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isOk());
    }

    // ====== 第 1 项：管理接口仅管理员可用 ======

    @Test
    @DisplayName("普通成员创建/删除/编辑成员被拒绝（403）")
    void member_writes_are_admin_only() throws Exception {
        mockMvc.perform(post("/api/members").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"越权\",\"phone\":\"13800009998\",\"password\":\"Pw123456!\",\"role\":\"user\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/members/{id}", ADMIN_MEMBER_ID).header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/members/{id}", USER_MEMBER_ID).header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"越权改名\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("普通成员调用全部管理写接口均被拒绝（403）")
    void existing_admin_rules_not_regressed() throws Exception {
        mockMvc.perform(post("/api/projects").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"越权项目\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/projects/{id}", PROJECT_ID).header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/projects/{id}/members", PROJECT_ID)
                        .param("memberId", USER_MEMBER_ID)
                        .param("role", "member")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/projects/{id}/members/{m}", PROJECT_ID, USER_MEMBER_ID)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/tasks/{id}", TASK_ID).header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/tasks/dependencies")
                        .param("taskId", TASK_ID)
                        .param("dependsOn", TASK_ID)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/gantt/links").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + TASK_ID + "\",\"dependsOn\":\"" + TASK_ID + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/gantt/links").header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/tasks/reorder").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + TASK_ID + "\",\"startDate\":\"2026-12-16\",\"endDate\":\"2026-12-20\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/tasks/batch-schedule").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID + "\",\"taskIds\":[\"" + TASK_ID + "\"]}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/milestones").header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID + "\",\"name\":\"m\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/milestones/{id}", "MS-TEST-001").header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("管理员仍可编辑成员，响应为脱敏 MemberVO（不含 password）且支持同号自更新与角色归一化")
    void admin_can_still_manage() throws Exception {
        MvcResult result = mockMvc.perform(put("/api/members/{id}", USER_MEMBER_ID).header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"测试成员\",\"role\":\"USER\",\"phone\":\"" + USER_PHONE + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(raw).doesNotContain("\"password\"");
        JsonNode data = objectMapper.readTree(raw).path("data");
        assertThat(data.path("memberId").asText()).isEqualTo(USER_MEMBER_ID);
        assertThat(data.path("role").asText()).isEqualTo("user");
        assertThat(data.path("phone").asText()).isEqualTo(USER_PHONE);
        assertThat(data.has("password")).isFalse();
    }

    @Test
    @DisplayName("PUT /api/members/{id} 参数校验：非法角色/空白角色/手机号与其他成员冲突/空白手机号 → 400")
    void member_update_validation() throws Exception {
        putMemberExpect400(adminToken, USER_MEMBER_ID, "{\"role\":\"superadmin\"}");
        putMemberExpect400(adminToken, USER_MEMBER_ID, "{\"role\":\"   \"}");
        putMemberExpect400(adminToken, USER_MEMBER_ID, "{\"phone\":\"" + ADMIN_PHONE + "\"}");
        putMemberExpect400(adminToken, USER_MEMBER_ID, "{\"phone\":\"   \"}");
    }

    // ====== 追加项 1：消除 X-User-Id 请求头伪造越权 ======

    @Test
    @DisplayName("非项目成员伪造 X-User-Id 为项目 owner/admin 仍被拒绝编辑项目与新建/编辑任务")
    void forged_x_user_id_header_cannot_bypass_project_permissions() throws Exception {
        // 伪造 X-User-Id 为项目 owner 编辑项目 → 业务 403
        MvcResult projUpdate = mockMvc.perform(put("/api/projects/{p}", PROJECT_ID)
                        .header("Authorization", bearer(outsiderToken))
                        .header("X-User-Id", OWNER_MEMBER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"伪造头篡改\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(projUpdate)).isEqualTo(403);

        // 伪造 X-User-Id 为项目 owner 新建任务 → 业务 403
        MvcResult taskCreate = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", bearer(outsiderToken))
                        .header("X-User-Id", OWNER_MEMBER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID + "\",\"title\":\"伪造头建任务\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(taskCreate)).isEqualTo(403);

        // 伪造 X-User-Id 为项目 owner 编辑任务 → 业务 403
        MvcResult taskUpdate = mockMvc.perform(put("/api/tasks/{id}", TASK_ID)
                        .header("Authorization", bearer(outsiderToken))
                        .header("X-User-Id", OWNER_MEMBER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"伪造头改任务\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(taskUpdate)).isEqualTo(403);

        // 伪造 X-User-Id 查询 my-role 仍返回真实用户的 none
        MvcResult myRole = mockMvc.perform(get("/api/projects/{p}/my-role", PROJECT_ID)
                        .header("Authorization", bearer(outsiderToken))
                        .header("X-User-Id", OWNER_MEMBER_ID))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readData(myRole).asText()).isEqualTo("none");

        // 工作日志伪造 body.userId 为他人 → 后端强制写入 JWT 当前用户
        MvcResult workLog = mockMvc.perform(post("/api/work-logs")
                        .header("Authorization", bearer(outsiderToken))
                        .header("X-User-Id", ADMIN_MEMBER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + ADMIN_MEMBER_ID + "\",\"logDate\":\"2026-12-16\",\"todayDone\":\"防伪造校验\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(workLog)).isZero();
        assertThat(readData(workLog).path("userId").asText()).isEqualTo(OUTSIDER_MEMBER_ID);
    }

    @Test
    @DisplayName("合法项目 owner 无需依赖 X-User-Id 即可正常查看角色、编辑项目与新建/编辑任务")
    void legitimate_project_owner_works_via_jwt_principal() throws Exception {
        MvcResult myRole = mockMvc.perform(get("/api/projects/{p}/my-role", PROJECT_ID)
                        .header("Authorization", bearer(ownerToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readData(myRole).asText()).isEqualTo("owner");

        MvcResult projUpdate = mockMvc.perform(put("/api/projects/{p}", PROJECT_ID)
                        .header("Authorization", bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"owner正常更新\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(projUpdate)).isZero();

        MvcResult taskCreate = mockMvc.perform(post("/api/tasks")
                        .header("Authorization", bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID + "\",\"title\":\"owner正常新建任务\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(taskCreate)).isZero();
        assertThat(readData(taskCreate).path("createdBy").asText()).isEqualTo(OWNER_MEMBER_ID);

        MvcResult taskUpdate = mockMvc.perform(put("/api/tasks/{id}", TASK_ID)
                        .header("Authorization", bearer(ownerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"progress\":50}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(taskUpdate)).isZero();
    }

    // ====== 追加项 2：停用账号拦截（is_active = 0） ======

    @Test
    @DisplayName("停用账号（is_active=0）禁止登录，已签发的旧 Token 访问受保护接口返回 401")
    void disabled_member_cannot_login_and_existing_token_rejected_with_401() throws Exception {
        // 1. 种子停用账号直接登录 → 拒绝且不签发 token
        MvcResult disabledLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + DISABLED_PHONE + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginJson = objectMapper.readTree(disabledLogin.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(loginJson.path("code").asInt()).isEqualTo(1);
        assertThat(loginJson.path("message").asText()).contains("停用");
        assertThat(loginJson.path("data").path("token").asText()).isEmpty();

        // 2. 新建一个启用成员并登录拿 Token，随后停用该成员 → 旧 Token 立即 401，再次登录也被拒
        String tempPhone = "13800000095";
        MvcResult created = mockMvc.perform(post("/api/members").header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"待停用成员\",\"phone\":\"" + tempPhone + "\",\"password\":\"Temp1234!\",\"role\":\"user\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String tempMemberId = readData(created).path("memberId").asText();
        String tempToken = loginAndGetToken(tempPhone, "Temp1234!");

        // 停用前旧 Token 可正常访问
        mockMvc.perform(get("/api/projects").header("Authorization", bearer(tempToken)))
                .andExpect(status().isOk());

        // 管理员将其停用（isActive = 0）
        mockMvc.perform(put("/api/members/{id}", tempMemberId).header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":0}"))
                .andExpect(status().isOk());

        // 停用后旧 Token 访问受保护接口返回 401
        mockMvc.perform(get("/api/projects").header("Authorization", bearer(tempToken)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/members").header("Authorization", bearer(tempToken)))
                .andExpect(status().isUnauthorized());
        // /api/auth/me 视为未登录
        MvcResult meRes = mockMvc.perform(get("/api/auth/me").header("Authorization", bearer(tempToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(meRes)).isEqualTo(1);

        // 停用后再次登录被拒
        loginExpectCode(tempPhone, "Temp1234!", 1);

        // 清理临时成员
        mockMvc.perform(delete("/api/members/{id}", tempMemberId).header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk());
    }

    // ====== QA-DEF-1：POST /api/tasks/dependencies 仅管理员可用 ======

    @Test
    @DisplayName("QA-DEF-1：非管理员/viewer/项目 owner 调用 POST /api/tasks/dependencies 返回 403，管理员正常")
    void post_task_dependencies_is_admin_only() throws Exception {
        String depBody = "{\"taskId\":\"" + TASK_ID + "\",\"dependsOn\":\"" + TASK_ID + "\",\"dependencyType\":\"FS\"}";
        for (String nonAdminToken : new String[]{outsiderToken, viewerToken, userToken, ownerToken}) {
            mockMvc.perform(post("/api/tasks/dependencies")
                            .header("Authorization", bearer(nonAdminToken))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(depBody))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/tasks/dependencies")
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(depBody))
                .andExpect(status().isOk());
        // 清理测试依赖
        mockMvc.perform(delete("/api/tasks/dependencies")
                        .param("taskId", TASK_ID)
                        .param("dependsOn", TASK_ID)
                        .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk());
    }

    // ====== QA-DEF-2：管理员降权后旧 JWT 立即失去 ROLE_ADMIN，且 JWT 具备有效期 ======

    @Test
    @DisplayName("QA-DEF-2：管理员降权为 user 后旧 JWT 立即丧失管理权限并脱敏敏感字段；过期 JWT 返回 401")
    void demoted_admin_old_jwt_immediately_loses_admin_role_and_expired_jwt_rejected() throws Exception {
        String tempAdminPhone = "13800000094";
        MvcResult created = mockMvc.perform(post("/api/members").header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"临时管理员\",\"phone\":\"" + tempAdminPhone + "\",\"password\":\"Temp1234!\",\"role\":\"admin\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String tempAdminId = readData(created).path("memberId").asText();
        String oldAdminToken = loginAndGetToken(tempAdminPhone, "Temp1234!");

        // 1. JWT 必须携带合理的过期时间（未来时间）
        assertThat(jwtUtils.getExpirationFromToken(oldAdminToken)).isInTheFuture();

        // 2. 降权前：可查看他人手机号、可访问管理员接口
        MvcResult beforeMembers = mockMvc.perform(get("/api/members/{id}", ADMIN_MEMBER_ID)
                        .header("Authorization", bearer(oldAdminToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readData(beforeMembers).path("phone").asText()).isEqualTo(ADMIN_PHONE);

        // 3. 主管理员将其降权为 user 并修改昵称
        mockMvc.perform(put("/api/members/{id}", tempAdminId).header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"user\",\"nickname\":\"已降权成员\"}"))
                .andExpect(status().isOk());

        // 4. 降权后：旧 Token 调用管理写接口立刻 403，成员敏感字段立刻脱敏，/api/auth/me 反映最新角色与昵称
        mockMvc.perform(post("/api/projects").header("Authorization", bearer(oldAdminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"降权越权项目\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/tasks/dependencies").header("Authorization", bearer(oldAdminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + TASK_ID + "\",\"dependsOn\":\"" + TASK_ID + "\"}"))
                .andExpect(status().isForbidden());

        MvcResult afterMembers = mockMvc.perform(get("/api/members/{id}", ADMIN_MEMBER_ID)
                        .header("Authorization", bearer(oldAdminToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readData(afterMembers).path("phone").isNull()).isTrue();
        assertThat(readData(afterMembers).path("email").isNull()).isTrue();

        MvcResult meRes = mockMvc.perform(get("/api/auth/me").header("Authorization", bearer(oldAdminToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readData(meRes).path("role").asText()).isEqualTo("user");
        assertThat(readData(meRes).path("nickname").asText()).isEqualTo("已降权成员");

        // 5. 已过期 JWT 应被拒绝（401）
        String expiredToken = jwtUtils.generateToken(ADMIN_MEMBER_ID, "测试管理员", "admin", -1000L);
        mockMvc.perform(get("/api/members").header("Authorization", bearer(expiredToken)))
                .andExpect(status().isUnauthorized());

        // 清理临时成员
        mockMvc.perform(delete("/api/members/{id}", tempAdminId).header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk());
    }

    // ====== QA-DEF-3：跨项目移动任务校验目标项目写权限 ======

    @Test
    @DisplayName("QA-DEF-3：PUT /api/tasks/{id} 跨项目移动到无权目标项目返回 403 且不改库")
    void cross_project_task_move_requires_target_project_edit_permission() throws Exception {
        // user 是 PRJ-T0001 的 member，但不是 PRJ-T0002 的成员
        MvcResult moveDenied = mockMvc.perform(put("/api/tasks/{id}", TASK_ID)
                        .header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + PROJECT_ID_2 + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(moveDenied)).isEqualTo(403);

        // 确认数据库未修改
        Task stored = taskMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Task>().eq("task_id", TASK_ID));
        assertThat(stored).isNotNull();
        assertThat(stored.getProjectId()).isEqualTo(PROJECT_ID);
    }

    // ====== QA-DEF-4：评论作者 userId 为纯 memberId ======

    @Test
    @DisplayName("QA-DEF-4：POST/DELETE /api/comments 落库与鉴权均使用纯 memberId 而非 LoginUser.toString()")
    void comment_uses_pure_member_id_and_enforces_author_delete() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/comments")
                        .header("Authorization", bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + TASK_ID + "\",\"content\":\"纯memberId评论\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(createRes)).isZero();
        JsonNode created = readData(createRes);
        String commentId = created.path("commentId").asText();
        assertThat(created.path("userId").asText()).isEqualTo(USER_MEMBER_ID);
        assertThat(created.path("userId").asText()).doesNotContain("LoginUser[");

        // 非作者尝试删除：评论保持存在
        mockMvc.perform(delete("/api/comments/{id}", commentId)
                        .header("Authorization", bearer(outsiderToken)))
                .andExpect(status().isOk());
        MvcResult listAfterOther = mockMvc.perform(get("/api/comments/task/{id}", TASK_ID)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterOther.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains(commentId);

        // 作者本人删除：评论被移除
        mockMvc.perform(delete("/api/comments/{id}", commentId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk());
        MvcResult listAfterAuthor = mockMvc.perform(get("/api/comments/task/{id}", TASK_ID)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterAuthor.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(commentId);
    }

    // ====== QA-DEF-5：PUT /api/members/{non-existent} 返回 404 ======

    @Test
    @DisplayName("QA-DEF-5：PUT /api/members/{non-existent} 返回与 GET 一致的 404")
    void update_non_existent_member_returns_404() throws Exception {
        MvcResult res = mockMvc.perform(put("/api/members/{id}", "non-existent-id-999")
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"ghost\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(readCode(res)).isEqualTo(404);
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(json.path("message").asText()).isEqualTo("Member not found");
    }

    // ====== 第 2 项：响应不包含密码字段 ======

    @Test
    @DisplayName("GET /api/members：任何身份都不返回 password；普通成员还看不到 phone/email")
    void member_list_has_no_password_and_sanitized_for_non_admin() throws Exception {
        MvcResult adminResult = mockMvc.perform(get("/api/members").header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk()).andReturn();
        MvcResult userResult = mockMvc.perform(get("/api/members").header("Authorization", bearer(userToken)))
                .andExpect(status().isOk()).andReturn();

        JsonNode adminData = readData(adminResult);
        JsonNode userData = readData(userResult);
        assertThat(adminData.isArray()).isTrue();
        assertThat(userData.size()).isEqualTo(adminData.size());

        for (JsonNode m : adminData) {
            assertThat(m.has("password")).as("管理员响应不应包含 password").isFalse();
        }
        assertThat(adminData.toString()).as("管理员应能看到手机号").contains(ADMIN_PHONE);

        for (JsonNode m : userData) {
            assertThat(m.has("password")).as("普通成员响应不应包含 password").isFalse();
            assertThat(m.path("phone").isNull()).as("普通成员不应看到手机号").isTrue();
            assertThat(m.path("email").isNull()).as("普通成员不应看到邮箱").isTrue();
            assertThat(m.path("memberId").asText()).isNotEmpty();
        }
        assertThat(userData.toString()).doesNotContain(ADMIN_PHONE).doesNotContain(USER_PHONE);
    }

    @Test
    @DisplayName("GET /api/members/{id} 与 /api/members/role/*：无 password，非管理员无手机号")
    void member_detail_and_role_list_sanitized() throws Exception {
        MvcResult detail = mockMvc.perform(get("/api/members/{id}", ADMIN_MEMBER_ID).header("Authorization", bearer(userToken)))
                .andExpect(status().isOk()).andReturn();
        JsonNode detailData = readData(detail);
        assertThat(detailData.has("password")).isFalse();
        assertThat(detailData.path("phone").isNull()).isTrue();

        MvcResult roleList = mockMvc.perform(get("/api/members/role/admin").header("Authorization", bearer(userToken)))
                .andExpect(status().isOk()).andReturn();
        assertThat(roleList.getResponse().getContentAsString()).doesNotContain("password");
        assertThat(readData(roleList).toString()).doesNotContain(ADMIN_PHONE);
    }

    // ====== 第 3 项：新增成员可登录、可删除，BCrypt 入库 ======

    @Test
    @DisplayName("管理员新增成员：memberId 生成、无密码回显、库内 BCrypt、可登录、可删除")
    void admin_creates_member_login_and_delete_flow() throws Exception {
        String newPhone = "13800000099";
        String newPassword = "Init1234!";

        // 创建
        MvcResult createResult = mockMvc.perform(post("/api/members").header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"新建成员\",\"phone\":\"" + newPhone + "\",\"password\":\"" + newPassword + "\",\"role\":\"user\"}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        assertThat(created.path("code").asInt()).isZero();
        JsonNode member = created.path("data");
        String newMemberId = member.path("memberId").asText();
        assertThat(newMemberId).as("memberId 必须生成").isNotBlank();
        assertThat(member.has("password")).as("创建响应不回显密码").isFalse();
        assertThat(member.path("phone").asText()).isEqualTo(newPhone);

        // 库内密码为 BCrypt 哈希而非明文
        Member stored = memberMapper.findByPhone(newPhone);
        assertThat(stored).isNotNull();
        assertThat(stored.getPassword()).startsWith("$2");
        assertThat(stored.getPassword()).isNotEqualTo(newPassword);
        assertThat(passwordEncoder.matches(newPassword, stored.getPassword())).isTrue();

        // 可登录（与登录接口同一 BCrypt 校验路径）
        String newMemberIdFromLogin = loginExpectCode(newPhone, newPassword, 0);
        assertThat(newMemberIdFromLogin).isEqualTo(newMemberId);
        // 错误密码登录失败
        loginExpectCode(newPhone, "Wrong1234!", 1);

        // 可删除（memberId 非 null，DELETE 不再打到 /api/members/null）
        mockMvc.perform(delete("/api/members/{id}", newMemberId).header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk());
        assertThat(memberMapper.findByMemberId(newMemberId)).isNull();
        loginExpectCode(newPhone, newPassword, 1);
    }

    @Test
    @DisplayName("新增成员参数校验：缺手机号/缺密码/手机号重复/非法角色 → 400")
    void member_create_validation() throws Exception {
        postMemberExpect400(adminToken, "{\"nickname\":\"无手机号\",\"password\":\"Pw123456!\"}");
        postMemberExpect400(adminToken, "{\"nickname\":\"无密码\",\"phone\":\"13800009997\"}");
        postMemberExpect400(adminToken, "{\"nickname\":\"重复手机号\",\"phone\":\"" + USER_PHONE + "\",\"password\":\"Pw123456!\"}");
        postMemberExpect400(adminToken, "{\"nickname\":\"非法角色\",\"phone\":\"13800009996\",\"password\":\"Pw123456!\",\"role\":\"superadmin\"}");
    }

    // ====== 普通成员正常操作不回归 ======

    @Test
    @DisplayName("普通成员常规读操作不受影响：项目/任务/甘特/工作日志/角色")
    void normal_member_reads_still_work() throws Exception {
        mockMvc.perform(get("/api/projects").header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/tasks/project/{p}", PROJECT_ID).header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/gantt/all").header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/work-logs").header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/members/roles").header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/members/{id}/tasks", USER_MEMBER_ID).header("Authorization", bearer(userToken))).andExpect(status().isOk());
        mockMvc.perform(get("/api/projects/{p}/my-role", PROJECT_ID).header("Authorization", bearer(userToken)))
                .andExpect(status().isOk());
    }

    // ====== 辅助 ======

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).as("种子账号应能登录").isZero();
        return body.path("data").path("token").asText();
    }

    /** 登录并断言业务码，返回响应中的 memberId（登录失败时为 null） */
    private String loginExpectCode(String phone, String password, int expectedCode) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(expectedCode);
        return expectedCode == 0 ? body.path("data").path("memberId").asText() : null;
    }

    private int readCode(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("code").asInt();
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private void putMemberExpect400(String token, String memberId, String body) throws Exception {
        MvcResult result = mockMvc.perform(put("/api/members/{id}", memberId).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest()).andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(json.path("code").asInt()).isEqualTo(400);
    }

    private void postMemberExpect400(String token, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/members").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest()).andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.path("code").asInt()).isEqualTo(400);
    }
}
