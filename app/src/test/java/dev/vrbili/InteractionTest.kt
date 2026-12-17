package dev.vrbili

import org.junit.Assert.*
import org.junit.Test

class InteractionTest {
    @Test fun publicVideoIdRoundTrip() {
        assertEquals("BV17x411w7KC", VideoIds.av2bv(170001L))
        assertEquals("BV17x411w7KC", VideoIds.parse("av170001"))
        assertEquals(170001L, VideoIds.bv2av("BV17x411w7KC"))
        assertNull(VideoIds.parse("content://media/video/37"))
        assertNull(VideoIds.parse("BV1000000000"))
    }

    @Test fun movementAndReentry() {
        val d = Dwell()
        d.block(0)
        assertFalse(d.step(1000,"card",10f,10f))
        assertFalse(d.step(2400,"card",10f,10f))
        assertFalse(d.step(2600,"card",72f,10f))
        assertFalse(d.step(3400,"card",72f,10f))
        assertTrue(d.step(3710,"card",72f,10f))
        assertFalse(d.step(5810,"card",72f,10f))
        assertFalse(d.step(7010,"second",72f,10f))
        assertFalse(d.step(7050,null,124f,10f))
        assertFalse(d.step(7300,"card",72f,10f))
        assertTrue(d.step(8500,"card",72f,10f))
    }

    @Test fun shareRequiresLongerDwell() {
        val d = Dwell()
        d.step(0,null,0f,0f)
        d.step(10,"player-share",102f,100f)
        assertFalse(d.step(1200,"player-share",102f,100f))
        assertTrue(d.step(2000,"player-share",102f,100f))
    }
}
