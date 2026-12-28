/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * Root screen (design spec §3.1): "Jump back in" recents ABOVE the six
 * fixed category tiles (Albums/Artists/Genres/Playlists/Songs/Favorites);
 * the section is omitted entirely when history is empty. Header carries the
 * Libraries action; the selected library scope lives on {@link Nav}.
 *
 * <p>1.7.0 deviation: GridTemplate takes a single ItemList and GridSection is
 * not an Item, so the recents are plain LARGE GridItems above the tiles —
 * position and omit-when-empty behavior preserved, the section header
 * primitive is unavailable on GridTemplate in 1.7.0.
 *
 * <p>Superseded as session root by {@link TabHostScreen}
 * (jellywing-auto-bottombar); retained for its test seams. Zero behavior
 * change from that order — this file's javadoc note is the only edit.
 */
public class RootScreen extends Screen {

    /** Fixed tile order (design spec §3.1): taxonomy by volume, Favorites near the end. */
    static final LibraryQuery.Kind[] TILE_KINDS = {
            LibraryQuery.Kind.ALBUMS,
            LibraryQuery.Kind.ARTISTS,
            LibraryQuery.Kind.GENRES,
            LibraryQuery.Kind.PLAYLISTS,
            LibraryQuery.Kind.SONGS,
            LibraryQuery.Kind.FAVORITES,
    };

    static final int[] TILE_ICON_RES = {
            R.drawable.ic_cat_albums,
            R.drawable.ic_cat_artists,
            R.drawable.ic_cat_genres,
            R.drawable.ic_cat_playlists,
            R.drawable.ic_cat_songs,
            R.drawable.ic_cat_favorites,
    };

    static final int[] TILE_TITLE_RES = {
            R.string.jw_tile_albums,
            R.string.jw_tile_artists,
            R.string.jw_tile_genres,
            R.string.jw_tile_playlists,
            R.string.jw_tile_songs,
            R.string.jw_tile_favorites,
    };

    private static final int RECENTS_PAGE_SIZE = 10;

    private final JellyfinApi api;
    private final Nav nav;
    private final ArtLoader artLoader = new ArtLoader();

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> jumpBackIn;

    public RootScreen(CarContext carContext, JellyfinApi api, Nav nav) {
        super(carContext);
        if (api == null || nav == null) {
            throw new IllegalArgumentException("api and nav must not be null");
        }
        this.api = api;
        this.nav = nav;
        fetchRecents();
    }

    private void fetchRecents() {
        loading = true;
        failed = false;
        api.page(new LibraryQuery(LibraryQuery.Kind.JUMP_BACK_IN, null, null, 0,
                RECENTS_PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        jumpBackIn = result.getItems();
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
            // Root first load keeps the grid chrome (design spec §3).
            return new GridTemplate.Builder()
                    .setHeader(buildHeader(context))
                    .setLoading(true)
                    .build();
        }
        if (failed) {
            return StateScreens.errorRetryable(attributionIcon(context),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again),
                    new Runnable() {
                        @Override
                        public void run() {
                            fetchRecents();
                        }
                    });
        }
        return buildTemplate(buildHeader(context), context);
    }

    /** Pure composition seam for TemplateFactoryTest (design spec §3.1). */
    GridTemplate buildTemplate(Header header, CarContext context) {
        ItemList.Builder list = new ItemList.Builder();
        if (jumpBackIn != null && !jumpBackIn.isEmpty()) {
            for (BaseItemDto recent : jumpBackIn) {
                list.addItem(buildRecentItem(context, recent));
            }
        }
        for (int i = 0; i < TILE_KINDS.length; i++) {
            list.addItem(buildTileItem(context, i));
        }
        return new GridTemplate.Builder()
                .setHeader(header)
                .setSingleList(list.build())
                .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
                .build();
    }

    private Header buildHeader(Context context) {
        return new Header.Builder()
                .setTitle(context.getString(R.string.jw_root_header))
                .addEndHeaderAction(new Action.Builder()
                        .setTitle(context.getString(R.string.jw_action_now_playing))
                        .setOnClickListener(new OnClickListener() {
                            @Override
                            public void onClick() {
                                nav.push(new NowPlayingScreen(getCarContext()));
                            }
                        })
                        .build())
                .addEndHeaderAction(new Action.Builder()
                        .setTitle(context.getString(R.string.jw_action_libraries))
                        .setOnClickListener(new OnClickListener() {
                            @Override
                            public void onClick() {
                                nav.push(new LibraryPickerScreen(getCarContext(), api, nav));
                            }
                        })
                        .build())
                .build();
    }

    private GridItem buildTileItem(final CarContext context, final int index) {
        return new GridItem.Builder()
                .setTitle(context.getString(TILE_TITLE_RES[index]))
                .setImage(ArtLoader.categoryIcon(context, TILE_ICON_RES[index]))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        nav.push(new CatalogScreen(context, api, nav, TILE_KINDS[index]));
                    }
                })
                .build();
    }

    /**
     * Recents row: square art (or §2.8 fallback) with the Resume subtitle.
     * Tap-to-play is S3's (templates never play directly; the session does).
     */
    private GridItem buildRecentItem(Context context, BaseItemDto recent) {
        GridItem.Builder item = new GridItem.Builder()
                .setTitle(nameOf(recent))
                .setText(context.getString(R.string.jw_subtitle_resume));
        String url = ItemMapper.artUrl(ArtLoader.safeServerUrl(), recent);
        CarIcon art = url == null ? null : artLoader.peek(url);
        if (art == null && url != null) {
            artLoader.load(context, url, new Runnable() {
                @Override
                public void run() {
                    invalidate();
                }
            });
        }
        item.setImage(art != null ? art : ArtLoader.placeholderIcon(context, false),
                GridItem.IMAGE_TYPE_LARGE);
        return item.build();
    }

    private CarIcon attributionIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_app_attribution);
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}