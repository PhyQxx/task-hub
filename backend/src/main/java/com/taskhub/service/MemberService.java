package com.taskhub.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.taskhub.entity.Member;
import com.taskhub.mapper.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MemberService {

    /** 与 MemberController.getRoles() 对外暴露的角色一致 */
    private static final Set<String> ALLOWED_ROLES = Set.of("admin", "user");
    private static final float DEFAULT_WEEKLY_CAPACITY = 40f;

    private final MemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;

    public Member getById(String memberId) {
        return memberMapper.selectOne(new QueryWrapper<Member>().eq("member_id", memberId));
    }

    public List<Member> list() {
        return memberMapper.selectList(new QueryWrapper<Member>().eq("is_active", 1));
    }

    /**
     * 新增成员：生成 memberId、密码 BCrypt 加密入库，保证可登录、可删除。
     * 仅由管理员入口调用（SecurityConfig 已限制 POST /api/members 需要 ADMIN）。
     */
    public Member create(Member member) {
        if (!StringUtils.hasText(member.getPhone())) {
            throw new IllegalArgumentException("手机号不能为空");
        }
        if (!StringUtils.hasText(member.getPassword())) {
            throw new IllegalArgumentException("密码不能为空");
        }
        String phone = member.getPhone().trim();
        if (memberMapper.findByPhone(phone) != null) {
            throw new IllegalArgumentException("手机号已被使用");
        }
        String role = normalizeRole(member.getRole());
        if (role == null) {
            throw new IllegalArgumentException("角色不合法，仅支持 admin / user");
        }

        Member created = new Member();
        created.setMemberId(generateMemberId());
        created.setPhone(phone);
        // 与登录/注册一致的 BCrypt 哈希存储，任何响应都不会回显密码
        created.setPassword(passwordEncoder.encode(member.getPassword()));
        created.setNickname(StringUtils.hasText(member.getNickname())
                ? member.getNickname()
                : defaultNickname(phone));
        created.setRole(role);
        created.setSkills(member.getSkills());
        created.setEmail(member.getEmail());
        created.setAvatar(member.getAvatar());
        created.setWeeklyCapacity(member.getWeeklyCapacity() != null ? member.getWeeklyCapacity() : DEFAULT_WEEKLY_CAPACITY);
        created.setIsActive(member.getIsActive() != null ? member.getIsActive() : 1);

        memberMapper.insert(created);
        return created;
    }

    /** 角色统一小写；空白返回默认 user；非法返回 null */
    private String normalizeRole(String role) {
        if (!StringUtils.hasText(role)) return "user";
        return normalizeRoleStrict(role);
    }

    /** 严格角色校验（不给默认值）：仅允许 admin / user（忽略大小写） */
    private String normalizeRoleStrict(String role) {
        if (!StringUtils.hasText(role)) return null;
        String normalized = role.trim().toLowerCase();
        return ALLOWED_ROLES.contains(normalized) ? normalized : null;
    }

    /** 与注册逻辑同款 16 位十六进制 memberId */
    private String generateMemberId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** 手机号后 4 位昵称兜底（不足 4 位时取全部，避免越界） */
    private String defaultNickname(String phone) {
        return "用户" + phone.substring(Math.max(0, phone.length() - 4));
    }

    /**
     * 更新成员：与新增成员保持一致的角色白名单校验与手机号唯一性校验（排除自身）。
     * 不修改密码；成员不存在返回 null。
     */
    public Member update(Member member) {
        Member existing = memberMapper.selectOne(new QueryWrapper<Member>().eq("member_id", member.getMemberId()));
        if (existing == null) {
            return null;
        }
        if (member.getRole() != null) {
            String normalizedRole = normalizeRoleStrict(member.getRole());
            if (normalizedRole == null) {
                throw new IllegalArgumentException("角色不合法，仅支持 admin / user");
            }
            existing.setRole(normalizedRole);
        }
        if (member.getPhone() != null) {
            String phone = member.getPhone().trim();
            if (!StringUtils.hasText(phone)) {
                throw new IllegalArgumentException("手机号不能为空");
            }
            Member byPhone = memberMapper.findByPhone(phone);
            if (byPhone != null && !existing.getMemberId().equals(byPhone.getMemberId())) {
                throw new IllegalArgumentException("手机号已被使用");
            }
            existing.setPhone(phone);
        }
        if (member.getNickname() != null) existing.setNickname(member.getNickname());
        if (member.getEmail() != null) existing.setEmail(member.getEmail());
        if (member.getWeeklyCapacity() != null) existing.setWeeklyCapacity(member.getWeeklyCapacity());
        if (member.getIsActive() != null) existing.setIsActive(member.getIsActive());
        memberMapper.updateById(existing);
        return existing;
    }

    public void delete(String memberId) {
        memberMapper.delete(new QueryWrapper<Member>().eq("member_id", memberId));
    }

    public List<Member> getByRole(String role) {
        return memberMapper.selectList(new QueryWrapper<Member>().eq("role", role).eq("is_active", 1));
    }
}
