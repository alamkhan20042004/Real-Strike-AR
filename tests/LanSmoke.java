package com.realstrike.ar;
import java.util.*;
import java.util.concurrent.*;

public class LanSmoke {
    static final class TestPeer implements RoomConnection.Listener, AutoCloseable {
        final BlockingQueue<String> messages=new LinkedBlockingQueue<>();
        final RoomConnection.Client client=new RoomConnection.Client(this);
        int id;
        public void onMessage(String m){messages.add(m);}
        public void onClosed(String e){messages.add("CLOSED|"+e);}
        RoomConnection.Snapshot until(String phase,int count,int target,int hp) throws Exception {
            long end=System.currentTimeMillis()+7000;
            while(System.currentTimeMillis()<end){
                String m=messages.poll(Math.max(1,end-System.currentTimeMillis()),TimeUnit.MILLISECONDS);
                if(m==null)break;
                if(m.startsWith("WELCOME|"))id=Integer.parseInt(m.substring(8));
                if(m.startsWith("CLOSED|"))throw new AssertionError(m);
                if(m.startsWith("STATE|")){
                    RoomConnection.Snapshot s=RoomConnection.Snapshot.parse(m);
                    if(s.phase.equals(phase)&&s.players.size()==count&&
                        (target==0||(s.players.containsKey(target)&&s.players.get(target).hp==hp)))return s;
                }
            }
            throw new AssertionError("Missing expected state "+phase+" count="+count+" target="+target+" hp="+hp);
        }
        public void close(){client.close();}
    }
    public static void main(String[] args)throws Exception {
        RoomConnection.Server server=new RoomConnection.Server();
        List<TestPeer> peers=new ArrayList<>();
        try {
            server.start();
            TestPeer host=new TestPeer();peers.add(host);
            host.client.connect("127.0.0.1",server.pin,"Host",server.hostKey);
            host.until(RoomRules.LOBBY,1,0,0);
            TestPeer guest=new TestPeer();peers.add(guest);
            guest.client.connect("127.0.0.1",server.pin,"Guest","");
            host.until(RoomRules.LOBBY,2,0,0);
            guest.until(RoomRules.LOBBY,2,0,0);
            if(host.id!=1||guest.id!=2)throw new AssertionError("wrong IDs");
            host.client.send("START");
            host.until(RoomRules.PLAY,2,0,0);guest.until(RoomRules.PLAY,2,0,0);
            for(int hit=1;hit<=4;hit++){
                host.client.send("FIRE|2");
                String phase=hit==4?RoomRules.END:RoomRules.PLAY;
                host.until(phase,2,2,100-hit*25);
                guest.until(phase,2,2,100-hit*25);
                Thread.sleep(475);
            }
            host.client.send("RESET");
            host.until(RoomRules.LOBBY,2,2,100);
            guest.until(RoomRules.LOBBY,2,2,100);
            for(int i=3;i<=12;i++){
                TestPeer p=new TestPeer();peers.add(p);
                p.client.connect("127.0.0.1",server.pin,"Player"+i,"");
                p.until(RoomRules.LOBBY,i,0,0);
                host.until(RoomRules.LOBBY,i,0,0);
            }
            System.out.println("PASS: socket connection, 2-player game, four hits/health sync, elimination, reset, and 12-player lobby on JVM loopback.");
        } finally {for(TestPeer p:peers)p.close();server.close();}
    }
}
