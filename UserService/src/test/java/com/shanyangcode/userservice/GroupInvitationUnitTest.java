package com.shanyangcode.userservice;

import com.shanyangcode.common.common.ErrorCode;
import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.common.utils.JwtUtil;
import com.shanyangcode.userservice.controller.GroupController;
import com.shanyangcode.userservice.mapper.*;
import com.shanyangcode.userservice.model.dto.request.InviteGroupRequest;
import com.shanyangcode.userservice.model.entity.*;
import com.shanyangcode.userservice.service.*;
import com.shanyangcode.userservice.service.impl.GroupServiceImpl;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupInvitationUnitTest {
    private final SessionMapper sessions = mock(SessionMapper.class);
    private final UserSessionMapper members = mock(UserSessionMapper.class);
    private final FriendMapper friends = mock(FriendMapper.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final Connection connection = mock(Connection.class);
    private final InviteGroupRequest request = new InviteGroupRequest();
    private final UserSession actor = new UserSession();
    private GroupService service;

    @BeforeEach
    void setup() throws SQLException {
        DataSource db = mock(DataSource.class);
        when(db.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new DataSourceTransactionManager(db));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var factory = new ProxyFactory(new GroupServiceImpl(sessions, members, friends, notifications));
        factory.addAdvice(tx);
        service = (GroupService) factory.getProxy();

        request.setSessionId(91L);
        request.setInviterId(5L);
        request.setInviteeIds(List.of(7L, 7L, 8L, 9L));
        Session group = new Session();
        group.setType(1);
        group.setName("测试群");
        when(sessions.selectOne(any())).thenReturn(group);
        actor.setUserId(5L);
        actor.setRole(0);
        when(members.selectOne(any())).thenReturn(actor);
        when(friends.selectList(any())).thenReturn(List.of(
                new Friend().setFriendId(7L), new Friend().setFriendId(8L)));
    }

    @Test
    void addsOnlyNewFriendsAndNotifiesAfterCommit() throws Exception {
        UserSession existing = new UserSession();
        existing.setUserId(8L);
        when(members.selectList(any())).thenReturn(List.of(existing));
        when(members.insert(any(UserSession.class))).thenReturn(1);
        when(members.selectCount(any())).thenReturn(3L);
        var result = service.inviteGroup(request);
        assertEquals(List.of("7"), result.getSuccessIds());
        assertEquals(List.of("8","9"), result.getFailedIds());
        verify(members).insert(argThat((UserSession m) -> m.getUserId() == 7L && m.getSessionId() == 91L
                && m.getRole() == 2 && m.getStatus() == 0));
        var order = inOrder(connection, notifications);
        order.verify(connection).commit();
        order.verify(notifications).pushGroupNewSession(eq(7L), eq(91L),
                argThat(n -> n.getCreatorId() == 5L && n.getMembersCount() == 3 && "测试群".equals(n.getSessionName())));
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void ordinaryMemberCannotInvite() {
        actor.setRole(2);
        var failure = assertThrows(BusinessException.class, () -> service.inviteGroup(request));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), failure.getCode());
        verifyNoInteractions(friends, notifications);
    }

    @Test
    void failedSecondInsertRollsBackWithoutNotifying() throws Exception {
        when(members.insert(any(UserSession.class))).thenReturn(1, 0);
        assertThrows(BusinessException.class, () -> service.inviteGroup(request));
        verify(connection).rollback();
        verifyNoInteractions(notifications);
    }

    @Test
    void forgedInviterDoesNotReachService() {
        var redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
        var http = new MockHttpServletRequest();
        http.addHeader("Access-Token", "test-session");
        var claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("6");
        when(redis.opsForValue().get(anyString())).thenReturn("test-session");
        try (var jwt = mockStatic(JwtUtil.class)) {
            jwt.when(() -> JwtUtil.parse("test-session")).thenReturn(claims);
            var result = new GroupController(null, service, redis).inviteGroup(request, http);
            assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), result.getCode());
            verifyNoInteractions(sessions, notifications);
        }
    }
}
