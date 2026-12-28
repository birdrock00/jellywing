/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import static org.junit.Assert.assertEquals;


import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * B5 acceptance (plan §5): the repeat cycle OFF → ALL → ONE → OFF, listener
 * firing/removal, and the null-player no-op path, all on a plain JVM (no
 * Robolectric — the mode field is independent of the player, and listener
 * invocation is synchronous in the calling thread by design, so no looper is
 * needed). JellywingMediaLibraryService.getPlayer() is null throughout these
 * tests (no service session in a JVM run), which is exactly the
 * applyToNullPlayerIsNoOp path.
 */
public class RepeatControlTest {

    @Before
    public void resetBefore() {
        RepeatControl.resetForTests();
    }

    @After
    public void resetAfter() {
        RepeatControl.resetForTests();
    }

    @Test
    public void cycleOrderIsOffAllOne() {
        assertEquals("default mode is OFF", RepeatControl.MODE_OFF, RepeatControl.mode());

        assertEquals("first cycle enables repeat as ALL",
                RepeatControl.MODE_ALL, RepeatControl.cycle());
        assertEquals(RepeatControl.MODE_ALL, RepeatControl.mode());

        assertEquals("second cycle is ONE", RepeatControl.MODE_ONE, RepeatControl.cycle());
        assertEquals(RepeatControl.MODE_ONE, RepeatControl.mode());

        assertEquals("third cycle returns to OFF",
                RepeatControl.MODE_OFF, RepeatControl.cycle());
        assertEquals(RepeatControl.MODE_OFF, RepeatControl.mode());
    }

    @Test
    public void listenerFiresOnCycle() {
        final AtomicInteger fires = new AtomicInteger();
        RepeatControl.addListener(fires::incrementAndGet);

        RepeatControl.cycle();
        assertEquals("listener fired once for the first cycle", 1, fires.get());

        RepeatControl.cycle();
        RepeatControl.cycle();
        assertEquals("listener fires synchronously on every cycle", 3, fires.get());
    }

    @Test
    public void removeListenerStopsFiring() {
        final AtomicInteger fires = new AtomicInteger();
        final Runnable listener = fires::incrementAndGet;
        RepeatControl.addListener(listener);
        RepeatControl.cycle();
        assertEquals(1, fires.get());

        RepeatControl.removeListener(listener);
        RepeatControl.cycle();
        RepeatControl.cycle();
        assertEquals("removed listener stops firing", 1, fires.get());
    }

    @Test
    public void applyToNullPlayerIsNoOp() {
        // cycle() reaches JellywingMediaLibraryService.getPlayer(), which is
        // null in a JVM run (no service session): it must not NPE.
        assertEquals(RepeatControl.MODE_ALL, RepeatControl.cycle());
        assertEquals(RepeatControl.MODE_ONE, RepeatControl.cycle());
        assertEquals(RepeatControl.MODE_OFF, RepeatControl.cycle());

        // applyTo(null) directly is also a no-op, never a throw.
        RepeatControl.applyTo(null);
        assertEquals(RepeatControl.MODE_OFF, RepeatControl.mode());
    }

    @Test
    public void resetForTestsClearsModeAndListeners() {
        final AtomicInteger fires = new AtomicInteger();
        RepeatControl.addListener(fires::incrementAndGet);
        RepeatControl.cycle();
        assertEquals(RepeatControl.MODE_ALL, RepeatControl.mode());
        assertEquals("listener fires on the pre-reset mode change", 1, fires.get());

        RepeatControl.resetForTests();
        assertEquals("reset restores the default mode", RepeatControl.MODE_OFF, RepeatControl.mode());

        RepeatControl.cycle();
        // Reset cleared the listener: the post-reset cycle must NOT fire it
        // again (a surviving listener would push the count to 2).
        assertEquals("reset removed the listener (no second fire)", 1, fires.get());
        assertEquals(RepeatControl.MODE_ALL, RepeatControl.mode());
    }
}