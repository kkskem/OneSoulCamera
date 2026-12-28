package com.lingying.heying;

public final class UpdateReminderTest {
    public static void main(String[] args) {
        long now = 1_800_000_000_000L;
        long day = 24L * 60 * 60 * 1000;
        assert UpdateReminder.shouldCheck(1, 0) : "no previous check";
        assert UpdateReminder.shouldCheck(now, now + 1) : "clock moved backwards";
        assert !UpdateReminder.shouldCheck(now, now) : "reopened immediately";
        assert !UpdateReminder.shouldCheck(now, now - day + 1) : "under 24 hours";
        assert UpdateReminder.shouldCheck(now, now - day) : "exactly 24 hours";
        assert UpdateReminder.shouldCheck(now, now - 60 * day) : "long interval";

        String installed = "1.4.1";
        assert UpdateReminder.shouldPrompt("1.4.2", installed, null) : "no skipped version";
        assert UpdateReminder.shouldPrompt("1.4.2", installed, "") : "empty preference";
        assert !UpdateReminder.shouldPrompt("1.4.2", installed, new String("1.4.2")) : "skip by value";
        assert UpdateReminder.shouldPrompt("1.4.3", installed, "1.4.2") : "new release after skip";
        assert UpdateReminder.shouldPrompt("1.10.0", "1.9.9", "1.9.10") : "numeric minor";
        assert UpdateReminder.shouldPrompt("1.4.10", "1.4.9", "") : "numeric patch";
        assert !UpdateReminder.shouldPrompt("1.9.9", "1.10.0", "") : "no downgrade";
        assert !UpdateReminder.shouldPrompt(installed, installed, "1.4.0") : "already installed";
        assert !UpdateReminder.shouldPrompt("1.5.0-rc1", installed, "") : "not a stable version";
        assert !UpdateReminder.shouldPrompt(null, installed, null) : "missing candidate";
        System.out.println("UpdateReminder tests passed");
    }
}
