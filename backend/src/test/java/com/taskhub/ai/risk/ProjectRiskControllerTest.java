package com.taskhub.ai.risk;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.entity.Member;
import com.taskhub.entity.Task;
import com.taskhub.entity.TaskDependency;
import com.taskhub.mapper.*;
import com.taskhub.service.ProjectPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectRiskControllerTest {
    private final LocalDate today = LocalDate.of(2026, 12, 16);

    @Test
    void projectOutsiderDoesNotReadProjectTasks() {
        var tasks = mock(TaskMapper.class);
        var projects = mock(ProjectMapper.class);
        var auth = new UsernamePasswordAuthenticationToken(new LoginUser("outsider", "Test", "user"), null, List.of());
        var controller = new ProjectRiskController(projects, mock(ProjectPermissionService.class), tasks,
            mock(TaskDependencyMapper.class), mock(ProjectMemberMapper.class), mock(MemberMapper.class));
        assertEquals(403, controller.scan("private", auth).getCode());
        verifyNoInteractions(projects, tasks);
    }

    @Test
    void overdueCyclesFinishedTasksAndDanglingEdgesAreHandled() {
        var late = task("late", "BLOCKED", today.minusDays(4), today.minusDays(1));
        var open = task("open", "IN_PROGRESS", today, today.plusDays(1));
        var done = task("done", "DONE", today.minusDays(4), today.minusDays(1));
        var risks = ProjectRiskController.analyze(List.of(late, open, done),
            List.of(edge("open", "late"), edge("late", "open"), edge("done", "late"), edge("outside", "late")), Map.of(), today);
        assertEquals(2, risks.size());
        assertEquals(List.of("open"), risks.stream().filter(r -> r.kind().equals("BLOCKED_DEPENDENCY")).findFirst().orElseThrow().affectedTaskIds());
    }

    @Test
    void loadIsProratedAcrossWeeksAndIgnoresMissingCapacity() {
        var task = task("load", "TODO", today, today.plusDays(6));
        task.setAssigneeId("a");
        task.setEstimatedHours(40f);
        var member = new Member();
        member.setNickname("演示成员");
        member.setWeeklyCapacity(40f);
        var risks = ProjectRiskController.analyze(List.of(task), List.of(), Map.of("a", member), today);
        assertEquals(1, risks.size());
        assertEquals("CAPACITY", risks.get(0).kind());
        assertTrue(risks.get(0).detail().contains("100%"));
        member.setWeeklyCapacity(null);
        assertTrue(ProjectRiskController.analyze(List.of(task), List.of(), Map.of("a", member), today).isEmpty());
    }

    private Task task(String id, String status, LocalDate start, LocalDate end) {
        var task = new Task();
        task.setTaskId(id);
        task.setStatus(status);
        task.setStartDate(start);
        task.setEndDate(end);
        return task;
    }

    private TaskDependency edge(String task, String dependsOn) {
        var dep = new TaskDependency();
        dep.setTaskId(task);
        dep.setDependsOn(dependsOn);
        return dep;
    }
}
