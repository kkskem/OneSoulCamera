package com.lingying.heying;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Standalone post-capture editor. Its camera integration only needs the clean photo and snapshot. */
final class FusionEditorView extends CameraActivity.Editor {
    // Serialize inference across retakes so two large model sessions cannot overlap.
    private static final ExecutorService ANALYSIS_WORKER =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "scene-analysis"));
    interface Listener {
        Uri write(Bitmap photo) throws Exception;
        void saved(Uri uri, Bitmap preview, int width, int height);
        void retake();
    }

    private final FusionEngine engine;
    private final FusionMask masks;
    private final ObjectLayers objects;
    private final ObjectSegmenter segmenter = new ObjectSegmenter();
    private final Map<Integer,List<ObjectSegmenter.Point>> savedPrompts = new HashMap<>();
    private final List<ObjectSegmenter.Point> prompts = new ArrayList<>();
    private final LinearLayout objectPanel;
    private final Button objectMode, original, newObject, include, exclude, alternate, front, back, remove, clearObjects, undoPoint, cancelSelection, memberTarget;
    private final List<String> memberNames;
    private int targetMember=ObjectLayers.ALL;
    private final TextView objectStatus;
    private int selectedId = ObjectLayers.NONE, candidateIndex, refineMode, selectionGeneration;
    private byte[][] candidates;
    private Bitmap selectionTint;
    private boolean segmentBusy, showClean, forceNew;

    private final Listener listener;
    private final SharedPreferences prefs;
    private final ExecutorService renderWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinearLayout body, controls, panel, brushPanel, editModes, autoPanel, historyRow;
    private final Button autoChoice, manualChoice, undo, redo, reset;
    private OcclusionMode choice = OcclusionMode.UNSELECTED;
    private final EditHistory<ManualState> history = new EditHistory<>(30);
    private final ArrayDeque<PromptSelection> pointHistory = new ArrayDeque<>();
    private final ScrollView scroll;
    private final PhotoView photoView;
    private final FrameLayout photoFrame;
    private final Button zoomReset;
    private long previewRevision;
    private final TextView status, title;
    private final Button save, retake, erase, restore, brush, clearBrush;
    private final SeekBar offsetBar;
    private final int photoW, photoH;
    private float strength, shadow, offset, diameter = .07f;
    private int mode; // 0 normal, 1 erase, 2 restore, 3 object selection
    private int debug;
    private volatile boolean closed;
    private boolean saving, depthStarted, depthReady, depthFailed, rendering, pending;
    private boolean portrait;

    FusionEditorView(Context context, FusionEngine engine, List<String> memberNames, Listener listener, boolean landscape) {
        super(context);
        this.engine = engine;
        this.listener = listener;
        this.memberNames=new ArrayList<>(memberNames);
        photoW = engine.clean.getWidth(); photoH = engine.clean.getHeight();
        masks = new FusionMask(engine.maskW, engine.maskH);
        objects = new ObjectLayers(engine.maskW, engine.maskH,engine.characters.size());
        prefs = context.getSharedPreferences("fusion_editor", Context.MODE_PRIVATE);
        strength = prefs.getFloat("strength", .60f);
        shadow = prefs.getFloat("shadow", .40f);
        offset = 0f; // a different scene needs a fresh relative depth setting
        setOrientation(VERTICAL);
        setBackgroundColor(CameraUi.PAPER);
        setPadding(dp(10), dp(4), dp(10), dp(8));
        setClickable(true);
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        retake = button("重拍");
        retake.setOnClickListener(v -> confirmRetake());
        header.addView(retake, new LayoutParams(dp(76), dp(46)));
        title = label("融合调整", 19);
        title.setGravity(Gravity.CENTER);
        title.setOnLongClickListener(v -> { chooseDebug(); return true; });
        header.addView(title, new LayoutParams(0, -1, 1));
        save = button("保存");
        save.setOnClickListener(v -> save());
        header.addView(save, new LayoutParams(dp(76), dp(46)));
        addView(header, new LayoutParams(-1, dp(52)));
        status = label("正在融合…", 12);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(0xFF6D547B);
        status.setPadding(dp(5),dp(3),dp(5),dp(5));
        addView(status, new LayoutParams(-1, -2));
        body = new LinearLayout(context);
        addView(body, new LayoutParams(-1, 0, 1));
        photoView = new PhotoView(context);
        photoView.setContentDescription("成片预览，双指缩放与移动，单指点选或笔刷");
        photoView.setBackgroundColor(0xFF26232E);
        photoFrame=new FrameLayout(context);
        android.graphics.drawable.GradientDrawable matte=new android.graphics.drawable.GradientDrawable();
        matte.setColor(0xFF26232E);matte.setCornerRadius(dp(16));
        photoFrame.setBackground(matte);photoFrame.setClipToOutline(true);
        photoFrame.addView(photoView,new FrameLayout.LayoutParams(-1,-1));
        zoomReset=button("1.0× 复位");
        zoomReset.setTextSize(12);
        zoomReset.setMinWidth(0); zoomReset.setMinimumWidth(0);
        zoomReset.setMinHeight(0); zoomReset.setMinimumHeight(0);
        zoomReset.setPadding(dp(8),0,dp(8),0);
        zoomReset.setContentDescription("恢复完整画面");
        FrameLayout.LayoutParams resetPosition=new FrameLayout.LayoutParams(-2,dp(40),Gravity.TOP|Gravity.RIGHT);
        resetPosition.setMargins(0,dp(5),dp(5),0);
        photoFrame.addView(zoomReset,resetPosition);
        zoomReset.setVisibility(GONE);
        zoomReset.setOnClickListener(v -> {
            photoView.cancelInteraction();
            photoView.resetViewport();
            refresh();
        });
        controls = new LinearLayout(context);
        controls.setOrientation(VERTICAL);
        LinearLayout choices = new LinearLayout(context);
        autoChoice = button("自动遮挡");
        manualChoice = button("手动遮挡");
        choices.addView(autoChoice,new LayoutParams(0,dp(45),1));
        choices.addView(manualChoice,new LayoutParams(0,dp(45),1));
        controls.addView(choices);
        autoChoice.setOnClickListener(v -> chooseMode(OcclusionMode.AUTOMATIC));
        manualChoice.setOnClickListener(v -> chooseMode(OcclusionMode.MANUAL));
        historyRow = new LinearLayout(context);
        undo = button("撤销");
        redo = button("重做");
        reset = button("重置遮挡");
        historyRow.addView(undo,new LayoutParams(0,dp(43),1));
        historyRow.addView(redo,new LayoutParams(0,dp(43),1));
        historyRow.addView(reset,new LayoutParams(0,dp(43),1.3f));
        controls.addView(historyRow);
        undo.setOnClickListener(v -> moveHistory(false));
        redo.setOnClickListener(v -> moveHistory(true));
        reset.setOnClickListener(v -> resetManual());
        scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        controls.addView(scroll,new LayoutParams(-1,0,1));
        panel = new LinearLayout(context);
        panel.setOrientation(VERTICAL);
        panel.setPadding(dp(5), dp(3), dp(5), dp(4));
        scroll.addView(panel);
        TextView blendTitle=label("调光与阴影",14);
        blendTitle.setPadding(dp(4),dp(7),0,dp(5));
        blendTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        panel.addView(blendTitle);
        slider(panel, "融合强度", Math.round(strength * 100), value -> {
            strength = value / 100f;
            prefs.edit().putFloat("strength", strength).apply();
            refresh();
        });
        slider(panel, "接触阴影", Math.round(shadow * 100), value -> {
            shadow = value / 100f;
            prefs.edit().putFloat("shadow", shadow).apply();
            refresh();
        });
        autoPanel = new LinearLayout(context);
        autoPanel.setOrientation(VERTICAL);
        panel.addView(autoPanel,0);
        offsetBar = slider(autoPanel, "人物前后　← 后 / 前 →", 50, value -> {
            offset = (value - 50) / 200f;
            refresh();
        });
        offsetBar.setEnabled(false);
        editModes = new LinearLayout(context);
        objectMode = button("点选物品");
        brush = button("遮挡笔刷");
        editModes.addView(objectMode, new LayoutParams(0, dp(45), 1));
        editModes.addView(brush, new LayoutParams(0, dp(45), 1));
        panel.addView(editModes,0);
        objectPanel = new LinearLayout(context);
        objectPanel.setOrientation(VERTICAL);
        panel.addView(objectPanel,1,new LayoutParams(-1,-2));
        objectStatus = label("点击照片中的物品，选择前后关系", 12);
        objectStatus.setGravity(Gravity.CENTER);
        objectStatus.setPadding(dp(3),dp(4),dp(3),dp(4));
        objectPanel.addView(objectStatus, new LayoutParams(-1,-2));
        memberTarget=button("适用成员：全部");
        memberTarget.setSingleLine(true);
        memberTarget.setEllipsize(android.text.TextUtils.TruncateAt.END);
        memberTarget.setVisibility(memberNames.size()>1?VISIBLE:GONE);
        objectPanel.addView(memberTarget,new LayoutParams(-1,dp(43)));
        memberTarget.setOnClickListener(v -> chooseMember());
        front = button("物品在前");
        back = button("物品在后");
        addPair(objectPanel, front, back);
        original = button("查看合成");
        newObject = button("新选物品");
        addPair(objectPanel, original, newObject);
        include = button("补选区域");
        exclude = button("排除区域");
        TextView refine=label("精修选区  ·  所有成员共用",12);
        refine.setPadding(dp(6),dp(6),0,dp(3));
        objectPanel.addView(refine);
        addPair(objectPanel, include, exclude);
        alternate = button("换选区");
        remove = button("取消该物品");
        addPair(objectPanel, alternate, remove);
        undoPoint = button("撤销选点");
        cancelSelection = button("取消选区预览");
        addPair(objectPanel, undoPoint, cancelSelection);
        clearObjects = button("清空物品设置");
        objectPanel.addView(clearObjects, new LayoutParams(-1,dp(43)));
        undoPoint.setOnClickListener(v -> undoPrompt());
        cancelSelection.setOnClickListener(v -> {
            resetSelection(); showClean=false; updateObjectControls(); updateStatus(); refresh();
        });
        objectMode.setOnClickListener(v -> {
            photoView.cancelInteraction();
            if (mode == 3) exitObjectMode();
            else {
                mode=3; debug=FusionEngine.NORMAL; showClean=true; forceNew=false;
                updateBrush(); scroll.post(() -> scroll.smoothScrollTo(0,0)); refresh();
            }
        });
        original.setOnClickListener(v -> { showClean=!showClean; updateObjectControls(); refresh(); });
        newObject.setOnClickListener(v -> {
            resetSelection(); forceNew=true; showClean=true; updateObjectControls(); updateStatus(); refresh();
        });
        include.setOnClickListener(v -> {
            refineMode=refineMode==1?0:1; showClean=true; updateObjectControls(); refresh();
        });
        exclude.setOnClickListener(v -> {
            refineMode=refineMode==2?0:2; showClean=true; updateObjectControls(); refresh();
        });
        alternate.setOnClickListener(v -> {
            if (candidates != null && candidates.length > 1) {
                candidateIndex=(candidateIndex+1)%candidates.length; showClean=true;
                highlightSelection(); updateObjectControls(); updateStatus();
            }
        });
        front.setOnClickListener(v -> applyObject(true));
        back.setOnClickListener(v -> applyObject(false));
        remove.setOnClickListener(v -> {
            ObjectLayers.Layer existing=objects.get(selectedId);
            if(existing!=null&&existing.relation(targetMember)!=ObjectLayers.Relation.UNSET) {
                recordEdit();
                objects.remove(selectedId,targetMember);
                if(objects.get(selectedId)==null)savedPrompts.remove(selectedId);
            }
            resetSelection(); showClean=false; updateBrush(); updateStatus(); refresh();
        });
        clearObjects.setOnClickListener(v -> {
            if(objects.count()==0) return;
            recordEdit();
            objects.clear(); savedPrompts.clear(); resetSelection(); showClean=false;
            updateBrush(); updateStatus(); refresh();
        });
        brushPanel = new LinearLayout(context);
        brushPanel.setOrientation(VERTICAL);
        panel.addView(brushPanel,2,new LayoutParams(-1, -2));
        LinearLayout modes = new LinearLayout(context);
        erase = button("擦除"); restore = button("恢复");
        modes.addView(erase, new LayoutParams(0, dp(45), 1));
        modes.addView(restore, new LayoutParams(0, dp(45), 1));
        TextView scope=label("笔刷作用于全部成员 · 双指放大查看细节",12);
        scope.setGravity(Gravity.CENTER);
        scope.setPadding(0,dp(4),0,dp(4));
        brushPanel.addView(scope);
        brushPanel.addView(modes);
        slider(brushPanel, "笔刷大小", 58, value -> {
            float amount=value/100f;
            diameter=.004f+.196f*amount*amount;
            photoView.invalidate();
        });
        clearBrush = button("清空笔刷");
        clearBrush.setOnClickListener(v -> {
            if(!masks.hasEdits()) return;
            photoView.cancelInteraction();
            recordEdit(); masks.clear();
            updateBrush(); updateStatus(); refresh();
        });
        brushPanel.addView(clearBrush,new LayoutParams(-1,dp(44)));
        erase.setOnClickListener(v -> { photoView.cancelInteraction(); mode = 1; debug = FusionEngine.NORMAL; updateBrush(); refresh(); });
        restore.setOnClickListener(v -> { photoView.cancelInteraction(); mode = 2; debug = FusionEngine.NORMAL; updateBrush(); refresh(); });
        brush.setOnClickListener(v -> {
            photoView.cancelInteraction();
            if (mode == 3) resetSelection();
            mode = mode == 1 || mode == 2 ? 0 : 1;
            debug = FusionEngine.NORMAL; updateBrush(); updateStatus(); scroll.post(() -> scroll.smoothScrollTo(0,0)); refresh();
        });
        updateBrush();
        setLandscape(landscape);
        updateStatus();
        refresh();
    }

    void setLandscape(boolean landscape) {
        if (body.getChildCount() > 0 && portrait == !landscape) return;
        portrait = !landscape;
        body.removeAllViews();
        body.setOrientation(landscape ? HORIZONTAL : VERTICAL);
        if (landscape) {
            body.addView(photoFrame, new LayoutParams(0, -1, 1));
            body.addView(controls, new LayoutParams(dp(290), -1));
        } else {
            body.addView(photoFrame, new LayoutParams(-1, 0, 1.3f));
            body.addView(controls, new LayoutParams(-1, 0, 1f));
        }
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private TextView label(String text, int size) {
        TextView view = new TextView(getContext());
        view.setText(text); view.setTextSize(size); view.setTextColor(0xFF31283E);
        return view;
    }
    private Button button(String text) {
        Button view = new Button(getContext());
        view.setText(text); view.setTextSize(13); view.setAllCaps(false);
        view.setStateListAnimator(null);
        view.setMinHeight(0); view.setMinimumHeight(0);
        view.setMinWidth(0); view.setMinimumWidth(0);
        view.setBackgroundTintList(null);
        int enabled=android.R.attr.state_enabled;
        int[][] states={{-enabled},{android.R.attr.state_pressed},{android.R.attr.state_selected},{}};
        android.graphics.drawable.GradientDrawable pill=new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(dp(14));
        int tone=text.equals("保存")?0xFF725488:text.startsWith("适用成员")?0xFFFFDCC7:
                 text.startsWith("清空")||text.startsWith("重置")?0xFFFCE2E3:0xFFF0E8F7;
        pill.setColor(new android.content.res.ColorStateList(states,
                new int[]{0xFFF1ECE9,0xFFB296C6,0xFF76548D,tone}));
        view.setBackground(new android.graphics.drawable.InsetDrawable(pill,dp(3)));
        view.setPadding(dp(6),0,dp(6),0);
        view.setTextColor(new android.content.res.ColorStateList(states,
                new int[]{0xFF968C93,0xFFFFFFFF,0xFFFFFFFF,text.equals("保存")?0xFFFFFFFF:CameraUi.INK}));
        return view;
    }
    interface Value { void changed(int value); }
    private SeekBar slider(LinearLayout parent, String name, int initial, Value callback) {
        TextView nameView = label(name + "  " + initial, 12);
        parent.addView(nameView, new LayoutParams(-1, -2));
        SeekBar bar = new SeekBar(getContext());
        CameraUi.tint(bar);
        bar.setMax(100); bar.setProgress(initial);
        parent.addView(bar, new LayoutParams(-1, dp(35)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar view) { }
            public void onStopTrackingTouch(SeekBar view) { }
            public void onProgressChanged(SeekBar view, int value, boolean user) {
                nameView.setText(name + "  " + value);
                if (user) callback.changed(value);
            }
        });
        return bar;
    }

    private void updateBrush() {
        boolean manual = choice == OcclusionMode.MANUAL;
        boolean brushing = manual && (mode == 1 || mode == 2);
        autoChoice.setSelected(choice==OcclusionMode.AUTOMATIC);
        manualChoice.setSelected(manual);
        brush.setSelected(brushing);objectMode.setSelected(mode==3);
        erase.setSelected(mode==1);restore.setSelected(mode==2);
        autoChoice.setText(choice==OcclusionMode.AUTOMATIC?"自动遮挡 ✓":"自动遮挡");
        manualChoice.setText(manual?"手动遮挡 ✓":"手动遮挡");
        autoChoice.setEnabled(!saving&&!depthFailed);
        manualChoice.setEnabled(!saving);
        autoPanel.setVisibility(choice==OcclusionMode.AUTOMATIC?VISIBLE:GONE);
        offsetBar.setEnabled(!saving&&choice==OcclusionMode.AUTOMATIC&&depthReady);
        editModes.setVisibility(manual?VISIBLE:GONE);
        historyRow.setVisibility(manual?VISIBLE:GONE);
        brushPanel.setVisibility(brushing ? VISIBLE : GONE);
        brush.setText(brushing ? "完成笔刷" : "遮挡笔刷");
        objectPanel.setVisibility(manual && mode == 3 ? VISIBLE : GONE);
        updateObjectControls();
        erase.setText(mode == 1 ? "擦除 ✓" : "擦除");
        restore.setText(mode == 2 ? "恢复 ✓" : "恢复");
        undo.setEnabled(!saving&&history.canUndo());
        redo.setEnabled(!saving&&history.canRedo());
        reset.setEnabled(!saving&&(objects.count()>0||masks.hasEdits()));
        clearBrush.setEnabled(!saving&&masks.hasEdits());
        photoView.updateZoomControl();
        photoView.invalidate();
    }

    private void chooseMode(OcclusionMode requested) {
        if (closed || saving || choice==requested || (requested==OcclusionMode.AUTOMATIC&&depthFailed)) return;
        photoView.cancelInteraction();
        resetSelection();
        mode=0; showClean=false; debug=FusionEngine.NORMAL;
        choice=requested;
        if(choice!=OcclusionMode.MANUAL)photoView.resetViewport();
        updateBrush();
        scroll.post(() -> scroll.smoothScrollTo(0,0));
        if(choice==OcclusionMode.AUTOMATIC) startDepth();
        updateStatus(); refresh();
    }

    private static final class ManualState {
        final FusionMask.Snapshot masks;
        final ObjectLayers.State objects;
        final Map<Integer,List<ObjectSegmenter.Point>> prompts;
        ManualState(FusionMask.Snapshot masks,ObjectLayers.State objects,
                    Map<Integer,List<ObjectSegmenter.Point>> prompts) {
            this.masks=masks; this.objects=objects;
            this.prompts=new HashMap<>();
            for(Map.Entry<Integer,List<ObjectSegmenter.Point>> item:prompts.entrySet())
                this.prompts.put(item.getKey(),new ArrayList<>(item.getValue()));
        }
    }
    private ManualState manualState() {
        return new ManualState(masks.snapshot(),objects.state(),savedPrompts);
    }
    private void recordEdit() { history.record(manualState()); }
    private void moveHistory(boolean forward) {
        if(closed||saving||choice!=OcclusionMode.MANUAL) return;
        photoView.cancelInteraction();
        if(forward?!history.canRedo():!history.canUndo()) return;
        ManualState state=forward?history.redo(manualState()):history.undo(manualState());
        resetSelection(); showClean=false;
        masks.restoreSnapshot(state.masks); objects.restore(state.objects);
        savedPrompts.clear(); savedPrompts.putAll(state.prompts);
        updateBrush(); updateStatus(); refresh();
    }
    private void resetManual() {
        if(closed||saving||choice!=OcclusionMode.MANUAL) return;
        photoView.cancelInteraction();
        if(objects.count()==0&&!masks.hasEdits()) return;
        recordEdit();
        masks.clear(); objects.clear(); savedPrompts.clear();
        resetSelection(); mode=0; showClean=false;
        updateBrush(); updateStatus(); refresh();
    }

    private static final class PromptSelection {
        final List<ObjectSegmenter.Point> prompts;
        final byte[][] candidates;
        final int index;
        PromptSelection(List<ObjectSegmenter.Point> prompts, byte[][] candidates, int index) {
            this.prompts=new ArrayList<>(prompts); this.candidates=candidates; this.index=index;
        }
    }
    private void undoPrompt() {
        if(segmentBusy||pointHistory.isEmpty()) return;
        PromptSelection previous=pointHistory.removeLast();
        prompts.clear(); prompts.addAll(previous.prompts);
        candidates=previous.candidates; candidateIndex=previous.index;
        refineMode=0; showClean=true;
        highlightSelection(); updateObjectControls(); updateStatus();
    }

    private void addPair(LinearLayout parent, Button first, Button second) {
        LinearLayout row = new LinearLayout(getContext());
        row.addView(first,new LayoutParams(0,dp(43),1));
        row.addView(second,new LayoutParams(0,dp(43),1));
        parent.addView(row);
    }

    private void resetSelection() {
        selectionGeneration++;
        pointHistory.clear();
        prompts.clear(); selectedId=ObjectLayers.NONE;
        candidates=null; candidateIndex=0; selectionTint=null; refineMode=0; forceNew=false;
    }
    private void exitObjectMode() {
        resetSelection(); mode=0; showClean=false;
        updateBrush(); updateStatus(); refresh();
    }
    private void updateObjectControls() {
        objectMode.setText(mode==3 ? "完成点选" : "点选物品 ("+objects.count()+")");
        original.setText(showClean?"查看合成":"查看原图");
        boolean selected = candidates!=null && candidates.length>0;
        ObjectLayers.Layer existing = objects.get(selectedId);
        ObjectLayers.Relation relation=existing==null?ObjectLayers.Relation.UNSET:existing.relation(targetMember);
        String name=targetMember==ObjectLayers.ALL?"全部成员":memberNames.get(targetMember);
        memberTarget.setText("适用成员："+name+" ▾");
        memberTarget.setEnabled(!saving&&!segmentBusy);
        front.setSelected(relation==ObjectLayers.Relation.FRONT);
        back.setSelected(relation==ObjectLayers.Relation.BACK);
        include.setSelected(refineMode==1);exclude.setSelected(refineMode==2);
        front.setText(relation==ObjectLayers.Relation.FRONT?"物品在前 ✓":"物品在前");
        back.setText(relation==ObjectLayers.Relation.BACK?"物品在后 ✓":"物品在后");
        remove.setText(targetMember==ObjectLayers.ALL?"取消该物品":"清除该成员关系");
        include.setText(refineMode==1?"补选 ✓":"补选区域");
        exclude.setText(refineMode==2?"排除 ✓":"排除区域");
        alternate.setEnabled(!saving&&!segmentBusy&&selected&&candidates.length>1);
        include.setEnabled(!saving&&!segmentBusy&&selected&&!prompts.isEmpty());
        exclude.setEnabled(!saving&&!segmentBusy&&selected&&!prompts.isEmpty());
        front.setEnabled(!saving&&!segmentBusy&&selected);
        back.setEnabled(!saving&&!segmentBusy&&selected);
        remove.setEnabled(!saving&&!segmentBusy&&(relation!=ObjectLayers.Relation.UNSET||selected&&existing==null));
        clearObjects.setEnabled(!saving&&!segmentBusy&&objects.count()>0);
        newObject.setEnabled(!saving&&!segmentBusy);
        undoPoint.setEnabled(!saving&&!segmentBusy&&!pointHistory.isEmpty());
        cancelSelection.setEnabled(!saving&&(selected||segmentBusy));
        String message=segmentBusy?"识别中，请稍候":selected?
                "选区 "+(candidateIndex+1)+"/"+candidates.length+" · 选择物品在前或在后":
                "在原图中点击物品，识别后选择前后关系";
        if(refineMode!=0&&!segmentBusy) message=refineMode==1?
                "点击遗漏的物品区域进行补选":"点击多选的区域进行排除";
        if(relation==ObjectLayers.Relation.MIXED)message+=" · 各成员关系不同";
        objectStatus.setText(message+" · 已设置 "+objects.count()+" 件");
    }

    private String relationLabel(ObjectLayers.Relation relation) {
        switch(relation) {
            case FRONT: return "物品在前";
            case BACK: return "物品在后";
            case MIXED: return "关系不同";
            default: return "未设置";
        }
    }

    private void chooseMember() {
        if(saving||segmentBusy||closed)return;
        ObjectLayers.Layer existing=objects.get(selectedId);
        String[] options=new String[memberNames.size()+1];
        options[0]="全部成员";
        for(int i=0;i<memberNames.size();i++) {
            options[i+1]=memberNames.get(i);
            if(existing!=null)options[i+1]+=" · "+relationLabel(existing.relation(i));
        }
        new AlertDialog.Builder(getContext()).setTitle("设置物品与谁的前后关系")
                .setSingleChoiceItems(options,targetMember+1,(dialog,which)->{
                    targetMember=which-1;
                    updateObjectControls();
                    updateStatus();
                    if(debug==FusionEngine.MASK)refresh();
                    dialog.dismiss();
                }).setNegativeButton("取消",null).show();
    }

    private void highlightSelection() {
        if(candidates==null){selectionTint=null;refresh();return;}
        byte[] mask=candidates[candidateIndex];
        int[] pixels=new int[mask.length];
        for(int i=0;i<mask.length;i++)pixels[i]=(Math.round((mask[i]&255)*.38f)<<24)|0x35E0A7;
        selectionTint=Bitmap.createBitmap(pixels,engine.maskW,engine.maskH,Bitmap.Config.ARGB_8888);
        refresh();
    }

    private void selectAt(float x,float y) {
        if(closed||saving||segmentBusy||choice!=OcclusionMode.MANUAL) return;
        PromptSelection previous = refineMode!=0&&candidates!=null
                ? new PromptSelection(prompts,candidates,candidateIndex) : null;
        if(refineMode==0) {
            ObjectLayers.Layer hit=forceNew?null:objects.hit(x,y);
            resetSelection();
            if(hit!=null) {
                selectedId=hit.id;
                candidates=new byte[][]{hit.mask};
                List<ObjectSegmenter.Point> saved=savedPrompts.get(hit.id);
                if(saved!=null) prompts.addAll(saved);
                showClean=true; highlightSelection(); updateObjectControls(); updateStatus();
                return;
            }
            prompts.add(new ObjectSegmenter.Point(x,y,true));
        } else {
            if(prompts.size()>=20) {
                Toast.makeText(getContext(),"已达到选点上限，可重新选择物品",Toast.LENGTH_SHORT).show();
                return;
            }
            prompts.add(new ObjectSegmenter.Point(x,y,refineMode==1));
        }
        showClean=true;
        final int token=++selectionGeneration;
        final List<ObjectSegmenter.Point> submitted=new ArrayList<>(prompts);
        final Bitmap input;
        try { input=engine.preview.copy(Bitmap.Config.ARGB_8888,false); }
        catch(OutOfMemoryError e) {
            prompts.remove(prompts.size()-1);
            Toast.makeText(getContext(),"内存不足，请使用笔刷",Toast.LENGTH_LONG).show();
            updateObjectControls(); updateStatus(); photoView.invalidate();
            return;
        }
        segmentBusy=true; updateStatus(); updateObjectControls(); refresh();
        Context app=getContext().getApplicationContext();
        ANALYSIS_WORKER.execute(() -> {
            byte[][] result=null; Throwable error=null;
            try {
                if(!closed) result=segmenter.select(app,input,submitted,engine.maskW,engine.maskH);
            } catch(Exception|LinkageError|OutOfMemoryError e){error=e;}
            finally {input.recycle();}
            final byte[][] output=result;
            final Throwable failure=error;
            main.post(() -> {
                if(closed) return;
                segmentBusy=false;
                if(token==selectionGeneration && mode==3) {
                    if(output!=null) {
                        if(previous!=null) {
                            if(pointHistory.size()==20) pointHistory.removeFirst();
                            pointHistory.addLast(previous);
                        }
                        candidates=output; candidateIndex=0; highlightSelection();
                    } else {
                        if(!prompts.isEmpty()) prompts.remove(prompts.size()-1);
                        Log.w("OneSoulSegment","Object selection failed",failure);
                        Toast.makeText(getContext(),"未能识别，请换一个位置或使用笔刷",Toast.LENGTH_LONG).show();
                    }
                }
                updateStatus(); updateObjectControls(); photoView.invalidate();
            });
        });
    }

    private void applyObject(boolean inFront) {
        if(saving||segmentBusy||candidates==null||choice!=OcclusionMode.MANUAL) return;
        ObjectLayers.Layer current=objects.get(selectedId);
        byte[] chosen=candidates[candidateIndex];
        ObjectLayers.Relation requested=inFront?ObjectLayers.Relation.FRONT:ObjectLayers.Relation.BACK;
        if(current==null||current.relation(targetMember)!=requested||current.mask!=chosen) {
            recordEdit();
            selectedId=objects.apply(selectedId,chosen,targetMember,inFront);
            savedPrompts.put(selectedId,new ArrayList<>(prompts));
        }
        refineMode=0;
        showClean=false;
        updateBrush(); updateStatus(); refresh(); photoView.invalidate();
    }

    private void chooseDebug() {
        if (saving || closed) return;
        new AlertDialog.Builder(getContext()).setTitle("融合调试")
                .setSingleChoiceItems(new String[]{"成片", "近景深度（白色更近）", "遮挡图（白色隐藏）"}, debug,
                        (dialog, which) -> {
                            photoView.cancelInteraction();
                            resetSelection();
                            debug = which; mode = 0; showClean=false; updateBrush(); updateStatus(); refresh(); dialog.dismiss();
                        }).setNegativeButton("取消", null).show();
    }

    private void startDepth() {
        if (depthStarted || closed) return;
        depthStarted = true;
        updateStatus();
        final Bitmap input;
        try {
            input = engine.preview.copy(Bitmap.Config.ARGB_8888, false);
        } catch (OutOfMemoryError e) {
            depthFailure(e);
            return;
        }
        Context app = getContext().getApplicationContext();
        ANALYSIS_WORKER.execute(() -> {
            Throwable failure = null;
            try {
                if (closed) return;
                engine.analyzeDepth(app,input);
            }
            catch (Exception | LinkageError | OutOfMemoryError e) { failure = e; }
            finally { input.recycle(); }
            final Throwable result = failure;
            main.post(() -> {
                if (closed) return;
                if (result == null) {
                    depthReady = true;
                    offsetBar.setEnabled(choice==OcclusionMode.AUTOMATIC);
                    updateStatus();
                    refresh();
                } else depthFailure(result);
            });
        });
    }

    private void depthFailure(Throwable e) {
        Log.w("OneSoulDepth", "Automatic occlusion unavailable", e);
        depthFailed = true;
        if(choice==OcclusionMode.AUTOMATIC) chooseMode(OcclusionMode.MANUAL);
        updateBrush(); updateStatus(); refresh();
        Toast.makeText(getContext(), "自动遮挡暂不可用，可以手动擦除或恢复", Toast.LENGTH_LONG).show();
    }

    private boolean hasPendingSelection() {
        if(choice!=OcclusionMode.MANUAL||mode!=3||candidates==null) return false;
        ObjectLayers.Layer applied=objects.get(selectedId);
        return applied==null||applied.mask!=candidates[candidateIndex];
    }

    private boolean canSave() {
        return !saving && !segmentBusy
                && (choice!=OcclusionMode.AUTOMATIC||depthReady) && !hasPendingSelection()
                && (!depthStarted||depthReady||depthFailed);
    }

    private void updateStatus() {
        if (saving) status.setText("正在生成高清成片…");
        else if (choice==OcclusionMode.UNSELECTED) status.setText("可直接保存完整人物，也可选择遮挡方式");
        else if (segmentBusy) status.setText("正在识别物品，首次需要编码照片…");
        else if (choice==OcclusionMode.AUTOMATIC&&!depthReady) status.setText("正在自动分析场景…");
        else if (choice==OcclusionMode.MANUAL&&depthStarted&&!depthReady&&!depthFailed)
            status.setText("手动遮挡 · 后台分析结束后可保存");
        else if (hasPendingSelection()) status.setText("请确认物品在前或在后，或取消选区");
        else status.setText(photoW+" × "+photoH+
                (choice==OcclusionMode.AUTOMATIC?" · 自动遮挡":" · 手动遮挡 · 双指缩放移动"));
        save.setEnabled(canSave());
    }

    private FusionEngine.Settings settings(boolean full) {
        boolean manual=choice==OcclusionMode.MANUAL;
        return new FusionEngine.Settings(strength,shadow,offset,choice,
                choice==OcclusionMode.AUTOMATIC&&depthReady,manual&&(masks.hasEdits()||objects.count()>0),
                full?FusionEngine.NORMAL:debug,manual?masks.snapshot():null,manual?objects.snapshots():null,targetMember);
    }

    private void refresh() {
        if (closed || saving) return;
        previewRevision++;
        photoView.clearDetail();
        pending = true;
        if (!rendering) renderPending();
    }

    private void renderPending() {
        if (closed || saving || !pending) return;
        pending = false;
        rendering = true;
        FusionEngine.Settings params = settings(false);
        long revision=previewRevision;
        DetailRequest request=photoView.detailRequest();
        renderWorker.execute(() -> {
            Bitmap rendered=null,detail=null;
            try {rendered=engine.render(params,false);}
            catch(RuntimeException|OutOfMemoryError e){Log.e("OneSoulFusion","preview",e);}
            if(request!=null&&rendered!=null) {
                try { detail=engine.renderDetail(params,request.region,request.width,request.height,request.original); }
                catch(RuntimeException|OutOfMemoryError e){Log.w("OneSoulFusion","detail preview unavailable",e);}
            }
            Bitmap result=rendered,tile=detail;
            main.post(() -> {
                rendering=false;
                if(closed||saving) {
                    if(result!=null)result.recycle();
                    if(tile!=null)tile.recycle();
                    return;
                }
                if(result!=null) {
                    if(choice==params.choice)photoView.show(result);
                    else result.recycle();
                } else status.setText("预览生成失败，可重拍或重试保存");
                if(tile!=null) {
                    if(revision==previewRevision&&choice==params.choice)photoView.showDetail(tile,request);
                    else tile.recycle();
                }
                renderPending();
            });
        });
    }

    private void save() {
        if (closed || !canSave()) return;
        photoView.cancelInteraction();
        FusionEngine.Settings params = settings(true);
        saving = true;
        retake.setEnabled(false);
        setControlsEnabled(controls, false);
        zoomReset.setEnabled(false);
        updateStatus();
        renderWorker.execute(() -> {
            Bitmap full = null, small = null;
            Uri uri = null;
            Throwable error = null;
            try {
                full = engine.render(params, true);
                uri = listener.write(full);
                try {
                    float scale = Math.min(1, 1400f / Math.max(photoW, photoH));
                    small = Bitmap.createScaledBitmap(full, Math.max(1, Math.round(photoW * scale)),
                            Math.max(1, Math.round(photoH * scale)), true);
                    if (small == full) small = full.copy(Bitmap.Config.ARGB_8888, false);
                } catch (OutOfMemoryError e) { small = null; }
            } catch (Exception | OutOfMemoryError e) { error = e; }
            finally { if (full != null) full.recycle(); }
            final Bitmap preview = small;
            final Uri saved = uri;
            final Throwable failure = error;
            main.post(() -> {
                if (closed) { if (preview != null) preview.recycle(); return; }
                if (saved != null) {
                    listener.saved(saved, preview, photoW, photoH);
                } else {
                    Log.e("OneSoulFusion", "save failed", failure);
                    saving = false;
                    retake.setEnabled(true);
                    setControlsEnabled(controls, true);
                    updateBrush(); updateStatus(); refresh();
                    Toast.makeText(getContext(), "保存失败，请重试", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private static void setControlsEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) setControlsEnabled(group.getChildAt(i), enabled);
        }
    }

    void confirmRetake() {
        if (closed || saving) return;
        new AlertDialog.Builder(getContext()).setTitle("放弃本次合影？")
                .setMessage("当前编辑尚未保存。").setNegativeButton("继续编辑", null)
                .setPositiveButton("重拍", (dialog, which) -> listener.retake()).show();
    }

    void dispose() {
        if (closed) return;
        closed = true;
        selectionGeneration++;
        selectionTint=null;
        photoView.cancelInteraction();
        photoView.clearDetail();
        photoView.show(null);
        renderWorker.execute(engine::close);
        renderWorker.shutdown();
    }

    private static final class DetailRequest {
        final RectF region;
        final int width,height;
        final boolean original;
        DetailRequest(RectF region,int width,int height,boolean original) {
            this.region=region; this.width=width; this.height=height; this.original=original;
        }
    }

    private final class PhotoView extends View {
        private Bitmap bitmap,detail;
        private DetailRequest displayedDetail;
        private final PhotoViewport viewport = new PhotoViewport(photoW,photoH);
        private final RectF imageRect=new RectF(), detailRect=new RectF();
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final int touchSlop;
        private boolean gestureActive,multiSeen,moving,drawing,inside,viewportMoved;
        private int gestureMode;
        private float downX,downY,lastScreenX,lastScreenY,lastNormX,lastNormY,cursorX,cursorY;
        private float midX,midY,span;
        private ManualState strokeBefore;

        PhotoView(Context context) {
            super(context);
            touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void show(Bitmap value){bitmap=value;invalidate();}
        void clearDetail(){detail=null;displayedDetail=null;invalidate();}
        void showDetail(Bitmap value,DetailRequest request) {
            detail=value;displayedDetail=request;invalidate();
        }
        void updateZoomControl() {
            zoomReset.setText(String.format(Locale.US,"%.1f× 复位",viewport.zoom()));
            zoomReset.setVisibility(choice==OcclusionMode.MANUAL&&viewport.zoom()>1.01f?VISIBLE:GONE);
            zoomReset.setEnabled(!saving);
        }
        void resetViewport(){viewport.reset();clearDetail();updateZoomControl();}
        private void viewportChanged() {
            viewportMoved=true;
            previewRevision++;
            clearDetail();
            updateZoomControl();
        }
        private boolean cleanPreview(){return mode==3&&showClean;}
        private void fit() {
            imageRect.set(viewport.left(),viewport.top(),viewport.right(),viewport.bottom());
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
            super.onSizeChanged(w,h,oldW,oldH);
            cancelInteraction();
            viewport.resize(w,h);
            clearDetail();
            post(() -> { if(!closed){updateZoomControl();refresh();} });
        }

        DetailRequest detailRequest() {
            if(choice!=OcclusionMode.MANUAL||debug!=FusionEngine.NORMAL||gestureActive||viewport.zoom()<1.2f
               ||getWidth()==0||getHeight()==0)return null;
            RectF region=new RectF(FusionMask.clamp(viewport.photoX(0),0,1),FusionMask.clamp(viewport.photoY(0),0,1),
                    FusionMask.clamp(viewport.photoX(getWidth()),0,1),FusionMask.clamp(viewport.photoY(getHeight()),0,1));
            if(region.width()<=0||region.height()<=0)return null;
            float w=region.width()*Math.min(photoW,viewport.width());
            float h=region.height()*Math.min(photoH,viewport.height());
            float reduction=Math.min(1f,1440f/Math.max(w,h));
            return new DetailRequest(region,Math.max(1,Math.round(w*reduction)),
                    Math.max(1,Math.round(h*reduction)),cleanPreview());
        }

        @Override protected void onDraw(Canvas canvas) {
            fit();
            boolean original=cleanPreview();
            Bitmap base=original?engine.preview:bitmap;
            paint.setColor(Color.WHITE);
            if(base!=null)canvas.drawBitmap(base,null,imageRect,paint);
            if(detail!=null&&displayedDetail!=null&&displayedDetail.original==original) {
                RectF r=displayedDetail.region;
                detailRect.set(viewport.screenX(r.left),viewport.screenY(r.top),
                        viewport.screenX(r.right),viewport.screenY(r.bottom));
                canvas.drawBitmap(detail,null,detailRect,paint);
            }
            if(original) {
                if(selectionTint!=null)canvas.drawBitmap(selectionTint,null,imageRect,paint);
                for(ObjectSegmenter.Point p:prompts) {
                    paint.setColor(p.include?0xFF41D59A:0xFFFF6B75);
                    canvas.drawCircle(viewport.screenX(p.x),viewport.screenY(p.y),dp(5),paint);
                    paint.setColor(Color.WHITE);
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));
                    canvas.drawCircle(viewport.screenX(p.x),viewport.screenY(p.y),dp(5),paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                paint.setColor(Color.WHITE);
            }
            if(drawing) {
                canvas.save();canvas.clipRect(imageRect);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(Color.WHITE);
                canvas.drawCircle(cursorX,cursorY,diameter*imageRect.width()/2,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
                canvas.restore();
            }
        }

        private float nx(float x){return FusionMask.clamp(viewport.photoX(x),0,1);}
        private float ny(float y){return FusionMask.clamp(viewport.photoY(y),0,1);}

        private void beginStroke(float x,float y) {
            if(!drawing) {
                strokeBefore=manualState();
                drawing=true;
                lastNormX=nx(downX);lastNormY=ny(downY);
            }
            cursorX=x;cursorY=y;
            float px=nx(x),py=ny(y);
            masks.stroke(lastNormX,lastNormY,px,py,diameter,gestureMode==2);
            lastNormX=px;lastNormY=py;
            refresh();
        }

        private boolean rollbackStroke() {
            if(strokeBefore==null)return false;
            masks.restoreSnapshot(strokeBefore.masks);
            strokeBefore=null;drawing=false;
            return true;
        }

        private void endGesture() {
            gestureActive=false;multiSeen=false;moving=false;drawing=false;strokeBefore=null;
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
        }

        void cancelInteraction() {
            boolean rolledBack=rollbackStroke();
            boolean moved=viewportMoved;
            if(gestureActive)endGesture();
            if(rolledBack||moved) refresh();
            viewportMoved=false;
        }

        private void readPair(MotionEvent event,int skip) {
            int first=-1,second=-1;
            for(int i=0;i<event.getPointerCount();i++)if(i!=skip) {
                if(first<0)first=i;
                else {second=i;break;}
            }
            if(second<0) {
                if(first>=0){lastScreenX=event.getX(first);lastScreenY=event.getY(first);}
                span=0;
                return;
            }
            float x0=event.getX(first), y0=event.getY(first), x1=event.getX(second), y1=event.getY(second);
            midX=(x0+x1)/2;midY=(y0+y1)/2;
            span=(float)Math.hypot(x1-x0,y1-y0);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if(choice!=OcclusionMode.MANUAL||saving||debug!=FusionEngine.NORMAL)return false;
            float x=event.getX(),y=event.getY();
            switch(event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelInteraction();
                    gestureActive=true;gestureMode=mode;
                    inside=viewport.contains(x,y);
                    downX=lastScreenX=x;downY=lastScreenY=y;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if(!gestureActive)return false;
                    // A pinch that begins with a brush finger must not leave a mark or history entry.
                    if(rollbackStroke())refresh();
                    multiSeen=true;moving=true;
                    readPair(event,-1);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    if(gestureActive&&multiSeen)readPair(event,event.getActionIndex());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if(!gestureActive)return false;
                    if(event.getPointerCount()>=2) {
                        float oldMidX=midX,oldMidY=midY,oldSpan=span;
                        readPair(event,-1);
                        if(oldSpan>4&&span>4) {
                            viewport.transform(oldMidX,oldMidY,midX,midY,span/oldSpan);
                            viewportChanged();
                        }
                        multiSeen=true;
                        return true;
                    }
                    if(multiSeen) {
                        viewport.pan(x-lastScreenX,y-lastScreenY);
                        lastScreenX=x;lastScreenY=y;viewportChanged();
                        return true;
                    }
                    boolean brushMode=gestureMode==1||gestureMode==2;
                    float distance=(float)Math.hypot(x-downX,y-downY);
                    if(brushMode&&inside&&bitmap!=null) {
                        if(drawing||distance>touchSlop*.5f)beginStroke(x,y);
                    } else if(!brushMode&&(moving||distance>touchSlop)) {
                        moving=true;
                        viewport.pan(x-lastScreenX,y-lastScreenY);
                        lastScreenX=x;lastScreenY=y;viewportChanged();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if(!gestureActive)return false;
                    boolean brush=gestureMode==1||gestureMode==2;
                    boolean tap=!multiSeen&&!moving&&inside&&viewport.contains(x,y);
                    boolean changed=viewportMoved;
                    if(!multiSeen&&brush&&inside&&bitmap!=null) {
                        beginStroke(x,y);
                        history.record(strokeBefore);
                        changed=true;
                    }
                    boolean select=tap&&gestureMode==3&&!brush;
                    endGesture();viewportMoved=false;
                    updateBrush();updateStatus();
                    if(changed)refresh();
                    if(select)selectAt(nx(x),ny(y));
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    cancelInteraction();
                    updateBrush();updateStatus();
                    return true;
                default:return true;
            }
        }
    }
}
