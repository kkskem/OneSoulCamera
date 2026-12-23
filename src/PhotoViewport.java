package com.lingying.heying;

/** A viewing transform only. All editing coordinates remain normalized to the full photo. */
final class PhotoViewport {
    static final float MAX_ZOOM = 8f;
    private final float photoWidth, photoHeight;
    private float viewWidth, viewHeight;
    private float scale = 1f;
    private float centerX = .5f, centerY = .5f;

    PhotoViewport(int width,int height) {
        if(width<=0||height<=0) throw new IllegalArgumentException("photo dimensions");
        photoWidth=width; photoHeight=height;
    }

    void resize(int width,int height) {
        if(width<=0||height<=0)return;
        viewWidth=width; viewHeight=height;
        constrain();
    }

    float zoom() { return scale; }
    float width() { return photoWidth*fitScale()*scale; }
    float height() { return photoHeight*fitScale()*scale; }
    float left() { return viewWidth/2f-centerX*width(); }
    float top() { return viewHeight/2f-centerY*height(); }
    float right() { return left()+width(); }
    float bottom() { return top()+height(); }
    float photoX(float x) { return width()>0 ? (x-left())/width() : .5f; }
    float photoY(float y) { return height()>0 ? (y-top())/height() : .5f; }
    float screenX(float x) { return left()+x*width(); }
    float screenY(float y) { return top()+y*height(); }
    boolean contains(float x,float y) {
        return width()>0 && height()>0 && x>=left() && x<=right() && y>=top() && y<=bottom();
    }

    void reset() { scale=1f; centerX=.5f; centerY=.5f; }

    void pan(float dx,float dy) {
        if(width()<=0||height()<=0)return;
        centerX-=dx/width();
        centerY-=dy/height();
        constrain();
    }

    /** Keep the photo point under the previous gesture center under its new center. */
    void transform(float previousX,float previousY,float currentX,float currentY,float factor) {
        if(width()<=0||height()<=0||!Float.isFinite(factor)||factor<=0)return;
        float anchorX=photoX(previousX),anchorY=photoY(previousY);
        scale=clamp(scale*factor,1f,MAX_ZOOM);
        centerX=anchorX-(currentX-viewWidth/2f)/width();
        centerY=anchorY-(currentY-viewHeight/2f)/height();
        constrain();
    }

    private float fitScale() {
        return Math.min(viewWidth/photoWidth,viewHeight/photoHeight);
    }

    private void constrain() {
        float w=width(), h=height();
        centerX=w<=viewWidth||w==0 ? .5f : clamp(centerX,viewWidth/(2*w),1-viewWidth/(2*w));
        centerY=h<=viewHeight||h==0 ? .5f : clamp(centerY,viewHeight/(2*h),1-viewHeight/(2*h));
    }

    private static float clamp(float value,float low,float high) {
        return Math.max(low,Math.min(high,value));
    }
}
