package com.lingying.heying;

import java.util.Arrays;

public final class CameraGeometryTest {
    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void close(float a, float b) {
        expect(Math.abs(a - b) < .001f, a + " != " + b);
    }
    private static void size(int[] actual, int w, int h) {
        expect(Arrays.equals(actual, new int[] {w, h}), Arrays.toString(actual));
    }
    public static void main(String[] args) {
        close(CameraGeometry.frameRatio(0, false), .75f);
        close(CameraGeometry.frameRatio(1, false), 9f / 16);
        close(CameraGeometry.frameRatio(0, true), 4f / 3);
        close(CameraGeometry.frameRatio(1, true), 16f / 9);
        size(CameraGeometry.cropSize(4000, 3000, 4f / 3, 1), 4000, 3000);
        size(CameraGeometry.cropSize(4000, 3000, 16f / 9, 1), 4000, 2250);
        size(CameraGeometry.cropSize(3000, 4000, .75f, 1), 3000, 4000);
        size(CameraGeometry.cropSize(3000, 4000, 9f / 16, 2), 1125, 2000);
        size(CameraGeometry.cropSize(4000, 3000, 4f / 3, 2), 2000, 1500);
        for (int display : new int[] {0, 90, 180, 270}) {
            int back = CameraGeometry.jpegRotation(90, display, false);
            expect(back == (90 - display + 360) % 360, "rear rotation");
            int front = CameraGeometry.jpegRotation(270, display, true);
            expect(CameraGeometry.previewRotation(270, display, true) == (360 - front) % 360, "front mirror rotation");
            close(CameraGeometry.bufferRatio(1920, 1080, back), back % 180 == 0 ? 16f / 9 : 9f / 16);
            float[] middle = CameraGeometry.sensorPoint(.5f, .5f, back, false);
            close(middle[0], 0); close(middle[1], 0);
        }
        expect(CameraGeometry.resolveRotation(0, false, 4000, 3000, false, 270) == 270, "missing portrait EXIF");
        expect(CameraGeometry.resolveRotation(0, false, 4000, 3000, true, 0) == 0, "landscape pixels already rotated");
        expect(CameraGeometry.resolveRotation(90, true, 4000, 3000, false, 90) == 90, "explicit EXIF");
        float[] rear = CameraGeometry.sensorPoint(0f, 0f, 90, false);
        close(rear[0], -1000); close(rear[1], 1000);
        float[] front = CameraGeometry.sensorPoint(0f, 0f, 90, true);
        close(front[0], 1000); close(front[1], 1000);
        System.out.println("CameraGeometry tests passed");
    }
}
