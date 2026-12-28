package com.lingying.heying;

public final class LayerTransformTest {
    private static void close(float v,float expected,String name){
        if(Math.abs(v-expected)>.001f)throw new AssertionError(name+": "+v+" != "+expected);
    }
    public static void main(String[] args){
        close(LayerTransform.perspectiveRatio(.5f,.52f),1,"small variations ignored");
        close(LayerTransform.perspectiveRatio(.5f,Float.NaN),1,"hidden feet");
        close(LayerTransform.perspectiveRatio(.9f,.1f),.68f,"far size limit");
        close(LayerTransform.perspectiveRatio(.1f,.9f),1.32f,"near size limit");
        LayerTransform.Pinch gesture=LayerTransform.pinch(90,150,.4f,170,50,100,150,100,
                120,40,120,240,.05f,3);
        close(gesture.width,.8f,"pinch zoom");close(gesture.angle,-100,"pinch rotation wraps");
        close(gesture.x,20,"pinch x");close(gesture.y,120,"pinch y");
        gesture=LayerTransform.pinch(90,150,.4f,0,50,100,150,100,60,90,160,90,.05f,3);
        close(gesture.x,100,"two finger pan x");close(gesture.y,140,"two finger pan y");
        gesture=LayerTransform.pinch(100,110,2,0,50,100,150,100,0,100,200,100,.05f,3);
        close(gesture.width,3,"pinch limit");close(gesture.y,115,"pivot at clamped scale");
        gesture=LayerTransform.pinch(100,110,.4f,0,2,3,2,3,0,100,200,100,.05f,3);
        close(gesture.width,.4f,"invalid span ignored");
        LayerTransform.Value same=LayerTransform.dragHandle(.5f,20,100,100,150,150,150,150,.05f,3);
        close(same.width,.5f,"no scale jump");close(same.angle,20,"no angle jump");
        LayerTransform.Value outward=LayerTransform.dragHandle(.5f,20,100,100,150,150,200,200,.05f,3);
        close(outward.width,1,"radial scaling");close(outward.angle,20,"radial angle stable");
        LayerTransform.Value arc=LayerTransform.dragHandle(.5f,20,100,100,150,150,50,150,.05f,3);
        close(arc.width,.5f,"arc width stable");close(arc.angle,110,"arc rotates");
        LayerTransform.Value inward=LayerTransform.dragHandle(.5f,20,100,100,150,150,100,100,.05f,3);
        close(inward.width,.05f,"minimum width");close(inward.angle,20,"near pivot stable");
        LayerTransform.Value max=LayerTransform.dragHandle(.5f,170,100,100,150,150,1000,1000,.05f,3);
        close(max.width,3,"maximum width");
        close(LayerTransform.normalAngle(190),-170,"angle wraps");
        float[] scale=new float[2],remove=new float[2];
        LayerTransform.handles(320,480,1,160,240,55,82,0,scale,remove);
        close(remove[0],105,"top left x");close(remove[1],158,"top left y");
        close(scale[0],215,"lower right x");close(scale[1],322,"lower right y");
        LayerTransform.handles(320,480,1,160,240,55,82,90,scale,remove);
        close(remove[0],242,"rotation x");close(remove[1],185,"rotation y");
        for(int x=0;x<=320;x+=16)for(int y=0;y<=480;y+=16)
            for(int a=-180;a<=180;a+=15)for(int w:new int[]{5,50,400}){
                LayerTransform.handles(320,480,1,x,y,w,w*1.5f,a,scale,remove);
                for(float[] p:new float[][]{scale,remove}){
                    if(p[0]<18||p[1]<18||p[0]>302||p[1]>462)throw new AssertionError("clipped");
                    if(Math.hypot(p[0]-x,p[1]-y)<26.99)throw new AssertionError("pivot collision");
                }
                if(Math.hypot(scale[0]-remove[0],scale[1]-remove[1])<45.99)
                    throw new AssertionError("controls overlap at "+x+","+y+" angle "+a+" halfWidth "+w+" scale "+scale[0]+","+scale[1]+" remove "+remove[0]+","+remove[1]);
            }
        System.out.println("LayerTransform tests passed");
    }
}

