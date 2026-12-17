package com.taskhub.ai.weekly;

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

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-weekly;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
        "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "taskhub.ai.weekly-report-enabled=true", "taskhub.ai.weekly-report-history-zone=UTC",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@AutoConfigureMockMvc
class AiWeeklyReportIntegrationTest extends SecurityIntegrationTestBase {
    private static final Instant WEDNESDAY = Instant.parse("2026-12-16T05:00:00Z");
    private static final String DONE = "{\"from\":\"IN_PROGRESS\",\"to\":\"DONE\"}";
    private static final String AI_DONE = "{\"changes\":[{\"field\":\"progress\",\"before\":40,\"after\":100},{\"field\":\"status\",\"before\":\"BLOCKED\",\"after\":\"DONE\"}]}";
    @Autowired AiWeeklyReportService service;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired JwtUtils jwt;

    @BeforeEach void seed() {
        seedBaseData();
        db.update("DELETE FROM task_history");
        db.update("DELETE FROM tasks");
        db.update("UPDATE project_members SET role='viewer' WHERE project_id=? AND member_id=?", PROJECT_ID, VIEWER_MEMBER_ID);
        db.update("UPDATE members SET role='admin' WHERE member_id=?", ADMIN_MEMBER_ID);
    }

    @Test void boundariesShanghaiWeekAndTwoAuthoritativeFormatsOnly() {
        task("previous", PROJECT_ID, "TODO", null, null, "曾完成又重开");
        task("first", PROJECT_ID, "IN_PROGRESS", null, null, "当周重开");
        task("ai", PROJECT_ID, "DONE", null, null, "AI更新");
        task("untracked", PROJECT_ID, "DONE", null, null, "不应按当前状态猜测");
        task("lower", PROJECT_ID, "DONE", null, null, "早于下限");
        task("upper", PROJECT_ID, "DONE", null, null, "恰好到上限");
        task("outside", PROJECT_ID_2, "DONE", null, null, "其他项目");
        event("previous","status_change",DONE,"2026-12-13T15:59:59");
        event("first","status_change",DONE,"2026-12-13T16:00:00");
        event("first","status_change",DONE,"2026-12-14T01:00:00");
        event("first","status_change",DONE,"2026-12-06T16:00:00");
        event("ai","ai_update",AI_DONE,"2026-12-15T00:00:00");
        event("untracked","update","{\"status\":\"DONE\"}","2026-12-15T01:00:00");
        event("lower","status_change",DONE,"2026-12-06T15:59:59");
        event("upper","status_change",DONE,"2026-12-16T05:00:00");
        event("outside","status_change",DONE,"2026-12-15T00:00:00");
        event("deleted","status_change",DONE,"2026-12-15T00:00:00");
        var result = report(null,"team",VIEWER_MEMBER_ID,false);
        assertThat(result.weekStart()).isEqualTo("2026-12-14");
        assertThat(result.weekEnd()).isEqualTo("2026-12-20");
        assertThat(result.previousWeekStart()).isEqualTo("2026-12-07");
        assertThat(result.comparison()).isEqualTo(new AiWeeklyReportService.Comparison(2, 2));
        assertThat(result.sections().get(0).items()).extracting(AiWeeklyReportService.Item::taskId).containsExactly("first","ai");
        assertThat(result.sections().get(0).items().get(0).detail()).contains("2026-12-14");
        assertThat(result.warnings()).anyMatch(w -> w.contains("尚未结束"));
        assertThat(db.queryForObject("SELECT count(*) FROM task_history",Integer.class)).isEqualTo(10);
        assertThat(db.queryForObject("SELECT status FROM tasks WHERE task_id='first'",String.class)).isEqualTo("IN_PROGRESS");
    }

    @Test void historicalHalfOpenBoundAndNoHistoricalSnapshots() {
        task("boundary", PROJECT_ID, "BLOCKED", "2026-12-08", "不应泄露", "测试");
        event("boundary","status_change",DONE,"2026-12-13T16:00:00");
        var result = report("2026-12-07","team",OWNER_MEMBER_ID,false);
        assertThat(result.comparison().delivered()).isZero();
        assertThat(result.sections()).allMatch(s -> s.items().isEmpty());
        assertThat(result.markdown()).contains("未提供历史快照").doesNotContain("不应泄露");
    }

    @Test void currentRiskAndNextWeekBoundariesDifferentAudiences() {
        task("overdue",PROJECT_ID,"BLOCKED","2026-12-15","<b>运营说明</b>","急事 [链接](http://example.org)");
        task("today",PROJECT_ID,"TODO","2026-12-16",null,"今天");
        task("next-first",PROJECT_ID,"IN_PROGRESS","2026-12-21",null,"下周周一");
        task("next-last",PROJECT_ID,"TODO","2026-12-27",null,"下周周日");
        task("too-late",PROJECT_ID,"TODO","2026-12-28",null,"再下周");
        task("done",PROJECT_ID,"DONE","2026-12-14",null,"已完成但未记");
        var team = report(null,"team",USER_MEMBER_ID,false);
        var leadership = report(null,"leadership",USER_MEMBER_ID,false);
        assertThat(team.sections().get(1).items()).extracting(AiWeeklyReportService.Item::taskId).containsExactly("overdue");
        assertThat(team.sections().get(2).items().get(0).detail()).contains("运营说明");
        assertThat(team.sections().get(3).items()).extracting(AiWeeklyReportService.Item::taskId).containsExactly("next-first","next-last");
        assertThat(team.markdown()).contains("团队周报").doesNotContain("<b>", "[链接](");
        assertThat(leadership.markdown()).contains("管理周报").doesNotContain("运营说明");
        assertThat(leadership.sections().get(2).items().get(0).detail()).doesNotContain("运营说明");
    }

    @Test void malformedUnknownMissingAndNoOpHistoryDoNotCount() {
        task("noise",PROJECT_ID,"DONE",null,null,"噪声");
        event("noise","status_change","{\"to\":\"DONE\"}","2026-12-15T00:00:00");
        event("noise","status_change","{\"from\":\"DONE\",\"to\":\"DONE\"}","2026-12-15T00:00:01");
        event("noise","status_change",DONE+" {}","2026-12-15T00:00:02");
        event("noise","ai_update","{\"changes\":[{\"field\":\"progress\",\"before\":0,\"after\":100}]}","2026-12-15T00:00:03");
        event("noise","ai_update","bad","2026-12-15T00:00:04");
        event("noise","status_change",null,"2026-12-15T00:00:05");
        var result = report(null,"team",VIEWER_MEMBER_ID,false);
        assertThat(result.comparison().delivered()).isZero();
        assertThat(result.warnings()).anyMatch(w -> w.contains("格式无法核实"));
    }

    @Test void membershipRevocationInactiveAndAdminDemotionAreLive() {
        for (String member : List.of(VIEWER_MEMBER_ID, OWNER_MEMBER_ID, USER_MEMBER_ID))
            assertThat(report(null,"team",member,false).projectId()).isEqualTo(PROJECT_ID);
        assertThat(report(null,"team",ADMIN_MEMBER_ID,true).projectId()).isEqualTo(PROJECT_ID);
        assertThatThrownBy(() -> report(null,"team",OUTSIDER_MEMBER_ID,false)).isInstanceOf(AiWeeklyReportService.Rejected.class);
        assertThatThrownBy(() -> report(null,"team",DISABLED_MEMBER_ID,true)).isInstanceOf(AiWeeklyReportService.Rejected.class);
        db.update("UPDATE members SET role='user' WHERE member_id=?", ADMIN_MEMBER_ID);
        assertThatThrownBy(() -> report(null,"team",ADMIN_MEMBER_ID,true)).isInstanceOf(AiWeeklyReportService.Rejected.class);
        db.update("UPDATE project_members SET role='guest' WHERE project_id=? AND member_id=?",PROJECT_ID,VIEWER_MEMBER_ID);
        assertThatThrownBy(() -> report(null,"team",VIEWER_MEMBER_ID,false)).isInstanceOf(AiWeeklyReportService.Rejected.class);
    }

    @Test void strictDateAndAudienceValidation() {
        for (String bad : List.of("", "2026-12-15", "2026-12-21", "2026-13-01", "2026-12-7", "1999-12-27"))
            assertThatThrownBy(() -> report(bad,"team",USER_MEMBER_ID,false)).isInstanceOf(AiWeeklyReportService.Rejected.class);
        assertThatThrownBy(() -> report(null,"invalid",USER_MEMBER_ID,false)).isInstanceOf(AiWeeklyReportService.Rejected.class);
    }

    @Test void apiReportsCapabilityAndTypedEnvelopeWithoutWrites() throws Exception {
        String auth = "Bearer " + jwt.generateToken(VIEWER_MEMBER_ID, "viewer", "user");
        mvc.perform(get("/api/ai/capabilities").header("Authorization", auth)).andExpect(jsonPath("$.data.weeklyReport").value(true));
        task("read-only", PROJECT_ID, "TODO", null, null, "保持未修改");
        var before = db.queryForList("SELECT * FROM tasks");
        var baselineHistory = db.queryForList("SELECT * FROM task_history");
        mvc.perform(post("/api/ai/weekly-report/preview").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectId\":\"" + PROJECT_ID + "\",\"audience\":\"team\"}"))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.projectName").isString())
                .andExpect(jsonPath("$.data.sections.length()").value(4)).andExpect(jsonPath("$.data.warnings").isArray());
        assertThat(db.queryForList("SELECT * FROM tasks")).isEqualTo(before);
        assertThat(db.queryForList("SELECT * FROM task_history")).isEqualTo(baselineHistory);
    }

    @Test void capsSignalIncompleteCountsAndShorterEvidence() {
        for (int i = 0; i < 28; i++) {
            String id = "completed-" + i;
            task(id,PROJECT_ID,"DONE",null,null,"任务"+i);
            event(id,"status_change",DONE,"2026-12-14T00:00:00");
        }
        db.update("""
            INSERT INTO task_history(task_id, action, detail, created_at)
            SELECT 'completed-0','status_change',?, TIMESTAMP '2026-12-15 00:00:00'
            FROM SYSTEM_RANGE(1, 2000)
            """, DONE);
        var result = report(null,"team",USER_MEMBER_ID,false);
        assertThat(result.comparison().delivered()).isEqualTo(28);
        assertThat(result.sections().get(0).items()).hasSize(25);
        assertThat(result.warnings()).anyMatch(w -> w.contains("扫描上限")).anyMatch(w -> w.contains("只展示前"));
    }

    private AiWeeklyReportService.Report report(String week, String audience, String actor, boolean admin) {
        return service.reportAt(PROJECT_ID,week,audience,actor,admin,WEDNESDAY);
    }

    private void task(String id, String project, String status, String due, String reason, String title) {
        db.update("INSERT INTO tasks(task_id,project_id,status,end_date,blocked_reason,title) VALUES(?,?,?,?,?,?)",
                id,project,status,due == null ? null : LocalDate.parse(due),reason,title);
    }

    private void event(String id, String action, String detail, String stamp) {
        db.update("INSERT INTO task_history(task_id, action, detail, created_at) VALUES(?,?,?,?)",
                id,action,detail,LocalDateTime.parse(stamp));
    }
}
