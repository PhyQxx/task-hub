package com.taskhub.ai.schedule;

import com.taskhub.support.SecurityIntegrationTestBase;
import com.taskhub.util.JwtUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.DayOfWeek;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:ai-schedule;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
    "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql,classpath:db/migration/ai_schedule_receipts.sql",
    "taskhub.ai.schedule-enabled=true",
    "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@AutoConfigureMockMvc
class AiScheduleIntegrationTest extends SecurityIntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtUtils jwt;

    private String action(String verb,String project) {return "/api/ai/projects/"+project+"/schedule-"+verb;}
    private String token(String id,String role) {return "Bearer "+jwt.generateToken(id,"synthetic",role);}

    @Test
    void previewDoesNotWriteAndCommitIsAtomicIdempotentAndStaleSafe() throws Exception {
        seedBaseData();
        var begin=LocalDate.now(AiScheduleService.ZONE).plusWeeks(1).with(DayOfWeek.MONDAY);
        jdbc.update("UPDATE tasks SET assignee_id=NULL, estimated_hours=3, start_date=?, end_date=?, status='TODO' WHERE task_id=?",
                   begin,begin.plusDays(4),TASK_ID);
        jdbc.update("UPDATE members SET weekly_capacity=40 WHERE weekly_capacity IS NULL");
        String body="{\"taskIds\":[\""+TASK_ID+"\"]}", admin=token(ADMIN_MEMBER_ID,"admin");
        mvc.perform(post(action("preview",PROJECT_ID)).header("Authorization",token(OWNER_MEMBER_ID,"user"))
                   .contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(post(action("preview",PROJECT_ID_2)).header("Authorization",admin)
                   .contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(404));
        String answer=mvc.perform(post(action("preview",PROJECT_ID)).header("Authorization",admin)
                   .contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(0))
                   .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var data=json.readTree(answer).path("data");
        String preview=data.path("previewId").asText();
        assertThat(data.path("items").get(0).path("assigneeId").asText("")).isNotEmpty();
        assertThat(jdbc.queryForObject("SELECT assignee_id FROM tasks WHERE task_id=?",String.class,TASK_ID)).isNull();
        String confirm="{\"previewId\":\""+preview+"\"}";
        for(int i=0;i<2;i++) mvc.perform(post(action("commit",PROJECT_ID)).header("Authorization",admin)
                   .contentType("application/json").content(confirm)).andExpect(jsonPath("$.data.taskIds[0]").value(TASK_ID));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_schedule_receipts",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM task_history WHERE task_id=?",Integer.class,TASK_ID)).isEqualTo(1);
        answer=mvc.perform(post(action("preview",PROJECT_ID)).header("Authorization",admin)
                   .contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(0))
                   .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        preview=json.readTree(answer).at("/data/previewId").asText();
        jdbc.update("UPDATE tasks SET estimated_hours=4 WHERE task_id=?",TASK_ID);
        mvc.perform(post(action("commit",PROJECT_ID)).header("Authorization",admin)
                   .contentType("application/json").content("{\"previewId\":\""+preview+"\"}"))
                   .andExpect(jsonPath("$.code").value(409));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_schedule_receipts",Integer.class)).isEqualTo(1);
    }
}
