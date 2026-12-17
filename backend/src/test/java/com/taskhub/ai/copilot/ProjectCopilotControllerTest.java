package com.taskhub.ai.copilot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.entity.Task;
import com.taskhub.mapper.ProjectMapper;
import com.taskhub.mapper.TaskMapper;
import com.taskhub.service.ProjectPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ProjectCopilotControllerTest {
    private static Task sample(String id,String tags,float hours) {
        var task=new Task(); task.setTaskId(id); task.setTitle(id); task.setTags(tags); task.setActualHours(hours); return task;
    }
    @Test void estimatesOnlyFromTaggedPositiveHistoryAndSuppressesSparseRanges(){
        var seed=sample("t","[\"test\"]",1);
        assertThat(ProjectCopilotController.estimate(seed,List.of(sample("a","test",2))).medianHours()).isNull();
        var result=ProjectCopilotController.estimate(seed,List.of(sample("a","test",2),sample("b","test",4),
            sample("c","test",9),sample("d","other",100),sample("e","test",0)));
        assertThat(result.samples()).isEqualTo(3);
        assertThat(result.medianHours()).isEqualTo(4d);
    }

    @Test void labelsAreRulesOnlyAndModelCannotAddUnknownSources() throws Exception {
        var first=new ProjectCopilotController.Source("t1","甲");
        var second=new ProjectCopilotController.Source("t2","乙");
        var json=new ObjectMapper();
        assertThat(ProjectCopilotController.rank(json.readTree("{\"order\":[2,1]}"),List.of(first,second))).containsExactly(second,first);
        assertThat(ProjectCopilotController.rank(json.readTree("{\"order\":[1,3]}"),List.of(first,second))).isEmpty();
        assertThat(ProjectCopilotController.rank(json.readTree("{\"order\":[1],\"answer\":\"fake\"}"),List.of(first,second))).isEmpty();
    }

    @Test @SuppressWarnings("unchecked") void outsiderNeverReachesTaskQueries(){
        var projects=mock(ProjectMapper.class);
        var tasks=mock(TaskMapper.class);
        var permissions=mock(ProjectPermissionService.class);
        var controller=new ProjectCopilotController(projects,tasks,permissions,true,mock(ObjectProvider.class),new ObjectMapper());
        var auth=new UsernamePasswordAuthenticationToken(new LoginUser("outsider","Test","user"),null,List.of());
        assertThat(controller.ask("p",new ProjectCopilotController.Question("有几个任务",null),auth).getCode()).isEqualTo(403);
        verifyNoInteractions(projects,tasks);
    }

    @Test @SuppressWarnings({"rawtypes","unchecked"}) void sessionCannotCrossActorProjectOrSurviveDeletion(){
        var projects=mock(ProjectMapper.class);
        var tasks=mock(TaskMapper.class);
        var permissions=mock(ProjectPermissionService.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
            new org.apache.ibatis.builder.MapperBuilderAssistant(new org.apache.ibatis.session.Configuration(), "test"), Task.class);
        when(projects.exists(any())).thenReturn(true);
        when(tasks.selectList(any())).thenReturn(List.of());
        when(permissions.getRole(anyString(),anyString())).thenReturn("viewer");
        var c=new ProjectCopilotController(projects,tasks,permissions,true,mock(ObjectProvider.class),new ObjectMapper());
        var one=new UsernamePasswordAuthenticationToken(new LoginUser("one","Test","user"),null,List.of());
        var two=new UsernamePasswordAuthenticationToken(new LoginUser("two","Test","user"),null,List.of());
        var id=c.ask("p",new ProjectCopilotController.Question("有哪些任务",null),one).getData().sessionId();
        assertThat(c.history("p",id,one).getData()).hasSize(1);
        assertThat(c.history("p",id,two).getCode()).isEqualTo(404);
        assertThat(c.history("q",id,one).getCode()).isEqualTo(404);
        assertThat(c.delete("p",id,one).getData()).isTrue();
        assertThat(c.ask("p",new ProjectCopilotController.Question("继续",id),one).getCode()).isEqualTo(404);
    }
}

