package com.shanyangcode.offlinedataservice;

import com.alibaba.fastjson2.JSON;
import com.alibaba.otter.canal.client.CanalConnector;
import com.alibaba.otter.canal.protocol.CanalEntry;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.shanyangcode.common.constant.CommonConstant;
import com.shanyangcode.common.model.vo.MessageResponse;
import com.shanyangcode.offlinedataservice.client.CanalClient;
import com.shanyangcode.offlinedataservice.client.UserServiceClient;
import com.shanyangcode.offlinedataservice.consumer.ConsumerOfflineService;
import com.shanyangcode.offlinedataservice.mapper.MessageMapper;
import com.shanyangcode.offlinedataservice.model.dto.HistoryMessageRequest;
import com.shanyangcode.offlinedataservice.model.dto.OfflineMessageRequest;
import com.shanyangcode.offlinedataservice.model.entity.Message;
import com.shanyangcode.offlinedataservice.service.impl.MessageServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class MessageStorageUnitTest {
    private static final String KEY = CommonConstant.SESSION_KEY_REDIS + 17L;
    private static final String EVENT = """
            {"sessionId":17,"senderId":7,"messageId":61,"type":0,"sessionType":1,
             "createdTime":1710000000123,"body":{"content":"hello","replyId":60}}
            """;
    private final long now = System.currentTimeMillis();
    private final long coldTime = now - CommonConstant.SEVEN_DAYS_MILLIS - 60000;
    private final MessageMapper mapper = mock(MessageMapper.class);
    private final UserServiceClient users = mock(UserServiceClient.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ZSetOperations<String, String> zset = mock(ZSetOperations.class);
    private final MessageServiceImpl service = new MessageServiceImpl();
    private final ConsumerOfflineService listener = new ConsumerOfflineService();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(listener, "messageService", service);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "messageMapper", mapper);
        ReflectionTestUtils.setField(service, "userServiceClient", users);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        when(redis.opsForZSet()).thenReturn(zset);
    }

    @Test
    void storeListenerMapsEnvelopeAndBodyIntoOneInsert() {
        when(mapper.insert(any(Message.class))).thenReturn(1);
        listener.consume(EVENT);
        var row = ArgumentCaptor.forClass(Message.class);
        verify(mapper).insert(row.capture());
        Message saved = row.getValue();
        assertEquals(61L, saved.getMessageId());
        assertEquals(17L, saved.getSessionId());
        assertEquals(7L, saved.getSenderId());
        assertEquals(1, saved.getSessionType());
        assertEquals("hello", saved.getContent());
        assertEquals(60L, saved.getReplyId());
        assertEquals(new Date(1710000000123L), saved.getCreatedTime());
    }

    @Test
    void insertFailureReachesStoreListenerCaller() {
        var failure = new DataAccessResourceFailureException("unavailable");
        when(mapper.insert(any(Message.class))).thenThrow(failure);
        assertSame(failure, assertThrows(DataAccessResourceFailureException.class, () -> listener.consume(EVENT)));
    }

    @Test
    void canalInsertScoresAtMillisecondPrecisionAndTrimsSevenDayWindow() {
        var connector = mock(CanalConnector.class);
        var canal = new CanalClient(connector, redis);
        when(redis.executePipelined(any(SessionCallback.class))).thenAnswer(invocation -> {
            SessionCallback<?> callback = invocation.getArgument(0);
            callback.execute(redis);
            return List.of();
        });
        long before = System.currentTimeMillis();
        ReflectionTestUtils.invokeMethod(canal, "processBatch", 42L, insertBatch());
        verify(connector).ack(42L);
        var json = ArgumentCaptor.forClass(String.class);
        verify(zset).add(eq(KEY), json.capture(), eq((double) now));
        assertEquals(62L, JSON.parseObject(json.getValue(), MessageResponse.class).getMessageId());
        var cutoff = ArgumentCaptor.forClass(Double.class);
        verify(zset).removeRangeByScore(eq(KEY), eq(0d), cutoff.capture());
        assertTrue(cutoff.getValue() >= before - CommonConstant.SEVEN_DAYS_MILLIS);
        assertTrue(cutoff.getValue() <= System.currentTimeMillis() - CommonConstant.SEVEN_DAYS_MILLIS);
    }

    @Test
    void redisWriteFailureRollsBackBatchInsteadOfAcknowledgingIt() {
        var connector = mock(CanalConnector.class);
        var canal = new CanalClient(connector, redis);
        var failure = new DataAccessResourceFailureException("cache unavailable");
        when(redis.executePipelined(any(SessionCallback.class))).thenThrow(failure);
        assertSame(failure, assertThrows(DataAccessResourceFailureException.class, () ->
                ReflectionTestUtils.invokeMethod(canal, "processBatch", 42L, insertBatch())));
        verify(connector).rollback(42L);
        verify(connector, never()).ack(anyLong());
    }

    @Test
    void historyFillsOnlyRemainingSlotsAndDoesNotOverlapTheHotWindow() {
        var firstHotScore = ArgumentCaptor.forClass(Double.class);
        when(zset.reverseRangeByScore(eq(KEY), firstHotScore.capture(), eq((double) now - 1), eq(0L), eq(2L)))
                .thenReturn(Set.of(hotJson(now - 50)));
        when(mapper.selectList(any())).thenReturn(List.of(coldMessage()));
        var page = service.getHistoryMessages(history(now, 2));
        assertEquals(List.of(62L, 61L), page.stream().map(MessageResponse::getMessageId).toList());
        assertEquals(Long.toString(now - 50), page.get(0).getCreatedTime());
        QueryWrapper<Message> query = capturedQuery();
        assertTrue(query.getSqlSegment().contains("created_time <"));
        assertTrue(query.getSqlSegment().endsWith("ORDER BY created_time DESC LIMIT 1"));
        assertTrue(query.getParamNameValuePairs().containsValue(new Date(firstHotScore.getValue().longValue())));
    }

    @Test
    void coldHistoryRespectsExclusiveCursorAndLimitWithoutRedis() {
        when(mapper.selectList(any())).thenReturn(List.of(coldMessage()));
        var page = service.getHistoryMessages(history(coldTime + 1, 3));
        assertEquals("old", page.get(0).getBody().getContent());
        QueryWrapper<Message> query = capturedQuery();
        assertTrue(query.getSqlSegment().endsWith("ORDER BY created_time DESC LIMIT 3"));
        assertTrue(query.getParamNameValuePairs().containsValue(new Date(coldTime + 1)));
        verifyNoInteractions(zset);
    }

    @Test
    void recentOfflineReadExcludesCursorAndOmitsEmptySessions() {
        when(users.getSessionIdsByUserId(7L)).thenReturn(List.of(17L, 18L));
        when(zset.rangeByScore(KEY, now - 99, Double.MAX_VALUE)).thenReturn(Set.of(hotJson(now - 50)));
        var result = service.getOfflineMessages(offline(now - 100));
        assertEquals(Set.of(17L), result.keySet());
        assertEquals(Long.toString(now - 50), result.get(17L).get(0).getCreatedTime());
        verifyNoInteractions(mapper);
    }

    @Test
    void longAbsenceIncludesColdCutoffAndMergesInAscendingOrder() {
        when(users.getSessionIdsByUserId(7L)).thenReturn(List.of(17L));
        var firstHotScore = ArgumentCaptor.forClass(Double.class);
        when(zset.rangeByScore(eq(KEY), firstHotScore.capture(), eq(Double.MAX_VALUE)))
                .thenReturn(Set.of(hotJson(now - 50)));
        when(mapper.selectList(any())).thenReturn(List.of(coldMessage()));
        var messages = service.getOfflineMessages(offline(coldTime - 1)).get(17L);
        assertEquals(List.of(61L, 62L), messages.stream().map(MessageResponse::getMessageId).toList());
        QueryWrapper<Message> query = capturedQuery();
        assertTrue(query.getSqlSegment().contains("created_time >"));
        assertTrue(query.getSqlSegment().contains("created_time <="));
        assertTrue(query.getParamNameValuePairs().containsValue(new Date(coldTime - 1)));
        assertTrue(query.getParamNameValuePairs().containsValue(new Date(firstHotScore.getValue().longValue() - 1)));
    }

    @Test
    void invalidCursorsAndMissingMembershipDoNotTouchStorage() {
        assertTrue(service.getOfflineMessages(new OfflineMessageRequest()).isEmpty());
        assertTrue(service.getOfflineMessages(offline(Long.MAX_VALUE)).isEmpty());
        assertTrue(service.getHistoryMessages(history(now, 0)).isEmpty());
        verifyNoInteractions(users);
        when(users.getSessionIdsByUserId(7L)).thenReturn(List.of());
        assertTrue(service.getOfflineMessages(offline(now - 1)).isEmpty());
        verifyNoInteractions(mapper, zset);
    }

    private QueryWrapper<Message> capturedQuery() {
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectList(query.capture());
        assertTrue(query.getValue().getSqlSegment().contains("session_id ="));
        assertTrue(query.getValue().getParamNameValuePairs().containsValue(17L));
        return query.getValue();
    }

    private List<CanalEntry.Entry> insertBatch() {
        var columns = List.of(column("session_id", "17"), column("message_id", "62"),
                column("sender_id", "7"), column("type", "0"), column("session_type", "1"),
                column("content", "hello"), column("created_time", databaseTime(now)));
        var change = CanalEntry.RowChange.newBuilder().setEventType(CanalEntry.EventType.INSERT)
                .addRowDatas(CanalEntry.RowData.newBuilder().addAllAfterColumns(columns)).build();
        var header = CanalEntry.Header.newBuilder().setSchemaName("infinitechat").setTableName("message");
        return List.of(CanalEntry.Entry.newBuilder().setHeader(header)
                .setEntryType(CanalEntry.EntryType.ROWDATA).setStoreValue(change.toByteString()).build());
    }

    private static CanalEntry.Column column(String name, String value) {
        return CanalEntry.Column.newBuilder().setName(name).setValue(value).build();
    }

    private static String databaseTime(long time) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                .withZone(ZoneId.of("Asia/Shanghai")).format(Instant.ofEpochMilli(time));
    }

    private static String hotJson(long time) {
        MessageResponse hot = new MessageResponse();
        hot.setSessionId(17L);
        hot.setMessageId(62L);
        hot.setCreatedTime(databaseTime(time));
        return JSON.toJSONString(hot);
    }

    private Message coldMessage() {
        Message old = new Message();
        old.setSessionId(17L);
        old.setMessageId(61L);
        old.setCreatedTime(new Date(coldTime));
        old.setContent("old");
        return old;
    }

    private static HistoryMessageRequest history(long cursor, int limit) {
        var request = new HistoryMessageRequest();
        request.setSessionId(17L);
        request.setBeforeTime(cursor);
        request.setLimit(limit);
        return request;
    }

    private static OfflineMessageRequest offline(long cursor) {
        var request = new OfflineMessageRequest();
        request.setUserId(7L);
        request.setOfflineTime(cursor);
        return request;
    }
}
