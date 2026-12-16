package com.taskhub.controller;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.dto.TaskCreateDTO;
import com.taskhub.dto.TaskUpdateDTO;
import com.taskhub.dto.DependencyDTO;
import com.taskhub.entity.Task;
import com.taskhub.entity.TaskDependency;
import com.taskhub.entity.TaskHistory;
import com.taskhub.service.ProjectPermissionService;
import com.taskhub.service.TaskService;
import com.taskhub.vo.ApiResponse;
import com.taskhub.vo.TaskHistoryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService taskService;
    private final ProjectPermissionService permissionService;

    private boolean isGlobalAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
            .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    /** 统一从已认证的 JWT Principal 读取当前用户 memberId，忽略客户端可伪造的 X-User-Id 请求头 */
    private String currentMemberId(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser.memberId();
        }
        throw new IllegalStateException("无法获取当前用户信息");
    }

    @PostMapping
    public ApiResponse<Task> create(@RequestBody TaskCreateDTO dto,
                                    Authentication authentication) {
        String userId = currentMemberId(authentication);
        if (!permissionService.canEdit(dto.getProjectId(), userId, isGlobalAdmin(authentication))) {
            return ApiResponse.error(403, "无权在该项目中创建任务");
        }
        return ApiResponse.success(taskService.create(dto, userId));
    }

    @GetMapping("/{taskId}")
    public ApiResponse<Task> get(@PathVariable String taskId) {
        Task task = taskService.getById(taskId);
        if (task == null) return ApiResponse.error(404, "Task not found");
        return ApiResponse.success(task);
    }

    @PutMapping("/{taskId}")
    public ApiResponse<?> update(@PathVariable String taskId,
                                     @RequestBody TaskUpdateDTO dto,
                                     Authentication authentication) {
        String userId = currentMemberId(authentication);
        boolean admin = isGlobalAdmin(authentication);
        Task task = taskService.getById(taskId);
        if (task != null) {
            if (!permissionService.canEdit(task.getProjectId(), userId, admin)) {
                return ApiResponse.error(403, "无权编辑该任务");
            }
            // 若更新请求指定了不同的目标 projectId（跨项目移动），必须同时校验目标项目写权限
            if (dto != null && dto.getProjectId() != null && !dto.getProjectId().trim().isEmpty()
                    && !dto.getProjectId().equals(task.getProjectId())
                    && !permissionService.canEdit(dto.getProjectId(), userId, admin)) {
                return ApiResponse.error(403, "无权将任务移动至目标项目");
            }
        }
        return ApiResponse.success(taskService.update(taskId, dto, userId));
    }

    @DeleteMapping("/{taskId}")
    public ApiResponse<Void> delete(@PathVariable String taskId,
                                    Authentication authentication) {
        String userId = currentMemberId(authentication);
        Task task = taskService.getById(taskId);
        if (task != null && !permissionService.isOwnerOrAdmin(task.getProjectId(), userId, isGlobalAdmin(authentication))) {
            return ApiResponse.error(403, "无权删除该任务");
        }
        taskService.delete(taskId, userId);
        return ApiResponse.success(null);
    }

    @GetMapping("/project/{projectId}")
    public ApiResponse<List<Task>> listByProject(@PathVariable String projectId) {
        return ApiResponse.success(taskService.listByProject(projectId));
    }

    // 获取所有任务（不按项目筛选）
    @GetMapping("/all")
    public ApiResponse<List<Task>> listAll() {
        return ApiResponse.success(taskService.listAll());
    }

    @GetMapping("/{taskId}/history")
    public ApiResponse<TaskHistoryVO> history(@PathVariable String taskId) {
        List<TaskHistory> histories = taskService.getHistory(taskId);
        TaskHistoryVO vo = new TaskHistoryVO();
        vo.setHistory(histories.stream().map(h -> {
            TaskHistoryVO.HistoryItemVO item = new TaskHistoryVO.HistoryItemVO();
            item.setAction(h.getAction());
            item.setOperator(h.getOperator());
            item.setDetail(h.getDetail());
            item.setCreatedAt(h.getCreatedAt());
            return item;
        }).collect(java.util.stream.Collectors.toList()));
        return ApiResponse.success(vo);
    }

    @PostMapping("/dependencies")
    public ApiResponse<Void> addDependency(@RequestBody DependencyDTO dto) {
        taskService.addDependency(dto.getTaskId(), dto.getDependsOn(), dto.getDependencyType());
        return ApiResponse.success(null);
    }

    @DeleteMapping("/dependencies")
    public ApiResponse<Void> removeDependency(@RequestParam String taskId, @RequestParam String dependsOn) {
        taskService.removeDependency(taskId, dependsOn);
        return ApiResponse.success(null);
    }

    @GetMapping("/{taskId}/dependencies")
    public ApiResponse<List<TaskDependency>> getDependencies(@PathVariable String taskId) {
        return ApiResponse.success(taskService.getDependencies(taskId));
    }

    @GetMapping("/{taskId}/downstream")
    public ApiResponse<List<Task>> downstream(@PathVariable String taskId) {
        return ApiResponse.success(taskService.getDownstreamTasks(taskId));
    }

    @GetMapping("/{taskId}/upstream")
    public ApiResponse<List<Task>> upstream(@PathVariable String taskId) {
        return ApiResponse.success(taskService.getUpstreamTasks(taskId));
    }
}
