/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * "Add to playlist" picker (design spec §3.7): entered scoped to one or more
 * selected track ids. Tapping a playlist calls {@code addToPlaylist}; on
 * success the picker pops back to the calling screen (the picker closing IS
 * the confirmation — 1.7.0 has no toast primitive) and invalidates it.
 */
public class PlaylistPickerScreen extends Screen {

    /**
     * Stack marker the calling screens (album/playlist detail) carry so this
     * picker can pop back to them.
     */
    public static final String CALLER_MARKER = "jw-track-list";

    private static final int PAGE_SIZE = 100;

    private final JellyfinApi api;
    private final Nav nav;
    private final List<String> itemIds;

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> playlists;
    private String pendingPlaylistId;

    public PlaylistPickerScreen(CarContext carContext, JellyfinApi api, Nav nav,
            List<String> itemIds) {
        super(carContext);
        if (api == null || nav == null || itemIds == null || itemIds.isEmpty()) {
            throw new IllegalArgumentException("api, nav and itemIds must not be null/empty");
        }
        this.api = api;
        this.nav = nav;
        this.itemIds = new ArrayList<String>(itemIds);
        fetch();
    }

    private void fetch() {
        loading = true;
        failed = false;
        api.page(new LibraryQuery(LibraryQuery.Kind.PLAYLISTS, null, null, 0, PAGE_SIZE,
                LibraryQuery.Sort.NAME), new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                playlists = result.getItems();
                loading = false;
                invalidate();
            }

            @Override
            public void onError(Exception error) {
                failed = true;
                loading = false;
                invalidate();
            }
        });
    }

    private void addToPlaylist(final String playlistId) {
        pendingPlaylistId = playlistId;
        api.addToPlaylist(playlistId, itemIds, new JellyfinApi.Callback<Void>() {
            @Override
            public void onSuccess(Void result) {
                nav.popTo(CALLER_MARKER);
                nav.invalidateTop();
            }

            @Override
            public void onError(Exception error) {
                failed = true;
                invalidate();
            }
        });
    }

    @Override
    public Template onGetTemplate() {
        Context context = getCarContext();
        if (loading) {
            return StateScreens.loading(stateIcon(context),
                    context.getString(R.string.jw_loading_library));
        }
        if (failed) {
            return StateScreens.errorRetryable(stateIcon(context),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again),
                    new Runnable() {
                        @Override
                        public void run() {
                            if (pendingPlaylistId != null) {
                                addToPlaylist(pendingPlaylistId);
                            } else {
                                fetch();
                            }
                        }
                    });
        }
        if (playlists == null || playlists.isEmpty()) {
            return StateScreens.emptyLongMessage(context.getString(R.string.jw_picker_empty));
        }

        ItemList.Builder items = new ItemList.Builder();
        for (final BaseItemDto playlist : playlists) {
            Row.Builder row = new Row.Builder()
                    .setTitle(nameOf(playlist))
                    .setImage(ArtLoader.placeholderIcon(context, false))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            addToPlaylist(playlist.getId());
                        }
                    });
            items.addItem(row.build());
        }
        return new ListTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(context.getString(R.string.jw_action_add_to_playlist))
                        .build())
                .setSingleList(items.build())
                .build();
    }

    private androidx.car.app.model.CarIcon stateIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_app_attribution);
    }

    private static CharSequence nameOf(BaseItemDto playlist) {
        String name = playlist.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}