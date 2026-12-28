package com.lingying.heying;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.SeekBar;
import android.widget.ScrollView;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Camera and album share the same preview surface, layer controls and action bar. */
final class CameraUi {
    static final int PAPER = 0xFFFFF7EC;
    static final int INK = 0xFF4B414B;
    static final int MUTED = 0xFF887482;
    static final int LAVENDER = 0xFFE9E2F7;
    static final int PINK = 0xFFF7DCE8;
    static final int PEACH = 0xFFF6C8B1;
    static final int OUTLINE = 0xFFF0D7C7;

    interface Actions {
        void chooseAspect(int mode);
        void flip();
        void reset();
        void rotate();
        void changeRotation(int angle);
        void settings();
        void library();
        void quickAdd();
        void choosePhoto();
        void exitPhoto();
        void switchLens();
        void capture();
        void previewSizeChanged();
        void changeZoom(int index);
        void toggleGrid();
        void cycleTimer();
    }

    final Activity activity;
    final FrameLayout root;
    final LinearLayout content;
    final FrameLayout previewHost;
    final FrameLayout previewFrame;
    final FrameLayout previewBox;
    final SurfaceView surfaceView;
    final ImageView photoView;
    final OverlayView overlayView;
    final View shutter;
    private final TextView ratio34;
    private final TextView ratio916;
    private final TextView lensTag, zoomShortcut, title, photoGrid, change;
    private final LinearLayout lens, gallery, fans, secondRow, assetInfo, depthStrip;
    private final View flip, reset, settings, add;
    private final FrameLayout candy;
    private final TextView assetName;
    private final TextView assetSubtitle;
    private final ImageView assetIcon;
    private final View flash;
    private final LinearLayout header, tools, extra, zoomRow, active, deck;
    private final TextView hint, timerButton, gridButton, zoomLabel, countdown;
    private final SeekBar zoomBar,rotationBar;
    private final LinearLayout zoomNormal,rotationControls;
    private final TextView rotationLabel, rotateShortcut, minus, plus, upright, done, one, zoomDone;
    private boolean editingRotation, updatingRotation, editingZoom, photo, lite, front;
    private final Corners corners;
    private final ScrollView landscapeRail;
    private final LinearLayout railContent, rail;
    private int layerCount, toolsHeight, rowHeight, deckHeight;
    private boolean updatingZoom;
    private boolean landscape;
    private final Map<String, Bitmap> icons = new HashMap<>();

    CameraUi(Activity activity, Actions actions) {
        this.activity = activity;
        root = new FrameLayout(activity);
        root.setBackgroundColor(PAPER);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFFFAF2, 0xFFFFF5E9, 0xFFFBECDC}));
        content.setPadding(dp(4), 0, dp(4), dp(4));
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        header = row();
        header.setPadding(dp(5), 0, dp(2), 0);
        title = text("一个魂儿相机", 17, INK, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        fans = row();
        for (String fan : new String[]{"bella","diana","nailin","xinyi","sinuo"})
            fans.addView(image("fan_"+fan), new LinearLayout.LayoutParams(dp(24), dp(27)));
        header.addView(fans, new LinearLayout.LayoutParams(-2,-1));
        depthStrip = row();
        depthStrip.setGravity(Gravity.CENTER);
        header.setVisibility(View.GONE);
        tools = row();
        secondRow = row();
        candy = new FrameLayout(activity);
        candy.addView(new CandyBackground(activity), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout segments = row();
        segments.setPadding(dp(11), dp(4), dp(11), dp(4));
        ratio34 = text("3:4", 13, INK, true);
        ratio916 = text("9:16", 13, INK, true);
        ratio34.setGravity(Gravity.CENTER);
        ratio916.setGravity(Gravity.CENTER);
        ratio34.setContentDescription("画幅 3:4");
        ratio916.setContentDescription("画幅 9:16");
        ratio34.setOnClickListener(v -> actions.chooseAspect(0));
        ratio916.setOnClickListener(v -> actions.chooseAspect(1));
        segments.addView(ratio34, new LinearLayout.LayoutParams(0, -1, 1));
        segments.addView(ratio916, new LinearLayout.LayoutParams(0, -1, 1));
        candy.addView(segments, new FrameLayout.LayoutParams(-1, -1));
        photoGrid = compactButton("网格 关", actions::toggleGrid);
        gallery = (LinearLayout)iconKey("album", "相册", 26, 11, actions::choosePhoto);
        flip = iconKey("flip", "翻转", 26, 11, actions::flip);
        reset = iconKey("reset", "重置", 26, 11, actions::reset);
        settings = iconKey("settings", "设置", 26, 11, actions::settings);
        extra = row();
        timerButton = compactButton("倒计时 关", actions::cycleTimer);
        gridButton = compactButton("网格 关", actions::toggleGrid);
        zoomShortcut = compactButton("变焦 1×", () -> showZoom());
        zoomShortcut.setBackground(round(LAVENDER,12,0,0));
        zoomRow = row();
        zoomRow.addView(extra,new LinearLayout.LayoutParams(-1,-1));
        zoomNormal=row();
        zoomNormal.setVisibility(View.GONE);
        zoomRow.addView(zoomNormal,new LinearLayout.LayoutParams(-1,-1));
        zoomLabel = text("镜头 1.0×", 13, INK, true);
        zoomLabel.setGravity(Gravity.CENTER);
        zoomBar = new SeekBar(activity);
        tint(zoomBar);
        zoomBar.setContentDescription("镜头变焦");
        zoomBar.setEnabled(false);
        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingZoom) actions.changeZoom(progress);
            }
        });
        one = compactButton("1×", () -> actions.changeZoom(0));
        zoomDone = compactButton("完成", () -> showRotationControls(false,0));
        rotationControls=row();
        rotationLabel=text("0°",13,INK,true);rotationLabel.setGravity(Gravity.CENTER);
        minus=compactButton("−1°",()->changeRotationBy(-1,actions));
        rotationBar=new SeekBar(activity);tint(rotationBar);rotationBar.setMax(360);rotationBar.setProgress(180);
        rotationBar.setContentDescription("当前素材旋转角度");
        rotationBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                rotationLabel.setText((value-180)+"°");
                if(user&&!updatingRotation)actions.changeRotation(value-180);
            }
        });
        plus=compactButton("+1°",()->changeRotationBy(1,actions));
        upright=compactButton("回正",()->actions.changeRotation(0));
        done=compactButton("完成",actions::rotate);
        rotationControls.setVisibility(View.GONE);
        zoomRow.addView(rotationControls,new LinearLayout.LayoutParams(-1,-1));


        // A weighted host keeps the frame and all controls visible on short as well as tall phones.
        previewHost = new FrameLayout(activity);
        previewHost.setClipChildren(true);
        previewHost.setClipToPadding(true);
        content.addView(previewHost, new LinearLayout.LayoutParams(-1, 0, 1));
        previewFrame = new FrameLayout(activity);
        previewFrame.setPadding(dp(2), dp(2), dp(2), dp(2));
        previewFrame.setBackground(round(0xFFF1D3BE, 23, 0xFFFFFDF8, 1));
        previewFrame.setClipToOutline(true);
        previewHost.addView(previewFrame, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        previewBox = new FrameLayout(activity);
        previewBox.setBackground(round(Color.BLACK, 21, 0, 0));
        previewBox.setClipToOutline(true);
        previewBox.setClipChildren(true);
        previewFrame.addView(previewBox, new FrameLayout.LayoutParams(-1, -1));
        surfaceView = new SurfaceView(activity);
        surfaceView.setZOrderOnTop(false);
        previewBox.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        photoView = new ImageView(activity);
        photoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photoView.setVisibility(View.GONE);
        photoView.setContentDescription("相册底图");
        previewBox.addView(photoView, new FrameLayout.LayoutParams(-1, -1));
        overlayView = new OverlayView(activity);
        previewBox.addView(overlayView, new FrameLayout.LayoutParams(-1, -1));
        corners = new Corners(activity);
        previewBox.addView(corners, new FrameLayout.LayoutParams(-1, -1));
        countdown = text("", 68, Color.WHITE, true);
        countdown.setGravity(Gravity.CENTER);
        countdown.setShadowLayer(dp(4), 0, dp(2), 0xAA000000);
        countdown.setVisibility(View.GONE);
        previewBox.addView(countdown, new FrameLayout.LayoutParams(-1, -1));
        flash = new View(activity);
        flash.setBackgroundColor(Color.WHITE);
        flash.setAlpha(0);
        flash.setVisibility(View.GONE);
        previewBox.addView(flash, new FrameLayout.LayoutParams(-1, -1));
        previewHost.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) actions.previewSizeChanged();
        });

        active = row();
        active.setBackground(round(LAVENDER, 19, 0xFFFFF7FF, 1));
        assetIcon = image("fan_nailin");
        assetInfo = row();
        assetName = text("乃琳 · 夏日冰淇淋", 13, 0xFF5B506B, true);
        assetName.setMaxLines(1);
        assetName.setEllipsize(TextUtils.TruncateAt.END);
        assetSubtitle = text("", 11, MUTED, false);
        assetSubtitle.setSingleLine();
        rotateShortcut=text("旋转",13,0xFF75617F,true);
        rotateShortcut.setGravity(Gravity.CENTER);
        rotateShortcut.setOnClickListener(v->actions.rotate());
        change = text("素材库 ›", 13, 0xFF75617F, true);
        active.setContentDescription("管理多成员合影素材");
        active.setOnClickListener(v -> actions.library());
        deck = row();
        deck.setGravity(Gravity.CENTER);
        deck.setPadding(dp(7), dp(2), dp(7), dp(3));
        GradientDrawable deckBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFCE3CF, 0xFFF8E2E3, 0xFFEDE0F3});
        deckBg.setCornerRadius(dp(25));
        deckBg.setStroke(dp(1), 0xFFFFF9F2);
        deck.setBackground(deckBg);
        add = iconKey("library", "＋ 添加", 40, 12, actions::quickAdd);
        shutter = iconKey("shutter", "拍照", 48, 12, actions::capture);
        lens = (LinearLayout) iconKey("switch", "切换镜头", 40, 12,
                () -> { if (photo) actions.exitPhoto(); else actions.switchLens(); });
        lensTag = (TextView) lens.getChildAt(1);
        deck.addView(add, new LinearLayout.LayoutParams(0,-1,1));
        deck.addView(shutter, new LinearLayout.LayoutParams(0,-1,1.1f));
        deck.addView(lens, new LinearLayout.LayoutParams(0,-1,1));
        hint = text("单指拖动 · 双指缩放旋转 · × 移除", 11, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setVisibility(View.GONE);
        rail = new LinearLayout(activity);
        rail.setOrientation(LinearLayout.VERTICAL);
        landscapeRail = new ScrollView(activity);
        landscapeRail.setFillViewport(true);
        landscapeRail.setVerticalScrollBarEnabled(false);
        railContent = new LinearLayout(activity);
        railContent.setOrientation(LinearLayout.VERTICAL);
        railContent.setGravity(Gravity.CENTER_VERTICAL);
        landscapeRail.addView(railContent, new ScrollView.LayoutParams(-1, -2));
        rail.addView(landscapeRail, new LinearLayout.LayoutParams(-1, 0, 1));
        arrangeControls();
        activity.setContentView(root);
        setAspect(0);
    }

    private TextView compactButton(String label, Runnable action) {
        TextView button = text(label, 12, INK, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(round(0xFFFFE5DC, 12, 0xFFF0D7C7, 1));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private static void detach(View... controls) {
        for (View child : controls) {
            ViewGroup parent = (ViewGroup) child.getParent();
            if (parent != null) parent.removeView(child);
        }
    }

    private static LinearLayout.LayoutParams slot() {
        return new LinearLayout.LayoutParams(0, -1, 1f);
    }

    private void smallText(TextView v, int max) {
        v.setMaxLines(1);
        v.setAutoSizeTextTypeUniformWithConfiguration(9, max, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    // Depth status stays outside the picture and cannot steal a drag or a delete tap.
    void attachDepthControls(TextView reference, TextView size) {
        depthStrip.addView(reference, new LinearLayout.LayoutParams(0, -1, 1.45f));
        LinearLayout.LayoutParams right = slot();
        right.leftMargin = dp(4);
        depthStrip.addView(size, right);
        arrangeControls();
    }

    void setLandscape(boolean landscape) {
        if (this.landscape == landscape) return;
        this.landscape = landscape;
        arrangeControls();
    }

    private void arrangeControls() {
        // Re-parent the controls only. Reattaching SurfaceView would restart the camera.
        detach(header, tools, secondRow, depthStrip, active, zoomRow, deck, hint, rail);
        detach(candy, photoGrid, settings, gallery, flip, reset);
        boolean full = depthStrip.getChildCount() > 0;
        android.content.res.Configuration config = activity.getResources().getConfiguration();
        boolean tablet = config.smallestScreenWidthDp >= 600;
        boolean shortScreen = config.screenHeightDp < (landscape ? 318 : 640);
        toolsHeight = dp(shortScreen ? 42 : 46);
        rowHeight = dp(shortScreen ? 38 : 42);
        deckHeight = dp(shortScreen ? 62 : landscape ? 68 : 72);
        int width = config.screenWidthDp;
        int railWidth = tablet ? Math.min(218, Math.max(180, width/5))
                : Math.min(156, Math.max(144, width * 19 / 100));
        int first = landscape ? dp(railWidth - 42) : dp(Math.min(124, Math.max(96, width / 3)));
        tools.addView(candy, new LinearLayout.LayoutParams(first, dp(40)));
        tools.addView(photoGrid, new LinearLayout.LayoutParams(first, dp(36)));
        for (View v : new View[]{gallery, flip, reset}) (landscape ? secondRow : tools).addView(v,slot());
        tools.addView(settings, slot());
        ratio34.setText(landscape ? "4:3" : "3:4");
        ratio916.setText(landscape ? "16:9" : "9:16");
        for (TextView t : new TextView[]{ratio34, ratio916}) {
            t.setContentDescription("画幅 " + t.getText());
            smallText(t, 13);
        }
        if (landscape) {
            content.setOrientation(LinearLayout.HORIZONTAL);
            previewHost.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
            LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(dp(railWidth), -1);
            side.leftMargin = dp(5);
            content.addView(rail, side);
            railContent.addView(tools, new LinearLayout.LayoutParams(-1, toolsHeight));
            railContent.addView(secondRow, new LinearLayout.LayoutParams(-1, toolsHeight));
            if (full) railContent.addView(depthStrip, new LinearLayout.LayoutParams(-1, rowHeight));
            railContent.addView(active, new LinearLayout.LayoutParams(-1, toolsHeight));
            railContent.addView(zoomRow, new LinearLayout.LayoutParams(-1, rowHeight));
            // Even in a very short split-screen window the shutter never scrolls away.
            rail.addView(deck, new LinearLayout.LayoutParams(-1, deckHeight));
            landscapeRail.scrollTo(0,0);
        } else {
            content.setOrientation(LinearLayout.VERTICAL);
            previewHost.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
            fans.setVisibility(full ? View.GONE : View.VISIBLE);
            smallText(title, full ? 16 : 18);
            if (full) header.addView(depthStrip, new LinearLayout.LayoutParams(
                    dp(Math.max(134, Math.min(214, width * 55 / 100))), rowHeight-dp(2)));
            header.setVisibility(full ? View.VISIBLE : View.GONE);
            content.addView(header,0,new LinearLayout.LayoutParams(-1,rowHeight));
            content.addView(tools,1,new LinearLayout.LayoutParams(-1,toolsHeight));
            content.addView(active,new LinearLayout.LayoutParams(-1,rowHeight));
            content.addView(zoomRow,new LinearLayout.LayoutParams(-1,rowHeight));
            content.addView(deck,new LinearLayout.LayoutParams(-1,deckHeight));
            content.addView(hint,new LinearLayout.LayoutParams(-1,dp(20)));
        }
        depthStrip.setPadding(0, dp(1), 0, dp(1));
        arrangeSelection();
        arrangeSliders();
        deck.setPadding(dp(landscape?1:7), dp(2), dp(landscape?1:7), dp(2));
        for (View key : new View[]{add, shutter, lens}) {
            int size = dp(key==shutter ? (shortScreen?41:landscape?45:48) : (landscape?35:40));
            LinearLayout button = (LinearLayout)key;
            button.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(size,size));
            smallText((TextView)button.getChildAt(1), landscape ? 11 : 12);
        }
        updatePanel();
    }

    private void arrangeSelection() {
        active.removeAllViews();
        assetInfo.removeAllViews();
        active.setPadding(dp(landscape?4:8),0,dp(landscape?2:10),0);
        assetInfo.setOrientation(landscape ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        assetInfo.setGravity(Gravity.CENTER_VERTICAL);
        assetInfo.setPadding(dp(landscape?2:6),0,dp(2),0);
        assetName.setTextSize(landscape ? 11 : 13);
        assetName.setMaxLines(1);
        active.addView(assetIcon, new LinearLayout.LayoutParams(dp(landscape?23:32),dp(landscape?23:32)));
        assetInfo.addView(assetName,landscape ? new LinearLayout.LayoutParams(-1,-2)
                : new LinearLayout.LayoutParams(0,-2,1));
        if (landscape) assetInfo.addView(assetSubtitle, new LinearLayout.LayoutParams(-1,dp(16)));
        else active.addView(assetSubtitle, new LinearLayout.LayoutParams(-2,-2));
        active.addView(assetInfo, slot());
        smallText(rotateShortcut, landscape ? 12 : 13);
        active.addView(rotateShortcut,new LinearLayout.LayoutParams(dp(landscape?38:49),-1));
        if (!landscape) active.addView(change,new LinearLayout.LayoutParams(-2,-2));
        updateLayerCount();
    }

    private void updateLayerCount() {
        String count = layerCount > 0 ? layerCount+" 层" : "";
        assetSubtitle.setText(landscape ? (layerCount > 0 ? count+" · " : "")+"素材库 ›" : " "+count);
    }

    private void arrangeSliders() {
        extra.removeAllViews();
        for(TextView key : new TextView[]{timerButton, gridButton, zoomShortcut}) {
            smallText(key,12);
            LinearLayout.LayoutParams lp = slot();
            lp.topMargin = lp.bottomMargin = dp(2);
            lp.leftMargin = key==timerButton?0:dp(landscape?3:6);
            extra.addView(key, lp);
        }
        detach(zoomLabel, one, zoomDone, zoomBar, rotationLabel, minus, plus, rotationBar, upright, done);
        zoomNormal.removeAllViews();
        rotationControls.removeAllViews();
        for (LinearLayout controls : new LinearLayout[]{zoomNormal, rotationControls}) {
            controls.setOrientation(landscape?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        }
        if (landscape) {
            // A full-width slider and a second row of keys in place of the secondary tools.
            LinearLayout zoomOptions = row(), angle = row(), fine = row();
            zoomOptions.addView(zoomLabel,slot());
            zoomOptions.addView(one,slot());
            zoomOptions.addView(zoomDone,slot());
            zoomNormal.addView(zoomBar,new LinearLayout.LayoutParams(-1,0,1));
            zoomNormal.addView(zoomOptions,new LinearLayout.LayoutParams(-1,0,1));
            angle.addView(rotationLabel,new LinearLayout.LayoutParams(dp(40),-1));
            angle.addView(rotationBar,slot());
            for (TextView v : new TextView[]{minus,upright,plus}) fine.addView(v,slot());
            rotationControls.addView(angle,new LinearLayout.LayoutParams(-1,0,1));
            rotationControls.addView(fine,new LinearLayout.LayoutParams(-1,0,1));
        } else {
            zoomNormal.addView(zoomLabel, new LinearLayout.LayoutParams(dp(52),-1));
            zoomNormal.addView(zoomBar,slot());
            zoomNormal.addView(one,new LinearLayout.LayoutParams(dp(46),-1));
            zoomNormal.addView(zoomDone,new LinearLayout.LayoutParams(dp(50),-1));
            rotationControls.addView(rotationLabel,new LinearLayout.LayoutParams(dp(42),-1));
            rotationControls.addView(minus,new LinearLayout.LayoutParams(dp(36),-1));
            rotationControls.addView(rotationBar,slot());
            rotationControls.addView(plus,new LinearLayout.LayoutParams(dp(36),-1));
            rotationControls.addView(upright,new LinearLayout.LayoutParams(dp(43),-1));
            rotationControls.addView(done,new LinearLayout.LayoutParams(dp(43),-1));
        }
    }

    private void updatePanel() {
        boolean adjusting = editingRotation || editingZoom;
        candy.setVisibility(photo ? View.GONE : View.VISIBLE);
        photoGrid.setVisibility(photo ? View.VISIBLE : View.GONE);
        tools.setVisibility(!landscape && photo && adjusting ? View.GONE : View.VISIBLE);
        secondRow.setVisibility(adjusting ? View.GONE : View.VISIBLE);
        zoomRow.setVisibility(photo && !adjusting ? View.GONE : View.VISIBLE);
        int height = landscape && adjusting ? rowHeight + toolsHeight : photo ? toolsHeight : rowHeight;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)zoomRow.getLayoutParams();
        if (lp.height != height) { lp.height=height; zoomRow.setLayoutParams(lp); }
        extra.setVisibility(adjusting ? View.GONE : View.VISIBLE);
        zoomNormal.setVisibility(editingZoom ? View.VISIBLE : View.GONE);
        rotationControls.setVisibility(editingRotation ? View.VISIBLE : View.GONE);
        rotateShortcut.setText(editingRotation?"完成":"旋转");
        setLens(front,0);
    }

    void setPhotoMode(boolean active, boolean lite) {
        this.photo = active;
        this.lite = lite;
        photoView.setVisibility(active ? View.VISIBLE : View.GONE);
        surfaceView.setVisibility(active ? View.GONE : View.VISIBLE);
        previewFrame.setClipToOutline(!active);
        previewBox.setClipToOutline(!active);
        previewBox.setBackground(active ? new android.graphics.drawable.ColorDrawable(Color.BLACK)
                : round(Color.BLACK,21,0,0));
        corners.photo = active;
        corners.focusState = 0;
        corners.invalidate();
        title.setText(active?"相册编辑":"一个魂儿相机");
        ((TextView)gallery.getChildAt(1)).setText(active?"换图":"相册");
        gallery.setContentDescription(active?"更换相册照片":"从相册选择照片");
        setCountdown(0);
        showRotationControls(false,0);
    }

    private void showZoom() {
        if (photo) return;
        editingZoom=true;
        editingRotation=false;
        updatePanel();
    }
    boolean isRotationEditing(){return editingRotation;}
    void showRotationControls(boolean show,float angle){
        editingRotation=show;
        editingZoom=false;
        updatePanel();
        if(show)setRotationAngle(angle);
    }
    void setRotationAngle(float angle){
        updatingRotation=true;
        int value=Math.max(-180,Math.min(180,Math.round(angle)));
        rotationBar.setProgress(value+180);
        rotationLabel.setText(value+"°");
        updatingRotation=false;
    }
    private void changeRotationBy(int delta,Actions actions){
        int angle=Math.max(-180,Math.min(180,rotationBar.getProgress()-180+delta));
        actions.changeRotation(angle);
    }

    void setZoom(int max, int index, float ratio, boolean enabled) {
        updatingZoom = true;
        zoomBar.setMax(Math.max(1, max));
        zoomBar.setProgress(index);
        zoomBar.setEnabled(enabled);
        zoomLabel.setText(String.format(java.util.Locale.US, "%.1f×", ratio));
        zoomShortcut.setText(String.format(java.util.Locale.US,landscape?"%.1f×":"变焦 %.1f×",ratio));
        zoomShortcut.setContentDescription("镜头变焦 "+zoomLabel.getText());
        zoomShortcut.setEnabled(enabled);
        zoomShortcut.setAlpha(enabled?1f:.5f);
        updatingZoom = false;
    }

    void setGrid(boolean enabled) {
        gridButton.setBackground(round(enabled?LAVENDER:0xFFFFE5DC,12,0,0));
        photoGrid.setBackground(round(enabled?LAVENDER:PINK,13,0,0));
        corners.grid = enabled;
        corners.invalidate();
        gridButton.setText(enabled ? "网格 开" : "网格 关");
        photoGrid.setText(gridButton.getText());
    }

    void setTimer(int seconds) {
        timerButton.setBackground(round(seconds>0?LAVENDER:0xFFFFE5DC,12,0,0));
        timerButton.setText(seconds == 0 ? "倒计时 关" : "倒计时 " + seconds + "秒");
    }

    void setCountdown(int seconds) {
        countdown.setText(String.valueOf(seconds));
        countdown.setVisibility(seconds > 0 ? View.VISIBLE : View.GONE);
        String action = photo ? (lite ? "保存" : "完成") : "拍照";
        shutter.setContentDescription(seconds > 0 ? "取消倒计时" : action);
        ((TextView) ((LinearLayout) shutter).getChildAt(1)).setText(seconds > 0 ? "取消" : action);
    }

    void showFocus(float x, float y, int state) {
        corners.focusX = x; corners.focusY = y; corners.focusState = state;
        corners.invalidate();
    }

    static void tint(SeekBar bar) {
        android.content.res.ColorStateList color=android.content.res.ColorStateList.valueOf(0xFF9572AE);
        bar.setThumbTintList(color);
        bar.setProgressTintList(color);
    }

    int dp(float value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }

    LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    TextView text(String value, float sp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setIncludeFontPadding(false);
        return view;
    }

    GradientDrawable round(int color, float radius, int strokeColor, int strokeWidth) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (strokeWidth > 0) bg.setStroke(dp(strokeWidth), strokeColor);
        return bg;
    }

    Bitmap bitmap(String name) {
        Bitmap bitmap = icons.get(name);
        if (bitmap != null) return bitmap;
        try (InputStream stream = activity.getAssets().open("ui/" + name + ".png")) {
            bitmap = BitmapFactory.decodeStream(stream);
            if (bitmap != null) icons.put(name, bitmap);
        } catch (IOException ignored) { }
        return bitmap;
    }

    ImageView image(String name) {
        ImageView view = new ImageView(activity);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImageBitmap(bitmap(name));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    View iconKey(String name, String label, int imageDp, int labelSp, Runnable action) {
        LinearLayout key = new LinearLayout(activity);
        key.setOrientation(LinearLayout.VERTICAL);
        key.setGravity(Gravity.CENTER);
        key.setPadding(dp(1), dp(1), dp(1), dp(1));
        View icon = "album".equals(name) ? new AlbumIcon(activity) : image(name);
        key.addView(icon, new LinearLayout.LayoutParams(dp(imageDp), dp(imageDp)));
        TextView caption = text(label, labelSp, INK, true);
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(1);
        key.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        key.setContentDescription(label);
        key.setFocusable(true);
        key.setClickable(true);
        key.setOnClickListener(v -> action.run());
        key.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(.92f).scaleY(.92f).setDuration(85).start();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
            }
            return false;
        });
        return key;
    }

    void setAsset(String name, String icon, boolean imported) {
        setAsset(name,icon,imported,1);
    }
    void setAsset(String name,String icon,boolean imported,int count) {
        assetName.setText(name);
        assetIcon.setImageBitmap(bitmap(icon));
        layerCount = count;
        updateLayerCount();
        active.setContentDescription("管理素材，"+name+"，共"+count+"层");
        rotateShortcut.setEnabled(count>0);
        rotateShortcut.setAlpha(count>0?1f:.45f);
        hint.setText("单指拖动 · 双指缩放旋转 · × 移除");
    }

    void setAspect(int mode) {
        ratio34.setBackground(mode == 0 ? round(0xFFFFFCF7, 12, 0, 0) : null);
        ratio916.setBackground(mode == 1 ? round(0xFFFFFCF7, 12, 0, 0) : null);
        ratio34.setSelected(mode == 0);
        ratio916.setSelected(mode == 1);
    }

    void setLens(boolean isFront, int mode) {
        front = isFront;
        lensTag.setText(photo ? "回相机" : landscape ? "切换" : isFront ? "前置 · 切换" : "后置 · 切换");
        lens.setContentDescription(photo ? "返回相机" : "切换镜头");
    }

    void layoutPreview(float targetRatio, float cameraRatio, float softwareZoom) {
        if (!landscape && previewHost.getWidth()>0) {
            int spare=content.getHeight()-content.getPaddingBottom()-toolsHeight-(photo?1:2)*rowHeight-deckHeight
                    -dp(4)-Math.round((previewHost.getWidth()-dp(4))/targetRatio);
            header.setVisibility(depthStrip.getChildCount()>0||spare>=rowHeight?View.VISIBLE:View.GONE);
            hint.setVisibility(spare>=rowHeight+dp(20)?View.VISIBLE:View.GONE);
        }
        int padding = dp(4);
        int availW = previewHost.getWidth() - padding;
        int availH = previewHost.getHeight() - padding;
        if (availW < 1 || availH < 1) return;
        int w = Math.max(1, Math.min(availW, (int) (availH * targetRatio)));
        int h = Math.max(1, Math.min(availH, Math.round(w / targetRatio)));
        FrameLayout.LayoutParams frameLp = (FrameLayout.LayoutParams) previewFrame.getLayoutParams();
        if (frameLp.width != w + padding || frameLp.height != h + padding) {
            frameLp.width = w + padding;
            frameLp.height = h + padding;
            previewFrame.setLayoutParams(frameLp);
        }
        if (photo) return;
        // Match the camera buffer's aspect ratio and center-crop within the selected output frame.
        int surfaceW = Math.round(Math.max(w, h * cameraRatio) * softwareZoom);
        int surfaceH = Math.round(Math.max(h, w / cameraRatio) * softwareZoom);
        FrameLayout.LayoutParams surfaceLp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (surfaceLp.width != surfaceW || surfaceLp.height != surfaceH) {
            surfaceLp.width = surfaceW;
            surfaceLp.height = surfaceH;
            surfaceView.setLayoutParams(surfaceLp);
        }
    }

    void setBusy(boolean busy) {
        shutter.setAlpha(busy ? .62f : 1f);
        shutter.setEnabled(!busy);
        gallery.setEnabled(!busy);
        lens.setEnabled(!busy);
    }

    void flash() {
        flash.animate().cancel();
        flash.setVisibility(View.VISIBLE);
        flash.setAlpha(.84f);
        flash.animate().alpha(0).setDuration(180)
                .withEndAction(() -> flash.setVisibility(View.GONE)).start();
    }

    /** Two little instant prints, kept sharp even at the smallest toolbar size. */
    private static final class AlbumIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        AlbumIcon(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.scale(getWidth()/28f,getHeight()/28f);
            canvas.save();
            canvas.rotate(-11,14,14);
            paint.setColor(0xFFDB8BA4);
            canvas.drawRoundRect(1.5f,3,23,23,5,5,paint);
            paint.setColor(0xFFFFCBD1);
            canvas.drawRoundRect(2.5f,3,22,22,4,4,paint);
            canvas.restore();
            canvas.rotate(6,14,14);
            paint.setColor(0xFFAC7EA2);
            canvas.drawRoundRect(5,6,27,26,5,5,paint);
            paint.setColor(0xFFFFF7F7);
            canvas.drawRoundRect(6,6,26,25,4,4,paint);
            paint.setColor(0xFFCFDBFA);
            canvas.drawRoundRect(8,8,24,22,2,2,paint);
            paint.setColor(0xFFFFDD75);
            canvas.drawCircle(12,12,2.25f,paint);
            Path peaks = new Path();
            peaks.moveTo(8,20); peaks.lineTo(12,16); peaks.lineTo(15,18);
            peaks.lineTo(19,13); peaks.lineTo(24,19); peaks.lineTo(24,21);
            peaks.quadTo(24,22,22,22); peaks.lineTo(10,22); peaks.quadTo(8,22,8,20);
            paint.setColor(0xFF937CAE);
            canvas.drawPath(peaks,paint);
            canvas.restore();
        }
    }

    /** Pink candy-wrapper silhouette around the two ratio selectors. */
    private static final class CandyBackground extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CandyBackground(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float wing = h * .27f;
            paint.setColor(0xFFEFB7CF);
            Path left = new Path();
            left.moveTo(0, h * .13f); left.lineTo(wing + 5, h * .31f);
            left.lineTo(wing + 5, h * .69f); left.lineTo(0, h * .87f);
            left.lineTo(3, h * .5f); left.close();
            canvas.drawPath(left, paint);
            canvas.save(); canvas.translate(w, 0); canvas.scale(-1, 1);
            canvas.drawPath(left, paint); canvas.restore();
            paint.setColor(0xFFF5C9DA);
            canvas.drawRoundRect(new RectF(wing, h * .06f, w - wing, h * .94f), h * .32f, h * .32f, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f); paint.setColor(0xFFFFE9EE);
            canvas.drawRoundRect(new RectF(wing + 1, h * .06f + 1, w - wing - 1, h * .94f - 1), h * .32f, h * .32f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private static final class Corners extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean grid,photo;
        float focusX, focusY;
        int focusState;
        Corners(Context context) {
            super(context);
            paint.setColor(0xCFFFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(getResources().getDisplayMetrics().density * 1.6f);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override protected void onDraw(Canvas canvas) {
            float inset = getResources().getDisplayMetrics().density * 10;
            float length = getResources().getDisplayMetrics().density * 12;
            float w = getWidth(), h = getHeight();
            Path p = new Path();
            p.moveTo(inset, inset + length); p.lineTo(inset, inset); p.lineTo(inset + length, inset);
            p.moveTo(w - inset - length, inset); p.lineTo(w - inset, inset); p.lineTo(w - inset, inset + length);
            p.moveTo(inset, h - inset - length); p.lineTo(inset, h - inset); p.lineTo(inset + length, h - inset);
            p.moveTo(w - inset - length, h - inset); p.lineTo(w - inset, h - inset); p.lineTo(w - inset, h - inset - length);
            paint.setColor(0xCFFFFFFF);
            if (!photo) canvas.drawPath(p, paint);
            if (grid) {
                paint.setColor(0x80FFFFFF);
                for (int i = 1; i <= 2; i++) {
                    canvas.drawLine(w * i / 3, 0, w * i / 3, h, paint);
                    canvas.drawLine(0, h * i / 3, w, h * i / 3, paint);
                }
            }
            if (focusState > 0) {
                float radius = 23 * getResources().getDisplayMetrics().density;
                paint.setColor(focusState == 2 ? 0xFF96E993 : focusState == 3 ? 0xFFFF7575 : 0xFFFFDB74);
                canvas.drawRect(focusX - radius, focusY - radius, focusX + radius, focusY + radius, paint);
            }
        }
    }
}
