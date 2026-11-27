package app.nya.mobile.protocol;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class OneBotProtocol {
    private OneBotProtocol() {
    }

    public static JSONObject lifecycle(long selfId) throws JSONException {
        return base(selfId)
                .put("post_type", "meta_event")
                .put("meta_event_type", "lifecycle")
                .put("sub_type", "connect");
    }

    public static JSONObject heartbeat(long selfId, long interval) throws JSONException {
        return base(selfId)
                .put("post_type", "meta_event")
                .put("meta_event_type", "heartbeat")
                .put("status", new JSONObject().put("online", true).put("good", true))
                .put("interval", interval);
    }

    public record IncomingSegment(String kind, String text, String reference, String mimeType) {
    }

    public static JSONObject privateTextMessage(long selfId, long userId, int messageId, String text) throws JSONException {
        JSONArray message = new JSONArray()
                .put(new JSONObject().put("type", "text").put("data", new JSONObject().put("text", text)));
        return privateMessage(selfId, userId, messageId, message, text);
    }

    public static JSONObject privateImageMessage(long selfId, long userId, int messageId, String base64Reference, boolean sticker) throws JSONException {
        JSONObject data = new JSONObject()
                .put("file", base64Reference)
                .put("url", base64Reference)
                .put("summary", sticker ? "[表情包]" : "[图片]")
                .put("sub_type", sticker ? 1 : 0);
        JSONArray message = new JSONArray().put(new JSONObject().put("type", "image").put("data", data));
        return privateMessage(selfId, userId, messageId, message, sticker ? "[表情包]" : "[图片]");
    }

    private static JSONObject privateMessage(long selfId, long userId, int messageId, JSONArray message, String rawMessage) throws JSONException {
        JSONObject sender = new JSONObject()
                .put("user_id", userId)
                .put("nickname", "手机用户")
                .put("sex", "unknown")
                .put("age", 0);
        return base(selfId)
                .put("post_type", "message")
                .put("message_type", "private")
                .put("sub_type", "friend")
                .put("message_id", messageId)
                .put("user_id", userId)
                .put("message", message)
                .put("raw_message", rawMessage)
                .put("font", 0)
                .put("sender", sender);
    }

    public static JSONObject success(Object echo, Object data) throws JSONException {
        return response("ok", 0, echo, data);
    }

    public static JSONObject failure(Object echo, int retcode, String message) throws JSONException {
        return response("failed", retcode, echo, new JSONObject().put("message", message));
    }

    private static JSONObject response(String status, int retcode, Object echo, Object data) throws JSONException {
        return new JSONObject()
                .put("status", status)
                .put("retcode", retcode)
                .put("data", data == null ? JSONObject.NULL : data)
                .put("echo", echo == null ? JSONObject.NULL : echo);
    }

    public static String messageText(Object value) throws JSONException {
        if (value == null || value == JSONObject.NULL) {
            return "";
        }
        if (value instanceof String string) {
            return string;
        }
        if (value instanceof JSONObject segment) {
            return segmentText(segment);
        }
        if (value instanceof JSONArray segments) {
            StringBuilder text = new StringBuilder();
            for (int index = 0; index < segments.length(); index++) {
                Object segment = segments.get(index);
                if (segment instanceof JSONObject jsonSegment) {
                    text.append(segmentText(jsonSegment));
                } else {
                    text.append(String.valueOf(segment));
                }
            }
            return text.toString();
        }
        return String.valueOf(value);
    }

    public static List<IncomingSegment> incomingSegments(Object value) throws JSONException {
        List<IncomingSegment> result = new ArrayList<>();
        if (value == null || value == JSONObject.NULL) {
            return result;
        }
        if (value instanceof String string) {
            if (!string.isBlank()) {
                result.add(new IncomingSegment("text", string, null, null));
            }
            return result;
        }
        JSONArray segments = value instanceof JSONArray array ? array : new JSONArray().put(value);
        for (int index = 0; index < segments.length(); index++) {
            Object item = segments.get(index);
            if (!(item instanceof JSONObject segment)) {
                result.add(new IncomingSegment("text", String.valueOf(item), null, null));
                continue;
            }
            String type = segment.optString("type", "text");
            JSONObject data = segment.optJSONObject("data");
            if (data == null) {
                continue;
            }
            switch (type) {
                case "text" -> {
                    String text = data.optString("text");
                    if (!text.isBlank()) {
                        result.add(new IncomingSegment("text", text, null, null));
                    }
                }
                case "image", "mface" -> {
                    String reference = firstNonBlank(data.optString("url"), data.optString("file"));
                    String mime = mimeFromReference(reference);
                    boolean sticker = type.equals("mface") || data.optInt("sub_type", 0) == 1;
                    result.add(new IncomingSegment(sticker ? "sticker" : "image", sticker ? "[表情包]" : "[图片]", reference, mime));
                }
                case "face" -> result.add(new IncomingSegment("text", "[表情 " + data.optString("id") + "]", null, null));
                case "record" -> result.add(new IncomingSegment("text", "[语音]", null, null));
                case "at" -> result.add(new IncomingSegment("text", "@" + data.optString("qq"), null, null));
                case "reply" -> {
                }
                default -> result.add(new IncomingSegment("text", "[" + type + "]", null, null));
            }
        }
        return result;
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private static String mimeFromReference(String reference) {
        if (reference == null) {
            return "image/jpeg";
        }
        String lower = reference.toLowerCase(Locale.ROOT);
        if (lower.startsWith("data:image/gif") || lower.contains(".gif")) {
            return "image/gif";
        }
        if (lower.startsWith("data:image/png") || lower.contains(".png")) {
            return "image/png";
        }
        if (lower.startsWith("data:image/webp") || lower.contains(".webp")) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    private static String segmentText(JSONObject segment) {
        String type = segment.optString("type", "text");
        JSONObject data = segment.optJSONObject("data");
        if (data == null) {
            return "";
        }
        return switch (type) {
            case "text" -> data.optString("text");
            case "image" -> "[图片]";
            case "record" -> "[语音]";
            case "face", "mface" -> "[表情]";
            case "at" -> "@" + data.optString("qq");
            case "reply" -> "";
            default -> "[" + type + "]";
        };
    }

    private static JSONObject base(long selfId) throws JSONException {
        return new JSONObject()
                .put("time", System.currentTimeMillis() / 1000L)
                .put("self_id", selfId);
    }
}
