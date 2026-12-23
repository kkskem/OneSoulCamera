package com.lingying.heying;

import android.graphics.*;
import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;

/** Renders exactly the same normalized composition for the preview and JPEG. */
final class FusionEngine implements AutoCloseable {
    static final int NORMAL = 0, DEPTH = 1, MASK = 2;
    final Bitmap clean;
    final Bitmap preview;
    final List<OverlayView.State> characters;
    final int maskW, maskH, photoW, photoH;
    private final float[] scene,local;
    private final List<float[]> subjects=new ArrayList<>();
    private volatile DepthScene depth;

    private static final class DepthScene {
        final float[] near,planes;
        DepthScene(float[] near,float[] planes){this.near=near;this.planes=planes;}
    }

    FusionEngine(Bitmap clean,List<OverlayView.State> characters) {
        if(characters.isEmpty())throw new IllegalArgumentException("empty characters");
        this.clean=clean;
        this.characters=Collections.unmodifiableList(new ArrayList<>(characters));
        int w=clean.getWidth(),h=clean.getHeight();
        photoW=w;photoH=h;
        float pscale = Math.min(1f, 1120f / Math.max(w, h));
        preview = Bitmap.createScaledBitmap(clean, Math.max(1, Math.round(w * pscale)),
                Math.max(1, Math.round(h * pscale)), true);
        float mscale = 768f / Math.max(w, h);
        maskW = Math.max(1, Math.round(w * mscale));
        maskH = Math.max(1, Math.round(h * mscale));
        int[] scenePixels = sample(clean, 32, 32);
        scene = mean(scenePixels);
        for(OverlayView.State state:characters)subjects.add(mean(sample(state.bitmap,64,64)));
        local = new float[scenePixels.length];
        for (int i = 0; i < local.length; i++) {
            int c = scenePixels[i];
            local[i] = luma(Color.red(c), Color.green(c), Color.blue(c));
        }
        // Smooth spatial lighting more than the small source image alone.
        float[] copy = local.clone();
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                float sum = 0; int n = 0;
                for (int j = Math.max(0, y - 2); j <= Math.min(31, y + 2); j++)
                    for (int i = Math.max(0, x - 2); i <= Math.min(31, x + 2); i++) {
                        sum += copy[j * 32 + i]; n++;
                    }
                local[y * 32 + x] = sum / n;
            }
        }
    }

    void analyzeDepth(Context context,Bitmap input) throws Exception {
        float[] near=DepthEstimator.estimate(context,input,maskW,maskH);
        float[] planes=new float[characters.size()];
        int w=photoW,h=photoH;
        for(int i=0;i<planes.length;i++){
            RectF bounds=OverlayView.bounds(characters.get(i),w,h);
            planes[i]=FusionMask.characterPlane(near,maskW,maskH,bounds.centerX()/w,bounds.centerY()/h,
                    bounds.width()/w,bounds.height()/h);
        }
        depth=new DepthScene(near,planes);
    }

    static final class Settings {
        final float strength, shadow, offset;
        final boolean auto,manualHasEdits;
        final OcclusionMode choice;
        final int debug;
        final FusionMask.Snapshot masks;
        final ObjectLayers.Snapshot[] objects;
        final int targetMember;
        Settings(float strength, float shadow, float offset, OcclusionMode choice, boolean auto, boolean manualHasEdits, int debug, FusionMask.Snapshot masks, ObjectLayers.Snapshot[] objects, int targetMember) {
            this.strength = strength; this.shadow = shadow; this.offset = offset;
            this.choice = choice; this.auto = auto; this.manualHasEdits=manualHasEdits; this.debug = debug; this.masks = masks; this.objects = objects; this.targetMember = targetMember;
        }
    }

    Bitmap render(Settings settings, boolean full) {
        Bitmap background = full ? clean : preview;
        Bitmap output = Bitmap.createBitmap(background.getWidth(),background.getHeight(),Bitmap.Config.ARGB_8888);
        boolean success=false;
        try {
            Canvas canvas=new Canvas(output);
            RectF frame=new RectF(0,0,background.getWidth(),background.getHeight());
            drawComposition(canvas,background,frame,frame,settings,full);
            success=true;
            return output;
        } finally { if(!success) output.recycle(); }
    }

    /** Draw only the visible area, using the original-resolution photo and character.
     * The region is normalized to the same coordinates as the full-size save. */
    Bitmap renderDetail(Settings settings,RectF region,int width,int height,boolean original) {
        Bitmap output=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        boolean success=false;
        try {
            Canvas canvas=new Canvas(output);
            RectF frame=new RectF(0,0,clean.getWidth(),clean.getHeight());
            RectF visible=new RectF(region.left*frame.width(),region.top*frame.height(),
                    region.right*frame.width(),region.bottom*frame.height());
            canvas.scale(width/visible.width(),height/visible.height());
            canvas.translate(-visible.left,-visible.top);
            canvas.clipRect(visible);
            if(original) canvas.drawBitmap(clean,null,frame,new Paint(Paint.FILTER_BITMAP_FLAG));
            else drawComposition(canvas,clean,frame,visible,settings,true);
            success=true;
            return output;
        } finally { if(!success) output.recycle(); }
    }

    private void drawComposition(Canvas canvas,Bitmap background,RectF frame,RectF visible,
                                 Settings settings,boolean full) {
        Bitmap sharedMask=null,lighting=null;
        List<Bitmap> masks=new ArrayList<>();
        List<Bitmap> ownedMasks=new ArrayList<>();
        try {
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            int w=background.getWidth(),h=background.getHeight();
            canvas.drawBitmap(background,null,frame,paint);
            if(!full&&settings.debug!=NORMAL) {
                Bitmap debug=debugMap(settings);
                try{canvas.drawBitmap(debug,null,frame,paint);}finally{debug.recycle();}
                return;
            }
            DepthScene currentDepth=depth;
            boolean auto=settings.auto&&currentDepth!=null;
            boolean manual=settings.choice==OcclusionMode.MANUAL&&settings.manualHasEdits;
            boolean same=manual;
            if(manual)for(ObjectLayers.Snapshot object:settings.objects)
                if(object!=settings.objects[0]) { same=false;break; }
            if(same) sharedMask=removalMask(settings,null,0f,0);
            if(settings.strength>0)lighting=lightMap(settings.strength);
            Map<ObjectLayers.Snapshot,Bitmap> shared=new IdentityHashMap<>();
            for(int i=0;i<characters.size();i++) {
                Bitmap mask=null;
                if(auto) {
                    mask=removalMask(settings,currentDepth,currentDepth.planes[i],i);
                    ownedMasks.add(mask);
                } else if(manual&&!same) {
                    ObjectLayers.Snapshot object=settings.objects[i];
                    mask=shared.get(object);
                    if(mask==null) {
                        mask=removalMask(settings,null,0f,i);
                        shared.put(object,mask);
                        ownedMasks.add(mask);
                    }
                }
                masks.add(mask);
            }
            if(sharedMask==null) {
                drawLayers(canvas,frame,visible,settings,masks,lighting,full,w,h);
            } else {
                // Identical object relations can be applied once to the complete
                // virtual group, preserving soft edges where characters overlap.
                Paint cut=new Paint(Paint.FILTER_BITMAP_FLAG);
                cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                int stripe=full?512:h;
                for(int y=(int)Math.floor(visible.top);y<visible.bottom;y+=stripe){
                    RectF region=new RectF(visible.left,Math.max(visible.top,y),visible.right,Math.min(visible.bottom,y+stripe));
                    canvas.save();canvas.clipRect(region);canvas.saveLayer(region,null);
                    drawLayers(canvas,frame,region,settings,masks,lighting,full,w,h);
                    canvas.drawBitmap(sharedMask,null,frame,cut);
                    canvas.restore();canvas.restore();
                }
            }
        } finally {
            for(Bitmap mask:ownedMasks)mask.recycle();
            if(sharedMask!=null)sharedMask.recycle();
            if(lighting!=null)lighting.recycle();
        }
    }

    private void drawLayers(Canvas canvas,RectF frame,RectF visible,Settings settings,
                            List<Bitmap> masks,Bitmap lighting,boolean full,int w,int h) {
        if(settings.shadow>0)for(int i=0;i<characters.size();i++)
            drawShadow(canvas,OverlayView.bounds(characters.get(i),w,h),settings,masks.get(i),frame,visible);
        for(int i=0;i<characters.size();i++){
            OverlayView.State character=characters.get(i);
            RectF bounds=OverlayView.bounds(character,w,h);
            if(!bounds.intersect(frame)||!bounds.intersect(visible))continue;
            Bitmap mask=masks.get(i);
            Paint characterPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            if(settings.strength>0)characterPaint.setColorFilter(colorFilter(settings.strength,subjects.get(i)));
            if(mask==null&&lighting==null) {
                OverlayView.drawState(canvas,character,w,h,characterPaint);
                continue;
            }
            Paint localPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
            localPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            Paint maskPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            int stripHeight=full?512:h;
            for(int y=(int)Math.floor(bounds.top);y<bounds.bottom;y+=stripHeight) {
                RectF strip=new RectF(bounds.left,Math.max(bounds.top,y),bounds.right,Math.min(bounds.bottom,y+stripHeight));
                canvas.save();canvas.clipRect(strip);canvas.saveLayer(strip,null);
                OverlayView.drawState(canvas,character,w,h,characterPaint);
                if(lighting!=null)canvas.drawBitmap(lighting,null,frame,localPaint);
                if(mask!=null)canvas.drawBitmap(mask,null,frame,maskPaint);
                canvas.restore();canvas.restore();
            }
        }
    }

    private void drawShadow(Canvas canvas, RectF subjectBounds, Settings settings, Bitmap mask, RectF frame, RectF visible) {
        float dw = subjectBounds.width();
        float cx = subjectBounds.centerX();
        float cy = subjectBounds.bottom + subjectBounds.height() * .012f;
        float rx = dw * .29f, ry = dw * .065f;
        if (rx <= 0 || ry <= 0) return;
        RectF shadowBounds = new RectF(cx-rx, cy-ry, cx+rx, cy+ry);
        if (!shadowBounds.intersect(frame) || !shadowBounds.intersect(visible)) return;
        canvas.save();
        canvas.clipRect(shadowBounds);
        if(mask!=null)canvas.saveLayer(shadowBounds,null);
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(rx, ry);
        Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        int alpha = Math.round(255 * .25f * settings.shadow);
        shade.setShader(new RadialGradient(0, 0, 1, new int[]{alpha << 24, (alpha / 3) << 24, 0},
                new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(0, 0, 1, shade);
        canvas.restore();
        if(mask!=null) {
            Paint erase=new Paint(Paint.FILTER_BITMAP_FLAG);
            erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            canvas.drawBitmap(mask,null,frame,erase);
            canvas.restore();
        }
        canvas.restore();
    }

    private Bitmap removalMask(Settings s,DepthScene currentDepth,float plane,int member) {
        int[] pixels=new int[maskW*maskH];
        for(int i=0;i<pixels.length;i++) {
            float auto=currentDepth!=null?FusionMask.automatic(currentDepth.near[i],plane,s.offset):0;
            float visible=s.choice.visibility(auto,s.objects==null?null:s.objects[member],s.masks,i);
            pixels[i]=Math.round(255*(1-visible))<<24;
        }
        return Bitmap.createBitmap(pixels,maskW,maskH,Bitmap.Config.ARGB_8888);
    }

    private Bitmap debugMap(Settings s) {
        int[] pixels=new int[maskW*maskH];
        DepthScene currentDepth=depth;
        float backmost=1.05f;
        if(currentDepth!=null)for(float plane:currentDepth.planes)backmost=Math.min(backmost,plane);
        for(int i=0;i<pixels.length;i++){
            float near=currentDepth==null?0:currentDepth.near[i];
            float auto=s.auto&&currentDepth!=null?FusionMask.automatic(near,backmost,s.offset):0;
            int member=s.targetMember==ObjectLayers.ALL?0:s.targetMember;
            int value=Math.round(255*(s.debug==DEPTH?near:1-s.choice.visibility(auto,s.objects==null?null:s.objects[member],s.masks,i)));
            pixels[i]=Color.rgb(value,value,value);
        }
        return Bitmap.createBitmap(pixels,maskW,maskH,Bitmap.Config.ARGB_8888);
    }

    private ColorMatrixColorFilter colorFilter(float strength,float[] subject) {
        float gain = 1 + strength * (FusionMask.clamp(scene[3] / Math.max(10, subject[3]), .80f, 1.25f) - 1);
        float[] matrix = new float[20];
        for (int c = 0; c < 3; c++) {
            float sceneChroma = scene[c] / Math.max(10, scene[3]);
            float subjectChroma = subject[c] / Math.max(10, subject[3]);
            float tint = FusionMask.clamp(sceneChroma / Math.max(.05f, subjectChroma), .88f, 1.12f);
            FusionTone.channel(matrix,c,gain * (1 + strength * (tint - 1)));
        }
        matrix[18] = 1;
        return new ColorMatrixColorFilter(matrix);
    }

    private Bitmap lightMap(float strength) {
        int[] pixels = new int[32 * 32];
        for (int i = 0; i < pixels.length; i++) {
            float ratio = FusionMask.clamp(local[i] / Math.max(10, scene[3]), .70f, 1.30f);
            float delta = (ratio - 1) * strength * .5f;
            pixels[i] = (Math.round(Math.abs(delta)*255) << 24) | (delta > 0 ? 0xFFFFFF : 0);
        }
        return Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888);
    }

    private static int[] sample(Bitmap bitmap, int w, int h) {
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, w, h, true);
        int[] pixels = new int[w*h];
        scaled.getPixels(pixels, 0, w, 0, 0, w, h);
        if (scaled != bitmap) scaled.recycle();
        return pixels;
    }
    private static float luma(float r, float g, float b) { return .299f*r + .587f*g + .114f*b; }
    private static float[] mean(int[] pixels) {
        float r=0, g=0, b=0, count=0;
        for (int p : pixels) {
            float a = Color.alpha(p) / 255f;
            r += Color.red(p)*a; g += Color.green(p)*a; b += Color.blue(p)*a; count += a;
        }
        count = Math.max(1, count);
        return new float[]{r/count, g/count, b/count, luma(r/count,g/count,b/count)};
    }
    @Override public void close() {
        if (preview != clean) preview.recycle();
        clean.recycle();
    }
}
