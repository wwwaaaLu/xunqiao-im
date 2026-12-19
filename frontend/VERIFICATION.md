# 讯桥 Web V1.0 联调报告

2026-12-15 · 本机 Windows / Chrome · 后端 `c17b75b` · [启动及测试说明](./README.md)

## 结果

已完成独立客户端和本机鉴权代理，真实双账号单聊、三账号群聊及两类模拟红包链路通过。**近期缓存缺失时，历史记录可能少于数据库记录**。实测范围是单个实时节点，不据此推断生产可靠性。

| 项目 | 验证方法和结果 |
| --- | --- |
| 登录、退出、账号隔离 | 两个独立 Chrome BrowserContext 分别登录 201、202，用户信息各自对应。另以 101、102、103 同时登录，101 退出后 102 仍保持连接。错误密码被拒绝。 |
| 代理与鉴权 | 两条独立连接均通过真实 Netty 校验并收到 pong。非指定来源、非法首帧目标被拒绝。两个只读请求移除 Access-Token 后由真实网关发出刷新要求，只调用一次 refresh。刷新页面可重新握手。调用正常注销接口后，后续请求触发回到登录页、清除缓存、关闭连接。未等待 30 分钟自然过期。 |
| 好友 | 101 搜索 102、103 的演示邮箱，分别申请并被接受，建立单聊。102 向 103 发出另一条申请，未读计数出现，103 拒绝后重新查询可见已拒绝。好友资料可进入正确的单聊。 |
| 会话与消息 | 双向收发、本人回送、最近消息、群聊、刷新重连、离线补拉均走真实 Java 服务。用浏览器切断一方网络，另一方发送，恢复后可见离线期间的消息。延迟旧会话的真实请求再切换，新会话内容不受污染。向上滚动从 10 条加载至 13 条，所有 ID 唯一，原先的 10 条顺序不变。 |
| 群聊 | 101 先与 102 创建群，随后邀请 103。三人看到会话并收发消息，验证成员列表和系统通知。 |
| 模拟红包 | 单聊普通红包 0.10 元，群聊拼手气红包 0.66 元、2 份。重复领取返回已经领取。已实测完整详情、basic、领取记录、历史红包解析和已领完状态。已领完的卡片打开后不显示领取按钮。 |
| 结算核对 | 仅在联调时只读查询本机测试库。发送扣减分别为 10 分和 66 分。领取入账分别为 10 分、33 分、33 分。101、102 从各 10000 分变为 9957、10043 分，103 仍为 10000 分。此次没有重复入账。页面不根据领取回包修改账户。 |
| 网络及控制台 | 正常业务流程没有观察到未处理的页面错误。断网、故意中断登录请求、凭据失效会产生预期的网络或认证错误。验证了页面提示和恢复。未主动中断全机网关。 |
| 构建 | `npm.cmd test` 4/4。覆盖 Long、跨会话去重和时区、历史红包、金额精度。`npm.cmd run build` 中的 vue-tsc 和 Vite 生产打包均通过。JS 118.30 kB，gzip 45.54 kB。仓库已有的 55 项 Java 离线测试是原基线，未作为本轮重跑结果。 |

联调保留新增的好友关系、申请、会话、消息、红包、模拟余额和流水。没有清库或回滚。未测试删除已有好友，以免移除演示关系。未实测手机号搜索、24 小时自然过期、越权领取、余额不足、超过十人时的领取详情分页、极端并发、跨实例或故障补偿。

## 实际接入

下表路径均以 `/api` 开头，经 GateWay。除三个 user/get 直接返回的数组或映射外，客户端同时核对 HTTP 和 BaseResponse.code。`uid` 取登录响应，操作对象和会话来自查询结果。

| 方法和路径 | 使用方式 |
| --- | --- |
| POST `/user/login/password` | email、password，读取用户、两种凭据、nettyUri 和 offlineTime |
| POST `/user/refresh`，GET `/user/refresh/uri`，GET `/user/logout` | 并发刷新合并、按 userId 取址、注销 |
| GET `/user/get/sessions`、`/user/get/receivers`、`/user/get/nickname` | 分别传 userId、sessionId、sessionId，取得会话 ID、成员 ID 和昵称映射 |
| GET `/contact/{uid}/user/search`、`/contact/{uid}/friend`、`/contact/{uid}/friend/{peer}` | keyword 精确查找、pageNum/pageSize 分页、用户资料 |
| POST、DELETE `/contact/{uid}/friend/{peer}` | 申请传 msg，删除需二次确认，删除仅完成开发 |
| GET `/contact/{uid}/apply`、`/contact/{uid}/applyCount` | 双向申请记录和收到的未读计数 |
| POST `/contact/{uid}/application/{status}` | 1 接受，2 拒绝，receiveuserIds 传申请发起人 ID 数组 |
| POST `/group`、`/group/invite` | creatorId 与 memberIds 建群，sessionId 与 inviteeIds 邀请，展示失败数量 |
| POST `/message/history`、`/message/offline` | sessionId、毫秒 beforeTime、limit，或 userId、offlineTime |
| POST `/chat/redPacket/send`、`/chat/redPacket/receive` | 发送传会话与操作人、红包 body、clientMessageId。领取传 userId、redPacketId |
| GET `/chat/redPacket/`、`/chat/redPacket/basic` | redPacketId 查询明细或基础信息，完整详情支持 pageNum。明细失败时保留错误提示 |

### 本机代理和协议

- `server/bridge.ts` 挂在 Vite 开发服务器。HTTP 限定路径、Host、浏览器 Origin 和客户端标记，只转给回环网关。仅转发业务所需的认证头和 JSON，不开放任意目标或内部服务。默认网关 10010，Netty 9101，前端 5217。原计划端口 5173 已占用。
- 浏览器通过 `/socket` 在首个文本帧传递当次取址结果和短期 Access Token。代理检查目标与固定回环地址完全一致，向上游 `/ws/netty` 握手填入原始 Authorization。JWT 和 Redis Token 由 WebSocketAuthHeader 校验。握手完成才反馈 ready。每条浏览器连接有独立上游，关闭时清理，不接受 URL 凭据，不记录认证报文。Vite 热更新使用单独路径。
- 登录数据保存在当前标签页的 sessionStorage。网关明确返回 40103 时合并刷新，只自动重放被拒绝的查询。发送消息、发送红包、领取、好友变更等操作结果不确定时不自动重试。用独立浏览器上下文演示，避免同账号多开。
- 单聊 sessionType 为 0 并传 receiverId，群聊为 1，文本 type 为 0，红包为 3。文本发送只提交会话、类型、body.content 和 clientMessageId 等，服务端确定 senderId、messageId 与时间。回送前显示等待，10 秒未收到显示结果未知。回送不能证明对方已读或消息已落库。101、102、103 通知触发同步。
- 每 25 秒使用文本 ping，10 秒无 pong 触发重连。重连重新取址，按离线时间和 15 秒重叠窗口补拉，7.5 秒后再查询一次以覆盖常见的 Canal 延迟。实时、历史、离线按会话和服务端消息 ID 合并。以原始数字文本解析 Long，实时字符串时间用上海时区，历史时间用毫秒。历史红包从 body.content 二次解析。
- 会话查询只给 ID。单聊使用好友资料，群聊依据建群结果、通知、历史类型及成员关系判断。无群名时显示成员昵称组合，缺头像用昵称生成标识。类型无法判定时只读。未读数字是本页收到的提醒，不代表服务端已读状态。没有显示对方在线状态。

## 当前限制及复现

1. **热缓存缺失**。本机演示环境停机重启后、追加本轮新消息前，201 与 202 的单聊在 MySQL 有 13 条，Redis DB 2 对应 ZSet 有 10 条。历史首屏 10 条、第二页 0 条。另一个群聊为 7 条对 6 条。之后再发 3 条单聊消息，翻页得到 10 + 3 条。`OfflineDataService/.../MessageServiceImpl.getHistoryMessages` 和 `getMessagesAfter` 对七天内的消息依赖 Redis，MySQL 只查冷区间。尚未定位缓存缺失的起因。未直连数据库给客户端补数据。后续应补齐热区回源与缓存修复。
2. **异步可见性**。收到回送立即刷新可能缺少最新消息。一次实测 00:33:28 的消息在约 00:33:33 才由 `CanalClient` 读取 binlog。延迟补拉可改善短暂延迟，无法保证缓存完整。毫秒游标在同毫秒跨页仍可能遗漏，建议将时间和 messageId 一起作为游标。
3. **会话元数据和权限**。`UserSessionController` 仅提供 ID 列表，`SessionServiceImpl.createGroup` 在本机版本创建响应没有填充完整群名和头像。成员组合与正式群名可能不同，空白双人群识别也有局限。会话列表需要逐会话读取成员和最近消息。建议增加受鉴权的会话摘要，并核对联系人、会话成员和历史查询的资源级权限。`AuthorizeFilter` 使用前缀匹配豁免路径，refresh/uri 和 refresh 有共同前缀，客户端在取址前会额外调用受保护查询。代理没有调整 Java 鉴权。
4. **连接和投递**。`ChannelManager` 每个账号只保存一条当前连接。多端同账号切换、跨节点推送未验证。`WebSocketHandel` 双 Topic 投递不具备原子性。`RedPacketServiceImpl` 中 Redis 领取与 Kafka 事件发布之间仍需补偿和对账。
5. **未纳入 V1.0**。当前无面向前端的余额、流水查询控制器，故未提供钱包或虚构金额。邮件环境未配置验证，暂缓注册。未做 AI、文件、通话、撤回、真实已读、完整在线状态、深色主题和完整移动端。未收到独立效果图文件，设计依据文字方案完成。

## 文件与运行边界

- `src/App.vue`、`Client.vue`、`Dialog.vue`、`Avatar.vue`、`style.css` 和 `public/*.svg` 提供登录、三栏界面、资料和业务弹窗及原创图形。`api.ts`、`protocol.ts`、`socket.ts`、`rooms.ts` 分别负责 HTTP、协议、连接、会话状态。
- `server/bridge.ts`、`vite.config.ts`、`start-local.ps1`、`local-gateway.yml` 负责本地代理、启动和可选路由。`test/` 保存测试。使用 Vue 3 组合式 API、TypeScript、Vite、原生 fetch 和 WebSocket、ws、lossless-json、Lucide。单页未增加 Router、Pinia、Axios 或组件库。锁文件保留，所选 lucide-vue-next 安装时有弃用提示，当前构建和图标正常。
- 本次复用原有 `.local/demo/launch.py`。它使用既有的回环绑定 RealTimeService 本地包，另从构建产物生成排除重复请求日志切面的 UserService 本地包，并关闭公共请求参数日志。它用环境变量补充网关路由。运行包与默认构建包有此区别，未修改仓库的 Java 源码、Maven 结构和默认配置。历史文件已保留。无 Git 提交、推送或公网部署。

## 本机截图

[登录](evidence/login.png) · [好友申请](evidence/request.png) · [单聊](evidence/private.png) · [群聊](evidence/main.png) · [成员](evidence/members.png) · [发送红包](evidence/compose.png) · [领取结果](evidence/packet.png) · [历史红包详情](evidence/settled.png) · [向上分页](evidence/history.png)

截图保留在本机，未纳入 Git。
