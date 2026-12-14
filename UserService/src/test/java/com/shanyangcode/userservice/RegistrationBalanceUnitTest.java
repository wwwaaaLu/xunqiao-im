package com.shanyangcode.userservice;

import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.common.utils.SecuritySecrets;
import com.shanyangcode.userservice.mapper.UserBalanceMapper;
import com.shanyangcode.userservice.model.dto.request.UserRegisterRequest;
import com.shanyangcode.userservice.model.entity.*;
import com.shanyangcode.userservice.model.vo.LoginAndRegisterResponse;
import com.shanyangcode.userservice.service.*;
import com.shanyangcode.userservice.service.impl.UserServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegistrationBalanceUnitTest {
    private final UserServiceImpl target = spy(new UserServiceImpl());
    private final UserBalanceMapper balances = mock(UserBalanceMapper.class);
    private final SessionService sessions = mock(SessionService.class);
    private final UserSessionService members = mock(UserSessionService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
    private final Connection connection = mock(Connection.class);
    private final UserRegisterRequest request = new UserRegisterRequest();
    private UserService service;

    @BeforeEach
    void setup() throws Exception {
        var db = mock(DataSource.class);
        when(db.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new DataSourceTransactionManager(db));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(tx);
        service = (UserService) proxy.getProxy();

        ReflectionTestUtils.setField(target, "userBalanceMapper", balances);
        ReflectionTestUtils.setField(target, "sessionService", sessions);
        ReflectionTestUtils.setField(target, "userSessionService", members);
        ReflectionTestUtils.setField(target, "stringRedisTemplate", redis);
        request.setEmail("new@example.invalid");
        request.setCode("123456");
        request.setPassword("test-only");
        request.setConfirmPassword(request.getPassword());
        when(redis.opsForValue().get(request.getEmail())).thenReturn(request.getCode());
        doReturn(true).when(target).save(any(User.class));
        doReturn(null, new User()).when(target).getUser(request.getEmail());
        doReturn(new LoginAndRegisterResponse()).when(target).createJwt(any());
    }

    private void register() {
        try (var secrets = mockStatic(SecuritySecrets.class)) {
            secrets.when(() -> SecuritySecrets.requireValue(eq("PASSWORD_SALT"), any())).thenReturn("test");
            service.register(request);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 100000})
    void initializesOnlyTheRegisteredUsersAccount(long amount) throws Exception {
        if (amount > 0) ReflectionTestUtils.setField(target, "initialBalanceFen", amount);
        when(balances.insert(any(UserBalance.class))).thenReturn(1);
        when(sessions.save(any(Session.class))).thenReturn(true);
        when(members.saveBatch(anyList())).thenReturn(true);
        register();
        var user = ArgumentCaptor.forClass(User.class);
        var account = ArgumentCaptor.forClass(UserBalance.class);
        verify(target).save(user.capture());
        verify(balances).insert(account.capture());
        assertNotNull(user.getValue().getUserId());
        assertEquals(user.getValue().getUserId(), account.getValue().getUserId());
        assertEquals(amount, account.getValue().getBalance());
        verify(connection).commit();
    }

    @Test
    void missingBalanceInsertRollsBackAndKeepsCaptcha() throws Exception {
        when(balances.insert(any(UserBalance.class))).thenReturn(0);
        assertThrows(BusinessException.class, this::register);
        verify(connection).rollback();
        verify(redis, never()).delete(request.getEmail());
        verify(target, never()).createJwt(any());
        verifyNoInteractions(sessions);
    }
}
