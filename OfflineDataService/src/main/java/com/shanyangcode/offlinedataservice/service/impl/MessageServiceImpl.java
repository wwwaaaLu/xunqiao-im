package com.shanyangcode.offlinedataservice.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;

import com.shanyangcode.common.common.ErrorCode;
import com.shanyangcode.common.constant.CommonConstant;
import com.shanyangcode.common.constant.MessageTypeConstant;
import com.shanyangcode.common.exception.ThrowUtils;
import com.shanyangcode.common.model.dto.MessageBody;
import com.shanyangcode.common.model.dto.MessageRequest;
import com.shanyangcode.common.model.vo.MessageResponse;
import com.shanyangcode.common.utils.FormatDateUtil;
import com.shanyangcode.offlinedataservice.client.AiServiceClient;
import com.shanyangcode.offlinedataservice.client.UserServiceClient;
import com.shanyangcode.offlinedataservice.mapper.MessageMapper;
import com.shanyangcode.offlinedataservice.model.dto.HistoryMessageRequest;
import com.shanyangcode.offlinedataservice.model.dto.OfflineMessageRequest;
import com.shanyangcode.offlinedataservice.model.dto.SessionSummaryRequest;
import com.shanyangcode.offlinedataservice.model.entity.Message;
import com.shanyangcode.offlinedataservice.service.MessageService;
import com.shanyangcode.offlinedataservice.util.MessageTime;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;


@Service
@Slf4j
public class MessageServiceImpl extends ServiceImpl<MessageMapper, Message>
    implements MessageService{


    @Override
    public void saveMessageToMySQL(MessageRequest messageRequest) {
        Message message = new Message();
        BeanUtil.copyProperties(messageRequest, message);
        MessageBody body = messageRequest.getBody();
        Integer type = messageRequest.getType();
        // 红包消息：将整个 body 序列化为 JSON 存入 content
        if (type != null && type == MessageTypeConstant.RED_PACKET_MESSAGE) {
            message.setContent(JSON.toJSONString(messageRequest.getBody()));
        } else {
            message.setContent(body.getContent());
        }
        message.setReplyId(body.getReplyId());
        ThrowUtils.throwIf(!this.save(message), ErrorCode.SYSTEM_ERROR);
    }


    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private MessageMapper messageMapper;

    @Resource
    private UserServiceClient userServiceClient;


    // ==================== 离线消息查询 ====================

    @Override
    public Map<Long, List<MessageResponse>> getOfflineMessages(OfflineMessageRequest request) {
        Long userId = request.getUserId();
        Long offlineTime = request.getOfflineTime();

        if (userId == null || offlineTime == null || offlineTime >= System.currentTimeMillis()) {
            return Collections.emptyMap();
        }

        // 1. 获取用户的所有会话
        List<Long> sessionIds = userServiceClient.getSessionIdsByUserId(userId);
        if (sessionIds == null || sessionIds.isEmpty()) {
            return Collections.emptyMap();
        }

        // 2. 遍历每个会话，获取离线后的消息
        Map<Long, List<MessageResponse>> result = new HashMap<>();
        long hotBoundary = System.currentTimeMillis() - CommonConstant.SEVEN_DAYS_MILLIS;

        for (Long sessionId : sessionIds) {
            List<MessageResponse> messages = getMessagesAfter(sessionId, offlineTime, hotBoundary);
            if (!messages.isEmpty()) {
                result.put(sessionId, messages);
            }
        }

        log.info("用户 {} 离线消息查询完成，共 {} 个会话有新消息", userId, result.size());
        return result;
    }

    /**
     * 获取指定时间之后的消息（离线消息）
     */
    private List<MessageResponse> getMessagesAfter(Long sessionId, long afterTime, long hotBoundary) {
        List<MessageResponse> result = new ArrayList<>();

        // 1. 查 Redis（热数据）
        if (afterTime >= hotBoundary) {
            // 离线时间在热数据范围内，直接查 Redis
            List<MessageResponse> redisMessages = getMessagesFromRedisAfter(sessionId, afterTime);
            result.addAll(redisMessages);
        } else {
            // 离线时间在冷数据范围，需要同时查 Redis 和 MySQL
            // 先查 Redis 全部热数据
            List<MessageResponse> redisMessages = getMessagesFromRedisAfter(sessionId, hotBoundary);
            result.addAll(redisMessages);

            // 再查 MySQL 冷数据
            List<MessageResponse> mysqlMessages = getMessagesFromMySQLAfter(sessionId, afterTime, hotBoundary);
            result.addAll(mysqlMessages);
        }

        // 按时间正序（旧消息在前）
        result.sort(Comparator.comparingLong(message -> Long.parseLong(message.getCreatedTime())));
        return result;
    }

    /**
     * 从 Redis 获取指定时间之后的消息
     */
    private List<MessageResponse> getMessagesFromRedisAfter(Long sessionId, long afterTime) {
        String key = CommonConstant.SESSION_KEY_REDIS + sessionId;
        // (afterTime, +inf] 开区间，不包含 afterTime 这一刻的消息
        Set<String> messageJsonSet = stringRedisTemplate.opsForZSet()
                .rangeByScore(key, afterTime + 1, Double.MAX_VALUE);

        return decodeHotMessages(messageJsonSet);
    }


    private List<MessageResponse> decodeHotMessages(Set<String> messageJsonSet) {
        if (messageJsonSet == null || messageJsonSet.isEmpty()) {
            return Collections.emptyList();
        }

        List<MessageResponse> messages = new ArrayList<>();
        for (String json : messageJsonSet) {
            MessageResponse message = JSON.parseObject(json, MessageResponse.class);
            message.setCreatedTime(Long.toString(MessageTime.toMillis(message.getCreatedTime())));
            messages.add(message);
        }
        return messages;
    }

    // ==================== 数据转换 ====================

    private List<MessageResponse> convertToResponses(List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return Collections.emptyList();
        }

        List<MessageResponse> responses = new ArrayList<>();
        for (Message msg : messages) {
            MessageResponse response = new MessageResponse();
            response.setMessageId(msg.getMessageId());
            response.setSessionId(msg.getSessionId());
            response.setSenderId(msg.getSenderId());
            response.setType(msg.getType());
            response.setSessionType(msg.getSessionType());
            // 冷热查询统一返回毫秒时间戳字符串
            response.setCreatedTime(String.valueOf(msg.getCreatedTime().getTime()));

            MessageBody body = new MessageBody();
            body.setContent(msg.getContent());
            body.setReplyId(msg.getReplyId());
            response.setBody(body);

            responses.add(response);
        }
        return responses;
    }

    /**
     * 从 MySQL 获取冷数据区间的离线消息
     */
    private List<MessageResponse> getMessagesFromMySQLAfter(Long sessionId, long afterTime, long beforeTime) {
        QueryWrapper<Message> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("session_id", sessionId)
                .gt("created_time", new Date(afterTime))
                // Canal 从 ZSet 移除 <= 分界点的记录，冷查询必须包含该毫秒。
                .le("created_time", new Date(beforeTime))
                .orderByAsc("created_time");

        List<Message> messages = messageMapper.selectList(queryWrapper);
        return convertToResponses(messages);
    }



    @Override
    public List<MessageResponse> getHistoryMessages(HistoryMessageRequest request) {
        Long sessionId = request.getSessionId();
        Long beforeTime = request.getBeforeTime();
        int limit = request.getLimit() != null ? request.getLimit() : CommonConstant.DEFAULT_LIMIT;

        if (sessionId == null || beforeTime == null || limit <= 0) {
            return Collections.emptyList();
        }

        long hotBoundary = System.currentTimeMillis() - CommonConstant.SEVEN_DAYS_MILLIS;

        List<MessageResponse> result = new ArrayList<>();



        // 1. 如果 beforeTime 在热数据范围内，先查 Redis
        if (beforeTime > hotBoundary) {
            List<MessageResponse> redisMessages = getMessagesFromRedisBefore(sessionId, hotBoundary, beforeTime, limit);
            result.addAll(redisMessages);
        }

        // 2. Redis 不够，再查 MySQL
        if (result.size() < limit) {
            int remaining = limit - result.size();
            // 冷数据 <= 分界点，两路查询都严格早于翻页游标。
            long mysqlBeforeTime = Math.min(beforeTime, hotBoundary + 1);

            List<MessageResponse> mysqlMessages = getMessagesFromMySQLBefore(sessionId, mysqlBeforeTime, remaining);
            result.addAll(mysqlMessages);
        }

        // 按时间倒序（新消息在前，符合往上翻页的习惯）
        result.sort(Comparator.comparingLong((MessageResponse m) -> Long.parseLong(m.getCreatedTime())).reversed());
        return result;
    }

    /**
     * 从 Redis 获取指定时间之前的消息
     */
    private List<MessageResponse> getMessagesFromRedisBefore(Long sessionId, long hotBoundary, long beforeTime, int limit) {
        String key = CommonConstant.SESSION_KEY_REDIS + sessionId;
        // (hotBoundary, beforeTime)，避开尚未清理的旧 ZSet 成员
        Set<String> messageJsonSet = stringRedisTemplate.opsForZSet()
                .reverseRangeByScore(key, hotBoundary + 1, beforeTime - 1, 0, limit);

        return decodeHotMessages(messageJsonSet);
    }

    /**
     * 从 MySQL 获取指定时间之前的消息
     */
    private List<MessageResponse> getMessagesFromMySQLBefore(Long sessionId, long beforeTime, int limit) {
        QueryWrapper<Message> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("session_id", sessionId)
                .lt("created_time", new Date(beforeTime))
                .orderByDesc("created_time")
                .last("LIMIT " + limit);

        List<Message> messages = messageMapper.selectList(queryWrapper);
        return convertToResponses(messages);
    }



    @Override
    public String getSummary(SessionSummaryRequest sessionSummaryRequest) {
        return  historyChatLog(sessionSummaryRequest.getSessionId(), sessionSummaryRequest.getHours());
    }


    @Resource
    private AiServiceClient aiServiceClient;


    public String historyChatLog(Long sessionId, Integer hours) {
        Map<Long, String> userNickName = userServiceClient.getUserNickName(sessionId);

        // 获取当前上海时间
        ZoneId shanghai = ZoneId.of("Asia/Shanghai");
        LocalDateTime nowShanghai = LocalDateTime.now(shanghai);
        LocalDateTime threshold = nowShanghai.minusHours(hours);
        // 格式化为 yyyy-MM-dd HH:mm:ss 字符串
        String timeThresholdStr = threshold.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

        QueryWrapper<Message> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("session_id", sessionId).ge("created_time", timeThresholdStr);

        List<Message> messages = this.list(queryWrapper);
        StringBuilder chatLog = new StringBuilder();

        for (Message message : messages) {
            Long senderId = message.getSenderId();
            String senderName = userNickName.get(senderId);
            String timeStr = FormatDateUtil.formatDate(message.getCreatedTime());
            chatLog.append("[").append(senderName).append("] ").append(timeStr).append("：").append(message.getContent()).append("\n");
        }

        String result = "没有消息";
        System.out.println(chatLog.toString().trim());
        try {
            result = aiServiceClient.chatSummary(chatLog.toString().trim());
        } catch (Exception e) {
            throw new RuntimeException("调用会话总结失败");
        }

        return result;
    }

}