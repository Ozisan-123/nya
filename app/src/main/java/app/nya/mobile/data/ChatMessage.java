package app.nya.mobile.data;

public record ChatMessage(
        long id,
        String botId,
        String kind,
        String content,
        String mediaPath,
        String mimeType,
        boolean fromUser,
        long createdAt,
        boolean read
) {
}
