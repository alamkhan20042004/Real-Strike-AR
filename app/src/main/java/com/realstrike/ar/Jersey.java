package com.realstrike.ar;
import java.util.*;

final class Jersey {
    static final String[] names={"Red","Orange","Yellow","Green","Cyan","Blue","Purple","Pink"};
    static final int[] hues={0,30,57,121,181,225,275,326};
    static final int[] colors={0xffff4848,0xffff932f,0xffffdf30,0xff36df66,0xff2edce2,0xff5393ff,0xffc379ff,0xffff64af};
    static String encode(int n,String name){return "V2"+n+"_"+name;}
    static int index(String s){
        if(s==null||s.length()<5||!s.startsWith("V2")||s.charAt(3)!='_')return -1;
        int c=s.charAt(2)-'0'; return c>=0&&c<names.length?c:-1;
    }
    static String label(String s){return index(s)<0?s:s.substring(4);}
    static boolean ready(RoomConnection.Snapshot s){
        if(s==null||s.players.size()<2)return false;
        Set<Integer> worn=new HashSet<>();
        for(RoomConnection.Entry p:s.players.values()){
            int c=index(p.name);if(c<0||!worn.add(c))return false;
        }
        return true;
    }
    static int classify(int rgb){
        int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
        int hi=Math.max(r,Math.max(g,b)),lo=Math.min(r,Math.min(g,b)),d=hi-lo;
        if(hi<55||d<35||d*100<hi*41)return -1;
        double h=60*(hi==r?(g-b)/(double)d:hi==g?2+(b-r)/(double)d:4+(r-g)/(double)d);
        if(h<0)h+=360;
        int which=-1;double min=361,second=361;
        for(int i=0;i<hues.length;i++){
            double dist=Math.abs(h-hues[i]);dist=Math.min(dist,360-dist);
            if(dist<min){second=min;min=dist;which=i;}else second=Math.min(second,dist);
        }
        return min<=32 && second-min>=5 ? which:-1;
    }
    static int winner(int[] counts,int total){
        if(total<20)return -1;
        for(int i=0;i<counts.length;i++)if(counts[i]*100>=total*54)return i;
        return -1;
    }
    static int match(RoomConnection.Snapshot s,int me,int color,int seen){
        if(color<0||seen!=1||s==null||!RoomRules.PLAY.equals(s.phase)||!ready(s))return 0;
        RoomConnection.Entry local=s.players.get(me);
        if(local==null||local.hp<=0)return 0;
        for(RoomConnection.Entry p:s.players.values())
            if(p.id!=me&&p.hp>0&&index(p.name)==color)return p.id;
        return 0;
    }
    static boolean stable(int streak,long age,int overlaps){
        return streak>=3&&age>=0&&age<=350&&overlaps==1;
    }
}
