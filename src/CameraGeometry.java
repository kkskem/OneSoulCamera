package com.lingying.heying;

/** Shared geometry for a level, correctly framed camera preview and saved JPEG. */
final class CameraGeometry {
    private CameraGeometry() { }

    static float frameRatio(int aspectMode, boolean landscape) {
        float ratio = aspectMode == 1 ? 9f / 16f : 3f / 4f;
        return landscape ? 1f / ratio : ratio;
    }

    static int jpegRotation(int sensor, int displayDegrees, boolean front) {
        return Math.floorMod(sensor + (front ? displayDegrees : -displayDegrees), 360);
    }

    static int previewRotation(int sensor, int displayDegrees, boolean front) {
        int rotation = jpegRotation(sensor, displayDegrees, front);
        return front ? (360 - rotation) % 360 : rotation;
    }

    static float bufferRatio(int width, int height, int rotation) {
        return rotation % 180 == 0 ? (float) width / height : (float) height / width;
    }

    /** Crop the upright source in pixel space without upscaling, including software zoom. */
    static int[] cropSize(int width, int height, float ratio, float zoom) {
        int w = width;
        int h = height;
        if ((float) width / height > ratio) w = Math.round(height * ratio);
        else h = Math.round(width / ratio);
        return new int[]{Math.max(1, Math.round(w / zoom)), Math.max(1, Math.round(h / zoom))};
    }

    /** Invert the displayed rotation and front mirror for a tap in the camera surface. */
    static float[] sensorPoint(float x, float y, int rotation, boolean front) {
        float dx = x - .5f;
        float dy = y - .5f;
        float sx, sy;
        switch (rotation) {
            case 90: sx = dy; sy = -dx; break;
            case 180: sx = -dx; sy = -dy; break;
            case 270: sx = -dy; sy = dx; break;
            default: sx = dx; sy = dy;
        }
        if (front) sx = -sx;
        return new float[]{(sx + .5f) * 2000 - 1000, (sy + .5f) * 2000 - 1000};
    }

    static int resolveRotation(int exifDegrees, boolean hasExplicitExif, int srcWidth, int srcHeight,
                               boolean landscape, int requested) {
        if (hasExplicitExif) return exifDegrees;
        // A normal/missing EXIF flag is expected if the driver rotates pixels itself.
        // Infer a missing quarter-turn only when the decoded aspect contradicts the requested orientation.
        if (srcWidth != srcHeight && ((srcWidth > srcHeight) != landscape)) {
            return requested % 180 == 0 ? 90 : requested;
        }
        return exifDegrees;
    }
}
