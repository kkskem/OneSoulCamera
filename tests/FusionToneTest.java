package com.lingying.heying;

public final class FusionToneTest {
    public static void main(String[] args){
        for(float gain : new float[]{.7f,.98f,1f,1.04f,1.15f,1.4f}){
            float[] a=new float[20];a[18]=1;
            for(int c=0;c<3;c++){
                FusionTone.channel(a,c,gain);
                float slope=a[c*6], bias=a[c*5+4];
                assert bias>=0 && slope>0 && slope*255+bias<=255.001f;
                if(gain<=1)assert slope==gain && bias==0;
                else {
                    assert slope*.5f*255+bias>127.5f;
                    assert Math.round(235*slope+bias)<Math.round(245*slope+bias);
                    assert 250*slope+bias<255;
                }
            }
            assert a[18]==1 && a[19]==0;
        }
        System.out.println("FusionTone tests passed");
    }
}
