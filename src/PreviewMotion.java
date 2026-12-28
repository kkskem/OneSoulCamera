package com.lingying.heying;

/** Compare the camera luminance with the last inferred frame, ignoring global exposure shifts. */
final class PreviewMotion {
    static final int IDLE_MS = 5000;
    static final int POLL_MS = 220;
    private static final int COLS = 24, ROWS = 18;
    private final int[] baseline = new int[COLS * ROWS];
    private final int[] current = new int[baseline.length];
    private long lastRun = -1, lastMotion = -1;
    private boolean needsDetail;

    void reset() {
        lastRun = lastMotion = -1;
        needsDetail = false;
    }

    int inputSide(byte[] data, int width, int height, long now) {
        int sum = 0;
        for (int i = 0; i < current.length; i++) {
            int x = (2 * (i % COLS) + 1) * width / (2 * COLS);
            int y = (2 * (i / COLS) + 1) * height / (2 * ROWS);
            int left = Math.max(0, x - 2), top = Math.max(0, y - 2);
            int right = Math.min(width, x + 2), bottom = Math.min(height, y + 2);
            int brightness = 0;
            for (int row = top; row < bottom; row++) {
                for (int col = left; col < right; col++)
                    brightness += data[row * width + col] & 255;
            }
            current[i] = brightness / ((bottom - top) * (right - left));
            sum += current[i] - baseline[i];
        }
        int exposure = sum / current.length;
        int changed = 0, total = 0;
        for (int i = 0; i < current.length; i++) {
            int difference = Math.abs(current[i] - baseline[i] - exposure);
            if (difference > 14) changed++;
            total += Math.min(40, difference);
        }
        boolean moving = lastRun >= 0 && (changed >= 24 || total > 6 * current.length);
        if (moving) {
            lastMotion = now;
            needsDetail = true;
        } else if (lastRun >= 0 && now - lastRun < IDLE_MS) {
            if (!needsDetail || now - lastMotion < 450) return 0;
        }
        System.arraycopy(current, 0, baseline, 0, current.length);
        lastRun = now;
        needsDetail = moving;
        return moving ? 196 : 252;
    }
}
