package com.shanyangcode.redpacketservice;

import cn.hutool.json.JSONUtil;
import com.shanyangcode.common.exception.BusinessException;
import com.shanyangcode.redpacketservice.client.UserServiceClient;
import com.shanyangcode.redpacketservice.model.dto.RedPacketSendRequest;
import com.shanyangcode.redpacketservice.model.dto.RedPacketBody;
import com.shanyangcode.redpacketservice.service.impl.RedPacketValidationServiceImpl;
import org.springframework.test.util.ReflectionTestUtils;
import com.shanyangcode.redpacketservice.config.KafkaConfig;
import com.shanyangcode.redpacketservice.config.RedisConfig;
import com.shanyangcode.redpacketservice.constant.RedPacketConstant;
import com.shanyangcode.redpacketservice.mapper.RedPacketMapper;
import com.shanyangcode.redpacketservice.model.dto.RedPacketReceiveRequest;
import com.shanyangcode.redpacketservice.model.entity.RedPacket;
import com.shanyangcode.redpacketservice.service.impl.RedPacketServiceImpl;
import org.junit.jupiter.api.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.jse.JsePlatform;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class RedPacketClaimUnitTest {
    private final Globals lua = JsePlatform.standardGlobals();
    private final RedPacketMapper packets = mock(RedPacketMapper.class);
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedPacketReceiveRequest request = new RedPacketReceiveRequest();

    // 只模拟 Redis 命令，判重、出队顺序和返回值均由生产 Lua 脚本决定。
    private RedPacketServiceImpl withPool(String... amounts) {
        request.setUserId(7L);
        request.setRedPacketId(42L);
        var script = new RedisConfig().receiveRedPacketScript();
        var keys = List.of("redpacket:42:pool", "redpacket:42:records", "redpacket:42:allow");
        lua.load("""
                pool, records, redis, allowed = {}, {}, {}, {["7"]=true}
                function redis.call(cmd, key, field, value)
                    if cmd == 'SISMEMBER' and key == KEYS[3] then return allowed[field] and 1 or 0 end
                    if cmd == 'EXPIRE' and key == KEYS[2] then return 1 end
                    if cmd == 'HEXISTS' and key == KEYS[2] then return records[field] and 1 or 0 end
                    if cmd == 'LPOP' and key == KEYS[1] then return table.remove(pool, 1) or false end
                    if cmd == 'HSET' and key == KEYS[2] then records[field] = value; return 1 end
                    if cmd == 'LLEN' and key == KEYS[1] then return #pool end
                    error(cmd .. ' ' .. key)
                end
                """).call();
        for (int i = 0; i < amounts.length; i++) {
            lua.get("pool").set(i + 1, LuaValue.valueOf(amounts[i]));
        }
        lua.set("KEYS", LuaValue.listOf(keys.stream().map(LuaValue::valueOf).toArray(LuaValue[]::new)));
        lua.set("ARGV", LuaValue.listOf(new LuaValue[]{LuaValue.valueOf("7")}));
        var claim = lua.load(script.getScriptAsString());
        when(redis.execute(script, keys, "7")).thenAnswer(call -> {
            LuaValue result = claim.call();
            return IntStream.rangeClosed(1, result.length()).mapToObj(i -> result.get(i).tolong()).toList();
        });
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.get(keys.get(1), "7")).thenAnswer(call -> lua.get("records").get("7").tojstring());
        return new RedPacketServiceImpl(packets, null, null, redis, kafka, null, null, script, null, null);
    }

    @Test
    void singlePacketHasOnlyOneEligibleReceiverEvenWithoutOptionalChecks() {
        var service = new RedPacketValidationServiceImpl();
        var send = new RedPacketSendRequest();
        send.setBody(new RedPacketBody());
        send.getBody().setTotalCount(1);
        send.setSessionType(0);
        send.setSenderId(5L);
        send.setReceiverId(7L);
        assertEquals(List.of(7L), service.validateSendPermission(send));
        send.setReceiverId(5L);
        assertThrows(BusinessException.class, () -> service.validateSendPermission(send));
    }

    @Test
    void groupRequiresSnapshotContainingSenderAndEnoughMembers() {
        var client = mock(UserServiceClient.class);
        var service = new RedPacketValidationServiceImpl();
        ReflectionTestUtils.setField(service, "userServiceClient", client);
        var send = new RedPacketSendRequest();
        send.setSessionId(91L);
        send.setSessionType(1);
        send.setSenderId(5L);
        send.setBody(new RedPacketBody());
        send.getBody().setTotalCount(2);
        when(client.activeGroupMembers(91L)).thenReturn(List.of(), List.of(7L, 9L), List.of(5L, 7L));
        assertThrows(BusinessException.class, () -> service.validateSendPermission(send));
        assertThrows(BusinessException.class, () -> service.validateSendPermission(send));
        assertEquals(List.of(5L, 7L), service.validateSendPermission(send));
        send.getBody().setTotalCount(3);
        assertThrows(BusinessException.class, () -> service.validateSendPermission(send));
    }

    @Test
    void outsiderCannotPopOrProduceSettlement() {
        var service = withPool("125");
        lua.load("allowed = {['8']=true}").call();
        assertThrows(BusinessException.class, () -> service.receiveRedPacket(request));
        assertEquals("125", lua.get("pool").get(1).tojstring());
        assertTrue(lua.get("records").get("7").isnil());
        verifyNoInteractions(kafka);
    }

    @Test
    void invalidReceiverRejectedBeforeConsumingMoney() {
        var service = withPool("125");
        request.setUserId(null);
        assertThrows(BusinessException.class, () -> service.receiveRedPacket(request));
        verifyNoInteractions(redis, kafka);
        assertEquals(1, lua.get("pool").length());
    }

    @Test
    void repeatedClaimKeepsNextAmountAndProducesOnlyOneSettlement() {
        var service = withPool("125", "88");
        assertEquals(new BigDecimal("1.25"), service.receiveRedPacket(request).getAmount());
        var repeat = service.receiveRedPacket(request);
        assertEquals(RedPacketConstant.STATUS_ALREADY_RECEIVED, repeat.getStatus());
        assertEquals(new BigDecimal("1.25"), repeat.getAmount());
        assertEquals(1, lua.get("pool").length());
        assertEquals("88", lua.get("pool").get(1).tojstring());
        var payload = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq(KafkaConfig.TOPIC_REDPACKET_RECEIVE), payload.capture());
        var event = JSONUtil.parseObj(payload.getValue());
        assertEquals(125L, event.getLong("receivedAmount"));
        assertEquals(42L, event.getLong("redPacketId"));
        assertEquals(7L, event.getLong("userId"));
        assertTrue(event.getLong("receiveTime") > 0);
        verifyNoMoreInteractions(kafka);
    }

    @Test
    void emptyPoolChecksDatabaseWithoutProducingEvents() {
        var service = withPool();
        RedPacket packet = new RedPacket();
        packet.setStatus(RedPacketConstant.STATUS_EXPIRED);
        when(packets.selectById(42L)).thenReturn(packet);
        var result = service.receiveRedPacket(request);
        assertEquals(RedPacketConstant.STATUS_EXPIRED, result.getStatus());
        assertNull(result.getAmount());
        assertTrue(lua.get("records").get("7").isnil());
        verifyNoInteractions(kafka);
    }

    @Test
    void lastAmountProducesSettlementAndCompletion() {
        var service = withPool("1");
        var last = service.receiveRedPacket(request);
        assertEquals(RedPacketConstant.STATUS_COMPLETED, last.getStatus());
        assertEquals(new BigDecimal("0.01"), last.getAmount());
        assertEquals("1", lua.get("records").get("7").tojstring());
        verify(kafka).send(eq(KafkaConfig.TOPIC_REDPACKET_RECEIVE), anyString());
        verify(kafka).send(eq(KafkaConfig.TOPIC_REDPACKET_COMPLETED),
                argThat(json -> JSONUtil.parseObj(json).getLong("redPacketId") == 42L));
    }
}
