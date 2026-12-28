package com.lingying.heying;

/** Camera positions are independent for the four oriented frames. A photo never writes here. */
final class Composition {
    static String key(String id, boolean landscape, int aspect) {
        // RC3 replaced the full-width N04 close-up with a portrait. Retain the
        // favourite and layer ID without inheriting the old crop in any frame.
        if ("b:n04.png".equals(id)) id += "_v2";
        return "frame_" + (landscape ? "h_" : "v_") + aspect + "_" + id;
    }
    // Only used on the first switch to an unseen frame. Keep the subject's relative height
    // and centre, and fit the rotated bounding box if it would run out of the new frame.
    static float[] fit(float x,float y,float width,float angle,float bitmapAspect,
                       float fromRatio,float toRatio) {
        double a=Math.toRadians(angle);
        float cos=(float)Math.abs(Math.cos(a)), sin=(float)Math.abs(Math.sin(a));
        float dx=cos+sin*bitmapAspect, dy=(sin+cos*bitmapAspect)*toRatio;
        float w=Math.min(width*fromRatio/toRatio,Math.min(1f/dx,1f/dy));
        return new float[]{inside(x,dx*w/2),inside(y,dy*w/2),w};
    }
    private static float inside(float v,float half) {
        return Math.max(half,Math.min(1f-half,v));
    }
    static int[] decodedSize(int w,int h,int side,long pixels) {
        if(w<=0||h<=0||side<1||pixels<1)throw new IllegalArgumentException("Image size");
        double scale=Math.min(1d,Math.min((double)side/Math.max(w,h),Math.sqrt(pixels/((double)w*h))));
        return new int[]{Math.max(1,(int)(scale*w)),Math.max(1,(int)(scale*h))};
    }
}
