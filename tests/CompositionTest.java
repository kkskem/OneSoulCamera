package com.lingying.heying;

import java.util.HashSet;

public final class CompositionTest {
    public static void main(String[] args) {
        HashSet<String> keys=new HashSet<>();
        assert !Composition.key("b:n04.png",false,0).equals("frame_v_0_b:n04.png");
        assert Composition.key("b:n03.png",true,1).equals("frame_h_1_b:n03.png");
        for(boolean h:new boolean[]{true,false})for(int a=0;a<2;a++)
            for(String id:new String[]{"b:live01.png","f:live01.png","f:live01.png_landscape","b:n04.png"})
                assert keys.add(Composition.key(id,h,a));
        for(float ratio:new float[]{.5625f,.75f,1.33f,1.78f,3.6f,.25f})
            for(int angle:new int[]{0,45,90,140}){
                float[] fit=Composition.fit(.03f,.98f,.6f,angle,2f,.75f,ratio);
                double c=Math.abs(Math.cos(Math.toRadians(angle))),s=Math.abs(Math.sin(Math.toRadians(angle)));
                assert fit[0]>=(c+s*2)*fit[2]/2-.0001;
                assert fit[1]<=1-(s+c*2)*fit[2]*ratio/2+.0001;
            }
        float[] next=Composition.fit(.47f,.42f,.5f,0,1.5f,.75f,4f/3);
        assert next[0]==.47f && next[1]==.42f && Math.abs(next[2]-.28125f)<.001;
        int[] large=Composition.decodedSize(12000,8000,5000,16000000);
        assert large[0]<=5000 && large[0]*large[1]<=16000000;
        assert Math.abs((double)large[0]/large[1]-1.5)<.001;
        assert Composition.decodedSize(1234,810,1600,2000000)[0]==1234;
        System.out.println("Composition, orientations and decode limits OK");
    }
}
