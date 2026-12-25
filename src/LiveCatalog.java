package com.lingying.heying;

import java.util.HashMap;

final class LiveCatalog {
    static final class Entry {
        final String member,title,icon,scene;
        final int rank;
        Entry(String member,String title,String icon,String scene,int rank){
            this.member=member; this.title=title; this.icon=icon; this.scene=scene; this.rank=rank;
        }
    }
    private static final HashMap<String,Entry> entries=new HashMap<>();
    static {
        entries.put("live01.png",new Entry("乃琳","举杯相邀","nailin","美食",3));
        entries.put("live02.png",new Entry("乃琳","紫藤花舞","nailin","旅游",6));
        entries.put("live03.png",new Entry("乃琳","青瓷回眸","nailin","旅游",9));
        entries.put("live04.png",new Entry("乃琳","悄悄话","nailin","日常",12));
        entries.put("live05.png",new Entry("乃琳","贴贴","nailin","日常",15));
        entries.put("live06.png",new Entry("嘉然","分你一口","diana","美食",1));
        entries.put("live07.png",new Entry("嘉然","今日推荐","diana","美食",4));
        entries.put("live08.png",new Entry("嘉然","抬手望远","diana","旅游",7));
        entries.put("live09.png",new Entry("嘉然","樱花漫步","diana","旅游",10));
        entries.put("live10.png",new Entry("嘉然","听歌","diana","日常",13));
        entries.put("live11.png",new Entry("嘉然","牵手","diana","日常",16));
        entries.put("live12.png",new Entry("贝拉","糖果汽水","bella","美食",2));
        entries.put("live13.png",new Entry("贝拉","等开饭","bella","美食",5));
        entries.put("live14.png",new Entry("贝拉","一起比耶","bella","旅游",8));
        entries.put("live15.png",new Entry("贝拉","海边留念","bella","旅游",11));
        entries.put("live16.png",new Entry("贝拉","星星抱枕","bella","日常",14));
        entries.put("live17.png",new Entry("贝拉","俏皮托腮","bella","日常",17));
        entries.put("table01.png",new Entry("嘉然","开心饭搭子","diana","同桌",18));
        entries.put("table02.png",new Entry("乃琳","掩嘴偷笑","nailin","同桌",19));
        entries.put("table03.png",new Entry("贝拉","开饭啦","bella","同桌",20));
        entries.put("table04.png",new Entry("嘉然","乖巧等餐","diana","同桌",21));
        entries.put("table05.png",new Entry("乃琳","猫爪招呼","nailin","同桌",22));
        entries.put("table06.png",new Entry("贝拉","暖冬小聚","bella","同桌",23));
        entries.put("full01.png",new Entry("贝拉","兔耳合影","bella","旅游",24));
        entries.put("full02.png",new Entry("贝拉","双手许愿","bella","日常",25));
        entries.put("full03.png",new Entry("贝拉","开心欢呼","bella","日常",26));
        entries.put("full04.png",new Entry("贝拉","酷酷站姿","bella","旅游",27));
        entries.put("xinyi01.png",new Entry("心宜","笑眼比耶","xinyi","日常",28));
        entries.put("full06.png",new Entry("思诺","头顶比心","sinuo","旅游",29));
        entries.put("xinyi02.png",new Entry("心宜","双手捧脸","xinyi","同桌",30));
        entries.put("sinuo02.png",new Entry("思诺","侧身飞吻","sinuo","日常",31));
        entries.put("xinyi03.png",new Entry("心宜","眨眼猫爪","xinyi","美食",32));
        entries.put("sinuo03.png",new Entry("思诺","伸手自拍","sinuo","旅游",33));
        entries.put("xinyi04.png",new Entry("心宜","侧身招呼","xinyi","旅游",34));
        entries.put("sinuo04.png",new Entry("思诺","托腮眨眼","sinuo","同桌",35));
        entries.put("xinyi05.png",new Entry("心宜","双手问好","xinyi","日常",36));
        entries.put("sinuo05.png",new Entry("思诺","单眼比耶","sinuo","旅游",37));
        entries.put("xinyi06.png",new Entry("心宜","伸手相邀","xinyi","日常",38));
        entries.put("sinuo06.png",new Entry("思诺","小海螺比心","sinuo","日常",39));
        entries.put("full05.png",new Entry("心宜","交叉站姿","xinyi","旅游",40));
        entries.put("sinuo07.png",new Entry("思诺","举起猫爪","sinuo","日常",41));
        entries.put("full07.png",new Entry("心宜和思诺","并肩抬腿","group","旅游",42));
    }
    static boolean matchesMember(String label,String member) {
        return label.equals(member) || ("心宜和思诺".equals(member)
                && ("心宜".equals(label) || "思诺".equals(label)));
    }
    static boolean fullLength(String id){
        return "b:live02.png".equals(id)||"b:live08.png".equals(id)||"b:live09.png".equals(id)
                ||(id!=null && id.startsWith("b:full") && lookup(id.substring(2))!=null);
    }
    static boolean atTable(String id){
        return id!=null && id.startsWith("b:") && "同桌".equals(scene(id.substring(2)));
    }
    static boolean matchesScene(String label,String scene) {
        return label.equals(scene) || ("美食".equals(label) && "同桌".equals(scene));
    }
    static String upgrade(String id){
        if("b:bella.png".equals(id))return "b:live13.png";
        if("b:diana.png".equals(id))return "b:live06.png";
        return id;
    }
    static Entry lookup(String file){return entries.get(file);}
    static int order(String file){
        Entry entry=lookup(file);
        return entry==null?("nailin.png".equals(file)?0:100):entry.rank;
    }
    static String scene(String file){
        Entry entry=lookup(file);
        return entry==null?"美食":entry.scene;
    }
}
