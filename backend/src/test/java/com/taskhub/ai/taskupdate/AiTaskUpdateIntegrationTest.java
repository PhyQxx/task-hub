package com.taskhub.ai.taskupdate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.dto.TaskUpdateDTO;
import com.taskhub.service.TaskService;
import com.taskhub.support.SecurityIntegrationTestBase;
import com.taskhub.ws.GanttWebSocketHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.*;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-progress;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
        "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql",
        "taskhub.ai.task-update-enabled=true",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@AutoConfigureMockMvc
class AiTaskUpdateIntegrationTest extends SecurityIntegrationTestBase {
    @Autowired AiTaskUpdateService service;
    @Autowired TaskService tasks;
    @Autowired JdbcTemplate db;
    @Autowired DataSource dataSource;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockBean GanttWebSocketHandler ws;

    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("sql/20261217_ai_task_update_drafts.sql")).execute(dataSource);
        seedBaseData();
        db.update("DELETE FROM ai_task_update_drafts");
        db.update("DELETE FROM task_history WHERE task_id=?", TASK_ID);
        db.update("DELETE FROM tasks WHERE task_id IN ('TT-PROG-ALT','TT-PROG-OUT')");
        db.update("UPDATE project_members SET role='member' WHERE project_id=? AND member_id=?", PROJECT_ID, USER_MEMBER_ID);
        db.update("UPDATE tasks SET title='快捷填报开发', description='existing',project_id=?,progress=26,status='IN_PROGRESS',blocked_reason=NULL WHERE task_id=?",
                PROJECT_ID, TASK_ID);
        clearInvocations(ws);
    }

    @Test void candidateSelectionAndConfirmWriteExactlyOnce() {
        var preview = service.preview(PROJECT_ID, "把「快捷填报」的进度更新到 60%", null, USER_MEMBER_ID, false);
        assertThat(preview.draftId()).isNull();
        assertThat(preview.candidates()).extracting(AiTaskUpdateService.Candidate::taskId).containsExactly(TASK_ID);
        var draft = service.preview(PROJECT_ID, "把「快捷填报」的进度更新到 60%", TASK_ID, USER_MEMBER_ID, false);
        assertThat(draft.changes()).containsExactly(new AiTaskUpdateService.Change("progress",26,60));
        assertThat(progress()).isEqualTo(26);
        assertThat(historyCount()).isZero();
        verifyNoInteractions(ws);
        var receipt = service.commit(draft.draftId(), USER_MEMBER_ID, false);
        assertThat(service.commit(draft.draftId(), USER_MEMBER_ID, false)).isEqualTo(receipt);
        assertThat(progress()).isEqualTo(60);
        assertThat(historyCount()).isEqualTo(1);
        verify(ws,times(1)).broadcastTaskUpdate(eq(PROJECT_ID),eq(TASK_ID),eq(Map.of("progress",60)),eq(USER_MEMBER_ID));
    }

    @Test void blockedUpdatesAndExplicitClearingAreAudited() {
        var d = service.preview(PROJECT_ID, "进度改为 60%，目前卡在导出接口", TASK_ID, USER_MEMBER_ID, false);
        assertThat(d.changes()).extracting(AiTaskUpdateService.Change::field).containsExactly("progress","status","blockedReason");
        service.commit(d.draftId(), USER_MEMBER_ID,false);
        assertThat(tasks.getById(TASK_ID).getBlockedReason()).isEqualTo("导出接口");
        var clear = service.preview(PROJECT_ID, "清除阻塞说明，恢复进行中",TASK_ID,USER_MEMBER_ID,false);
        service.commit(clear.draftId(),USER_MEMBER_ID,false);
        assertThat(tasks.getById(TASK_ID).getBlockedReason()).isNull();
        assertThat(tasks.getById(TASK_ID).getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(progress()).isEqualTo(60);
    }

    @Test void ambiguousAndCrossProjectNeverCreateDraft() {
        db.update("INSERT INTO tasks(task_id,project_id,title,progress,status) VALUES(?,?,?,?,?)", "TT-PROG-ALT",PROJECT_ID,"快捷填报开发",26,"IN_PROGRESS");
        db.update("INSERT INTO tasks(task_id,project_id,title,progress,status) VALUES(?,?,?,?,?)", "TT-PROG-OUT",PROJECT_ID_2,"快捷填报开发",26,"IN_PROGRESS");
        var ask = service.preview(PROJECT_ID, "快捷填报开发进度 60%", null, USER_MEMBER_ID, false);
        assertThat(ask.draftId()).isNull();
        assertThat(ask.candidates()).extracting(AiTaskUpdateService.Candidate::taskId).containsExactlyInAnyOrder(TASK_ID,"TT-PROG-ALT");
        assertThatThrownBy(() -> service.preview(PROJECT_ID,"进度 60%","TT-PROG-OUT",ADMIN_MEMBER_ID,true))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(404));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM ai_task_update_drafts",Integer.class)).isZero();
    }

    @Test void permissionAndExpiryAreRechecked() {
        assertThatThrownBy(() -> service.preview(PROJECT_ID,"进度 60%",TASK_ID,VIEWER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(403));
        var d=service.preview(PROJECT_ID,"进度 60%",TASK_ID,USER_MEMBER_ID,false);
        assertThatThrownBy(() -> service.commit(d.draftId(),OWNER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(404));
        db.update("UPDATE project_members SET role='viewer' WHERE project_id=? AND member_id=?",PROJECT_ID,USER_MEMBER_ID);
        assertThatThrownBy(() -> service.commit(d.draftId(),USER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(403));
        db.update("UPDATE project_members SET role='member' WHERE project_id=? AND member_id=?",PROJECT_ID,USER_MEMBER_ID);
        db.update("UPDATE ai_task_update_drafts SET expires_at=? WHERE draft_id=?",Timestamp.from(Instant.EPOCH),d.draftId());
        assertThatThrownBy(() -> service.commit(d.draftId(),USER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(410));
        assertThat(progress()).isEqualTo(26);
    }

    @Test void ordinaryEditInvalidatesExistingPreviewEvenWithUnchangedTimestamp() {
        var draft=service.preview(PROJECT_ID,"进度 60%",TASK_ID,USER_MEMBER_ID,false);
        var prev=tasks.getById(TASK_ID).getUpdatedAt();
        var update=new TaskUpdateDTO();
        update.setTitle("另一个成员修改了标题");
        tasks.update(TASK_ID,update,OWNER_MEMBER_ID);
        db.update("UPDATE tasks SET updated_at=? WHERE task_id=?",prev,TASK_ID);
        assertThatThrownBy(() -> service.commit(draft.draftId(),USER_MEMBER_ID,false))
                .isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class, e->assertThat(e.code).isEqualTo(409));
        assertThat(progress()).isEqualTo(26);
        assertThat(tasks.getById(TASK_ID).getTitle()).isEqualTo("另一个成员修改了标题");
    }

    @Test void simultaneousOrdinaryEditAndAiConfirmationNeverOverwritesEitherField() throws Exception {
        var draft=service.preview(PROJECT_ID,"进度 60%",TASK_ID,USER_MEMBER_ID,false);
        var workers=Executors.newFixedThreadPool(2);
        var ready=new CountDownLatch(2);
        try (var blocker=dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var lock=blocker.prepareStatement("SELECT id FROM tasks WHERE task_id=? FOR UPDATE")) {
                lock.setString(1,TASK_ID);
                try (var locked=lock.executeQuery()) { assertThat(locked.next()).isTrue(); }
            }
            var human=workers.submit(()->{
                var update=new TaskUpdateDTO();
                update.setDescription("parallel ordinary edit");
                ready.countDown();
                return tasks.update(TASK_ID,update,OWNER_MEMBER_ID);
            });
            var ai=workers.submit(()->{
                ready.countDown();
                try { service.commit(draft.draftId(),USER_MEMBER_ID,false); return true; }
                catch(AiTaskUpdateService.Rejected e) { assertThat(e.code).isEqualTo(409); return false; }
            });
            assertThat(ready.await(3,TimeUnit.SECONDS)).isTrue();
            blocker.commit();
            human.get(5,TimeUnit.SECONDS);
            boolean applied=ai.get(5,TimeUnit.SECONDS);
            assertThat(tasks.getById(TASK_ID).getDescription()).isEqualTo("parallel ordinary edit");
            assertThat(progress()).isEqualTo(applied?60:26);
            assertThat(historyCount()).isEqualTo(applied?1:0);
        } finally { workers.shutdownNow(); }
    }

    @Test void simultaneousCommitsReturnOneReceiptAndOneBroadcast() throws Exception {
        var draft=service.preview(PROJECT_ID,"进度 60%",TASK_ID,USER_MEMBER_ID,false);
        ExecutorService e=Executors.newFixedThreadPool(2);
        var go=new CountDownLatch(1);
        Callable<AiTaskUpdateService.Receipt> action=()->{go.await();return service.commit(draft.draftId(),USER_MEMBER_ID,false);};
        try {
            var first=e.submit(action); var second=e.submit(action);
            go.countDown();
            assertThat(first.get(5,TimeUnit.SECONDS)).isEqualTo(second.get(5,TimeUnit.SECONDS));
        } finally { e.shutdownNow(); }
        assertThat(historyCount()).isEqualTo(1);
        verify(ws,times(1)).broadcastTaskUpdate(eq(PROJECT_ID),eq(TASK_ID),anyMap(),eq(USER_MEMBER_ID));
    }

    @Test void auditFailureRollsBackTaskReceiptAndBroadcast() {
        var draft=service.preview(PROJECT_ID,"进度 60%",TASK_ID,USER_MEMBER_ID,false);
        db.execute("ALTER TABLE task_history ADD CONSTRAINT reject_ai_update CHECK (action <> 'ai_update')");
        try {
            assertThatThrownBy(()->service.commit(draft.draftId(),USER_MEMBER_ID,false)).isInstanceOf(RuntimeException.class);
            assertThat(progress()).isEqualTo(26);
            assertThat(db.queryForObject("SELECT receipt_json FROM ai_task_update_drafts WHERE draft_id=?",String.class,draft.draftId())).isNull();
            verifyNoInteractions(ws);
        } finally { db.execute("ALTER TABLE task_history DROP CONSTRAINT reject_ai_update"); }
        assertThat(service.commit(draft.draftId(),USER_MEMBER_ID,false).taskId()).isEqualTo(TASK_ID);
    }

    @Test void malformedPhrasesDoNotProduceDraftOrExternalWork() {
        for (String bad : new String[]{"差不多了","80%，60%","已完成，进度 80%","进度 101%","进度 12.5%","修改负责人为张三","进度 60%，改截止日到明天"}) {
            assertThatThrownBy(() -> service.preview(PROJECT_ID,bad,TASK_ID,USER_MEMBER_ID,false))
                    .as(bad).isInstanceOfSatisfying(AiTaskUpdateService.Rejected.class,e->assertThat(e.code).isEqualTo(400));
        }
        assertThat(progress()).isEqualTo(26);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM ai_task_update_drafts",Integer.class)).isZero();
    }

    @Test void actualHttpRouteAndCapabilityWorkWithExistingAuth() throws Exception {
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("phone",USER_PHONE,"password",TEST_PASSWORD)))).andReturn();
        var auth = "Bearer "+json.readTree(login.getResponse().getContentAsByteArray()).path("data").path("token").asText();
        mvc.perform(get("/api/ai/capabilities").header("Authorization",auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.taskUpdate").value(true));
        var response=mvc.perform(post("/api/ai/task-updates/preview").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("projectId",PROJECT_ID,"taskId",TASK_ID,"text","进度 60%"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.changes[0].after").value(60)).andReturn();
        String draft=json.readTree(response.getResponse().getContentAsByteArray()).path("data").path("draftId").asText();
        mvc.perform(post("/api/ai/task-updates/{draftId}/commit",draft).header("Authorization",auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.taskId").value(TASK_ID));
        assertThat(progress()).isEqualTo(60);
    }

    private int progress() { return tasks.getById(TASK_ID).getProgress(); }
    private int historyCount() {
        return db.queryForObject("SELECT COUNT(*) FROM task_history WHERE task_id=? AND action='ai_update'",Integer.class,TASK_ID);
    }
}
