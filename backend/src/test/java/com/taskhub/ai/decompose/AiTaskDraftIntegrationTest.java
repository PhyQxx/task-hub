package com.taskhub.ai.decompose;

import com.taskhub.support.SecurityIntegrationTestBase;
import com.taskhub.util.TaskIdGenerator;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
 "spring.datasource.url=jdbc:h2:mem:ai-decompose;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
 "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
 "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:schema-h2.sql",
 "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
class AiTaskDraftIntegrationTest extends SecurityIntegrationTestBase {
 @Autowired JdbcTemplate db;
 @Autowired AiTaskDraftService service;
 @MockBean TaskIdGenerator generator;
 static final AtomicInteger SEQ=new AtomicInteger();

 @BeforeEach void seed() {
   seedBaseData();
   db.execute("""
     CREATE TABLE IF NOT EXISTS ai_task_drafts(
     draft_id VARCHAR(36) PRIMARY KEY, project_id VARCHAR(64) NOT NULL, actor_id VARCHAR(64) NOT NULL,
     project_revision VARCHAR(48) NOT NULL, expires_at TIMESTAMP NOT NULL,
     task_snapshot TEXT NOT NULL, committed_ids TEXT NULL)
     """);
   when(generator.nextTaskId()).thenAnswer(i -> "TT-DRAFT-TEST-" + SEQ.incrementAndGet());
 }

 @Test void previewIsReadOnlyForTasksAndCommitReplaysReceipt() {
   int count = taskCount();
   var draft = service.preview(PROJECT_ID, "1. 核对数据\n2. 更新图表", USER_MEMBER_ID, false);
   assertThat(taskCount()).isEqualTo(count);
   assertThat(draft.mode()).isEqualTo("rules");
   assertThat(draft.tasks()).extracting(AiTaskDraftService.DraftTask::title).containsExactly("核对数据","更新图表");
   assertThatThrownBy(() -> service.commit(draft.draftId(), OWNER_MEMBER_ID, false))
       .isInstanceOf(AiTaskDraftService.Rejected.class);
   var receipt = service.commit(draft.draftId(), USER_MEMBER_ID, false);
   assertThat(receipt.taskIds()).hasSize(2);
   assertThat(service.commit(draft.draftId(), USER_MEMBER_ID, false)).isEqualTo(receipt);
   assertThat(taskCount()).isEqualTo(count+2);
 }

 @Test void failedSecondInsertRollsBackBothTasksAndLeavesDraftRetryable() {
   int count=taskCount();
   var draft=service.preview(PROJECT_ID,"核对资料；整理报告",USER_MEMBER_ID,false);
   when(generator.nextTaskId()).thenReturn("TT-ROLLBACK-ONLY",TASK_ID);
   assertThatThrownBy(() -> service.commit(draft.draftId(),USER_MEMBER_ID,false)).isInstanceOf(RuntimeException.class);
   assertThat(taskCount()).isEqualTo(count);
   when(generator.nextTaskId()).thenAnswer(i -> "TT-DRAFT-TEST-" + SEQ.incrementAndGet());
   assertThat(service.commit(draft.draftId(),USER_MEMBER_ID,false).taskIds()).hasSize(2);
 }

 @Test void viewerOutsideAndExpiredDraftDoNotWrite() {
   assertThatThrownBy(() -> service.preview(PROJECT_ID,"测试",VIEWER_MEMBER_ID,false))
      .isInstanceOf(AiTaskDraftService.Rejected.class);
   assertThatThrownBy(() -> service.preview(PROJECT_ID_2,"测试",USER_MEMBER_ID,false))
      .isInstanceOf(AiTaskDraftService.Rejected.class);
   var draft=service.preview(PROJECT_ID,"调用检查",USER_MEMBER_ID,false);
   db.update("UPDATE ai_task_drafts SET expires_at = ? WHERE draft_id = ?", java.sql.Timestamp.from(java.time.Instant.EPOCH), draft.draftId());
   int count=taskCount();
   assertThatThrownBy(() -> service.commit(draft.draftId(),USER_MEMBER_ID,false))
      .isInstanceOf(AiTaskDraftService.Rejected.class);
   assertThat(taskCount()).isEqualTo(count);
 }

 @Test void cycleAndNonAdminDependenciesRejected() {
   var first = new AiTaskDraftService.DraftTask("T1","A",null,null,null,null,null,null,java.util.List.of("T2"));
   var second = new AiTaskDraftService.DraftTask("T2","B",null,null,null,null,null,null,java.util.List.of("T1"));
   assertThatThrownBy(() -> AiTaskDraftService.validate(java.util.List.of(first,second),true))
       .isInstanceOf(AiTaskDraftService.Rejected.class);
   assertThatThrownBy(() -> AiTaskDraftService.validate(java.util.List.of(first,second),false))
       .isInstanceOf(AiTaskDraftService.Rejected.class);
 }

 @Test void concurrentConfirmProducesOneBatch() throws Exception {
   int before=taskCount();
   var draft=service.preview(PROJECT_ID,"并发复核",USER_MEMBER_ID,false);
   var threads=java.util.concurrent.Executors.newFixedThreadPool(2);
   var start=new java.util.concurrent.CountDownLatch(1);
   java.util.concurrent.Callable<AiTaskDraftService.Receipt> request=() -> {
     start.await();
     return service.commit(draft.draftId(),USER_MEMBER_ID,false);
   };
   try {
     var first=threads.submit(request);
     var second=threads.submit(request);
     start.countDown();
     assertThat(first.get(5,java.util.concurrent.TimeUnit.SECONDS))
         .isEqualTo(second.get(5,java.util.concurrent.TimeUnit.SECONDS));
     assertThat(taskCount()).isEqualTo(before+1);
   } finally {
     threads.shutdownNow();
   }
 }

 @Test void changedProjectRevisionRequiresNewPreview() {
   var draft=service.preview(PROJECT_ID,"检查项目版本",USER_MEMBER_ID,false);
   int before=taskCount();
   db.update("UPDATE projects SET updated_at=? WHERE project_id=?", java.sql.Timestamp.valueOf("2026-12-01 09:00:00"), PROJECT_ID);
   assertThatThrownBy(() -> service.commit(draft.draftId(),USER_MEMBER_ID,false))
       .isInstanceOfSatisfying(AiTaskDraftService.Rejected.class, error -> assertThat(error.code).isEqualTo(409));
   assertThat(taskCount()).isEqualTo(before);
 }

 private int taskCount() { return db.queryForObject("SELECT COUNT(*) FROM tasks", Integer.class); }
    @org.junit.jupiter.api.Test
    void ruleFallbackTreatsHeadingAsContextForNumberedList() {
        org.assertj.core.api.Assertions.assertThat(AiTaskDraftService.rules("示例项目\n1、整理材料\n2、核对交付\n3、记录结果"))
            .extracting(AiTaskDraftService.DraftTask::title)
            .containsExactly("整理材料","核对交付","记录结果");
        org.assertj.core.api.Assertions.assertThat(AiTaskDraftService.rules("启动项目\n整理材料"))
            .extracting(AiTaskDraftService.DraftTask::title).containsExactly("启动项目","整理材料");
    }
}
