package com.taskhub.controller;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.dto.WorkLogCreateDTO;
import com.taskhub.entity.TaskWorkLog;
import com.taskhub.service.WorkLogService;
import com.taskhub.vo.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/work-logs")
@RequiredArgsConstructor
public class WorkLogController {

    private final WorkLogService workLogService;

    @PostMapping
    public ApiResponse<TaskWorkLog> create(@RequestBody WorkLogCreateDTO dto, Authentication authentication) {
        // 统一以已认证 JWT 的 memberId 作为工作日志作者，防止客户端伪造他人 userId
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser loginUser) {
            dto.setUserId(loginUser.memberId());
        }
        return ApiResponse.success(workLogService.create(dto));
    }

    @GetMapping("/task/{taskId}")
    public ApiResponse<List<TaskWorkLog>> getByTask(@PathVariable String taskId) {
        return ApiResponse.success(workLogService.getByTaskId(taskId));
    }

    @GetMapping
    public ApiResponse<List<TaskWorkLog>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String userId) {
        return ApiResponse.success(workLogService.listAll(date, userId));
    }
}
