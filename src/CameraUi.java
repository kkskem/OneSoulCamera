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

/** The camera's themed views. Camera and image composition remain in MainActivity. */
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
    final OverlayView overlayView;
    final View shutter;
    private final TextView ratio34;
    private final TextView ratio916;
    private final TextView lensTag, zoomShortcut;
    private final TextView assetName;
    private final TextView assetSubtitle;
    private final ImageView assetIcon;
    private final View flash;
    private final LinearLayout header, tools, extra, zoomRow, active, deck;
    private final TextView hint, timerButton, gridButton, zoomLabel, countdown;
    private final SeekBar zoomBar,rotationBar;
    private final LinearLayout zoomNormal,rotationControls;
    private final TextView rotationLabel,rotateShortcut;
    private boolean editingRotation,updatingRotation;
    private final Corners corners;
    private final ScrollView landscapeRail;
    private final LinearLayout railContent;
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
        TextView title = text("一个魂儿相机", 19, INK, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (String fan : new String[]{"bella","diana","nailin","xinyi","sinuo"})
            header.addView(image("fan_"+fan), new LinearLayout.LayoutParams(dp(25), dp(28)));
        header.setVisibility(View.GONE);
        content.addView(header, new LinearLayout.LayoutParams(-1, dp(40)));
        tools = row();
        tools.setPadding(dp(3), 0, dp(3), 0);
        FrameLayout candy = new FrameLayout(activity);
        candy.addView(new CandyBackground(activity), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout segments = row();
        segments.setPadding(dp(15), dp(6), dp(15), dp(6));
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
        tools.addView(candy, new LinearLayout.LayoutParams(dp(122), dp(44)));
        tools.addView(iconKey("flip", "翻转", 29, 11, actions::flip), new LinearLayout.LayoutParams(0,-1,1));
        tools.addView(iconKey("reset", "重置", 29, 11, actions::reset), new LinearLayout.LayoutParams(0,-1,1));
        tools.addView(iconKey("settings", "设置", 29, 11, actions::settings), new LinearLayout.LayoutParams(0,-1,1));
        content.addView(tools, new LinearLayout.LayoutParams(-1, dp(52)));
        extra = row();
        timerButton = compactButton("倒计时 关", actions::cycleTimer);
        gridButton = compactButton("网格 关", actions::toggleGrid);
        extra.addView(timerButton, new LinearLayout.LayoutParams(0, dp(40), 1));
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(0, dp(40), 1);
        gridLp.leftMargin = dp(8);
        extra.addView(gridButton, gridLp);
        zoomShortcut = compactButton("变焦 1×", () -> showZoom());
        LinearLayout.LayoutParams zlp=new LinearLayout.LayoutParams(0,dp(40),1);
        zlp.leftMargin=dp(8);
        extra.addView(zoomShortcut,zlp);
        zoomRow = row();
        zoomRow.addView(extra,new LinearLayout.LayoutParams(-1,-1));
        zoomNormal=row();
        zoomNormal.setVisibility(View.GONE);
        zoomRow.addView(zoomNormal,new LinearLayout.LayoutParams(-1,-1));
        zoomLabel = text("镜头 1.0×", 13, INK, true);
        zoomLabel.setMinWidth(dp(51));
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
        zoomNormal.addView(zoomLabel, new LinearLayout.LayoutParams(-2, -2));
        zoomNormal.addView(zoomBar, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView one = compactButton("1×", () -> actions.changeZoom(0));
        zoomNormal.addView(one, new LinearLayout.LayoutParams(dp(48), dp(40)));
        zoomNormal.addView(compactButton("完成", () -> showRotationControls(false,0)),
                new LinearLayout.LayoutParams(dp(54),dp(40)));
        rotationControls=row();
        rotationLabel=text("0°",13,INK,true);rotationLabel.setGravity(Gravity.CENTER);
        rotationControls.addView(rotationLabel,new LinearLayout.LayoutParams(dp(43),dp(36)));
        TextView minus=compactButton("−1°",()->changeRotationBy(-1,actions));
        rotationControls.addView(minus,new LinearLayout.LayoutParams(dp(35),dp(36)));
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
        rotationControls.addView(rotationBar,new LinearLayout.LayoutParams(0,dp(40),1));
        TextView plus=compactButton("+1°",()->changeRotationBy(1,actions));
        rotationControls.addView(plus,new LinearLayout.LayoutParams(dp(35),dp(36)));
        TextView upright=compactButton("回正",()->actions.changeRotation(0));
        rotationControls.addView(upright,new LinearLayout.LayoutParams(dp(43),dp(36)));
        TextView done=compactButton("完成",actions::rotate);
        rotationControls.addView(done,new LinearLayout.LayoutParams(dp(43),dp(36)));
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
        active.setPadding(dp(7), dp(3), dp(10), dp(3));
        active.setBackground(round(LAVENDER, 19, 0xFFFFF7FF, 1));
        assetIcon = image("fan_nailin");
        active.addView(assetIcon, new LinearLayout.LayoutParams(dp(33), dp(33)));
        LinearLayout assetInfo = new LinearLayout(activity);
        assetInfo.setOrientation(LinearLayout.HORIZONTAL);
        assetInfo.setPadding(dp(7), 0, dp(6), 0);
        assetName = text("乃琳 · 夏日冰淇淋", 13, 0xFF5B506B, true);
        assetName.setMaxLines(1);
        assetName.setEllipsize(TextUtils.TruncateAt.END);
        assetSubtitle = text("", 11, MUTED, false);
        assetInfo.addView(assetName);
        active.addView(assetSubtitle, new LinearLayout.LayoutParams(-2,-2));
        active.addView(assetInfo, new LinearLayout.LayoutParams(0, -2, 1));
        rotateShortcut=text("旋转",13,0xFF75617F,true);
        rotateShortcut.setGravity(Gravity.CENTER);
        rotateShortcut.setPadding(dp(8),0,dp(8),0);
        rotateShortcut.setOnClickListener(v->actions.rotate());
        active.addView(rotateShortcut,new LinearLayout.LayoutParams(-2,dp(44)));
        TextView change = text("素材库 ›", 13, 0xFF75617F, true);
        active.addView(change, new LinearLayout.LayoutParams(-2, -2));
        active.setContentDescription("管理多成员合影素材");
        active.setOnClickListener(v -> actions.library());
        content.addView(active,new LinearLayout.LayoutParams(-1,dp(44)));
        content.addView(zoomRow,new LinearLayout.LayoutParams(-1,dp(44)));
        deck = row();
        deck.setGravity(Gravity.CENTER);
        deck.setPadding(dp(7), dp(2), dp(7), dp(3));
        GradientDrawable deckBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFCE3CF, 0xFFF8E2E3, 0xFFEDE0F3});
        deckBg.setCornerRadius(dp(25));
        deckBg.setStroke(dp(1), 0xFFFFF9F2);
        deck.setBackground(deckBg);
        View library = iconKey("library", "＋ 添加", 44, 12, actions::quickAdd);
        shutter = iconKey("shutter", "拍照", 55, 11, actions::capture);
        LinearLayout lens = (LinearLayout) iconKey("switch", "切换镜头", 44, 12, actions::switchLens);
        lensTag = (TextView) lens.getChildAt(1);
        deck.addView(library, new LinearLayout.LayoutParams(0,-1,1));
        deck.addView(shutter, new LinearLayout.LayoutParams(0,-1,1.1f));
        deck.addView(lens, new LinearLayout.LayoutParams(0,-1,1));
        content.addView(deck, new LinearLayout.LayoutParams(-1,dp(82)));
        hint = text("单指拖动 · 双指缩放旋转 · × 移除", 11, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setVisibility(View.GONE);
        content.addView(hint,new LinearLayout.LayoutParams(-1,dp(22)));
        landscapeRail = new ScrollView(activity);
        landscapeRail.setFillViewport(true);
        landscapeRail.setVerticalScrollBarEnabled(false);
        railContent = new LinearLayout(activity);
        railContent.setOrientation(LinearLayout.VERTICAL);
        landscapeRail.addView(railContent, new ScrollView.LayoutParams(-1, -2));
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

    void setLandscape(boolean landscape) {
        if (this.landscape == landscape) return;
        this.landscape = landscape;
        View[] panel = {header, tools, active, zoomRow, deck, hint};
        for (View child : panel) {
            ViewGroup parent = (ViewGroup) child.getParent();
            if (parent != null) parent.removeView(child);
        }
        if (landscape) {
            content.setOrientation(LinearLayout.HORIZONTAL);
            previewHost.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
            int panelWidth = Math.min(320, Math.max(276, activity.getResources().getConfiguration().screenWidthDp * 40 / 100));
            LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(dp(panelWidth), -1);
            railLp.leftMargin = dp(8);
            content.addView(landscapeRail, railLp);
            int[] heights = {40, 52, 44, 44, 82, 22};
            for (int i = 0; i < panel.length; i++) {
                railContent.addView(panel[i], new LinearLayout.LayoutParams(-1, dp(heights[i])));
            }
        } else {
            content.removeView(landscapeRail);
            content.setOrientation(LinearLayout.VERTICAL);
            previewHost.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
            content.addView(header,0,new LinearLayout.LayoutParams(-1,dp(40)));
            content.addView(tools,1,new LinearLayout.LayoutParams(-1,dp(52)));

            content.addView(active,new LinearLayout.LayoutParams(-1,dp(44)));
            content.addView(zoomRow,new LinearLayout.LayoutParams(-1,dp(44)));
            content.addView(deck,new LinearLayout.LayoutParams(-1,dp(82)));
            content.addView(hint,new LinearLayout.LayoutParams(-1,dp(22)));
        }
        header.setVisibility(landscape ? View.VISIBLE : View.GONE);
        hint.setVisibility(landscape ? View.VISIBLE : View.GONE);
        ratio34.setText(landscape ? "4:3" : "3:4");
        ratio916.setText(landscape ? "16:9" : "9:16");
        ratio34.setContentDescription("画幅 " + ratio34.getText());
        ratio916.setContentDescription("画幅 " + ratio916.getText());
    }

    private void showZoom() {
        extra.setVisibility(View.GONE);
        zoomNormal.setVisibility(View.VISIBLE);
    }
    boolean isRotationEditing(){return editingRotation;}
    void showRotationControls(boolean show,float angle){
        editingRotation=show;
        extra.setVisibility(show?View.GONE:View.VISIBLE);
        zoomNormal.setVisibility(View.GONE);
        rotationControls.setVisibility(show?View.VISIBLE:View.GONE);
        rotateShortcut.setText(show?"完成":"旋转");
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
        zoomShortcut.setText(String.format(java.util.Locale.US,"变焦 %.1f×",ratio));
        zoomShortcut.setBackground(round(LAVENDER,14,0,0));
        zoomShortcut.setEnabled(enabled);
        zoomShortcut.setAlpha(enabled?1f:.5f);
        updatingZoom = false;
    }

    void setGrid(boolean enabled) {
        gridButton.setBackground(round(enabled?LAVENDER:0xFFFFE5DC,12,0,0));
        corners.grid = enabled;
        corners.invalidate();
        gridButton.setText(enabled ? "网格 开" : "网格 关");
    }

    void setTimer(int seconds) {
        timerButton.setBackground(round(seconds>0?LAVENDER:0xFFFFE5DC,12,0,0));
        timerButton.setText(seconds == 0 ? "倒计时 关" : "倒计时 " + seconds + "秒");
    }

    void setCountdown(int seconds) {
        countdown.setText(String.valueOf(seconds));
        countdown.setVisibility(seconds > 0 ? View.VISIBLE : View.GONE);
        shutter.setContentDescription(seconds > 0 ? "取消倒计时" : "拍照");
        ((TextView) ((LinearLayout) shutter).getChildAt(1)).setText(seconds > 0 ? "取消" : "拍照");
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
        ImageView icon = image(name);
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
        assetSubtitle.setText(count>0 ? "  "+count+" 层" : "");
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
        lensTag.setText(isFront ? "前置 · 切换" : "后置 · 切换");
    }

    void layoutPreview(float targetRatio, float cameraRatio, float softwareZoom) {
        if (!landscape && previewHost.getWidth()>0) {
            int spare=content.getHeight()-content.getPaddingBottom()-dp(52)-2*dp(44)-dp(82)
                    -dp(4)-Math.round((previewHost.getWidth()-dp(4))/targetRatio);
            header.setVisibility(spare>=dp(40)?View.VISIBLE:View.GONE);
            hint.setVisibility(spare>=dp(40)+dp(22)?View.VISIBLE:View.GONE);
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
    }

    void flash() {
        flash.animate().cancel();
        flash.setVisibility(View.VISIBLE);
        flash.setAlpha(.84f);
        flash.animate().alpha(0).setDuration(180)
                .withEndAction(() -> flash.setVisibility(View.GONE)).start();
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
        boolean grid;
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
            canvas.drawPath(p, paint);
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
