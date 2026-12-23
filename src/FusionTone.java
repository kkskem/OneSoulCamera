package com.lingying.heying;

/** Coefficients for the same straight-RGB color matrix in preview and final output. */
final class FusionTone {
    static void channel(float[] matrix, int c, float gain) {
        // Strong positive gain would clip most skin and white hair to pure white.
        // Instead blend a limited amount of the illuminant into that channel.
        float lift = Math.min(.09f, Math.max(0f, gain - 1f) * .36f);
        matrix[c * 6] = Math.min(1f, gain) - lift;
        matrix[c * 5 + 4] = 255f * lift;
    }
}
