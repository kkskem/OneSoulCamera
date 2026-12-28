package com.lingying.heying;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.widget.ScrollView;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.hardware.Camera;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Window;
import android.view.WindowManager;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.Switch;
import org.json.JSONArray;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public abstract class CameraActivity extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "OneSoulCamera";
    private static final String PREF_SHOW_RESULT = "show_result";
    private static final String PREF_HAPTIC = "shutter_haptic";
    private static final int REQ_CAMERA = 41;
    private static final int REQ_IMPORT = 42;
    private static final int REQ_PHOTO = 43;
    private Uri albumUri;
    private Bitmap albumBitmap;
    private boolean photoDepthActive;
    private boolean albumStartLandscape;
    private boolean returningFromAlbum;
    final boolean fromAlbum(){return albumUri!=null;}

    // Edition hooks keep the lightweight APK free of inference libraries.
    void initDepth(CameraUi ui) {}
    void depthCamera(Camera device,Camera.Parameters params,int degrees,boolean mirror) {}
    void depthPhoto(Bitmap image) {}
    void depthSelection() {}
    boolean cancelReferencePick() { return false; }
    void resetDepth() {}
    void stopDepth() {}
    void captureDepth() {}

    private static final String PREFS = "nailin_heying";
    private static final int MAX_MEMBERS = 8;
    private CameraMemoryPolicy memoryPolicy;

    private FrameLayout root;
    private CameraUi ui;
    private AppUpdater updater;
    private Dialog quickPicker;
    private SurfaceView surfaceView;
    private OverlayView overlayView;
    private View resultPage;
    abstract static class Editor extends LinearLayout {
        Editor(android.content.Context context) { super(context); }
        abstract void dispose();
        abstract void setLandscape(boolean landscape);
        abstract void confirmRetake();
    }
    private Editor fusionEditor;
    abstract boolean lite();
    // Ownership passes to the edition on success. On failure processPhoto recycles the bitmap.
    abstract void finishPhoto(Bitmap photo, List<OverlayView.State> states) throws Exception;

    private Bitmap resultBitmap;
    private FrameLayout resultFrame;
    private LinearLayout resultBody, resultSidebar;
    private boolean resumed;
    volatile boolean destroyed;
    private boolean processingPhoto;
    private int captureGeneration;
    private final LruCache<String, Bitmap> thumbnails = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };

    private Camera camera;
    private SurfaceHolder holder;
    private boolean surfaceReady = false;
    private boolean isFront = false;
    private boolean capturing = false;
    private int aspectMode = 0; // 0 = 3:4，1 = 9:16
    private float frameRatio = 0.75f; // 选定画幅宽 / 高
    private float nativePreviewRatio = 0.75f;
    boolean landscape;
    private int displayDegrees;
    private int previewDegrees;
    private int jpegDegrees;
    private boolean orientationPending;
    private boolean hardwareZoom;
    private float softwareZoom = 1f;
    private List<Integer> zoomRatios = Collections.singletonList(100);
    private int zoomIndex;
    private int timerSeconds;
    private CountDownTimer countdownTimer;
    private boolean gridEnabled;
    private long focusGeneration;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private DisplayManager displayManager;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) { updateOrientation(); }
    };

    private final List<AssetItem> assetItems = new ArrayList<>();
    private AssetItem currentAsset;
    private boolean restoringGroup;

    private static class AssetItem {
        final String id;
        final String name;
        final String fileName;
        final boolean imported;
        final File file;
        final String category;
        final String icon;

        AssetItem(String id, String name, String fileName, boolean imported, File file,
                  String category, String icon) {
            this.id = id;
            this.name = name;
            this.fileName = fileName;
            this.imported = imported;
            this.file = file;
            this.category = category;
            this.icon = icon;
        }

        // Q-series uses the same action number for all five members.
        static final String[] POSES={"站姿","趴伏","期待","远眺","坐姿","打瞌睡"};
        static final String[] SCENES={"站姿","美食","美食","旅游","旅游","日常"};
        int pose() {
            return !imported && fileName.matches("q[0-5]_(nailin|bella|diana|xinyi|sinuo)[.]png")
                    ? fileName.charAt(1)-'0' : -1;
        }
        String scene() {
            if(imported)return "自定义";
            if(pose()>=0)return SCENES[pose()];
            if(fileName.equals("nailin.png"))return "美食";
            return LiveCatalog.scene(fileName);
        }

        static AssetItem builtin(String fileName) {
            String base = stripExtension(fileName);
            String lower = base.toLowerCase(Locale.US);
            String name = base;
            String category = "其他";
            String icon = "trio";
            LiveCatalog.Entry live=LiveCatalog.lookup(fileName);
            if(live!=null) {
                category=live.member;
                // Keep the action visible on small cards even when three names share one image.
                name="group".equals(live.icon)&&fileName.startsWith("g")?live.title:category+" · "+live.title;
                icon="group".equals(live.icon) ? "group" : "fan_"+live.icon;
            } else if (lower.matches("q[0-5]_(nailin|bella|diana|xinyi|sinuo)")) {
                String key=lower.substring(3);
                icon="fan_"+key;
                category=key.equals("bella")?"贝拉":key.equals("diana")?"嘉然":
                         key.equals("nailin")?"乃琳":key.equals("xinyi")?"心宜":"思诺";
                name=category+" · "+POSES[lower.charAt(1)-'0'];
            } else if (lower.equals("nailin") || lower.startsWith("nailin_")) {
                category = "乃琳"; icon = "fan_nailin";
                name = lower.equals("nailin") ? "乃琳 · 夏日冰淇淋" : category + " · " + base.substring(7);
            } else if (lower.equals("bella") || lower.startsWith("bella_")) {
                category = "贝拉"; icon = "fan_bella";
                name = lower.equals("bella") ? "贝拉 · 运动时光" : category + " · " + base.substring(6);
            } else if (lower.equals("diana") || lower.startsWith("diana_")) {
                category = "嘉然"; icon = "fan_diana";
                name = lower.equals("diana") ? "嘉然 · 合影素材" : category + " · " + base.substring(6);
            }
            return new AssetItem("b:" + fileName, name, fileName, false, null, category, icon);
        }

        static AssetItem imported(File f) {
            String fn = f.getName();
            String base = stripExtension(fn);
            int us = base.indexOf('_');
            String name = us >= 0 && us + 1 < base.length() ? base.substring(us + 1) : base;
            return new AssetItem("f:" + fn, name, fn, true, f, "自定义", "library");
        }
    }

    private static String stripExtension(String fileName) {
        return fileName.replaceAll("\\.[A-Za-z0-9]+$", "");
    }

    private static boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".png") || n.endsWith(".webp")
                || n.endsWith(".jpg") || n.endsWith(".jpeg");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        updater = new AppUpdater(this, lite(), prefs);
        ActivityManager manager=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        memoryPolicy=new CameraMemoryPolicy(manager!=null?manager.getLargeMemoryClass():192,
                manager!=null&&manager.isLowRamDevice());
        aspectMode = prefs.getInt("aspect_mode", 0);
        if(!prefs.contains("legacy_aspect"))
            prefs.edit().putInt("legacy_aspect",aspectMode).apply();
        isFront = prefs.getBoolean("is_front", false);
        landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        displayDegrees = currentDisplayDegrees();
        frameRatio = CameraGeometry.frameRatio(aspectMode, landscape);
        nativePreviewRatio = frameRatio;
        timerSeconds = prefs.getInt("timer_seconds", 0);
        if (timerSeconds != 3 && timerSeconds != 5 && timerSeconds != 10) timerSeconds = 0;
        gridEnabled = prefs.getBoolean("grid_enabled", false);
        buildUi();
        ui.setLandscape(landscape);
        ui.setGrid(gridEnabled);
        ui.setTimer(timerSeconds);
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        updateAspectButton();
        overlayView.setOnTransformListener(new OverlayView.OnTransformListener() {
            @Override
            public void onTransformChanged() {
                if(ui.isRotationEditing()&&overlayView.snapshot()!=null)
                    ui.setRotationAngle(overlayView.snapshot().rotation);
                saveTransform();
            }
        });
        overlayView.setOnSelectionListener(id -> {
            if(id==null)cancelCountdown();
            updateSelectedAsset();
            if(!restoringGroup)saveTransform();
        });
        updatePreviewBoxSize();
        root.post(new Runnable() {
            @Override
            public void run() {
                updatePreviewBoxSize();
            }
        });

        refreshAssetList();
        selectInitialAsset(prefs);

        if (!hasCameraPermission()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void buildUi() {
        ui = new CameraUi(this, new CameraUi.Actions() {
            @Override public void chooseAspect(int mode) { setAspect(mode); }
            @Override public void flip() { if (!capturing) overlayView.toggleFlip(); }
            @Override public void reset() {
                if (!capturing) { applyDefaultTransform(); updateSelectedAsset(); saveTransform(); }
            }
            @Override public void rotate() { if(!capturing){cancelCountdown();toggleRotationControls();} }
            @Override public void changeRotation(int angle) {
                if(capturing||!ui.isRotationEditing())return;
                OverlayView.State state=overlayView.snapshot();
                if(state!=null){
                    overlayView.setState(state.assetId,state.cx,state.cy,state.widthFraction,state.flipX,angle);
                    saveTransform();
                    ui.setRotationAngle(angle);
                }
            }
            @Override public void settings() { if (!capturing) { cancelCountdown(); showSettings(); } }
            @Override public void quickAdd() {
                if(!capturing){ cancelCountdown(); showQuickAdd(); }
            }
            @Override public void library() { if (!capturing) { cancelCountdown(); showAssetDialog(); } }
            @Override public void switchLens() { switchCamera(); }
            @Override public void capture() { takePhoto(); }
            @Override public void choosePhoto() { CameraActivity.this.choosePhoto(); }
            @Override public void exitPhoto() { exitAlbum(); }
            @Override public void previewSizeChanged() { updatePreviewBoxSize(); }
            @Override public void changeZoom(int index) { setZoom(index); }
            @Override public void toggleGrid() {
                gridEnabled = !gridEnabled;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("grid_enabled", gridEnabled).apply();
                ui.setGrid(gridEnabled);
            }
            @Override public void cycleTimer() { cycleTimerSeconds(); }
        });
        root = ui.root;
        surfaceView = ui.surfaceView;
        overlayView = ui.overlayView;
        initDepth(ui);
        overlayView.setOnFocusTapListener(this::focusAt);
        surfaceView.getHolder().addCallback(this);
    }

    private void updateAspectButton() {
        ui.setAspect(aspectMode);
        ui.setLens(isFront, aspectMode);
    }

    private void updatePreviewBoxSize() {
        if (ui != null) ui.layoutPreview(frameRatio,fromAlbum()?frameRatio:nativePreviewRatio,fromAlbum()?1f:softwareZoom);
    }

    private int dp(int v) { return ui.dp(v); }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------------- 素材管理 ----------------

    private void refreshAssetList() {
        List<AssetItem> items = new ArrayList<>();
        try {
            String[] files = getAssets().list("characters");
            if (files != null) {
                List<String> list = new ArrayList<>();
                for (String f : files) {
                    if (isImageName(f)) list.add(f);
                }
                Collections.sort(list,java.util.Comparator.comparingInt(LiveCatalog::order).thenComparing(java.util.Comparator.naturalOrder()));
                for (String f : list) items.add(AssetItem.builtin(f));
            }
        } catch (IOException e) {
            Log.e(TAG, "list assets", e);
        }
        File dir = new File(getFilesDir(), "characters");
        File[] fs = dir.listFiles();
        if (fs != null) {
            List<File> fl = new ArrayList<>();
            for (File f : fs) {
                if (f.isFile() && isImageName(f.getName())) fl.add(f);
            }
            Collections.sort(fl, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return b.getName().compareTo(a.getName());
                }
            });
            for (File f : fl) items.add(AssetItem.imported(f));
        }
        assetItems.clear();
        assetItems.addAll(items);
    }

    private AssetItem findAsset(String id) {
        if(id!=null) for(AssetItem item:assetItems)if(id.equals(item.id))return item;
        return null;
    }

    // Substitute the two retired poses while retaining old composition and ordering.
    private String upgradedId(SharedPreferences prefs,String id) {
        String next=LiveCatalog.upgrade(id);
        if(next!=null&&!next.equals(id)){
            for(String suffix:new String[]{"","_landscape"}){
                String key="transform_"+next+suffix;
                String saved=prefs.getString("transform_"+id+suffix,null);
                if(!prefs.contains(key)&&saved!=null)prefs.edit().putString(key,saved).apply();
            }
        }
        return next;
    }
    private void selectInitialAsset(SharedPreferences prefs) {
        restoringGroup=true;
        try {
            String group=prefs.getString("selected_assets",null);
            if(group!=null) {
                try {
                    JSONArray ids=new JSONArray(group);
                    for(int i=0;i<ids.length();i++) {
                        AssetItem item=findAsset(upgradedId(prefs,ids.optString(i)));
                        if(item!=null)selectAsset(item);
                    }
                    overlayView.select(upgradedId(prefs,prefs.getString("selected_asset",null)));
                    if(ids.length()==0||overlayView.count()>0)return;
                } catch(Exception e){Log.w(TAG,"restore group",e);}
            }
            AssetItem target=findAsset(upgradedId(prefs,prefs.getString("selected_asset",null)));
            if(target==null)target=findAsset("b:nailin.png");
            if(target==null&&!assetItems.isEmpty())target=assetItems.get(0);
            if(target!=null)selectAsset(target);
            if(overlayView.count()==0)for(AssetItem item:assetItems)if(selectAsset(item))break;
        } finally {
            restoringGroup=false;
            updateSelectedAsset();
            saveTransform();
        }
    }

    private void updateSelectedAsset() {
        currentAsset=findAsset(overlayView.selectedId());
        depthSelection();
        if(currentAsset==null){
            ui.setAsset("暂无素材","library",false,overlayView.count());
            if(ui.isRotationEditing())ui.showRotationControls(false,0);
        }else {
            ui.setAsset(currentAsset.name,currentAsset.icon,currentAsset.imported,overlayView.count());
            if(ui.isRotationEditing())ui.setRotationAngle(overlayView.snapshot().rotation);
        }
    }

    private boolean selectAsset(AssetItem item) {
        if(item==null||capturing||fusionEditor!=null||destroyed)return false;
        if(overlayView.select(item.id))return true;
        if(overlayView.count()>=MAX_MEMBERS){toast("最多同时加入 "+MAX_MEMBERS+" 个素材");return false;}
        long used=0;
        for(OverlayView.State s:overlayView.snapshots())used+=(long)s.bitmap.getWidth()*s.bitmap.getHeight();
        long remaining=memoryPolicy.groupPixels-used;
        if(remaining<150_000){toast("合影素材内存已满，请先移除一项");return false;}
        Bitmap bmp=loadAssetBitmap(item,remaining);
        if(bmp==null){toast("素材加载失败或内存不足");return false;}
        boolean autoArrange=!restoringGroup&&isAutoArranged();
        OverlayView.State initial=readTransform(item,bmp,initialTransform(item.id,bmp));
        overlayView.add(initial);
        if(autoArrange&&overlayView.count()>1)arrangeGroup();
        updateSelectedAsset();
        if(!restoringGroup)saveTransform();
        return true;
    }

    private String transformKey(AssetItem item) {
        return Composition.key(item.id,landscape,aspectMode);
    }

    private OverlayView.State readTransform(AssetItem item,Bitmap bmp,OverlayView.State fallback) {
        if(fromAlbum())return fallback;
        SharedPreferences prefs=getSharedPreferences(PREFS,MODE_PRIVATE);
        // Exiting a photo after rotating: use the previous camera pose only if
        // this orientation has never had a composition of its own.
        if(returningFromAlbum && albumStartLandscape!=landscape) {
            OverlayView.State old=readPose(prefs,item,bmp,null,albumStartLandscape);
            if(old!=null){
                float[] fit=Composition.fit(old.cx,old.cy,old.widthFraction,old.rotation,
                    (float)bmp.getHeight()/bmp.getWidth(),CameraGeometry.frameRatio(aspectMode,albumStartLandscape),frameRatio);
                fallback=old.with(fit[0],fit[1],fit[2],old.flipX,old.rotation);
            }
        }
        return readPose(prefs,item,bmp,fallback,landscape);
    }
    private OverlayView.State readPose(SharedPreferences prefs,AssetItem item,Bitmap bmp,
                                       OverlayView.State fallback,boolean horizontal) {
        String saved=prefs.getString(Composition.key(item.id,horizontal,aspectMode),null);
        if(saved==null && aspectMode==prefs.getInt("legacy_aspect",0))
            saved=prefs.getString("transform_"+item.id+(horizontal?"_landscape":""),null);
        if(saved!=null) {
            String[] parts=saved.split(",");
            if(parts.length>=4)try {
                return new OverlayView.State(item.id,bmp,Float.parseFloat(parts[0]),Float.parseFloat(parts[1]),
                        Float.parseFloat(parts[2]),"1".equals(parts[3].trim()),
                        parts.length>=5?Float.parseFloat(parts[4]):0f);
            } catch(RuntimeException ignored){}
        }
        return fallback;
    }

    private OverlayView.State initialTransform(String id,Bitmap bmp) {
        OverlayView.State base=defaultTransform(id,bmp);
        if(overlayView.count()==0)return base;
        float[] slots={.24f,.76f,.5f,.12f,.88f,.38f,.62f};
        float best=-1,center=.5f;
        for(float slot:slots) {
            float distance=1;
            for(OverlayView.State s:overlayView.snapshots())distance=Math.min(distance,Math.abs(slot-s.cx));
            if(distance>best){best=distance;center=slot;}
        }
        float wf=Math.min(base.widthFraction,.50f);
        if(LiveCatalog.atTable(id)){
            float[] t=PoseFit.table(id,frameRatio,(float)bmp.getHeight()/bmp.getWidth(),.50f);
            center=Math.max(t[0]/2,Math.min(center,1-t[0]/2));
            return new OverlayView.State(id,bmp,center,t[1],t[0],false,0);
        }
        float cy=(LiveCatalog.fullLength(id)?.965f:1f)-wf*frameRatio*bmp.getHeight()/bmp.getWidth()/2;
        if(LiveCatalog.fullLength(id)||LiveCatalog.group(id))center=Math.max(wf/2,Math.min(1-wf/2,center));
        return new OverlayView.State(id,bmp,center,cy,wf,false,0);
    }

    private OverlayView.State defaultTransform(String id,Bitmap bmp) {
        float aspect=(float)bmp.getHeight()/bmp.getWidth();
        if(LiveCatalog.atTable(id)){
            float[] t=PoseFit.table(id,frameRatio,aspect,1f);
            return new OverlayView.State(id,bmp,.5f,t[1],t[0],false,0);
        }
        float wf=LiveCatalog.initialWidth(id,frameRatio,aspect);
        wf=Math.max(OverlayView.MIN_WIDTH_FRACTION,Math.min(OverlayView.MAX_WIDTH_FRACTION,wf));
        // The selfie arm is cropped at the left edge of the original image.
        float center="b:sinuo03.png".equals(id)?wf/2:.5f;
        return new OverlayView.State(id,bmp,center,(LiveCatalog.fullLength(id)?.965f:1f)-wf*frameRatio*aspect/2,wf,false,0);
    }

    private OverlayView.State arrangedTransform(OverlayView.State state,int index,int count) {
        float aspect=(float)state.bitmap.getHeight()/state.bitmap.getWidth();
        double angle=Math.toRadians(state.rotation);
        float rw=(float)(Math.abs(Math.cos(angle))+aspect*Math.abs(Math.sin(angle)));
        float rh=(float)(Math.abs(Math.sin(angle))+aspect*Math.abs(Math.cos(angle)));
        float width=Math.min(.94f/count/Math.max(.01f,rw),.84f/(frameRatio*Math.max(.01f,rh)));
        width=Math.max(OverlayView.MIN_WIDTH_FRACTION,width);
        if(LiveCatalog.atTable(state.assetId)&&Math.abs(state.rotation)<.001f){
            float[] t=PoseFit.table(state.assetId,frameRatio,aspect,width);
            return state.with((index+.5f)/count,t[1],t[0],state.flipX,state.rotation);
        }
        return state.with((index+.5f)/count,1-width*frameRatio*rh/2-.02f,width,state.flipX,state.rotation);
    }

    private boolean isAutoArranged() {
        List<OverlayView.State> states=overlayView.snapshots();
        for(int i=0;i<states.size();i++) {
            OverlayView.State s=states.get(i);
            OverlayView.State expected=states.size()==1?defaultTransform(s.assetId,s.bitmap):arrangedTransform(s,i,states.size());
            if(Math.abs(s.cx-expected.cx)>.01f||Math.abs(s.cy-expected.cy)>.01f
                    ||Math.abs(s.widthFraction-expected.widthFraction)>.01f||Math.abs(s.rotation-expected.rotation)>1)return false;
        }
        return true;
    }

    private void arrangeGroup() {
        List<OverlayView.State> states=overlayView.snapshots();
        for(int i=0;i<states.size();i++){
            OverlayView.State s=arrangedTransform(states.get(i),i,states.size());
            overlayView.setState(s.assetId,s.cx,s.cy,s.widthFraction,s.flipX,s.rotation);
        }
        saveTransform();
    }

    private void restoreTransform(float previousRatio) {
        overlayView.cancelTransform();
        List<OverlayView.State> states=overlayView.snapshots();
        for(int i=0;i<states.size();i++) {
            OverlayView.State old=states.get(i);
            AssetItem item=findAsset(old.assetId);
            if(item==null)continue;
            float[] pos=Composition.fit(old.cx,old.cy,old.widthFraction,old.rotation,
                    (float)old.bitmap.getHeight()/old.bitmap.getWidth(),previousRatio,frameRatio);
            OverlayView.State fallback=old.with(pos[0],pos[1],pos[2],old.flipX,old.rotation);
            OverlayView.State s=readTransform(item,old.bitmap,fallback);
            overlayView.setState(s.assetId,s.cx,s.cy,s.widthFraction,s.flipX,s.rotation);
        }
        updateSelectedAsset();
    }

    private Bitmap loadAssetBitmap(AssetItem item,long remainingPixels) {
        try {
            BitmapFactory.Options bounds=new BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            try(InputStream in=openAsset(item)){BitmapFactory.decodeStream(in,null,bounds);}
            if(bounds.outWidth<=0||bounds.outHeight<=0)return null;
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inSampleSize=CameraMemoryPolicy.sampleSize(bounds.outWidth,bounds.outHeight,memoryPolicy.assetSide,
                    Math.min(memoryPolicy.assetPixels,remainingPixels));
            opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try(InputStream in=openAsset(item)){return BitmapFactory.decodeStream(in,null,opts);}
        } catch(Exception|OutOfMemoryError e){Log.e(TAG,"loadAsset",e);return null;}
    }

    private InputStream openAsset(AssetItem item) throws IOException {
        if (item.imported && item.file != null) return new FileInputStream(item.file);
        return getAssets().open("characters/" + item.fileName);
    }

    private void applyDefaultTransform() {
        OverlayView.State active=overlayView.snapshot();
        if(active==null)return;
        OverlayView.State s=defaultTransform(active.assetId,active.bitmap);
        overlayView.setState(s.assetId,s.cx,s.cy,s.widthFraction,s.flipX,s.rotation);
    }

    private void saveTransform() {
        if(restoringGroup||overlayView==null||fromAlbum())return;
        SharedPreferences.Editor edit=getSharedPreferences(PREFS,MODE_PRIVATE).edit();
        JSONArray ids=new JSONArray();
        for(OverlayView.State state:overlayView.snapshots()) {
            AssetItem item=findAsset(state.assetId);
            if(item==null)continue;
            ids.put(state.assetId);
            String value=String.format(Locale.US,"%f,%f,%f,%d,%f",state.cx,state.cy,state.widthFraction,state.flipX?1:0,state.rotation);
            edit.putString(transformKey(item),value);
        }
        edit.putString("selected_assets",ids.toString());
        if(overlayView.selectedId()!=null)edit.putString("selected_asset",overlayView.selectedId());
        else edit.remove("selected_asset");
        edit.apply();
    }

    private void removeCurrentLayer() {
        if(capturing||overlayView.selectedId()==null)return;
        overlayView.remove(overlayView.selectedId());
        updateSelectedAsset();saveTransform();
    }

    private void useOnlySelected() {
        String keep=overlayView.selectedId();
        if(keep==null)return;
        for(OverlayView.State s:overlayView.snapshots())if(!keep.equals(s.assetId))overlayView.remove(s.assetId);
        updateSelectedAsset();saveTransform();
    }

    private void toggleRotationControls() {
        if(capturing||fusionEditor!=null||resultPage!=null)return;
        OverlayView.State state=overlayView.snapshot();
        if(state==null){toast("请先选择素材");return;}
        if(ui.isRotationEditing()) {
            ui.showRotationControls(false,state.rotation);
            saveTransform();
        } else ui.showRotationControls(true,state.rotation);
    }

    // A real visual material picker, with the same categories shown in the interface concept.
    private boolean favorite(AssetItem item) {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("star_"+item.id,false);
    }
    private void toggleFavorite(AssetItem item) {
        boolean next=!favorite(item);
        SharedPreferences.Editor e=getSharedPreferences(PREFS,MODE_PRIVATE).edit();
        if(next)e.putBoolean("star_"+item.id,true);else e.remove("star_"+item.id);
        e.apply();
    }

    private boolean replaceAsset(AssetItem item) {
        OverlayView.State old=overlayView.snapshot();
        if(old==null)return selectAsset(item);
        if(old.assetId.equals(item.id))return true;
        if(overlayView.find(item.id)!=null){toast("这张已在画面中，请选其他素材");return false;}
        long room=memoryPolicy.groupPixels;
        for(OverlayView.State x:overlayView.snapshots())
            if(!x.assetId.equals(old.assetId))room-=(long)x.bitmap.getWidth()*x.bitmap.getHeight();
        if(room<150000){toast("内存不足，先移除一层");return false;}
        Bitmap next=loadAssetBitmap(item,room);
        if(next==null){toast("未能载入，原图层已保留");return false;}
        float w=PoseFit.width(old.widthFraction,old.bitmap.getWidth(),old.bitmap.getHeight(),
                next.getWidth(),next.getHeight());
        saveTransform();
        OverlayView.State replacement=new OverlayView.State(item.id,next,old.cx,old.cy,w,old.flipX,old.rotation);
        if(LiveCatalog.atTable(item.id)&&overlayView.count()==1&&isAutoArranged()){
            OverlayView.State fit=defaultTransform(item.id,next);
            replacement=fit.with(fit.cx,fit.cy,fit.widthFraction,old.flipX,old.rotation);
        }
        boolean ok=overlayView.replaceSelection(replacement);
        if(ok){updateSelectedAsset();saveTransform();}
        return ok;
    }

    private void showOptions(AssetItem item,Dialog sheet,AssetAdapter adapter) {
        boolean present=overlayView.find(item.id)!=null;
        ArrayList<String> options=new ArrayList<>();
        options.add(favorite(item)?"取消收藏":"加入收藏");
        if(!present && currentAsset!=null)options.add("替换当前图层");
        if(present)options.add("从画面移除");
        if(item.imported)options.add("删除导入副本");
        new AlertDialog.Builder(this).setTitle(item.name)
            .setItems(options.toArray(new String[0]),(d,i)->{
                if(i==0){toggleFavorite(item);adapter.starChanged();return;}
                switch(options.get(i)){
                case "替换当前图层": if(replaceAsset(item))sheet.dismiss();break;
                case "从画面移除":
                    overlayView.remove(item.id);updateSelectedAsset();saveTransform();sheet.dismiss();break;
                case "删除导入副本": confirmDeleteAsset(item,sheet);break;
                }
            }).setNegativeButton("取消",null).show();
    }

    private void showQuickAdd() {
        if(capturing||fusionEditor!=null||resultPage!=null)return;
        refreshAssetList();
        Dialog dialog=new Dialog(this);
        LinearLayout sheet=sheetLayout();
        sheet.setPadding(dp(12),dp(9),dp(12),dp(10));
        LinearLayout modeRow=ui.row();
        String[] modeNames={"添加","连选","替换"};
        TextView[] modes=new TextView[modeNames.length];
        for(int j=0;j<modes.length;j++){
            modes[j]=sheetButton(modeNames[j],CameraUi.LAVENDER);
            modeRow.addView(modes[j],new LinearLayout.LayoutParams(0,dp(40),1));
        }
        TextView full=sheetButton("素材库",CameraUi.PEACH);
        full.setOnClickListener(v->{dialog.dismiss();showAssetDialog();});
        modeRow.addView(full,new LinearLayout.LayoutParams(0,dp(40),1.25f));
        TextView close=sheetButton("完成",CameraUi.PINK);
        close.setOnClickListener(v->dialog.dismiss());
        modeRow.addView(close,new LinearLayout.LayoutParams(0,dp(40),1));
        for(int i=0;i<modeRow.getChildCount();i++){
            TextView key=(TextView)modeRow.getChildAt(i);
            key.setTextSize(13);
            if(i>0)((LinearLayout.LayoutParams)key.getLayoutParams()).leftMargin=dp(3);
        }
        sheet.addView(modeRow);
        String[] labels={"推荐","收藏","同桌","美食","旅游","日常","Q版","自定义"};
        HorizontalScrollView categoryStrip=new HorizontalScrollView(this);
        categoryStrip.setHorizontalScrollBarEnabled(false);
        LinearLayout category=ui.row();
        categoryStrip.addView(category);
        TextView[] filters=new TextView[labels.length];
        for(int j=0;j<labels.length;j++) {
            filters[j]=sheetButton(labels[j],Color.TRANSPARENT);
            filters[j].setTextSize(13);
            category.addView(filters[j],new LinearLayout.LayoutParams(dp(j==7?63:48),dp(40)));
        }
        sheet.addView(categoryStrip);
        TextView info=ui.text("",12,CameraUi.INK,false);
        info.setSingleLine(true);info.setEllipsize(TextUtils.TruncateAt.END);
        info.setPadding(dp(5),0,0,0);
        sheet.addView(info,new LinearLayout.LayoutParams(-1,dp(23)));
        HorizontalScrollView ribbon=new HorizontalScrollView(this);
        ribbon.setHorizontalScrollBarEnabled(false);
        LinearLayout cards=ui.row();
        ribbon.addView(cards,new HorizontalScrollView.LayoutParams(-2,-1));
        sheet.addView(ribbon,new LinearLayout.LayoutParams(-1,dp(116)));
        SharedPreferences quickPrefs=getSharedPreferences(PREFS,MODE_PRIVATE);
        class Picker {
            int mode=0,index=0;
            final ArrayList<AssetItem> items=new ArrayList<>();
            void update(){
                for(int i=0;i<modes.length;i++){
                    modes[i].setBackground(ui.round(i==mode?0xFF76598F:0xFFF2ECFA,14,0,0));
                    modes[i].setTextColor(i==mode?Color.WHITE:CameraUi.INK);
                }
                info.setText(index==2&&mode!=1?(mode==2?"替换当前人物 · 点重置可回到桌边":(lite()?"点图加入 · 拖至桌沿，拍照即保存":"点图加入 · 拖至桌沿，拍后调遮挡")):mode==2?"替换「"+(currentAsset==null?"空图层":currentAsset.name)+"」· 保留构图":
                        (mode==1?"连选中 · 再点已选可移除":"点图加入 · 长按收藏")+"　"+overlayView.count()+"/"+MAX_MEMBERS);
                for(int i=0;i<items.size();i++){
                    AssetItem item=items.get(i);
                    boolean on=overlayView.find(item.id)!=null;
                    LinearLayout card=(LinearLayout)cards.getChildAt(i);
                    card.setBackground(ui.round(on?CameraUi.LAVENDER:0xFFFFFEFB,14,on?0xFF926DB1:CameraUi.OUTLINE,on?2:1));
                    String prefix=(on?"✓ ":"")+(favorite(item)?"♥ ":"");
                    ((TextView)card.getChildAt(1)).setText(prefix+item.name.replace(" · "," "));
                }
            }
            void choose(AssetItem item){
                if(capturing||destroyed)return;
                if(mode==1 && overlayView.find(item.id)!=null){
                    overlayView.remove(item.id);updateSelectedAsset();saveTransform();update();return;
                }
                boolean ok=mode==2?replaceAsset(item):selectAsset(item);
                if(ok&&mode!=1)dialog.dismiss();else update();
            }
            void fill(int selected) { fill(selected,false); }
            void fill(int selected,boolean restoring) {
                index=selected;cards.removeAllViews();items.clear();ribbon.scrollTo(0,0);
                for(int i=0;i<filters.length;i++){
                    filters[i].setBackground(ui.round(i==index?CameraUi.PINK:Color.TRANSPARENT,15,0,0));
                    filters[i].setSelected(i==index);
                }
                for(AssetItem it:assetItems) {
                    if(index==0||index==1&&favorite(it)||index==6&&it.pose()>=0||LiveCatalog.matchesScene(labels[index],it.scene()))items.add(it);
                }
                if(index==0)Collections.sort(items,(a,b)->Integer.compare(rank(a),rank(b)));
                if(restoring && items.isEmpty() && index!=0){fill(0);return;}
                if(items.isEmpty()){
                    TextView empty=sheetButton(index==7?"＋ 从手机导入":"还没有收藏，去挑选 ›",CameraUi.LAVENDER);
                    empty.setOnClickListener(v->{if(index==7){dialog.dismiss();pickImage();}else fill(0);});
                    cards.addView(empty,new LinearLayout.LayoutParams(dp(222),dp(66)));
                }
                for(AssetItem item:items){
                    LinearLayout card=new LinearLayout(CameraActivity.this);
                    card.setOrientation(LinearLayout.VERTICAL);card.setGravity(Gravity.CENTER);
                    ImageView image=new ImageView(CameraActivity.this);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    card.addView(image,new LinearLayout.LayoutParams(-1,dp(84)));
                    TextView caption=ui.text("",11,CameraUi.INK,true);
                    caption.setSingleLine(true);caption.setGravity(Gravity.CENTER);
                    caption.setEllipsize(TextUtils.TruncateAt.END);
                    card.addView(caption,new LinearLayout.LayoutParams(-1,dp(23)));
                    card.setContentDescription(item.name+"，长按收藏或取消收藏");
                    card.setOnClickListener(v->choose(item));
                    card.setOnLongClickListener(v->{
                        toggleFavorite(item);toast(favorite(item)?"已收藏":"已取消收藏");
                        if(index==1)fill(1);else update();
                        return true;
                    });
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(104),dp(113));lp.rightMargin=dp(6);
                    cards.addView(card,lp);
                }
                update();
                ribbon.post(()->{
                    if(index!=selected || !dialog.isShowing())return;
                    View tab=filters[index];
                    categoryStrip.scrollTo(Math.max(0,(tab.getLeft()+tab.getRight()-categoryStrip.getWidth())/2),0);
                    int left=0;
                    if(restoring && currentAsset!=null){
                        for(int i=0;i<items.size();i++)if(currentAsset.id.equals(items.get(i).id)){
                            View card=cards.getChildAt(i);
                            left=Math.max(0,(card.getLeft()+card.getRight()-ribbon.getWidth())/2);
                            break;
                        }
                    }
                    ribbon.scrollTo(left,0);load();
                });
            }
            int rank(AssetItem item){
                return favorite(item)?0:item.imported?1:item.pose()<0?2:3;
            }
            void load(){
                if(!dialog.isShowing())return;
                int width=dp(110),left=Math.max(0,ribbon.getScrollX()/width-1);
                int right=(ribbon.getScrollX()+ribbon.getWidth())/width+2;
                for(int i=0;i<items.size();i++){
                    ImageView iv=(ImageView)((LinearLayout)cards.getChildAt(i)).getChildAt(0);
                    if(i<left||i>right)iv.setImageDrawable(null);
                    else if(iv.getDrawable()==null)iv.setImageBitmap(loadThumbnail(items.get(i)));
                }
            }
        }
        Picker picker=new Picker();
        for(int j=0;j<modes.length;j++){final int id=j;modes[j].setOnClickListener(v->{picker.mode=id;picker.update();});}
        for(int j=0;j<labels.length;j++){final int id=j;filters[j].setOnClickListener(v->picker.fill(id));}
        ribbon.setOnScrollChangeListener((v,x,y,ox,oy)->picker.load());
        showSheet(dialog,sheet);
        if(dialog.getWindow()!=null){
            dialog.getWindow().setDimAmount(.08f);
            if(landscape)dialog.getWindow().setGravity(Gravity.BOTTOM|Gravity.RIGHT);
            dialog.getWindow().setLayout(landscape?Math.min(dp(316),root.getWidth()):-1,-2);
        }
        quickPicker=dialog;
        // Fit beside the side panel or above the bottom sheet, without editing layer coordinates.
        sheet.post(()->{
            if(!dialog.isShowing() || ui.previewFrame.getHeight()==0 || ui.previewFrame.getWidth()==0)return;
            int[] framePos=new int[2],sheetPos=new int[2];
            ui.previewFrame.getLocationOnScreen(framePos);
            sheet.getLocationOnScreen(sheetPos);
            int axis=landscape?0:1;
            int space=sheetPos[axis]-framePos[axis]-dp(6);
            int size=landscape?ui.previewFrame.getWidth():ui.previewFrame.getHeight();
            float scale=Math.min(1f,Math.max(.2f,space/(float)size));
            ui.previewFrame.setScaleX(scale);
            ui.previewFrame.setScaleY(scale);
            ui.previewFrame.setTranslationX(landscape?-(1-scale)*size/2:0);
            ui.previewFrame.setTranslationY(landscape?0:-(1-scale)*size/2);
        });
        dialog.setOnDismissListener(d->{
            if(quickPicker!=dialog)return;
            quickPrefs.edit().putString("quick_category",labels[picker.index]).apply();
            quickPicker=null;
            ui.previewFrame.setTranslationY(0);
            ui.previewFrame.setTranslationX(0);
            ui.previewFrame.setScaleX(1);ui.previewFrame.setScaleY(1);
        });
        // Keep the category, never restore a destructive mode such as Replace.
        int initial=java.util.Arrays.asList(labels).indexOf(quickPrefs.getString("quick_category",labels[0]));
        picker.fill(Math.max(0,initial),true);
    }

    private void showAssetDialog() { showAssetDialog(0); }

    private void showAssetDialog(int initialCategory) {
        if (capturing||fusionEditor!=null) return;
        refreshAssetList();
        final Dialog dialog = new Dialog(this);
        LinearLayout sheet = sheetLayout();
        LinearLayout heading=sheetHeader("合影素材", dialog);
        TextView manageToggle=sheetButton("图层工具",CameraUi.LAVENDER);
        heading.addView(manageToggle,1,new LinearLayout.LayoutParams(dp(85),dp(39)));
        TextView finish=(TextView)heading.getChildAt(2);
        finish.setText("完成");finish.setTextSize(14);finish.setContentDescription("完成选片");
        finish.setLayoutParams(new LinearLayout.LayoutParams(dp(56),dp(39)));
        sheet.addView(heading,new LinearLayout.LayoutParams(-1,dp(46)));
        TextView activeSummary=ui.text("",13,CameraUi.INK,true);
        activeSummary.setSingleLine(true);
        activeSummary.setEllipsize(TextUtils.TruncateAt.END);
        sheet.addView(activeSummary,new LinearLayout.LayoutParams(-1,dp(26)));
        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout layers=ui.row();
        strip.addView(layers,new HorizontalScrollView.LayoutParams(-2,-1));
        sheet.addView(strip,new LinearLayout.LayoutParams(-1,dp(44)));
        LinearLayout manage=ui.row();
        TextView remove=sheetButton("移除当前",CameraUi.PINK);
        TextView lower=sheetButton("后移",CameraUi.LAVENDER);
        TextView upper=sheetButton("前移",CameraUi.LAVENDER);
        TextView arrange=sheetButton("一键排布",CameraUi.PEACH);
        for(TextView control:new TextView[]{remove,lower,upper,arrange})
            manage.addView(control,new LinearLayout.LayoutParams(0,dp(40),1));
        sheet.addView(manage);
        LinearLayout manage2=ui.row();
        TextView rotate=sheetButton("旋转当前",CameraUi.LAVENDER);
        TextView only=sheetButton("仅用当前",CameraUi.PINK);
        manage2.addView(rotate,new LinearLayout.LayoutParams(0,dp(38),1));
        manage2.addView(only,new LinearLayout.LayoutParams(0,dp(38),1));
        sheet.addView(manage2,marginTop(-1,dp(38),3));
        manage.setVisibility(View.GONE);
        manage2.setVisibility(View.GONE);
        manageToggle.setOnClickListener(v -> {
            boolean expand=manage.getVisibility()!=View.VISIBLE;
            manage.setVisibility(expand?View.VISIBLE:View.GONE);
            manage2.setVisibility(manage.getVisibility());
            manageToggle.setText(expand?"收起工具":"图层工具");
        });
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout tabs = ui.row();
        tabs.setGravity(Gravity.CENTER);
        String[] labels = {"全部", "贝拉", "嘉然", "乃琳", "心宜", "思诺", "自定义"};
        String[] icons = {"group", "fan_bella", "fan_diana", "fan_nailin", "fan_xinyi", "fan_sinuo", "library"};
        int[] colors = {0xFFFFF2E3,0xFFFFEFCF,0xFFFBE0EC,0xFFEAE1F8,0xFFFFE1DF,0xFFDDEAFB,0xFFF5E4DC};
        LinearLayout[] tiles = new LinearLayout[labels.length];
        for (int i = 0; i < labels.length; i++) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setMinimumHeight(dp(56));
            tile.setPadding(dp(3), dp(5), dp(3), dp(4));
            tile.addView(ui.image(icons[i]), new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView text = ui.text(labels[i], 12, CameraUi.INK, true);
            text.setGravity(Gravity.CENTER);
            tile.addView(text, new LinearLayout.LayoutParams(-1, -2));
            tile.setContentDescription(labels[i] + "素材分类");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(50), dp(61), 1);
            lp.setMargins(dp(2), 0, dp(2), 0);
            tile.setMinimumWidth(dp(46));
            tabs.addView(tile, lp);
            tiles[i] = tile;
        }
        scroll.addView(tabs, new HorizontalScrollView.LayoutParams(-1, -2));
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, dp(66)));
        String[] modes={"全部","同桌","美食","旅游","日常","Q版","直播"};
        TextView[] scenes=new TextView[modes.length];
        LinearLayout sceneRow=ui.row();
        for(int i=0;i<modes.length;i++){
            TextView pill=sheetButton(modes[i],Color.TRANSPARENT);
            pill.setTextSize(12);
            scenes[i]=pill;
            sceneRow.addView(pill,new LinearLayout.LayoutParams(0,dp(38),1));
        }
        sheet.addView(sceneRow);
        int[] selectedFilter={0,0};
        LinearLayout caption = ui.row();
        TextView captionText = ui.text("合影素材", 14, CameraUi.INK, true);
        TextView count = ui.text("", 11, CameraUi.MUTED, false);
        caption.addView(captionText, new LinearLayout.LayoutParams(0, -2, 1));
        caption.addView(count, new LinearLayout.LayoutParams(-2, -2));
        sheet.addView(caption, new LinearLayout.LayoutParams(-1, dp(31)));

        final List<AssetItem> visible = new ArrayList<>();
        final AssetAdapter adapter = new AssetAdapter(visible);
        Runnable updateGroup=new Runnable(){
            @Override public void run(){
            int n=overlayView.count();
            activeSummary.setText(n==0?"点击素材加入合影":"已加入 "+n+" / "+MAX_MEMBERS+"   ·   当前  "+(currentAsset==null?"":currentAsset.name));
            layers.removeAllViews();
            strip.setVisibility(n==0?View.GONE:View.VISIBLE);
            int order=0, activeIndex=-1;
            for(OverlayView.State layer:overlayView.snapshots()){
                AssetItem entry=findAsset(layer.assetId);
                if(entry==null)continue;
                boolean focused=layer.assetId.equals(overlayView.selectedId());
                if(focused)activeIndex=order;
                LinearLayout chip=ui.row();
                chip.setPadding(dp(5),0,dp(7),0);
                chip.setBackground(ui.round(focused?CameraUi.LAVENDER:0xFFFFFAF5,14,
                        focused?0xFFA48AC5:CameraUi.OUTLINE,1));
                ImageView thumb=new ImageView(CameraActivity.this);
                thumb.setImageBitmap(loadThumbnail(entry));
                thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                chip.addView(thumb,new LinearLayout.LayoutParams(dp(32),dp(34)));
                TextView title=ui.text((++order)+" "+entry.name,11,CameraUi.INK,true);
                title.setSingleLine(true);title.setMaxWidth(dp(99));title.setEllipsize(TextUtils.TruncateAt.END);
                chip.addView(title);
                chip.setContentDescription("第"+order+"层 "+entry.name+(focused?" 已选":""));
                chip.setOnClickListener(v->{
                    if(overlayView.select(entry.id)) this.run();
                });
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,dp(39));
                params.rightMargin=dp(5);
                layers.addView(chip,params);
                if(focused)chip.post(()->{if(chip.getParent()==layers)
                    strip.smoothScrollTo(Math.max(0,chip.getLeft()-(strip.getWidth()-chip.getWidth())/2),0);});
            }
            remove.setEnabled(n>0);rotate.setEnabled(n>0);lower.setEnabled(activeIndex>0);upper.setEnabled(activeIndex>=0&&activeIndex<n-1);
            arrange.setEnabled(n>1);only.setEnabled(n>1);
            for(TextView control:new TextView[]{remove,rotate,lower,upper,arrange,only})
                control.setAlpha(control.isEnabled()?1f:.4f);
            adapter.notifyDataSetChanged();
        }};
        remove.setOnClickListener(v->{removeCurrentLayer();updateGroup.run();});
        lower.setOnClickListener(v->{overlayView.moveSelected(-1);updateGroup.run();});
        upper.setOnClickListener(v->{overlayView.moveSelected(1);updateGroup.run();});
        arrange.setOnClickListener(v->{arrangeGroup();updateGroup.run();});
        only.setOnClickListener(v->{useOnlySelected();updateGroup.run();});
        rotate.setOnClickListener(v->{
            dialog.dismiss();
            OverlayView.State state=overlayView.snapshot();
            if(state!=null)ui.showRotationControls(true,state.rotation);
        });
        GridView grid = new GridView(this);
        grid.setNumColumns(getResources().getDisplayMetrics().widthPixels >= dp(350) ? 3 : 2);
        grid.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==android.view.MotionEvent.ACTION_DOWN)
                v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        grid.setVerticalSpacing(dp(10));
        grid.setHorizontalSpacing(dp(9));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false);
        grid.setPadding(0, dp(3), 0, dp(4));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (!capturing && position < visible.size()) {
                selectAsset(visible.get(position));
                updateGroup.run();
            }
        });
        grid.setOnItemLongClickListener((parent,view,position,id)->{
            if(position>=visible.size())return false;
            showOptions(visible.get(position),dialog,adapter);
            return true;
        });
        int gridHeight = Math.min(dp(410), Math.max(dp(150),root.getHeight()-dp(395)));
        sheet.addView(grid, new LinearLayout.LayoutParams(-1, gridHeight));
        TextView empty = ui.text("暂无素材，点击下方导入", 14, CameraUi.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        sheet.addView(empty, new LinearLayout.LayoutParams(-1, dp(80)));
        TextView importButton = sheetButton("＋ 批量导入", CameraUi.PINK);
        importButton.setOnClickListener(v -> { dialog.dismiss(); pickImage(); });
        LinearLayout bottom=ui.row();
        TextView mine=sheetButton("自定义",CameraUi.LAVENDER);
        TextView fav=sheetButton("♡ 收藏",CameraUi.LAVENDER);
        bottom.addView(fav,new LinearLayout.LayoutParams(0,dp(44),1));
        LinearLayout.LayoutParams mineParams=new LinearLayout.LayoutParams(0,dp(44),1);
        mineParams.leftMargin=mineParams.rightMargin=dp(5);
        bottom.addView(mine,mineParams);
        bottom.addView(importButton,new LinearLayout.LayoutParams(0,dp(44),1.3f));
        sheet.addView(bottom,marginTop(-1,dp(44),6));
        TextView note = ui.text("点图加入或选中 · 点心形收藏 · 长按管理", 11, CameraUi.MUTED, false);
        note.setGravity(Gravity.CENTER);
        sheet.addView(note, marginTop(-1, dp(20), 5));

        java.util.function.IntConsumer filter = index -> {
            visible.clear();
            for (AssetItem item : assetItems) {
                if ((index==0 || (index==7 ? favorite(item) : LiveCatalog.matchesMember(labels[index],item.category))) &&
                      (selectedFilter[1]==0 || selectedFilter[1]==5 && item.pose()>=0 ||
                       selectedFilter[1]==6 && item.pose()<0&&!item.imported ||
                       LiveCatalog.matchesScene(modes[selectedFilter[1]],item.scene()))) visible.add(item);
            }
            // Surface new full-length poses inside the existing member tab only.
            if(index>=1&&index<=5) Collections.sort(visible,java.util.Comparator.comparingInt(
                    item -> LiveCatalog.fullLength(item.id)?0:1));
            for (int i = 0; i < tiles.length; i++) {
                tiles[i].setBackground(ui.round(colors[i], 15,
                        i == index ? 0xFFE8A98C : 0xFFFFF9F3, i == index ? 2 : 1));
                tiles[i].setSelected(i == index);
            }
            selectedFilter[0]=index;
            for(int j=0;j<scenes.length;j++){
                boolean on=j==selectedFilter[1];
                scenes[j].setSelected(on);
                scenes[j].setBackground(ui.round(on?0xFF705487:0xFFFFF1E6,13,0,0));
                scenes[j].setTextColor(on?Color.WHITE:CameraUi.INK);
            }
            sceneRow.setVisibility(index==labels.length-1?View.GONE:View.VISIBLE);
            captionText.setText((index==7?"我的收藏":labels[index])+" · "+(selectedFilter[1]==0?"所有素材":modes[selectedFilter[1]]));
            count.setText(visible.size()+" 张");
            fav.setText(index==7?"♥ 已收藏":"♡ 收藏");
            fav.setBackground(ui.round(index==7?CameraUi.PINK:CameraUi.LAVENDER,15,0,0));
            mine.setBackground(ui.round(index==6?CameraUi.PEACH:CameraUi.LAVENDER,15,0,0));
            empty.setText(index==7?"点素材卡片上的 ♡ 加入收藏":index==labels.length-1?"暂无自定义素材，点击下方导入":"没有符合条件的素材，试试其他分类");
            grid.setSelection(0);
            grid.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
            empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();
        };
        for (int i = 0; i < tiles.length; i++) {
            final int index = i;
            tiles[i].setOnClickListener(v -> {
                if(index==labels.length-1)selectedFilter[1]=0;
                filter.accept(index);
            });
        }
        for(int i=0;i<scenes.length;i++){
            final int j=i;
            scenes[i].setOnClickListener(v->{selectedFilter[1]=j;filter.accept(selectedFilter[0]);});
        }
        adapter.filterChanged=()->filter.accept(selectedFilter[0]);
        adapter.favoriteOnly=()->selectedFilter[0]==7;
        mine.setOnClickListener(v->{selectedFilter[1]=0;filter.accept(6);});
        fav.setOnClickListener(v->{selectedFilter[1]=0;filter.accept(selectedFilter[0]==7?0:7);});
        filter.accept(initialCategory);
        updateGroup.run();
        showSheet(dialog, sheet);
    }

    private class AssetAdapter extends BaseAdapter {
        private final List<AssetItem> items;
        Runnable filterChanged;
        java.util.function.BooleanSupplier favoriteOnly;
        void starChanged() {
            if(favoriteOnly.getAsBoolean())filterChanged.run();
            else notifyDataSetChanged();
        }
        AssetAdapter(List<AssetItem> items) { this.items = items; }
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            AssetItem item = items.get(position);
            boolean selected = currentAsset != null && currentAsset.id.equals(item.id);
            boolean joined=overlayView.find(item.id)!=null;
            LinearLayout card = new LinearLayout(CameraActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(5), dp(5), dp(5), dp(7));
            card.setBackground(ui.round(0xFFFFFCF7, 16, selected ? 0xFFB49CDA : 0xFFEBDDDC,
                    selected ? 2 : 1));
            FrameLayout photo = new FrameLayout(CameraActivity.this);
            int tint = "心宜".equals(item.category)?0xFFFFE6E6:"思诺".equals(item.category)?0xFFE2EDFA:
                    "贝拉".equals(item.category) ? 0xFFFFEECF : "嘉然".equals(item.category)
                    ? 0xFFFBE2E9 : CameraUi.LAVENDER;
            photo.setBackground(ui.round(tint, 12, 0, 0));
            photo.setClipToOutline(true);
            ImageView image = new ImageView(CameraActivity.this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(loadThumbnail(item));
            photo.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if (joined) {
                TextView check = ui.text(selected?"当前":"✓", 12, Color.WHITE, true);
                check.setGravity(Gravity.CENTER);
                check.setBackground(ui.round(0xFFA48BCB, 12, 0, 0));
                FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(dp(selected?38:24), dp(24), Gravity.TOP | Gravity.RIGHT);
                checkLp.setMargins(0, dp(5), dp(5), 0);
                photo.addView(check, checkLp);
            }
            TextView heart=ui.text(favorite(item)?"♥":"♡",20,0xFFAD395C,true);
            heart.setGravity(Gravity.CENTER);
            heart.setFocusable(false);
            heart.setBackground(ui.round(0xEFFFFFFF,18,0,0));
            heart.setContentDescription((favorite(item)?"取消收藏":"收藏")+item.name);
            heart.setOnClickListener(v->{toggleFavorite(item);starChanged();});
            photo.addView(heart,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.TOP|Gravity.LEFT));
            card.addView(photo, new LinearLayout.LayoutParams(-1, dp(98)));
            TextView name = ui.text(item.name, 12, CameraUi.INK, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(name, marginTop(-1, -2, 7));
            TextView source = ui.text(item.pose()>=0 ? "Q 版 · "+item.scene() : item.imported ? "自定义 · 长按管理" : "直播 · "+item.scene(), 10, CameraUi.MUTED, false);
            card.addView(source, marginTop(-1, -2, 4));
            card.setContentDescription(item.name+(selected?"，当前选中":joined?"，已加入":"，点击加入"));
            return card;
        }
    }

    private Bitmap loadThumbnail(AssetItem item) {
        Bitmap bitmap = thumbnails.get(item.id);
        if (bitmap != null) return bitmap;
        if(!item.imported) {
            try(InputStream in=getAssets().open("preview/"+item.fileName)) {
                bitmap=BitmapFactory.decodeStream(in);
                if(bitmap!=null){thumbnails.put(item.id,bitmap);return bitmap;}
            } catch(OutOfMemoryError oom) {return null;}
            catch(IOException ignored) { /* Try the larger file with downsampling below. */ }
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream stream = openAsset(item)) { BitmapFactory.decodeStream(stream, null, bounds); }
            if (bounds.outWidth < 1 || bounds.outHeight < 1) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 384) {
                options.inSampleSize *= 2;
            }
            try (InputStream stream = openAsset(item)) { bitmap = BitmapFactory.decodeStream(stream, null, options); }
            if (bitmap != null) thumbnails.put(item.id, bitmap);
            return bitmap;
        } catch (IOException|OutOfMemoryError e) {
            Log.w(TAG, "thumbnail", e);
            return null;
        }
    }

    private void confirmDeleteAsset(AssetItem target,Dialog sheet) {
        if (target == null || !target.imported || capturing) return;
        new AlertDialog.Builder(this).setTitle("删除素材")
                .setMessage("确定从素材库删除「" + target.name + "」吗？不会删除手机里的原图。")
                .setPositiveButton("删除", (dialog, which) -> {
                    if (target.file != null && target.file.exists() && !target.file.delete()) {
                        toast("删除失败"); return;
                    }
                    thumbnails.remove(target.id);
                    refreshAssetList();
                    overlayView.remove(target.id);
                    updateSelectedAsset();
                    saveTransform();
                    SharedPreferences.Editor positions=getSharedPreferences(PREFS,MODE_PRIVATE).edit();
                    for(int a=0;a<2;a++)for(boolean wide:new boolean[]{false,true})
                        positions.remove(Composition.key(target.id,wide,a));
                    positions.apply();
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("transform_" + target.id).remove("transform_" + target.id + "_landscape").apply();
                    getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("star_"+target.id).apply();
                    sheet.dismiss();
                    toast("已删除导入副本");
                    if(!destroyed&&!isFinishing()) showAssetDialog(6);
                }).setNegativeButton("取消", null).show();
    }

    private LinearLayout sheetLayout() {
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(16), dp(12), dp(16), dp(18));
        sheet.setBackground(ui.round(CameraUi.PAPER, 27, 0, 0));
        View handle = new View(this);
        handle.setBackground(ui.round(0xFFCFC0C3, 3, 0, 0));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(34), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(8);
        sheet.addView(handle, handleLp);
        return sheet;
    }

    private LinearLayout sheetHeader(String name, Dialog dialog) {
        LinearLayout header = ui.row();
        TextView title = ui.text(name, 20, CameraUi.INK, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = sheetButton("×", 0xFFF6E1D9);
        close.setTextSize(23);
        close.setContentDescription("关闭");
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(42), dp(42)));
        return header;
    }

    private TextView sheetButton(String title, int color) {
        TextView button = ui.text(title, 14, CameraUi.INK, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(ui.round(color, 15, 0, 0));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private LinearLayout.LayoutParams marginTop(int w, int h, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private void showSheet(Dialog dialog, LinearLayout content) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView body = new ScrollView(this);
        body.setFillViewport(false);
        body.addView(content, new ScrollView.LayoutParams(-1, -2));
        dialog.setContentView(body);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.45f);
            window.setGravity(Gravity.BOTTOM);
        }
        dialog.show();
        if (window != null) window.setLayout(landscape ? Math.min(dp(510), root.getWidth()) : -1,
                landscape ? -1 : -2);
    }

    private void showNotice() {
        new AlertDialog.Builder(this)
                .setTitle("日常打卡与使用声明")
                .setMessage("一个魂儿相机是非官方的免费开源同人应用，仅供个人日常打卡，请勿用于其他用途。\n\n"
                    + "禁止导入、制作或传播恶意、侵权、色情、暴力血腥、仇恨歧视、侮辱诽谤或侵犯隐私的素材。禁止冒充他人、骚扰、诈骗、恶意合成、误导宣传及损害成员或他人形象的行为。\n\n"
                    + "请只使用有权使用的图片，拍摄他人须征得同意。分享时请注明合成，勿冒充真实同框或官方背书。\n\n"
                    + "照片和导入素材在本机处理。角色及素材权利归原权利人，MIT 许可仅适用于项目原创代码。欢迎反馈和改进。\n\n"
                    + "启动时默认向 GitHub 查询新版本，可在设置中关闭。不上传照片和素材。只有你选择更新才会下载，安装需经系统确认，升级后下次启动会清理应用内下载的安装包。\n\n"
                    + "github.com/kkskem/OneSoulCamera")
                .setPositiveButton("知道了", null).show();
    }

    private void showSettings() {
        Dialog dialog = new Dialog(this);
        LinearLayout sheet = sheetLayout();
        sheet.addView(sheetHeader("相机设置", dialog), new LinearLayout.LayoutParams(-1, dp(45)));
        sheet.addView(settingRow("照片画质", "JPEG 98 · 最高 "+(memoryPolicy.photoPixels/1_000_000)+"MP"), marginTop(-1, dp(50), 7));
        sheet.addView(settingRow("保存位置", "系统相册 · 一个魂儿相机"), marginTop(-1, dp(50), 3));
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        sheet.addView(settingSwitch("保存后查看照片", PREF_SHOW_RESULT, prefs), marginTop(-1, dp(53), 3));
        sheet.addView(settingSwitch("快门触感反馈", PREF_HAPTIC, prefs), marginTop(-1, dp(53), 3));
        if (updater.supportsUpdates())
            sheet.addView(settingSwitch("启动时检查更新", AppUpdater.AUTO, prefs), marginTop(-1, dp(53), 3));
        TextView update=sheetButton("检查更新",CameraUi.PINK);
        update.setOnClickListener(v -> { dialog.dismiss(); updater.check(); });
        sheet.addView(update,marginTop(-1,dp(48),7));
        TextView statement=sheetButton("日常打卡与使用声明",CameraUi.LAVENDER);
        statement.setOnClickListener(v->showNotice());
        sheet.addView(statement,marginTop(-1,dp(42),5));
        TextView version = ui.text("一个魂儿相机 · "+updater.edition()+" "+updater.version()+" · 免费开源", 12, CameraUi.MUTED, false);
        version.setGravity(Gravity.CENTER);
        sheet.addView(version, marginTop(-1, dp(30), 7));
        showSheet(dialog, sheet);
    }

    private View settingRow(String label, String value) {
        LinearLayout row = ui.row();
        TextView name = ui.text(label, 14, CameraUi.INK, true);
        TextView detail = ui.text(value, 12, CameraUi.MUTED, false);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(detail, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private View settingSwitch(String label, String key, SharedPreferences prefs) {
        LinearLayout row = ui.row();
        row.addView(ui.text(label, 14, CameraUi.INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        Switch toggle = new Switch(this);
        toggle.setContentDescription(label);
        toggle.setChecked(prefs.getBoolean(key, true));
        toggle.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean(key, checked).apply());
        row.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private void choosePhoto() {
        if(capturing || resultPage!=null || fusionEditor!=null)return;
        cancelCountdown();
        if(android.os.Build.VERSION.SDK_INT>=33) {
            Intent picker=new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
            try { startActivityForResult(picker,REQ_PHOTO);return; }
            catch(android.content.ActivityNotFoundException unavailable){ /* older picker below */ }
        }
        Intent open=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(open,REQ_PHOTO); }
        catch(RuntimeException e){toast("无法打开系统相册");}
    }

    // Decode a screen preview first. A separate decode for export keeps the working
    // copy mutable, respects EXIF and avoids scaling the preview to output resolution.
    private Bitmap decodePhoto(Uri uri,boolean preview) throws IOException {
        int side=preview?Math.min(2048,memoryPolicy.photoSide):memoryPolicy.photoSide;
        long budget=preview?2_500_000L:memoryPolicy.photoPixels;
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),uri),
                (decoder,info,source)->{
                    android.util.Size size=info.getSize();
                    int[] target=Composition.decodedSize(size.getWidth(),size.getHeight(),side,budget);
                    decoder.setTargetSize(target[0],target[1]);
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB));
                    decoder.setMutableRequired(!preview);
                });
    }

    private void beginAlbumWork() {
        cancelCountdown();
        if(ui.isRotationEditing())ui.showRotationControls(false,0);
        capturing=processingPhoto=true;
        ui.setBusy(true);
        overlayView.setEnabled(false);
    }
    private void loadPhoto(Uri uri) {
        if(capturing||uri==null||!"content".equals(uri.getScheme()))return;
        saveTransform();
        beginAlbumWork();
        releaseCamera();
        new Thread(()->{
            try {
                Bitmap image=decodePhoto(uri,true);
                runOnUiThread(()->{
                    if(destroyed||isFinishing()){image.recycle();return;}
                    float oldRatio=frameRatio;
                    if(!fromAlbum())albumStartLandscape=landscape;
                    if(photoDepthActive){stopDepth();photoDepthActive=false;}
                    albumUri=uri;
                    albumBitmap=image;
                    frameRatio=(float)image.getWidth()/image.getHeight();
                    ui.photoView.setImageBitmap(image);
                    ui.setPhotoMode(true,lite());
                    restoreTransform(oldRatio);
                    updatePreviewBoxSize();
                    finishCapture();
                    resumeAlbum();
                });
            } catch(Exception | OutOfMemoryError e) {
                runOnUiThread(()->{
                    if(destroyed)return;
                    finishCapture();
                    resumeAlbum();
                    toast("照片无法读取，请换一张图片试试");
                });
            }
        },"album-preview").start();
    }
    private void resumeAlbum(){
        if(albumUri!=null && !destroyed && !capturing && resumed && fusionEditor==null &&
                resultPage==null && !photoDepthActive) {
            photoDepthActive=true;
            depthPhoto(albumBitmap);
        }
    }

    private void finishAlbum(){
        if(capturing||albumUri==null)return;
        if(overlayView.count()==0){toast("请先添加合影素材");return;}
        beginAlbumWork();
        final List<OverlayView.State> states=overlayView.snapshots();
        final Uri uri=albumUri;
        captureDepth();
        // Keep the static, downsampled depth and reference points until the photo changes.
        new Thread(()->{
            Bitmap photo=null;
            try{
                photo=decodePhoto(uri,false);
                if(destroyed){photo.recycle();return;}
                finishPhoto(photo,states);
            }catch(Exception | OutOfMemoryError e){
                if(photo!=null && !photo.isRecycled())photo.recycle();
                runOnUiThread(()->{
                    if(destroyed)return;
                    finishCapture();resumeAlbum();
                    toast("处理照片失败，请检查原图是否可用或换一张较小的照片");
                });
            }
        },"album-export").start();
    }

    private void exitAlbum(){
        if(capturing||albumUri==null||resultPage!=null||fusionEditor!=null)return;
        stopDepth();
        photoDepthActive=false;
        overlayView.clear();
        albumUri=null;
        albumBitmap=null;
        ui.photoView.setImageDrawable(null);
        frameRatio=nativePreviewRatio=CameraGeometry.frameRatio(aspectMode,landscape);
        ui.setPhotoMode(false,lite());
        updateAspectButton();
        returningFromAlbum=true;
        try { selectInitialAsset(getSharedPreferences(PREFS,MODE_PRIVATE)); }
        finally { returningFromAlbum=false; }
        updatePreviewBoxSize();
        root.post(this::maybeOpenCamera);
    }


    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","image/jpeg","image/webp"});
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_IMPORT);
        } catch (Exception e) {
            toast("打不开文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == AppUpdater.REQ_INSTALL_ACCESS) { updater.permissionResult(); return; }
        if(requestCode==REQ_PHOTO) {
            if(resultCode==RESULT_OK&&data!=null)loadPhoto(data.getData());
            return;
        }
        if(requestCode!=REQ_IMPORT||resultCode!=RESULT_OK||data==null)return;
        java.util.LinkedHashSet<Uri> uris=new java.util.LinkedHashSet<>();
        if(data.getData()!=null)uris.add(data.getData());
        ClipData clip=data.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
            Uri uri=clip.getItemAt(i).getUri();
            if(uri!=null)uris.add(uri);
        }
        if(uris.isEmpty())return;
        toast("正在导入 "+uris.size()+" 张素材");
        new Thread(()->{
            List<String> added=new ArrayList<>();
            for(Uri uri:uris){
                try{added.add(importOne(uri));}
                catch(Exception e){Log.w(TAG,"import",e);}
            }
            runOnUiThread(()->{
                if(destroyed||isFinishing())return;
                refreshAssetList();
                int failed=uris.size()-added.size();
                toast("已导入 "+added.size()+" 张"+(failed==0?"":"，失败 "+failed+" 张"));
                if(capturing||fusionEditor!=null||resultPage!=null||added.isEmpty())return;
                if(uris.size()==1)selectAsset(findAsset(added.get(0)));
                else if(resumed)showAssetDialog(6);
            });
        },"asset-import").start();
    }

    private String importOne(Uri uri) throws Exception {
        String mime = getContentResolver().getType(uri);
        String ext = ".png";
        if (mime != null) {
            String m = mime.toLowerCase(Locale.US);
            if (m.contains("webp")) ext = ".webp";
            else if (m.contains("jpeg") || m.contains("jpg")) ext = ".jpg";
        }
        String displayName = queryDisplayName(uri);
        if (displayName == null) displayName = "素材_" + System.currentTimeMillis();
        String base = stripExtension(displayName)
                .replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (base.isEmpty()) base = "素材";
        if(base.codePointCount(0,base.length())>45)base=base.substring(0,base.offsetByCodePoints(0,45));
        File dir = new File(getFilesDir(), "characters");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建素材目录");
        String fname = System.currentTimeMillis() + "-" + java.util.UUID.randomUUID()
                + "_" + base + ext;
        File dst = new File(dir, fname);
        File tmp = File.createTempFile("import_", ".tmp", dir);
        try {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new Exception("无法打开文件");
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (n > 0) out.write(buf, 0, n);
                }
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) throw new Exception("不是可用的图片");
            if(!"image/png".equals(o.outMimeType)&&!"image/jpeg".equals(o.outMimeType)&&!"image/webp".equals(o.outMimeType))
                throw new IOException("不支持的图片格式");
            if (!tmp.renameTo(dst)) throw new Exception("无法保存素材");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
        return "f:"+fname;
    }

    private String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    // ---------------- 生命周期与相机 ----------------

    boolean canOfferUpdate() {
        return resumed && !destroyed && !isFinishing() && hasWindowFocus()
                && !capturing && countdownTimer == null && albumUri == null
                && fusionEditor == null && resultPage == null;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && updater != null) updater.onFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        updater.resume();
        if (displayManager != null) displayManager.registerDisplayListener(displayListener, mainHandler);
        updateOrientation();
        if (surfaceReady && camera == null && hasCameraPermission()) maybeOpenCamera();
        resumeAlbum();
    }

    @Override
    protected void onPause() {
        updater.pause();
        super.onPause();
        resumed = false;
        if (displayManager != null) displayManager.unregisterDisplayListener(displayListener);
        cancelCountdown();
        saveTransform();
        releaseCamera();
        if (capturing && !processingPhoto) {
            captureGeneration++;
            finishCapture();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        updater.close();
        cancelCountdown();
        mainHandler.removeCallbacksAndMessages(null);
        if (fusionEditor != null) { fusionEditor.dispose(); fusionEditor = null; }
        releaseCamera();
        if (resultBitmap != null) { resultBitmap.recycle(); resultBitmap = null; }
        thumbnails.evictAll();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                maybeOpenCamera();
            } else {
                toast("相机权限未开启，仍可点「相册」编辑照片");
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        this.holder = holder;
        surfaceReady = true;
        maybeOpenCamera();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        cancelCountdown();
        releaseCamera();
        if (capturing && !processingPhoto) { captureGeneration++; finishCapture(); }
    }

    private void releaseCamera() {
        if(camera!=null || (photoDepthActive && destroyed)) {
            stopDepth();
            photoDepthActive=false;
        }
        focusGeneration++;
        if (ui != null) ui.showFocus(0, 0, 0);
        if (camera != null) {
            try {
                camera.stopPreview();
            } catch (Exception ignored) {
            }
            try {
                camera.release();
            } catch (Exception ignored) {
            }
            camera = null;
        }
        if (ui != null) ui.setZoom(0, 0, 1f, false);
    }

    private void maybeOpenCamera() {
        if(fromAlbum()){resumeAlbum();return;}
        if (!resumed || destroyed || capturing || fusionEditor != null || resultPage != null || !surfaceReady || holder == null || camera != null) return;
        if (!hasCameraPermission()) return;

        int desiredFacing = isFront
                ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
        int id = findCamera(desiredFacing);
        if (id < 0) {
            if (Camera.getNumberOfCameras() == 0) { toast("没有找到摄像头"); return; }
            id = 0;
            Camera.CameraInfo actual = new Camera.CameraInfo();
            Camera.getCameraInfo(id, actual);
            isFront = actual.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("is_front", isFront).apply();
            updateAspectButton();
        }

        try {
            openConfiguredCamera(id,false);
        } catch(Exception first) {
            Log.w(TAG,"Preferred camera configuration failed; retrying driver defaults",first);
            try {openConfiguredCamera(id,true);}
            catch(Exception second) {
                Log.e(TAG,"openCamera fallback",second);
                toast("打开相机失败："+second.getMessage());
            }
        }
    }

    private void openConfiguredCamera(int id,boolean conservative) throws Exception {
        Camera c=Camera.open(id);
        boolean attached=false;
        try {
            Camera.Parameters params=c.getParameters();
            if(!conservative) {
            List<Camera.Size> previewSizes = params.getSupportedPreviewSizes();
            List<Camera.Size> pictureSizes = params.getSupportedPictureSizes();

            double desired = aspectMode == 1 ? 16.0 / 9.0 : 4.0 / 3.0;
            double other = aspectMode == 1 ? 4.0 / 3.0 : 16.0 / 9.0;
            double[] order = {desired, other};
            Camera.Size ps = null;
            Camera.Size pic = null;
            long bestCropPixels = -1;
            for (double r : order) {
                Camera.Size a = chooseSize(previewSizes, r, 1920, 0);
                Camera.Size b = chooseSize(pictureSizes, r, memoryPolicy.photoSide, memoryPolicy.photoPixels);
                if (a != null && b != null) {
                    int[] crop = CameraGeometry.cropSize(Math.max(b.width, b.height),
                            Math.min(b.width, b.height), (float) desired, 1f);
                    long pixels = (long) crop[0] * crop[1];
                    if (pixels > bestCropPixels) {
                        bestCropPixels = pixels;
                        ps = a;
                        pic = b;
                    }
                }
            }
            if (ps == null || pic == null) {
                ps = chooseSize(previewSizes, 16.0 / 9.0, 1920, 0);
                if (ps == null && previewSizes != null && !previewSizes.isEmpty()) {
                    ps = previewSizes.get(0);
                }
                double r = ps != null ? (double) ps.width / ps.height : 4.0 / 3.0;
                pic = chooseSize(pictureSizes, r, memoryPolicy.photoSide, memoryPolicy.photoPixels);
                if (pic == null && pictureSizes != null && !pictureSizes.isEmpty()) {
                    for (Camera.Size candidate : pictureSizes) {
                        long pixels = (long) candidate.width * candidate.height;
                        if (pixels <= memoryPolicy.photoPixels && Math.max(candidate.width, candidate.height) <= memoryPolicy.photoSide
                                && (pic == null || pixels > (long) pic.width * pic.height)) pic = candidate;
                    }
                    if (pic == null) pic = Collections.min(pictureSizes,
                            Comparator.comparingLong(size -> (long) size.width * size.height));
                }
            }
            if (ps == null || pic == null) {
                throw new IOException("摄像头没有合适的预览或拍照尺寸");
            }

            params.setPreviewSize(ps.width, ps.height);
            params.setPictureSize(pic.width, pic.height);
            }
            Camera.CameraInfo info=new Camera.CameraInfo();
            Camera.getCameraInfo(id,info);
            displayDegrees=currentDisplayDegrees();
            previewDegrees=CameraGeometry.previewRotation(info.orientation,displayDegrees,isFront);
            jpegDegrees=CameraGeometry.jpegRotation(info.orientation,displayDegrees,isFront);
            params.setRotation(jpegDegrees);
            if(!conservative) {
                params.setJpegQuality(100);
                configureZoom(params,false);
                List<String> focusModes=params.getSupportedFocusModes();
                if(focusModes!=null&&focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                else if(focusModes!=null&&focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO))
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                c.setParameters(params);
            } else {
                // A number of Camera1 drivers reject otherwise advertised size/focus/zoom
                // combinations. Reopen with the vendor's default sizes and software zoom.
                try {
                    if(params.isZoomSupported())params.setZoom(0);
                    c.setParameters(params);
                } catch(RuntimeException rejected) {
                    Log.w(TAG,"Driver default parameters retained",rejected);
                    params=c.getParameters();
                }
                configureZoom(params,true);
            }
            Camera.Parameters actual=c.getParameters();
            Camera.Size ps=actual.getPreviewSize(),pic=actual.getPictureSize();
            if(ps==null||pic==null||ps.width<=0||ps.height<=0||pic.width<=0||pic.height<=0)
                throw new IOException("摄像头返回无效尺寸");
            c.setDisplayOrientation(previewDegrees);
            c.setPreviewDisplay(holder);
            c.startPreview();
            camera=c;attached=true;
            nativePreviewRatio=CameraGeometry.bufferRatio(ps.width,ps.height,previewDegrees);
            updateZoomUi();updatePreviewBoxSize();
            depthCamera(c,actual,previewDegrees,isFront);
            Log.i(TAG,"camera opened "+(conservative?"compatible/default":"preferred")
                    +" preview="+ps.width+"x"+ps.height+" picture="+pic.width+"x"+pic.height);
        } finally {
            if(!attached)try{c.release();}catch(RuntimeException ignored){}
        }
    }

    private Camera.Size chooseSize(List<Camera.Size> sizes, double ratio,
                                   int maxWidth, long maxPixels) {
        if (sizes == null) return null;
        Camera.Size best = null;
        for (Camera.Size s : sizes) {
            if (s.height <= 0) continue;
            double r = (double) s.width / s.height;
            if (Math.abs(r - ratio) / ratio > 0.02) continue;
            if (Math.max(s.width,s.height)>maxWidth) continue;
            if (maxPixels > 0 && (long) s.width * s.height > maxPixels) continue;
            if (best == null || (long) s.width * s.height > (long) best.width * best.height) {
                best = s;
            }
        }
        return best;
    }

    private int currentDisplayDegrees() {
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        if (rotation == Surface.ROTATION_90) return 90;
        if (rotation == Surface.ROTATION_180) return 180;
        if (rotation == Surface.ROTATION_270) return 270;
        return 0;
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        updateOrientation();
    }

    private void updateOrientation() {
        if (ui == null || destroyed) return;
        boolean nextLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int nextDegrees = currentDisplayDegrees();
        if (nextLandscape == landscape && nextDegrees == displayDegrees && !orientationPending) return;
        cancelCountdown();
        if (capturing) { orientationPending = true; return; }
        orientationPending = false;
        if(quickPicker!=null)quickPicker.dismiss();
        if (nextLandscape != landscape) {
            saveTransform();
            float previousRatio=frameRatio;
            landscape = nextLandscape;
            overlayView.cancelTransform();
            if(!fromAlbum())frameRatio = CameraGeometry.frameRatio(aspectMode, landscape);
            ui.setLandscape(landscape);
            if(!fromAlbum()){
                restoreTransform(previousRatio);
                saveTransform();
            } else ui.setPhotoMode(true,lite());
            layoutResultBody();
            if (fusionEditor != null) fusionEditor.setLandscape(landscape);
        }
        displayDegrees = nextDegrees;
        if(fromAlbum()){updatePreviewBoxSize();return;}
        nativePreviewRatio = frameRatio;
        updateAspectButton();
        updatePreviewBoxSize();
        releaseCamera();
        maybeOpenCamera();
    }

    private String zoomKey() { return isFront ? "zoom_front" : "zoom_back"; }

    private void configureZoom(Camera.Parameters params,boolean softwareOnly) {
        hardwareZoom = !softwareOnly&&params.isZoomSupported() && params.getMaxZoom() > 0;
        List<Integer> supported = hardwareZoom ? params.getZoomRatios() : null;
        if(hardwareZoom&&(supported==null||supported.size()<=params.getMaxZoom()))hardwareZoom=false;
        if(hardwareZoom) {
            int previous=0;
            for(int i=0;i<=params.getMaxZoom();i++){
                Integer ratio=supported.get(i);
                if(ratio==null||ratio<100||ratio<previous){hardwareZoom=false;break;}
                previous=ratio;
            }
        }
        if (hardwareZoom) zoomRatios = new ArrayList<>(supported.subList(0, params.getMaxZoom() + 1));
        else {
            zoomRatios = new ArrayList<>();
            for (int ratio = 100; ratio <= 300; ratio += 10) zoomRatios.add(ratio);
        }
        int wanted = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(zoomKey(), 100);
        zoomIndex = 0;
        for (int i = 1; i < zoomRatios.size(); i++) {
            if (Math.abs(zoomRatios.get(i) - wanted) < Math.abs(zoomRatios.get(zoomIndex) - wanted)) zoomIndex = i;
        }
        softwareZoom = hardwareZoom ? 1f : zoomRatios.get(zoomIndex) / 100f;
        if (hardwareZoom) params.setZoom(zoomIndex);
    }

    private void updateZoomUi() {
        ui.setZoom(zoomRatios.size() - 1, zoomIndex, zoomRatios.get(zoomIndex) / 100f, camera != null && !capturing);
    }

    private void setZoom(int index) {
        if (capturing || camera == null || index < 0 || index >= zoomRatios.size()) { updateZoomUi(); return; }
        try {
            if (hardwareZoom) {
                Camera.Parameters params = camera.getParameters();
                params.setZoom(index);
                camera.setParameters(params);
            } else {
                softwareZoom = zoomRatios.get(index) / 100f;
                updatePreviewBoxSize();
            }
            resetDepth();
            zoomIndex = index;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(zoomKey(), zoomRatios.get(index)).apply();
        } catch (RuntimeException e) {
            Log.w(TAG, "zoom", e);
            toast("当前镜头无法调整到此倍率");
        }
        updateZoomUi();
    }

    private void focusAt(float x, float y) {
        if (camera == null || capturing) return;
        final Camera target = camera;
        final long generation = ++focusGeneration;
        final int width = ui.previewBox.getWidth(), height = ui.previewBox.getHeight();
        final int surfaceW = surfaceView.getWidth(), surfaceH = surfaceView.getHeight();
        if (width <= 0 || height <= 0 || surfaceW <= 0 || surfaceH <= 0) return;
        float[] sensor = CameraGeometry.sensorPoint((x + (surfaceW - width) / 2f) / surfaceW,
                (y + (surfaceH - height) / 2f) / surfaceH, previewDegrees, isFront);
        int left = Math.max(-1000, Math.min(800, Math.round(sensor[0]) - 100));
        int top = Math.max(-1000, Math.min(800, Math.round(sensor[1]) - 100));
        Camera.Area area = new Camera.Area(new Rect(left, top, left + 200, top + 200), 1000);
        try {
            Camera.Parameters params = target.getParameters();
            List<String> modes = params.getSupportedFocusModes();
            boolean canSetAuto = modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_AUTO);
            boolean auto = canSetAuto || Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE.equals(params.getFocusMode());
            boolean metering = params.getMaxNumMeteringAreas() > 0;
            if (!auto && !metering) { toast("当前镜头为固定焦距"); return; }
            if (auto) {
                target.cancelAutoFocus();
                if (canSetAuto) params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                if (params.getMaxNumFocusAreas() > 0) params.setFocusAreas(Collections.singletonList(area));
            }
            if (metering) params.setMeteringAreas(Collections.singletonList(area));
            target.setParameters(params);
            ui.showFocus(x, y, 1);
            if (auto) target.autoFocus((success, cam) -> {
                if (camera != target || generation != focusGeneration || capturing) return;
                ui.showFocus(x, y, success ? 2 : 3);
                mainHandler.postDelayed(() -> resetFocus(target, generation), 1400);
            });
            else mainHandler.postDelayed(() -> resetFocus(target, generation), 1400);
            mainHandler.postDelayed(() -> resetFocus(target, generation), 3500);
        } catch (RuntimeException e) {
            Log.w(TAG, "tap focus", e);
            resetFocus(target, generation);
        }
    }

    private void resetFocus(Camera target, long generation) {
        if (camera != target || generation != focusGeneration || capturing) return;
        focusGeneration++;
        ui.showFocus(0, 0, 0);
        try {
            target.cancelAutoFocus();
            Camera.Parameters params = target.getParameters();
            if (params.getMaxNumFocusAreas() > 0) params.setFocusAreas(null);
            if (params.getMaxNumMeteringAreas() > 0) params.setMeteringAreas(null);
            List<String> modes = params.getSupportedFocusModes();
            if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            target.setParameters(params);
        } catch (RuntimeException e) { Log.w(TAG, "restore focus", e); }
    }

    private int findCamera(int facing) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        for(int i=0;i<Camera.getNumberOfCameras();i++) {
            try {
                Camera.getCameraInfo(i,info);
                if(info.facing==facing)return i;
            } catch(RuntimeException e){Log.w(TAG,"Cannot query camera "+i,e);}
        }
        return -1;
    }

    private void switchCamera() {
        if (capturing || fromAlbum()) return;
        if (!hasCameraPermission()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        int facing = isFront ? Camera.CameraInfo.CAMERA_FACING_BACK : Camera.CameraInfo.CAMERA_FACING_FRONT;
        if (findCamera(facing) < 0) { toast("当前设备没有对应的前置或后置摄像头"); return; }
        cancelCountdown();
        isFront = !isFront;
        updateAspectButton();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("is_front", isFront).apply();
        releaseCamera();
        maybeOpenCamera();
    }

    private void setAspect(int mode) {
        if (capturing || fromAlbum() || aspectMode == mode) return;
        saveTransform();
        float previousRatio=frameRatio;
        cancelCountdown();
        aspectMode = mode;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("aspect_mode", mode).apply();
        frameRatio = CameraGeometry.frameRatio(aspectMode, landscape);
        restoreTransform(previousRatio);
        saveTransform();
        updateAspectButton();
        updatePreviewBoxSize();
        if (camera != null) {
            releaseCamera();
            maybeOpenCamera();
        }
    }

    // ---------------- 拍照与合成 ----------------

    private void cycleTimerSeconds() {
        if (capturing) return;
        cancelCountdown();
        timerSeconds = timerSeconds == 0 ? 3 : timerSeconds == 3 ? 5 : timerSeconds == 5 ? 10 : 0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("timer_seconds", timerSeconds).apply();
        ui.setTimer(timerSeconds);
    }

    private boolean cancelCountdown() {
        if (countdownTimer == null) return false;
        countdownTimer.cancel();
        countdownTimer = null;
        if (ui != null) ui.setCountdown(0);
        return true;
    }

    private void takePhoto() {
        if(fromAlbum()){finishAlbum();return;}
        if (cancelCountdown()) return;
        if (camera == null || capturing || timerSeconds == 0 || overlayView.getBitmap() == null) {
            captureNow(); return;
        }
        ui.setCountdown(timerSeconds);
        countdownTimer = new CountDownTimer(timerSeconds * 1000L, 1000) {
            @Override public void onTick(long remaining) { ui.setCountdown((int) ((remaining + 999) / 1000)); }
            @Override public void onFinish() {
                countdownTimer = null;
                ui.setCountdown(0);
                if (resumed && !destroyed) captureNow();
            }
        };
        countdownTimer.start();
    }

    private void captureNow() {
        if (camera == null) {
            if (!hasCameraPermission()) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            } else {
                toast("相机还没准备好");
            }
            return;
        }
        if (capturing) return;
        if (overlayView.getBitmap() == null) {
            toast("还没有素材");
            return;
        }
        saveTransform();
        if(ui.isRotationEditing())ui.showRotationControls(false,0);
        capturing = true;
        processingPhoto = false;
        focusGeneration++;
        ui.showFocus(0, 0, 0);
        updateZoomUi();
        ui.setBusy(true);
        overlayView.setEnabled(false);
        final int generation = ++captureGeneration;
        final List<OverlayView.State> states = overlayView.snapshots();
        captureDepth();
        final boolean mirror = isFront;
        final float outputRatio = frameRatio;
        final boolean outputLandscape = landscape;
        final int requestedRotation = jpegDegrees;
        final float digitalZoom = softwareZoom;
        final Camera target = camera;
        final boolean[] started = {false};
        Runnable shoot = () -> {
            if (started[0] || !capturing || generation != captureGeneration || camera != target || destroyed) return;
            started[0] = true;
            if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_HAPTIC, true)) {
                ui.shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
            ui.flash();
            try {
                target.takePicture(null, null, new Camera.PictureCallback() {
                    @Override public void onPictureTaken(byte[] data, Camera cam) {
                        if (generation != captureGeneration || !capturing || destroyed) return;
                        processingPhoto = true;
                        releaseCamera();
                        processPhoto(data, mirror, states, outputRatio, outputLandscape, requestedRotation, digitalZoom);
                    }
                });
            } catch (RuntimeException e) {
                finishCapture();
                Log.e(TAG, "takePicture", e);
                toast("拍照失败：" + e.getMessage());
            }
        };
        // AUTO-only cameras need an explicit focus request. Continuous cameras also lock focus for capture.
        // A timeout ensures that a slow or failed autofocus cannot leave the shutter permanently disabled.
        try {
            Camera.Parameters params = target.getParameters();
            String mode = params.getFocusMode();
            if (Camera.Parameters.FOCUS_MODE_AUTO.equals(mode)
                    || Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE.equals(mode)) {
                target.cancelAutoFocus();
                mainHandler.postDelayed(shoot, 1200);
                target.autoFocus((success, cam) -> { mainHandler.removeCallbacks(shoot); shoot.run(); });
            } else shoot.run();
        } catch (RuntimeException e) {
            Log.w(TAG, "capture autofocus", e);
            mainHandler.removeCallbacks(shoot);
            shoot.run();
        }
    }

    private void finishCapture() {
        capturing = false;
        processingPhoto = false;
        overlayView.setEnabled(true);
        ui.setBusy(false);
        if (camera != null) {
            updateZoomUi();
            resetFocus(camera, focusGeneration);
        }
        if (orientationPending) updateOrientation();
        if(camera==null&&fusionEditor==null&&resultPage==null)maybeOpenCamera();
    }

    private void processPhoto(final byte[] data, final boolean mirror,
                              final List<OverlayView.State> states, final float outputRatio, final boolean outputLandscape,
                              final int requestedRotation, final float digitalZoom) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap src = null;
                Bitmap out = null;
                try {
                    src = decodeFull(data);
                    if (src == null) throw new Exception("图片解码失败");
                    int srcW = src.getWidth();
                    int srcH = src.getHeight();

                    int orientation = readExifOrientation(data);
                    int deg = 0;
                    boolean flip = false;
                    switch (orientation) {
                        case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                            flip = true;
                            break;
                        case ExifInterface.ORIENTATION_ROTATE_180:
                            deg = 180;
                            break;
                        case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                            deg = 180;
                            flip = true;
                            break;
                        case ExifInterface.ORIENTATION_TRANSPOSE:
                            deg = 90;
                            flip = true;
                            break;
                        case ExifInterface.ORIENTATION_ROTATE_90:
                            deg = 90;
                            break;
                        case ExifInterface.ORIENTATION_TRANSVERSE:
                            deg = 270;
                            flip = true;
                            break;
                        case ExifInterface.ORIENTATION_ROTATE_270:
                            deg = 270;
                            break;
                        default:
                            break;
                    }
                    if (mirror) flip = !flip;
                    deg = CameraGeometry.resolveRotation(deg, orientation != ExifInterface.ORIENTATION_NORMAL
                            && orientation != ExifInterface.ORIENTATION_UNDEFINED,
                            srcW, srcH, outputLandscape, requestedRotation);
                    boolean swap = deg % 180 != 0;
                    int orientedW = swap ? srcH : srcW;
                    int orientedH = swap ? srcW : srcH;
                    int[] crop = CameraGeometry.cropSize(orientedW, orientedH, outputRatio, digitalZoom);
                    int outW = crop[0];
                    int outH = crop[1];
                    out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(out);
                    Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                    Matrix m = new Matrix();
                    m.postRotate(deg);
                    if (flip) m.postScale(-1f, 1f);
                    RectF bounds = new RectF(0, 0, srcW, srcH);
                    m.mapRect(bounds);
                    m.postTranslate(-bounds.left - (orientedW - outW) / 2f,
                            -bounds.top - (orientedH - outH) / 2f);
                    canvas.drawBitmap(src, m, paint);
                    src.recycle();
                    src = null;
                    finishPhoto(out,states);
                    out=null;
                } catch (final Exception e) {
                    Log.e(TAG, "processPhoto", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!destroyed) {
                                finishCapture();
                                toast("照片处理失败：" + e.getMessage());
                            }
                        }
                    });
                } catch (OutOfMemoryError error) {
                    Log.e(TAG, "照片合成内存不足", error);
                    runOnUiThread(() -> {
                        if (!destroyed) {
                            finishCapture();
                            toast("照片过大，合成内存不足，请重试其他画幅");
                        }
                    });
                } finally {
                    if (src != null) src.recycle();
                    if (out != null) out.recycle();
                }
            }
        }, "photo-process");
        t.start();
    }

    private Bitmap decodeFull(byte[] data) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample=CameraMemoryPolicy.sampleSize(bounds.outWidth,bounds.outHeight,memoryPolicy.photoSide,memoryPolicy.photoPixels);
        for(int attempt=0;attempt<3;attempt++){
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inSampleSize=sample;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try {return BitmapFactory.decodeByteArray(data,0,data.length,opts);}
            catch(OutOfMemoryError error){
                if(attempt==2)throw error;
                sample*=2;Log.w(TAG,"Retry JPEG decode at sample "+sample,error);
            }
        }
        return null;
    }

    private int readExifOrientation(byte[] data) {
        try {
            ExifInterface exif = new ExifInterface(new java.io.ByteArrayInputStream(data));
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            Log.w(TAG, "exif", e);
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    final Uri saveBitmap(Bitmap bmp) throws Exception {
        String name = "A-SOUL_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",
                Locale.US).format(new Date()) + ".jpg";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/一个魂儿相机");
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new Exception("写入相册失败");
        boolean saved = false;
        try {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null || !bmp.compress(Bitmap.CompressFormat.JPEG, 98, os)) {
                    throw new Exception("压缩图片失败");
                }
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (getContentResolver().update(uri, done, null, null) == 0) throw new Exception("保存图片失败");
            saved = true;
            return uri;
        } finally {
            if (!saved) {
                try { getContentResolver().delete(uri, null, null); } catch (Exception ignored) { }
            }
        }
    }

    final String assetName(String id) {
        AssetItem item=findAsset(id);
        return item==null?id:item.name;
    }

    final void openEditor(Editor editor) {
        fusionEditor=editor;
        root.addView(editor, new FrameLayout.LayoutParams(-1,-1));
        ui.content.setVisibility(View.INVISIBLE);
        finishCapture();
    }

    final boolean wantsPreview() {
        return getSharedPreferences(PREFS,MODE_PRIVATE).getBoolean(PREF_SHOW_RESULT,true);
    }

    final void onSaved(Uri uri, Bitmap preview, int width, int height) {
        if (destroyed) {
            if (preview!=null) preview.recycle();
            return;
        }
        if(fusionEditor!=null) closeFusionEditor();
        if(preview!=null && wantsPreview()) showResult(uri,preview,width,height);
        else {
            if(preview!=null)preview.recycle();
            toast("合影已保存（"+width+"×"+height+"）");
        }
        if(capturing) finishCapture();
    }

    final void editorFailed(){
        closeFusionEditor();
        finishCapture();
        toast("融合编辑器初始化失败，请重试");
    }

    final void closeFusionEditor() {
        if (fusionEditor == null) return;
        root.removeView(fusionEditor);
        fusionEditor.dispose();
        fusionEditor = null;
        ui.content.setVisibility(View.VISIBLE);
        root.post(this::maybeOpenCamera);
    }

    private void showResult(Uri uri, Bitmap bitmap, int width, int height) {
        if (resultPage != null) closeResult();
        resultBitmap = bitmap;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(CameraUi.PAPER);
        page.setPadding(dp(16), dp(5), dp(16), dp(17));
        page.setClickable(true);
        LinearLayout header = ui.row();
        TextView back = sheetButton("‹", 0xFFF8E3D9);
        back.setTextSize(26);
        back.setContentDescription(fromAlbum()?"返回编辑":"返回相机");
        back.setOnClickListener(v -> closeResult());
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = ui.text(fromAlbum()?"合影已保存":"拍摄完成", 19, CameraUi.INK, true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(ui.image("group"), new LinearLayout.LayoutParams(dp(110), dp(28)));
        page.addView(header, new LinearLayout.LayoutParams(-1, dp(57)));
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(ui.round(0xFFFFFDF8, 20, 0xFFF4E4D9, 1));
        frame.setPadding(dp(5), dp(5), dp(5), dp(5));
        frame.setClipToOutline(true);
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setImageBitmap(bitmap);
        photo.setContentDescription("合影成片");
        frame.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        resultFrame = frame;
        resultBody = new LinearLayout(this);
        resultSidebar = new LinearLayout(this);
        resultSidebar.setOrientation(LinearLayout.VERTICAL);
        resultSidebar.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(resultBody, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout saved = ui.row();
        saved.setBackground(ui.round(CameraUi.LAVENDER, 18, 0, 0));
        saved.setPadding(dp(12), dp(8), dp(12), dp(8));
        saved.addView(ui.image(overlayView.count()>1||currentAsset==null?"group":currentAsset.icon),
                new LinearLayout.LayoutParams(dp(49), dp(49)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(9), 0, 0, 0);
        info.addView(ui.text("已保存到相册", 16, CameraUi.INK, true));
        info.addView(ui.text(width + " × " + height + " · JPEG", 12, CameraUi.MUTED, false),
                marginTop(-1, -2, 5));
        saved.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        resultSidebar.addView(saved, marginTop(-1, dp(69), 11));
        LinearLayout actions = ui.row();
        TextView share = sheetButton("分享", 0xFFFFFDF8);
        share.setOnClickListener(v -> sharePhoto(uri));
        actions.addView(share, new LinearLayout.LayoutParams(0, dp(52), 1));
        LinearLayout next = ui.row();
        next.setGravity(Gravity.CENTER);
        next.setBackground(ui.round(CameraUi.PEACH, 15, 0, 0));
        next.addView(ui.image("shutter"), new LinearLayout.LayoutParams(dp(32), dp(32)));
        next.addView(ui.text(fromAlbum()?"继续编辑":"继续拍摄", 15, CameraUi.INK, true));
        next.setContentDescription(fromAlbum()?"继续编辑":"继续拍摄");
        next.setOnClickListener(v -> closeResult());
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(0, dp(52), 1.3f);
        nextLp.leftMargin = dp(11);
        actions.addView(next, nextLp);
        resultSidebar.addView(actions, marginTop(-1, dp(54), 10));
        layoutResultBody();
        resultPage = page;
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        ui.content.setVisibility(View.INVISIBLE);
        releaseCamera();
    }

    private void layoutResultBody() {
        if (resultBody == null) return;
        resultBody.removeAllViews();
        resultBody.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (landscape) {
            resultBody.addView(resultFrame, new LinearLayout.LayoutParams(0, -1, 1));
            LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(dp(Math.min(228,Math.max(194,getResources().getConfiguration().screenWidthDp/4))), -1);
            side.leftMargin = dp(12);
            resultBody.addView(resultSidebar, side);
        } else {
            resultBody.addView(resultFrame, new LinearLayout.LayoutParams(-1, 0, 1));
            resultBody.addView(resultSidebar, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void closeResult() {
        if (resultPage == null) return;
        root.removeView(resultPage);
        resultPage = null;
        resultBody = null; resultFrame = null; resultSidebar = null;
        if (resultBitmap != null) { resultBitmap.recycle(); resultBitmap = null; }
        ui.content.setVisibility(View.VISIBLE);
        root.post(this::maybeOpenCamera);
    }

    private void sharePhoto(Uri uri) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("image/jpeg");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newUri(getContentResolver(), "合影", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(send, "分享合影")); }
        catch (Exception e) { toast("无法打开分享面板"); }
    }

    @Override public void onBackPressed() {
        if (cancelCountdown()) return;
        if(capturing)return;
        if (fusionEditor != null) fusionEditor.confirmRetake();
        else if (resultPage != null) closeResult();
        else if (cancelReferencePick()) return;
        else if (ui.isRotationEditing())ui.showRotationControls(false,0);
        else if (fromAlbum())exitAlbum();
        else super.onBackPressed();
    }
}
