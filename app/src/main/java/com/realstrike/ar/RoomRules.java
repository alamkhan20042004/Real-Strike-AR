package com.realstrike.ar;

import java.util.LinkedHashMap;
import java.util.Map;

/** Authoritative match state. All calls are serialized by the LAN room server. */
final class RoomRules {
    static final int MAX_PLAYERS = 12, MAX_HP = 100, DAMAGE = 25, MAGAZINE = 12;
    static final long FIRE_INTERVAL_MS = 450, RELOAD_MS = 1450;
    static final String LOBBY = "LOBBY", PLAY = "PLAY", END = "END";
    final Map<Integer, Player> players = new LinkedHashMap<>();
    String phase = LOBBY;
    long eventNumber;
    String event = "ROOM";
    int actor, target;

    static final class Player {
        final int id;
        final String name;
        final boolean host;
        int hp = MAX_HP, ammo = MAGAZINE, points;
        long lastShot = Long.MIN_VALUE, reloadUntil = 0;
        Player(int id, String name, boolean host) { this.id=id; this.name=name; this.host=host; }
        void reset() { hp=MAX_HP; ammo=MAGAZINE; points=0; lastShot=Long.MIN_VALUE; reloadUntil=0; }
    }
    Player add(String name, boolean host) {
        if (!LOBBY.equals(phase) || players.size() >= MAX_PLAYERS) return null;
        for (int id=1; id<=MAX_PLAYERS; id++) if (!players.containsKey(id)) {
            Player p = new Player(id, name, host);
            players.put(id, p); mark("JOIN", id, 0); return p;
        }
        return null;
    }
    boolean start(Player p) {
        if (p == null || !p.host || !LOBBY.equals(phase) || players.size() < 2) return false;
        for (Player v : players.values()) v.reset();
        phase = PLAY; mark("START", p.id, 0); return true;
    }
    boolean fire(Player p, int targetId, long now) {
        if (p == null || !PLAY.equals(phase) || p.hp <= 0 || p.ammo <= 0 || now < p.reloadUntil ||
            (p.lastShot != Long.MIN_VALUE && now-p.lastShot < FIRE_INTERVAL_MS)) return false;
        p.lastShot = now; p.ammo--;
        Player t = players.get(targetId);
        if (t == null || t == p || t.hp <= 0) { mark("MISS",p.id,0); return true; }
        t.hp = Math.max(0,t.hp-DAMAGE);
        if (t.hp==0) p.points++;
        mark(t.hp==0 ? "OUT":"HIT", p.id,t.id);
        checkEnd();
        return true;
    }
    boolean reload(Player p, long now) {
        if (p==null || !PLAY.equals(phase) || p.hp<=0 || p.ammo==MAGAZINE || now<p.reloadUntil) return false;
        p.ammo=MAGAZINE; p.reloadUntil=now+RELOAD_MS;
        mark("RELOAD",p.id,0); return true;
    }
    boolean reset(Player p) {
        if (p==null || !p.host || !END.equals(phase)) return false;
        for (Player v:players.values()) v.reset();
        phase=LOBBY; mark("RESET",p.id,0); return true;
    }
    void remove(Player p) {
        if (p==null || players.remove(p.id)==null) return;
        mark("LEFT",p.id,0); checkEnd();
    }
    int alive() {
        int n=0; for (Player p:players.values()) if (p.hp>0) n++; return n;
    }
    private void checkEnd() { if (PLAY.equals(phase) && alive()<=1) phase=END; }
    private void mark(String e,int a,int t) { event=e; actor=a; target=t; eventNumber++; }
    String state(long now) {
        StringBuilder s = new StringBuilder("STATE|").append(phase).append('|').append(eventNumber)
            .append('|').append(event).append('|').append(actor).append('|').append(target);
        for (Player p:players.values())
            s.append('|').append(p.id).append(',').append(p.name).append(',').append(p.hp).append(',')
                .append(p.ammo).append(',').append(p.points).append(',').append(p.host?1:0).append(',')
                .append(Math.max(0,p.reloadUntil-now));
        return s.toString();
    }
}
