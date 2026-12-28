package com.lingying.heying;

import java.util.Arrays;

public final class PreviewMotionTest {
    private static void check(int expected, int actual) {
        if (actual != expected) throw new AssertionError(expected + " vs " + actual);
    }

    public static void main(String[] args) {
        byte[] image = new byte[48 * 36];
        PreviewMotion motion = new PreviewMotion();
        check(252, motion.inputSide(image, 48, 36, 0));
        Arrays.fill(image, (byte) 22);
        check(0, motion.inputSide(image, 48, 36, 300));
        check(252, motion.inputSide(image, 48, 36, 5000));
        Arrays.fill(image, 0, 300, (byte) 110);
        check(196, motion.inputSide(image, 48, 36, 5220));
        check(0, motion.inputSide(image, 48, 36, 5430));
        check(252, motion.inputSide(image, 48, 36, 5700));
        check(0, motion.inputSide(image, 48, 36, 5800));
        motion.reset();
        check(252, motion.inputSide(image, 48, 36, 5900));
        System.out.println("PreviewMotion tests passed");
    }
}
