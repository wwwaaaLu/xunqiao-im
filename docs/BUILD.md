# 讯桥 · 分布式即时通信平台｜构建与验证

使用 Temurin 17.0.19、Maven 3.9.4。在仓库根目录执行以下命令。

```powershell
mvn -B -ntp -s config/maven-settings.xml -gs config/maven-settings.xml "-Dmaven.repo.local=.local/m2" -Poffline-tests verify
```

首次构建从 Maven Central 下载依赖，包括仅在测试中使用的 LuaJ。缓存齐全后加 `-o` 即可离线运行。配置沿用根 POM 的 `offline-tests`，仅选择 `*UnitTest`，不启动 Spring Boot 服务或外部中间件。其他依赖环境的启动测试未选入，不计入通过或跳过数。

本次离线验证在 Windows 上为测试 JVM 显式加载了 Mockito 使用的 Byte Buddy 代理。若动态挂接失败，可在上面的 Maven 命令中追加 `"-DargLine=-javaagent:$agent"`，其中 `$agent` 为本地缓存中 `byte-buddy-agent-1.17.8.jar` 的绝对路径。

## 验证结果

8 个 reactor 项目构建成功，生成 Common 普通 JAR 和 6 个服务 JAR。**55 项执行，55 项通过，失败、错误、跳过均为 0**。

| 测试类 | 用例 | 主要断言 |
| --- | ---: | --- |
| [WebSocketMessageUnitTest](../RealTimeService/src/test/java/com/shanyangcode/realtimeservice/websocket/WebSocketMessageUnitTest.java) | 11 | 认证身份、伪造或省略发送者、双 Topic 信封、同步异常、心跳 |
| [NettyServiceLocatorUnitTest](../UserService/src/test/java/com/shanyangcode/userservice/loadbalancer/NettyServiceLocatorUnitTest.java) | 4 | WebSocket 端口选择、元数据缺失、无实例 |
| [KafkaConfigurationUnitTest](../Common/src/test/java/com/shanyangcode/common/config/KafkaConfigurationUnitTest.java) | 1 | 四个服务的默认 broker 和环境变量覆盖 |
| [FriendAcceptanceUnitTest](../UserService/src/test/java/com/shanyangcode/userservice/FriendAcceptanceUnitTest.java) | 5 | 接受申请、双向好友、单聊会话、两名成员及通知，状态竞争、已处理或过期、第二名成员写入失败 |
| [GroupInvitationUnitTest](../UserService/src/test/java/com/shanyangcode/userservice/GroupInvitationUnitTest.java) | 4 | 身份与角色校验、批内去重、已有成员过滤、提交后通知和失败回滚 |
| [RegistrationBalanceUnitTest](../UserService/src/test/java/com/shanyangcode/userservice/RegistrationBalanceUnitTest.java) | 3 | 零余额、演示余额与账户写入失败回滚 |
| [MessageStorageUnitTest](../OfflineDataService/src/test/java/com/shanyangcode/offlinedataservice/MessageStorageUnitTest.java) | 9 | store 消费转实体、插入异常、Canal 缓存写入及批次回滚、冷热查询、翻页和离线边界 |
| [RedPacketClaimUnitTest](../RedPacketService/src/test/java/com/shanyangcode/redpacketservice/RedPacketClaimUnitTest.java) | 7 | 单聊与群聊领取名单、Lua 拒绝越权、重复领取、空池与领完事件 |
| [RedPacketSettlementUnitTest](../RedPacketService/src/test/java/com/shanyangcode/redpacketservice/RedPacketSettlementUnitTest.java) | 11 | 终态竞争、明细、余额及流水，重放、主键冲突、金额不一致、零行、异常传播及回退消费位点 |

## 离线测试如何验证

- **连接与路由**使用 Netty EmbeddedChannel、已建立的用户绑定和服务发现替身。没有进行真实 JWT 握手、Nacos 多实例分配或跨节点投递。
- **注册、好友、入群与红包事务**使用 Spring 事务代理读取业务方法的 `@Transactional`，由 `DataSourceTransactionManager` 调用模拟 JDBC 连接。测试实际断言 commit / rollback 调用，Mapper 或持久层服务为替身。数据库行锁、唯一键并发裁决和回滚后的真实数据仍需 MySQL 验证。
- **Redis Lua**由 LuaJ 执行 `RedisConfig.receiveRedPacketScript()` 返回的脚本，在内存模拟 SISMEMBER、HEXISTS、LPOP、HSET、EXPIRE、LLEN。测试验证脚本分支和事件参数，未测真实 Redis 并发与网络故障。
- **异步链路**直接调用监听器，使用 Kafka 测试替身检查通知、结算及重试时的 seek。Canal 测试构造 INSERT 事件，执行缓存写入回调，校验 ZSet 分数、清理范围和批次确认或回滚。没有连接 broker、订阅真实 binlog 或测量端到端送达率。

## 真实联调边界

1. 先在独立 MySQL 8.0 测试库按[建表说明](../sql/README.md)准备数据，核对 Spring Cloud Alibaba 兼容性、Nacos 端口和 Kafka advertised listeners。使用两个账号验证好友、单聊、落库与离线补拉。
2. 历史分页使用毫秒时间游标，同一毫秒内的消息跨页仍可能遗漏。近期离线消息依赖 Redis，缓存缺失尚无完整回源。Canal 批次回滚不会撤销已完成的 Redis 命令。
3. 红包领取和领完事件从可用位点恢复，无有效位点时从保留的最早记录开始。RedPacketService 关闭自动提交，按记录确认。结算数据库异常向上抛出，按 2 秒间隔持续重试。无法恢复的记录可能阻塞后续消费，需人工排查。真实重投、重启、并发结算及余额核对仍待验证。
4. Redis 领取与 Kafka 发布、好友数据库事务与通知、两条消息 Topic 都没有跨系统原子提交。已领取但事件未投递、过期退款失败等场景仍需补偿与对账。创建和过期任务的消费者有独立的异常处理，不能套用领取结算的重试结论。
5. 网关路由、会话成员权限、跨实例 WebSocket 投递和压力测试尚未验证。AI、邮件和 MinIO 不在本次联调范围，AiService 的向量表重建配置需在接入真实数据前另行检查。
