# 讯桥 · 分布式即时通信平台：构建与验证

2026-12-02 使用 Temurin JDK 17.0.19、Maven 3.9.4 完成全部 8 个 reactor 项目构建：**BUILD SUCCESS**，生成 Common 普通 JAR 和 6 个服务 JAR。最终构建使用 `offline-tests` profile，执行了 16 项有断言的业务单元测试；仅从 Maven Central 补齐了缺少的 Surefire JUnit 运行器，没有启动外部服务。

```powershell
mvn -B -ntp -s config/maven-settings.xml -gs config/maven-settings.xml "-Dmaven.repo.local=.local/m2" -Poffline-tests verify
```

| 验证项 | 实际结果 |
| --- | --- |
| 主源码编译、模块打包 | 8 个 reactor 项目成功；Spring 技术栈主版本保持原样 |
| 新增 JUnit 业务测试 | **16 项运行、16 项通过，0 failures，0 errors，0 skipped** |
| 原有启动测试执行 | **0 项执行，0 项通过**；未选入不等于通过或报告中的 skipped |
| 原有测试源码 | 9 个文件保留；8 个子模块测试类编译，根 POM 下 1 个遗留测试类不参与 reactor 测试 |
| 额外离线配置检查 | 9 份 YAML 解析通过，凭据字段使用环境变量 |
| 额外离线 JWT 检查 | 签发解析、篡改拒绝、过期拒绝、缺少密钥拒绝，共 4 项通过；使用进程内临时密钥 |
| 页面脚本语法 | 两个页面的内联 JavaScript 语法检查通过，无浏览器联调 |
| 实际服务启动、消息收发及数据库持久化 | 本阶段未执行 |

`offline-tests` 只选择 `*UnitTest`，不设置 `skipTests`，仍编译参与 reactor 的全部测试源码。原有测试主要是依赖中间件的 `contextLoads()`，不在此 profile 的运行范围；不带此 profile 的测试尚未验证，根 POM 下遗留测试不属于子模块结果。

| 测试类 | 数量 | 实际断言范围 |
| --- | --- | --- |
| WebSocketMessageUnitTest | 11 | 已认证身份、伪造/省略 senderId、服务端消息标识、双 Topic 信封一致、未认证/非法 JSON/缺字段拒绝、同步发送异常、心跳 |
| NettyServiceLocatorUnitTest | 4 | 返回 WS 元数据端口、自定义端口、元数据缺失拒绝、无实例 |
| KafkaConfigurationUnitTest | 1 | 四服务默认 broker 一致，统一环境变量可同时覆盖 |

消息测试以认证处理器已经建立的 Channel 绑定为前提，未启动真实 JWT/Redis 握手服务。使用 EmbeddedChannel 和 Kafka/Redis Mock，没有网络连接；发送 Future 为测试替身，未验证 broker 接收确认、异步失败补偿或双 Topic 原子性。

[核心 SQL](../sql/README.md)覆盖六张表，已静态核对实体、Mapper、主键及索引字段；未启动 MySQL、导入脚本或执行 SQL 业务操作。

构建保留现有未检查泛型等编译提示。连接凭据、JWT 密钥及密码盐均通过环境变量提供。

## 真实运行前的待办

- 核验 Spring Boot、Spring Cloud、Spring Cloud Alibaba 的实际运行兼容性；构建通过不能代替启动验证。
- 在独立测试库导入核心 SQL，准备最小测试账号并验证实际查询。
- 核对 Kafka broker 的 advertised listeners；已移除旧远程地址并统一环境变量，但尚未验证消息链路。
- 实际验证 Nacos 发布的 WebSocket 端口；网关缺少群聊等路由仍待后续处理。
- 发送者身份已绑定认证连接；会话/群成员访问权限仍需完善。
- 验证多实例消费者组与本机 Channel Map 的路由问题、离线查询的缓存缺失回退。
- AiService 仍保留原有向量表重建配置，暂不启动；邮件、MinIO、红包和 AI 业务本阶段不验证。

这些事项不作为本阶段已完成的功能，也不据此扩大本轮重构范围。
