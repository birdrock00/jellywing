/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * Artist detail (design spec §3.5): albums by this artist, drilled into
 * {@link AlbumDetailScreen}. No play/shuffle-all header action — the
 * artist→tracks query is not part of the verified surface, and a guessed
 * query is a bug, not a feature.
 */
public class ArtistDetailScreen extends Screen {

    private static final int PAGE_SIZE = 100;

    private final JellyfinApi api;
    private final Nav nav;
    private final String artistId;
    private final String artistName;
    private final ArtLoader artLoader = new ArtLoader();

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> albums;

    public ArtistDetailScreen(CarContext carContext, JellyfinApi api, Nav nav,
            String artistId, String artistName) {
        super(carContext);
        if (api == null || nav == null || artistId == null || artistId.isEmpty()) {
            throw new IllegalArgumentException("api, nav and artistId must not be null/empty");
        }
        this.api = api;
        this.nav = nav;
        this.artistId = artistId;
        this.artistName = artistName == null ? "" : artistName;
        fetch();
    }

    private void fetch() {
        loading = true;
        failed = false;
        api.page(new LibraryQuery(LibraryQuery.Kind.ARTIST_ALBUMS, artistId, null, 0, PAGE_SIZE,
                LibraryQuery.Sort.NAME), new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                albums = result.getItems();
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

    @Override
    public Template onGetTemplate() {
        final CarContext context = getCarContext();
        if (loading) {
            return StateScreens.loading(categoryIcon(context),
                    context.getString(R.string.jw_loading_library));
        }
        if (failed) {
            return StateScreens.errorRetryable(categoryIcon(context),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again),
                    new Runnable() {
                        @Override
                        public void run() {
                            fetch();
                        }
                    });
        }
        if (albums == null || albums.isEmpty()) {
            return StateScreens.empty(categoryIcon(context),
                    context.getString(R.string.jw_artist_empty));
        }

        ItemList.Builder items = new ItemList.Builder();
        for (final BaseItemDto album : albums) {
            items.addItem(new Row.Builder()
                    .setTitle(nameOf(album))
                    .addText(albumSubtitle(album, context))
                    .setImage(artFor(context, album))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            nav.push(new AlbumDetailScreen(context, api, nav,
                                    album.getId(), nameOf(album).toString()));
                        }
                    })
                    .build());
        }
        return new ListTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(artistName)
                        .build())
                .setSingleList(items.build())
                .build();
    }

    private CarIcon categoryIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_cat_artists);
    }

    private CarIcon artFor(Context context, BaseItemDto album) {
        String url = ItemMapper.artUrl(ArtLoader.safeServerUrl(), album);
        if (url == null) {
            return ArtLoader.placeholderIcon(context, false);
        }
        CarIcon cached = artLoader.peek(url);
        if (cached != null) {
            return cached;
        }
        artLoader.load(context, url, new Runnable() {
            @Override
            public void run() {
                invalidate();
            }
        });
        return ArtLoader.placeholderIcon(context, false);
    }

    /** Album row subtitle: {@code 2013 · 12 songs}; year omitted when unknown. */
    private CharSequence albumSubtitle(BaseItemDto album, Context context) {
        StringBuilder subtitle = new StringBuilder();
        Integer year = album.getProductionYear();
        if (year != null) {
            subtitle.append(year.intValue());
        }
        Integer childCount = album.getChildCount();
        if (childCount != null) {
            if (subtitle.length() > 0) {
                subtitle.append(AlbumDetailScreen.SEPARATOR);
            }
            subtitle.append(context.getString(R.string.jw_subtitle_songs_count,
                    String.valueOf(childCount.intValue())));
        }
        return subtitle.toString();
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}