package com.lingying.heying;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A scene object shares one segmentation mask, with independent member relations. */
final class ObjectLayers {
    static final int NONE = -1;
    static final int ALL = -1;
    enum Relation { UNSET, FRONT, BACK, MIXED }

    static final class Layer {
        final int id;
        final byte[] mask;
        private final Relation[] relations;
        private final int[] ranks;

        Layer(int id, byte[] mask, Relation[] relations, int[] ranks) {
            this.id=id;
            this.mask=mask;
            this.relations=relations;
            this.ranks=ranks;
        }

        Relation relation(int member) {
            if(member!=ALL) return relations[member];
            Relation first=relations[0];
            for(Relation relation:relations) if(relation!=first) return Relation.MIXED;
            return first;
        }
    }

    static final class State {
        private final List<Layer> layers;
        private final int nextId, nextRank;
        State(List<Layer> layers, int nextId, int nextRank) {
            this.layers=new ArrayList<>(layers);
            this.nextId=nextId;
            this.nextRank=nextRank;
        }
    }

    static final class Snapshot {
        final byte[] front, back;
        Snapshot(byte[] front,byte[] back) { this.front=front;this.back=back; }
        float occlusion(int i,float auto) {
            float f=(front[i]&255)/255f,b=(back[i]&255)/255f;
            return FusionMask.clamp(f+auto*(1-f-b),0,1);
        }
    }

    final int width,height;
    private final int memberCount;
    private final List<Layer> layers=new ArrayList<>();
    private int nextId=1,nextRank=1;
    private Snapshot[] snapshots;

    ObjectLayers(int width,int height) { this(width,height,1); }
    ObjectLayers(int width,int height,int memberCount) {
        if(memberCount<1)throw new IllegalArgumentException("member count");
        this.width=width;
        this.height=height;
        this.memberCount=memberCount;
        rebuild();
    }

    Snapshot snapshot() { return snapshots[0]; }
    Snapshot[] snapshots() { return snapshots.clone(); }
    State state() { return new State(layers,nextId,nextRank); }
    void restore(State state) {
        layers.clear();
        layers.addAll(state.layers);
        nextId=state.nextId;
        nextRank=state.nextRank;
        rebuild();
    }
    int count() { return layers.size(); }
    Layer get(int id) {
        for(Layer layer:layers) if(layer.id==id) return layer;
        return null;
    }
    Layer hit(float x,float y) {
        int ix=Math.min(width-1,Math.max(0,(int)(x*width)));
        int iy=Math.min(height-1,Math.max(0,(int)(y*height)));
        for(int i=layers.size()-1;i>=0;i--) {
            Layer layer=layers.get(i);
            if((layer.mask[iy*width+ix]&255)>127) return layer;
        }
        return null;
    }

    int apply(int id,byte[] mask,boolean front) {
        return apply(id,mask,ALL,front);
    }
    int apply(int id,byte[] mask,int member,boolean inFront) {
        if(mask.length!=width*height) throw new IllegalArgumentException("mask size");
        if(member<ALL||member>=memberCount)throw new IllegalArgumentException("member");
        Layer old=get(id);
        if(old==null) id=nextId++;
        Relation[] relations=old==null?new Relation[memberCount]:old.relations.clone();
        int[] ranks=old==null?new int[memberCount]:old.ranks.clone();
        if(old==null) Arrays.fill(relations,Relation.UNSET);
        int rank=nextRank++;
        for(int i=0;i<memberCount;i++) {
            if(member!=ALL&&i!=member)continue;
            relations[i]=inFront?Relation.FRONT:Relation.BACK;
            ranks[i]=rank;
        }
        // Refining an object replaces its shared mask, while preserving other members' relations and order.
        removeInternal(id);
        layers.add(new Layer(id,mask,relations,ranks));
        rebuild();
        return id;
    }

    void remove(int id) { removeInternal(id);rebuild(); }
    void remove(int id,int member) {
        if(member==ALL) { remove(id);return; }
        Layer old=get(id);
        if(old==null||old.relation(member)==Relation.UNSET)return;
        Relation[] relations=old.relations.clone();
        int[] ranks=old.ranks.clone();
        relations[member]=Relation.UNSET;
        ranks[member]=0;
        Layer replacement=new Layer(id,old.mask,relations,ranks);
        int position=layers.indexOf(old);
        if(replacement.relation(ALL)==Relation.UNSET)layers.remove(position);
        else layers.set(position,replacement);
        rebuild();
    }
    void clear(){layers.clear();rebuild();}
    private void removeInternal(int id) {
        for(int i=0;i<layers.size();i++) if(layers.get(i).id==id){layers.remove(i);return;}
    }

    private void rebuild() {
        Snapshot[] updated=new Snapshot[memberCount];
        List<List<Layer>> ordered=new ArrayList<>();
        for(int member=0;member<memberCount;member++) {
            final int target=member;
            List<Layer> active=new ArrayList<>();
            for(Layer layer:layers)if(layer.relation(member)!=Relation.UNSET)active.add(layer);
            active.sort(Comparator.comparingInt(layer -> layer.ranks[target]));
            ordered.add(active);
            // Identical relations reuse one immutable snapshot, including global edits.
            for(int other=0;other<member;other++) {
                if(!active.equals(ordered.get(other)))continue;
                boolean identical=true;
                for(Layer layer:active)if(layer.relation(member)!=layer.relation(other)){identical=false;break;}
                if(identical){updated[member]=updated[other];break;}
            }
            if(updated[member]!=null)continue;
            byte[] front=new byte[width*height],back=new byte[width*height];
            for(Layer layer:active) {
                boolean inFront=layer.relation(member)==Relation.FRONT;
                for(int i=0;i<front.length;i++) {
                    int alpha=layer.mask[i]&255;
                    if(alpha==0) continue;
                    int remaining=255-alpha;
                    front[i]=(byte)(((front[i]&255)*remaining+127)/255+(inFront?alpha:0));
                    back[i]=(byte)(((back[i]&255)*remaining+127)/255+(inFront?0:alpha));
                }
            }
            updated[member]=new Snapshot(front,back);
        }
        snapshots=updated;
    }
}
