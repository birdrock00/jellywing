/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Player;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ShuffleControl mirrors RepeatControlTest: default off, setEnabled/toggle
 * returning the new state, synchronous listener firing/removal, the silent
 * set path used by playTracks, and the null-player no-op path. No service
 * session exists in a JVM run, so getPlayer() is null and applyTo's live
 * path is exercised through a recording {@link Player} proxy instead.
 */
public class ShuffleControlTest {

    @Before
    public void resetBefore() {
        ShuffleControl.resetForTests();
    }

    @After
    public void resetAfter() {
        ShuffleControl.resetForTests();
    }

    @Test
    public void defaultIsOffAndSetEnabledReturnsNewState() {
        assertFalse("default shuffle state is off", ShuffleControl.isEnabled());

        assertTrue("setEnabled(true) returns the new state",
                ShuffleControl.setEnabled(true));
        assertTrue(ShuffleControl.isEnabled());

        assertFalse("setEnabled(false) returns the new state",
                ShuffleControl.setEnabled(false));
        assertFalse(ShuffleControl.isEnabled());
    }

    @Test
    public void toggleFlipsAndReturnsNewState() {
        assertTrue(ShuffleControl.toggle());
        assertTrue(ShuffleControl.isEnabled());

        assertFalse(ShuffleControl.toggle());
        assertFalse(ShuffleControl.isEnabled());
    }

    @Test
    public void listenerFiresOnChange() {
        final AtomicInteger fires = new AtomicInteger();
        ShuffleControl.addListener(fires::incrementAndGet);

        ShuffleControl.setEnabled(true);
        assertEquals("listener fired once for the change", 1, fires.get());

        ShuffleControl.setEnabled(true);
        assertEquals("setting the same value is not a change", 1, fires.get());

        ShuffleControl.toggle();
        assertEquals("toggle fires synchronously", 2, fires.get());
    }

    @Test
    public void silentSetUpdatesStateWithoutFiringListeners() {
        final AtomicInteger fires = new AtomicInteger();
        ShuffleControl.addListener(fires::incrementAndGet);

        assertTrue(ShuffleControl.setEnabled(true, true));
        assertTrue(ShuffleControl.isEnabled());
        assertEquals("silent set must not fire listeners", 0, fires.get());
    }

    @Test
    public void removeListenerStopsFiring() {
        final AtomicInteger fires = new AtomicInteger();
        final Runnable listener = fires::incrementAndGet;
        ShuffleControl.addListener(listener);
        ShuffleControl.setEnabled(true);
        assertEquals(1, fires.get());

        ShuffleControl.removeListener(listener);
        ShuffleControl.setEnabled(false);
        assertEquals("removed listener stops firing", 1, fires.get());
    }

    @Test
    public void applyToNullPlayerIsNoOp() {
        // setEnabled() reaches getPlayer(), null in a JVM run: never an NPE.
        ShuffleControl.setEnabled(true);
        assertTrue(ShuffleControl.isEnabled());

        ShuffleControl.applyTo(null);
        assertTrue(ShuffleControl.isEnabled());
    }

    @Test
    public void applyToPlayerSetsShuffleModeEnabled() {
        final AtomicBoolean applied = new AtomicBoolean(false);
        final AtomicBoolean seen = new AtomicBoolean(false);
        Player player = (Player) Proxy.newProxyInstance(
                ShuffleControlTest.class.getClassLoader(),
                new Class<?>[]{Player.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("setShuffleModeEnabled".equals(method.getName())
                                && args != null && args.length == 1) {
                            seen.set((Boolean) args[0]);
                            applied.set(true);
                            return null;
                        }
                        return defaultValue(method.getReturnType());
                    }
                });

        ShuffleControl.setEnabled(true);
        ShuffleControl.applyTo(player);
        assertTrue("applyTo must call setShuffleModeEnabled", applied.get());
        assertTrue("held enabled state is applied", seen.get());

        ShuffleControl.setEnabled(false);
        ShuffleControl.applyTo(player);
        assertFalse("held disabled state is applied", seen.get());
    }

    @Test
    public void resetForTestsClearsStateAndListeners() {
        final AtomicInteger fires = new AtomicInteger();
        ShuffleControl.addListener(fires::incrementAndGet);
        ShuffleControl.setEnabled(true);
        assertTrue(ShuffleControl.isEnabled());
        assertEquals(1, fires.get());

        ShuffleControl.resetForTests();
        assertFalse("reset restores the default off state", ShuffleControl.isEnabled());

        ShuffleControl.setEnabled(true);
        assertEquals("reset removed the listener (no second fire)", 1, fires.get());
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        return 0;
    }
}
