package com.taskhub.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.entity.Member;
import com.taskhub.support.SecurityIntegrationTestBase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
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

    private String adminToken;
    private String userToken;

    @BeforeAll
    void setUpAccounts() throws Exception {
        seedBaseData();
        adminToken = loginAndGetToken(ADMIN_PHONE, TEST_PASSWORD);
        userToken = loginAndGetToken(USER_PHONE, TEST_PASSWORD);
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
    @DisplayName("管理员仍可编辑成员（现有管理功能不回归）")
    void admin_can_still_manage() throws Exception {
        mockMvc.perform(put("/api/members/{id}", USER_MEMBER_ID).header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"测试成员\",\"role\":\"user\"}"))
                .andExpect(status().isOk());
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

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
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
