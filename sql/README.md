# 讯桥 · 分布式即时通信平台｜MySQL 8.0 建表脚本

## 使用顺序

在全新的本地测试库中先执行 [core-schema.sql](core-schema.sql)。该脚本创建并选择 `infinitechat`，与默认 MySQL 连接和 Canal 监听的 `infinitechat.message` 一致。核心脚本包含注册所需的 `user_balance` 表。已有测试库如果缺少此表，先执行核心脚本中的该段建表语句。已建表的库无需重复创建。

需要验证红包时，再在同一个 MySQL 实例执行 [redpacket-schema.sql](redpacket-schema.sql)。扩展脚本使用已有的 `infinitechat`，不写入用户或余额数据。新用户注册时自动建立零余额账户。仅在隔离的演示环境中，可为 UserService 设置 `IM_DEMO_INITIAL_BALANCE_FEN`（单位分，默认 0）后注册测试用户。该设置不会为已注册用户补建账户或调整金额。测试前核对收发双方的账户和发送者的余额。收款账户缺失时，余额更新影响零行，结算事务将失败。

两份脚本均面向新库。已有同名表时，`CREATE TABLE IF NOT EXISTS` 不会补齐缺失的字段和约束。已有库需要另行核对结构、处理冲突数据并安排迁移，尤其要确认领取唯一键和时间精度。

## 核心表

`user`、`friend`、`apply_friend`、`session`、`user_session`、`message` 覆盖用户、好友、申请、会话、成员及消息。`user_balance` 以 `user_id` 为主键，注册时与用户及默认会话一同写入，红包结算用原子更新增减余额。好友和成员使用复合主键。消息按会话、创建时间和消息 ID 建索引。ID 由应用生成，异步跨服务关系未加数据库外键。

## 红包扩展表

| 表 | 对应实体 | 用途与约束 |
| --- | --- | --- |
| `red_packet` | RedPacket | 保存发送人、会话、红包类型、总金额、份数及状态 |
| `red_packet_receive` | RedPacketReceive | `(red_packet_id, receiver_id)` 唯一，详情按领取时间倒序、领取人 ID 升序分页 |
| `balance_log` | BalanceLog | `(related_id, user_id, type)` 唯一，同一红包、用户和操作类型只记录一次 |

金额使用有符号 `BIGINT`，单位为分。发送流水为负，领取和退回为正。时间为 `DATETIME(3)`。同一领取键发生冲突时，服务通过锁定读核对金额与领取时间。两者均一致才按重放返回，流水冲突等其他失败仍触发事务回滚。

## 验证边界

已静态核对三张扩展表的 25 个实体字段、Mapper、主键和索引。未执行真实 SQL。离线测试覆盖服务调用、事务拦截和异常传播，尚需在 MySQL 8.0 验证建表、并发唯一键冲突、隔离级别、真实回滚及毫秒时间往返。详见[构建与测试](../docs/BUILD.md)。
