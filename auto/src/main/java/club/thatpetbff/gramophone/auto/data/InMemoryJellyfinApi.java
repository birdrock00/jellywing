/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;
import org.jellyfin.apiclient.model.dto.NameIdPair;
import org.jellyfin.apiclient.model.dto.UserItemDataDto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Seeded fake catalog for stub-mode runs and pure-JVM contract tests
 * (ADJ-8): albums/artists/songs/playlists/favorites with slice pagination,
 * synthetic media URIs, no network, no Android framework classes.
 */
public final class InMemoryJellyfinApi implements JellyfinApi {

    /** Scheme for synthetic stub-stream URIs; never a real server (guardrail). */
    public static final String STUB_URI_SCHEME = "jellywing-stub";

    /**
     * Gate-only override (debug builds only): when this system property is set,
     * stub playback uses its value as the stream URI instead of the synthetic
     * {@code jellywing-stub://} one, so the on-device gate harness can point
     * the player at a real local audio fixture served over localhost. Unset in
     * every normal run, so the default behavior — and every unit test — is
     * unchanged.
     */
    public static final String STUB_STREAM_URI_PROPERTY = "jellywing.auto.stubStreamUri";

    private final List<BaseItemDto> allItems = new ArrayList<>();
    private final List<BaseItemDto> libraries = new ArrayList<>();
    private final Map<String, List<String>> playlistItemIds = new LinkedHashMap<>();

    public InMemoryJellyfinApi() {
        seed();
    }

    /** Synthetic stream URI for stub playback (S3 wires it into MediaItem). */
    public static String streamUriFor(String itemId) {
        String override = System.getProperty(STUB_STREAM_URI_PROPERTY);
        if (override != null && !override.isEmpty()) {
            return override;
        }
        return STUB_URI_SCHEME + "://" + itemId;
    }

    @Override
    public void page(LibraryQuery query, Callback<PageResult<BaseItemDto>> callback) {
        switch (query.getKind()) {
            case LIBRARIES:
                deliver(callback, query, libraries);
                return;
            case ALBUMS:
                deliver(callback, query, ofType(BaseItemType.MusicAlbum));
                return;
            case ARTISTS:
                deliver(callback, query, ofType(BaseItemType.MusicArtist));
                return;
            case GENRES:
                deliver(callback, query, ofType(BaseItemType.MusicGenre));
                return;
            case PLAYLISTS:
                deliver(callback, query, ofType(BaseItemType.Playlist));
                return;
            case SONGS:
                deliver(callback, query, ofType(BaseItemType.Audio));
                return;
            case FAVORITES: {
                List<BaseItemDto> favorites = new ArrayList<>();
                for (BaseItemDto item : ofType(BaseItemType.Audio)) {
                    if (isFavorite(item)) {
                        favorites.add(item);
                    }
                }
                deliver(callback, query, favorites);
                return;
            }
            case ALBUM_TRACKS: {
                List<BaseItemDto> tracks = new ArrayList<>();
                for (BaseItemDto item : ofType(BaseItemType.Audio)) {
                    if (query.getParentId() != null && query.getParentId().equals(item.getAlbumId())) {
                        tracks.add(item);
                    }
                }
                tracks.sort(byIndexNumberThenName());
                deliver(callback, query, tracks);
                return;
            }
            case ARTIST_ALBUMS: {
                List<BaseItemDto> albums = new ArrayList<>();
                for (BaseItemDto album : ofType(BaseItemType.MusicAlbum)) {
                    if (hasArtist(album, query.getParentId())) {
                        albums.add(album);
                    }
                }
                deliver(callback, query, albums);
                return;
            }
            case PLAYLIST_ITEMS:
                playlistItems(query.getParentId(), callback);
                return;
            case JUMP_BACK_IN: {
                // Deterministic "recently played": first three songs.
                List<BaseItemDto> recent = new ArrayList<>(ofType(BaseItemType.Audio));
                deliver(callback, query, recent.subList(0, Math.min(3, recent.size())));
                return;
            }
            default:
                callback.onError(new IllegalArgumentException("Unsupported kind: " + query.getKind()));
        }
    }

    @Override
    public void search(String term, Callback<PageResult<BaseItemDto>> callback) {
        String needle = term == null ? "" : term.trim().toLowerCase();
        List<BaseItemDto> artists = new ArrayList<>();
        List<BaseItemDto> albums = new ArrayList<>();
        List<BaseItemDto> songs = new ArrayList<>();
        for (BaseItemDto item : allItems) {
            String name = item.getName() == null ? "" : item.getName().toLowerCase();
            if (!name.contains(needle)) {
                continue;
            }
            if (item.getBaseItemType() == BaseItemType.MusicArtist) {
                artists.add(item);
            } else if (item.getBaseItemType() == BaseItemType.MusicAlbum) {
                albums.add(item);
            } else if (item.getBaseItemType() == BaseItemType.Audio) {
                songs.add(item);
            }
        }
        // SearchActivity ordering: artists, then albums, then songs.
        List<BaseItemDto> mixed = new ArrayList<>();
        mixed.addAll(artists);
        mixed.addAll(albums);
        mixed.addAll(songs);
        deliver(callback, new LibraryQuery(LibraryQuery.Kind.SONGS, null, term, 0, 40,
                LibraryQuery.Sort.NAME), mixed);
    }

    @Override
    public void playlistItems(String playlistId, Callback<PageResult<BaseItemDto>> callback) {
        List<String> ids = playlistItemIds.get(playlistId);
        List<BaseItemDto> items = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                BaseItemDto item = findById(id);
                if (item != null) {
                    items.add(item);
                }
            }
        }
        deliver(callback, new LibraryQuery(LibraryQuery.Kind.PLAYLIST_ITEMS, playlistId, null, 0, 40,
                LibraryQuery.Sort.NAME), items);
    }

    @Override
    public void addToPlaylist(String playlistId, List<String> itemIds, Callback<Void> callback) {
        List<String> ids = playlistItemIds.get(playlistId);
        if (ids == null) {
            callback.onError(new IllegalArgumentException("Unknown playlist: " + playlistId));
            return;
        }
        if (itemIds != null) {
            ids.addAll(itemIds);
        }
        callback.onSuccess(null);
    }

    @Override
    public void toggleFavorite(String itemId, boolean favorite, Callback<Boolean> callback) {
        BaseItemDto item = findById(itemId);
        if (item == null) {
            callback.onError(new IllegalArgumentException("Unknown item: " + itemId));
            return;
        }
        UserItemDataDto userData = item.getUserData();
        if (userData == null) {
            userData = new UserItemDataDto();
            item.setUserData(userData);
        }
        userData.setIsFavorite(favorite);
        callback.onSuccess(favorite);
    }

    // ---- seeding ----

    private void seed() {
        libraries.add(library("lib-main", "Music Library"));
        libraries.add(library("lib-other", "Kids"));

        String[] artistNames = {"Alpha Artist", "Beta Band", "Gamma Trio"};
        String[] albumNames = {"First Light", "Second Wave", "Third Room", "Fourth Echo",
                "Fifth Hour", "Sixth Sense", "Seventh Sun"};
        String[] songNames = {"Track One", "Track Two", "Track Three", "Track Four", "Track Five",
                "Open Road", "Night Drive", "Slow Burn", "Long Way Home", "Quiet Storm",
                "Ember", "Tide", "Dune", "Mirage", "Halo"};

        for (int a = 0; a < artistNames.length; a++) {
            allItems.add(artist("artist-" + a, artistNames[a]));
        }
        for (int i = 0; i < albumNames.length; i++) {
            allItems.add(album("album-" + i, albumNames[i], "artist-" + (i % artistNames.length)));
        }
        for (int i = 0; i < songNames.length; i++) {
            // 15 songs over the first 3 albums, 5 tracks each.
            String albumId = "album-" + (i / 5);
            allItems.add(song("song-" + i, songNames[i], albumId, i % 5 + 1, i / 5 + 1));
        }
        // Favorites: a deterministic subset.
        setFavorite("song-0", true);
        setFavorite("song-5", true);
        setFavorite("song-10", true);

        allItems.add(genre("genre-rock", "Rock"));
        allItems.add(genre("genre-jazz", "Jazz"));

        playlistItemIds.put("playlist-roadtrip", ids("song-0", "song-1", "song-2", "song-3", "song-4"));
        playlistItemIds.put("playlist-chill", ids("song-10", "song-11", "song-12", "song-13", "song-14"));
        for (Map.Entry<String, List<String>> entry : playlistItemIds.entrySet()) {
            BaseItemDto playlist = playlist(entry.getKey(),
                    entry.getKey().equals("playlist-roadtrip") ? "Road Trip" : "Chill Evening");
            allItems.add(playlist);
        }
    }

    private BaseItemDto library(String id, String name) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.UserView);
        return item;
    }

    private BaseItemDto artist(String id, String name) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.MusicArtist);
        return item;
    }

    private BaseItemDto album(String id, String name, String artistId) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.MusicAlbum);
        item.setArtistItems(artistPair(artistId));
        item.setRunTimeTicks(6000L * 10000L);
        return item;
    }

    private BaseItemDto song(String id, String name, String albumId, int track, int disc) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.Audio);
        item.setAlbumId(albumId);
        item.setAlbum("Album of " + albumId);
        item.setIndexNumber(track);
        item.setParentIndexNumber(disc);
        item.setRunTimeTicks(21000L * 10000L);
        item.setArtistItems(artistPair("artist-" + (Math.abs(id.hashCode()) % 3)));
        return item;
    }

    private BaseItemDto genre(String id, String name) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.MusicGenre);
        return item;
    }

    private BaseItemDto playlist(String id, String name) {
        BaseItemDto item = new BaseItemDto();
        item.setId(id);
        item.setName(name);
        item.setBaseItemType(BaseItemType.Playlist);
        item.setRunTimeTicks(9000L * 10000L);
        return item;
    }

    private ArrayList<NameIdPair> artistPair(String artistId) {
        ArrayList<NameIdPair> pairs = new ArrayList<>();
        NameIdPair pair = new NameIdPair();
        pair.setId(artistId);
        pair.setName("Artist " + artistId);
        pairs.add(pair);
        return pairs;
    }

    private void setFavorite(String itemId, boolean favorite) {
        BaseItemDto item = findById(itemId);
        if (item != null) {
            UserItemDataDto userData = new UserItemDataDto();
            userData.setIsFavorite(favorite);
            item.setUserData(userData);
        }
    }

    private static List<String> ids(String... values) {
        List<String> list = new ArrayList<>();
        Collections.addAll(list, values);
        return list;
    }

    // ---- helpers ----

    private List<BaseItemDto> ofType(BaseItemType type) {
        List<BaseItemDto> out = new ArrayList<>();
        for (BaseItemDto item : allItems) {
            if (item.getBaseItemType() == type) {
                out.add(item);
            }
        }
        return out;
    }

    private BaseItemDto findById(String id) {
        for (BaseItemDto item : allItems) {
            if (item.getId() != null && item.getId().equals(id)) {
                return item;
            }
        }
        return null;
    }

    private static boolean isFavorite(BaseItemDto item) {
        return item.getUserData() != null && item.getUserData().getIsFavorite();
    }

    private static boolean hasArtist(BaseItemDto album, String artistId) {
        if (artistId == null || album.getArtistItems() == null) {
            return false;
        }
        for (NameIdPair pair : album.getArtistItems()) {
            if (artistId.equals(pair.getId())) {
                return true;
            }
        }
        return false;
    }

    private static java.util.Comparator<BaseItemDto> byIndexNumberThenName() {
        return (one, two) -> {
            int discCompare = Integer.compare(
                    one.getParentIndexNumber() == null ? 0 : one.getParentIndexNumber(),
                    two.getParentIndexNumber() == null ? 0 : two.getParentIndexNumber());
            if (discCompare != 0) {
                return discCompare;
            }
            int trackCompare = Integer.compare(
                    one.getIndexNumber() == null ? 0 : one.getIndexNumber(),
                    two.getIndexNumber() == null ? 0 : two.getIndexNumber());
            if (trackCompare != 0) {
                return trackCompare;
            }
            return String.valueOf(one.getName()).compareTo(String.valueOf(two.getName()));
        };
    }

    private void deliver(Callback<PageResult<BaseItemDto>> callback, LibraryQuery query,
                         List<BaseItemDto> source) {
        int start = Math.min(query.getStartIndex(), source.size());
        int end = Math.min(start + query.getPageSize(), source.size());
        List<BaseItemDto> slice = new ArrayList<>(source.subList(start, end));
        callback.onSuccess(new PageResult<>(slice, source.size(), query.getStartIndex()));
    }
}