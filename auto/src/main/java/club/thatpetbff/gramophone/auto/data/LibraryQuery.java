/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

/**
 * Value object describing one catalog request (plan §3). Pure JVM, immutable.
 * {@code parentId} doubles as the scope id: album id for ALBUM_TRACKS,
 * artist id for ARTIST_ALBUMS, playlist id for PLAYLIST_ITEMS.
 */
public final class LibraryQuery {

    public enum Kind {
        LIBRARIES,
        ALBUMS,
        ARTISTS,
        GENRES,
        PLAYLISTS,
        SONGS,
        FAVORITES,
        ALBUM_TRACKS,
        ARTIST_ALBUMS,
        PLAYLIST_ITEMS,
        JUMP_BACK_IN
    }

    /** Server-side sort field; mirrors the :app Name / DateCreated cycle (ADJ-10). */
    public enum Sort {
        NAME("Name"),
        DATE_CREATED("DateCreated");

        private final String apiName;

        Sort(String apiName) {
            this.apiName = apiName;
        }

        /** The Jellyfin API sort-by field name (verified against :app SortMethod usage). */
        public String getApiName() {
            return apiName;
        }
    }

    private final Kind kind;
    private final String parentId;
    private final String term;
    private final int page;
    private final int pageSize;
    private final Sort sort;

    public LibraryQuery(Kind kind, String parentId, String term, int page, int pageSize, Sort sort) {
        if (kind == null) {
            throw new IllegalArgumentException("kind must not be null");
        }
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (pageSize <= 0) {
            throw new IllegalArgumentException("pageSize must be > 0");
        }
        this.kind = kind;
        this.parentId = parentId;
        this.term = term;
        this.page = page;
        this.pageSize = pageSize;
        this.sort = sort == null ? Sort.NAME : sort;
    }

    public Kind getKind() {
        return kind;
    }

    /** Scope id (album/artist/playlist/library); null for unscoped kinds. */
    public String getParentId() {
        return parentId;
    }

    /** Search term; null/empty for non-search kinds. */
    public String getTerm() {
        return term;
    }

    /** Zero-based page index. */
    public int getPage() {
        return page;
    }

    public int getPageSize() {
        return pageSize;
    }

    public Sort getSort() {
        return sort;
    }

    /** Offset for ItemQuery.setStartIndex / PlaylistItemQuery.setStartIndex. */
    public int getStartIndex() {
        return page * pageSize;
    }
}