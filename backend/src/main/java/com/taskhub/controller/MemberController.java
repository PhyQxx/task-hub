package com.taskhub.controller;

import com.taskhub.config.JwtAuthenticationFilter.LoginUser;
import com.taskhub.entity.Member;
import com.taskhub.entity.Task;
import com.taskhub.service.MemberService;
import com.taskhub.service.TaskService;
import com.taskhub.vo.ApiResponse;
import com.taskhub.vo.MemberVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;
    private final TaskService taskService;

    @GetMapping
    public ApiResponse<List<MemberVO>> list(Authentication authentication) {
        // 成员列表被普通视图（负责人选择、团队成员页）共用，登录即可访问，
        // 但敏感字段（phone/email）仅管理员可见，且任何情况都不返回 password。
        return ApiResponse.success(MemberVO.fromList(memberService.list(), isAdmin(authentication)));
    }

    @GetMapping("/{memberId}")
    public ApiResponse<MemberVO> get(@PathVariable String memberId, Authentication authentication) {
        Member member = memberService.getById(memberId);
        if (member == null) return ApiResponse.error(404, "Member not found");
        return ApiResponse.success(MemberVO.from(member, isAdmin(authentication)));
    }

    @GetMapping("/role/{role}")
    public ApiResponse<List<MemberVO>> getByRole(@PathVariable String role, Authentication authentication) {
        return ApiResponse.success(MemberVO.fromList(memberService.getByRole(role), isAdmin(authentication)));
    }

    // 获取所有可选角色
    @GetMapping("/roles")
    public ApiResponse<List<String>> getRoles() {
        return ApiResponse.success(List.of(
            "admin",   // 管理员 - 全部权限
            "user"     // 用户 - 查看 + 基本操作
        ));
    }

    @PostMapping
    public ApiResponse<MemberVO> create(@RequestBody Member member) {
        return ApiResponse.success(MemberVO.from(memberService.create(member), true));
    }

    @PutMapping("/{memberId}")
    public ApiResponse<MemberVO> update(@PathVariable String memberId, @RequestBody Member member) {
        member.setMemberId(memberId);
        Member updated = memberService.update(member);
        if (updated == null) {
            return ApiResponse.error(404, "Member not found");
        }
        return ApiResponse.success(MemberVO.from(updated, true));
    }

    @DeleteMapping("/{memberId}")
    public ApiResponse<Void> delete(@PathVariable String memberId) {
        memberService.delete(memberId);
        return ApiResponse.success(null);
    }

    // 获取成员的任务列表
    @GetMapping("/{memberId}/tasks")
    public ApiResponse<List<Task>> memberTasks(@PathVariable String memberId) {
        return ApiResponse.success(taskService.listByMemberId(memberId));
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication != null
                && authentication.getPrincipal() instanceof LoginUser loginUser
                && "admin".equalsIgnoreCase(loginUser.role());
    }
}
