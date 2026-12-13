package com.shanyangcode.userservice;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.shanyangcode.common.constant.SessionTypeConstant;
import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.userservice.constants.FriendApplicationStatusEnum;
import com.shanyangcode.userservice.constants.KafkaTopicConstant;
import com.shanyangcode.userservice.mapper.ApplyFriendMapper;
import com.shanyangcode.userservice.mapper.FriendMapper;
import com.shanyangcode.userservice.model.dto.ModifyFriendApplicationResponse;
import com.shanyangcode.userservice.model.entity.*;
import com.shanyangcode.userservice.service.*;
import com.shanyangcode.userservice.service.impl.ApplyFriendServiceImpl;
import com.shanyangcode.userservice.service.impl.FriendServiceImpl;
import com.shanyangcode.userservice.service.impl.NotificationServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.shanyangcode.userservice.constants.FriendApplicationStatusEnum.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class FriendAcceptanceUnitTest {
    private final ApplyFriendMapper applications = mock(ApplyFriendMapper.class);
    private final FriendMapper friends = mock(FriendMapper.class);
    private final UserService users = mock(UserService.class);
    private final SessionService sessions = mock(SessionService.class);
    private final UserSessionService members = mock(UserSessionService.class);
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final Connection connection = mock(Connection.class);
    private final ApplyFriend application = new ApplyFriend().setApplyFriendId(81L)
            .setSenderId(7L).setReceiverId(9L).setStatus(UNREAD.getCode());
    private ApplyFriendService service;

    @BeforeAll
    static void registerColumns() {
        for (var type : List.of(ApplyFriend.class, Friend.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(),
                    type.getSimpleName()), type);
        }
    }

    @BeforeEach
    void setup() throws SQLException {
        DataSource db = mock(DataSource.class);
        when(db.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new DataSourceTransactionManager(db));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var notifications = new NotificationServiceImpl(kafka);
        var relations = new FriendServiceImpl(users, null, null, friends, applications, null,
                sessions, notifications, members);
        ReflectionTestUtils.setField(relations, "baseMapper", friends);
        ReflectionTestUtils.setField(relations, "entityClass", Friend.class);
        var inner = new ProxyFactory(relations);
        inner.addAdvice(tx);
        var requests = new ApplyFriendServiceImpl((FriendService) inner.getProxy(), users,
                notifications, kafka, applications);
        ReflectionTestUtils.setField(requests, "baseMapper", applications);
        var outer = new ProxyFactory(requests);
        outer.addAdvice(tx);
        service = (ApplyFriendService) outer.getProxy();
        when(applications.selectOne(any(), eq(true))).thenReturn(application);
    }

    private void allowWrites() {
        when(applications.update(isNull(), any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            return 1;
        });
        for (long id : List.of(7L, 9L)) {
            User user = new User();
            user.setUserId(id);
            user.setNickname("user-" + id);
            when(users.getById(id)).thenReturn(user);
        }
        when(friends.insert(any(Friend.class))).thenReturn(1);
        when(sessions.save(any(Session.class))).thenReturn(true);
    }

    private ModifyFriendApplicationResponse accept() {
        return service.modifyApplicationStatus(9L, List.of(7L), ACCEPTED.getCode());
    }

    @Test
    void acceptanceCreatesBothDirectionsAndOneSharedSession() throws SQLException {
        allowWrites();
        when(members.save(any(UserSession.class))).thenReturn(true);
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(new CompletableFuture<>());
        var response = accept();
        long sessionId = Long.parseLong(response.getSessionId());
        assertEquals("7", response.getUserId());
        verify(applications).update(isNull(), argThat(wrapper -> {
            var update = (LambdaUpdateWrapper<ApplyFriend>) wrapper;
            String sql = update.getSqlSegment();
            return sql.contains("apply_friend_id =") && sql.contains("status IN")
                    && update.getSqlSet().contains("status=")
                    && update.getParamNameValuePairs().values().containsAll(
                            List.of(81L, UNREAD.getCode(), READ.getCode(), ACCEPTED.getCode()));
        }));
        var relations = ArgumentCaptor.forClass(Friend.class);
        verify(friends, times(2)).insert(relations.capture());
        assertEquals(List.of("9:7", "7:9"), relations.getAllValues().stream()
                .map(f -> f.getUserId() + ":" + f.getFriendId()).toList());
        verify(sessions).save(argThat(s -> s.getSessionId() == sessionId
                && s.getType().equals(SessionTypeConstant.SIGNAL_TYPE)));
        var rows = ArgumentCaptor.forClass(UserSession.class);
        verify(members, times(2)).save(rows.capture());
        assertEquals(List.of(9L, 7L), rows.getAllValues().stream().map(UserSession::getUserId).toList());
        assertTrue(rows.getAllValues().stream().allMatch(m -> m.getSessionId() == sessionId));
        var payload = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq(KafkaTopicConstant.TOPIC_SYSTEM_NOTIFICATION), eq("7"), payload.capture());
        var event = JSONUtil.parseObj(payload.getValue());
        assertEquals(sessionId, event.getLong("sessionId"));
        assertEquals(9L, event.getLong("senderId"));
        verify(connection).commit();
        verify(connection, never()).rollback();
    }

    @Test
    void secondMemberFailureRollsBackOuterTransactionBeforeNotification() throws SQLException {
        application.setStatus(READ.getCode());
        allowWrites();
        var failure = new DataIntegrityViolationException("member insert failed");
        when(members.save(any(UserSession.class))).thenReturn(true).thenThrow(failure);
        assertSame(failure, assertThrows(DataIntegrityViolationException.class, this::accept));
        verify(members, times(2)).save(any(UserSession.class));
        verify(connection).rollback();
        verify(connection, never()).commit();
        verifyNoInteractions(kafka);
    }

    @ParameterizedTest
    @EnumSource(value = FriendApplicationStatusEnum.class, names = {"ACCEPTED", "EXPIRED"})
    void alreadyProcessedOrExpiredApplicationCannotCreateAnotherSession(FriendApplicationStatusEnum state) {
        application.setStatus(state.getCode());
        assertThrows(BusinessException.class, this::accept);
        verify(applications, never()).update(any(), any());
        verifyNoInteractions(friends, sessions, members, kafka);
    }

    @Test
    void lostStatusRaceStopsBeforeAnyRelationWrites() throws SQLException {
        when(applications.update(isNull(), any())).thenReturn(0);
        assertThrows(BusinessException.class, this::accept);
        verify(applications).update(isNull(), any());
        verifyNoInteractions(friends, sessions, members, kafka);
        verify(connection).rollback();
    }
}
