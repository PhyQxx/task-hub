package com.taskhub.ai.worklog;

import java.time.LocalDate;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkLogDraftMapperTest {
    @Test void exactScopeAndDayAreEnforcedBySql() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:work-log-draft-isolated;MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (var connection = source.getConnection(); var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE tasks(task_id VARCHAR(64), project_id VARCHAR(64), title VARCHAR(100))");
            sql.execute("CREATE TABLE task_history(id INT, task_id VARCHAR(64), operator VARCHAR(64), action VARCHAR(64), created_at TIMESTAMP)");
            sql.execute("CREATE TABLE task_work_logs(id INT, task_id VARCHAR(64), user_id VARCHAR(64), log_date DATE, today_done VARCHAR(500), tomorrow_plan VARCHAR(500), blocked_reason VARCHAR(500))");
            sql.execute("INSERT INTO tasks VALUES ('A','P','任务 A'),('B','P','任务 B'),('C','Q','任务 C')");
            sql.execute("INSERT INTO task_history VALUES (1,'A','self','update','2026-12-16 00:00:00'),(2,'A','other','update','2026-12-16 14:00:00'),(3,'A','self','update','2026-12-17 00:00:00'),(4,'C','self','create','2026-12-16 14:00:00'),(5,'B','self','create','2026-12-16 15:00:00')");
            sql.execute("INSERT INTO task_work_logs VALUES (1,'A','self','2026-12-16','可见','核对',''),(2,'B','other','2026-12-16','别人的','', ''),(3,'C','self','2026-12-16','别的项目','', '')");
        }
        var cfg = new Configuration(new Environment("isolated", new JdbcTransactionFactory(), source));
        cfg.addMapper(WorkLogDraftMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(cfg).openSession()) {
            var mapper = session.getMapper(WorkLogDraftMapper.class);
            var date = LocalDate.of(2026,12,16);
            assertEquals(0,mapper.countTask("P","C"));
            var history = mapper.history("P",null,"self",date.atStartOfDay(),date.plusDays(1).atStartOfDay());
            assertEquals(2,history.size());
            assertEquals("B",history.get(0).taskId());
            assertEquals("A",history.get(1).taskId());
            assertEquals(1,mapper.history("P","A","self",date.atStartOfDay(),date.plusDays(1).atStartOfDay()).size());
            var logs = mapper.logs("P",null,"self",date);
            assertEquals(1,logs.size());
            assertEquals("可见",logs.get(0).todayDone());
            assertTrue(mapper.logs("P","B","self",date).isEmpty());
        }
    }
}
