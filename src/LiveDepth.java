package com.lingying.heying;

import android.graphics.*;
import android.hardware.Camera;
import android.os.Handler;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.util.HashMap;
import java.util.Map;

@SuppressWarnings("deprecation")
final class LiveDepth {
    private final OverlayView overlay;
    private final SurfaceView surface;
    private final TextView button, sizeButton;
    private final android.os.PowerManager power;
    private final PreviewMotion motion = new PreviewMotion();
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private final Map<String, PointF> points = new HashMap<>();
    private Camera camera;
    // A private downsample, never a reference to the user's full-size background.
    private Bitmap album;
    private boolean albumPending;
    private volatile int generation;
    private int rotation, frameWidth, frameHeight, failures;
    private boolean front, picking;

    private final Runnable request = this::requestFrame;

    LiveDepth(CameraUi ui) {
        overlay = ui.overlayView;
        overlay.setPlaneSampler(FusionEngine::supportPlane);
        surface = ui.surfaceView;
        power = overlay.getContext().getSystemService(android.os.PowerManager.class);
        android.content.SharedPreferences settings = overlay.getContext().getSharedPreferences(
                "depth_preview", android.content.Context.MODE_PRIVATE);
        overlay.setPerspective(settings.getBoolean("perspective", false));
        button = ui.text("点选参照", 12, Color.WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(ui.dp(5), 0, ui.dp(5), 0);
        button.setSingleLine(true);
        button.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setBackground(ui.round(0xDB594566, 16, 0, 0));
        sizeButton = ui.text("比例", 12, Color.WHITE, true);
        sizeButton.setGravity(Gravity.CENTER);
        sizeButton.setSingleLine(true);
        sizeButton.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        sizeButton.setBackground(ui.round(0xDB594566, 16, 0, 0));
        button.setVisibility(View.GONE);
        sizeButton.setVisibility(View.GONE);
        ui.attachDepthControls(button, sizeButton);
        sizeButton.setOnClickListener(v -> {
            if (!overlay.isEnabled() || overlay.snapshot() == null) return;
            boolean fullBody = FusionEngine.canAutoAnchor(overlay.selectedId());
            String[] choices = fullBody
                    ? new String[]{"桌面小人 · 约 ¼ 画高", "真人合影 · 约 ⅔ 画高",
                            overlay.perspectiveEnabled() ? "关闭拖动透视" : "开启拖动透视 · 近大远小"}
                    : new String[]{"桌面小人 · 约 ¼ 画高", "真人合影 · 约 ⅔ 画高"};
            new android.app.AlertDialog.Builder(overlay.getContext())
                    .setTitle("角色构图比例")
                    .setItems(choices, (dialog, index) -> {
                        if (index < 2) {
                            overlay.resizeSelected(index == 0 ? .25f : .67f);
                            return;
                        }
                        boolean enabled = !overlay.perspectiveEnabled();
                        overlay.setPerspective(enabled);
                        settings.edit().putBoolean("perspective", enabled).apply();
                        if (enabled) Toast.makeText(overlay.getContext(),
                                "脚底自动取样时，拖动角色可随远近缩放", Toast.LENGTH_SHORT).show();
                        status();
                    })
                    .setNegativeButton("取消", null).show();
        });
        overlay.setDepthChangeListener(this::status);
        button.setOnClickListener(v -> {
            if (cancelReferencePick()) return;
            if (overlay.snapshot() == null || !overlay.isEnabled()) return;
            if (clearReference()) return;
            picking = true;
            overlay.pickReference((x, y) -> {
                if (overlay.selectedId() == null || overlay.getWidth() < 1 || overlay.getHeight() < 1) {
                    cancelReferencePick();
                    return;
                }
                if (!needsMap()) motion.reset();
                points.put(overlay.selectedId(), new PointF(x / overlay.getWidth(), y / overlay.getHeight()));
                cancelPick();
                overlay.updateMasks(points);
                requestPhoto();
                status();
            });
            Toast.makeText(overlay.getContext(),
                    "点一下与角色同距离的地面或物品", Toast.LENGTH_SHORT).show();
            status();
        });
        button.setOnLongClickListener(v -> cancelReferencePick() || clearReference());
        overlay.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            // Album framing is unchanged when fitted to another screen size.
            if (camera != null && (r-l != or-ol || b-t != ob-ot)) reset();
        });
    }

    private void cancelPick() {
        picking = false;
        overlay.pickReference(null);
    }

    boolean cancelReferencePick() {
        if (!picking) return false;
        cancelPick();
        status();
        return true;
    }

    private boolean clearReference() {
        if (!overlay.isEnabled() || points.remove(overlay.selectedId()) == null) return false;
        // Recompute just the masking decision. Other layers keep their own references.
        overlay.updateMasks(points);
        status();
        return true;
    }

    void selectionChanged() {
        cancelPick();
        points.keySet().removeIf(id -> overlay.find(id) == null);
        overlay.updateMasks(points);
        requestPhoto();
        status();
    }

    private boolean needsMap() {
        if (!points.isEmpty()) return true;
        for (OverlayView.State layer : overlay.snapshots())
            if (FusionEngine.canAutoAnchor(layer.assetId)) return true;
        return false;
    }

    private void status() {
        String active = overlay.selectedId();
        button.setVisibility((camera != null || album != null) && active != null ? View.VISIBLE : View.GONE);
        sizeButton.setVisibility(picking ? View.GONE : button.getVisibility());
        sizeButton.setText(overlay.perspectiveEnabled() && FusionEngine.canAutoAnchor(active)
                && !points.containsKey(active) ? "比例 · 透视" : "比例");
        if (picking) button.setText("取消选点");
        else if (points.containsKey(active)) button.setText("清除参照");
        else if (failures >= 3) button.setText(album != null ? "选参照" : "拍后分析");
        else if (!FusionEngine.canAutoAnchor(active)) button.setText("点选参照");
        else if (!overlay.hasDepth()) button.setText("分析中…");
        else if (overlay.hasMask(active)) button.setText("脚底自动");
        else button.setText("点选参照");
        button.setContentDescription(picking ? "取消选点" : points.containsKey(active)
                ? "清除当前角色的参照" : button.getText() + "，点按选择参照");
    }

    Map<String, PointF> capture() {
        cancelReferencePick();
        return new HashMap<>(points);
    }

    void reset() {
        points.clear();
        cancelPick();
        overlay.clearDepth();
        motion.reset();
        generation++;
        main.removeCallbacks(request);
        main.removeCallbacks(frameTimeout);
        albumPending = false;
        if (camera != null) main.postDelayed(request, 350);
        else requestPhoto();
        status();
    }

    void stop() {
        camera = null;
        album = null;
        reset();
        FusionEditorView.ANALYSIS_WORKER.execute(DepthEstimator::releasePreview);
    }

    void start(Camera device, Camera.Parameters params, int degrees, boolean mirror) {
        album = null;
        camera = device;
        rotation = degrees;
        front = mirror;
        frameWidth = params.getPreviewSize().width;
        frameHeight = params.getPreviewSize().height;
        failures = params.getPreviewFormat() == ImageFormat.NV21 ? 0 : 3;
        reset();
    }

    void startPhoto(Bitmap photo) {
        camera = null;
        failures = 0;
        try {
            int w = photo.getWidth(), h = photo.getHeight();
            float scale = Math.min(1f, 252f / Math.max(w, h));
            Bitmap small = Bitmap.createScaledBitmap(photo, Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), true);
            album = small == photo ? photo.copy(Bitmap.Config.ARGB_8888, false) : small;
        } catch (OutOfMemoryError e) {
            album = null;
            Log.w("OneSoulDepth", "Not enough memory for album preview depth", e);
        }
        reset();
    }

    private void requestPhoto() {
        if (album == null || albumPending || failures >= 3 || overlay.hasDepth() || !needsMap()) return;
        // The static photo needs one estimate only. Keeping this small bitmap
        // local lets an in-flight request finish safely after the user exits.
        final Bitmap small = album;
        int token = generation;
        albumPending = true;
        android.content.Context app = overlay.getContext().getApplicationContext();
        FusionEditorView.ANALYSIS_WORKER.execute(() -> {
            if (generation != token) return;
            try {
                int w = small.getWidth(), h = small.getHeight();
                float[] depth = DepthEstimator.estimate(app, small, w, h, 252);
                main.post(() -> {
                    if (generation != token) return;
                    albumPending = false;
                    overlay.setDepth(depth, w, h, points);
                    status();
                });
            } catch (Exception | OutOfMemoryError | LinkageError e) {
                main.post(() -> {
                    if (generation != token) return;
                    albumPending = false;
                    failures = 3;
                    Log.w("OneSoulDepth", "album depth", e);
                    status();
                });
            } finally {
                DepthEstimator.releasePreview();
            }
        });
    }

    private final Runnable frameTimeout = () -> {
        if (camera == null) return;
        generation++;
        failed(generation, new IllegalStateException("preview frame timeout"));
    };

    private int delay(int normal) {
        int thermal = power.getCurrentThermalStatus();
        if (thermal >= android.os.PowerManager.THERMAL_STATUS_SEVERE) return Math.max(normal, 1500);
        if (power.isPowerSaveMode() || thermal >= android.os.PowerManager.THERMAL_STATUS_MODERATE)
            return Math.max(normal, 450);
        return normal;
    }

    private void requestFrame() {
        if (camera == null || failures >= 3) return;
        int token = generation;
        if (!needsMap() || !overlay.isEnabled() || !overlay.isShown() || overlay.count() == 0 ||
                surface.getWidth() == 0 || surface.getHeight() == 0 ||
                overlay.getWidth() == 0 || overlay.getHeight() == 0) {
            main.postDelayed(request, 500);
            return;
        }
        try {
            main.postDelayed(frameTimeout, 2500);
            camera.setOneShotPreviewCallback((data, device) -> {
                if (generation != token || camera != device) return;
                main.removeCallbacks(frameTimeout);
                if (data == null || data.length < frameWidth * frameHeight * 3 / 2) {
                    failed(token, new IllegalArgumentException("invalid preview frame"));
                    return;
                }
                int side = motion.inputSide(data, frameWidth, frameHeight, android.os.SystemClock.elapsedRealtime());
                if (side == 0) {
                    main.postDelayed(request, delay(PreviewMotion.POLL_MS));
                    return;
                }
                int w = overlay.getWidth(), h = overlay.getHeight();
                int sw = surface.getWidth(), sh = surface.getHeight();
                int width = frameWidth, height = frameHeight, degrees = rotation;
                boolean mirror = front;
                FusionEditorView.ANALYSIS_WORKER.execute(() -> {
                    if (token != generation) return;
                    Bitmap image = null;
                    try {
                        image = frame(data, width, height, degrees, mirror, w, h, sw, sh);
                        int mw = image.getWidth(), mh = image.getHeight();
                        float[] map = DepthEstimator.estimate(overlay.getContext().getApplicationContext(),
                                image, mw, mh, side);
                        main.post(() -> {
                            if (token != generation) return;
                            failures = 0;
                            overlay.setDepth(map, mw, mh, points);
                            status();
                            main.postDelayed(request, delay(side == 196 ? 16 : PreviewMotion.POLL_MS));
                        });
                    } catch (Exception | OutOfMemoryError | LinkageError e) {
                        main.post(() -> failed(token, e));
                    } finally {
                        if (image != null) image.recycle();
                    }
                });
            });
        } catch (RuntimeException e) { failed(token, e); }
    }

    private void failed(int token, Throwable error) {
        if (token != generation) return;
        main.removeCallbacks(frameTimeout);
        Log.w("OneSoulDepth", "preview", error);
        overlay.clearDepth();
        motion.reset();
        failures++;
        status();
        if (failures < 3) main.postDelayed(request, 1000);
    }

    private static Bitmap frame(byte[] data, int width, int height, int rotation, boolean front,
                                int w, int h, int sw, int sh) {
        float scale = 252f / Math.max(w, h);
        int mw = Math.max(1, Math.round(w * scale)), mh = Math.max(1, Math.round(h * scale));
        int[] pixels = new int[mw * mh];
        for (int y = 0; y < mh; y++) {
            float v = .5f + ((y + .5f) / mh - .5f) * h / sh;
            for (int x = 0; x < mw; x++) {
                float u = .5f + ((x + .5f) / mw - .5f) * w / sw;
                float[] p = CameraGeometry.sensorPoint(u, v, rotation, front);
                int sx = (int) FusionMask.clamp((p[0]+1000)*width/2000, 0, width-1);
                int sy = (int) FusionMask.clamp((p[1]+1000)*height/2000, 0, height-1);
                int uv = width*height + (sy/2)*width + (sx & ~1);
                int luma = Math.max(0, (data[sy*width+sx]&255)-16) * 298;
                int cr = (data[uv]&255)-128, cb = (data[uv+1]&255)-128;
                pixels[y*mw+x] = Color.rgb(channel(luma+409*cr), channel(luma-100*cb-208*cr),
                        channel(luma+516*cb));
            }
        }
        return Bitmap.createBitmap(pixels, mw, mh, Bitmap.Config.ARGB_8888);
    }

    private static int channel(int value) {
        return Math.max(0, Math.min(255, (value+128)>>8));
    }
}
