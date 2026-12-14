package com.shanyangcode.redpacketservice;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.redpacketservice.config.KafkaConfig;
import com.shanyangcode.redpacketservice.constant.BalanceLogConstant;
import com.shanyangcode.redpacketservice.consumer.RedPacketConsumer;
import com.shanyangcode.redpacketservice.mapper.*;
import com.shanyangcode.redpacketservice.model.entity.*;
import com.shanyangcode.redpacketservice.service.RedPacketService;
import com.shanyangcode.redpacketservice.service.impl.RedPacketServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.core.NestedRuntimeException;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RedPacketSettlementUnitTest {
    private static final long TIME = 1710000000123L;
    private static final String EVENT =
            """
            {"redPacketId":42,"userId":7,"receivedAmount":125,"receiveTime":1710000000123}
            """;
    private final RedPacketReceiveMapper receipts = mock(RedPacketReceiveMapper.class);
    private final UserBalanceMapper balances = mock(UserBalanceMapper.class);
    private final BalanceLogMapper logs = mock(BalanceLogMapper.class);
    private final RedPacketMapper packets = mock(RedPacketMapper.class);
    private final Connection connection = mock(Connection.class);
    private RedPacketConsumer consumer;

    @BeforeAll
    static void registerColumns() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"),
                UserBalance.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "packet"),
                RedPacket.class);
    }

    @BeforeEach
    void createListener() throws SQLException {
        // Spring 读取真实 @Transactional，连接和 Mapper 均是替身，不执行 SQL。
        DataSource db = mock(DataSource.class);
        when(db.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        RedPacketService service = new RedPacketServiceImpl(packets, balances, logs, null, null,
                null, null, null, receipts, null);
        ProxyFactory proxy = new ProxyFactory(service);
        var tx = new TransactionInterceptor();
        tx.setTransactionManager(new DataSourceTransactionManager(db));
        tx.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(tx);
        consumer = new RedPacketConsumer((RedPacketService) proxy.getProxy());
    }

    @Test
    void replayAfterCommitDoesNotCreditOrLogTwice() throws SQLException {
        when(receipts.insert(any(RedPacketReceive.class))).thenReturn(1)
                .thenThrow(new DuplicateKeyException("uk_packet_receiver"));
        when(balances.update(isNull(), any())).thenReturn(1);
        when(logs.insert(any(BalanceLog.class))).thenReturn(1);

        consumer.handleRedPacketReceive(EVENT);
        var receipt = ArgumentCaptor.forClass(RedPacketReceive.class);
        verify(receipts).insert(receipt.capture());
        RedPacketReceive row = receipt.getValue();
        assertEquals(42L, row.getRedPacketId());
        assertEquals(7L, row.getReceiverId());
        assertEquals(125L, row.getAmount());
        assertEquals(new Date(TIME), row.getReceivedAt());
        verify(connection).commit();

        when(receipts.selectOne(any())).thenReturn(row);
        consumer.handleRedPacketReceive(EVENT);
        verify(receipts, times(2)).insert(any(RedPacketReceive.class));
        verify(receipts).selectOne(argThat(wrapper -> {
            var query = (QueryWrapper<RedPacketReceive>) wrapper;
            String sql = query.getSqlSegment();
            return sql.contains("red_packet_id =") && sql.contains("receiver_id =")
                    && query.getParamNameValuePairs().values().containsAll(List.of(42L, 7L));
        }));
        verify(balances).update(isNull(), argThat(wrapper -> {
            var update = (LambdaUpdateWrapper<UserBalance>) wrapper;
            return update.getSqlSet().contains("balance = balance + 125")
                    && update.getSqlSegment().contains("user_id =")
                    && update.getParamNameValuePairs().containsValue(7L);
        }));
        verify(logs).insert(argThat((BalanceLog log) -> log.getUserId() == 7L
                && log.getAmount() == 125L && log.getRelatedId() == 42L
                && log.getType() == BalanceLogConstant.TYPE_RECEIVE));
        verifyNoMoreInteractions(balances, logs);
        verify(connection, times(2)).commit();
    }

    @Test
    void primaryKeyCollisionWithoutBusinessRecordIsNotAReplay() throws SQLException {
        DuplicateKeyException collision = new DuplicateKeyException("PRIMARY");
        when(receipts.insert(any(RedPacketReceive.class))).thenThrow(collision);
        assertSame(collision, assertThrows(DuplicateKeyException.class,
                () -> consumer.handleRedPacketReceive(EVENT)));
        verifyNoInteractions(balances, logs);
        assertRolledBack();
    }

    @Test
    void conflictingAmountCannotBeAcknowledgedAsDuplicate() throws SQLException {
        RedPacketReceive previous = new RedPacketReceive();
        previous.setAmount(126L);
        previous.setReceivedAt(new Date(TIME));
        when(receipts.insert(any(RedPacketReceive.class))).thenThrow(new DuplicateKeyException("conflict"));
        when(receipts.selectOne(any())).thenReturn(previous);
        assertThrows(DuplicateKeyException.class, () -> consumer.handleRedPacketReceive(EVENT));
        verifyNoInteractions(balances, logs);
        assertRolledBack();
    }

    @Test
    void noReceiptWrittenStopsBeforeCrediting() throws SQLException {
        when(receipts.insert(any(RedPacketReceive.class))).thenReturn(0);
        assertThrows(BusinessException.class, () -> consumer.handleRedPacketReceive(EVENT));
        verifyNoInteractions(balances, logs);
        assertRolledBack();
    }

    @Test
    void missingBalanceAbortsSettlement() throws SQLException {
        when(receipts.insert(any(RedPacketReceive.class))).thenReturn(1);
        when(balances.update(isNull(), any())).thenReturn(0);
        assertThrows(BusinessException.class, () -> consumer.handleRedPacketReceive(EVENT));
        verify(balances).update(isNull(), any());
        verifyNoInteractions(logs);
        assertRolledBack();
    }

    @Test
    void ledgerConflictPropagatesThroughListenerAndRollsBack() throws SQLException {
        when(receipts.insert(any(RedPacketReceive.class))).thenReturn(1);
        when(balances.update(isNull(), any())).thenReturn(1);
        DuplicateKeyException failure = new DuplicateKeyException("ledger");
        when(logs.insert(any(BalanceLog.class))).thenThrow(failure);
        assertSame(failure, assertThrows(DuplicateKeyException.class,
                () -> consumer.handleRedPacketReceive(EVENT)));
        verify(balances).update(isNull(), any());
        assertRolledBack();
    }

    @Test
    void zeroLedgerWritesCannotCommit() throws SQLException {
        when(receipts.insert(any(RedPacketReceive.class))).thenReturn(1);
        when(balances.update(isNull(), any())).thenReturn(1);
        when(logs.insert(any(BalanceLog.class))).thenReturn(0);
        assertThrows(BusinessException.class, () -> consumer.handleRedPacketReceive(EVENT));
        verify(logs).insert(any(BalanceLog.class));
        assertRolledBack();
    }

    @Test
    void staleCompletionCannotOverwriteConcurrentExpiration() throws SQLException {
        var packet = new RedPacket();
        packet.setStatus(com.shanyangcode.redpacketservice.constant.RedPacketConstant.STATUS_NOT_COMPLETED);
        when(packets.selectById(42L)).thenReturn(packet);
        when(packets.update(isNull(), any())).thenReturn(0);
        consumer.handleRedPacketCompleted("{\"redPacketId\":42}");
        verify(packets).update(isNull(), any());
        verify(packets, never()).updateById(any(RedPacket.class));
        verify(connection).commit();
    }

    @Test
    void completedListenerPropagatesDatabaseFailure() throws SQLException {
        var failure = new TransientDataAccessResourceException("unavailable");
        when(packets.selectById(42L)).thenThrow(failure);
        assertSame(failure, assertThrows(TransientDataAccessResourceException.class,
                () -> consumer.handleRedPacketCompleted("{\"redPacketId\":42}")));
        assertRolledBack();
    }

    @Test
    void invalidAmountRejectedBeforeTransaction() {
        assertThrows(IllegalArgumentException.class,
                () -> consumer.handleRedPacketReceive(EVENT.replace("125,", "-1,")));
        verifyNoInteractions(connection, receipts, balances, logs);
    }

    @Test
    void databaseFailureSeeksBackToFailedRecord() {
        DefaultErrorHandler handler = new KafkaConfig().redPacketErrorHandler();
        Consumer<?, ?> kafka = mock(Consumer.class);
        var record = new ConsumerRecord<>(KafkaConfig.TOPIC_REDPACKET_RECEIVE, 1, 82L, "42", EVENT);
        var failure = new TransientDataAccessResourceException("unavailable");
        assertFalse(handler.isAckAfterHandle());
        var retry = assertThrows(NestedRuntimeException.class, () -> handler.handleRemaining(failure, List.of(record),
                kafka, mock(MessageListenerContainer.class)));
        assertSame(failure, retry.getCause());
        verify(kafka).seek(new TopicPartition(record.topic(), 1), 82L);
        verify(kafka, never()).commitSync();
    }

    private void assertRolledBack() throws SQLException {
        verify(connection).rollback();
        verify(connection, never()).commit();
    }
}
