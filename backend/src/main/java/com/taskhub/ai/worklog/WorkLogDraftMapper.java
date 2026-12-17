package com.taskhub.ai.worklog;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface WorkLogDraftMapper {
    @Select("""
        SELECT COUNT(*) FROM tasks WHERE project_id = #{projectId} AND task_id = #{taskId}
        """)
    int countTask(@Param("projectId") String projectId, @Param("taskId") String taskId);

    @Select("""
        SELECT h.task_id AS taskId, SUBSTRING(t.title,1,100) AS title, h.action AS action
        FROM task_history h JOIN tasks t ON t.task_id = h.task_id
        WHERE t.project_id = #{projectId} AND h.operator = #{memberId}
          AND (#{taskId} IS NULL OR t.task_id = #{taskId})
          AND h.created_at >= #{start} AND h.created_at < #{end}
          AND h.action IN ('create','update','status_change')
        ORDER BY h.created_at DESC, h.id DESC LIMIT 20
        """)
    List<HistoryFact> history(@Param("projectId") String projectId, @Param("taskId") String taskId,
        @Param("memberId") String memberId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
        SELECT w.task_id AS taskId, SUBSTRING(t.title,1,100) AS title, SUBSTRING(w.today_done,1,300) AS todayDone,
          SUBSTRING(w.tomorrow_plan,1,300) AS tomorrowPlan, SUBSTRING(w.blocked_reason,1,300) AS blockedReason
        FROM task_work_logs w JOIN tasks t ON t.task_id = w.task_id
        WHERE t.project_id = #{projectId} AND w.user_id = #{memberId} AND w.log_date = #{date}
          AND (#{taskId} IS NULL OR t.task_id = #{taskId})
        ORDER BY w.id DESC LIMIT 10
        """)
    List<LogFact> logs(@Param("projectId") String projectId, @Param("taskId") String taskId,
        @Param("memberId") String memberId, @Param("date") LocalDate date);

    record HistoryFact(String taskId, String title, String action) {}
    record LogFact(String taskId, String title, String todayDone, String tomorrowPlan, String blockedReason) {}
}
