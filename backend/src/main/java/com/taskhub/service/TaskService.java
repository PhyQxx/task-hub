package com.taskhub.service;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.taskhub.dto.TaskCreateDTO;
import com.taskhub.dto.TaskUpdateDTO;
import com.taskhub.entity.Task;
import com.taskhub.entity.TaskDependency;
import com.taskhub.entity.TaskHistory;
import com.taskhub.mapper.TaskDependencyMapper;
import com.taskhub.mapper.TaskHistoryMapper;
import com.taskhub.mapper.TaskMapper;
import com.taskhub.util.TaskIdGenerator;
import com.taskhub.ws.GanttWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskMapper taskMapper;
    private final TaskDependencyMapper dependencyMapper;
    private final TaskHistoryMapper historyMapper;
    private final TaskIdGenerator taskIdGenerator;
    private final GanttWebSocketHandler wsHandler;

    public Task create(TaskCreateDTO dto, String createdBy) {
        // Bug-003: 标题非空校验
        if (dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        Task task = new Task();
        task.setTaskId(taskIdGenerator.nextTaskId());
        task.setTitle(dto.getTitle().trim());
        task.setDescription(dto.getDescription());
        task.setProjectId(dto.getProjectId());
        task.setAssigneeId(dto.getAssigneeId());
        task.setStartDate(dto.getStartDate());
        task.setEndDate(dto.getEndDate());
        // 根据日期自动计算 duration（与 gantt duration_unit=day 语义一致：不含末尾）
        if (dto.getStartDate() != null && dto.getEndDate() != null) {
            task.setDuration((int) java.time.temporal.ChronoUnit.DAYS.between(dto.getStartDate(), dto.getEndDate()));
        } else {
            task.setDuration(dto.getDuration());
        }
        task.setEstimatedHours(dto.getEstimatedHours());
        task.setActualHours(0f);
        task.setProgress(0);
        task.setStatus(dto.getStatus() != null ? dto.getStatus() : "TODO");
        task.setPriority(dto.getPriority() != null ? dto.getPriority() : "MEDIUM");
        task.setIsMilestone(dto.getIsMilestone() != null ? dto.getIsMilestone() : 0);
        task.setMilestoneDate(dto.getMilestoneDate());
        task.setTags(dto.getTags() != null ? JSON.toJSONString(dto.getTags()) : null);
        task.setCreatedBy(createdBy);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.insert(task);

        saveHistory(task.getTaskId(), createdBy, "create", "{}");
        wsHandler.broadcastTaskCreated(task.getProjectId(), task, createdBy);
        return task;
    }

    @Transactional
    public Task update(String taskId, TaskUpdateDTO dto, String operator) {
        // Batch mode via PUT /tasks/{taskId}?taskIds=...
        if (dto != null && dto.getTaskIds() != null && !dto.getTaskIds().isEmpty()) {
            batchUpdate(dto.getTaskIds(), dto.getStatus(), dto.getAssigneeId(), dto.getPriority());
            return null;
        }
        if (dto == null) throw new IllegalArgumentException("Task update is required");
        Task task = taskMapper.selectOne(new QueryWrapper<Task>().eq("task_id", taskId).last("FOR UPDATE"));
        if (task == null) throw new RuntimeException("Task not found: " + taskId);

        if (dto.getTitle() != null) task.setTitle(dto.getTitle());
        if (dto.getDescription() != null) task.setDescription(dto.getDescription());
        if (dto.getAssigneeId() != null) task.setAssigneeId(dto.getAssigneeId());
        if (dto.getProjectId() != null) task.setProjectId(dto.getProjectId());
        if (dto.getStartDate() != null) task.setStartDate(dto.getStartDate());
        if (dto.getEndDate() != null) task.setEndDate(dto.getEndDate());
        // startDate 或 endDate 变化时，自动重新计算 duration（只在新旧两个日期都有值时才计算）
        if ((dto.getStartDate() != null || dto.getEndDate() != null)
                && task.getStartDate() != null && task.getEndDate() != null) {
            // gantt duration_unit=day：duration = end - start（不含末尾），与 calculateDuration 保持一致
            task.setDuration((int) java.time.temporal.ChronoUnit.DAYS.between(task.getStartDate(), task.getEndDate()));
        } else if (dto.getDuration() != null) {
            task.setDuration(dto.getDuration());
        }
        if (dto.getEstimatedHours() != null) task.setEstimatedHours(dto.getEstimatedHours());
        if (dto.getProgress() != null) task.setProgress(dto.getProgress());
        if (dto.getStatus() != null) {
            String oldStatus = task.getStatus();
            task.setStatus(dto.getStatus());
            if (!Objects.equals(oldStatus, dto.getStatus())) {
                saveHistory(taskId, operator, "status_change",
                    JSON.toJSONString(statusDetail(oldStatus, dto.getStatus())));
            }
        }
        if (dto.getPriority() != null) task.setPriority(dto.getPriority());
        if (dto.getBlockedReason() != null) task.setBlockedReason(dto.getBlockedReason());
        if (dto.getIsMilestone() != null) task.setIsMilestone(dto.getIsMilestone());
        if (dto.getMilestoneDate() != null) task.setMilestoneDate(dto.getMilestoneDate());
        if (dto.getTags() != null) task.setTags(JSON.toJSONString(dto.getTags()));

        task.setUpdatedAt(LocalDateTime.now());
        var update = new UpdateWrapper<Task>().eq("id", task.getId()).set("updated_at", task.getUpdatedAt());
        if (dto.getTitle() != null) update.set("title", task.getTitle());
        if (dto.getDescription() != null) update.set("description", task.getDescription());
        if (dto.getAssigneeId() != null) update.set("assignee_id", task.getAssigneeId());
        if (dto.getProjectId() != null) update.set("project_id", task.getProjectId());
        if (dto.getStartDate() != null) update.set("start_date", task.getStartDate());
        if (dto.getEndDate() != null) update.set("end_date", task.getEndDate());
        if (dto.getEstimatedHours() != null) update.set("estimated_hours", task.getEstimatedHours());
        if (dto.getProgress() != null) update.set("progress", task.getProgress());
        if (dto.getStatus() != null) update.set("status", task.getStatus());
        if (dto.getPriority() != null) update.set("priority", task.getPriority());
        if (dto.getBlockedReason() != null) update.set("blocked_reason", task.getBlockedReason());
        if (dto.getIsMilestone() != null) update.set("is_milestone", task.getIsMilestone());
        if (dto.getMilestoneDate() != null) update.set("milestone_date", task.getMilestoneDate());
        if (dto.getTags() != null) update.set("tags", task.getTags());
        if (dto.getStartDate() != null || dto.getEndDate() != null || dto.getDuration() != null)
            update.set("duration", task.getDuration());
        if (taskMapper.update(null, update) != 1) throw new IllegalStateException("Task update failed: " + taskId);
        saveHistory(taskId, operator, "update", JSON.toJSONString(dto));
        broadcastUpdateAfterCommit(task.getProjectId(), taskId, JSON.parseObject(JSON.toJSONString(dto)), operator);
        return task;
    }

    private static Map<String, Object> statusDetail(String before, String after) {
        var detail = new LinkedHashMap<String, Object>();
        detail.put("from", before);
        detail.put("to", after);
        return detail;
    }

    public void broadcastUpdateAfterCommit(String projectId, String taskId, Map<String, Object> fields, String actor) {
        Runnable send = () -> wsHandler.broadcastTaskUpdate(projectId, taskId, fields, actor);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { send.run(); }
        });
    }

    public void delete(String taskId, String operator) {
        Task task = getById(taskId);
        String projectId = task != null ? task.getProjectId() : null;
        taskMapper.delete(new QueryWrapper<Task>().eq("task_id", taskId));
        dependencyMapper.delete(new QueryWrapper<TaskDependency>().eq("task_id", taskId).or().eq("depends_on", taskId));
        saveHistory(taskId, operator, "delete", "{}");
        if (projectId != null) {
            wsHandler.broadcastTaskDeleted(projectId, taskId, operator);
        }
    }

    public Task getById(String taskId) {
        return taskMapper.selectOne(new QueryWrapper<Task>().eq("task_id", taskId));
    }

    public List<Task> listByProject(String projectId) {
        return taskMapper.selectByProjectId(projectId);
    }

    public List<Task> listAll() {
        return taskMapper.selectList(new QueryWrapper<Task>().orderByDesc("created_at"));
    }

    public List<Task> listByMemberId(String memberId) {
        return taskMapper.selectByAssigneeId(memberId);
    }

    public List<Task> getDownstreamTasks(String taskId) {
        List<TaskDependency> deps = dependencyMapper.selectByDependsOn(taskId);
        if (deps == null || deps.isEmpty()) return Collections.emptyList();
        List<String> downstreamIds = deps.stream().map(TaskDependency::getTaskId).collect(Collectors.toList());
        List<Task> result = new ArrayList<>();
        for (String id : downstreamIds) {
            Task t = getById(id);
            if (t != null) result.add(t);
        }
        return result;
    }

    public List<Task> getUpstreamTasks(String taskId) {
        List<TaskDependency> deps = dependencyMapper.selectByTaskId(taskId);
        if (deps == null || deps.isEmpty()) return Collections.emptyList();
        List<String> upstreamIds = deps.stream().map(TaskDependency::getDependsOn).collect(Collectors.toList());
        List<Task> result = new ArrayList<>();
        for (String id : upstreamIds) {
            Task t = getById(id);
            if (t != null) result.add(t);
        }
        return result;
    }

    @Transactional
    public void addDependency(String taskId, String dependsOn, String type) {
        TaskDependency dep = new TaskDependency();
        dep.setTaskId(taskId);
        dep.setDependsOn(dependsOn);
        dep.setDependencyType(type != null ? type : "FS");
        dep.setCreatedAt(LocalDateTime.now());
        dependencyMapper.insert(dep);
    }

    public void removeDependency(String taskId, String dependsOn) {
        dependencyMapper.delete(
            new QueryWrapper<TaskDependency>()
                .eq("task_id", taskId)
                .eq("depends_on", dependsOn)
        );
    }

    public List<TaskDependency> getDependencies(String taskId) {
        return dependencyMapper.selectAllByTaskId(taskId);
    }

    public List<TaskHistory> getHistory(String taskId) {
        return historyMapper.selectByTaskId(taskId);
    }

    public void saveHistory(String taskId, String operator, String action, String detail) {
        TaskHistory history = new TaskHistory();
        history.setTaskId(taskId);
        history.setOperator(operator);
        history.setAction(action);
        history.setDetail(detail);
        history.setCreatedAt(LocalDateTime.now());
        historyMapper.insert(history);
    }

    public Map<String, Set<String>> buildDependencyGraph(List<Task> tasks) {
        Map<String, Set<String>> graph = new HashMap<>();
        for (Task task : tasks) {
            graph.putIfAbsent(task.getTaskId(), new HashSet<>());
        }
        for (Task task : tasks) {
            List<TaskDependency> deps = dependencyMapper.selectByTaskId(task.getTaskId());
            for (TaskDependency dep : deps) {
                graph.computeIfAbsent(dep.getTaskId(), k -> new HashSet<>()).add(dep.getDependsOn());
            }
        }
        return graph;
    }

    public int batchUpdate(List<String> taskIds, String status, String assigneeId, String priority) {
        if (taskIds == null || taskIds.isEmpty()) return 0;
        int count = 0;
        for (String taskId : taskIds) {
            Task task = new Task();
            task.setTaskId(taskId);
            if (status != null) task.setStatus(status);
            if (assigneeId != null) task.setAssigneeId(assigneeId);
            if (priority != null) task.setPriority(priority);
            taskMapper.updateById(task);
            count++;
        }
        return count;
    }
}
