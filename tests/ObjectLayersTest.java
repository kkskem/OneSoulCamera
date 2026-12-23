package com.lingying.heying;

public final class ObjectLayersTest {
    private static void equal(float actual,float expected) {
        if(Math.abs(actual-expected)>.005f) throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args) {
        ObjectLayers layers=new ObjectLayers(3,1);
        byte[] cup={(byte)255,(byte)128,0}, desk={0,(byte)255,(byte)255};
        int cupId=layers.apply(ObjectLayers.NONE,cup,true);
        equal(layers.snapshot().occlusion(0,0),1);
        equal(layers.snapshot().occlusion(1,0),128/255f);
        equal(layers.snapshot().occlusion(2,.4f),.4f);
        int deskId=layers.apply(ObjectLayers.NONE,desk,false);
        equal(layers.snapshot().occlusion(1,1),0);
        equal(layers.snapshot().occlusion(2,1),0);
        if(layers.hit(.5f,.5f).id!=deskId) throw new AssertionError("latest object");
        if(layers.apply(cupId,cup,false)!=cupId || layers.count()!=2) throw new AssertionError("update existing");
        equal(layers.snapshot().occlusion(0,1),0);
        equal(FusionMask.visibility(layers.snapshot().occlusion(0,1),1,0),0);
        layers.apply(cupId,cup,true);
        equal(FusionMask.visibility(layers.snapshot().occlusion(0,0),0,1),1);
        layers.remove(cupId);
        equal(layers.snapshot().occlusion(0,.25f),.25f);
        layers.clear();
        equal(layers.snapshot().occlusion(2,.8f),.8f);
        // A single segmentation can be in front of member 0 and behind member 1.
        ObjectLayers group=new ObjectLayers(3,1,3);
        int shared=group.apply(ObjectLayers.NONE,cup,0,true);
        equal(group.snapshots()[0].occlusion(0,0),1);
        equal(group.snapshots()[1].occlusion(0,0),0);
        equal(group.snapshots()[2].occlusion(0,0),0);
        ObjectLayers.State before=group.state();
        group.apply(shared,cup,1,false);
        if(group.count()!=1||group.get(shared).relation(ObjectLayers.ALL)!=ObjectLayers.Relation.MIXED)
            throw new AssertionError("shared object with independent relations");
        equal(group.snapshots()[0].occlusion(0,0),1);
        equal(group.snapshots()[1].occlusion(0,1),0);
        equal(group.snapshots()[2].occlusion(0,.4f),.4f);
        ObjectLayers.State after=group.state();
        group.restore(before);
        if(group.get(shared).relation(1)!=ObjectLayers.Relation.UNSET)
            throw new AssertionError("undo member relation");
        group.restore(after);
        if(group.get(shared).relation(1)!=ObjectLayers.Relation.BACK)
            throw new AssertionError("redo member relation");

        // Editing one member must not reorder overlapping objects for another.
        int other=group.apply(ObjectLayers.NONE,desk,ObjectLayers.ALL,true);
        group.apply(shared,cup,ObjectLayers.ALL,false);
        group.apply(other,desk,0,true);
        equal(group.snapshots()[0].occlusion(1,0),1);
        equal(group.snapshots()[1].occlusion(1,0),127/255f);
        equal(group.snapshots()[2].occlusion(1,0),127/255f);
        group.apply(shared,new byte[]{(byte)255,(byte)255,0},1,true);
        equal(group.snapshots()[1].occlusion(0,0),1);
        equal(group.snapshots()[0].occlusion(0,0),0);
        group.remove(shared,1);
        if(group.get(shared).relation(1)!=ObjectLayers.Relation.UNSET||
                group.get(shared).relation(0)!=ObjectLayers.Relation.BACK)
            throw new AssertionError("clear only one member");
        group.apply(shared,cup,ObjectLayers.ALL,true);
        group.apply(other,desk,ObjectLayers.ALL,false);
        ObjectLayers.Snapshot[] same=group.snapshots();
        if(same[0]!=same[1]||same[1]!=same[2])throw new AssertionError("identical group mask reuse");
        System.out.println("ObjectLayers tests passed");
    }
}
