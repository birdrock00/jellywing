/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import org.jellyfin.apiclient.interaction.ApiClient;
import org.jellyfin.apiclient.interaction.EmptyResponse;
import org.jellyfin.apiclient.interaction.Response;
import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.UserItemDataDto;
import org.jellyfin.apiclient.model.playlists.PlaylistItemQuery;
import org.jellyfin.apiclient.model.querying.ArtistsQuery;
import org.jellyfin.apiclient.model.querying.ItemFields;
import org.jellyfin.apiclient.model.querying.ItemFilter;
import org.jellyfin.apiclient.model.querying.ItemQuery;
import org.jellyfin.apiclient.model.querying.ItemsByNameQuery;
import org.jellyfin.apiclient.model.querying.ItemsResult;
import org.jellyfin.apiclient.model.querying.LatestItemsQuery;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Real {@link JellyfinApi} over the :app {@link ApiClient} (plan §3). Query
 * shapes mirror the phone app: AlbumsFragment/QueryUtil (albums/songs/genres
 * include-item-type strings), SearchActivity (setSearchTerm + the mixed
 * MusicArtist/MusicAlbum/Audio set), FavoritesFragment (ItemFilter.IsFavorite),
 * PlaylistUtil (GetPlaylistItems / AddToPlaylist param order — verified
 * against the cached apiclient 0.7.3 jar). No token handling here; the client
 * is injected and carries its own auth.
 */
public final class JellyfinApiClientAdapter implements JellyfinApi {

    private static final String[] AUDIO_TYPES = new String[]{"Audio"};
    private static final String[] MIXED_TYPES = new String[]{"MusicArtist", "MusicAlbum", "Audio"};
    private static final ItemFields[] MEDIA_SOURCE_FIELDS = new ItemFields[]{ItemFields.MediaSources};

    private final ApiClient apiClient;

    public JellyfinApiClientAdapter(ApiClient apiClient) {
        if (apiClient == null) {
            throw new IllegalArgumentException("apiClient must not be null");
        }
        this.apiClient = apiClient;
    }

    @Override
    public void page(LibraryQuery query, Callback<PageResult<BaseItemDto>> callback) {
        switch (query.getKind()) {
            case LIBRARIES:
                apiClient.GetUserViews(apiClient.getCurrentUserId(),
                        itemsResponse(query, callback));
                return;
            case ALBUMS: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(new String[]{"MusicAlbum"});
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case ARTISTS: {
                ArtistsQuery q = new ArtistsQuery();
                q.setUserId(apiClient.getCurrentUserId());
                q.setRecursive(true);
                q.setLimit(query.getPageSize());
                q.setStartIndex(query.getStartIndex());
                applySort(q, query);
                apiClient.GetAlbumArtistsAsync(q, itemsResponse(query, callback));
                return;
            }
            case GENRES: {
                ItemsByNameQuery q = new ItemsByNameQuery();
                q.setUserId(apiClient.getCurrentUserId());
                q.setRecursive(true);
                q.setLimit(query.getPageSize());
                q.setStartIndex(query.getStartIndex());
                apiClient.GetGenresAsync(q, itemsResponse(query, callback));
                return;
            }
            case PLAYLISTS: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(new String[]{"Playlist"});
                if (query.getParentId() != null) {
                    q.setParentId(query.getParentId());
                }
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case SONGS: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(AUDIO_TYPES);
                q.setFields(MEDIA_SOURCE_FIELDS);
                applySort(q, query);
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case FAVORITES: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(AUDIO_TYPES);
                q.setFields(MEDIA_SOURCE_FIELDS);
                q.setFilters(new ItemFilter[]{ItemFilter.IsFavorite});
                applySort(q, query);
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case ALBUM_TRACKS: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(AUDIO_TYPES);
                q.setFields(MEDIA_SOURCE_FIELDS);
                q.setParentId(query.getParentId());
                // Same disc/track ordering as :app AlbumDetailActivity.
                q.setSortBy(new String[]{"ParentIndexNumber", "IndexNumber"});
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case ARTIST_ALBUMS: {
                ItemQuery q = baseQuery(query);
                q.setIncludeItemTypes(new String[]{"MusicAlbum"});
                // :app ArtistDetailActivity scopes by artist id, not parentId.
                q.setArtistIds(new String[]{query.getParentId()});
                applySort(q, query);
                apiClient.GetItemsAsync(q, itemsResponse(query, callback));
                return;
            }
            case PLAYLIST_ITEMS:
                playlistItems(query.getParentId(), callback);
                return;
            case JUMP_BACK_IN: {
                LatestItemsQuery q = new LatestItemsQuery();
                q.setUserId(apiClient.getCurrentUserId());
                q.setIncludeItemTypes(AUDIO_TYPES);
                q.setLimit(query.getPageSize());
                q.setStartIndex(query.getStartIndex());
                apiClient.GetLatestItems(q, new Response<BaseItemDto[]>() {
                    @Override
                    public void onResponse(BaseItemDto[] result) {
                        List<BaseItemDto> items = result == null
                                ? new ArrayList<>()
                                : Arrays.asList(result);
                        callback.onSuccess(new PageResult<>(items, items.size(), query.getStartIndex()));
                    }

                    @Override
                    public void onError(Exception exception) {
                        callback.onError(exception);
                    }
                });
                return;
            }
            default:
                callback.onError(new IllegalArgumentException("Unsupported kind: " + query.getKind()));
        }
    }

    @Override
    public void search(String term, Callback<PageResult<BaseItemDto>> callback) {
        // SearchActivity pattern: one ItemQuery with the term, mixed types.
        LibraryQuery pageQuery = new LibraryQuery(LibraryQuery.Kind.SONGS, null, term, 0, 40, LibraryQuery.Sort.NAME);
        ItemQuery q = baseQuery(pageQuery);
        q.setSearchTerm(term == null ? "" : term);
        q.setIncludeItemTypes(MIXED_TYPES);
        q.setFields(MEDIA_SOURCE_FIELDS);
        apiClient.GetItemsAsync(q, itemsResponse(pageQuery, callback));
    }

    @Override
    public void playlistItems(String playlistId, Callback<PageResult<BaseItemDto>> callback) {
        PlaylistItemQuery q = new PlaylistItemQuery();
        q.setId(playlistId);
        q.setUserId(apiClient.getCurrentUserId());
        q.setFields(MEDIA_SOURCE_FIELDS);
        apiClient.GetPlaylistItems(q, itemsResponse(new LibraryQuery(LibraryQuery.Kind.PLAYLIST_ITEMS, playlistId, null, 0, 40, LibraryQuery.Sort.NAME), callback));
    }

    @Override
    public void addToPlaylist(String playlistId, List<String> itemIds, Callback<Void> callback) {
        String[] ids = itemIds == null ? new String[0] : itemIds.toArray(new String[0]);
        // Param order verified against the cached 0.7.3 jar: (playlist, ids, user, response).
        apiClient.AddToPlaylist(playlistId, ids, apiClient.getCurrentUserId(), new EmptyResponse() {
            @Override
            public void onResponse() {
                callback.onSuccess(null);
            }

            @Override
            public void onError(Exception exception) {
                callback.onError(exception);
            }
        });
    }

    @Override
    public void toggleFavorite(String itemId, boolean favorite, Callback<Boolean> callback) {
        apiClient.UpdateFavoriteStatusAsync(itemId, apiClient.getCurrentUserId(), favorite,
                new Response<UserItemDataDto>() {
                    @Override
                    public void onResponse(UserItemDataDto result) {
                        callback.onSuccess(result != null && result.getIsFavorite());
                    }

                    @Override
                    public void onError(Exception exception) {
                        callback.onError(exception);
                    }
                });
    }

    private ItemQuery baseQuery(LibraryQuery query) {
        ItemQuery q = new ItemQuery();
        q.setUserId(apiClient.getCurrentUserId());
        q.setRecursive(true);
        q.setLimit(query.getPageSize());
        q.setStartIndex(query.getStartIndex());
        return q;
    }

    private void applySort(ItemQuery q, LibraryQuery query) {
        q.setSortBy(new String[]{query.getSort().getApiName()});
        q.setSortOrder(org.jellyfin.apiclient.model.entities.SortOrder.Ascending);
    }

    private void applySort(ItemsByNameQuery q, LibraryQuery query) {
        q.setSortBy(new String[]{query.getSort().getApiName()});
        q.setSortOrder(org.jellyfin.apiclient.model.entities.SortOrder.Ascending);
    }

    private Response<ItemsResult> itemsResponse(LibraryQuery query, Callback<PageResult<BaseItemDto>> callback) {
        return new Response<ItemsResult>() {
            @Override
            public void onResponse(ItemsResult result) {
                List<BaseItemDto> items = result == null || result.getItems() == null
                        ? new ArrayList<>()
                        : new ArrayList<>(Arrays.asList(result.getItems()));
                int total = result == null ? items.size() : result.getTotalRecordCount();
                callback.onSuccess(new PageResult<>(items, total, query.getStartIndex()));
            }

            @Override
            public void onError(Exception exception) {
                callback.onError(exception);
            }
        };
    }
}