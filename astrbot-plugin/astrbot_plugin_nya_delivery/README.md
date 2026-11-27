# Nya 离线消息队列

这个插件运行在现有 AstrBot 进程中，不新增服务、进程或监听端口。它会捕获 `aiocqhttp`（OneBot 11）发送失败的消息并写入 SQLite，Nya Android 客户端通过 AstrBot WebUI 的插件 API 定期领取，成功落库后再 ACK 删除。

## 安装与配置

1. 在 AstrBot WebUI 打开“插件”，点击右下角“安装插件（+）”。
2. 选择“从文件安装”，上传本插件 ZIP。
3. 在“系统设置 → OpenAPI”新建 API Key，并授予 `plugin` 权限。
4. 在 Nya 的 Bot 设置中启用“后台定期领取”，填写：
   - API 地址：`http://服务器:6185/api/v1/plugins/extensions/astrbot_plugin_nya_delivery`
   - OpenAPI Key：上一步创建的 `abk_...`

如果你的域名或 80/443 端口已经反向代理 AstrBot WebUI，就把 `http://服务器:6185` 换成实际 WebUI 根地址。

## 给未来工具主动投递

`POST /api/v1/plugins/extensions/astrbot_plugin_nya_delivery/enqueue`

请求头：`X-API-Key: abk_...`

```json
{
  "recipient_id": "10001",
  "text": "Codex 已完成电脑上的任务"
}
```

这可以作为以后 DSH、Codex、每日任务或生活 Agent 向手机投递通知的统一入口。
