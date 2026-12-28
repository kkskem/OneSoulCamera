package com.lingying.heying;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.Collections;

/** Local relative inverse depth. Only receives the clean oriented photograph. */
final class DepthEstimator {
    private static final String MODEL = "depth/model.onnx";
    private static final float[] MEAN = {.485f, .456f, .406f};
    private static final float[] STD = {.229f, .224f, .225f};

    static float[] estimate(Context context, Bitmap photo, int outW, int outH) throws Exception {
        return estimate(context, photo, outW, outH, 518);
    }

    // Accessed only on the single scene-analysis executor.
    private static OrtSession previewSession;

    static void releasePreview() {
        if (previewSession == null) return;
        try { previewSession.close(); }
        catch (Exception e) { Log.w("OneSoulDepth", "close preview", e); }
        previewSession = null;
    }

    static float[] estimate(Context context, Bitmap photo, int outW, int outH, int side) throws Exception {
        // Monocular models can hallucinate distance gradients on blank walls.
        // Skip auto occlusion when the source has no meaningful local edges.
        if (isFeatureless(photo)) {
            float[] flat = new float[outW * outH];
            Arrays.fill(flat, .5f);
            Log.i("OneSoulDepth", "No significant image edges; using a flat depth plane");
            return flat;
        }
        // Preserve aspect ratio; model uses 14-pixel patches and supports dynamic shapes.
        float scale = (float) side / Math.max(photo.getWidth(), photo.getHeight());
        int w = Math.max(14, Math.round(photo.getWidth() * scale / 14) * 14);
        int h = Math.max(14, Math.round(photo.getHeight() * scale / 14) * 14);
        Bitmap input = Bitmap.createScaledBitmap(photo, w, h, true);
        int[] pixels = new int[w * h];
        input.getPixels(pixels, 0, w, 0, 0, w, h);
        if (input != photo) input.recycle();
        float[] rgb = new float[3 * w * h];
        for (int i = 0; i < pixels.length; i++) {
            for (int c = 0; c < 3; c++) {
                float v = ((pixels[i] >> (16 - 8 * c)) & 255) / 255f;
                rgb[c * pixels.length + i] = (v - MEAN[c]) / STD[c];
            }
        }
        long start = android.os.SystemClock.elapsedRealtime();
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        float[] raw;
        int rw, rh;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors())));
            options.setInterOpNumThreads(1);
            options.setMemoryPatternOptimization(false);
            boolean preview = side < 518;
            if (!preview) releasePreview();
            OrtSession session = previewSession;
            if (session == null) session = env.createSession(modelFile(context).getAbsolutePath(), options);
            if (preview) previewSession = session;
            try (OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(rgb),
                         new long[]{1, 3, h, w})) {
                long loaded = android.os.SystemClock.elapsedRealtime();
                try (OrtSession.Result result = session.run(Collections.singletonMap("pixel_values", tensor))) {
                    float[][][] data = (float[][][]) result.get(0).getValue();
                    rh = data[0].length;
                    rw = data[0][0].length;
                    raw = new float[rw * rh];
                    for (int y = 0; y < rh; y++) System.arraycopy(data[0][y], 0, raw, y * rw, rw);
                }
                Log.i("OneSoulDepth", "model load=" + (loaded - start) + "ms inference="
                        + (android.os.SystemClock.elapsedRealtime() - loaded) + "ms input=" + w + "x" + h);
            } finally {
                if (!preview) session.close();
            }
        }
        // Depth Anything V2 relative model outputs inverse depth (larger means nearer).
        // Use robust percentiles; preserve low-contrast scenes rather than stretching noise.
        float[] sorted = raw.clone();
        Arrays.sort(sorted);
        float lo = sorted[(int) (sorted.length * .02)], hi = sorted[(int) (sorted.length * .98)];
        if (!Float.isFinite(lo) || !Float.isFinite(hi)) throw new IOException("深度输出无效");
        float range = Math.max(hi - lo, Math.max(.001f, Math.abs(hi) * .20f));
        for (int i = 0; i < raw.length; i++) raw[i] = FusionMask.clamp((raw[i] - lo) / range, 0, 1);
        float[] depth = resize(raw, rw, rh, outW, outH);
        return guide(photo, depth, outW, outH);
    }

    private static boolean isFeatureless(Bitmap photo) {
        Bitmap scaled = Bitmap.createScaledBitmap(photo, 64, 64, true);
        int[] pixels = new int[64 * 64];
        scaled.getPixels(pixels, 0, 64, 0, 0, 64, 64);
        if (scaled != photo) scaled.recycle();
        int edges = 0;
        for (int y = 2; y < 62; y++) {
            for (int x = 2; x < 62; x++) {
                int i = y * 64 + x;
                if (colorDifference(pixels[i - 2], pixels[i + 2]) > 16
                        || colorDifference(pixels[i - 128], pixels[i + 128]) > 16) edges++;
            }
        }
        return edges < 18;
    }

    private static int colorDifference(int a, int b) {
        return Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
                Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)),
                        Math.abs((a & 255) - (b & 255))));
    }

    private static synchronized File modelFile(Context context) throws IOException {
        File target = new File(context.getFilesDir(), "depth-anything-v2-small-fp32-v1.onnx");
        if (target.isFile() && target.length() == 99060839L) return target;
        File temp = new File(target.getPath() + ".tmp");
        try {
            try (InputStream in = context.getAssets().open(MODEL);
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[128 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            }
            if (!temp.renameTo(target)) throw new IOException("模型解包失败");
            return target;
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static float[] resize(float[] in, int w, int h, int ow, int oh) {
        float[] out = new float[ow * oh];
        for (int y = 0; y < oh; y++) {
            float sy = FusionMask.clamp((y + .5f) * h / oh - .5f, 0, h - 1);
            int y0 = (int) sy, y1 = Math.min(h - 1, y0 + 1);
            for (int x = 0; x < ow; x++) {
                float sx = FusionMask.clamp((x + .5f) * w / ow - .5f, 0, w - 1);
                int x0 = (int) sx, x1 = Math.min(w - 1, x0 + 1);
                float a = sx - x0, b = sy - y0;
                out[y * ow + x] = (1-b) * ((1-a)*in[y0*w+x0]+a*in[y0*w+x1])
                        + b * ((1-a)*in[y1*w+x0]+a*in[y1*w+x1]);
            }
        }
        return out;
    }

    // Grayscale guided filter, using integral images for constant-time box means.
    private static float[] guide(Bitmap photo, float[] depth, int w, int h) {
        Bitmap small = Bitmap.createScaledBitmap(photo, w, h, true);
        int[] pixels = new int[w * h];
        small.getPixels(pixels, 0, w, 0, 0, w, h);
        if (small != photo) small.recycle();
        float[] gray = new float[pixels.length], gg = new float[pixels.length], gd = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            gray[i] = (.299f * ((p >> 16) & 255) + .587f * ((p >> 8) & 255) + .114f * (p & 255)) / 255;
            gg[i] = gray[i] * gray[i];
            gd[i] = gray[i] * depth[i];
        }
        int radius = 8;
        float[] mg = box(gray, w, h, radius), md = box(depth, w, h, radius);
        float[] mgg = box(gg, w, h, radius), mgd = box(gd, w, h, radius);
        for (int i = 0; i < pixels.length; i++) {
            gg[i] = (mgd[i] - mg[i] * md[i]) / (Math.max(0, mgg[i] - mg[i] * mg[i]) + .012f);
            gd[i] = md[i] - gg[i] * mg[i];
        }
        float[] a = box(gg, w, h, radius), b = box(gd, w, h, radius);
        for (int i = 0; i < pixels.length; i++) depth[i] = FusionMask.clamp(a[i] * gray[i] + b[i], 0, 1);
        return depth;
    }

    private static float[] box(float[] src, int w, int h, int r) {
        int stride = w + 1;
        double[] integral = new double[stride * (h + 1)];
        for (int y = 1; y <= h; y++) {
            double sum = 0;
            for (int x = 1; x <= w; x++) {
                sum += src[(y - 1) * w + x - 1];
                integral[y * stride + x] = integral[(y - 1) * stride + x] + sum;
            }
        }
        float[] out = new float[w * h];
        for (int y = 0; y < h; y++) {
            int top = Math.max(0, y-r), bottom = Math.min(h, y+r+1);
            for (int x = 0; x < w; x++) {
                int left = Math.max(0, x-r), right = Math.min(w, x+r+1);
                out[y*w+x] = (float) ((integral[bottom*stride+right] - integral[top*stride+right]
                        - integral[bottom*stride+left] + integral[top*stride+left])
                        / ((bottom-top)*(right-left)));
            }
        }
        return out;
    }
}
