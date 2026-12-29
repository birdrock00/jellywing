/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure JVM layout seam for the library-tab cockpit grid (Seam B,
 * auto-redesign-2026-12-29). Describes only the <em>sequence</em> of grid
 * entries; {@link TabHostScreen#contentFor(String)} expands each entry into
 * a real {@code GridItem} (quick-action tiles, tap-to-play recents, the
 * Libraries tile, then the frozen category tiles).
 *
 * <p>Order is fixed by design §2: Shuffle All, Now playing, Shuffle
 * Favorites, up to {@link #MAX_RECENTS} recents, Libraries, then the single
 * {@link Entry#CATEGORIES} marker (expanded in {@code RootScreen.TILE_KINDS}
 * order). Recents are capped at 3 — five would push Libraries and the
 * category tiles below the fold. A count below zero is treated as empty;
 * recents never gate the rest of the grid (the caller renders this
 * sequence whether or not a recents fetch has landed).
 */
public final class CockpitLayout {

    /** One grid entry, in render order. */
    public enum Entry {
        SHUFFLE_ALL,
        NOW_PLAYING,
        SHUFFLE_FAVORITES,
        /** One tap-to-play recent; repeated up to {@link #MAX_RECENTS} times. */
        RECENT,
        LIBRARIES,
        /** Marker expanded by the caller into the six frozen category tiles. */
        CATEGORIES
    }

    /** Maximum recents rendered on the cockpit (design §2, HCI cap lock). */
    public static final int MAX_RECENTS = 3;

    private CockpitLayout() {
    }

    /**
     * Full grid descriptor sequence for {@code recentCount} available
     * recents: the three quick-action tiles, then one {@link Entry#RECENT}
     * per recent (capped at {@link #MAX_RECENTS}), then Libraries, then
     * {@link Entry#CATEGORIES} last.
     */
    public static List<Entry> order(int recentCount) {
        int recents = recentCount < 0 ? 0 : Math.min(recentCount, MAX_RECENTS);
        List<Entry> entries = new ArrayList<Entry>();
        entries.add(Entry.SHUFFLE_ALL);
        entries.add(Entry.NOW_PLAYING);
        entries.add(Entry.SHUFFLE_FAVORITES);
        for (int i = 0; i < recents; i++) {
            entries.add(Entry.RECENT);
        }
        entries.add(Entry.LIBRARIES);
        entries.add(Entry.CATEGORIES);
        return Collections.unmodifiableList(entries);
    }
}
