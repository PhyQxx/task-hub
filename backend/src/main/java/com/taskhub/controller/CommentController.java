package com.taskhub.controller;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.dto.CommentCreateDTO;
import com.taskhub.entity.TaskComment;
import com.taskhub.service.CommentService;
import com.taskhub.vo.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/comments")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;

    /** 统一从已认证的 JWT Principal 提取纯 memberId（不再使用 LoginUser.toString()） */
    private String currentMemberId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser.memberId();
        }
        return authentication != null ? authentication.getName() : "anonymous";
    }

    @PostMapping
    public ApiResponse<TaskComment> create(@RequestBody CommentCreateDTO dto, Authentication authentication) {
        return ApiResponse.success(commentService.create(dto, currentMemberId(authentication)));
    }

    @GetMapping("/task/{taskId}")
    public ApiResponse<List<TaskComment>> listByTask(@PathVariable String taskId) {
        return ApiResponse.success(commentService.listByTaskId(taskId));
    }

    @DeleteMapping("/{commentId}")
    public ApiResponse<Void> delete(@PathVariable String commentId, Authentication authentication) {
        commentService.delete(commentId, currentMemberId(authentication));
        return ApiResponse.success(null);
    }
}
