package com.lingying.heying;

public final class OcclusionModeTest {
    private static void check(boolean result, String message) {
        if(!result) throw new AssertionError(message);
    }
    private static void expect(float value, float expected, String message) {
        check(Math.abs(value-expected)<.005f, message+" "+value);
    }
    static final class State {
        final FusionMask.Snapshot brush;
        final ObjectLayers.State objects;
        State(FusionMask brush,ObjectLayers objects) {
            this.brush=brush.snapshot();this.objects=objects.state();
        }
        void restore(FusionMask brush,ObjectLayers objects) {
            brush.restoreSnapshot(this.brush);objects.restore(this.objects);
        }
    }
    public static void main(String[] args) {
        FusionMask brush=new FusionMask(16,16);
        ObjectLayers objects=new ObjectLayers(16,16);
        EditHistory<State> history=new EditHistory<>(30);
        int pixel=8*16+8;
        expect(OcclusionMode.UNSELECTED.visibility(1,null,null,pixel),1,"initial full character");
        expect(OcclusionMode.MANUAL.visibility(1,objects.snapshot(),brush.snapshot(),pixel),1,"manual excludes automatic depth");
        history.record(new State(brush,objects));
        byte[] cup=new byte[256]; cup[pixel]=(byte)255;
        int id=objects.apply(ObjectLayers.NONE,cup,true);
        expect(OcclusionMode.MANUAL.visibility(0,objects.snapshot(),brush.snapshot(),pixel),0,"front item");
        expect(OcclusionMode.AUTOMATIC.visibility(0,objects.snapshot(),brush.snapshot(),pixel),1,"auto excludes manual");
        history.record(new State(brush,objects));
        objects.apply(id,cup,false);
        expect(OcclusionMode.MANUAL.visibility(1,objects.snapshot(),brush.snapshot(),pixel),1,"behind item");
        history.record(new State(brush,objects));
        brush.stroke(.53f,.53f,.53f,.53f,.5f,false);
        expect(OcclusionMode.MANUAL.visibility(0,objects.snapshot(),brush.snapshot(),pixel),0,"brush erase");
        expect(OcclusionMode.AUTOMATIC.visibility(0,objects.snapshot(),brush.snapshot(),pixel),1,"auto excludes brush");
        history.undo(new State(brush,objects)).restore(brush,objects);
        expect(OcclusionMode.MANUAL.visibility(1,objects.snapshot(),brush.snapshot(),pixel),1,"undo brush");
        history.undo(new State(brush,objects)).restore(brush,objects);
        expect(OcclusionMode.MANUAL.visibility(0,objects.snapshot(),brush.snapshot(),pixel),0,"undo layer ordering");
        history.undo(new State(brush,objects)).restore(brush,objects);
        check(objects.count()==0 && !brush.hasEdits(),"undo object creation");
        history.redo(new State(brush,objects)).restore(brush,objects);
        check(objects.count()==1 && (objects.get(id).relation(0)==ObjectLayers.Relation.FRONT),"redo object creation");
        history.redo(new State(brush,objects)).restore(brush,objects);
        check(!(objects.get(id).relation(0)==ObjectLayers.Relation.FRONT),"redo direction");
        history.redo(new State(brush,objects)).restore(brush,objects);
        check(brush.hasEdits(),"redo brush");
        history.record(new State(brush,objects));
        brush.clear();objects.clear();
        expect(OcclusionMode.MANUAL.visibility(1,objects.snapshot(),brush.snapshot(),pixel),1,"reset all");
        history.undo(new State(brush,objects)).restore(brush,objects);
        check(objects.count()==1&&brush.hasEdits(),"undo reset");
        history.record(new State(brush,objects));
        check(!history.canRedo(),"new edit drops redo");
        EditHistory<Integer> bounded=new EditHistory<>(30);
        for(int i=0;i<31;i++) bounded.record(i);
        int current=31;
        for(int i=30;i>=1;i--) {
            check(bounded.canUndo(),"30 steps");
            current=bounded.undo(current);
            check(current==i,"undo order");
        }
        check(!bounded.canUndo(),"history limit");
        System.out.println("OcclusionMode and unified history tests passed");
    }
}
