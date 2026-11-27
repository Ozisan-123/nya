from __future__ import annotations

import asyncio
from datetime import datetime
from pathlib import Path

from astrbot.api import AstrBotConfig, logger
from astrbot.api.event import AstrMessageEvent, filter
from astrbot.api.star import Context, Star
from astrbot.api.web import error_response, json_response, request

from .life_store import LifeStore, ALLOWED

try:
    from astrbot.api.util import get_astrbot_data_path
except ImportError:
    from astrbot.core.utils.astrbot_path import get_astrbot_data_path

PLUGIN_NAME = "astrbot_plugin_nya_life"


class NyaLifePlugin(Star):
    def __init__(self, context: Context, config: AstrBotConfig):
        super().__init__(context)
        path = Path(get_astrbot_data_path()) / "plugin_data" / PLUGIN_NAME / "life.sqlite3"
        self.store = LifeStore(path, int(config.get("retention_days", 30)))
        context.register_web_api(f"/{PLUGIN_NAME}/sync", self.sync, ["POST"], "同步 Nya 生活数据")
        logger.info("Nya 生活工具同步已启用。")

    @staticmethod
    def _owner(event: AstrMessageEvent) -> str:
        return str(event.get_sender_id())

    @staticmethod
    def _time(value: str) -> int | None:
        value = value.strip()
        if not value: return None
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
        return int(parsed.timestamp() * 1000)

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
        if amount <= 0: return "金额需要大于 0。"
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
        if category not in ALLOWED | {"all"}: return "不支持这个记录类型。"
        rows = await asyncio.to_thread(self.store.list, self._owner(event), category,
                                       min(20, limit), include_journal)
        if not rows: return "没有找到相关记录。"
        return "\n".join(f"- [{r['category']}] {r['title']}：{r['content']}" for r in rows)

    async def sync(self):
        payload = await request.json(default={})
        owner_id = str(payload.get("owner_id", "")).strip()
        records = payload.get("records", [])
        if not owner_id or not isinstance(records, list):
            return error_response("owner_id and records are required", status_code=400)
        try:
            cursor, changes = await asyncio.to_thread(self.store.sync, owner_id,
                                                       int(payload.get("cursor", 0)), records)
            return json_response({"cursor": cursor, "records": changes})
        except (ValueError, TypeError) as exc:
            return error_response(str(exc), status_code=400)
