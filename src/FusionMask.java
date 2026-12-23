package com.lingying.heying;

import java.util.Arrays;

/** Manual edits are stored in the oriented photo's normalized coordinate system. */
final class FusionMask {
    final int width, height;
    private byte[] erase, restore;

    static final class Snapshot {
        final byte[] erase, restore;
        Snapshot(byte[] erase, byte[] restore) {
            this.erase = erase.clone();
            this.restore = restore.clone();
        }
    }

    FusionMask(int width, int height) {
        this.width = width;
        this.height = height;
        erase = new byte[width * height];
        restore = new byte[width * height];
    }

    Snapshot snapshot() { return new Snapshot(erase, restore); }
    void restoreSnapshot(Snapshot state) {
        if (state.erase.length != width * height || state.restore.length != width * height)
            throw new IllegalArgumentException("mask size");
        erase = state.erase.clone();
        restore = state.restore.clone();
    }

    void clear() {
        Arrays.fill(erase, (byte) 0);
        Arrays.fill(restore, (byte) 0);
    }

    boolean hasEdits() {
        for (int i = 0; i < erase.length; i++)
            if (erase[i] != 0 || restore[i] != 0) return true;
        return false;
    }

    void stroke(float x0, float y0, float x1, float y1, float diameter, boolean reveal) {
        float radius = Math.max(1f, diameter * width / 2);
        float dx = (x1 - x0) * width, dy = (y1 - y0) * height;
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(dx, dy) / (radius * .25f)));
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            dab((x0 + (x1 - x0) * t) * width, (y0 + (y1 - y0) * t) * height, radius, reveal);
        }
    }

    private void dab(float cx, float cy, float radius, boolean reveal) {
        byte[] target = reveal ? restore : erase;
        byte[] opposite = reveal ? erase : restore;
        int x0 = Math.max(0, (int) Math.floor(cx - radius));
        int x1 = Math.min(width - 1, (int) Math.ceil(cx + radius));
        int y0 = Math.max(0, (int) Math.floor(cy - radius));
        int y1 = Math.min(height - 1, (int) Math.ceil(cy + radius));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float d = (float) Math.hypot(x + .5f - cx, y + .5f - cy) / radius;
                float alpha = smooth(0f, 1f, (1f - d) / .35f);
                if (alpha == 0) continue;
                int index = y * width + x;
                target[index] = (byte) Math.max(target[index] & 255, Math.round(alpha * 255f));
                opposite[index] = (byte) Math.round((opposite[index] & 255) * (1 - alpha));
            }
        }
    }

    static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    static float smooth(float low, float high, float v) {
        float t = clamp((v - low) / (high - low), 0, 1);
        return t * t * (3 - 2 * t);
    }
    static float visibility(float auto, float erase, float restore) {
        return Math.max((1f - auto) * (1f - erase), restore);
    }

    // Median depth of the upper character region. A small forward bias avoids
    // making a wall at the same depth partially erase the character.
    static float characterPlane(float[] depth, int w, int h, float cx, float cy,
                                float wf, float hf) {
        int x0 = Math.max(0, (int) ((cx - wf * .35f) * w));
        int x1 = Math.min(w, (int) Math.ceil((cx + wf * .35f) * w));
        int y0 = Math.max(0, (int) ((cy - hf * .5f) * h));
        int y1 = Math.min(h, (int) Math.ceil((cy + hf * .1f) * h));
        if (x1 <= x0 || y1 <= y0) return .55f;
        float[] samples = new float[(x1 - x0) * (y1 - y0)];
        int n = 0;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) samples[n++] = depth[y * w + x];
        Arrays.sort(samples);
        return clamp(samples[n / 2] + .06f, .02f, 1.05f);
    }

    static float automatic(float near, float plane, float offset) {
        float threshold = clamp(plane + offset, .02f, 1.05f);
        return smooth(threshold - .025f, threshold + .025f, near);
    }
}
