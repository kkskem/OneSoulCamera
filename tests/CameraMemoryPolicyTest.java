package com.lingying.heying;

public final class CameraMemoryPolicyTest {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        CameraMemoryPolicy high=new CameraMemoryPolicy(384,false);
        CameraMemoryPolicy low=new CameraMemoryPolicy(96,true);
        check(high.photoPixels==16_000_000L,"normal photo cap");
        check(low.photoPixels<high.photoPixels && low.groupPixels<high.groupPixels,"lower RAM budgets");
        check(CameraMemoryPolicy.sampleSize(4096,3072,high.photoSide,high.photoPixels)==1,"12MP retained");
        check(CameraMemoryPolicy.sampleSize(4096,3072,low.photoSide,low.photoPixels)==2,"low memory reduce");
        check(CameraMemoryPolicy.sampleSize(4000,4000,4096,1_000_000)==4,"asset budget");
        check(CameraMemoryPolicy.sampleSize(100,10000,2048,2_000_000)==8,"long asset");
        check(CameraMemoryPolicy.sampleSize(910,1085,2048,2_000_000)==1,"builtin retained");
        check(CameraMemoryPolicy.sampleSize(620,2052,low.assetSide,low.assetPixels)==1,"narrow full body kept");
        check(CameraMemoryPolicy.sampleSize(1200,2052,low.assetSide,low.assetPixels)==2,"pixel cap still enforced");
        System.out.println("CameraMemoryPolicy tests passed");
    }
}
