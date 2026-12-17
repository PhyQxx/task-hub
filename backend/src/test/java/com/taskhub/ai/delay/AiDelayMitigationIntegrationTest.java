package com.taskhub.ai.delay;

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
import java.time.temporal.TemporalAdjusters;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:ai-mitigation;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
    "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql",
    "taskhub.ai.delay-impact-enabled=true","taskhub.ai.delay-mitigation-enabled=true",
    "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@AutoConfigureMockMvc
class AiDelayMitigationIntegrationTest extends SecurityIntegrationTestBase {
    @Autowired JdbcTemplate db;
    @Autowired AiDelayMitigationService service;
    @Autowired MockMvc mvc;
    @Autowired JwtUtils jwt;
    LocalDate monday;

    @BeforeEach void seed() {
        seedBaseData();
        monday=LocalDate.now(ZoneId.of("Asia/Shanghai")).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        db.update("DELETE FROM task_dependencies");
        db.update("DELETE FROM tasks");
        db.update("DELETE FROM task_history");
        db.update("UPDATE members SET weekly_capacity=10 WHERE member_id=?",USER_MEMBER_ID);
        db.update("UPDATE members SET weekly_capacity=50 WHERE member_id=?",OWNER_MEMBER_ID);
        task(TASK_ID,PROJECT_ID,null,monday.minusDays(4),monday.minusDays(3),false,0);
        task("eligible",PROJECT_ID,USER_MEMBER_ID,monday,monday.plusDays(3),false,10);
        task("milestone",PROJECT_ID,null,monday.plusDays(4),monday.plusDays(4),true,0);
        task("unrelated",PROJECT_ID,USER_MEMBER_ID,monday.plusDays(1),monday.plusDays(1),false,0);
        task("outside",PROJECT_ID_2,OWNER_MEMBER_ID,null,null,false,10);
        edge(TASK_ID,"eligible");
        edge("eligible","milestone");
        edge(TASK_ID,"unrelated");
        edge("eligible","outside");
    }

    @Test void capacityModelIsMatchedAndCanReportEqualOrWorse() {
        var faster=preview();
        assertThat(faster.conclusive()).as(faster.warnings().toString()).isTrue();
        assertThat(faster.remainingHours()).isEqualTo(10d);
        assertThat(faster.baselineEnd()).isEqualTo(monday.plusWeeks(1));
        assertThat(faster.mitigatedEnd()).isEqualTo(monday.plusDays(1));
        assertThat(faster.milestones().get(0).mitigatedDate()).isEqualTo(monday.plusDays(4));
        assertThat(faster.milestones().get(0).baselineDate()).isEqualTo(monday.plusDays(8));
        assertThat(faster.loads()).hasSize(2);
        db.update("UPDATE members SET weekly_capacity=10 WHERE member_id=?",OWNER_MEMBER_ID);
        var same=preview();
        assertThat(same.conclusive()).as(same.warnings().toString()).isTrue();
        assertThat(same.mitigatedEnd()).isEqualTo(same.baselineEnd());
        db.update("UPDATE members SET weekly_capacity=5 WHERE member_id=?",OWNER_MEMBER_ID);
        var slower=preview();
        assertThat(slower.conclusive()).as(slower.warnings().toString()).isTrue();
        assertThat(slower.mitigatedEnd()).isAfter(slower.baselineEnd());
    }

    @Test void competingWorkAndMissingEffortOrCapacityCannotBeIgnored() {
        task("known-load",PROJECT_ID,OWNER_MEMBER_ID,monday.plusDays(1),monday.plusDays(1),false,10);
        var occupied=preview();
        assertThat(occupied.conclusive()).as(occupied.warnings().toString()).isTrue();
        assertThat(occupied.mitigatedEnd()).isEqualTo(monday.plusDays(2));
        db.update("UPDATE tasks SET estimated_hours=NULL WHERE task_id='known-load'");
        assertThat(preview().conclusive()).isFalse();
        db.update("UPDATE tasks SET estimated_hours=10,start_date=NULL WHERE task_id='known-load'");
        assertThat(preview().conclusive()).isFalse();
        db.update("DELETE FROM tasks WHERE task_id='known-load'");
        db.update("UPDATE members SET weekly_capacity=NULL WHERE member_id=?",USER_MEMBER_ID);
        assertThat(preview().conclusive()).isFalse();
    }

    @Test void milestoneMarkersDoNotConsumeCapacityAndUnknownDependenciesFailClosed() {
        db.update("UPDATE tasks SET estimated_hours=NULL,actual_hours=NULL,assignee_id=? WHERE task_id='milestone'",OWNER_MEMBER_ID);
        var marker=preview();
        assertThat(marker.conclusive()).as(marker.warnings().toString()).isTrue();
        task("unknown-parent",PROJECT_ID,null,null,null,false,0);
        edge("unknown-parent","eligible");
        assertThat(preview().conclusive()).isFalse();
        db.update("DELETE FROM task_dependencies WHERE depends_on='unknown-parent'");
        db.update("UPDATE tasks SET estimated_hours=100000 WHERE task_id='eligible'");
        var over=preview();
        assertThat(over.conclusive()).isFalse();
        assertThat(over.baselineEnd()).isNull();
        assertThat(over.mitigatedEnd()).isNull();
    }

    @Test void optionsContainOnlyEligibleTasksAndProjectStaff() {
        var options=service.options(PROJECT_ID,TASK_ID,1,USER_MEMBER_ID,false);
        assertThat(options.tasks()).extracting(AiDelayMitigationService.CandidateTask::taskId).containsExactly("eligible");
        assertThat(options.members()).extracting(AiDelayMitigationService.Member::memberId)
                .containsExactlyInAnyOrder(USER_MEMBER_ID,OWNER_MEMBER_ID);
        db.update("UPDATE tasks SET progress=1 WHERE task_id='eligible'");
        assertThat(service.options(PROJECT_ID,TASK_ID,1,USER_MEMBER_ID,false).tasks()).isEmpty();
    }

    @Test void actualHttpAuthorizationScopeGatesAndReadOnly() throws Exception {
        var taskRows=db.queryForList("SELECT * FROM tasks ORDER BY id");
        var edgeRows=db.queryForList("SELECT * FROM task_dependencies ORDER BY id");
        mvc.perform(get("/api/ai/capabilities").header("Authorization",auth(USER_MEMBER_ID)))
                .andExpect(jsonPath("$.data.delayMitigation").value(true));
        mvc.perform(post("/api/ai/delay-impact/mitigation/options").header("Authorization",auth(OWNER_MEMBER_ID))
                .contentType(MediaType.APPLICATION_JSON).content(payload(OWNER_MEMBER_ID)))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.tasks[0].taskId").value("eligible"));
        mvc.perform(post("/api/ai/delay-impact/mitigation/preview").header("Authorization",auth(USER_MEMBER_ID))
                .contentType(MediaType.APPLICATION_JSON).content(payload(OWNER_MEMBER_ID)))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.conclusive").value(true))
                .andExpect(jsonPath("$.data.milestones[0].taskId").value("milestone"));
        for(String blocked:new String[]{VIEWER_MEMBER_ID,OUTSIDER_MEMBER_ID}) {
            mvc.perform(post("/api/ai/delay-impact/mitigation/options").header("Authorization",auth(blocked))
                    .contentType(MediaType.APPLICATION_JSON).content(payload(OWNER_MEMBER_ID)))
                    .andExpect(jsonPath("$.code").value(403));
            mvc.perform(post("/api/ai/delay-impact/mitigation/preview").header("Authorization",auth(blocked))
                    .contentType(MediaType.APPLICATION_JSON).content(payload(OWNER_MEMBER_ID)))
                    .andExpect(jsonPath("$.code").value(403));
        }
        mvc.perform(post("/api/ai/delay-impact/mitigation/preview").header("Authorization",auth(USER_MEMBER_ID))
                .contentType(MediaType.APPLICATION_JSON).content(payload(VIEWER_MEMBER_ID)))
                .andExpect(jsonPath("$.code").value(422));
        assertThat(db.queryForList("SELECT * FROM tasks ORDER BY id")).isEqualTo(taskRows);
        assertThat(db.queryForList("SELECT * FROM task_dependencies ORDER BY id")).isEqualTo(edgeRows);
        assertThat(db.queryForList("SELECT * FROM task_history")).isEmpty();
    }

    private AiDelayMitigationService.Preview preview() {
        return service.preview(PROJECT_ID,TASK_ID,1,"eligible",OWNER_MEMBER_ID,USER_MEMBER_ID,false);
    }
    private String auth(String id) {return "Bearer "+jwt.generateToken(id,"test","user");}
    private String payload(String member) {return "{\"projectId\":\""+PROJECT_ID+"\",\"taskId\":\""+TASK_ID
            +"\",\"delayWorkdays\":1,\"targetTaskId\":\"eligible\",\"newAssigneeId\":\""+member+"\"}";}
    private void edge(String from,String to) {db.update("INSERT INTO task_dependencies(task_id,depends_on,dependency_type) VALUES (?,?,'FS')",to,from);}
    private void task(String id,String project,String owner,LocalDate start,LocalDate end,boolean milestone,int estimate) {
        db.update("""
            INSERT INTO tasks(task_id,project_id,assignee_id,title,status,start_date,end_date,
            is_milestone,milestone_date,estimated_hours,actual_hours,progress)
            VALUES (?,?,?,?,'TODO',?,?,?,?,?,0,0)
            """,id,project,owner,id,start,end,milestone?1:0,milestone?end:null,estimate);
    }
}
