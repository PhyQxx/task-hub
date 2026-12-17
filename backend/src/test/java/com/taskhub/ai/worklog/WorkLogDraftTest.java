package com.taskhub.ai.worklog;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.service.ProjectPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.List;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkLogDraftTest {
    private final ProjectPermissionService permissions = mock(ProjectPermissionService.class);
    private final WorkLogDraftMapper mapper = mock(WorkLogDraftMapper.class);
    private final WorkLogDraftController controller = new WorkLogDraftController(permissions, mapper, true, new StaticListableBeanFactory().getBeanProvider(WorkLogDraftFormatter.class), "");
    private final UsernamePasswordAuthenticationToken user = new UsernamePasswordAuthenticationToken(
        new LoginUser("self","合成用户","user"), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    private final LocalDate date = LocalDate.of(2026,12,16);
    private final WorkLogDraftController.DraftRequest request = new WorkLogDraftController.DraftRequest("project-a",null,date.toString());

    @Test void defaultDisabledAndUnauthorizedDoNotReadData() {
        assertEquals(503,new WorkLogDraftController(permissions,mapper,false,new StaticListableBeanFactory().getBeanProvider(WorkLogDraftFormatter.class), "").draft(request,user).getCode());
        assertEquals(401,controller.draft(request,null).getCode());
        assertEquals(403,controller.draft(request,user).getCode());
        verifyNoInteractions(mapper);
    }
    @Test void checksTaskOwnershipBeforeReadingFacts() {
        when(permissions.canEdit("project-a","self",false)).thenReturn(true);
        var foreign = new WorkLogDraftController.DraftRequest("project-a","other-task",date.toString());
        assertEquals(404,controller.draft(foreign,user).getCode());
        verify(mapper).countTask("project-a","other-task");
        verifyNoMoreInteractions(mapper);
    }
    @Test void onlyAuthenticatedActorAndSelectedDateAreQueried() {
        when(permissions.canEdit("project-a","self",false)).thenReturn(true);
        when(mapper.history("project-a",null,"self",date.atStartOfDay(),date.plusDays(1).atStartOfDay()))
            .thenReturn(List.of(new WorkLogDraftMapper.HistoryFact("task-a","联调","update")));
        var result = controller.draft(request,user).getData();
        verify(mapper).logs("project-a",null,"self",date);
        assertEquals("rules",result.mode());
        assertTrue(result.todayDone().contains("更新任务「联调」"));
        assertEquals("",result.tomorrowPlan());
        assertEquals("task-a",result.sources().get(0).taskId());
    }
    @Test void emptyDoesNotInventFactsOrPlans() {
        when(permissions.canEdit("project-a","self",false)).thenReturn(true);
        var result = controller.draft(request,user).getData();
        assertEquals("no_data",result.mode());
        assertEquals("",result.todayDone());
        assertTrue(result.sources().isEmpty());
    }

    @Test void optionalFormatterGetsOnlyHistoryLabelsAndFallsBackOnFailure() {
        var factory = new StaticListableBeanFactory();
        var provider = mock(WorkLogDraftFormatter.class);
        factory.addBean("formatter", provider);
        var draft = new WorkLogDraftController(permissions, mapper, true, factory.getBeanProvider(WorkLogDraftFormatter.class), "project-a");
        when(permissions.canEdit("project-a","self",false)).thenReturn(true);
        when(mapper.history("project-a",null,"self",date.atStartOfDay(),date.plusDays(1).atStartOfDay()))
            .thenReturn(List.of(new WorkLogDraftMapper.HistoryFact("opaque-task-id","联调","update")));
        var notApproved = new WorkLogDraftController(permissions, mapper, true,
                factory.getBeanProvider(WorkLogDraftFormatter.class), "project-a-2");
        assertEquals("rules",notApproved.draft(request,user).getData().mode());
        verifyNoInteractions(provider);
        when(provider.formatToday(date,List.of("更新任务：联调"))).thenReturn(Optional.of("更新了联调任务。"));
        assertEquals("model",draft.draft(request,user).getData().mode());
        verify(provider).formatToday(date,List.of("更新任务：联调"));
        when(provider.formatToday(date,List.of("更新任务：联调"))).thenThrow(new IllegalStateException());
        assertEquals("rules",draft.draft(request,user).getData().mode());
    }
}
