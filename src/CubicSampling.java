package com.lingying.heying;

/** Separable 2x Catmull-Rom interpolation at pixel centres. Inputs to
 * quarter() are premultiplied ARGB; clamp lobes at hard, transparent edges. */
final class CubicSampling {
    // Legacy photographic cutouts only. New preprocessed cutouts, Q illustrations and
    // user imports must never receive a second sharpening pass.
    static boolean enhanceDetail(String id, int sourceWidth, float renderedWidth) {
        return renderedWidth >= 1.5f * sourceWidth &&
                id.matches("b:(nailin|live(0[1-9]|1[0-7])|full0[1-7]|table0[1-6]|xinyi0[1-6]|sinuo0[2-7])\\.png");
    }

    private static int luma(int p) {
        return ((p>>16&255) + 2*(p>>8&255) + (p&255) + 2) >> 2;
    }

    /** Apply a small luminance correction before interpolation. Read unmodified
     * neighbouring rows so the filter is symmetric and cannot feed back into itself. */
    static void detailRow(int[] top, int[] mid, int[] bottom, int[] out) {
        System.arraycopy(mid,0,out,0,mid.length);
        for (int x=1; x<mid.length-1; x++) {
            int p=mid[x], a=mid[x-1], b=mid[x+1], c=top[x], d=bottom[x];
            int opaque=p & a & b & c & d & top[x-1] & top[x+1] & bottom[x-1] & bottom[x+1];
            if ((opaque>>>24)!=255) continue;

            int left=luma(a), right=luma(b), up=luma(c), down=luma(d);
            int low=Math.min(Math.min(left,right),Math.min(up,down));
            int high=Math.max(Math.max(left,right),Math.max(up,down));
            if (high-low<20) continue; // Flat shading or compression noise.
            int diff=4*luma(p)-left-right-up-down;
            if (Math.abs(diff)<28) continue;
            int shift=Math.min(5,(Math.abs(diff)-12)/16);
            if (diff<0) shift=-shift;

            // Limit a shared RGB shift by the available headroom of *each*
            // channel. Preserve hue and avoid light/dark rings on hard outlines.
            for (int bit=0; bit<=16 && shift!=0; bit+=8) {
                int v=p>>bit&255, l=a>>bit&255, r=b>>bit&255, u=c>>bit&255, t=d>>bit&255;
                if (shift>0) {
                    int ceiling=Math.max(Math.max(l,r),Math.max(u,t));
                    shift=Math.min(shift,Math.max(0,ceiling-v));
                } else {
                    int floor=Math.min(Math.min(l,r),Math.min(u,t));
                    shift=Math.max(shift,Math.min(0,floor-v));
                }
            }
            out[x]=p+shift*0x010101;
        }
    }

    static int channel(int a,int b,int c,int d) {
        int value=(-9*a+111*b+29*c-3*d+64)>>7;
        return Math.max(Math.min(b,c), Math.min(Math.max(b,c),value));
    }
    static int quarter(int a,int b,int c,int d) {
        int alpha=channel(a>>>24,b>>>24,c>>>24,d>>>24);
        int r=channel(a>>16&255,b>>16&255,c>>16&255,d>>16&255);
        int g=channel(a>>8&255,b>>8&255,c>>8&255,d>>8&255);
        int blue=channel(a&255,b&255,c&255,d&255);
        return alpha<<24 | Math.min(r,alpha)<<16 | Math.min(g,alpha)<<8 | Math.min(blue,alpha);
    }
    static int premultiply(int p){
        int a=p>>>24;
        if(a==255)return p;
        return a<<24 | ((p>>16&255)*a+127)/255<<16 |
               ((p>>8&255)*a+127)/255<<8 | ((p&255)*a+127)/255;
    }
    static int straight(int p){
        int a=p>>>24;
        if(a==0||a==255)return p;
        return a<<24 | ((p>>16&255)*255+a/2)/a<<16 |
               ((p>>8&255)*255+a/2)/a<<8 | ((p&255)*255+a/2)/a;
    }
    static void expandRow(int[] row,int[] target){
        int w=row.length;
        for(int x=0;x<w;x++)row[x]=premultiply(row[x]);
        for(int x=0;x<w;x++){
            int prev=row[Math.max(0,x-1)],next=row[Math.min(w-1,x+1)];
            target[x*2]=quarter(next,row[x],prev,row[Math.max(0,x-2)]);
            target[x*2+1]=quarter(prev,row[x],next,row[Math.min(w-1,x+2)]);
        }
    }
}
