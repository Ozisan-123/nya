package app.nya.mobile.assistant;

public record LifeRecord(
        long id,
        String category,
        String title,
        String content,
        Long eventAt,
        Long reminderAt,
        Double amount,
        boolean completed,
        long createdAt,
        String syncKey,
        long updatedAt,
        boolean deleted
) {
}
