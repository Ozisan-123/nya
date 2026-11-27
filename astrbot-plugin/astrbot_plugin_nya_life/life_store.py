from __future__ import annotations

import sqlite3
import threading
import time
import uuid
from contextlib import contextmanager
from pathlib import Path
from typing import Any


FIELDS = ("category", "title", "content", "event_at", "reminder_at", "amount",
          "completed", "created_at", "updated_at", "deleted")
ALLOWED = {"schedule", "task", "idea", "journal", "checkin", "expense"}


class LifeStore:
    def __init__(self, path: Path, retention_days: int = 30):
        path.parent.mkdir(parents=True, exist_ok=True)
        self.path = path
        self.retention_days = max(1, retention_days)
        self.lock = threading.RLock()
        with self._db() as db:
            db.executescript("""
            PRAGMA journal_mode=WAL;
            CREATE TABLE IF NOT EXISTS records (
              owner_id TEXT NOT NULL, sync_key TEXT NOT NULL, category TEXT NOT NULL,
              title TEXT NOT NULL, content TEXT NOT NULL, event_at INTEGER, reminder_at INTEGER,
              amount REAL, completed INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL,
              updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0,
              PRIMARY KEY(owner_id, sync_key));
            CREATE TABLE IF NOT EXISTS changes (
              seq INTEGER PRIMARY KEY AUTOINCREMENT, owner_id TEXT NOT NULL,
              sync_key TEXT NOT NULL, changed_at INTEGER NOT NULL);
            CREATE INDEX IF NOT EXISTS changes_owner_seq ON changes(owner_id, seq);
            """)

    @contextmanager
    def _db(self):
        db = sqlite3.connect(self.path, timeout=15)
        db.row_factory = sqlite3.Row
        try:
            yield db
            db.commit()
        except Exception:
            db.rollback()
            raise
        finally:
            db.close()

    @staticmethod
    def now() -> int:
        return int(time.time() * 1000)

    def put(self, owner_id: str, value: dict[str, Any]) -> dict[str, Any]:
        category = str(value.get("category", "")).strip()
        if category not in ALLOWED:
            raise ValueError(f"不支持的记录类型：{category}")
        now = self.now()
        sync_key = str(value.get("sync_key") or uuid.uuid4())
        created_at = int(value.get("created_at") or now)
        updated_at = int(value.get("updated_at") or now)
        record = {
            "sync_key": sync_key, "category": category,
            "title": str(value.get("title", "")).strip() or "未命名",
            "content": str(value.get("content", "")).strip(),
            "event_at": value.get("event_at"), "reminder_at": value.get("reminder_at"),
            "amount": value.get("amount"), "completed": bool(value.get("completed", False)),
            "created_at": created_at, "updated_at": updated_at,
            "deleted": bool(value.get("deleted", False)),
        }
        with self.lock, self._db() as db:
            current = db.execute("SELECT updated_at FROM records WHERE owner_id=? AND sync_key=?",
                                 (owner_id, sync_key)).fetchone()
            if current and int(current[0]) >= updated_at:
                return self.get(owner_id, sync_key, db)
            db.execute("""INSERT INTO records(owner_id,sync_key,category,title,content,event_at,
                reminder_at,amount,completed,created_at,updated_at,deleted)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(owner_id,sync_key) DO UPDATE SET category=excluded.category,
                title=excluded.title,content=excluded.content,event_at=excluded.event_at,
                reminder_at=excluded.reminder_at,amount=excluded.amount,completed=excluded.completed,
                created_at=excluded.created_at,updated_at=excluded.updated_at,deleted=excluded.deleted""",
                (owner_id, sync_key, record["category"], record["title"], record["content"],
                 record["event_at"], record["reminder_at"], record["amount"],
                 int(record["completed"]), created_at, updated_at, int(record["deleted"])))
            db.execute("INSERT INTO changes(owner_id,sync_key,changed_at) VALUES(?,?,?)",
                       (owner_id, sync_key, now))
            return record

    def create(self, owner_id: str, category: str, title: str, content: str = "",
               event_at: int | None = None, reminder_at: int | None = None,
               amount: float | None = None) -> dict[str, Any]:
        return self.put(owner_id, {"category": category, "title": title, "content": content,
            "event_at": event_at, "reminder_at": reminder_at, "amount": amount,
            "created_at": self.now(), "updated_at": self.now()})

    def get(self, owner_id: str, sync_key: str, db=None) -> dict[str, Any] | None:
        if db is None:
            with self._db() as connection:
                return self.get(owner_id, sync_key, connection)
        row = db.execute("SELECT * FROM records WHERE owner_id=? AND sync_key=?",
                         (owner_id, sync_key)).fetchone()
        return self._dict(row) if row else None

    def list(self, owner_id: str, category: str = "all", limit: int = 20,
             include_journal: bool = False) -> list[dict[str, Any]]:
        where = ["owner_id=?", "deleted=0"]
        args: list[Any] = [owner_id]
        if category != "all": where.append("category=?"); args.append(category)
        if not include_journal: where.append("category<>'journal'")
        args.append(max(1, min(limit, 100)))
        with self._db() as db:
            rows = db.execute("SELECT * FROM records WHERE " + " AND ".join(where)
                              + " ORDER BY COALESCE(event_at,created_at) DESC LIMIT ?", args).fetchall()
        return [self._dict(row) for row in rows]

    def sync(self, owner_id: str, cursor: int, incoming: list[dict[str, Any]]) -> tuple[int, list[dict[str, Any]]]:
        for value in incoming[:1000]: self.put(owner_id, value)
        with self.lock, self._db() as db:
            rows = db.execute("""SELECT r.* FROM changes c JOIN records r
                ON r.owner_id=c.owner_id AND r.sync_key=c.sync_key
                WHERE c.owner_id=? AND c.seq>? AND c.seq=(SELECT MAX(c2.seq) FROM changes c2
                WHERE c2.owner_id=c.owner_id AND c2.sync_key=c.sync_key) ORDER BY c.seq LIMIT 1000""",
                (owner_id, max(0, cursor))).fetchall()
            end = db.execute("SELECT COALESCE(MAX(seq),?) FROM changes WHERE owner_id=?",
                             (cursor, owner_id)).fetchone()[0]
        return int(end), [self._dict(row) for row in rows]

    @staticmethod
    def _dict(row) -> dict[str, Any]:
        value = {key: row[key] for key in ("sync_key",) + FIELDS}
        value["completed"] = bool(value["completed"])
        value["deleted"] = bool(value["deleted"])
        return value
