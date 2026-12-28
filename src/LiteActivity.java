package com.lingying.heying;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import java.util.List;

/** No editor, inference or extra full-resolution copy on this path. */
public final class LiteActivity extends CameraActivity {
    @Override boolean lite(){ return true; }

    @Override void finishPhoto(Bitmap photo, List<OverlayView.State> states) throws Exception {
        int width=photo.getWidth(),height=photo.getHeight();
        Canvas canvas=new Canvas(photo);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        try(ExportLayers export=new ExportLayers(states,width)){
            for(OverlayView.State state:export.states)
                OverlayView.drawState(canvas,state,width,height,paint);
        }

        Uri uri=saveBitmap(photo);
        Bitmap preview=null;
        if(!destroyed && wantsPreview()) {
            try {
                float scale=Math.min(1f,1400f/Math.max(width,height));
                preview=Bitmap.createScaledBitmap(photo,Math.max(1,Math.round(width*scale)),
                        Math.max(1,Math.round(height*scale)),true);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // MediaStore has committed the photo. A thumbnail failure must not cause a retry.
            }
        }
        if(preview!=photo)photo.recycle();
        final Bitmap result=preview;
        runOnUiThread(()->onSaved(uri,result,width,height));
    }
}
