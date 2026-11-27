from __future__ import annotations

import asyncio
import base64
import mimetypes
from pathlib import Path
from typing import Any

from astrbot.api import AstrBotConfig, logger
from astrbot.api.message_components import Image, Plain
from astrbot.api.star import Context, Star
from astrbot.api.web import error_response, json_response, request
from astrbot.core.platform.sources.aiocqhttp.aiocqhttp_message_event import (
    AiocqhttpMessageEvent,
)

from .queue_store import DeliveryQueue

try:
    from astrbot.api.util import get_astrbot_data_path
except ImportError:  # AstrBot < 4.30
    from astrbot.core.utils.astrbot_path import get_astrbot_data_path

PLUGIN_NAME = "astrbot_plugin_nya_delivery"


class NyaDeliveryPlugin(Star):
    def __init__(self, context: Context, config: AstrBotConfig):
        super().__init__(context)
        self.context = context
        self.config = config
        data_dir = Path(get_astrbot_data_path()) / "plugin_data" / PLUGIN_NAME
        self.queue = DeliveryQueue(
            data_dir / "deliveries.sqlite3",
            int(config.get("retention_days", 14)),
            int(config.get("max_queue_items", 500)),
        )
        self.max_image_bytes = max(1, int(config.get("max_image_mb", 6))) * 1024 * 1024
        self._original_send_descriptor = AiocqhttpMessageEvent.__dict__["send_message"]
        self._original_send = AiocqhttpMessageEvent.send_message
        self._install_send_wrapper()
        context.register_web_api(f"/{PLUGIN_NAME}/pull", self.pull, ["POST"], "领取 Nya 离线消息")
        context.register_web_api(f"/{PLUGIN_NAME}/ack", self.ack, ["POST"], "确认 Nya 离线消息")
        context.register_web_api(f"/{PLUGIN_NAME}/enqueue", self.enqueue, ["POST"], "写入 Nya 工具消息")
        context.register_web_api(f"/{PLUGIN_NAME}/status", self.status, ["GET"], "查看 Nya 队列状态")
        logger.info("Nya 离线消息队列已启用。")

    def _install_send_wrapper(self) -> None:
        plugin = self
        original = self._original_send

        async def wrapped(
            cls,
            bot,
            message_chain,
            event=None,
            is_group: bool = False,
            session_id: str | None = None,
        ):
            try:
                return await original(
                    bot=bot,
                    message_chain=message_chain,
                    event=event,
                    is_group=is_group,
                    session_id=session_id,
                )
            except Exception as exc:
                recipient_id = session_id
                if not recipient_id and event is not None:
                    recipient_id = event.get("group_id") if is_group else event.get("user_id")
                if recipient_id:
                    try:
                        await plugin._queue_failed_send(
                            bot, str(recipient_id), is_group, message_chain, exc
                        )
                    except Exception:
                        logger.exception("Nya 保存发送失败消息时发生错误。")
                raise

        self._wrapper_function = wrapped
        AiocqhttpMessageEvent.send_message = classmethod(wrapped)

    async def _queue_failed_send(
        self, bot, recipient_id: str, is_group: bool, message_chain, error: Exception
    ) -> None:
        segments = await self._serialize_chain(message_chain)
        preview = self._preview(segments)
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
            preview=preview,
            last_error=str(error),
        )
        logger.warning(
            "OneBot 发送失败，已保存到 Nya 离线队列: delivery_id=%s recipient=%s",
            delivery_id,
            recipient_id,
        )

    async def _serialize_chain(self, message_chain) -> list[dict[str, Any]]:
        result: list[dict[str, Any]] = []
        for component in message_chain.chain:
            if isinstance(component, Plain):
                if component.text:
                    result.append({"type": "text", "text": component.text})
                continue
            if isinstance(component, Image):
                result.append(await self._serialize_image(component))
                continue
            component_type = str(getattr(component, "type", "message")).lower()
            if "face" in component_type:
                result.append(
                    {"type": "text", "text": f"[表情 {getattr(component, 'id', '')}]"}
                )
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
            mime_type = reference[5 : reference.find(";")] or mime_type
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

    async def pull(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        if not recipient_id:
            return error_response("recipient_id is required", status_code=400)
        try:
            limit = int(payload.get("limit", 50))
        except (TypeError, ValueError):
            return error_response("limit must be an integer", status_code=400)
        platform_id = str(payload.get("platform_id", "")).strip() or None
        messages = await asyncio.to_thread(
            self.queue.pull, recipient_id, limit, platform_id
        )
        return json_response({"messages": messages})

    async def ack(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        delivery_ids = payload.get("delivery_ids", [])
        if not recipient_id or not isinstance(delivery_ids, list):
            return error_response(
                "recipient_id and delivery_ids are required", status_code=400
            )
        deleted = await asyncio.to_thread(
            self.queue.acknowledge, recipient_id, delivery_ids
        )
        return json_response({"acknowledged": deleted})

    async def enqueue(self):
        payload = await request.json(default={})
        recipient_id = str(payload.get("recipient_id", "")).strip()
        if not recipient_id:
            return error_response("recipient_id is required", status_code=400)
        segments = payload.get("segments")
        if not isinstance(segments, list):
            text = str(payload.get("text", "")).strip()
            if not text:
                return error_response("text or segments is required", status_code=400)
            segments = [{"type": "text", "text": text}]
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
        return json_response({"queued": queued})

    async def terminate(self) -> None:
        current = AiocqhttpMessageEvent.__dict__.get("send_message")
        if isinstance(current, classmethod) and current.__func__ is self._wrapper_function:
            AiocqhttpMessageEvent.send_message = self._original_send_descriptor
        logger.info("Nya 离线消息队列已停用。")
