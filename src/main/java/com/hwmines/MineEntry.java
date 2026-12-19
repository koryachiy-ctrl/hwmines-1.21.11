package com.hwmines;

public record MineEntry(
        String server,
        String name,
        boolean active,
        long targetEpochSeconds,
        long fallbackSecondsLeft,
        long fetchedAtMillis
) {
    public long getRemainingSeconds(long nowMillis) {
        if (targetEpochSeconds > 0) {
            return Math.max(0, targetEpochSeconds - (nowMillis / 1000L));
        }
        if (fallbackSecondsLeft >= 0) {
            long elapsed = (nowMillis - fetchedAtMillis) / 1000L;
            return Math.max(0, fallbackSecondsLeft - elapsed);
        }
        return -1;
    }

    public String formatRemaining(long nowMillis) {
        long sec = getRemainingSeconds(nowMillis);
        if (active && sec <= 0) {
            return "СЕЙЧАС";
        }
        if (sec < 0) {
            return active ? "АКТИВНА" : "—";
        }
        long hours = sec / 3600;
        long minutes = (sec % 3600) / 60;
        long seconds = sec % 60;
        if (hours > 0) {
            return String.format("%dч %02dм %02dс", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }
}
