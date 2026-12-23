package com.lingying.heying;

import java.util.Arrays;

public final class FusionMaskTest {
    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        FusionMask mask = new FusionMask(512, 768);
        int center = 384 * 512 + 256;
        EditHistory<FusionMask.Snapshot> history = new EditHistory<>(30);
        history.record(mask.snapshot());
        mask.stroke(.5f, .5f, .5f, .5f, .10f, false);
        expect((mask.snapshot().erase[center] & 255) == 255, "erase center");
        history.record(mask.snapshot());
        mask.stroke(.5f, .5f, .5f, .5f, .10f, true);
        expect((mask.snapshot().restore[center] & 255) == 255, "restore center");
        expect((mask.snapshot().erase[center] & 255) == 0, "restore clears erased area");
        mask.restoreSnapshot(history.undo(mask.snapshot()));
        expect((mask.snapshot().erase[center] & 255) == 255, "undo restore");
        history.record(mask.snapshot());
        mask.clear();
        expect((mask.snapshot().erase[center] & 255) == 0, "clear");
        mask.restoreSnapshot(history.undo(mask.snapshot()));
        expect((mask.snapshot().erase[center] & 255) == 255, "undo clear");
        mask.restoreSnapshot(history.redo(mask.snapshot()));
        expect(!mask.hasEdits(), "redo clear");
        expect(FusionMask.visibility(1, 1, 1) == 1, "restore wins");
        expect(FusionMask.visibility(0, 1, 0) == 0, "manual occlusion without auto");
        expect(FusionMask.visibility(1, 0, 0) == 0, "auto occlusion");
        expect(FusionMask.visibility(0, 0, 0) == 1, "no occlusion");
        float[] depths = new float[10000];
        Arrays.fill(depths, .3f);
        float plane = FusionMask.characterPlane(depths, 100, 100, .5f, .5f, .5f, .7f);
        expect(FusionMask.automatic(.3f, plane, 0) == 0, "flat wall");
        expect(FusionMask.automatic(.8f, plane, 0) == 1, "near object");
        expect(FusionMask.automatic(.5f, plane, .25f) < FusionMask.automatic(.5f, plane, -.25f), "forward means less occlusion");
        System.out.println("FusionMask tests passed");
    }
}
