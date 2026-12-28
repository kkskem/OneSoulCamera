package com.lingying.heying;

/** Conservative bitmap budgets for lower-memory Android devices. */
final class CameraMemoryPolicy {
    final long photoPixels,groupPixels,assetPixels;
    final int photoSide,assetSide;
    CameraMemoryPolicy(int heapMb,boolean lowRam) {
        if(lowRam||heapMb<128) {
            photoPixels=6_000_000L;groupPixels=6_000_000L;assetPixels=2_000_000L;
            // A slim full-length pose can be just over 2048px but well below 2MP.
            // Keep the pixel budget while avoiding 2x subsampling in both axes.
            photoSide=3600;assetSide=2176;
        } else if(heapMb<256) {
            photoPixels=12_000_000L;groupPixels=10_000_000L;assetPixels=3_500_000L;
            photoSide=4500;assetSide=3072;
        } else {
            photoPixels=16_000_000L;groupPixels=18_000_000L;assetPixels=6_000_000L;
            photoSide=5000;assetSide=4096;
        }
    }
    static int sampleSize(int width,int height,int side,long pixels) {
        if(width<=0||height<=0||pixels<=0||side<=0)throw new IllegalArgumentException("image bounds");
        int sample=1;
        while(Math.max((width+sample-1L)/sample,(height+sample-1L)/sample)>side
                ||((width+sample-1L)/sample)*((height+sample-1L)/sample)>pixels) {
            if(sample>=1<<29)break;
            sample*=2;
        }
        return sample;
    }
}
