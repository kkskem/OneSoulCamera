package com.lingying.heying;

/** Only affects automatic checks. The explicit settings action always works. */
final class UpdateReminder {
    private static final long INTERVAL = 24L * 60 * 60 * 1000;

    private UpdateReminder() {}

    static boolean shouldCheck(long nowMs, long lastCheckMs) {
        return lastCheckMs <= 0 || nowMs < lastCheckMs || nowMs - lastCheckMs >= INTERVAL;
    }

    static boolean shouldPrompt(String candidate, String installed, String skipped) {
        return UpdatePolicy.newer(candidate, installed) && !candidate.equals(skipped);
    }
}
