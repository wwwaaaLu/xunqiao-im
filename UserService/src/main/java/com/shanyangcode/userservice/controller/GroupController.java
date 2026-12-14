package com.shanyangcode.userservice.controller;

import com.shanyangcode.common.common.BaseResponse;
import com.shanyangcode.common.common.ErrorCode;
import com.shanyangcode.common.common.ResultUtils;
import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.userservice.model.dto.request.CreateGroupRequest;
import com.shanyangcode.userservice.model.dto.request.InviteGroupRequest;
import com.shanyangcode.userservice.model.dto.response.CreateGroupResponse;
import com.shanyangcode.userservice.model.dto.response.InviteGroupResponse;
import com.shanyangcode.userservice.service.GroupService;
import com.shanyangcode.userservice.service.SessionService;

import com.shanyangcode.common.constant.CommonConstant;
import com.shanyangcode.common.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.redis.core.StringRedisTemplate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * 群组Controller
 * <p>
 * 功能说明：
 * - 提供群组相关的REST API接口
 * - 创建群聊、邀请成员
 */
@Slf4j
@RestController
@RequestMapping("api/group")
public class GroupController {

    private final SessionService sessionService;
    private final GroupService groupService;
    private final StringRedisTemplate redis;

    public GroupController(SessionService sessionService,
                           GroupService groupService, StringRedisTemplate redis) {
        this.sessionService = sessionService;
        this.groupService = groupService;
        this.redis = redis;
    }

    private Long authenticatedUser(HttpServletRequest http, Long suppliedId) {
        String token = http.getHeader("Access-Token");
        Claims claims = JwtUtil.parse(token);
        if (claims == null || !token.equals(redis.opsForValue().get(CommonConstant.ACCESS_TOKEN_PREFIX + claims.getSubject()))) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        Long userId = Long.valueOf(claims.getSubject());
        if (suppliedId != null && !userId.equals(suppliedId)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        return userId;
    }

    /**
     * 创建群聊
     */
    @PostMapping
    public BaseResponse<?> createGroup(@Valid @RequestBody CreateGroupRequest request, HttpServletRequest http) {
        try {
            request.setCreatorId(authenticatedUser(http, request.getCreatorId()));
            CreateGroupResponse response = sessionService.createGroup(request);
            return ResultUtils.success(response);
        } catch (BusinessException e) {
            log.error("创建群聊失败，原因：{}", e.getMessage());
            return ResultUtils.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("创建群聊失败，原因：{}", e.getMessage(), e);
            return ResultUtils.error(ErrorCode.SYSTEM_ERROR);
        }
    }


    /**
     * 群聊邀请接口
     */
    @PostMapping("invite")
    public BaseResponse<?> inviteGroup(@Valid @RequestBody InviteGroupRequest request, HttpServletRequest http) {
        try {
            request.setInviterId(authenticatedUser(http, request.getInviterId()));
            InviteGroupResponse response = groupService.inviteGroup(request);
            return ResultUtils.success(response);
        } catch (BusinessException e) {
            log.error("群聊邀请失败，原因：{}", e.getMessage());
            return ResultUtils.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("群聊邀请失败，原因：{}", e.getMessage(), e);
            return ResultUtils.error(ErrorCode.SYSTEM_ERROR);
        }
    }

}