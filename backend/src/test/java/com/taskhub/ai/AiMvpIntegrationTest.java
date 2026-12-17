package com.taskhub.ai;

import com.taskhub.support.SecurityIntegrationTestBase;
import com.taskhub.util.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:taskhub-ai-mvp;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl",
        "taskhub.ai.worklog-enabled=true",
        "taskhub.ai.risk-enabled=true",
        "taskhub.ai.copilot-enabled=true",
        "TASKHUB_AI_MODEL_ENABLED=false",
        "TASKHUB_AI_WORKLOG_MODEL_ENABLED=false"
})
@AutoConfigureMockMvc
class AiMvpIntegrationTest extends SecurityIntegrationTestBase {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtUtils jwt;

    @BeforeEach
    void seed() {
        seedBaseData();
    }

    private String token(String memberId, String role) {
        return "Bearer " + jwt.generateToken(memberId, "fixture", role);
    }

    @Test
    void authAndProjectPermissionsAreEnforcedBeforeUse() throws Exception {
        mvc.perform(get("/api/ai/capabilities")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/ai/capabilities").header("Authorization", token(USER_MEMBER_ID, "user")))
                .andExpect(jsonPath("$.data.workLogDraft").value(true))
                .andExpect(jsonPath("$.data.projectRisk").value(true));
        mvc.perform(get("/api/ai/projects/{projectId}/risk-scan", PROJECT_ID)
                .header("Authorization", token(OUTSIDER_MEMBER_ID, "user")))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(post("/api/ai/work-logs/draft")
                .header("Authorization", token(VIEWER_MEMBER_ID, "user"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectId\":\"" + PROJECT_ID + "\",\"logDate\":\"2026-12-16\"}"))
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void ruleDraftIsGroundedAndNoWorkLogIsWritten() throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM task_work_logs", Integer.class);
        jdbc.update("INSERT INTO task_history (task_id, operator, action, detail, created_at) VALUES (?, ?, ?, ?, ?)",
                TASK_ID, USER_MEMBER_ID, "update", "{}", LocalDateTime.parse("2026-12-16T10:00:00"));
        mvc.perform(post("/api/ai/work-logs/draft")
                .header("Authorization", token(USER_MEMBER_ID, "user"))
                .header("X-User-Id", OUTSIDER_MEMBER_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectId\":\"" + PROJECT_ID + "\",\"taskId\":\"" + TASK_ID + "\",\"logDate\":\"2026-12-16\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.mode").value("rules"))
                .andExpect(jsonPath("$.data.sources[0].taskId").value(TASK_ID))
                .andExpect(jsonPath("$.data.tomorrowPlan").value(""));
        int after = jdbc.queryForObject("SELECT COUNT(*) FROM task_work_logs", Integer.class);
        assertThat(after).isEqualTo(before);
    }

    @Test
    void projectViewerGetsOnlyTheAuthorizedRiskReport() throws Exception {
        mvc.perform(get("/api/ai/projects/{projectId}/risk-scan", PROJECT_ID)
                .header("Authorization", token(VIEWER_MEMBER_ID, "user")))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.projectId").value(PROJECT_ID))
                .andExpect(jsonPath("$.data.items").isArray());
    }
    @Test
    void authenticatedCopilotFinishesAsyncWithVisibleEventsOnly() throws Exception {
        var request = mvc.perform(post("/api/ai/projects/{projectId}/copilot/stream", PROJECT_ID)
                .header("Authorization", token(VIEWER_MEMBER_ID, "user"))
                .accept(MediaType.TEXT_EVENT_STREAM)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"有哪些阻塞任务？\"}"))
                .andExpect(request().asyncStarted()).andReturn();
        request.getAsyncResult(5000);
        var response = mvc.perform(asyncDispatch(request)).andExpect(status().isOk()).andReturn();
        assertThat(response.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("event:status", "event:text", "event:result")
                .doesNotContain("reasoning_content");
    }

}
