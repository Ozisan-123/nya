package app.nya.mobile.config;

public record BotProfile(
        String id,
        String name,
        String serverUrl,
        String token,
        long selfId,
        long userId,
        boolean enabled,
        boolean offlineSyncEnabled,
        String offlineSyncUrl,
        String openApiKey,
        String avatarPath,
        String backgroundPath
) {
}
