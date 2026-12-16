package com.taskhub.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("members")
public class Member {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("member_id")
    private String memberId;
    private String nickname;
    private String role;
    private String skills;
    private Float weeklyCapacity;
    private Integer isActive;
    private String phone;
    // 纵深防御：允许反序列化（新增成员入参），禁止任何场景序列化输出密码字段
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;
    private String avatar;
    private String email;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
