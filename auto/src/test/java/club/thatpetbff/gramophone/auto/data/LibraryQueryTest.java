/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * QA gap 4: LibraryQuery constructor validation, page arithmetic, and
 * Sort API-name mapping (design spec §3.1 / ADJ-10). Pure JVM value-object
 * test — no CarContext, no network.
 */
public class LibraryQueryTest {

    private static LibraryQuery query(LibraryQuery.Kind kind, int page, int pageSize,
                                      LibraryQuery.Sort sort) {
        return new LibraryQuery(kind, null, null, page, pageSize, sort);
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullKindRejected() {
        query(null, 0, 30, null);
    }

    @Test
    public void negativePageRejected() {
        try {
            query(LibraryQuery.Kind.ALBUMS, -1, 30, null);
            fail("expected IllegalArgumentException for negative page");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void zeroPageSizeRejected() {
        try {
            query(LibraryQuery.Kind.ALBUMS, 0, 0, null);
            fail("expected IllegalArgumentException for pageSize 0");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void negativePageSizeRejected() {
        try {
            query(LibraryQuery.Kind.ALBUMS, 0, -5, null);
            fail("expected IllegalArgumentException for negative pageSize");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void startIndexIsPageTimesPageSize() {
        assertEquals(0, query(LibraryQuery.Kind.ALBUMS, 0, 30, null).getStartIndex());
        assertEquals(30, query(LibraryQuery.Kind.ALBUMS, 1, 30, null).getStartIndex());
        assertEquals(10, query(LibraryQuery.Kind.SONGS, 2, 5, null).getStartIndex());
        assertEquals(0, query(LibraryQuery.Kind.PLAYLISTS, 0, 1, null).getStartIndex());
    }

    @Test
    public void sortApiNamesMatchJellyfinFields() {
        assertEquals("Name", LibraryQuery.Sort.NAME.getApiName());
        assertEquals("DateCreated", LibraryQuery.Sort.DATE_CREATED.getApiName());
    }

    @Test
    public void nullSortDefaultsToName() {
        LibraryQuery q = query(LibraryQuery.Kind.ARTISTS, 0, 30, null);
        assertEquals(LibraryQuery.Sort.NAME, q.getSort());
    }
}
