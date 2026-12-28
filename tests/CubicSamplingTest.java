package com.lingying.heying;

public final class CubicSamplingTest {
    private static int gray(int y){return 0xff000000 | y*0x010101;}

    private static void detailTests(){
        assert !CubicSampling.enhanceDetail("b:live03.png",600,899);
        assert CubicSampling.enhanceDetail("b:live03.png",600,900);
        assert CubicSampling.enhanceDetail("b:nailin.png",600,1400);
        assert CubicSampling.enhanceDetail("b:full07.png",600,1400);
        for (String id:new String[]{"b:n01.png","b:j06.png","b:b03.png","b:g04.png",
                "b:q0_bella.png","u:full01.png","b:live18.png"}) {
            assert !CubicSampling.enhanceDetail(id,600,2400);
        }
        int[] edge={gray(12),gray(12),gray(56),gray(195),gray(240),gray(240)};
        int[] out=new int[6];
        CubicSampling.detailRow(edge,edge,edge,out);
        assert out[2]==gray(51) && out[3]==gray(200);
        assert out[0]==edge[0] && out[1]==edge[1] && out[4]==edge[4] && out[5]==edge[5];
        int[] baseline=new int[12], improved=new int[12];
        CubicSampling.expandRow(edge.clone(),baseline);
        CubicSampling.expandRow(out,improved);
        assert (improved[6]&255)-(improved[5]&255) > (baseline[6]&255)-(baseline[5]&255);
        for(int i=1;i<12;i++)assert (improved[i]&255)>=(improved[i-1]&255);

        // The same edge across rows should receive the same correction.
        int[] top={gray(12),gray(12),gray(12)};
        int[] mid={gray(56),gray(56),gray(56)};
        int[] bot={gray(195),gray(195),gray(195)};
        CubicSampling.detailRow(top,mid,bot,out);
        assert out[1]==gray(51);
        top[0]=0xfe000000;
        CubicSampling.detailRow(top,mid,bot,out);
        assert out[1]==mid[1]; // Even a diagonal, partially transparent neighbour protects this pixel.
        top[0]=top[1]; mid[1]=0x80fefeff;
        CubicSampling.detailRow(top,mid,bot,out);
        assert out[1]==mid[1];

        // Subtle skin gradients, a hard edge, and linear gradients are unaffected.
        for(int[] row:new int[][]{{0xffffeee2,0xfffcebdd,0xffefded3},
                {gray(0),gray(0),gray(255)}, {gray(32),gray(128),gray(224)}}) {
            CubicSampling.detailRow(row,row,row,out);
            assert out[1]==row[1];
        }
        int[] colored={0xff050a10,0xff063040,0xffeaeaea};
        CubicSampling.detailRow(colored,colored,colored,out);
        assert out[1]==0xff052f3f; // Red has only one level of room. All channels move together.
    }

    public static void main(String[] args) {
        int[] out=new int[6];
        CubicSampling.expandRow(new int[]{0x00ffffff,0xffff0000,0x00000000},out);
        assert out[0]==0 && out[5]==0;
        for(int n=1;n<5;n++)assert (CubicSampling.straight(out[n])&0xffffff)==0xff0000;
        assert out[1]==out[4] && out[2]==out[3];
        assert (out[1]>>>24)<(out[2]>>>24);
        int flat=0xffecbc12;
        CubicSampling.expandRow(new int[]{flat,flat,flat},out);
        for(int p:out)assert p==flat;
        assert CubicSampling.channel(0,100,200,255)==126;
        assert CubicSampling.channel(255,0,0,0)==0;
        detailTests();
        System.out.println("Export sampling, selective detail and transparent edges OK");
    }
}
