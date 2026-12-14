package com.shanyangcode.userservice.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shanyangcode.common.common.ErrorCode;
import com.shanyangcode.common.constant.SessionTypeConstant;
import com.shanyangcode.common.exception.ThrowUtils;
import com.shanyangcode.userservice.constants.FriendStatusEnum;
import com.shanyangcode.userservice.mapper.FriendMapper;
import com.shanyangcode.userservice.mapper.SessionMapper;
import com.shanyangcode.userservice.mapper.UserSessionMapper;
import com.shanyangcode.userservice.model.dto.NewGroupSessionNotificationDTO;
import com.shanyangcode.userservice.model.dto.request.InviteGroupRequest;
import com.shanyangcode.userservice.model.dto.response.InviteGroupResponse;
import com.shanyangcode.userservice.model.entity.Friend;
import com.shanyangcode.userservice.model.entity.Session;
import com.shanyangcode.userservice.model.entity.UserSession;
import com.shanyangcode.userservice.service.GroupService;
import com.shanyangcode.userservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupServiceImpl implements GroupService {
    private static final int OWNER = 0, ADMIN = 1, MEMBER = 2;
    private static final int ACTIVE = 0;
    private final SessionMapper sessions;
    private final UserSessionMapper members;
    private final FriendMapper friends;
    private final NotificationService notifications;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public InviteGroupResponse inviteGroup(InviteGroupRequest request) {
        Long sessionId = request.getSessionId();
        Long inviter = request.getInviterId();
        Set<Long> requested = new LinkedHashSet<>(request.getInviteeIds());

        // 同一群的邀请按会话行串行处理，避免两个管理员同时判定同一人尚未入群。
        Session group = sessions.selectOne(new LambdaQueryWrapper<Session>()
                .eq(Session::getSessionId, sessionId).eq(Session::getStatus, ACTIVE).last("FOR UPDATE"));
        ThrowUtils.throwIf(group == null, ErrorCode.NOT_FOUND_ERROR, "群聊不存在或已解散");
        ThrowUtils.throwIf(group.getType() != SessionTypeConstant.GROUP_TYPE, ErrorCode.PARAMS_ERROR, "该会话不是群聊");
        UserSession actor = members.selectOne(activeMembers(sessionId).eq(UserSession::getUserId, inviter));
        ThrowUtils.throwIf(actor == null || (actor.getRole() != OWNER && actor.getRole() != ADMIN),
                ErrorCode.NO_AUTH_ERROR, "只有群主或管理员可以邀请成员");

        Set<Long> eligible = friends.selectList(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, inviter).eq(Friend::getStatus, FriendStatusEnum.NORMAL.getCode())
                .in(Friend::getFriendId, requested)).stream().map(Friend::getFriendId).collect(Collectors.toSet());
        // 已占用复合主键的关系不重复插入，也不擅自恢复已停用关系。
        members.selectList(new LambdaQueryWrapper<UserSession>().eq(UserSession::getSessionId, sessionId)
                .in(UserSession::getUserId, requested)).forEach(m -> eligible.remove(m.getUserId()));
        eligible.remove(inviter);

        List<Long> added = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (Long id : requested) {
            if (!eligible.contains(id)) {
                failed.add(id.toString());
                continue;
            }
            UserSession member = new UserSession();
            member.setUserId(id);
            member.setSessionId(sessionId);
            member.setRole(MEMBER);
            member.setStatus(ACTIVE);
            ThrowUtils.throwIf(members.insert(member) != 1, ErrorCode.SYSTEM_ERROR);
            added.add(id);
        }
        if (!added.isEmpty()) {
            UserSession owner = actor.getRole() == OWNER ? actor :
                    members.selectOne(activeMembers(sessionId).eq(UserSession::getRole, OWNER));
            ThrowUtils.throwIf(owner == null, ErrorCode.NOT_FOUND_ERROR, "群主信息不存在");
            NewGroupSessionNotificationDTO notice = new NewGroupSessionNotificationDTO();
            notice.setCreatorId(owner.getUserId());
            notice.setSessionName(group.getName());
            notice.setAvatar(group.getAvatar());
            notice.setMembersCount(Math.toIntExact(members.selectCount(activeMembers(sessionId))));
            notifyAfterCommit(added, sessionId, notice);
        }
        InviteGroupResponse result = new InviteGroupResponse();
        result.setSuccessIds(added.stream().map(String::valueOf).toList());
        result.setFailedIds(failed);
        return result;
    }

    private LambdaQueryWrapper<UserSession> activeMembers(Long sessionId) {
        return new LambdaQueryWrapper<UserSession>().eq(UserSession::getSessionId, sessionId)
                .eq(UserSession::getStatus, ACTIVE);
    }

    private void notifyAfterCommit(List<Long> added, Long sessionId, NewGroupSessionNotificationDTO notice) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (Long id : added) {
                    try {
                        notifications.pushGroupNewSession(id, sessionId, notice);
                    } catch (RuntimeException e) {
                        log.warn("群成员已入库，通知发送失败 sessionId={}, userId={}", sessionId, id, e);
                    }
                }
            }
        });
    }
}
