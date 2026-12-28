/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import androidx.media3.common.Player;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;

/**
 * The repeat toggle for the car app (work order jellywing-auto-bottombar,
 * closes predecessor limitation L2): holds the user's repeat intent as a
 * media3 {@link C} repeat mode and cycles OFF → ALL → ONE → OFF.
 *
 * <p><b>Static state is user intent, not session state.</b> The held mode
 * deliberately outlives any single {@link JellywingMediaLibraryService}
 * session (plan risk R6): a mode chosen before playback exists is re-applied
 * by the service when it assigns its player, and survives session teardown.
 * Only {@link #resetForTests()} clears it.
 *
 * <p><b>Threading assumption:</b> listeners are registered from, and fired
 * on, the main (UI) thread — the car screens call {@link #cycle()} from a
 * template click handler, which the car-app host delivers on the main
 * thread. Listener invocation is synchronous in the calling thread (no
 * handler hop), which is what lets the pure-JVM unit tests assert firing
 * without a looper; production callers must therefore keep listener bodies
 * cheap and main-thread-safe.
 *
 * <p>media3-common only: this class touches {@link Player} and the {@link C}
 * constants, never the media3-session surface, and reaches the live player
 * exclusively through {@link JellywingMediaLibraryService#getPlayer()}.
 */
public final class RepeatControl {

    /**
     * Repeat-mode values as accepted by {@link Player#setRepeatMode(int)}.
     * media3-common 1.10.1 no longer exposes them as C.REPEAT_MODE_* constants
     * (verified 2026-12-28 against the published AAR); the int contract
     * OFF=0 / ONE=1 / ALL=2 is unchanged, so the values live here instead.
     */
    public static final int MODE_OFF = 0;
    public static final int MODE_ONE = 1;
    public static final int MODE_ALL = 2;

    /** The held repeat mode; one of MODE_OFF/MODE_ONE/MODE_ALL. Default OFF. */
    private static volatile int sMode = MODE_OFF;

    /** Registered listeners; copy-on-write so cycle() can iterate safely. */
    private static final List<Runnable> sListeners = new CopyOnWriteArrayList<>();

    private RepeatControl() {
        // Static holder; not constructible.
    }

    /** The current repeat mode: MODE_OFF, MODE_ONE, or MODE_ALL. Default OFF. */
    public static int mode() {
        return sMode;
    }

    /**
     * Advances the mode OFF → ALL → ONE → OFF, applies it to the live player
     * when the service has one (null before onCreate / after onDestroy —
     * never an error, the held mode simply sticks until a player appears),
     * notifies listeners synchronously in the calling thread, and returns the
     * new mode.
     */
    public static synchronized int cycle() {
        int next;
        switch (sMode) {
            case MODE_ALL:
                next = MODE_ONE;
                break;
            case MODE_ONE:
                next = MODE_OFF;
                break;
            case MODE_OFF:
            default:
                // "Enable repeat" means ALL first (plan assumption A2).
                next = MODE_ALL;
                break;
        }
        sMode = next;
        applyTo(JellywingMediaLibraryService.getPlayer());
        for (Runnable listener : sListeners) {
            listener.run();
        }
        return next;
    }

    /**
     * Registers a listener fired after every mode change (see the class
     * javadoc for the main-thread contract). Duplicate registration of the
     * same instance fires it once per change; remove it to stop that.
     */
    public static synchronized void addListener(Runnable listener) {
        if (listener != null) {
            sListeners.add(listener);
        }
    }

    /** Removes a previously added listener; no-op if it was never added. */
    public static synchronized void removeListener(Runnable listener) {
        sListeners.remove(listener);
    }

    /**
     * Applies the held mode to {@code player}. Null-safe: a null player (no
     * service session yet) is a no-op, so the control never crashes a screen
     * that cycles repeat before playback exists.
     */
    public static void applyTo(Player player) {
        if (player != null) {
            player.setRepeatMode(mode());
        }
    }

    /** Clears the held mode and all listeners so unit tests start isolated. */
    public static synchronized void resetForTests() {
        sMode = MODE_OFF;
        sListeners.clear();
    }
}