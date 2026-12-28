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
        for (int y = 50; y < 100; y++) Arrays.fill(depths, y * 100, (y + 1) * 100, .8f);
        float floor = FusionMask.referencePlane(depths, 100, 100, .4f, .3f, true);
        float table = FusionMask.referencePlane(depths, 100, 100, .4f, .7f, true);
        expect(FusionMask.automatic(.8f, floor, 0) == 1, "table occludes floor-anchored character");
        expect(FusionMask.automatic(.8f, table, 0) == 0, "supporting table stays behind character");
        expect(Float.isNaN(FusionMask.referencePlane(depths, 100, 100, .4f, .5f, true)),
                "foot sampling rejects the depth edge");
        expect(FusionMask.referencePlane(depths, 100, 100, .4f, .49f, false) == floor,
                "explicit tap preserves the surface under the pointer near an edge");
        expect(Float.isNaN(FusionMask.referencePlane(depths, 100, 100, .4f, 1.01f, true)),
                "feet outside the photo are rejected");
        expect(Float.isNaN(FusionMask.support(depths,100,100,.5f,.7f,.1f,.65f)),
                "a smooth tabletop with a foreground edge across the legs requires a reference");
        for (int row = 0; row < 100; row++)
            Arrays.fill(depths, row * 100, (row + 1) * 100, row * .008f);
        expect(Float.isFinite(FusionMask.support(depths,100,100,.5f,.8f,.1f,.7f)),
                "a continuous floor under both shoes anchors automatically");
        expect(Float.isNaN(FusionMask.support(depths,100,100,.5f,1.1f,.1f,.7f)),
                "cropped feet need a reference");
        expect(Float.isNaN(FusionMask.support(depths,100,100,.05f,.8f,.1f,.7f)),
                "partially cropped feet need a reference");
        expect(Float.isNaN(FusionMask.support(depths,100,100,.5f,.8f,.1f,.12f)),
                "a tiny pose cannot resolve a support plane from this map");
        expect(Float.isNaN(FusionMask.support(depths,100,100,.5f,.8f,.1f,Float.NaN)),
                "invalid transforms cannot be used as depth anchors");
        Arrays.fill(depths,.5f);
        expect(Float.isNaN(FusionMask.support(depths,100,100,.5f,.8f,.1f,.7f)),
                "featureless fallback maps don't create an automatic anchor");
        expect(Float.isFinite(FusionMask.referencePlane(depths,100,100,.5f,.8f,false)),
                "explicit references on uniform surfaces remain adjustable");
        System.out.println("FusionMask tests passed");
    }
}
