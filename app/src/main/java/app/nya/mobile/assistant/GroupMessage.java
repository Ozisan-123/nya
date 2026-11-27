package app.nya.mobile.assistant;

public record GroupMessage(
        long id, String sender, String content, long createdAt, String sourceId) {
}
