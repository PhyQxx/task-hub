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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-delay;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
        "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "taskhub.ai.delay-impact-enabled=true",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@AutoConfigureMockMvc
class AiDelayImpactIntegrationTest extends SecurityIntegrationTestBase {
    @Autowired AiDelayImpactService service;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired JwtUtils jwt;

    @BeforeEach void seed() {
        seedBaseData();
        db.update("DELETE FROM task_dependencies");
        db.update("DELETE FROM tasks");
        db.update("DELETE FROM task_history");
        db.update("UPDATE project_members SET role='viewer' WHERE project_id=? AND member_id=?",PROJECT_ID,VIEWER_MEMBER_ID);
        db.update("UPDATE members SET role='admin' WHERE member_id=?",ADMIN_MEMBER_ID);
        task(TASK_ID,PROJECT_ID,"2026-12-16","2026-12-18");
        task("downstream",PROJECT_ID,"2026-12-21","2026-12-21");
        task("other-project",PROJECT_ID_2,"2026-12-28","2026-12-28");
        edge(TASK_ID,"downstream");
        edge(TASK_ID,"other-project");
        edge("other-project","downstream");
    }

    @Test void actualEndpointOnlyReportsExactProjectAndIsReadOnly() throws Exception {
        String auth = "Bearer " + jwt.generateToken(VIEWER_MEMBER_ID,"viewer","user");
        var tasks = db.queryForList("SELECT * FROM tasks ORDER BY id");
        var history = db.queryForList("SELECT * FROM task_history ORDER BY id");
        var dependencies = db.queryForList("SELECT * FROM task_dependencies ORDER BY id");
        mvc.perform(get("/api/ai/capabilities").header("Authorization",auth))
                .andExpect(jsonPath("$.data.delayImpact").value(true));
        mvc.perform(post("/api/ai/delay-impact/preview").header("Authorization",auth)
                .contentType(MediaType.APPLICATION_JSON).content(request("2")))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.source.projectedEnd").value("2026-12-22"))
                .andExpect(jsonPath("$.data.affected.length()").value(1))
                .andExpect(jsonPath("$.data.affected[0].taskId").value("downstream"))
                .andExpect(jsonPath("$.data.affected[0].viaTaskIds[0]").value(TASK_ID))
                .andExpect(jsonPath("$.data.milestones").isArray()).andExpect(jsonPath("$.data.warnings").isArray());
        assertThat(db.queryForList("SELECT * FROM tasks ORDER BY id")).isEqualTo(tasks);
        assertThat(db.queryForList("SELECT * FROM task_history ORDER BY id")).isEqualTo(history);
        assertThat(db.queryForList("SELECT * FROM task_dependencies ORDER BY id")).isEqualTo(dependencies);
    }

    @Test void rejectsOtherProjectSourceAndEnforcesLiveRole() {
        for(String member : List.of(USER_MEMBER_ID,OWNER_MEMBER_ID,VIEWER_MEMBER_ID))
            assertThat(service.preview(PROJECT_ID,TASK_ID,1,member,false).affected()).hasSize(1);
        assertThat(service.preview(PROJECT_ID,TASK_ID,1,ADMIN_MEMBER_ID,true).affected()).hasSize(1);
        assertThatThrownBy(() -> service.preview(PROJECT_ID,"other-project",1,VIEWER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiDelayImpactService.Rejected.class,e -> assertThat(e.code).isEqualTo(404));
        assertDenied(OUTSIDER_MEMBER_ID,false);
        assertDenied(DISABLED_MEMBER_ID,true);
        db.update("UPDATE members SET role='user' WHERE member_id=?",ADMIN_MEMBER_ID);
        assertDenied(ADMIN_MEMBER_ID,true);
        db.update("UPDATE project_members SET role='guest' WHERE project_id=? AND member_id=?",PROJECT_ID,VIEWER_MEMBER_ID);
        assertDenied(VIEWER_MEMBER_ID,false);
    }

    @Test void rejectsFractionsStringsOutOfRangeAndImpossibleSources() throws Exception {
        String auth = "Bearer " + jwt.generateToken(VIEWER_MEMBER_ID,"viewer","user");
        for(String bad : List.of("0","31","2.1","2.0","\"2\"","null","999999999999999"))
            mvc.perform(post("/api/ai/delay-impact/preview").header("Authorization",auth)
                    .contentType(MediaType.APPLICATION_JSON).content(request(bad))).andExpect(jsonPath("$.code").value(400));
        db.update("UPDATE tasks SET status='DONE' WHERE task_id=?",TASK_ID);
        assertThatThrownBy(() -> service.preview(PROJECT_ID,TASK_ID,1,VIEWER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiDelayImpactService.Rejected.class,e -> assertThat(e.code).isEqualTo(422));
    }

    private String request(String delay) {return "{\"projectId\":\""+PROJECT_ID+"\",\"taskId\":\""+TASK_ID+"\",\"delayWorkdays\":"+delay+"}";}
    private void task(String id,String project,String a,String b) {
        db.update("INSERT INTO tasks(task_id,project_id,title,status,start_date,end_date) VALUES (?,?,?,'TODO',?,?)",
                id,project,id,LocalDate.parse(a),LocalDate.parse(b));
    }
    private void edge(String from,String to) {
        db.update("INSERT INTO task_dependencies(task_id,depends_on,dependency_type) VALUES (?,?,'FS')",to,from);
    }
    private void assertDenied(String member,boolean admin) {
        assertThatThrownBy(() -> service.preview(PROJECT_ID,TASK_ID,1,member,admin))
                .isInstanceOfSatisfying(AiDelayImpactService.Rejected.class,e -> assertThat(e.code).isEqualTo(403));
    }
}
