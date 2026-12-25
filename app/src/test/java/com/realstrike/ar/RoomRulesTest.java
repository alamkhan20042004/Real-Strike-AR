package com.realstrike.ar;

import org.junit.Test;
import static org.junit.Assert.*;

public class RoomRulesTest {
    @Test public void twoPlayerRoundAndReset() {
        RoomRules r=new RoomRules();
        RoomRules.Player host=r.add("Host",true);
        assertFalse(r.start(host));
        RoomRules.Player guest=r.add("Guest",false);
        assertFalse(r.start(guest)); assertTrue(r.start(host));
        assertTrue(r.fire(host,guest.id,1000));
        assertEquals(75,guest.hp);
        assertFalse(r.fire(host,guest.id,1100));
        assertTrue(r.fire(host,guest.id,1500));
        assertTrue(r.fire(host,guest.id,2000));
        assertTrue(r.fire(host,guest.id,2500));
        assertEquals(0,guest.hp);
        assertEquals(1,host.points); assertEquals(RoomRules.END,r.phase);
        assertFalse(r.fire(guest,host.id,3000));
        assertFalse(r.reset(guest)); assertTrue(r.reset(host));
        assertEquals(100,guest.hp); assertEquals(RoomRules.LOBBY,r.phase);
    }
    @Test public void roomCapacityMissAndRecharge() {
        RoomRules r=new RoomRules();
        RoomRules.Player host=r.add("Host",true);
        for(int i=2;i<=12;i++)assertNotNull(r.add("P"+i,false));
        assertNull(r.add("Overflow",false));
        assertTrue(r.start(host));
        assertNull(r.add("Late",false));
        assertTrue(r.fire(host,host.id,1000));
        assertEquals(100,host.hp); assertEquals(11,host.ammo);
        assertTrue(r.reload(host,1200));
        assertFalse(r.fire(host,2,1500));
        assertTrue(r.fire(host,2,2700));
    }
}
