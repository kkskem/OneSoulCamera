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

    static float referencePlane(float[] depth, int width, int height,
                                float x, float y, boolean requireContinuousSurface) {
        int radius = Math.max(3, Math.min(10, Math.round(Math.min(width, height) * .012f)));
        return samplePlane(depth, width, height, x, y, requireContinuousSurface, radius);
    }

    private static float samplePlane(float[] depth, int width, int height, float x, float y,
                                     boolean requireContinuousSurface, int radius) {
        if (!(x >= 0f && x <= 1f && y >= 0f && y <= 1f)) return Float.NaN;
        int cx = Math.round(x * (width - 1)), cy = Math.round(y * (height - 1));
        float center = depth[cy * width + cx];
        if (!Float.isFinite(center)) return Float.NaN;
        float[] samples = new float[(radius * 2 + 1) * (radius * 2 + 1)];
        int count = 0;
        for (int py = Math.max(0, cy - radius); py <= Math.min(height - 1, cy + radius); py++) {
            for (int px = Math.max(0, cx - radius); px <= Math.min(width - 1, cx + radius); px++) {
                float sample = depth[py * width + px];
                // A tap near a depth edge favors the surface under the pointer.
                if (Float.isFinite(sample) &&
                        (requireContinuousSurface || Math.abs(sample - center) <= .06f)) {
                    samples[count++] = sample;
                }
            }
        }
        if (count < 1) return Float.NaN;
        Arrays.sort(samples, 0, count);
        if (requireContinuousSurface &&
                (samples[count * 9 / 10] - samples[count / 10] > .08f ||
                 Math.abs(samples[count / 2] - center) > .04f)) return Float.NaN;
        return clamp(samples[count / 2] + .03f, .02f, 1.05f);
    }

    // Reject abrupt foreground edges across the shins, including a broad flat
    // tabletop whose interior alone would pass a local continuity test.
    static float support(float[] map, int w, int h, float x, float y, float span, float height) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(span) || !Float.isFinite(height) ||
                span < 0f || height * h < 24 || y > .995f || y - height * .48f < 0 ||
                x - span < 0 || x + span > 1) return Float.NaN;
        // Use a shoe-sized neighborhood, including for miniature subjects on a tabletop.
        int radius = Math.max(1, Math.min(10, Math.round(height * h * .018f)));
        float center = samplePlane(map, w, h, x, y, true, radius);
        if (!Float.isFinite(center)) return Float.NaN;
        // A featureless photograph can produce an entirely flat fallback map.
        boolean variation = false;
        for (int i = 1; i < map.length; i += 13) {
            if (Math.abs(map[i] - map[0]) > .025f) {
                variation = true;
                break;
            }
        }
        if (!variation) return Float.NaN;
        int edges = 0;
        for (int column = -1; column <= 1; column++) {
            float u = x + column * span;
            float base = samplePlane(map, w, h, u, y, true, radius);
            if (!Float.isFinite(base) || Math.abs(base - center) > .065f) return Float.NaN;
            float previous = base;
            float twoRowsBack = base;
            for (int row = 1; row <= 16; row++) {
                float v = y - height * row * .03f;
                int index = Math.round(v * (h-1)) * w + Math.round(u * (w-1));
                float sample = map[index] + .03f;
                if (!Float.isFinite(sample) || previous - sample > .105f || sample - previous > .14f ||
                        twoRowsBack - sample > .16f) {
                    edges++;
                    break;
                }
                twoRowsBack = previous;
                previous = sample;
            }
        }
        return edges >= 2 ? Float.NaN : center;
    }
}
