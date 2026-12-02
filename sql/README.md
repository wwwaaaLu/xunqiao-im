# 讯桥 · 分布式即时通信平台：核心数据库脚本

[core-schema.sql](core-schema.sql) 面向 **MySQL 8.0 的全新本地测试库**，覆盖 `user`、`friend`、`apply_friend`、`session`、`user_session`、`message` 六张表。数据库名 `infinitechat` 与当前 MySQL 默认连接、Canal 监听的 `infinitechat.message` 一致。

字段依据当前实体、MyBatis XML 和服务查询整理，补齐实体中的 `session.avatar`。ID 由 Java 侧生成，不使用数据库自增；好友和用户会话表采用复合主键。索引覆盖邮箱/手机号查找、好友申请列表、群成员查询以及按会话时间查询消息。逻辑删除标记保留为 `user.is_delete`。

脚本没有账号、密码、业务模拟数据、DROP 或 TRUNCATE。`CREATE TABLE IF NOT EXISTS` 不会修复已有表结构，不能当作数据库迁移；执行时需要调用方自行确认目标库与账号权限。异步消息及系统 AI 会话涉及跨服务数据，当前不添加数据库外键，关系校验由业务负责。

本轮只进行了字段、Mapper、主键和索引的静态核对，**没有启动 MySQL 或执行导入**。脚本不包含红包、余额等扩展表，不能据此启动完整红包业务；已有注册代码还会创建系统 AI 会话，实际测试数据与服务联调留待后续准备。
