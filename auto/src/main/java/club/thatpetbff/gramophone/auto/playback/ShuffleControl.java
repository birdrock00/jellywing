/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import androidx.media3.common.Player;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;

/**
 * The shuffle toggle for the car app: holds the user's shuffle intent as a
 * boolean and applies it to the one {@link Player} owned by
 * {@link JellywingMediaLibraryService} via {@link Player#setShuffleModeEnabled(boolean)}.
 * Mirrors {@link RepeatControl}: static state, synchronous listeners, and a
 * null-safe {@link #applyTo(Player)}.
 *
 * <p><b>Static state is user intent, not session state.</b> The held value
 * deliberately outlives any single service session: a value chosen before
 * playback exists is re-applied by the service when it assigns its player,
 * and survives session teardown. Only {@link #resetForTests()} clears it.
 *
 * <p><b>Threading assumption:</b> listeners are registered from, and fired
 * on, the main (UI) thread, synchronously in the calling thread (no handler
 * hop), exactly as in {@link RepeatControl}.
 *
 * <p>media3-common only: this class touches {@link Player} and reaches the
 * live player exclusively through
 * {@link JellywingMediaLibraryService#getPlayer()}.
 */
public final class ShuffleControl {

    /** The held shuffle state. Default off. */
    private static volatile boolean sEnabled = false;

    /** Registered listeners; copy-on-write so setEnabled can iterate safely. */
    private static final List<Runnable> sListeners = new CopyOnWriteArrayList<>();

    private ShuffleControl() {
        // Static holder; not constructible.
    }

    /** Whether shuffle is held enabled. Default {@code false}. */
    public static boolean isEnabled() {
        return sEnabled;
    }

    /**
     * Sets the held shuffle state, applies it to the live player when the
     * service has one (null before onCreate / after onDestroy — never an
     * error, the held state simply sticks until a player appears), notifies
     * listeners synchronously on an actual change, and returns the new state.
     */
    public static synchronized boolean setEnabled(boolean enabled) {
        return setEnabled(enabled, false);
    }

    /**
     * As {@link #setEnabled(boolean)}, but with {@code silent} set the state
     * is updated and applied without firing listeners. Used by
     * {@code JellywingMediaLibraryService.playTracks} after
     * {@code setMediaItems}, so a programmatic queue change does not
     * invalidate screens mid-click; the applied state is still the source
     * of truth and screens repaint on their next invalidate.
     */
    public static synchronized boolean setEnabled(boolean enabled, boolean silent) {
        boolean changed = sEnabled != enabled;
        sEnabled = enabled;
        applyTo(JellywingMediaLibraryService.getPlayer());
        if (changed && !silent) {
            for (Runnable listener : sListeners) {
                listener.run();
            }
        }
        return sEnabled;
    }

    /**
     * Flips the held shuffle state, applies it to the live player, notifies
     * listeners, and returns the new state.
     */
    public static synchronized boolean toggle() {
        return setEnabled(!sEnabled);
    }

    /**
     * Registers a listener fired after every shuffle state change (see the
     * class javadoc for the main-thread contract). Duplicate registration
     * of the same instance fires it once per change; remove it to stop that.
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
     * Applies the held shuffle state to {@code player}. Null-safe: a null
     * player (no service session yet) is a no-op, so the control never
     * crashes a screen that changes shuffle before playback exists.
     */
    public static void applyTo(Player player) {
        if (player != null) {
            player.setShuffleModeEnabled(sEnabled);
        }
    }

    /** Clears the held state and all listeners so unit tests start isolated. */
    public static synchronized void resetForTests() {
        sEnabled = false;
        sListeners.clear();
    }
}
