package com.lingying.heying;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import java.util.Map;
import java.util.HashMap;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ordered independent virtual character layers, shared coordinates for capture and preview. */
public class OverlayView extends View {
    public interface OnFocusTapListener { void onFocusTap(float x,float y); }
    public interface OnTransformListener { void onTransformChanged(); }
    public interface OnSelectionListener { void onSelectionChanged(String assetId); }
    public static final float MIN_WIDTH_FRACTION=.05f, MAX_WIDTH_FRACTION=3f;

    public static final class State {
        public final String assetId;
        public final Bitmap bitmap;
        public final float cx,cy,widthFraction,rotation;
        public final boolean flipX;
        public State(String assetId,Bitmap bitmap,float cx,float cy,float widthFraction,boolean flipX,float rotation) {
            this.assetId=assetId;this.bitmap=bitmap;
            this.cx=clamp(cx,0,1);this.cy=clamp(cy,0,1);
            this.widthFraction=clamp(widthFraction,MIN_WIDTH_FRACTION,MAX_WIDTH_FRACTION);
            this.flipX=flipX;this.rotation=normalAngle(rotation);
        }
        public State(Bitmap bitmap,float cx,float cy,float widthFraction,boolean flipX) {
            this("",bitmap,cx,cy,widthFraction,flipX,0);
        }
        State with(float cx,float cy,float width,boolean flip,float rotation) {
            return new State(assetId,bitmap,cx,cy,width,flip,rotation);
        }
    }

    private final List<State> layers=new ArrayList<>();
    private String selectedId;
    private OnTransformListener listener;
    private OnSelectionListener selectionListener;
    private OnFocusTapListener focusListener;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Paint selectionPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] handleLocation=new float[2],removeLocation=new float[2];
    private boolean removePressed;
    private final int touchSlop;
    private final float density;
    private boolean moved,gestureActive,selectionVisible,handleDragging,startedOnBlank;
    private State handleStart,pinchStart;
    private float ax,ay,bx,by;
    private int firstId,secondId;
    private String gestureId;
    private float lastX,lastY,downX,downY;

    public OverlayView(Context context){this(context,null);}
    public OverlayView(Context context,AttributeSet attrs) {
        super(context,attrs);
        touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();
        density=getResources().getDisplayMetrics().density;
        selectionPaint.setColor(0xFFB797DC);
        selectionPaint.setStrokeWidth(1.5f*density);
        selectionPaint.setStyle(Paint.Style.STROKE);
        selectionPaint.setPathEffect(new DashPathEffect(new float[]{6*density,4*density},0));
        setFocusable(true);
    }

    public void setOnTransformListener(OnTransformListener listener){this.listener=listener;}
    public void setOnSelectionListener(OnSelectionListener listener){selectionListener=listener;}
    public void setOnFocusTapListener(OnFocusTapListener listener){focusListener=listener;}
    public List<State> snapshots(){return Collections.unmodifiableList(new ArrayList<>(layers));}
    public State snapshot(){return find(selectedId);}
    public Bitmap getBitmap(){State s=snapshot();return s==null?null:s.bitmap;}
    public int count(){return layers.size();}
    public String selectedId(){return selectedId;}
    public State find(String id) {
        if(id!=null)for(State s:layers)if(id.equals(s.assetId))return s;
        return null;
    }
    private int indexOf(String id) {
        if(id!=null)for(int i=0;i<layers.size();i++)if(id.equals(layers.get(i).assetId))return i;
        return -1;
    }
    public boolean select(String id) {
        if(find(id)==null)return false;
        selectionVisible=true;
        if(!id.equals(selectedId)) {
            selectedId=id;
            if(selectionListener!=null)selectionListener.onSelectionChanged(id);
        }
        invalidate();
        return true;
    }
    public boolean replaceSelection(State replacement) {
        int index=indexOf(selectedId);
        if(index<0 || replacement.bitmap==null || find(replacement.assetId)!=null)return false;
        masks.remove(selectedId);references.remove(selectedId);
        layers.set(index,replacement);
        return select(replacement.assetId);
    }
    public void add(State state) {
        if(state.bitmap==null||find(state.assetId)!=null)return;
        layers.add(state);
        select(state.assetId);
        invalidate();
    }
    /** The caller retains bitmap ownership until capture/editor references are finished. */
    public State remove(String id) {
        int index=indexOf(id);
        if(index<0)return null;
        State removed=layers.remove(index);
        masks.remove(id);references.remove(id);
        if(id.equals(selectedId)) {
            selectedId=layers.isEmpty()?null:layers.get(Math.min(index,layers.size()-1)).assetId;
            selectionVisible=selectedId!=null;
            if(selectionListener!=null)selectionListener.onSelectionChanged(selectedId);
        }
        invalidate();
        return removed;
    }
    public void clear() {
        clearDepth();cancelTransform();
        layers.clear();selectedId=null;selectionVisible=false;
        if(selectionListener!=null)selectionListener.onSelectionChanged(null);
        invalidate();
    }
    public boolean moveSelected(int direction) {
        int index=indexOf(selectedId),next=index+direction;
        if(index<0||next<0||next>=layers.size())return false;
        Collections.swap(layers,index,next);
        notifyChanged();invalidate();return true;
    }
    public void setState(float cx,float cy,float width,boolean flip) {
        State state=snapshot();if(state!=null)setState(state.assetId,cx,cy,width,flip,state.rotation);
    }
    public void setState(String id,float cx,float cy,float width,boolean flip,float rotation) {
        int index=indexOf(id);
        if(index<0)return;
        State updated = layers.get(index).with(cx,cy,width,flip,rotation);
        layers.set(index, updated);
        if (depth != null && !references.containsKey(id)) {
            boolean hadMask = hasMask(id);
            updateMask(updated);
            if (hadMask != hasMask(id) && depthChange != null) depthChange.run();
        }
        invalidate();
    }
    public void toggleFlip() {
        State state=snapshot();
        if(state!=null){setState(state.assetId,state.cx,state.cy,state.widthFraction,!state.flipX,state.rotation);notifyChanged();}
    }
    public void setRotation(float angle) {
        State state=snapshot();
        if(state!=null){setState(state.assetId,state.cx,state.cy,state.widthFraction,state.flipX,angle);notifyChanged();}
    }
    private void notifyChanged(){if(listener!=null)listener.onTransformChanged();}

    interface PlaneSampler {
        float sample(State state,float[] data,int width,int height);
    }
    private PlaneSampler planeSampler;
    void setPlaneSampler(PlaneSampler sampler) { planeSampler=sampler; }
    private float supportPlane(State state,float[] map,int width,int height) {
        return planeSampler==null ? Float.NaN : planeSampler.sample(state,map,width,height);
    }
    void cancelTransform() {
        gestureActive=removePressed=moved=handleDragging=false;
        gestureId=null;handleStart=pinchStart=dragStart=null;dragMap=null;
        invalidate();
    }
    void resizeSelected(float fraction) {
        State state = snapshot();
        if (state == null || getWidth() == 0 || getHeight() == 0) return;
        float aspect = (float) state.bitmap.getHeight() / state.bitmap.getWidth();
        float width = Math.min(.95f, fraction * getHeight() / (aspect * getWidth()));
        float change = (state.widthFraction - width) * getWidth() * aspect * .495f;
        double angle = Math.toRadians(state.rotation);
        float x = state.cx - (float) Math.sin(angle) * change / getWidth();
        float y = state.cy + (float) Math.cos(angle) * change / getHeight();
        float halfHeight = width * getWidth() * aspect / getHeight() / 2;
        setState(state.assetId, clamp(x, width/2, 1-width/2),
                clamp(y, halfHeight, 1-halfHeight), width, state.flipX, state.rotation);
        notifyChanged();
    }

    private Runnable depthChange;
    void setDepthChangeListener(Runnable listener) { depthChange = listener; }
    private final Map<String, PointF> references = new HashMap<>();
    private int[] maskPixels;
    private final Map<String,Bitmap> masks = new HashMap<>();
    private final Paint cut = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float[] depth;
    private int mw, mh;
    private OnFocusTapListener picker;

    void pickReference(OnFocusTapListener callback) {
        picker = callback;
        invalidate();
    }

    boolean hasDepth() { return depth != null; }
    boolean hasMask(String id) { return masks.containsKey(id); }

    void clearDepth() {
        dragMap = null;
        references.clear();
        depth = null;
        masks.clear();
        invalidate();
    }

    void setDepth(float[] map, int width, int height, Map<String,PointF> points) {
        depth = map;
        mw = width;
        mh = height;
        updateMasks(points);
    }

    void updateMasks(Map<String,PointF> points) {
        references.clear();
        references.putAll(points);
        if (depth == null) return;
        masks.keySet().removeIf(id -> find(id) == null);
        if (maskPixels == null || maskPixels.length != depth.length) maskPixels = new int[depth.length];
        for (State state : layers) updateMask(state);
        invalidate();
    }

    private void updateMask(State state) {
        PointF point = references.get(state.assetId);
        float plane = point == null ? supportPlane(state, depth, mw, mh)
                : FusionMask.referencePlane(depth, mw, mh, point.x, point.y, false);
        if (!Float.isFinite(plane)) {
            masks.remove(state.assetId);
            return;
        }
        for (int i = 0; i < maskPixels.length; i++) {
            maskPixels[i] = Math.round(255 * FusionMask.automatic(depth[i], plane, 0)) << 24;
        }
        Bitmap mask = masks.get(state.assetId);
        if (mask == null || mask.getWidth() != mw || mask.getHeight() != mh) {
            mask = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
            masks.put(state.assetId, mask);
        }
        mask.setPixels(maskPixels, 0, mw, 0, 0, mw, mh);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (picker != null) return;
        for (State state : layers) {
            Bitmap mask = masks.get(state.assetId);
            if (mask != null) canvas.saveLayer(null, null);
            drawState(canvas, state, getWidth(), getHeight(), paint);
            if (mask != null) {
                cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                canvas.drawBitmap(mask, null, new RectF(0,0,getWidth(),getHeight()), cut);
                canvas.restore();
            }
        }
        State selected=snapshot();
        if(isEnabled()&&selectionVisible&&selected!=null) {
            float w=selected.widthFraction*getWidth();
            float h=w*selected.bitmap.getHeight()/selected.bitmap.getWidth();
            canvas.save();
            canvas.translate(selected.cx*getWidth(),selected.cy*getHeight());
            canvas.rotate(selected.rotation);
            canvas.drawRect(-w/2,-h/2,w/2,h/2,selectionPaint);
            canvas.restore();
            locateHandles(selected);
            drawHandle(canvas);
            drawRemove(canvas);
        }
    }

    private void locateHandles(State s) {
        float halfW=s.widthFraction*getWidth()/2f;
        float halfH=halfW*s.bitmap.getHeight()/s.bitmap.getWidth();
        LayerTransform.handles(getWidth(),getHeight(),density,s.cx*getWidth(),s.cy*getHeight(),
                halfW,halfH,s.rotation,handleLocation,removeLocation);
    }

    private void drawRemove(Canvas canvas){
        float x=removeLocation[0],y=removeLocation[1],r=13*density,d=4.6f*density;
        handlePaint.setStyle(Paint.Style.FILL);
        handlePaint.setColor(removePressed&&!moved?0xFFFFD4DF:0xFFFFF6F6);
        canvas.drawCircle(x,y,r,handlePaint);
        handlePaint.setStyle(Paint.Style.STROKE);
        handlePaint.setColor(0xFFBE456B);
        handlePaint.setStrokeWidth(1.5f*density);
        canvas.drawCircle(x,y,r,handlePaint);
        handlePaint.setStrokeWidth(2.2f*density);
        handlePaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(x-d,y-d,x+d,y+d,handlePaint);
        canvas.drawLine(x-d,y+d,x+d,y-d,handlePaint);
    }

    private void drawHandle(Canvas canvas) {
        float x=handleLocation[0],y=handleLocation[1],r=13*density;
        handlePaint.setStyle(Paint.Style.FILL);handlePaint.setColor(0xFFFFFAF2);
        canvas.drawCircle(x,y,r,handlePaint);
        handlePaint.setStyle(Paint.Style.STROKE);handlePaint.setColor(0xFF9979C5);handlePaint.setStrokeWidth(1.4f*density);
        canvas.drawCircle(x,y,r,handlePaint);
        canvas.save();canvas.translate(x,y);
        handlePaint.setStrokeWidth(2.2f*density);handlePaint.setStrokeCap(Paint.Cap.ROUND);
        float s=6*density,k=4*density;
        canvas.drawLine(-s,-s,s,s,handlePaint);
        canvas.drawLine(-s,-s,-s+k,-s,handlePaint);
        canvas.drawLine(-s,-s,-s,-s+k,handlePaint);
        canvas.drawLine(s,s,s-k,s,handlePaint);
        canvas.drawLine(s,s,s,s-k,handlePaint);
        canvas.restore();
    }

    private boolean touches(float x,float y,float[] location) {
        return Math.hypot(x-location[0],y-location[1])<=22*density;
    }

    public static RectF bounds(State state,float frameW,float frameH) {
        float w=state.widthFraction*frameW,h=w*state.bitmap.getHeight()/state.bitmap.getWidth();
        RectF result=new RectF(-w/2,-h/2,w/2,h/2);
        Matrix rotation=new Matrix();rotation.setRotate(state.rotation);
        rotation.mapRect(result);result.offset(state.cx*frameW,state.cy*frameH);return result;
    }
    public static void drawState(Canvas canvas,State s,float frameW,float frameH,Paint paint) {
        if(s==null||s.bitmap==null||frameW<=0||frameH<=0)return;
        float w=s.widthFraction*frameW,h=w*s.bitmap.getHeight()/s.bitmap.getWidth();
        canvas.save();
        canvas.translate(s.cx*frameW,s.cy*frameH);
        canvas.rotate(s.rotation);
        if(s.flipX)canvas.scale(-1,1);
        canvas.drawBitmap(s.bitmap,null,new RectF(-w/2,-h/2,w/2,h/2),paint);
        canvas.restore();
    }
    public static void drawState(Canvas canvas,Bitmap bmp,float cx,float cy,float width,boolean flip,
                                 float frameW,float frameH,Paint paint) {
        if(bmp!=null)drawState(canvas,new State(bmp,cx,cy,width,flip),frameW,frameH,paint);
    }

    private String hit(float x,float y) {
        for(int i=layers.size()-1;i>=0;i--) {
            State s=layers.get(i);
            float dw=s.widthFraction*getWidth(),dh=dw*s.bitmap.getHeight()/s.bitmap.getWidth();
            if(dw<=0||dh<=0)continue;
            double angle=Math.toRadians(s.rotation);
            float dx=x-s.cx*getWidth(),dy=y-s.cy*getHeight();
            float localX=(float)(Math.cos(angle)*dx+Math.sin(angle)*dy);
            float localY=(float)(-Math.sin(angle)*dx+Math.cos(angle)*dy);
            if(s.flipX)localX=-localX;
            float u=localX/dw+.5f,v=localY/dh+.5f;
            if(u<0||u>=1||v<0||v>=1)continue;
            int px=Math.min(s.bitmap.getWidth()-1,(int)(u*s.bitmap.getWidth()));
            int py=Math.min(s.bitmap.getHeight()-1,(int)(v*s.bitmap.getHeight()));
            if(Color.alpha(s.bitmap.getPixel(px,py))>24)return s.assetId;
        }
        return null;
    }
    private boolean perspective;
    private State dragStart;
    private float[] dragMap;
    private float startPlane;
    private int dragWidth, dragHeight;

    boolean perspectiveEnabled() { return perspective; }

    void setPerspective(boolean enabled) {
        perspective = enabled;
    }

    private void startPerspective() {
        dragMap = null;
        dragStart = find(gestureId);
        if (!perspective || handleDragging || dragStart == null || depth == null ||
                references.containsKey(gestureId)) return;
        startPlane = supportPlane(dragStart, depth, mw, mh);
        if (Float.isFinite(startPlane)) {
            dragMap = depth;
            dragWidth = mw;
            dragHeight = mh;
        }
    }

    private void pan(float x,float y) {
        if (dragMap != null && getWidth() > 0 && getHeight() > 0) {
            // Compare both positions in the same map, even if inference finishes mid-drag.
            State target = dragStart.with(dragStart.cx + (x-downX)/getWidth(),
                    dragStart.cy + (y-downY)/getHeight(), dragStart.widthFraction,
                    dragStart.flipX, dragStart.rotation);
            float plane = supportPlane(target, dragMap, dragWidth, dragHeight);
            float ratio = LayerTransform.perspectiveRatio(startPlane, plane);
            float width = clamp(target.widthFraction * ratio, MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION);
            float delta = (target.widthFraction - width) * getWidth() * .495f *
                    target.bitmap.getHeight() / target.bitmap.getWidth();
            double angle = Math.toRadians(target.rotation);
            setState(gestureId, target.cx - (float)Math.sin(angle)*delta/getWidth(),
                    target.cy + (float)Math.cos(angle)*delta/getHeight(), width, target.flipX, target.rotation);
            return;
        }
        State s=find(gestureId);
        if(s!=null&&getWidth()>0&&getHeight()>0)setState(s.assetId,s.cx+(x-lastX)/getWidth(),
                s.cy+(y-lastY)/getHeight(),s.widthFraction,s.flipX,s.rotation);
        lastX=x;lastY=y;
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(!isEnabled())return false;
        float x=event.getX(),y=event.getY();
        if (picker != null) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = x;
                downY = y;
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP &&
                    Math.hypot(x-downX,y-downY) <= touchSlop && x>=0 && x<getWidth() && y>=0 && y<getHeight()) {
                picker.onFocusTap(x,y);
            }
            return true;
        }
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                gestureActive=true;moved=false;pinchStart=null;
                downX=lastX=x;downY=lastY=y;
                State active=selectionVisible?snapshot():null;
                if(active!=null)locateHandles(active);
                handleDragging=active!=null&&touches(x,y,handleLocation);
                removePressed=active!=null&&!handleDragging&&touches(x,y,removeLocation);
                if(removePressed)invalidate();
                handleStart=handleDragging?snapshot():null;
                String target=(handleDragging||removePressed)?selectedId:hit(x,y);
                startedOnBlank=target==null;
                gestureId=target;
                if(gestureId!=null&&!removePressed)select(gestureId);
                if(!removePressed)startPerspective();
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragMap=null;dragStart=null;
                if(!gestureActive || event.getPointerCount()!=2)return true;
                if(removePressed){
                    removePressed=false;gestureActive=false;invalidate();return true;
                }
                handleDragging=false;handleStart=null;
                ax=event.getX(0);ay=event.getY(0);bx=event.getX(1);by=event.getY(1);
                if(gestureId==null)gestureId=hit(bx,by);
                if(gestureId==null && selectionVisible)gestureId=selectedId;
                pinchStart=find(gestureId);
                if(pinchStart==null || Math.hypot(bx-ax,by-ay)<touchSlop*2){
                    pinchStart=null;gestureActive=false;return true;
                }
                firstId=event.getPointerId(0);secondId=event.getPointerId(1);
                select(gestureId);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!gestureActive)return true;
                if(pinchStart!=null){
                    int i=event.findPointerIndex(firstId),j=event.findPointerIndex(secondId);
                    if(i<0||j<0||getWidth()==0||getHeight()==0)return true;
                    float u=event.getX(i),v=event.getY(i),s=event.getX(j),t=event.getY(j);
                    if(!moved && Math.max(Math.hypot(u-ax,v-ay),Math.hypot(s-bx,t-by))<touchSlop)return true;
                    if(Math.hypot(s-u,t-v)<touchSlop)return true;
                    moved=true;
                    State p=pinchStart;
                    LayerTransform.Pinch next=LayerTransform.pinch(p.cx*getWidth(),p.cy*getHeight(),
                            p.widthFraction,p.rotation,ax,ay,bx,by,u,v,s,t,MIN_WIDTH_FRACTION,MAX_WIDTH_FRACTION);
                    setState(p.assetId,next.x/getWidth(),next.y/getHeight(),next.width,p.flipX,next.angle);
                    return true;
                }
                if(removePressed){
                    if(!moved&&Math.hypot(x-downX,y-downY)>=touchSlop){moved=true;invalidate();}
                    return true;
                }
                if(handleDragging&&handleStart!=null&&event.getPointerCount()==1) {
                    if(moved||Math.hypot(x-downX,y-downY)>=touchSlop) {
                        moved=true;
                        State original=handleStart;
                        LayerTransform.Value value=LayerTransform.dragHandle(original.widthFraction,original.rotation,
                                original.cx*getWidth(),original.cy*getHeight(),downX,downY,x,y,
                                MIN_WIDTH_FRACTION,MAX_WIDTH_FRACTION);
                        setState(original.assetId,original.cx,original.cy,value.width,original.flipX,value.angle);
                    }
                    return true;
                }
                if(moved||Math.hypot(x-downX,y-downY)>=touchSlop) {
                    moved=true;
                    if(gestureId!=null)selectionVisible=true;
                    pan(x,y);
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                int lifted=event.getPointerId(event.getActionIndex());
                if(pinchStart!=null && (lifted==firstId || lifted==secondId)){
                    // Ignore the remaining finger until release to avoid a final jump or tap.
                    pinchStart=null;gestureActive=false;
                    if(moved)notifyChanged();
                    moved=false;
                }
                return true;
            case MotionEvent.ACTION_UP:
                if(gestureActive&&removePressed){
                    // Only a tap on the same visible selection may remove a layer.
                    if(!moved&&selectionVisible&&gestureId!=null&&gestureId.equals(selectedId)
                            &&Math.hypot(x-downX,y-downY)<touchSlop){
                        locateHandles(snapshot());
                        if(touches(x,y,removeLocation))remove(gestureId);
                    }
                }else if(gestureActive&&!moved&&!handleDragging) {
                    if(startedOnBlank){selectionVisible=false;invalidate();}
                    if(focusListener!=null&&(startedOnBlank||layers.size()==1))focusListener.onFocusTap(x,y);
                }
                // Fall through to end the gesture.
            case MotionEvent.ACTION_CANCEL:
                if(removePressed){removePressed=false;invalidate();}
                else if(moved)notifyChanged();
                dragMap=null;dragStart=null;
                gestureActive=false;gestureId=null;handleDragging=false;handleStart=null;pinchStart=null;
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:return true;
        }
    }

    public static float normalAngle(float v) {
        return LayerTransform.normalAngle(v);
    }
    private static float clamp(float v,float low,float high) {
        if(!Float.isFinite(v))return low;
        return Math.max(low,Math.min(high,v));
    }
}
