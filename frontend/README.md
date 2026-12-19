# 讯桥 Web 客户端 V1.2

## V1.2 快速体验

- 从聊天输入框上方选择表情、图片或文件，也可以粘贴截图。单个附件最大 10 MB，确认后发送。支持 PNG、JPEG、GIF、WebP 预览、放大和下载，历史搜索可按文件名查找。其他类型以文件发送，未识别的扩展名下载时会附加 .download。
- 左侧「钱包」显示本人模拟余额、发出、领取和退回流水。点击某条流水查询红包当前领取情况。按分读取演示库，结算可能晚于领取，点击刷新可查看最新入账情况。
- 群聊右上角「会话信息」可查成员、角色，按昵称或 ID 搜索。群主和管理员可邀请好友。群备注、静音只影响本浏览器当前账号的显示，仍会收取消息。当前 Java 接口不支持踢人、转让群主或修改正式群名。
- 本机 Vite 代理通过 Gateway 校验登录凭据，使用已有的 .local/demo/local.json 在服务端连接演示库（127.0.0.1 端口 13306）。GET /api/local/wallet 和 /api/local/groups 只读查询。POST /api/local/files/{会话ID} 和 GET /api/local/files/{会话ID}/{附件ID} 还会检查会话资格。文件在项目根目录 .local/im-attachments 下，按会话保存，未接入对象存储。请勿上传敏感文件。上传后若消息发送失败可能留下文件，目前无自动清理。
- WebSocket 的 body.content 使用 xq:attachment:1: 前缀加 JSON 元数据，类型 1 用于图片，普通文件使用类型 0，旧客户端可能显示原始文本。仅静态部署 dist 无法提供本机代理功能。

在 frontend 下运行 `npm.cmd test` 和 `npm.cmd run build`。按下文配置演示密码环境变量后，设置 `$env:XQ_FLOW='v12'` 再运行 `npm.cmd run e2e`。测试需要已配置的 201、202、203 账号、201 的既有群聊及红包流水，会发送实际演示消息，并在 evidence 下生成本地截图。完成后清除 XQ_FLOW。



## V1.1 快速体验

- 在 [登录页](http://127.0.0.1:5217/) 点击「验证码登录」，填写已有演示账号（如 `im101@example.com`），点击「获取验证码」。在 [本机测试收件箱](http://127.0.0.1:18025/) 打开对应收件人的最新邮件，输入六位验证码即可。双账号请使用独立窗口，第二个账号可选 `im102@example.com`。
- 注册时选「没有账号？立即注册」，使用尚未注册的 `@example.com` 测试邮箱，密码 6–20 位。可设置昵称，留空默认使用邮箱前缀。验证码有效期 5 分钟。后端 EmailUtil 会捕获投递错误，所以请求受理后仍需核对收件箱。测试收件箱仅在本机可见，所有本机用户可查看邮件。不使用真实邮箱、真实密码或生产账号。
- 左下角头像打开个人资料，昵称、邮箱、简介、ID 取自登录响应。现有接口只能更改头像。选取不超过 5 MB 的 PNG/JPEG/WebP，预览后保存。受 user.avatar 的 1024 字符限制，浏览器居中裁剪并压缩为小尺寸 WebP 数据 URI，通过网关调用现有头像接口。Vite 用同一凭据的主体覆盖提交的用户 ID，最终由网关验证 JWT。好友刷新资料后可见，未接入 MinIO。
- 聊天右上角图钉可置顶或取消。未读提醒基于本机收到的真实消息和离线补拉，按账号保存会话 ID、未读消息 ID 与本地查看时间，无法跨设备同步。消息列表可按「未读」筛选。无服务端已读回执。
- 右上角放大镜搜索当前聊天的文本和红包祝福语，点击结果跳转。每次「搜索更早消息」最多向前翻 5 页，发现新匹配或到达历史末页后停止。仍受原有热缓存缺失影响。
- V1.1 新接入 GET `/api/user/sendCaptcha?targetEmail=...`、POST `/api/user/register`、POST `/api/user/login/code`、POST `/api/user/update/avatar`。测试使用真实 Java 验证和 Mailpit 投递，不读取 Redis 验证码。
- 此机器已额外创建 `xq-mail-v11`，启动脚本自动恢复并将 SMTP 指向 127.0.0.1:15225。若仅重启前端，请在 npm run dev 前设置 `$env:VITE_XQ_LOCAL_MAIL='1'`，显示本机收件箱入口。新环境可在启动后端前执行下面的命令，仅适用于独立演示库。

```powershell
docker run -d --name xq-mail-v11 --label demo=xunqiao-local -p 127.0.0.1:15225:1025 -p 127.0.0.1:18025:8025 -e MP_MAX_MESSAGES=30 axllent/mailpit:v1.24.1
```

`node test/v11.mjs` 会创建一名独立测试用户并验证注册、验证码登录、头像保存与回显。设置 `$env:XQ_FLOW='v11'` 后执行下文 e2e 可验证置顶、未读和搜索，需要 201/202 演示账号和既有历史。完成后清除该变量。

## V1.0 基线与原有启动说明

面向本机桌面浏览器的 IM 演示。后端基线为 `c17b75b`。所有好友、消息和模拟红包都使用本地 Java 服务。功能验收、接口和问题记录见 [V1.0 联调报告](./VERIFICATION.md)。

## 在这台电脑体验

1. 访问 [http://127.0.0.1:5217/](http://127.0.0.1:5217/)。请使用这个地址，代理会校验浏览器来源。
2. 普通窗口登录 `im101@example.com`，无痕窗口登录 `im102@example.com`。测试密码沿用这台电脑已有的 `.local/demo/api.py` 中 `login` 函数的演示配置。这个文件仅保留在本机，不要上传。测试账号 101 和 102 已是好友，另有 103 参与的群聊。201、202 适合测试长记录和离线消息。
3. 点击联系人资料中的「发消息」进入单聊。Enter 发送，Shift + Enter 换行，左下角设置可以改为 Ctrl + Enter 发送。左下角状态显示自己与实时服务的连接状态。
4. 用「＋」搜索完整邮箱或手机号，或选择好友建群。会话右上角可查看成员和邀请好友。「发红包」使用模拟余额，祝福卡片可查询领取明细。查询显示有延迟时用「刷新」核对，避免重复提交。
5. 关闭浏览器或退出前，留意未回送提示。服务端每个账号只索引一个连接，同一账号请只开一个页面。

## 本机冷启动

本机已有 Docker Desktop、JDK 17、Python、Node.js、五个演示容器、已构建的 JAR 和被 Git 忽略的 `.local/demo`。**仅在服务停止后**，在 PowerShell 执行以下命令。若 Docker Desktop 已运行，可省略第二行。

```powershell
Set-Location -LiteralPath 'D:\Code\山羊算法\xunqiao-im-dev'
docker desktop start
.\frontend\start-local.ps1
```

脚本只启动现有且带 `demo=xunqiao-local` 标签的五个容器，等待端口可用，再调用本机的 `.local/demo/launch.py`。它会先备份需要重启的服务日志、PID 和将被覆盖的 UserService 本地包。它不会拉取新镜像、改库或启动 AiService。仅启动后端时加 `-BackendOnly`。脚本按端口识别已运行的 Java 服务，若端口被无关进程占用，请先核对。端口开始监听后还需等待 Nacos 完成注册。可在 `.local/demo/*.log` 里查看服务启动状态，请勿分发日志。

| 顺序 | 本机资源 | 端口 |
| --- | --- | --- |
| 1 | xq-db80、xq-redis、xq-nacos、xq-kafka、xq-canal-local | 13306、16379、18848/19848、19092、11111 |
| 2 | UserService、RealTimeService、GateWay、OfflineDataService、RedPacketService | 8104、8102 与 Netty 9101、10010、8101、8103 |
| 3 | 前端和 HTTP / WebSocket 代理 | 127.0.0.1:5217 |

如果后端已在运行，只需在 `frontend` 中运行以下命令。依赖已安装时跳过 `npm.cmd ci`。本机使用 Node 24 和 npm 11，依赖锁文件已保留。

```powershell
Set-Location -LiteralPath 'D:\Code\山羊算法\xunqiao-im-dev\frontend'
npm.cmd ci
npm.cmd run dev
```

在前台运行时 Ctrl+C 仅停止 Vite。Java 和中间件具有独立生命周期。前端启动前可以在当前终端设置 `$env:XQ_PORT`、`$env:XQ_GATEWAY_PORT`、`$env:XQ_NETTY_PORT`。地址固定为 127.0.0.1，端口必须与真实服务匹配。Vite 的代理只在开发模式启用，`dist` 是静态资源，直接打开它无法连接业务。

## 换一份检出目录

`.local/demo` 和已有数据库属于本机环境。新检出不包含它们，不能直接使用上述冷启动脚本。请按仓库 [构建文档](../docs/BUILD.md)、[测试库说明](../sql/README.md) 和 [环境变量模板](../.env.example) 准备独立环境、测试账号、模拟余额和服务。不要对已有库重新初始化。Kafka、Redis、Nacos、Canal 及服务端密钥都必须由本机环境提供，不能写入前端代码或 VITE_ 变量。

原网关默认缺少联系人和红包查询路由。若不使用本机演示启动器，可仅在 **GateWay** 的启动参数中添加下列选项，路径按实际检出位置调整。

```text
--spring.config.additional-location=file:./frontend/local-gateway.yml
```

此相对路径以仓库根目录为工作目录。该可选配置保留原业务分组，补充联系人、红包详情及 basic 查询，保留 AuthorizeFilter。该方式未单独启动验证。本机实测走原有启动器的 SPRING_APPLICATION_JSON 路由覆盖，二者无需同时设置。请让 Nacos 发布本机实时节点 `127.0.0.1:9101/ws/netty`，使用受限的本机网络，确保后端日志不会记录登录请求体。原版 NettyService 的 bind(port) 并未指定回环网卡。此机器沿用了已有的回环绑定本地包。

## 验证命令

在 `frontend` 目录执行。`build` 内部也会运行类型检查。

```powershell
npm.cmd test
npm.cmd run typecheck
npm.cmd run build
```

真实测试需要已运行的前后端、本机 Google Chrome 和已有演示账号。下列命令在当前进程中短暂读取演示密码，脚本不在控制台打印它。测试会使同名账号的旧登录失效，请与人工演示错开。

```powershell
$env:XQ_TEST_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host '演示密码' -AsSecureString)).Password
try {
    node test/probe.mjs
    node test/errors.mjs
    node test/auth.mjs
    npm.cmd run e2e
    node test/history.mjs
} finally {
    Remove-Item Env:XQ_TEST_PASSWORD
}
```

- `probe` 以 201 和 202 检查真实握手、文本心跳和只读查询。`auth` 使用 203 测试刷新、服务端注销和连接释放。`errors` 进行一次错误密码登录和一次浏览器网络中断测试。
- `e2e` 默认以 201 和 202 发送实际单聊、群聊消息。`history` 依赖 201 与 202 有超过 10 条可查询消息及 101 的已领完测试群红包。页面截图存放在 `evidence/` 并由 Git 忽略。
- `XQ_FLOW=1` 是额外的三账号业务流程。它为 101、102、103 建立缺少的关系、创建群并邀请、发送普通和拼手气模拟红包、领取及查询。每次都会新增数据和扣减模拟余额，适合独立演示库首次验证。`XQ_FLOW=reject` 验证 102 给 103 发送申请后被拒绝，要求两人尚未成为好友。只在需要时单独设置，再执行 `npm.cmd run e2e`，完成后清除该变量。
