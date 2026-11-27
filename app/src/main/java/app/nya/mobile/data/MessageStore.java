package app.nya.mobile.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public final class MessageStore extends SQLiteOpenHelper {
    private static final String DATABASE = "nya_messages.db";
    private static final String COLUMNS = "id, bot_id, kind, content, media_path, mime_type, from_user, created_at, is_read";

    public MessageStore(Context context) {
        super(context, DATABASE, null, 3);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, bot_id TEXT NOT NULL, kind TEXT NOT NULL, content TEXT NOT NULL, media_path TEXT, mime_type TEXT, from_user INTEGER NOT NULL, created_at INTEGER NOT NULL, is_read INTEGER NOT NULL DEFAULT 1, external_id TEXT)");
        db.execSQL("CREATE INDEX messages_bot_time ON messages(bot_id, created_at)");
        db.execSQL("CREATE UNIQUE INDEX messages_external_id ON messages(external_id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE messages ADD COLUMN bot_id TEXT NOT NULL DEFAULT 'default'");
            db.execSQL("ALTER TABLE messages ADD COLUMN kind TEXT NOT NULL DEFAULT 'text'");
            db.execSQL("ALTER TABLE messages ADD COLUMN media_path TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN mime_type TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN is_read INTEGER NOT NULL DEFAULT 1");
            db.execSQL("CREATE INDEX messages_bot_time ON messages(bot_id, created_at)");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE messages ADD COLUMN external_id TEXT");
            db.execSQL("CREATE UNIQUE INDEX messages_external_id ON messages(external_id)");
        }
    }

    public synchronized long addText(String botId, String content, boolean fromUser, boolean read) {
        return add(botId, "text", content, null, null, fromUser, read);
    }

    public synchronized long addMedia(String botId, String kind, String mediaPath, String mimeType, boolean fromUser, boolean read) {
        return add(botId, kind, kind.equals("sticker") ? "[表情包]" : "[图片]", mediaPath, mimeType, fromUser, read);
    }

    public synchronized boolean addOfflineText(String botId, String externalId, String content, long createdAt) {
        return addOffline(botId, externalId, "text", content, null, null, createdAt);
    }

    public synchronized boolean addOfflineMedia(String botId, String externalId, String kind, String mediaPath, String mimeType, long createdAt) {
        String content = kind.equals("sticker") ? "[表情包]" : "[图片]";
        return addOffline(botId, externalId, kind, content, mediaPath, mimeType, createdAt);
    }

    private boolean addOffline(String botId, String externalId, String kind, String content, String mediaPath, String mimeType, long createdAt) {
        ContentValues values = new ContentValues();
        values.put("bot_id", botId);
        values.put("kind", kind);
        values.put("content", content);
        values.put("media_path", mediaPath);
        values.put("mime_type", mimeType);
        values.put("from_user", 0);
        values.put("created_at", createdAt > 0 ? createdAt : System.currentTimeMillis());
        values.put("is_read", 0);
        values.put("external_id", externalId);
        return getWritableDatabase().insertWithOnConflict(
                "messages", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    private long add(String botId, String kind, String content, String mediaPath, String mimeType, boolean fromUser, boolean read) {
        ContentValues values = new ContentValues();
        values.put("bot_id", botId);
        values.put("kind", kind);
        values.put("content", content);
        values.put("media_path", mediaPath);
        values.put("mime_type", mimeType);
        values.put("from_user", fromUser ? 1 : 0);
        values.put("created_at", System.currentTimeMillis());
        values.put("is_read", read ? 1 : 0);
        return getWritableDatabase().insertOrThrow("messages", null, values);
    }

    public synchronized List<ChatMessage> recent(String botId, int limit) {
        List<ChatMessage> messages = new ArrayList<>();
        String sql = "SELECT " + COLUMNS + " FROM (SELECT * FROM messages WHERE bot_id=? ORDER BY id DESC LIMIT ?) ORDER BY id ASC";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{botId, String.valueOf(limit)})) {
            while (cursor.moveToNext()) {
                messages.add(read(cursor));
            }
        }
        return messages;
    }

    public synchronized List<ChatMessage> search(String botId, String query, int limit) {
        List<ChatMessage> messages = new ArrayList<>();
        String sql = "SELECT " + COLUMNS + " FROM messages WHERE bot_id=? AND instr(content, ?) > 0 ORDER BY id DESC LIMIT ?";
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{botId, query, String.valueOf(limit)})) {
            while (cursor.moveToNext()) {
                messages.add(read(cursor));
            }
        }
        return messages;
    }

    public synchronized List<ChatMessage> around(String botId, long messageId, int eachSide) {
        List<ChatMessage> messages = new ArrayList<>();
        String before = "SELECT " + COLUMNS + " FROM (SELECT * FROM messages WHERE bot_id=? AND id<=? ORDER BY id DESC LIMIT ?) ORDER BY id ASC";
        try (Cursor cursor = getReadableDatabase().rawQuery(before, new String[]{botId, String.valueOf(messageId), String.valueOf(eachSide)})) {
            while (cursor.moveToNext()) {
                messages.add(read(cursor));
            }
        }
        String after = "SELECT " + COLUMNS + " FROM messages WHERE bot_id=? AND id>? ORDER BY id ASC LIMIT ?";
        try (Cursor cursor = getReadableDatabase().rawQuery(after, new String[]{botId, String.valueOf(messageId), String.valueOf(eachSide)})) {
            while (cursor.moveToNext()) {
                messages.add(read(cursor));
            }
        }
        return messages;
    }

    private ChatMessage read(Cursor cursor) {
        return new ChatMessage(
                cursor.getLong(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getString(4),
                cursor.getString(5),
                cursor.getInt(6) == 1,
                cursor.getLong(7),
                cursor.getInt(8) == 1
        );
    }

    public synchronized ChatMessage latest(String botId) {
        List<ChatMessage> messages = recent(botId, 1);
        return messages.isEmpty() ? null : messages.get(0);
    }

    public synchronized int unreadCount(String botId) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM messages WHERE bot_id=? AND is_read=0",
                new String[]{botId})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public synchronized void markRead(String botId) {
        ContentValues values = new ContentValues();
        values.put("is_read", 1);
        getWritableDatabase().update("messages", values, "bot_id=?", new String[]{botId});
    }

    public synchronized void deleteBotMessages(String botId) {
        getWritableDatabase().delete("messages", "bot_id=?", new String[]{botId});
    }
}
