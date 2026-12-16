package com.taskhub.controller;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.dto.ProjectCreateDTO;
import com.taskhub.dto.ProjectUpdateDTO;
import com.taskhub.entity.Project;
import com.taskhub.entity.ProjectMember;
import com.taskhub.service.ProjectPermissionService;
import com.taskhub.service.ProjectService;
import com.taskhub.vo.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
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
    public ApiResponse<Project> create(@RequestBody ProjectCreateDTO dto) {
        return ApiResponse.success(projectService.create(dto));
    }

    @GetMapping
    public ApiResponse<List<Project>> list() {
        return ApiResponse.success(projectService.list());
    }

    @GetMapping("/{projectId}")
    public ApiResponse<Project> get(@PathVariable String projectId) {
        Project project = projectService.getById(projectId);
        if (project == null) {
            return ApiResponse.error(404, "Project not found");
        }
        return ApiResponse.success(project);
    }

    @PutMapping("/{projectId}")
    public ApiResponse<Project> update(@PathVariable String projectId,
                                        @RequestBody ProjectUpdateDTO dto,
                                        Authentication authentication) {
        String userId = currentMemberId(authentication);
        if (!permissionService.isOwnerOrAdmin(projectId, userId, isGlobalAdmin(authentication))) {
            return ApiResponse.error(403, "无权修改该项目");
        }
        return ApiResponse.success(projectService.update(projectId, dto));
    }

    @DeleteMapping("/{projectId}")
    public ApiResponse<Void> delete(@PathVariable String projectId,
                                    Authentication authentication) {
        String userId = currentMemberId(authentication);
        if (!permissionService.isOwnerOrAdmin(projectId, userId, isGlobalAdmin(authentication))) {
            return ApiResponse.error(403, "无权删除该项目");
        }
        projectService.delete(projectId);
        return ApiResponse.success(null);
    }

    @GetMapping("/{projectId}/members")
    public ApiResponse<List<ProjectMember>> members(@PathVariable String projectId) {
        return ApiResponse.success(projectService.getMembers(projectId));
    }

    @PostMapping("/{projectId}/members")
    public ApiResponse<Void> addMember(@PathVariable String projectId,
                                        @RequestParam String memberId,
                                        @RequestParam(defaultValue = "member") String role) {
        projectService.addMember(projectId, memberId, role);
        return ApiResponse.success(null);
    }

    @DeleteMapping("/{projectId}/members/{memberId}")
    public ApiResponse<Void> removeMember(@PathVariable String projectId, @PathVariable String memberId) {
        projectService.removeMember(projectId, memberId);
        return ApiResponse.success(null);
    }

    @GetMapping("/{projectId}/my-role")
    public ApiResponse<String> myRole(@PathVariable String projectId,
                                       Authentication authentication) {
        String userId = currentMemberId(authentication);
        String role = permissionService.getRole(projectId, userId);
        return ApiResponse.success(role != null ? role : "none");
    }
}
