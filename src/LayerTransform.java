package com.lingying.heying;

/** Circular handle changes scale radially and angle tangentially about a fixed center. */
final class LayerTransform {
    static final class Value {
        final float width,angle;
        Value(float width,float angle){this.width=width;this.angle=angle;}
    }

    static Value dragHandle(float initialWidth,float initialAngle,float cx,float cy,
                            float downX,float downY,float x,float y,float minWidth,float maxWidth) {
        double sx=downX-cx,sy=downY-cy,dx=x-cx,dy=y-cy;
        double initialRadius=Math.hypot(sx,sy),radius=Math.hypot(dx,dy);
        if(initialRadius<1)return new Value(initialWidth,normalAngle(initialAngle));
        float width=Math.max(minWidth,Math.min(maxWidth,(float)(initialWidth*radius/initialRadius)));
        float angle=initialAngle;
        if(radius>=1)angle+=(float)Math.toDegrees(Math.atan2(dy,dx)-Math.atan2(sy,sx));
        return new Value(width,normalAngle(angle));
    }
    // Transform the layer about the moving midpoint of two fingers in screen pixels.
    static final class Pinch {
        final float x,y,width,angle;
        Pinch(float x,float y,float width,float angle){
            this.x=x;this.y=y;this.width=width;this.angle=angle;
        }
    }
    static Pinch pinch(float x,float y,float width,float angle,float ax,float ay,float bx,float by,
                       float u,float v,float s,float t,float min,float max){
        if(width<=0 || Math.hypot(bx-ax,by-ay)<1 || Math.hypot(s-u,t-v)<1)
            return new Pinch(x,y,width,angle);
        Value next=dragHandle(width,angle,0,0,bx-ax,by-ay,s-u,t-v,min,max);
        double a=Math.toRadians(next.angle-angle),scale=next.width/width;
        double dx=(x-(ax+bx)*.5)*scale,dy=(y-(ay+by)*.5)*scale;
        return new Pinch((float)((u+s)*.5+Math.cos(a)*dx-Math.sin(a)*dy),
                (float)((v+t)*.5+Math.sin(a)*dx+Math.cos(a)*dy),next.width,next.angle);
    }

    private static float fit(float x,float edge,float size){
        return Math.max(edge,Math.min(x,size-edge));
    }
    // Keep the two corner controls reachable, even when the sticker extends off screen.
    static void handles(float width,float height,float density,float cx,float cy,
                        float halfW,float halfH,float degrees,float[] scale,float[] remove){
        double a=Math.toRadians(degrees);
        float dx=(float)(Math.cos(a)*halfW-Math.sin(a)*halfH);
        float dy=(float)(Math.sin(a)*halfW+Math.cos(a)*halfH);
        float length=(float)Math.hypot(dx,dy);
        if(length>0&&length<32*density){
            float factor=32*density/length;
            dx*=factor;dy*=factor;
        }
        float edge=Math.min(18*density,Math.min(width,height)/2f);
        place(scale,cx+dx,cy+dy,cx,cy,width,height,edge,density,null);
        place(remove,cx-dx,cy-dy,cx,cy,width,height,edge,density,scale);
    }

    private static void place(float[] out,float x,float y,float cx,float cy,float width,float height,
                              float edge,float density,float[] other){
        float tx=fit(x,edge,width),ty=fit(y,edge,height);
        out[0]=tx;out[1]=ty;
        if(Math.hypot(tx-cx,ty-cy)>=27*density &&
                (other==null||Math.hypot(tx-other[0],ty-other[1])>=46*density))return;
        // Find the nearest free spot when clamping would overlap the other control or the pivot.
        double best=Double.POSITIVE_INFINITY;
        for(int i=0;i<(other==null?16:32);i++){
            if(i==16&&best<Double.POSITIVE_INFINITY)break;
            double angle=(i%16)*Math.PI/8;
            float reach=(other==null?36:(i<16?56:92))*density;
            float px=fit(cx+(float)Math.cos(angle)*reach,edge,width);
            float py=fit(cy+(float)Math.sin(angle)*reach,edge,height);
            if(Math.hypot(px-cx,py-cy)<27*density)continue;
            if(other!=null&&Math.hypot(px-other[0],py-other[1])<46*density)continue;
            double distance=Math.hypot(px-tx,py-ty);
            if(distance<best){best=distance;out[0]=px;out[1]=py;}
        }
    }

    // Relative inverse depth has an unknown offset. Limit the visual correction
    // to a single drag, and ignore small changes from the depth estimator.
    static float perspectiveRatio(float origin, float destination) {
        if (!Float.isFinite(origin) || !Float.isFinite(destination)) return 1f;
        float delta = destination - origin;
        float magnitude = Math.max(0f, Math.abs(delta) - .025f);
        float adjustment = Math.min(.32f, magnitude * 1.2f);
        return 1f + Math.copySign(adjustment, delta);
    }

    static float normalAngle(float angle){
        if(!Float.isFinite(angle))return 0;
        angle%=360f;
        if(angle>180)angle-=360;
        if(angle<-180)angle+=360;
        return angle;
    }
}

