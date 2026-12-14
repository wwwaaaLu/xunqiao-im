package com.shanyangcode.userservice.model.dto.request;

import lombok.Data;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 群聊邀请请求DTO
 */
@Data
public class InviteGroupRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 会话ID
     */
    @NotNull(message = "会话ID不能为空")
    @Positive
    private Long sessionId;

    /**
     * 邀请者用户ID
     */
    // 可省略，由服务端按登录身份填写。
    private Long inviterId;

    /**
     * 被邀请者用户ID列表
     */
    @NotNull(message = "被邀请者ID列表不能为空")
    @Size(min = 1, max = 100)
    private List<@NotNull @Positive Long> inviteeIds;
}