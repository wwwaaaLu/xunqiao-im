# 讯桥 · 分布式即时通信平台

## 项目使用什么技术？
Java 17、Spring Boot、Spring Cloud、Netty、Kafka、MySQL、Redis 和 Nacos。

## 消息如何流转？
WebSocket 连接经过认证后，服务端使用连接身份生成消息信封，分别发送到 Kafka 推送与存储 Topic。在线推送和 MySQL 落库由不同消费者处理。

## 哪些检查已完成？
当前有 16 项隔离外部服务的 JUnit 单元测试；真实服务联调、跨实例投递和性能测试尚未完成。
