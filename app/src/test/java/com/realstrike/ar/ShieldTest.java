package com.realstrike.ar;
import org.junit.Test;

public class ShieldTest {
    static void check(boolean ok){if(!ok)throw new AssertionError("Shield test failed");}
    @Test public void colorsAndHits(){
        int[] colors={0xff0000,0xff8000,0xffe900,0x00cc00,0x00ffff,0x0044ff,0x8b00ff,0xff0099};
        for(int i=0;i<colors.length;i++) check(Jersey.classify(colors[i])==i);
        check(Jersey.classify(0xffffff)==-1 && Jersey.classify(0x121212)==-1);
        check(Jersey.winner(new int[]{50,50},100)==-1);
        check(Jersey.winner(new int[]{18,75},100)==1);
        check(!Jersey.stable(2,60,1)&&!Jersey.stable(3,420,1)&&!Jersey.stable(4,120,2)&&Jersey.stable(3,140,1));
        RoomRules r=new RoomRules();
        RoomRules.Player a=r.add(Jersey.encode(0,"Ali"),true);
        RoomRules.Player b=r.add(Jersey.encode(5,"Omar"),false);
        RoomRules.Player c=r.add(Jersey.encode(3,"Imran"),false);
        check(r.start(a));
        RoomConnection.Snapshot snap=RoomConnection.Snapshot.parse(r.state(0));
        check(Jersey.match(snap,a.id,0,1)==0 && Jersey.match(snap,a.id,5,2)==0);
        int selected=Jersey.match(snap,a.id,5,1);
        check(selected==b.id && r.fire(a,selected,500));
        check(a.hp==100&&b.hp==75&&c.hp==100);
        for(int i=2;i<=4;i++)check(r.fire(a,b.id,500L*i));
        check(Jersey.match(RoomConnection.Snapshot.parse(r.state(2200)),a.id,5,1)==0);
        check(Jersey.match(snap,a.id,7,1)==0);
    }
    public static void main(String[] args){new ShieldTest().colorsAndHits(); System.out.println("Shield tests passed");}
}
