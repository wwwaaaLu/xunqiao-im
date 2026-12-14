package com.shanyangcode.redpacketservice.consumer;

import com.shanyangcode.redpacketservice.config.KafkaConfig;
import com.shanyangcode.redpacketservice.constant.KafkaConstant;
import com.shanyangcode.redpacketservice.model.dto.RedPacketReceiveEvent;
import com.shanyangcode.redpacketservice.service.RedPacketService;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 红包Kafka消费者
 * <p>
 * 负责处理红包领取记录和完成事件
 *
 * @author shanyangcode
 */
@Component
@RequiredArgsConstructor
public class RedPacketConsumer {

    private final RedPacketService redPacketService;

    /**
     * 消费红包领取事件
     * <p>
     * Topic: topic-redpacket-receive
     * <p>
     * 消息格式：
     * <pre>
     * {
     *     "userId": 1829109273758666752,
     *     "redPacketId": 1847283058810687488,
     *     "receivedAmount": 100,
     *     "receiveTime": 1678886400000
     * }
     * </pre>
     * <p>
     * 处理逻辑：
     * 1. 插入领取记录到数据库
     * 2. 增加用户余额
     * 3. 记录余额变动日志
     *
     * @param message Kafka消息
     */
    @KafkaListener(
            topics = KafkaConfig.TOPIC_REDPACKET_RECEIVE,
            groupId = KafkaConstant.GROUP_RECEIVE_HANDLER,
            properties = "auto.offset.reset=earliest",
            concurrency = KafkaConstant.DEFAULT_CONCURRENCY
    )
    public void handleRedPacketReceive(String message) {
        // 解析和结算异常必须传给容器，事务成功或确认是重复事件后才返回。
        JSONObject event = JSONUtil.parseObj(message);
        RedPacketReceiveEvent claim = new RedPacketReceiveEvent(
                positiveLong(event, "userId"), positiveLong(event, "redPacketId"),
                positiveLong(event, "receivedAmount"), positiveLong(event, "receiveTime"));
        redPacketService.handleRedPacketReceive(claim.getUserId(), claim.getRedPacketId(),
                claim.getReceivedAmount(), claim.getReceiveTime());
    }

    private static long positiveLong(JSONObject event, String field) {
        long value = Long.parseLong(event.getStr(field));
        if (value <= 0) {
            throw new IllegalArgumentException("Invalid " + field);
        }
        return value;
    }

    /**
     * 消费红包领完事件
     * <p>
     * Topic: topic-redpacket-completed
     * <p>
     * 消息格式：
     * <pre>
     * {
     *     "redPacketId": 1847283058810687488
     * }
     * </pre>
     * <p>
     * 处理逻辑：
     * 1. 更新红包状态为"已领取完"
     * 2. 清理Redis缓存（金额池、领取记录、过期ZSET）
     *
     * @param message Kafka消息
     */
    @KafkaListener(
            topics = KafkaConfig.TOPIC_REDPACKET_COMPLETED,
            groupId = KafkaConstant.GROUP_COMPLETED_HANDLER,
            properties = "auto.offset.reset=earliest",
            concurrency = KafkaConstant.DEFAULT_CONCURRENCY
    )
    public void handleRedPacketCompleted(String message) {
        redPacketService.handleRedPacketCompleted(positiveLong(JSONUtil.parseObj(message), "redPacketId"));
    }
}
