from __future__ import annotations

import json
import sqlite3
import threading
import time
import uuid
from pathlib import Path
from typing import Any


class DeliveryQueue:
    def __init__(self, database_path: Path, retention_days: int, max_items: int):
        database_path.parent.mkdir(parents=True, exist_ok=True)
        self.database_path = database_path
        self.retention_days = max(1, retention_days)
        self.max_items = max(10, max_items)
        self._lock = threading.RLock()
        self._initialize()

    def _connect(self) -> sqlite3.Connection:
        connection = sqlite3.connect(self.database_path, timeout=10)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA journal_mode=WAL")
        connection.execute("PRAGMA busy_timeout=10000")
        return connection

    def _initialize(self) -> None:
        with self._lock, self._connect() as connection:
            connection.executescript(
                """
                CREATE TABLE IF NOT EXISTS deliveries (
                    delivery_id TEXT PRIMARY KEY,
                    platform_id TEXT NOT NULL,
                    recipient_id TEXT NOT NULL,
                    is_group INTEGER NOT NULL DEFAULT 0,
                    segments_json TEXT NOT NULL,
                    preview TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL DEFAULT 0,
                    last_error TEXT NOT NULL DEFAULT ''
                );
                CREATE INDEX IF NOT EXISTS deliveries_recipient_time
                    ON deliveries(recipient_id, created_at);
                """
            )

    def enqueue(
        self,
        *,
        platform_id: str,
        recipient_id: str,
        is_group: bool,
        segments: list[dict[str, Any]],
        preview: str,
        last_error: str = "",
    ) -> str:
        delivery_id = uuid.uuid4().hex
        now = int(time.time() * 1000)
        with self._lock, self._connect() as connection:
            self._cleanup(connection, now)
            connection.execute(
                """
                INSERT INTO deliveries(
                    delivery_id, platform_id, recipient_id, is_group,
                    segments_json, preview, created_at, last_error
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    delivery_id,
                    platform_id or "aiocqhttp",
                    str(recipient_id),
                    1 if is_group else 0,
                    json.dumps(segments, ensure_ascii=False),
                    preview[:500],
                    now,
                    last_error[:1000],
                ),
            )
            overflow = connection.execute(
                "SELECT COUNT(*) - ? FROM deliveries", (self.max_items,)
            ).fetchone()[0]
            if overflow > 0:
                connection.execute(
                    """
                    DELETE FROM deliveries WHERE delivery_id IN (
                        SELECT delivery_id FROM deliveries
                        ORDER BY created_at ASC LIMIT ?
                    )
                    """,
                    (overflow,),
                )
        return delivery_id

    def pull(
        self, recipient_id: str, limit: int, platform_id: str | None = None
    ) -> list[dict[str, Any]]:
        limit = max(1, min(limit, 100))
        now = int(time.time() * 1000)
        with self._lock, self._connect() as connection:
            self._cleanup(connection, now)
            arguments: list[Any] = [str(recipient_id)]
            condition = "recipient_id = ?"
            if platform_id:
                condition += " AND platform_id = ?"
                arguments.append(platform_id)
            arguments.append(limit)
            rows = connection.execute(
                f"""
                SELECT delivery_id, platform_id, recipient_id, is_group,
                       segments_json, preview, created_at, attempts
                FROM deliveries WHERE {condition}
                ORDER BY created_at ASC LIMIT ?
                """,
                arguments,
            ).fetchall()
            if rows:
                connection.executemany(
                    "UPDATE deliveries SET attempts = attempts + 1 WHERE delivery_id = ?",
                    [(row["delivery_id"],) for row in rows],
                )
        return [
            {
                "delivery_id": row["delivery_id"],
                "platform_id": row["platform_id"],
                "recipient_id": row["recipient_id"],
                "is_group": bool(row["is_group"]),
                "segments": json.loads(row["segments_json"]),
                "preview": row["preview"],
                "created_at": row["created_at"],
                "attempts": row["attempts"] + 1,
            }
            for row in rows
        ]

    def acknowledge(self, recipient_id: str, delivery_ids: list[str]) -> int:
        ids = [item for item in delivery_ids if isinstance(item, str) and item]
        if not ids:
            return 0
        placeholders = ",".join("?" for _ in ids)
        with self._lock, self._connect() as connection:
            cursor = connection.execute(
                f"DELETE FROM deliveries WHERE recipient_id = ? AND delivery_id IN ({placeholders})",
                [str(recipient_id), *ids],
            )
            return cursor.rowcount

    def count(self, recipient_id: str | None = None) -> int:
        with self._lock, self._connect() as connection:
            if recipient_id:
                row = connection.execute(
                    "SELECT COUNT(*) FROM deliveries WHERE recipient_id = ?",
                    (str(recipient_id),),
                ).fetchone()
            else:
                row = connection.execute("SELECT COUNT(*) FROM deliveries").fetchone()
            return int(row[0])

    def _cleanup(self, connection: sqlite3.Connection, now_ms: int) -> None:
        cutoff = now_ms - self.retention_days * 24 * 60 * 60 * 1000
        connection.execute("DELETE FROM deliveries WHERE created_at < ?", (cutoff,))
