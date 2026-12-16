package com.taskhub.vo;

import com.taskhub.entity.Member;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 成员对外返回视图：任何情况下都不包含 password 字段。
 * phone / email 属于敏感字段，仅管理员可见（includeSensitive=true）。
 */
public record MemberVO(
        Long id,
        String memberId,
        String nickname,
        String role,
        String skills,
        Float weeklyCapacity,
        Integer isActive,
        String phone,
        String email,
        String avatar,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static MemberVO from(Member member, boolean includeSensitive) {
        if (member == null) return null;
        return new MemberVO(
                member.getId(),
                member.getMemberId(),
                member.getNickname(),
                member.getRole(),
                member.getSkills(),
                member.getWeeklyCapacity(),
                member.getIsActive(),
                includeSensitive ? member.getPhone() : null,
                includeSensitive ? member.getEmail() : null,
                member.getAvatar(),
                member.getCreatedAt(),
                member.getUpdatedAt()
        );
    }

    public static List<MemberVO> fromList(List<Member> members, boolean includeSensitive) {
        return members.stream()
                .map(m -> from(m, includeSensitive))
                .toList();
    }
}
