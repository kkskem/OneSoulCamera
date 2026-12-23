package com.lingying.heying;

public final class PhotoViewportTest {
    private static void close(float actual,float expected,String name) {
        if(Math.abs(actual-expected)>.001f)throw new AssertionError(name+": "+actual+" != "+expected);
    }
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args) {
        PhotoViewport vp=new PhotoViewport(3072,4096);
        vp.resize(1000,800);
        close(vp.width(),600,"fit width");close(vp.height(),800,"fit height");
        close(vp.left(),200,"letterbox");close(vp.top(),0,"fit top");
        close(vp.photoX(500),.5f,"center x");close(vp.photoY(400),.5f,"center y");
        check(!vp.contains(199,400),"outside photo");
        vp.transform(450,350,450,350,3);
        close(vp.zoom(),3,"pinch zoom");
        close(vp.photoX(450),250f/600,"anchor x");
        close(vp.photoY(350),350f/800,"anchor y");
        float originalX=vp.photoX(450),originalY=vp.photoY(350);
        vp.transform(450,350,535,400,1);
        close(vp.photoX(535),originalX,"two finger move x");
        close(vp.photoY(400),originalY,"two finger move y");
        vp.pan(-200,150);
        close(vp.photoX(vp.screenX(.37f)),.37f,"inverse x");
        close(vp.photoY(vp.screenY(.76f)),.76f,"inverse y");
        vp.pan(100000,100000);
        close(vp.left(),0,"clamp left");close(vp.top(),0,"clamp top");
        vp.pan(-100000,-100000);
        close(vp.right(),1000,"clamp right");close(vp.bottom(),800,"clamp bottom");
        vp.transform(500,400,500,400,100);
        close(vp.zoom(),8,"max zoom");
        vp.resize(800,1000);
        check(vp.left()<=0&&vp.right()>=800&&vp.top()<=0&&vp.bottom()>=1000,"rotation clamps");
        vp.reset();
        close(vp.zoom(),1,"reset");
        close(vp.photoX(400),.5f,"reset x");
        close(vp.photoY(500),.5f,"reset y");
        vp.transform(400,500,400,500,.01f);
        close(vp.zoom(),1,"min zoom");
        System.out.println("PhotoViewport tests passed");
    }
}
