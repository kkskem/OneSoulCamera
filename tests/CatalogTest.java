package com.lingying.heying;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;

public final class CatalogTest {
    public static void main(String[] args) {
        HashMap<String,Integer> counts=new HashMap<>();
        HashSet<Integer> ranks=new HashSet<>();
        for(int i=0;i<=17;i++){
            String file=i==0?"nailin.png":String.format(Locale.ROOT,"live%02d.png",i);
            LiveCatalog.Entry x=LiveCatalog.lookup(file);
            assert x!=null||i==0;
            String member=i==0?"乃琳":x.member;
            counts.merge(member+LiveCatalog.scene(file),1,Integer::sum);
            assert ranks.add(LiveCatalog.order(file));
        }
        for(String m:new String[]{"乃琳","嘉然","贝拉"})
            for(String s:new String[]{"美食","旅游","日常"})assert counts.get(m+s)==2;
        for(int i=1;i<=6;i++){
            String file="table0"+i+".png";
            assert LiveCatalog.atTable("b:"+file);
            assert !LiveCatalog.atTable("f:"+file);
            assert LiveCatalog.matchesScene("美食",LiveCatalog.scene(file));
            assert !LiveCatalog.matchesScene("旅游",LiveCatalog.scene(file));
            assert ranks.add(LiveCatalog.order(file));
            counts.merge(LiveCatalog.lookup(file).member+"同桌",1,Integer::sum);
            for(float ratio:new float[]{.5625f,.75f,4f/3f,16f/9f})
                for(float aspect:new float[]{.8f,1.2f,1.6f}){
                    float[] t=PoseFit.table("b:"+file,ratio,aspect,1f);
                    float half=t[0]*ratio*aspect/2;
                    assert t[0]<=1 && t[0]>0 && t[1]>=half-.001f && t[1]+half<=.621f;
                }
        }
        for(String m:new String[]{"乃琳","嘉然","贝拉"})assert counts.get(m+"同桌")==2;
        for(int n=1;n<=4;n++){
            String f="full0"+n+".png";
            LiveCatalog.Entry extra=LiveCatalog.lookup(f);
            assert "贝拉".equals(extra.member) && ranks.add(extra.rank);
            assert LiveCatalog.fullLength("b:"+f)&&!LiveCatalog.fullLength("f:"+f);
            assert !LiveCatalog.atTable("b:"+f);
            assert LiveCatalog.matchesScene(n==1||n==4?"旅游":"日常",extra.scene);
        }
        int xinyi=0,sinuo=0;
        for(String file:new String[]{"xinyi01.png","xinyi02.png","xinyi03.png","xinyi04.png",
                "xinyi05.png","xinyi06.png","full05.png","full06.png","sinuo02.png","sinuo03.png",
                "sinuo04.png","sinuo05.png","sinuo06.png","sinuo07.png","full07.png"}){
            LiveCatalog.Entry e=LiveCatalog.lookup(file);
            assert e!=null && ranks.add(e.rank);
            boolean x=LiveCatalog.matchesMember("心宜",e.member);
            boolean s=LiveCatalog.matchesMember("思诺",e.member);
            assert x || s;
            assert (x && s)==file.equals("full07.png");
            assert !LiveCatalog.matchesMember("乃琳",e.member);
            assert !LiveCatalog.matchesMember("自定义",e.member);
            if(x)xinyi++;
            if(s)sinuo++;
            assert LiveCatalog.fullLength("b:"+file)==file.startsWith("full");
            assert !LiveCatalog.fullLength("f:"+file);
            boolean table=file.equals("xinyi02.png")||file.equals("sinuo04.png");
            assert LiveCatalog.atTable("b:"+file)==table;
            if(table)assert LiveCatalog.matchesScene("美食",e.scene);
        }
        assert xinyi==8 && sinuo==8 && ranks.size()==43;
        int[] additional={0,0,0};
        String[] members={"乃琳","嘉然","贝拉"};
        String[][] scenes={{"旅游","美食","日常","日常","旅游","日常"},
                           {"旅游","日常","旅游","美食","旅游","美食"},
                           {"日常","旅游","旅游","旅游","日常","日常"},
                           {"日常","旅游","日常","旅游"}};
        for(int i=0;i<scenes.length;i++)for(int j=0;j<scenes[i].length;j++){
            String file="njbg".charAt(i)+"0"+(j+1)+".png";
            String id="b:"+file;
            LiveCatalog.Entry e=LiveCatalog.lookup(file);
            assert e!=null && ranks.add(e.rank) && e.rank==LiveCatalog.order(file);
            assert LiveCatalog.scene(file).equals(scenes[i][j]);
            assert LiveCatalog.group(id)==(i==3);
            assert !LiveCatalog.matchesMember("心宜",e.member)&&!LiveCatalog.matchesMember("思诺",e.member);
            for(int k=0;k<members.length;k++){
                boolean matched=LiveCatalog.matchesMember(members[k],e.member);
                int memberIndex=file.equals("b06.png")?0:i;
                assert matched==(memberIndex==k || i==3&&!(j==2&&k==1));
                if(matched)additional[k]++;
            }
            boolean standing=file.equals("j01.png")||file.equals("j05.png")||file.equals("b05.png");
            assert LiveCatalog.grounded(id)==standing;
            assert LiveCatalog.fullLength(id)==(standing||file.equals("g04.png"));
            assert !LiveCatalog.fullLength("f:"+file)&&!LiveCatalog.group("f:"+file);
            for(float ratio:new float[]{.5625f,.75f,4f/3f,16f/9f}){
                float aspect=standing?2.6f:i==3?.68f:1.3f;
                float width=LiveCatalog.initialWidth(id,ratio,aspect);
                assert width>0&&width<=1&&width*ratio*aspect<=1.0001f;
            }
        }
        assert additional[0]==11&&additional[1]==9&&additional[2]==9;
        LiveCatalog.Entry purple=LiveCatalog.lookup("b06.png");
        assert "紫裙猫耳".equals(purple.title) && "nailin".equals(purple.icon);
        assert LiveCatalog.matchesMember("乃琳",purple.member);
        assert !LiveCatalog.matchesMember("贝拉",purple.member);
        assert LiveCatalog.matchesScene("日常",purple.scene);
        assert "b:b06.png".equals(LiveCatalog.upgrade("b:b06.png"));
        assert ranks.size()==65;
        for(int rank=0;rank<65;rank++)assert ranks.contains(rank);
        assert LiveCatalog.initialWidth("b:g02.png",.75f,.64f)==.94f;
        assert LiveCatalog.lookup("n04.png").title.equals("蝶影问好");
        assert LiveCatalog.initialWidth("b:n04.png",.75f,1.5f)<=.72f;
        assert LiveCatalog.initialWidth("b:n04.png",1.78f,1.5f)*1.78f*1.5f<=.851f;
        assert LiveCatalog.initialWidth("b:b04.png",1f,1f)<.7f;
        assert LiveCatalog.group("b:full07.png")&&LiveCatalog.grounded("b:full07.png");
        assert !LiveCatalog.grounded("b:full03.png")&&!LiveCatalog.grounded(null);
        assert LiveCatalog.matchesMember("自定义","自定义");
        assert !LiveCatalog.fullLength(null)&&!LiveCatalog.fullLength("b:full99.png");
        assert LiveCatalog.fullLength("b:live08.png")&&!LiveCatalog.fullLength("b:live15.png");
        assert LiveCatalog.lookup("live17.png").title.equals("俏皮托腮");
        assert LiveCatalog.upgrade("b:diana.png").equals("b:live06.png");
        assert LiveCatalog.upgrade("b:bella.png").equals("b:live13.png");
        assert LiveCatalog.upgrade("f:bella.png").equals("f:bella.png");
        assert LiveCatalog.upgrade(null)==null;
        assert PoseFit.width(.5f,800,400,400,800)==.25f;
        assert PoseFit.width(.25f,400,800,800,400)==.5f;
        assert PoseFit.width(.5f,0,400,400,800)==.5f;
        System.out.println("Catalog and replacement OK");
    }
}
