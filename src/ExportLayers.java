package com.lingying.heying;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.List;

/** Worker-thread only. Temporary render textures do not replace library bitmaps.
 * Keep memory bounded, including when the editor renders the photo in strips. */
final class ExportLayers implements AutoCloseable {
    private final List<Bitmap> owned=new ArrayList<>();
    final List<OverlayView.State> states=new ArrayList<>();

    ExportLayers(List<OverlayView.State> originals,int width) {
        Runtime rt=Runtime.getRuntime();
        long available=rt.maxMemory()-rt.totalMemory()+rt.freeMemory();
        long budget=Math.max(0,Math.min(32L<<20,(available-(24L<<20))/2));
        for(OverlayView.State s:originals) {
            Bitmap original=s.bitmap;
            long bytes=16L*original.getWidth()*original.getHeight();
            if(s.assetId.startsWith("b:") && bytes<=budget &&
                    s.widthFraction*width>original.getWidth()*1.1f) {
                try {
                    boolean detail=CubicSampling.enhanceDetail(s.assetId,original.getWidth(),s.widthFraction*width);
                    Bitmap larger=expand(original,detail);
                    owned.add(larger);
                    states.add(new OverlayView.State(s.assetId,larger,s.cx,s.cy,s.widthFraction,s.flipX,s.rotation));
                    budget-=bytes;
                    continue;
                }catch(OutOfMemoryError unavailable){budget=0;}
            }
            states.add(s);
        }
    }

    private static Bitmap expand(Bitmap src, boolean detail) {
        int w=src.getWidth(),h=src.getHeight(),n=w*2;
        int[] input=new int[w], pair=new int[2*n];
        int[][] rows=new int[5][n];
        // A rolling window adds only three source scanlines, not a full bitmap.
        int[][] raw=detail ? new int[3][w] : null;
        if (detail) src.getPixels(raw[0],0,w,0,0,w,1);
        Bitmap dst=Bitmap.createBitmap(n,2*h,Bitmap.Config.ARGB_8888);
        for(int y=-2;y<h+2;y++){
            int read=Math.min(h-1,Math.max(0,y));
            if (!detail) {
                src.getPixels(input,0,w,0,read,w,1);
            } else {
                if (y>=0 && y+1<h) src.getPixels(raw[(y+1)%3],0,w,0,y+1,w,1);
                if (read==0 || read==h-1) System.arraycopy(raw[read%3],0,input,0,w);
                else CubicSampling.detailRow(raw[(y-1)%3],raw[y%3],raw[(y+1)%3],input);
            }
            int[] tmp=rows[0];
            System.arraycopy(rows,1,rows,0,4);
            CubicSampling.expandRow(input,tmp);
            rows[4]=tmp;
            if(y<2)continue;
            for(int x=0;x<n;x++){
                pair[x]=CubicSampling.straight(CubicSampling.quarter(rows[3][x],rows[2][x],rows[1][x],rows[0][x]));
                pair[n+x]=CubicSampling.straight(CubicSampling.quarter(rows[1][x],rows[2][x],rows[3][x],rows[4][x]));
            }
            dst.setPixels(pair,0,n,0,2*(y-2),n,2);
        }
        return dst;
    }
    @Override public void close(){ for(Bitmap b:owned)b.recycle(); }
}
