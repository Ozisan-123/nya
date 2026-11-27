package app.nya.mobile.assistant;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class AssistantStore extends SQLiteOpenHelper {
    private static final String DATABASE = "nya_assistant.db";

    public AssistantStore(Context context) {
        super(context, DATABASE, null, 5);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE assistant_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX assistant_messages_time ON assistant_messages(created_at)");
        db.execSQL("CREATE TABLE life_records (id INTEGER PRIMARY KEY AUTOINCREMENT, category TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, event_at INTEGER, reminder_at INTEGER, amount REAL, completed INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, sync_key TEXT NOT NULL UNIQUE, updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX life_records_category_time ON life_records(category, created_at)");
        db.execSQL("CREATE INDEX life_records_event_time ON life_records(event_at)");
        db.execSQL("CREATE TABLE group_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL, source_id TEXT)");
        db.execSQL("CREATE UNIQUE INDEX group_messages_source ON group_messages(source_id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE life_records ADD COLUMN amount REAL");
            db.execSQL("CREATE TABLE group_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL, source_id TEXT)");
            db.execSQL("CREATE UNIQUE INDEX group_messages_source ON group_messages(source_id)");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE life_records ADD COLUMN completed INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE life_records ADD COLUMN reminder_at INTEGER");
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE life_records ADD COLUMN sync_key TEXT");
            db.execSQL("ALTER TABLE life_records ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE life_records ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0");
            try (Cursor cursor = db.rawQuery("SELECT id, created_at FROM life_records WHERE sync_key IS NULL", null)) {
                while (cursor.moveToNext()) {
                    ContentValues values = new ContentValues();
                    values.put("sync_key", UUID.randomUUID().toString());
                    values.put("updated_at", Math.max(cursor.getLong(1), System.currentTimeMillis()));
                    db.update("life_records", values, "id=?", new String[]{String.valueOf(cursor.getLong(0))});
                }
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS life_records_sync_key ON life_records(sync_key)");
        }
    }

    public synchronized long addMessage(String role, String content) {
        ContentValues values = new ContentValues();
        values.put("role", role);
        values.put("content", content);
        long now = System.currentTimeMillis();
        values.put("created_at", now);
        values.put("sync_key", UUID.randomUUID().toString());
        values.put("updated_at", now);
        return getWritableDatabase().insertOrThrow("assistant_messages", null, values);
    }

    public synchronized List<AssistantMessage> recentMessages(int limit) {
        List<AssistantMessage> result = new ArrayList<>();
        String sql = "SELECT id, role, content, created_at FROM (SELECT * FROM assistant_messages ORDER BY id DESC LIMIT ?) ORDER BY id ASC";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(limit)})) {
            while (cursor.moveToNext()) {
                result.add(new AssistantMessage(
                        cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getLong(3)));
            }
        }
        return result;
    }

    public synchronized AssistantMessage latestMessage() {
        List<AssistantMessage> messages = recentMessages(1);
        return messages.isEmpty() ? null : messages.get(0);
    }

    public synchronized void clearMessages() {
        getWritableDatabase().delete("assistant_messages", null, null);
    }

    public synchronized long addRecord(
            String category, String title, String content, Long eventAt) {
        return addRecord(category, title, content, eventAt, null);
    }

    public synchronized long addRecord(
            String category, String title, String content, Long eventAt, Double amount) {
        return addRecord(category, title, content, eventAt, null, amount);
    }

    public synchronized long addRecord(String category, String title, String content,
                                       Long eventAt, Long reminderAt, Double amount) {
        ContentValues values = new ContentValues();
        values.put("category", category);
        values.put("title", title);
        values.put("content", content);
        if (eventAt == null) {
            values.putNull("event_at");
        } else {
            values.put("event_at", eventAt);
        }
        if (amount == null) {
            values.putNull("amount");
        } else {
            values.put("amount", amount);
        }
        if (reminderAt == null) values.putNull("reminder_at"); else values.put("reminder_at", reminderAt);
        values.put("created_at", System.currentTimeMillis());
        return getWritableDatabase().insertOrThrow("life_records", null, values);
    }

    public synchronized List<LifeRecord> records(String category, String query, int limit) {
        List<LifeRecord> result = new ArrayList<>();
        List<String> selection = new ArrayList<>();
        StringBuilder where = new StringBuilder("deleted=0");
        if (category != null && !category.isBlank() && !"all".equals(category)) {
            where.append(" AND category=?");
            selection.add(category);
        }
        if (query != null && !query.isBlank()) {
            where.append(" AND (instr(title, ?) > 0 OR instr(content, ?) > 0)");
            selection.add(query);
            selection.add(query);
        }
        selection.add(String.valueOf(Math.max(1, Math.min(limit, 100))));
        String sql = "SELECT id, category, title, content, event_at, reminder_at, amount, completed, created_at, sync_key, updated_at, deleted FROM life_records WHERE "
                + where + " ORDER BY CASE WHEN category='schedule' AND event_at IS NOT NULL THEN event_at ELSE created_at END DESC LIMIT ?";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, selection.toArray(new String[0]))) {
            while (cursor.moveToNext()) {
                result.add(new LifeRecord(
                        cursor.getLong(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.isNull(4) ? null : cursor.getLong(4),
                        cursor.isNull(5) ? null : cursor.getLong(5),
                        cursor.isNull(6) ? null : cursor.getDouble(6),
                        cursor.getInt(7) == 1,
                        cursor.getLong(8), cursor.getString(9), cursor.getLong(10), cursor.getInt(11) == 1));
            }
        }
        return result;
    }

    public synchronized void updateRecord(
            long id, String category, String title, String content, Long eventAt, Double amount) {
        updateRecord(id, category, title, content, eventAt, null, amount);
    }

    public synchronized void updateRecord(long id, String category, String title, String content,
                                          Long eventAt, Long reminderAt, Double amount) {
        ContentValues values = new ContentValues();
        values.put("category", category);
        values.put("title", title);
        values.put("content", content);
        if (eventAt == null) values.putNull("event_at"); else values.put("event_at", eventAt);
        if (amount == null) values.putNull("amount"); else values.put("amount", amount);
        if (reminderAt == null) values.putNull("reminder_at"); else values.put("reminder_at", reminderAt);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("life_records", values, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void deleteRecord(long id) {
        ContentValues values = new ContentValues();
        values.put("deleted", 1);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("life_records", values, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void setCompleted(long id, boolean completed) {
        ContentValues values = new ContentValues();
        values.put("completed", completed ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("life_records", values, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized LifeRecord record(long id) {
        String sql = "SELECT id, category, title, content, event_at, reminder_at, amount, completed, created_at, sync_key, updated_at, deleted FROM life_records WHERE id=?";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(id)})) {
            if (!cursor.moveToFirst()) return null;
            return new LifeRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                    cursor.getString(3), cursor.isNull(4) ? null : cursor.getLong(4),
                    cursor.isNull(5) ? null : cursor.getLong(5),
                    cursor.isNull(6) ? null : cursor.getDouble(6), cursor.getInt(7) == 1,
                    cursor.getLong(8), cursor.getString(9), cursor.getLong(10), cursor.getInt(11) == 1);
        }
    }

    public synchronized double sumAmountBetween(String category, long start, long end) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(amount), 0) FROM life_records WHERE deleted=0 AND category=? AND created_at>=? AND created_at<?",
                new String[]{category, String.valueOf(start), String.valueOf(end)})) {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0d;
        }
    }

    public synchronized int countBetween(String category, long start, long end) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM life_records WHERE deleted=0 AND category=? AND created_at>=? AND created_at<?",
                new String[]{category, String.valueOf(start), String.valueOf(end)})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public synchronized List<Long> timestampsBetween(String category, long start, long end) {
        List<Long> values = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT created_at FROM life_records WHERE deleted=0 AND category=? AND created_at>=? AND created_at<? ORDER BY created_at",
                new String[]{category, String.valueOf(start), String.valueOf(end)})) {
            while (cursor.moveToNext()) values.add(cursor.getLong(0));
        }
        return values;
    }

    /** Includes soft-deleted rows so the server can mirror deletions. */
    public synchronized List<LifeRecord> syncRecords(int limit) {
        List<LifeRecord> result = new ArrayList<>();
        String sql = "SELECT id, category, title, content, event_at, reminder_at, amount, completed, "
                + "created_at, sync_key, updated_at, deleted FROM life_records "
                + "WHERE sync_key IS NOT NULL ORDER BY updated_at ASC LIMIT ?";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql,
                new String[]{String.valueOf(Math.max(1, Math.min(limit, 1000)))})) {
            while (cursor.moveToNext()) {
                result.add(new LifeRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                        cursor.getString(3), cursor.isNull(4) ? null : cursor.getLong(4),
                        cursor.isNull(5) ? null : cursor.getLong(5),
                        cursor.isNull(6) ? null : cursor.getDouble(6), cursor.getInt(7) == 1,
                        cursor.getLong(8), cursor.getString(9), cursor.getLong(10), cursor.getInt(11) == 1));
            }
        }
        return result;
    }

    public synchronized void applyRemoteRecord(LifeRecord remote) {
        SQLiteDatabase db = getWritableDatabase();
        long localId = -1;
        long localUpdatedAt = -1;
        try (Cursor cursor = db.rawQuery("SELECT id, updated_at FROM life_records WHERE sync_key=?",
                new String[]{remote.syncKey()})) {
            if (cursor.moveToFirst()) {
                localId = cursor.getLong(0);
                localUpdatedAt = cursor.getLong(1);
            }
        }
        if (localUpdatedAt > remote.updatedAt()) return;
        ContentValues values = new ContentValues();
        values.put("category", remote.category());
        values.put("title", remote.title());
        values.put("content", remote.content());
        if (remote.eventAt() == null) values.putNull("event_at"); else values.put("event_at", remote.eventAt());
        if (remote.reminderAt() == null) values.putNull("reminder_at"); else values.put("reminder_at", remote.reminderAt());
        if (remote.amount() == null) values.putNull("amount"); else values.put("amount", remote.amount());
        values.put("completed", remote.completed() ? 1 : 0);
        values.put("created_at", remote.createdAt());
        values.put("sync_key", remote.syncKey());
        values.put("updated_at", remote.updatedAt());
        values.put("deleted", remote.deleted() ? 1 : 0);
        if (localId < 0) db.insertOrThrow("life_records", null, values);
        else db.update("life_records", values, "id=?", new String[]{String.valueOf(localId)});
    }

    public synchronized boolean addGroupMessage(String sender, String content, String sourceId) {
        ContentValues values = new ContentValues();
        values.put("sender", sender);
        values.put("content", content);
        values.put("created_at", System.currentTimeMillis());
        if (sourceId == null) values.putNull("source_id"); else values.put("source_id", sourceId);
        return getWritableDatabase().insertWithOnConflict(
                "group_messages", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    public synchronized List<GroupMessage> recentGroupMessages(int limit) {
        List<GroupMessage> result = new ArrayList<>();
        String sql = "SELECT id, sender, content, created_at, source_id FROM (SELECT * FROM group_messages ORDER BY id DESC LIMIT ?) ORDER BY id ASC";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(limit)})) {
            while (cursor.moveToNext()) {
                result.add(new GroupMessage(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                        cursor.getLong(3), cursor.getString(4)));
            }
        }
        return result;
    }

    public synchronized GroupMessage latestGroupMessage() {
        List<GroupMessage> messages = recentGroupMessages(1);
        return messages.isEmpty() ? null : messages.get(0);
    }
}
