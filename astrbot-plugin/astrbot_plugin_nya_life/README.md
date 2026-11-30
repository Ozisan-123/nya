# Nya 综合服务 0.2

一个插件同时负责：

- OneBot 发送失败后的离线消息队列与 ACK；
- `nya_notify` 主动通知工具；
- 日程、任务、想法、日记、打卡和记账工具；
- Android 与 AstrBot 之间的生活数据双向同步。

插件只使用 AstrBot 自带 Web API 和 Python 标准库 SQLite，不新增进程或端口。

## 从旧插件升级

1. 在插件管理页停用并卸载旧的 `Nya 离线消息队列`。
2. 上传 `astrbot_plugin_nya_life-0.2.0.zip`，启用后重启 AstrBot。
3. 新插件首次启动会自动迁移旧离线队列数据库。
4. 在插件配置中填写 `default_recipient_id`，值应与 Nya App 中的“本机用户 ID”一致。
5. 在 AstrBot 所用人格/模型中开启工具调用，并明确要求：定时督促、主动提醒和后台消息使用 `nya_notify`。

原来的生活数据保留在同一个插件数据目录，无需迁移。旧 Android 配置中的 delivery 插件地址也能由新版客户端自动转换。

新版 App 在线时会每 30 秒向插件发送轻量心跳。对于没有会话事件的主动发送：手机在线时仍走 OneBot 实时连接；心跳过期后，综合插件会直接把消息放入离线队列，避免 AstrBot 把主动消息发往不存在的连接。

## Web API

综合插件在同一个基地址下提供 `/pull`、`/ack`、`/enqueue`、`/status`、`/presence` 和 `/sync`。
OpenAPI Key 需要 `plugin` 权限。
