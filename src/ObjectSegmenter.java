package com.lingying.heying;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;

/** MobileSAM point-prompt segmentation in clean, oriented photo coordinates.
 * This instance is confined to the shared scene analysis worker. */
final class ObjectSegmenter {
    private static final int SIDE = 1024, LOGIT_SIDE = 256;
    private static final int LOGIT_PIXELS = LOGIT_SIDE * LOGIT_SIDE;
    private static final float[] MEAN = {123.675f, 116.28f, 103.53f};
    private static final float[] SD = {58.395f, 57.12f, 57.375f};
    private float[] embedding;
    private int resizedW, resizedH;

    static final class Point {
        final float x, y;
        final boolean include;
        Point(float x, float y, boolean include) { this.x = x; this.y = y; this.include = include; }
    }

    byte[][] select(Context context, Bitmap photo, List<Point> prompts, int maskW, int maskH) throws Exception {
        if (prompts.isEmpty()) throw new IllegalArgumentException("未选中物品");
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        long start = SystemClock.elapsedRealtime();
        if (embedding == null) encode(context, env, photo);
        long encoded = SystemClock.elapsedRealtime();
        float[] coords = new float[(prompts.size() + 1) * 3];
        for (int i = 0; i < prompts.size(); i++) {
            Point p = prompts.get(i);
            coords[3*i] = p.x * resizedW;
            coords[3*i+1] = p.y * resizedH;
            coords[3*i+2] = p.include ? 1 : 0;
        }
        coords[coords.length - 1] = -1; // exactly one padding point
        float[] all;
        try (OrtSession.SessionOptions options = options();
             OrtSession session = env.createSession(model(context, "decoder.onnx", 16462477L).getAbsolutePath(), options);
             OnnxTensor image = OnnxTensor.createTensor(env, FloatBuffer.wrap(embedding), new long[]{1,256,64,64});
             OnnxTensor points = OnnxTensor.createTensor(env, FloatBuffer.wrap(coords),
                     new long[]{1, prompts.size()+1, 3})) {
            Map<String, OnnxTensor> inputs = new HashMap<>();
            inputs.put("embedding", image);
            inputs.put("points", points);
            try (OrtSession.Result result = session.run(inputs)) {
                FloatBuffer buffer = ((OnnxTensor) result.get(0)).getFloatBuffer();
                all = new float[buffer.remaining()];
                buffer.get(all);
            }
        }
        if (all.length != 4*LOGIT_PIXELS+4) throw new IOException("物品分割输出尺寸错误");
        Integer[] order = {1,2,3};
        Arrays.sort(order, (a,b) -> Float.compare(all[4*LOGIT_PIXELS+b], all[4*LOGIT_PIXELS+a]));
        int[] indices = prompts.size() == 1 ? new int[]{order[0],order[1],order[2]} :
                new int[]{0,order[0],order[1],order[2]};
        List<byte[]> result = new ArrayList<>();
        for (int index : indices) {
            byte[] mask = mapMask(all, index, maskW, maskH);
            int covered = 0;
            for (byte item : mask) if ((item & 255) >= 128) covered++;
            if (covered < 8) continue;
            result.add(mask);
        }
        if (result.isEmpty()) throw new IOException("未能分割物品，请换一个位置");
        Log.i("OneSoulSegment", "encode=" + (encoded-start) + "ms decode=" +
                (SystemClock.elapsedRealtime()-encoded) + "ms candidates=" + result.size());
        return result.toArray(new byte[0][]);
    }

    private void encode(Context context, OrtEnvironment env, Bitmap photo) throws Exception {
        float scale = SIDE / (float)Math.max(photo.getWidth(), photo.getHeight());
        resizedW = Math.max(1, Math.round(photo.getWidth()*scale));
        resizedH = Math.max(1, Math.round(photo.getHeight()*scale));
        Bitmap resized = Bitmap.createScaledBitmap(photo, resizedW, resizedH, true);
        int[] pixels = new int[resizedW*resizedH];
        resized.getPixels(pixels,0,resizedW,0,0,resizedW,resizedH);
        if (resized != photo) resized.recycle();
        float[] rgb = new float[3*SIDE*SIDE]; // zero padding after normalization
        for (int y=0; y<resizedH; y++) {
            for (int x=0; x<resizedW; x++) {
                int color = pixels[y*resizedW+x];
                for (int c=0;c<3;c++) rgb[c*SIDE*SIDE+y*SIDE+x] =
                        (((color >> (16-8*c)) & 255)-MEAN[c])/SD[c];
            }
        }
        try (OrtSession.SessionOptions options = options();
             OrtSession session = env.createSession(model(context, "encoder.onnx", 27982937L).getAbsolutePath(), options);
             OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(rgb), new long[]{1,3,SIDE,SIDE});
             OrtSession.Result result = session.run(Collections.singletonMap("image",tensor))) {
            FloatBuffer buffer = ((OnnxTensor) result.get(0)).getFloatBuffer();
            float[] values = new float[buffer.remaining()];
            buffer.get(values);
            if (values.length != 256*64*64) throw new IOException("物品编码输出尺寸错误");
            embedding = values;
        }
    }

    private byte[] mapMask(float[] all, int index, int w, int h) {
        byte[] out = new byte[w*h];
        int base = index*LOGIT_PIXELS;
        for (int y=0; y<h; y++) {
            float sy = FusionMask.clamp((y+.5f)*resizedH/h/4f-.5f,0,LOGIT_SIDE-1);
            int y0=(int)sy, y1=Math.min(LOGIT_SIDE-1,y0+1);
            for (int x=0;x<w;x++) {
                float sx = FusionMask.clamp((x+.5f)*resizedW/w/4f-.5f,0,LOGIT_SIDE-1);
                int x0=(int)sx, x1=Math.min(LOGIT_SIDE-1,x0+1);
                float dx=sx-x0,dy=sy-y0;
                float logit = (1-dy)*((1-dx)*all[base+y0*LOGIT_SIDE+x0]+dx*all[base+y0*LOGIT_SIDE+x1])
                       + dy*((1-dx)*all[base+y1*LOGIT_SIDE+x0]+dx*all[base+y1*LOGIT_SIDE+x1]);
                out[y*w+x]=(byte)Math.round(FusionMask.smooth(-.65f,.65f,logit)*255);
            }
        }
        return out;
    }

    private static OrtSession.SessionOptions options() throws Exception {
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        try {
            options.setIntraOpNumThreads(Math.min(4,Math.max(1,Runtime.getRuntime().availableProcessors())));
            options.setInterOpNumThreads(1);
            options.setMemoryPatternOptimization(false);
            return options;
        } catch(Exception e) { options.close(); throw e; }
    }

    private static File model(Context context,String name,long length) throws IOException {
        File target = new File(context.getFilesDir(),"mobile-sam-v1-"+name);
        if (target.isFile() && target.length()==length) return target;
        File temp = new File(target.getPath()+".tmp");
        try {
            try (InputStream in=context.getAssets().open("segment/"+name);
                 OutputStream out=new FileOutputStream(temp)) {
                byte[] buf=new byte[128*1024];
                int n; while((n=in.read(buf))!=-1) out.write(buf,0,n);
            }
            if(temp.length()!=length || !temp.renameTo(target)) throw new IOException("物品分割模型解包失败");
            return target;
        } finally { if(temp.exists()) temp.delete(); }
    }
}
