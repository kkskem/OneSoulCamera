package com.lingying.heying;

import android.graphics.Bitmap;
import android.net.Uri;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/** Full edition keeps the original launch component and application ID. */
public final class MainActivity extends CameraActivity {
    @Override boolean lite(){ return false; }
    private LiveDepth liveDepth;
    private java.util.Map<String,android.graphics.PointF> capturedPoints=java.util.Collections.emptyMap();
    @Override void initDepth(CameraUi ui){liveDepth=new LiveDepth(ui);}
    @Override void depthCamera(android.hardware.Camera c,android.hardware.Camera.Parameters p,int degrees,boolean mirror){
        liveDepth.start(c,p,degrees,mirror);
    }
    @Override void depthPhoto(Bitmap photo){liveDepth.startPhoto(photo);}
    @Override void depthSelection(){if(liveDepth!=null)liveDepth.selectionChanged();}
    @Override boolean cancelReferencePick(){return liveDepth!=null && liveDepth.cancelReferencePick();}
    @Override void stopDepth(){liveDepth.stop();}
    @Override void resetDepth(){liveDepth.reset();}
    @Override void captureDepth(){capturedPoints=liveDepth.capture();}


    @Override void finishPhoto(Bitmap photo, List<OverlayView.State> states) {
        FusionEngine engine = new FusionEngine(photo, states);
        runOnUiThread(() -> {
            if (destroyed) { engine.close(); return; }
            FusionEditorView editor=null;
            try {
                List<String> names=new ArrayList<>();
                for (OverlayView.State s:states) names.add(assetName(s.assetId));
                editor=new FusionEditorView(this,engine,names,capturedPoints,new FusionEditorView.Listener() {
                    @Override public Uri write(Bitmap bitmap) throws Exception { return saveBitmap(bitmap); }
                    @Override public void saved(Uri uri, Bitmap preview, int width, int height) {
                        onSaved(uri,preview,width,height);
                    }
                    @Override public void retake() { closeFusionEditor(); }
                },landscape,fromAlbum());
                openEditor(editor);
            } catch (RuntimeException | OutOfMemoryError e) {
                if(editor==null) engine.close();
                Log.e("OneSoulCamera","Fusion editor",e);
                editorFailed();
            }
        });
    }
}
