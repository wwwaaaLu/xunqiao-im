# 讯桥 · 分布式即时通信平台

面向单聊、群聊与离线消息场景的 Java 微服务后端。以 Netty 管理 WebSocket 连接，通过 Kafka 解耦在线推送和消息落库，结合 MySQL、Redis 与 Canal 实现持久化和分层查询。

**Java 17 · Spring Boot · Spring Cloud · Netty · Kafka · MySQL · Redis · Nacos**

**8 个 reactor 项目构建通过，55 项离线 JUnit 测试通过。** 真实服务联调、跨实例投递和性能指标尚未验证。

[构建与测试](docs/BUILD.md) · [核心与红包 SQL](sql/README.md) · [环境变量](.env.example)

## 核心功能与技术栈

- **连接与身份**：JWT / Redis Token 校验、连接映射、心跳和离线时间记录；消息 senderId 以认证连接为准。
- **单聊与群聊**：根据会话类型分发；单聊回送双方，群聊查询成员后向本机在线连接推送。
- **异步消息处理**：服务端生成消息 ID 和时间，分别写入 push-topic、store-topic，由独立消费者处理推送与落库。
- **历史与离线查询**：MySQL 保存消息，Canal 将新增记录同步到 Redis ZSet；查询按会话和时间范围读取冷热数据。
- **好友与会话**：接受申请时，事务内更新申请状态、建立双向好友关系、创建单聊会话和两条成员记录，通过 Kafka 发送新会话通知。
- **群聊邀请**：群主和管理员可邀请好友。服务端核对登录身份，过滤重复成员，在数据库事务提交后通知新成员。
- **红包领取与结算**：Redis List 预分配金额，Lua 判重、取出金额并记录结果。Kafka 消费端以领取唯一键判重，在同一数据库事务中写入领取明细、增加余额并记录流水。

工程声明 Java 17、Spring Boot 3.5.13、Spring Cloud 2025.0.0、Spring Cloud Alibaba 2022.0.0.0-RC1。持久层使用 MyBatis-Plus，服务间调用使用 OpenFeign，注册发现使用 Nacos；AI 扩展采用 LangChain4j。版本组合的实际运行兼容性待联调。

## 微服务模块

| Maven 模块 | 职责 |
| --- | --- |
| Common | DTO、异常、JWT、公共常量与配置 |
| UserService | 用户、好友、会话、建群和连接取址 |
| RealTimeService | Netty 接入、心跳、Kafka 在线消息推送 |
| OfflineDataService | Kafka 落库、历史/离线查询、Canal 热缓存同步 |
| GateWay | HTTP 路由与鉴权 |
| RedPacketService | 红包发送、Lua 领取、Kafka 异步结算及过期处理 |
| AiService | AI 对话与总结适配；当前不作为最小演示依赖 |

## 架构与主要调用链

```mermaid
flowchart LR
    C[客户端] --> G[GateWay]
    G --> U[UserService]
    G --> O[OfflineDataService]
    U --> N[Nacos 服务发现]
    C <-->|WebSocket| R[RealTimeService / Netty]
    R --> P[Kafka push-topic]
    P --> R
    R --> S[Kafka store-topic]
    S --> O
    O --> DB[(MySQL)]
    DB --> CA[Canal binlog]
    CA --> HOT[(Redis ZSet)]
    O --> HOT
```

1. 登录创建 Token 并保存到 Redis；UserService 从 Nacos 获取实例，按用户 ID 做一致性哈希，读取所选实例的 websocket-port 元数据返回连接地址。
2. WebSocket 握手核验 Token 并绑定用户与 Channel；业务消息忽略客户端 senderId，使用连接身份构造服务端消息信封。
3. push-topic 以会话 ID 为键驱动在线推送，store-topic 驱动 MySQL 写入。群聊通过 UserService 查询会话成员。
4. Canal 监听 infinitechat.message，按毫秒时间戳写入会话 ZSet 并清理七天前的记录。历史查询按时间倒序翻页，离线补拉按时间正序合并。

两个 Topic 的发送不是原子事务，不声明 exactly-once。连接 Map 位于单个 JVM，当前固定消费者组不能视为已实现可靠跨实例路由；会话成员权限和近期离线消息的缓存缺失回退仍需完善。

## 邀请好友入群

登录后携带 `Access-Token` 调用 `POST /api/group/invite`。请求示例中的 ID 使用字符串以避免浏览器丢失长整型精度。

```json
{"sessionId":"91","inviteeIds":["7","8"]}
```

邀请人由登录凭据确定。请求如携带 `inviterId`，必须与登录用户一致。每次可传 1 至 100 个 ID，按首次出现顺序去重。响应的 `data.successIds` 和 `data.failedIds` 分别列出新增成员和未加入的用户。非好友和已有成员关系均跳过。数据库写入出错时整批回滚。提交后尝试发送群会话通知，通知失败不会撤销成员关系。

## 红包结算如何处理重放

通过网关调用 `POST /api/chat/redPacket/send` 和 `POST /api/chat/redPacket/receive` 时须提供 `Access-Token`，请求中的操作人须与令牌主体一致。单聊红包仅限指定收款人领取一份。群红包以发送时有效成员的快照为准，后入群的用户不能领取，离群后名单也不会自动更新。旧版未生成领取名单的在途红包不能直接沿用，切换版本前应先完成结算。

Lua 脚本在取出金额前检查领取名单和重复记录。领取记录仍在缓存时，重复领取返回已领金额，不再发送结算事件。结算消费者先插入领取明细，依靠 `(red_packet_id, receiver_id)` 唯一键裁决并发写入。冲突后只在同一业务键的金额与领取时间均匹配时直接返回，避免重复入账。

余额或流水写入失败时事务回滚，异常返回 Kafka 容器。持续失败会阻塞消费。Redis 领取与 Kafka 发布之间仍有投递缺口，不能保证跨系统原子性。

## 关键实现入口

| 机制 | 源码 |
| --- | --- |
| 认证连接与发送者绑定、信封校验、双 Topic 发送 | [WebSocketHandel](RealTimeService/src/main/java/com/shanyangcode/realtimeservice/websocket/WebSocketHandel.java) |
| 握手鉴权、本机连接索引与 Netty 服务 | [websocket](RealTimeService/src/main/java/com/shanyangcode/realtimeservice/websocket/) |
| 单聊、群聊在线推送 | [ConsumerMessageService](RealTimeService/src/main/java/com/shanyangcode/realtimeservice/consumer/ConsumerMessageService.java) |
| WebSocket 端口元数据取址 | [NettyServiceLocator](UserService/src/main/java/com/shanyangcode/userservice/loadbalancer/NettyServiceLocator.java) |
| 落库、历史与离线查询 | [MessageServiceImpl](OfflineDataService/src/main/java/com/shanyangcode/offlinedataservice/service/impl/MessageServiceImpl.java) |
| binlog 到 Redis 热消息 | [CanalClient](OfflineDataService/src/main/java/com/shanyangcode/offlinedataservice/client/CanalClient.java) |
| 好友申请与单聊会话 | [ApplyFriendServiceImpl](UserService/src/main/java/com/shanyangcode/userservice/service/impl/ApplyFriendServiceImpl.java) · [FriendServiceImpl](UserService/src/main/java/com/shanyangcode/userservice/service/impl/FriendServiceImpl.java) |
| 邀请好友入群 | [GroupServiceImpl](UserService/src/main/java/com/shanyangcode/userservice/service/impl/GroupServiceImpl.java) |
| 红包领取与结算 | [RedisConfig](RedPacketService/src/main/java/com/shanyangcode/redpacketservice/config/RedisConfig.java) · [RedPacketConsumer](RedPacketService/src/main/java/com/shanyangcode/redpacketservice/consumer/RedPacketConsumer.java) · [RedPacketServiceImpl](RedPacketService/src/main/java/com/shanyangcode/redpacketservice/service/impl/RedPacketServiceImpl.java) |

## 本地构建与运行配置

准备 JDK 17 和 Maven，在根目录执行：

```powershell
mvn -B -ntp -s config/maven-settings.xml -gs config/maven-settings.xml "-Dmaven.repo.local=.local/m2" -Poffline-tests verify
```

首次需要访问 Maven Central 下载依赖；缓存完整后可加 -o。工程聚焦后端，现有 HTML 为 AI 扩展示例页面，未包含完整 IM 前端。

真实运行前需准备自己的 MySQL、Redis、Kafka、Nacos 等依赖及测试用户，并在终端或 IDE 设置 [.env.example](.env.example) 中的变量。Spring Boot 不会自动读取 .env。在全新的 MySQL 8.0 测试库先执行[核心建表脚本](sql/core-schema.sql)。验证红包时再执行[扩展脚本](sql/redpacket-schema.sql)，并核对收发双方的余额账户。新注册用户默认余额为零，演示配置见 [SQL 说明](sql/README.md)。

- 四个消息服务共用 KAFKA_BOOTSTRAP_SERVERS，仍需核对 broker 的 advertised listeners。
- NETTY_WEBSOCKET_PORT 默认 9101，同时用于监听和 Nacos 元数据；实时服务 HTTP 端口保持 8102。缺少元数据的旧实例需要重新注册。
- JWT_SECRET_BASE64 使用自行生成的至少 32 个随机字节的 Base64，相关服务使用同一个值。
- PASSWORD_SALT 必须显式配置；改变盐值会使旧密码哈希失效，应使用独立测试账号。
- AI、邮件、MinIO、红包及完整 Canal 联调未包含在当前验证范围，不作为已完成的运行成果。

## 测试与验证

| 测试类 | 用例数 | 覆盖范围 |
| --- | --- | --- |
| WebSocketMessageUnitTest | 11 | 认证身份、伪造/省略 senderId、信封一致、异常拒绝、心跳 |
| NettyServiceLocatorUnitTest | 4 | WS 端口、自定义端口、元数据缺失、无实例 |
| KafkaConfigurationUnitTest | 1 | 四服务默认配置与统一环境变量覆盖 |
| FriendAcceptanceUnitTest | 5 | 双向好友、会话与成员、新会话通知、非法状态与回滚 |
| GroupInvitationUnitTest | 4 | 身份与角色校验、批内去重、已有成员过滤、提交后通知和失败回滚 |
| RegistrationBalanceUnitTest | 3 | 零余额、演示余额与账户写入失败回滚 |
| MessageStorageUnitTest | 9 | 消息落库调用、Canal 批次、冷热分段、历史分页及离线边界 |
| RedPacketClaimUnitTest | 7 | 单聊与群聊领取名单、Lua 拒绝越权、重复领取、空池与领完事件 |
| RedPacketSettlementUnitTest | 11 | 终态竞争、结算幂等、冲突甄别、事务回滚调用及 Kafka 失败位点 |

共 **55 项运行、55 项通过，失败、错误、跳过均为 0**。LuaJ 执行实际领取脚本，Redis 命令由内存替身模拟。事务代理使用模拟 JDBC 连接，未实际执行数据库事务或 Kafka 投递。

`offline-tests` 仅选择有断言的 `*UnitTest`。原有依赖环境的 `contextLoads()` 未纳入此次运行，不能算已通过。完整服务启动、MySQL 导入、真实端到端投递、在线 Demo 和压测均待验证，详情见[验证说明](docs/BUILD.md)。

## 后续方向

优先完成两个测试用户的登录、单聊与落库验证，再检查群聊及离线补拉。跨实例路由、权限校验和投递失败处理按实际验证结果逐步完善。

第三方署名见 [NOTICE.md](NOTICE.md)。
