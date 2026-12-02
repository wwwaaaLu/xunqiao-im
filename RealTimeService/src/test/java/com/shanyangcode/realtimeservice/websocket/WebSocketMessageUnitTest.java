package com.shanyangcode.realtimeservice.websocket;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.shanyangcode.common.constant.CommonConstant;
import com.shanyangcode.common.model.dto.MessageRequest;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WebSocketMessageUnitTest {
    private KafkaTemplate<String, String> kafka;
    private EmbeddedChannel channel;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(kafka.send(anyString(), anyString())).thenAnswer(i -> new CompletableFuture<>());
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(i -> new CompletableFuture<>());
        channel = new EmbeddedChannel(new WebSocketHandel(kafka, redis));
    }

    @AfterEach
    void tearDown() {
        channel.finishAndReleaseAll();
        ChannelManager.removeUserChannel("1001");
        ChannelManager.removeChannelUser(channel);
    }

    private void authenticate() {
        // Represents the binding established by WebSocketAuthHeader after JWT/Redis validation.
        ChannelManager.addUserChannel("1001", channel);
        ChannelManager.addChannelUser("1001", channel);
    }

    private JSONObject payload() {
        return JSONUtil.parseObj("{\"sessionId\":2001,\"receiverId\":1002,\"senderId\":1001,"
                + "\"messageId\":1,\"type\":0,\"sessionType\":0,\"body\":{\"content\":\"hello\"}}");
    }

    private MessageRequest sentMessage() {
        ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> pushed = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq(CommonConstant.KAFKA_MESSAGE_TOPIC_STORE), stored.capture());
        verify(kafka).send(eq(CommonConstant.KAFKA_MESSAGE_TOPIC_PUSH), eq("2001"), pushed.capture());
        assertEquals(stored.getValue(), pushed.getValue(), "Both topics must carry the same server envelope");
        return JSONUtil.toBean(stored.getValue(), MessageRequest.class);
    }

    @Test
    void authenticatedMessageUsesServerIdentityAndEnvelope() {
        authenticate();
        channel.writeInbound(new TextWebSocketFrame(payload().toString()));
        MessageRequest sent = sentMessage();
        assertEquals(1001L, sent.getSenderId());
        assertEquals("hello", sent.getBody().getContent());
        assertNotNull(sent.getCreatedTime());
        assertNotEquals(1L, sent.getMessageId());
        assertTrue(channel.isActive());
    }

    @Test
    void forgedSenderIsOverriddenBeforeEitherKafkaSend() {
        authenticate();
        JSONObject request = payload().set("senderId", 9999L);
        channel.writeInbound(new TextWebSocketFrame(request.toString()));
        assertEquals(1001L, sentMessage().getSenderId());
    }

    @Test
    void clientMayOmitSenderBecauseConnectionSuppliesIt() {
        authenticate();
        JSONObject request = payload();
        request.remove("senderId");
        channel.writeInbound(new TextWebSocketFrame(request.toString()));
        assertEquals(1001L, sentMessage().getSenderId());
    }

    @Test
    void unauthenticatedMessageClosesWithoutPublishing() {
        channel.writeInbound(new TextWebSocketFrame(payload().toString()));
        assertFalse(channel.isActive());
        verifyNoInteractions(kafka);
    }

    @Test
    void malformedJsonClosesWithoutPublishing() {
        authenticate();
        channel.writeInbound(new TextWebSocketFrame("not-json"));
        assertFalse(channel.isActive());
        verifyNoInteractions(kafka);
    }

    @ParameterizedTest
    @ValueSource(strings = {"sessionId", "body", "type", "sessionType"})
    void incompleteEnvelopeCannotBePartiallyPublished(String missingField) {
        authenticate();
        JSONObject request = payload();
        request.remove(missingField);
        channel.writeInbound(new TextWebSocketFrame(request.toString()));
        assertFalse(channel.isActive());
        verifyNoInteractions(kafka);
    }

    @Test
    void synchronousBrokerFailureClosesWithoutPublishingPush() {
        authenticate();
        when(kafka.send(eq(CommonConstant.KAFKA_MESSAGE_TOPIC_STORE), anyString()))
                .thenThrow(new IllegalStateException("simulated broker failure"));
        channel.writeInbound(new TextWebSocketFrame(payload().toString()));
        assertFalse(channel.isActive());
        verify(kafka).send(eq(CommonConstant.KAFKA_MESSAGE_TOPIC_STORE), anyString());
        verify(kafka, never()).send(eq(CommonConstant.KAFKA_MESSAGE_TOPIC_PUSH), anyString(), anyString());
    }

    @Test
    void heartbeatRepliesWithoutPublishingBusinessMessage() {
        authenticate();
        channel.writeInbound(new TextWebSocketFrame("ping"));
        TextWebSocketFrame reply = channel.readOutbound();
        assertNotNull(reply);
        try { assertEquals("pong", reply.text()); }
        finally { reply.release(); }
        verifyNoInteractions(kafka);
    }
}
