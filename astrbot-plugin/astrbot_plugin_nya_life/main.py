from __future__ import annotations

import asyncio
import base64
import mimetypes
import sqlite3
import time
from datetime import datetime
from pathlib import Path
from typing import Any

from astrbot.api import AstrBotConfig, logger
from astrbot.api.event import AstrMessageEvent, filter
from astrbot.api.message_components import Image, Plain
from astrbot.api.star import Context, Star
from astrbot.api.web import error_response, json_response, request
from astrbot.core.platform.sources.aiocqhttp.aiocqhttp_message_event import (
    AiocqhttpMessageEvent,
)

from .life_store import ALLOWED, LifeStore
from .queue_store import DeliveryQueue

try:
    from astrbot.api.util import get_astrbot_data_path
except ImportError:
    from astrbot.core.utils.astrbot_path import get_astrbot_data_path

PLUGIN_NAME = "astrbot_plugin_nya_life"
LEGACY_DELIVERY_NAME = "astrbot_plugin_nya_delivery"


class NyaLifePlugin(Star):
    """One Nya plugin for offline delivery, life sync and LLM tools."""

    def __init__(self, context: Context, config: AstrBotConfig):
        super().__init__(context)
        self.context = context
        self.config = config
        root = Path(get_astrbot_data_path()) / "plugin_data"
        data_dir = root / PLUGIN_NAME
        data_dir.mkdir(parents=True, exist_ok=True)
        queue_path = data_dir / "deliveries.sqlite3"
        self._migrate_database(root / LEGACY_DELIVERY_NAME / "deliveries.sqlite3", queue_path)
        self.queue = DeliveryQueue(
            queue_path,
            int(config.get("retention_days", 30)),
            int(config.get("max_queue_items", 1000)),
        )
        self.store = LifeStore(data_dir / "life.sqlite3", int(config.get("retention_days", 30)))
        self.max_image_bytes = max(1, int(config.get("max_image_mb", 6))) * 1024 * 1024
        self.default_recipient_id = str(config.get("default_recipient_id", "")).strip()
        self.presence_timeout = max(30, int(config.get("presence_timeout_seconds", 90)))
        self._presence: dict[str, float] = {}

        self._original_send_descriptor = AiocqhttpMessageEvent.__dict__["send_message"]
        self._original_send = AiocqhttpMessageEvent.send_message
        self._install_send_wrapper()

        context.register_web_api(f"/{PLUGIN_NAME}/pull", self.pull, ["POST"], "领取 Nya 离线消息")
        context.register_web_api(f"/{PLUGIN_NAME}/ack", self.ack, ["POST"], "确认 Nya 离线消息")
        context.register_web_api(f"/{PLUGIN_NAME}/enqueue", self.enqueue, ["POST"], "写入 Nya 主动通知")
        context.register_web_api(f"/{PLUGIN_NAME}/status", self.status, ["GET"], "查看 Nya 队列状态")
        context.register_web_api(f"/{PLUGIN_NAME}/presence", self.presence, ["POST"], "更新 Nya 在线状态")
        context.register_web_api(f"/{PLUGIN_NAME}/sync", self.sync, ["POST"], "同步 Nya 生活数据")
        logger.info("Nya 综合服务已启用：离线队列、主动通知与生活数据同步共用一个插件。")

    @staticmethod
    def _migrate_database(source: Path, target: Path) -> None:
        if target.exists() or not source.exists():
            return
        target.parent.mkdir(parents=True, exist_ok=True)
        try:
            with sqlite3.connect(source) as old, sqlite3.connect(target) as new:
                old.backup(new)
            logger.info("已迁移旧 Nya 离线消息队列。")
        except Exception:
            logger.exception("迁移旧 Nya 离线队列失败，将使用新队列。")
            if target.exists():
                target.unlink(missing_ok=True)

    def _install_send_wrapper(self) -> None:
        plugin = self
        original = self._original_send

        async def wrapped(cls, bot, message_chain, event=None, is_group: bool = False,
                          session_id: str | None = None):
            recipient_id = session_id
            if not recipient_id and event is not None:
                recipient_id = event.get("group_id") if is_group else event.get("user_id")
            is_nya_proactive = (
                event is None
                and not is_group
                and recipient_id
                and plugin.default_recipient_id
                and str(recipient_id) == plugin.default_recipient_id
            )
            if is_nya_proactive and not plugin._client_is_online(str(recipient_id)):
                segments = await plugin._serialize_chain(message_chain)
                await asyncio.to_thread(
                    plugin.queue.enqueue,
                    platform_id="nya_proactive",
                    recipient_id=str(recipient_id),
                    is_group=False,
                    segments=segments,
                    preview=plugin._preview(segments),
                    last_error="client offline; proactive message queued",
                )
                logger.info("Nya 客户端不在线，主动消息已直接进入离线队列。")
                return None
            try:
                return await original(bot=bot, message_chain=message_chain, event=event,
                                      is_group=is_group, session_id=session_id)
            except Exception as exc:
                if recipient_id:
                    try:
                        await plugin._queue_failed_send(bot, str(recipient_id), is_group,
                                                        message_chain, exc)
                    except Exception:
                        logger.exception("Nya 保存发送失败消息时发生错误。")
                raise

        self._wrapper_function = wrapped
        AiocqhttpMessageEvent.send_message = classmethod(wrapped)

    def _client_is_online(self, recipient_id: str) -> bool:
        last_seen = self._presence.get(str(recipient_id), 0.0)
        return time.monotonic() - last_seen <= self.presence_timeout

    async def _queue_failed_send(self, bot, recipient_id: str, is_group: bool,
                                 message_chain, error: Exception) -> None:
        segments = await self._serialize_chain(message_chain)
        platform_id = "aiocqhttp"
        for platform in self.context.platform_manager.platform_insts:
            if getattr(platform, "bot", None) is bot:
                platform_id = platform.meta().id
                break
        delivery_id = await asyncio.to_thread(
            self.queue.enqueue,
            platform_id=platform_id,
            recipient_id=recipient_id,
            is_group=is_group,
            segments=segments,
            preview=self._preview(segments),
            last_error=str(error),
        )
        logger.warning("OneBot 发送失败，已进入 Nya 队列: delivery_id=%s recipient=%s",
                       delivery_id, recipient_id)

    async def _serialize_chain(self, message_chain) -> list[dict[str, Any]]:
        result: list[dict[str, Any]] = []
        for component in message_chain.chain:
            if isinstance(component, Plain):
                if component.text:
                    result.append({"type": "text", "text": component.text})
            elif isinstance(component, Image):
                result.append(await self._serialize_image(component))
            else:
                component_type = str(getattr(component, "type", "message")).lower()
                if "face" in component_type:
                    result.append({"type": "text", "text": f"[表情 {getattr(component, 'id', '')}]"})
                elif "record" in component_type:
                    result.append({"type": "text", "text": "[语音]"})
                elif component_type not in {"reply", "at"}:
                    result.append({"type": "text", "text": f"[{component_type}]"})
        return result or [{"type": "text", "text": "[消息]"}]

    async def _serialize_image(self, image: Image) -> dict[str, Any]:
        source = image.url or image.file or ""
        mime_type = mimetypes.guess_type(source.split("?", 1)[0])[0] or "image/jpeg"
        if source.startswith(("http://", "https://", "base64://", "data:image/")):
            reference = source
        else:
            try:
                encoded = await image.convert_to_base64()
                if len(encoded) * 3 // 4 > self.max_image_bytes:
                    return {"type": "text", "text": "[图片过大，未加入离线队列]"}
                reference = "base64://" + encoded
            except Exception:
                logger.exception("Nya 无法序列化离线图片。")
                return {"type": "text", "text": "[图片（离线保存失败）]"}
        if reference.startswith("base64://"):
            try:
                decoded = base64.b64decode(reference[9:], validate=False)
                if len(decoded) > self.max_image_bytes:
                    return {"type": "text", "text": "[图片过大，未加入离线队列]"}
                mime_type = self._image_mime(decoded, mime_type)
            except Exception:
                return {"type": "text", "text": "[图片数据无效]"}
        elif reference.startswith("data:image/"):
            mime_type = reference[5:reference.find(";")] or mime_type
        return {"type": "image", "reference": reference, "mime_type": mime_type}

    @staticmethod
    def _image_mime(data: bytes, fallback: str) -> str:
        if data.startswith(b"\x89PNG\r\n\x1a\n"):
            return "image/png"
        if data.startswith((b"GIF87a", b"GIF89a")):
            return "image/gif"
        if data.startswith(b"RIFF") and data[8:12] == b"WEBP":
            return "image/webp"
        if data.startswith(b"\xff\xd8\xff"):
            return "image/jpeg"
        return fallback

    @staticmethod
    def _preview(segments: list[dict[str, Any]]) -> str:
        parts = []
        for segment in segments:
            if segment.get("type") == "text":
                parts.append(str(segment.get("text", "")))
            elif segment.get("type") == "sticker":
                parts.append("[表情包]")
            else:
                parts.append("[图片]")
        return "".join(parts).strip()[:500] or "新消息"

    @staticmethod
    def _owner(event: AstrMessageEvent) -> str:
        return str(event.get_sender_id())

    def _recipient(self, event: AstrMessageEvent) -> str:
        return self.default_recipient_id or self._owner(event)

    @staticmethod
    def _time(value: str) -> int | None:
        value = value.strip()
        if not value:
            return None
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
        return int(parsed.timestamp() * 1000)

    @filter.llm_tool(name="nya_notify")
    async def notify(self, event: AstrMessageEvent, message: str, title: str = "Nya 提醒"):
        """把主动提醒可靠地放入手机离线队列。定时任务、督促和主动消息必须调用此工具。

        Args:
            message(string): 要通知用户的完整内容。
            title(string): 简短标题，默认 Nya 提醒。
        """
        recipient = self._recipient(event)
        segments = [{"type": "text", "text": message.strip()}]
        delivery_id = await asyncio.to_thread(
            self.queue.enqueue,
            platform_id="nya_notify",
            recipient_id=recipient,
            is_group=False,
            segments=segments,
            preview=(title.strip() + " · " + message.strip())[:500],
            last_error="proactive notification",
        )
        return f"主动通知已排队（{delivery_id[:8]}），手机下次后台领取时会显示。"

    @filter.llm_tool(name="nya_create_schedule")
    async def create_schedule(self, event: AstrMessageEvent, title: str, start_time: str,
                              details: str = "", remind_minutes: int = 30):
        """创建日程并同步到 Nya 手机。

        Args:
            title(string): 日程标题。
            start_time(string): ISO 8601 日期时间，如 2026-11-28T09:00:00+08:00。
            details(string): 补充说明。
            remind_minutes(number): 提前提醒分钟数，默认 30。
        """
        event_at = self._time(start_time)
        reminder_at = event_at - max(0, int(remind_minutes)) * 60000 if event_at else None
        row = await asyncio.to_thread(self.store.create, self._owner(event), "schedule",
                                      title, details, event_at, reminder_at)
        return f"已创建日程「{row['title']}」，会同步到手机并按设置提醒。"

    @filter.llm_tool(name="nya_create_task")
    async def create_task(self, event: AstrMessageEvent, title: str, details: str = "",
                          due_time: str = "", remind_minutes: int = -1):
        """创建任务。

        Args:
            title(string): 任务标题。
            details(string): 任务详情。
            due_time(string): 可选的 ISO 8601 截止时间。
            remind_minutes(number): 提前提醒分钟数，-1 表示不提醒。
        """
        event_at = self._time(due_time)
        reminder_at = event_at - remind_minutes * 60000 if event_at and remind_minutes >= 0 else None
        await asyncio.to_thread(self.store.create, self._owner(event), "task", title,
                                details, event_at, reminder_at)
        return f"已加入任务清单：「{title}」。"

    @filter.llm_tool(name="nya_save_idea")
    async def save_idea(self, event: AstrMessageEvent, title: str, content: str):
        """保存用户明确要求记录的想法。

        Args:
            title(string): 简短标题。
            content(string): 想法原文或整理后的正文。
        """
        await asyncio.to_thread(self.store.create, self._owner(event), "idea", title, content)
        return f"想法「{title}」已经收好了。"

    @filter.llm_tool(name="nya_write_journal")
    async def write_journal(self, event: AstrMessageEvent, title: str, content: str):
        """仅在用户明确要求时写入日记，不得虚构经历。

        Args:
            title(string): 日记标题。
            content(string): 日记正文。
        """
        await asyncio.to_thread(self.store.create, self._owner(event), "journal", title, content)
        return f"日记「{title}」已保存。"

    @filter.llm_tool(name="nya_checkin")
    async def checkin(self, event: AstrMessageEvent, activity: str, note: str = ""):
        """记录今天已经完成的打卡；不接受补签日期。

        Args:
            activity(string): 今天完成的项目。
            note(string): 可选备注。
        """
        await asyncio.to_thread(self.store.create, self._owner(event), "checkin", activity, note)
        return f"今天的「{activity}」打卡成功。"

    @filter.llm_tool(name="nya_record_expense")
    async def record_expense(self, event: AstrMessageEvent, amount: float, category: str,
                             note: str = ""):
        """记录一笔支出，金额必须大于零。

        Args:
            amount(number): 支出金额。
            category(string): 支出分类，例如餐饮、交通。
            note(string): 可选说明。
        """
        if amount <= 0:
            return "金额需要大于 0。"
        await asyncio.to_thread(self.store.create, self._owner(event), "expense",
                                category, note, None, None, float(amount))
        return f"已记账：{category} ¥{amount:.2f}。"

    @filter.llm_tool(name="nya_list_records")
    async def list_records(self, event: AstrMessageEvent, category: str = "all",
                           limit: int = 10, include_journal: bool = False):
        """查询 Nya 记录。日记只有用户明确要求时才把 include_journal 设为 true。

        Args:
            category(string): all、schedule、task、idea、journal、checkin 或 expense。
            limit(number): 返回数量，最多 20。
            include_journal(boolean): 是否允许读取日记，默认 false。
        """
        if category not in ALLOWED | {"all"}:
            return "不支持这个记录类型。"
        rows = await asyncio.to_thread(self.store.list, self._owner(event), category,
                                       min(20, limit), include_journal)
        if not rows:
            return "没有找到相关记录。"
        return "\n".join(f"- [{row['category']}] {row['title']}：{row['content']}" for row in rows)

    async def pull(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        if not recipient_id:
            return error_response("recipient_id is required", status_code=400)
        try:
            limit = int(payload.get("limit", 50))
        except (TypeError, ValueError):
            return error_response("limit must be an integer", status_code=400)
        messages = await asyncio.to_thread(
            self.queue.pull, recipient_id, limit,
            str(payload.get("platform_id", "")).strip() or None,
        )
        return json_response({"messages": messages})

    async def ack(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        delivery_ids = payload.get("delivery_ids", [])
        if not recipient_id or not isinstance(delivery_ids, list):
            return error_response("recipient_id and delivery_ids are required", status_code=400)
        deleted = await asyncio.to_thread(self.queue.acknowledge, recipient_id, delivery_ids)
        return json_response({"acknowledged": deleted})

    async def enqueue(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        if not recipient_id:
            return error_response("recipient_id is required", status_code=400)
        segments = payload.get("segments")
        if not isinstance(segments, list):
            message = str(payload.get("text", "")).strip()
            if not message:
                return error_response("text or segments is required", status_code=400)
            segments = [{"type": "text", "text": message}]
        preview = str(payload.get("preview", "")).strip() or self._preview(segments)
        delivery_id = await asyncio.to_thread(
            self.queue.enqueue,
            platform_id=str(payload.get("platform_id", "tool")),
            recipient_id=recipient_id,
            is_group=bool(payload.get("is_group", False)),
            segments=segments,
            preview=preview,
            last_error="manual enqueue",
        )
        return json_response({"delivery_id": delivery_id})

    async def status(self):
        recipient_id = request.query.get("recipient_id")
        queued = await asyncio.to_thread(self.queue.count, recipient_id)
        return json_response({"queued": queued, "plugin": PLUGIN_NAME})

    async def presence(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        if not recipient_id:
            return error_response("recipient_id is required", status_code=400)
        if bool(payload.get("online", True)):
            self._presence[recipient_id] = time.monotonic()
        else:
            self._presence.pop(recipient_id, None)
        return json_response({"online": self._client_is_online(recipient_id)})

    async def sync(self):
        payload = await request.json(default={})
        owner_id = str(payload.get("owner_id", "")).strip()
        records = payload.get("records", [])
        if not owner_id or not isinstance(records, list):
            return error_response("owner_id and records are required", status_code=400)
        try:
            cursor, changes = await asyncio.to_thread(
                self.store.sync, owner_id, int(payload.get("cursor", 0)), records
            )
            return json_response({"cursor": cursor, "records": changes})
        except (ValueError, TypeError) as exc:
            return error_response(str(exc), status_code=400)

    async def terminate(self) -> None:
        current = AiocqhttpMessageEvent.__dict__.get("send_message")
        if isinstance(current, classmethod) and current.__func__ is self._wrapper_function:
            AiocqhttpMessageEvent.send_message = self._original_send_descriptor
        logger.info("Nya 综合服务已停用。")
