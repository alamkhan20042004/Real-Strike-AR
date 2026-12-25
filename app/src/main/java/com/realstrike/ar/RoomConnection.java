package com.realstrike.ar;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

final class RoomConnection {
    static final int PORT=43822;
    static long now() { return System.nanoTime()/1_000_000L; }
    static String cleanName(String name) {
        String safe=name==null?"":name.replaceAll("[^A-Za-z0-9 _-]","").trim();
        return safe.isEmpty()?"Player":safe.substring(0,Math.min(18,safe.length()));
    }
    static String localAddress() {
        try {
            String fallback="";
            for (NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a:Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    if (n.getName().startsWith("wlan") || n.getName().startsWith("ap")) return a.getHostAddress();
                    fallback=a.getHostAddress();
                }
            }
            return fallback.isEmpty()?"Not connected to Wi-Fi":fallback;
        } catch(Exception e) { return "IP unavailable"; }
    }
    static final class Server implements Closeable {
        final String pin=String.format(Locale.US,"%06d",new SecureRandom().nextInt(1_000_000));
        final String hostKey=UUID.randomUUID().toString();
        final RoomRules rules=new RoomRules();
        final Map<Peer,RoomRules.Player> peers=new LinkedHashMap<>();
        final Set<Socket> sockets=Collections.synchronizedSet(new HashSet<>());
        final ExecutorService threads=Executors.newCachedThreadPool();
        volatile boolean closed;
        ServerSocket listener;
        void start() throws IOException {
            listener=new ServerSocket();
            listener.setReuseAddress(true); listener.bind(new InetSocketAddress(PORT));
            threads.execute(()->{
                while(!closed) {
                    try {
                        Socket s=listener.accept();
                        if(sockets.size()>=16) { s.close(); continue; }
                        sockets.add(s);
                        threads.execute(()->handle(s));
                    } catch(IOException | RejectedExecutionException e) { if(!closed) close(); break; }
                }
            });
        }
        void handle(Socket socket) {
            Peer peer=null;
            try {
                socket.setTcpNoDelay(true); socket.setSoTimeout(16000);
                DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                peer=new Peer(socket);
                String[] join=in.readUTF().split("\\|",-1);
                if(join.length!=4 || !"JOIN".equals(join[0]) || !pin.equals(join[1])) { peer.send("ERROR|Incorrect room code"); return; }
                synchronized(this) {
                    boolean host=hostKey.equals(join[3]) && rules.players.isEmpty();
                    if (rules.players.isEmpty() && !host) { peer.send("ERROR|Host is not ready"); return; }
                    String name=cleanName(join[2]);
                    if(!rules.players.isEmpty() && rules.players.get(1)!=null &&
                        rules.players.get(1).name.matches("V2[0-7]_.+")){
                        if(!name.matches("V2[0-7]_.+")) {peer.send("ERROR|Use Shield v0.2 on both phones");return;}
                        for(RoomRules.Player member:rules.players.values())
                            if(member.name.charAt(2)==name.charAt(2)){peer.send("ERROR|Shirt already taken. Choose another color.");return;}
                    }
                    RoomRules.Player p=rules.add(name,host);
                    if(p==null) { peer.send("ERROR|Room is full or match already started"); return; }
                    peers.put(peer,p); peer.send("WELCOME|"+p.id); broadcast();
                }
                while(!closed) {
                    String message=in.readUTF();
                    if(message.length()>80) break;
                    if("LEAVE".equals(message)) break;
                    synchronized(this) {
                        RoomRules.Player p=peers.get(peer);
                        if(p==null) break;
                        boolean changed=false;
                        if(message.equals("PING")) { peer.send("PONG"); continue; }
                        if(message.equals("START")) changed=rules.start(p);
                        else if(message.equals("RESET")) changed=rules.reset(p);
                        else if(message.equals("RELOAD")) changed=rules.reload(p,now());
                        else if(message.startsWith("FIRE|")) {
                            try { changed=rules.fire(p,Integer.parseInt(message.substring(5)),now()); } catch(NumberFormatException ignored) {}
                        }
                        if(changed) broadcast();
                        else peer.send(rules.state(now()));
                    }
                }
            } catch(IOException ignored) {
            } finally {
                synchronized(this) {
                    RoomRules.Player p=peer==null?null:peers.remove(peer);
                    if(p!=null) {
                        rules.remove(p);
                        if(p.host) close(); else if(!closed) broadcast();
                    }
                }
                sockets.remove(socket);
                try {socket.close();} catch(IOException ignored) {}
            }
        }
        void broadcast() {
            String snapshot=rules.state(now());
            for(Peer p:new ArrayList<>(peers.keySet())) {
                try {p.send(snapshot);} catch(IOException e) {try {p.socket.close();} catch(IOException ignored) {}}
            }
        }
        public synchronized void close() {
            if(closed) return;
            closed=true;
            try { if(listener!=null) listener.close(); } catch(IOException ignored) {}
            synchronized(sockets) {
                for(Socket s:sockets) try {s.close();} catch(IOException ignored) {}
                sockets.clear();
            }
            threads.shutdownNow();
        }
    }
    private static final class Peer {
        final Socket socket;
        final DataOutputStream out;
        Peer(Socket s) throws IOException { socket=s; out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream())); }
        synchronized void send(String s) throws IOException { out.writeUTF(s); out.flush(); }
    }
    interface Listener {void onMessage(String message); void onClosed(String reason);}
    static final class Client implements Closeable {
        final Listener listener;
        final ExecutorService reader=Executors.newSingleThreadExecutor();
        final ScheduledExecutorService writer=Executors.newSingleThreadScheduledExecutor();
        volatile boolean closed;
        Socket socket;
        volatile DataOutputStream out;
        Client(Listener l) {listener=l;}
        void connect(String address,String pin,String name,String key) {
            reader.execute(()->{
                String reason="Room disconnected";
                try {
                    socket=new Socket();
                    socket.connect(new InetSocketAddress(address,PORT),5000);
                    if(closed) {socket.close(); return;}
                    socket.setTcpNoDelay(true); socket.setSoTimeout(16000);
                    out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                    DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                    sendNow("JOIN|"+pin+"|"+cleanName(name)+"|"+key);
                    writer.scheduleAtFixedRate(()->sendNow("PING"),4,4,TimeUnit.SECONDS);
                    while(!closed) {
                        String message=in.readUTF();
                        if(message.startsWith("ERROR|")) {reason=message.substring(6);break;}
                        if(!message.equals("PONG")) listener.onMessage(message);
                    }
                } catch(Exception e) { reason="Connection lost or unavailable. Check Wi-Fi and host IP."; }
                finally { boolean notify=!closed; close(); if(notify) listener.onClosed(reason); }
            });
        }
        synchronized void sendNow(String message) {
            if(closed || out==null) return;
            try {out.writeUTF(message);out.flush();} catch(IOException e) {
                // Unblock the read loop so it can report the connection failure.
                try { if(socket!=null) socket.close(); } catch(IOException ignored) {}
            }
        }
        void send(String message) {
            if(!closed) try {writer.execute(()->sendNow(message));} catch(RejectedExecutionException ignored){}
        }
        public synchronized void close() {
            if(closed) return;
            closed=true;
            try {if(socket!=null)socket.close();} catch(IOException ignored){}
            reader.shutdownNow();writer.shutdownNow();
        }
    }
    static final class Snapshot {
        String phase,event;
        long eventNumber;
        int actor,target;
        final Map<Integer,Entry> players=new LinkedHashMap<>();
        static Snapshot parse(String raw) {
            String[] s=raw.split("\\|",-1);
            if(s.length<6||!s[0].equals("STATE")) throw new IllegalArgumentException();
            Snapshot r=new Snapshot();
            r.phase=s[1];r.eventNumber=Long.parseLong(s[2]);r.event=s[3];
            r.actor=Integer.parseInt(s[4]);r.target=Integer.parseInt(s[5]);
            for(int i=6;i<s.length;i++) {
                String[] a=s[i].split(",",-1);
                if(a.length!=7)throw new IllegalArgumentException();
                Entry e=new Entry(Integer.parseInt(a[0]),a[1],Integer.parseInt(a[2]),Integer.parseInt(a[3]),
                    Integer.parseInt(a[4]),a[5].equals("1"),Long.parseLong(a[6]));
                r.players.put(e.id,e);
            }
            return r;
        }
        int alive() {int n=0;for(Entry e:players.values())if(e.hp>0)n++;return n;}
    }
    static final class Entry {
        final int id,hp,ammo,points;
        final String name;
        final boolean host;
        final long reloadMs;
        Entry(int id,String name,int hp,int ammo,int points,boolean host,long reloadMs) {
            this.id=id;this.name=name;this.hp=hp;this.ammo=ammo;this.points=points;this.host=host;this.reloadMs=reloadMs;
        }
    }
}
