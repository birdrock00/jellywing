/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;

/**
 * The single navigation seam (plan §3): all {@link ScreenManager} push/pop goes
 * through here so screens never talk to the host directly. S3's
 * {@code CarAppService} constructs the initial stack and drives this object.
 *
 * <p>Screen identity across stack operations uses car-app markers
 * ({@link Screen#setMarker(String)}); {@link #popTo(String)} returns to the
 * most recent screen with that marker — used by the "add to playlist" picker
 * to pop back to the calling screen (design spec §3.7).
 */
public final class Nav {

    private final ScreenManager screenManager;

    /**
     * Session-scoped library selection (design spec §3.1): the parentId the
     * library picker last selected, scoping every catalog query. Held in
     * memory for the session; never persisted. Null = unscoped (all libraries).
     */
    private String libraryScope;

    public Nav(ScreenManager screenManager) {
        if (screenManager == null) {
            throw new IllegalArgumentException("screenManager must not be null");
        }
        this.screenManager = screenManager;
    }

    /** Push a screen onto the stack (drill-down; single-pane, no panes). */
    public void push(Screen screen) {
        screenManager.push(screen);
    }

    /** Pop the top screen off the stack. */
    public void pop() {
        screenManager.pop();
    }

    /** Pop back to the root screen (library picker selecting a scope). */
    public void popToRoot() {
        screenManager.popToRoot();
    }

    /** Pop back to the most recent screen carrying {@code marker}. */
    public void popTo(String marker) {
        screenManager.popTo(marker);
    }

    /**
     * Tag a screen with a stable marker so {@link #popTo(String)} can find it
     * after nested pushes (the picker's "back to caller" contract).
     */
    public static void setMarker(Screen screen, String marker) {
        screen.setMarker(marker);
    }

    /**
     * Repaint the current top screen after async data or art arrived
     * (car-app lifecycle: templates are immutable, hosts repaint via
     * {@link Screen#invalidate()}).
     */
    public void invalidateTop() {
        Screen top = screenManager.getTop();
        if (top != null) {
            top.invalidate();
        }
    }

    /** Current stack depth (diagnostics / tests). */
    public int stackSize() {
        return screenManager.getStackSize();
    }

    /** Set the library scope selected in {@code LibraryPickerScreen}; null clears it. */
    public void setLibraryScope(String parentId) {
        this.libraryScope = parentId;
    }

    /** The current library scope for catalog queries; null when unscoped. */
    public String getLibraryScope() {
        return libraryScope;
    }
}