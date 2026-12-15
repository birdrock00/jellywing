/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * QA gap 6: PageResult boundary semantics — hasNextPage() is exactly
 * {@code startIndex + items.size() < totalCount} — plus accessor passthrough
 * and null-item normalization. Direct unit test, complementing the paging
 * coverage in JellyfinApiContractTest which drives it through the fake API.
 */
public class PageResultTest {

    @Test
    public void hasNextPageBoundary() {
        List<String> two = Arrays.asList("a", "b");
        // startIndex 0 + 2 items < 5 -> more pages.
        assertTrue(new PageResult<>(two, 5, 0).hasNextPage());
        // startIndex 3 + 2 items == 5 -> exactly at the end, no next page.
        assertFalse(new PageResult<>(two, 5, 3).hasNextPage());
        // startIndex 4 + 2 items > 5 -> overshoot, no next page.
        assertFalse(new PageResult<>(two, 5, 4).hasNextPage());
        // Empty page with totalCount still ahead -> next page exists.
        assertTrue(new PageResult<>(Collections.<String>emptyList(), 10, 0).hasNextPage());
        // Empty page at the end.
        assertFalse(new PageResult<>(Collections.<String>emptyList(), 0, 0).hasNextPage());
    }

    @Test
    public void accessorsPassThrough() {
        List<String> items = Arrays.asList("x", "y", "z");
        PageResult<String> page = new PageResult<>(items, 42, 7);
        assertEquals(items, page.getItems());
        assertEquals(42, page.getTotalCount());
        assertEquals(7, page.getStartIndex());
    }

    @Test
    public void nullItemsNormalizeToEmptyList() {
        PageResult<String> page = new PageResult<>(null, 0, 0);
        assertEquals(Collections.emptyList(), page.getItems());
        assertFalse(page.hasNextPage());
    }
}
