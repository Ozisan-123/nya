# Nya 0.1.1

Nya 是直接连接 AstrBot OneBot 11 反向 WebSocket 的 Android 客户端，不依赖 NapCat，也不关联 QQ。

## 0.1 功能

- 打开应用直接进入唯一的 Nya 对话，不再显示 QQ 式会话列表、Mya 或群聊。
- 文字、系统 Emoji、图片和 GIF/WebP 表情包收发，聊天搜索使用自定义圆角底部面板。
- 底栏在「Nya / 工具区」之间切换。
- 工具区包含 Overview、日程、任务、想法、日记、每日打卡和花销记账。
- Overview 汇总下一项日程、未完成任务、今日打卡、今日和本月支出。
- 日程默认提前 30 分钟通知，任务可以选择提醒；手机重启或应用更新后会恢复提醒。
- 打卡按月历展示，默认每天 22:30 提醒，可选 21:30 / 22:30 / 23:00，不提供补签日期。
- 记账显示当月总支出和笔数，不包含预算功能。
- SQLite 数据库原地升级，覆盖安装会保留聊天和生活记录。
- 后台同时使用 JobScheduler 与 AlarmManager 兜底领取主动通知，并同步生活数据。

## AstrBot 配置

首次使用时在 App 设置中填写自己的 OneBot 地址，例如：

```text
ws://your-server.example:6199/ws
```

AstrBot 的 OneBot 11 适配器监听 `0.0.0.0:6199`，Token 与 App 设置一致。应用已经允许当前测试服务器使用明文 WebSocket/HTTP；正式使用建议配置 HTTPS/WSS。

### 综合插件

在 AstrBot WebUI 的插件管理页从文件安装：

`astrbot_plugin_nya_life-0.2.0.zip`：主动通知、离线消息队列、ACK、生活工具和双向同步均在这一个插件中。

插件复用 AstrBot WebUI 服务，仅使用 SQLite，不启动额外进程或端口。系统设置 → OpenAPI 中创建带 `plugin` 权限的 API Key，再在 Nya 的 Bot 设置中开启后台领取并填写：

```text
https://your-server.example/api/v1/plugins/extensions/astrbot_plugin_nya_life
```

插件向模型提供 `nya_notify`、日程、任务、想法、日记、打卡、记账和查询工具。定时督促与主动消息可调用 `nya_notify` 可靠进入手机离线队列；插件还会通过手机心跳判断在线状态，把离线时的无会话主动发送自动转入队列。日记默认不允许查询，只有用户明确要求读取时才开放；打卡工具不接收日期，因此不能补签。

Android 后台任务目标约每 15 分钟执行一次，但 Doze 或厂商省电策略仍可能推迟。新版增加了 AlarmManager 兜底；若用户在系统设置里“强行停止”应用，Android 会禁止所有后台恢复，必须手动重新打开一次。

## 构建

需要 JDK 17+ 和 Android SDK 35：

```powershell
.\gradlew.bat assembleDebug lintDebug
```

APK 位于 `app\build\outputs\apk\debug\app-debug.apk`。当前 `versionName` 为 `0.1.1`，`versionCode` 为 21，所以可以直接覆盖之前的测试版并保留数据。
