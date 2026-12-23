package com.lingying.heying;

final class PoseFit {
    // Keep the bottom of a seated portrait near the far side of the table.
    static float[] table(String id,float ratio,float aspect,float maxWidth) {
        boolean cropped="b:table01.png".equals(id)||"b:table02.png".equals(id)||"b:table06.png".equals(id);
        float width=Math.min(maxWidth,Math.min(.94f,.58f/(ratio*aspect)));
        float height=width*ratio*aspect;
        float top=cropped?0f:Math.max(.025f,.62f-height);
        return new float[]{width,top+height*.5f};
    }
    // Preserve the longest visible dimension across portrait and landscape poses.
    static float width(float fraction,int oldW,int oldH,int newW,int newH) {
        if(oldW<=0||oldH<=0||newW<=0||newH<=0)return fraction;
        return fraction*(Math.max(oldW,oldH)/(float)oldW)*(newW/(float)Math.max(newW,newH));
    }
}
