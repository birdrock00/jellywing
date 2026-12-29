/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 * Pure JVM gate for the cockpit grid sequence (Seam B): quick-action order,
 * the 3-recents cap, and the empty-recents case (Libraries and categories
 * still render, categories last). No CarContext, no network.
 */
public class CockpitLayoutTest {

    @Test
    public void maxRecentsIsThree() {
        assertEquals(3, CockpitLayout.MAX_RECENTS);
    }

    @Test
    public void emptyRecentsRenderQuickActionsThenLibrariesThenCategories() {
        List<CockpitLayout.Entry> expected = Arrays.asList(
                CockpitLayout.Entry.SHUFFLE_ALL,
                CockpitLayout.Entry.NOW_PLAYING,
                CockpitLayout.Entry.SHUFFLE_FAVORITES,
                CockpitLayout.Entry.LIBRARIES,
                CockpitLayout.Entry.CATEGORIES);
        assertEquals(expected, CockpitLayout.order(0));
    }

    @Test
    public void negativeRecentCountIsEmpty() {
        assertEquals(CockpitLayout.order(0), CockpitLayout.order(-1));
    }

    @Test
    public void oneRecentSitsBetweenShuffleFavoritesAndLibraries() {
        assertEquals(Arrays.asList(
                        CockpitLayout.Entry.SHUFFLE_ALL,
                        CockpitLayout.Entry.NOW_PLAYING,
                        CockpitLayout.Entry.SHUFFLE_FAVORITES,
                        CockpitLayout.Entry.RECENT,
                        CockpitLayout.Entry.LIBRARIES,
                        CockpitLayout.Entry.CATEGORIES),
                CockpitLayout.order(1));
    }

    @Test
    public void threeRecentsRenderInFullCockpitOrder() {
        assertEquals(Arrays.asList(
                        CockpitLayout.Entry.SHUFFLE_ALL,
                        CockpitLayout.Entry.NOW_PLAYING,
                        CockpitLayout.Entry.SHUFFLE_FAVORITES,
                        CockpitLayout.Entry.RECENT,
                        CockpitLayout.Entry.RECENT,
                        CockpitLayout.Entry.RECENT,
                        CockpitLayout.Entry.LIBRARIES,
                        CockpitLayout.Entry.CATEGORIES),
                CockpitLayout.order(3));
    }

    @Test
    public void recentCountAboveCapIsCappedAtThree() {
        assertEquals(CockpitLayout.order(3), CockpitLayout.order(4));
        assertEquals(CockpitLayout.order(3), CockpitLayout.order(10));
        int recents = 0;
        for (CockpitLayout.Entry entry : CockpitLayout.order(10)) {
            if (entry == CockpitLayout.Entry.RECENT) {
                recents++;
            }
        }
        assertEquals(3, recents);
    }

    @Test
    public void categoriesAreAlwaysLastAndLibrariesPrecedeThem() {
        for (int count : new int[]{0, 1, 2, 3, 7}) {
            List<CockpitLayout.Entry> order = CockpitLayout.order(count);
            assertEquals("categories must be last for recentCount=" + count,
                    CockpitLayout.Entry.CATEGORIES, order.get(order.size() - 1));
            assertEquals("libraries must precede categories for recentCount=" + count,
                    CockpitLayout.Entry.LIBRARIES, order.get(order.size() - 2));
        }
    }
}
