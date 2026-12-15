/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A3/A4/A6 unit gate: the catalog seam contract, proven against the seeded
 * fake ({@link InMemoryJellyfinApi}) — paged albums, album tracks by parent,
 * mixed search, favorites filter, playlist items, add-to-playlist invocation.
 */
public class JellyfinApiContractTest {

    private JellyfinApi api;

    @Before
    public void setUp() {
        api = new InMemoryJellyfinApi();
    }

    private PageResult<BaseItemDto> page(LibraryQuery query) {
        AtomicReference<PageResult<BaseItemDto>> result = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        api.page(query, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> value) {
                result.set(value);
            }

            @Override
            public void onError(Exception e) {
                error.set(e);
            }
        });
        assertFalse("page() must not error: " + error.get(), error.get() != null);
        assertTrue("page() must deliver a result", result.get() != null);
        return result.get();
    }

    private LibraryQuery query(LibraryQuery.Kind kind, String parentId, int page, int pageSize) {
        return new LibraryQuery(kind, parentId, null, page, pageSize, LibraryQuery.Sort.NAME);
    }

    @Test
    public void albumsArePagedBySlice() {
        PageResult<BaseItemDto> first = page(query(LibraryQuery.Kind.ALBUMS, null, 0, 3));
        assertEquals(3, first.getItems().size());
        assertEquals(7, first.getTotalCount());
        assertTrue(first.hasNextPage());

        PageResult<BaseItemDto> second = page(query(LibraryQuery.Kind.ALBUMS, null, 1, 3));
        assertEquals(3, second.getItems().size());
        for (BaseItemDto one : first.getItems()) {
            for (BaseItemDto two : second.getItems()) {
                assertFalse("pages must not overlap", one.getId().equals(two.getId()));
            }
        }

        PageResult<BaseItemDto> last = page(query(LibraryQuery.Kind.ALBUMS, null, 2, 3));
        assertEquals(1, last.getItems().size());
        assertFalse(last.hasNextPage());
    }

    @Test
    public void albumTracksAreScopedByParentId() {
        PageResult<BaseItemDto> tracks = page(query(LibraryQuery.Kind.ALBUM_TRACKS, "album-0", 0, 10));
        assertEquals(5, tracks.getItems().size());
        Integer previous = null;
        for (BaseItemDto track : tracks.getItems()) {
            assertEquals("album-0", track.getAlbumId());
            assertEquals(BaseItemType.Audio, track.getBaseItemType());
            if (previous != null) {
                assertTrue("tracks must be ordered by index number",
                        track.getIndexNumber() >= previous);
            }
            previous = track.getIndexNumber();
        }
    }

    @Test
    public void searchReturnsMixedResultKinds() {
        AtomicReference<PageResult<BaseItemDto>> result = new AtomicReference<>();
        api.search("t", new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> value) {
                result.set(value);
            }

            @Override
            public void onError(Exception e) {
                throw new AssertionError(e);
            }
        });

        boolean sawArtist = false;
        boolean sawAlbum = false;
        boolean sawSong = false;
        for (BaseItemDto item : result.get().getItems()) {
            if (item.getBaseItemType() == BaseItemType.MusicArtist) {
                sawArtist = true;
            } else if (item.getBaseItemType() == BaseItemType.MusicAlbum) {
                sawAlbum = true;
            } else if (item.getBaseItemType() == BaseItemType.Audio) {
                sawSong = true;
            }
        }
        assertTrue("search must return artists", sawArtist);
        assertTrue("search must return albums", sawAlbum);
        assertTrue("search must return songs", sawSong);
    }

    @Test
    public void searchWithNoMatchIsEmpty() {
        AtomicReference<PageResult<BaseItemDto>> result = new AtomicReference<>();
        api.search("zz-no-such-item", new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> value) {
                result.set(value);
            }

            @Override
            public void onError(Exception e) {
                throw new AssertionError(e);
            }
        });
        assertTrue(result.get().getItems().isEmpty());
    }

    @Test
    public void favoritesFilterReturnsOnlyFavorites() {
        PageResult<BaseItemDto> favorites = page(query(LibraryQuery.Kind.FAVORITES, null, 0, 10));
        assertEquals(3, favorites.getItems().size());
        List<String> ids = new ArrayList<>();
        for (BaseItemDto item : favorites.getItems()) {
            ids.add(item.getId());
            assertTrue(item.getUserData() != null && item.getUserData().getIsFavorite());
        }
        assertTrue(ids.contains("song-0"));
        assertTrue(ids.contains("song-5"));
        assertTrue(ids.contains("song-10"));
    }

    @Test
    public void toggleFavoriteChangesFavoritesPage() {
        AtomicReference<Boolean> toggled = new AtomicReference<>();
        api.toggleFavorite("song-1", true, new JellyfinApi.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean value) {
                toggled.set(value);
            }

            @Override
            public void onError(Exception e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(Boolean.TRUE, toggled.get());

        PageResult<BaseItemDto> favorites = page(query(LibraryQuery.Kind.FAVORITES, null, 0, 10));
        assertEquals(4, favorites.getItems().size());
    }

    @Test
    public void playlistItemsReturnsPlaylistTracks() {
        PageResult<BaseItemDto> items = page(query(LibraryQuery.Kind.PLAYLIST_ITEMS, "playlist-roadtrip", 0, 10));
        assertEquals(5, items.getItems().size());
        assertEquals("song-0", items.getItems().get(0).getId());
    }

    @Test
    public void addToPlaylistInvocationAppendsItems() {
        // A real completion flag: a Void callback's onSuccess passes null, so the
        // old `done.get() != null || true` was vacuous (always true). Track that the
        // callback actually fired in BOTH branches instead.
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicReference<Exception> error = new AtomicReference<>();
        List<String> additions = new ArrayList<>();
        additions.add("song-5");
        api.addToPlaylist("playlist-roadtrip", additions, new JellyfinApi.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                completed.set(true);
            }

            @Override
            public void onError(Exception e) {
                completed.set(true);
                error.set(e);
            }
        });
        assertTrue("addToPlaylist must complete (callback fired)", completed.get());
        assertTrue("addToPlaylist must succeed", error.get() == null);

        PageResult<BaseItemDto> items = page(query(LibraryQuery.Kind.PLAYLIST_ITEMS, "playlist-roadtrip", 0, 10));
        assertEquals(6, items.getItems().size());
    }

    @Test
    public void addToPlaylistUnknownPlaylistErrors() {
        AtomicReference<Exception> error = new AtomicReference<>();
        api.addToPlaylist("playlist-nope", new ArrayList<>(), new JellyfinApi.Callback<Void>() {
            @Override
            public void onSuccess(Void value) {
                throw new AssertionError("must not succeed");
            }

            @Override
            public void onError(Exception e) {
                error.set(e);
            }
        });
        assertTrue("unknown playlist must error", error.get() != null);
    }

    @Test
    public void jumpBackInReturnsRecentSongs() {
        PageResult<BaseItemDto> recent = page(query(LibraryQuery.Kind.JUMP_BACK_IN, null, 0, 10));
        assertEquals(3, recent.getItems().size());
        for (BaseItemDto item : recent.getItems()) {
            assertEquals(BaseItemType.Audio, item.getBaseItemType());
        }
    }

    @Test
    public void librariesAreListed() {
        PageResult<BaseItemDto> libraries = page(query(LibraryQuery.Kind.LIBRARIES, null, 0, 10));
        assertEquals(2, libraries.getItems().size());
        assertEquals(BaseItemType.UserView, libraries.getItems().get(0).getBaseItemType());
    }
}