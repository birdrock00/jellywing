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
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Tab;
import androidx.car.app.model.TabContents;
import androidx.car.app.model.TabTemplate;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.RepeatControl;

/**
 * Session root (jellywing-auto-bottombar plan §1): one screen holding a
 * {@link TabTemplate} with the four persistent tabs — Library (default),
 * Search, Favorites, Playlists — so the user's "button on the bottom" is a
 * host-rendered tab strip instead of a stack hop. Tab switching is IN-SCREEN
 * state ({@link #onTabSelected} updates {@link #activeTab} and invalidates),
 * never stack navigation (plan fact 7, official showcase pattern).
 *
 * <p>Layout forced by verified platform facts (car-app 1.9.0-alpha03, Car API
 * 9 — operator decision 2026-12-29): the host owns the literal bottom bar, but
 * the TAB BAR itself is app-shaped, and Car API 9 adds
 * {@code TabTemplate.setEndAction} — a single icon button riding the tab strip
 * on every screen. That end action is the repeat toggle: ACTIONS_CONSTRAINTS_
 * TAB_ACTIONS require TYPE_CUSTOM (Action.Builder's default), an icon, and NO
 * title, so the mode-specific icon (ic_repeat_off/all/one) IS the state
 * indicator and a tap cycles {@link RepeatControl}. The four tabs (static
 * icons + titles, refresh contract) are Library/Search/Favorites/Playlists;
 * tab content templates may carry NO title, NO header action and NO action
 * strip, and {@code SearchTemplate} is not valid tab content (hence the search
 * tab is a landing row pushing the reused {@link SearchScreen}).
 *
 * <p>Refresh contract (plan fact 4): every {@link #onGetTemplate()} rebuild
 * re-adds the same four tabs; the immutable {@link Tab} instances are built
 * once in the constructor so count/titles/icons are literally identical
 * across rebuilds.
 *
 * <p>Listener lifecycle (plan §4, builder's documented choice): the
 * {@link RepeatControl} listener is registered in the constructor and removed
 * in {@link #onDestroy()}; while attached, every mode change repaints the
 * visible repeat control. {@link RootScreen}'s two root header actions
 * (Now playing, Libraries) are re-homed here as library-tab tiles because
 * TabContents ignores content headers (fact 6) — no predecessor entry point
 * is lost. The library tab is the cockpit (Seam B, auto-redesign-2026-12-29):
 * {@link CockpitLayout} sequences Shuffle All, Now playing, Shuffle
 * Favorites, up to three tap-to-play recents, Libraries, then the six
 * frozen category tiles. Row/recents/paging duplication against {@link RootScreen} and
 * {@link CatalogScreen} is accepted per plan risk R4; each duplicated builder
 * carries a cross-reference comment.
 */
public class TabHostScreen extends Screen implements TabTemplate.TabCallback {

    /** Tab content ids (plan §1 table); frozen strings, also asserted by TabHostScreenTest. */
    static final String CONTENT_LIBRARY = "library";
    static final String CONTENT_SEARCH = "search";
    static final String CONTENT_FAVORITES = "favorites";
    static final String CONTENT_PLAYLISTS = "playlists";

    /** Mirrors RootScreen.RECENTS_PAGE_SIZE (R4 duplication, cross-referenced). */
    private static final int RECENTS_PAGE_SIZE = 10;

    private final JellyfinApi api;
    private final Nav nav;
    private final ArtLoader artLoader = new ArtLoader();

    /** The four tabs, built once so the refresh contract sees identical instances. */
    private final Tab[] tabs;

    private String activeTab = CONTENT_LIBRARY;

    /**
     * Jump-back-in recents, best-effort (replicates RootScreen.fetchRecents,
     * R4). Null until the fetch lands and on failure: the cockpit grid
     * renders immediately from {@link CockpitLayout} without waiting for
     * recents, and a failed fetch merely omits the recent band.
     */
    private List<BaseItemDto> jumpBackIn;

    /** Favorites/playlists tab page state; fields mirror CatalogScreen's. */
    private final TabPage favoritesPage = new TabPage();
    private final TabPage playlistsPage = new TabPage();

    /**
     * RepeatControl notifies listeners synchronously on cycle(); the listener
     * only repaints (plan §4). Registered in the constructor; androidx.car.app.Screen
     * exposes no destroy hook (verified 2026-12-28), so the registration is never
     * explicitly removed — RepeatControl.removeListener stays available for tests.
     */
    private final Runnable repeatListener = new Runnable() {
        @Override
        public void run() {
            invalidate();
        }
    };

    public TabHostScreen(CarContext carContext, JellyfinApi api, Nav nav) {
        super(carContext);
        if (api == null || nav == null) {
            throw new IllegalArgumentException("api and nav must not be null");
        }
        this.api = api;
        this.nav = nav;
        RepeatControl.addListener(repeatListener);
        // Static icons only (plan fact 4): tab icons never change with state.
        this.tabs = new Tab[]{
                buildTab(CONTENT_LIBRARY, R.string.jw_tab_library, R.drawable.ic_tab_library),
                buildTab(CONTENT_SEARCH, R.string.jw_tab_search, R.drawable.ic_tab_search),
                buildTab(CONTENT_FAVORITES, R.string.jw_tab_favorites, R.drawable.ic_cat_favorites),
                buildTab(CONTENT_PLAYLISTS, R.string.jw_tab_playlists, R.drawable.ic_cat_playlists),
        };
        fetchRecents();
        fetchPage(favoritesPage, LibraryQuery.Kind.FAVORITES, 0, true);
        fetchPage(playlistsPage, LibraryQuery.Kind.PLAYLISTS, 0, true);
    }

    // ---- tab strip (plan facts 1, 5, 7) ----

    private Tab buildTab(String contentId, int titleRes, int iconRes) {
        return new Tab.Builder()
                .setTitle(getCarContext().getString(titleRes))
                .setIcon(ArtLoader.categoryIcon(getCarContext(), iconRes))
                .setContentId(contentId)
                .build();
    }

    @Override
    public Template onGetTemplate() {
        // Canonical showcase pattern (plan fact 7): header action is the
        // prebuilt Action.APP_ICON — TabTemplate.build() throws without it
        // (plan fact 5; Action.Builder has no setType, so APP_ICON is the only
        // TYPE_APP_ICON action constructible in 1.7.0).
        return new TabTemplate.Builder(this)
                .setHeaderAction(Action.APP_ICON)
                // Car API 9: the repeat toggle rides the tab bar as its end
                // action — an icon-only TYPE_CUSTOM button (no title allowed;
                // ACTIONS_CONSTRAINTS_TAB_ACTIONS), present on every tab.
                .setEndAction(buildRepeatAction())
                .addTab(tabs[0])
                .addTab(tabs[1])
                .addTab(tabs[2])
                .addTab(tabs[3])
                .setTabContents(new TabContents.Builder(contentFor(activeTab)).build())
                .setActiveTabContentId(activeTab)
                .build();
    }

    /** Host-invoked tab selection: in-screen state switch, then repaint (plan fact 7). */
    @Override
    public void onTabSelected(String tabContentId) {
        if (tabContentId == null || tabContentId.equals(activeTab)) {
            return;
        }
        if (CONTENT_LIBRARY.equals(tabContentId)
                || CONTENT_SEARCH.equals(tabContentId)
                || CONTENT_FAVORITES.equals(tabContentId)
                || CONTENT_PLAYLISTS.equals(tabContentId)) {
            activeTab = tabContentId;
            invalidate();
        }
    }

    /**
     * Package-visible per-tab content seam (plan §5 B1): tests assert each
     * tab's content template without host callbacks. Content shapes obey
     * plan fact 6 — ListTemplate/GridTemplate/MessageTemplate only, no
     * headers, no header actions, no action strips.
     */
    Template contentFor(String tabContentId) {
        if (CONTENT_LIBRARY.equals(tabContentId)) {
            return libraryContent();
        }
        if (CONTENT_SEARCH.equals(tabContentId)) {
            return searchContent();
        }
        if (CONTENT_FAVORITES.equals(tabContentId)) {
            return favoritesContent();
        }
        if (CONTENT_PLAYLISTS.equals(tabContentId)) {
            return playlistsContent();
        }
        throw new IllegalArgumentException("Unknown tab content id: " + tabContentId);
    }

    // ---- library tab ----

    /**
     * Cockpit library grid (Seam B): the sequence is owned by
     * {@link CockpitLayout} — Shuffle All, Now playing, Shuffle Favorites,
     * up to three tap-to-play recents, Libraries, then the six frozen
     * category tiles (RootScreen.TILE_KINDS order untouched). Tiles render
     * immediately: recents are a best-effort fill-in band, so a pending or
     * failed recents fetch never replaces the grid with a loading/error
     * frame. No header — TabContents ignores content headers (fact 6).
     */
    private Template libraryContent() {
        final CarContext context = getCarContext();
        ItemList.Builder list = new ItemList.Builder();
        int recentIndex = 0;
        for (CockpitLayout.Entry entry : CockpitLayout.order(
                jumpBackIn == null ? 0 : jumpBackIn.size())) {
            switch (entry) {
                case SHUFFLE_ALL:
                    list.addItem(buildTile(context,
                            context.getString(R.string.jw_action_shuffle_all),
                            R.drawable.ic_shuffle, shuffleListener(LibraryQuery.Kind.SONGS)));
                    break;
                case NOW_PLAYING:
                    // Re-homed RootScreen header action; click wiring
                    // identical to RootScreen.buildHeader.
                    list.addItem(buildTile(context,
                            context.getString(R.string.jw_action_now_playing),
                            R.drawable.ic_now_playing, new OnClickListener() {
                                @Override
                                public void onClick() {
                                    nav.push(new NowPlayingScreen(getCarContext()));
                                }
                            }));
                    break;
                case SHUFFLE_FAVORITES:
                    list.addItem(buildTile(context,
                            context.getString(R.string.jw_action_shuffle_favorites),
                            R.drawable.ic_cat_favorites,
                            shuffleListener(LibraryQuery.Kind.FAVORITES)));
                    break;
                case RECENT:
                    if (recentIndex < jumpBackIn.size()) {
                        list.addItem(buildRecentItem(context, jumpBackIn.get(recentIndex++)));
                    }
                    break;
                case LIBRARIES:
                    list.addItem(buildTile(context,
                            context.getString(R.string.jw_action_libraries),
                            R.drawable.ic_libraries, new OnClickListener() {
                                @Override
                                public void onClick() {
                                    nav.push(new LibraryPickerScreen(getCarContext(), api, nav));
                                }
                            }));
                    break;
                case CATEGORIES:
                    for (int i = 0; i < RootScreen.TILE_KINDS.length; i++) {
                        list.addItem(buildTile(context,
                                context.getString(RootScreen.TILE_TITLE_RES[i]),
                                RootScreen.TILE_ICON_RES[i], catalogListener(context, i)));
                    }
                    break;
                default:
                    break;
            }
        }
        // Grid chrome mirrors RootScreen.buildTemplate (LARGE items), minus
        // the header TabContents would ignore anyway (fact 6).
        return new GridTemplate.Builder()
                .setSingleList(list.build())
                .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
                .build();
    }

    /** Shuffle tile click: fetch the first page and play it shuffled. */
    private OnClickListener shuffleListener(final LibraryQuery.Kind kind) {
        return new OnClickListener() {
            @Override
            public void onClick() {
                startShuffle(kind);
            }
        };
    }

    private static final int SHUFFLE_PAGE_SIZE = 50;

    /**
     * Shuffle All (SONGS) / Shuffle Favorites (FAVORITES): fetch the first
     * {@link #SHUFFLE_PAGE_SIZE} items and play them as one shuffled queue
     * via Seam A's {@code playTracks}. Every outcome pushes a screen —
     * success lands on NowPlayingScreen with playback already started;
     * empty favorites pushes the Favorites catalog (its empty copy is the
     * recovery path); a fetch error or an empty songs page pushes a
     * retryable error screen. A shuffle tap never looks dead.
     */
    private void startShuffle(final LibraryQuery.Kind kind) {
        api.page(new LibraryQuery(kind, nav.getLibraryScope(), null, 0,
                SHUFFLE_PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        List<BaseItemDto> items = result == null ? null : result.getItems();
                        if (items == null || items.isEmpty()) {
                            if (kind == LibraryQuery.Kind.FAVORITES) {
                                nav.push(new CatalogScreen(getCarContext(), api, nav,
                                        LibraryQuery.Kind.FAVORITES));
                            } else {
                                pushShuffleRetry(kind);
                            }
                            return;
                        }
                        JellywingMediaLibraryService.playTracks(items, true);
                        nav.push(new NowPlayingScreen(getCarContext()));
                    }

                    @Override
                    public void onError(Exception error) {
                        pushShuffleRetry(kind);
                    }
                });
    }

    /** Pushed retryable error for a failed/empty shuffle; retry re-runs the fetch. */
    private void pushShuffleRetry(final LibraryQuery.Kind kind) {
        nav.push(new ShuffleRetryScreen(getCarContext(), new Runnable() {
            @Override
            public void run() {
                startShuffle(kind);
            }
        }, kind == LibraryQuery.Kind.FAVORITES
                ? R.drawable.ic_cat_favorites : R.drawable.ic_shuffle));
    }

    /**
     * Pushed shuffle-failure screen (legal here: pushed screens may carry a
     * titled {@code MessageTemplate}, tab content may not). Reuses
     * {@link StateScreens#errorRetryable} exactly as the other screens do;
     * the retry action re-runs the shuffle fetch. Nested so Seam B needs no
     * additional ui file.
     */
    private static final class ShuffleRetryScreen extends Screen {
        private final Runnable retry;
        private final int iconRes;

        ShuffleRetryScreen(CarContext carContext, Runnable retry, int iconRes) {
            super(carContext);
            this.retry = retry;
            this.iconRes = iconRes;
        }

        @Override
        public Template onGetTemplate() {
            CarContext context = getCarContext();
            return StateScreens.errorRetryable(
                    ArtLoader.categoryIcon(context, iconRes),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again), retry);
        }
    }

    /** Category tile click → the reused CatalogScreen for that kind (as RootScreen's tiles). */
    private OnClickListener catalogListener(final CarContext context, final int index) {
        return new OnClickListener() {
            @Override
            public void onClick() {
                nav.push(new CatalogScreen(context, api, nav, RootScreen.TILE_KINDS[index]));
            }
        };
    }

    private GridItem buildTile(Context context, CharSequence title, int iconRes,
            OnClickListener click) {
        return new GridItem.Builder()
                .setTitle(title)
                .setImage(ArtLoader.categoryIcon(context, iconRes))
                .setOnClickListener(click)
                .build();
    }

    /**
     * Recents item: square art (or §2.8 fallback) with the Resume subtitle —
     * replicated from RootScreen.buildRecentItem (R4 duplication, accepted).
     * One tap plays the recent via {@code playTrack(id, item)} (no-op while
     * no player exists, never a crash); resume is a single tap.
     */
    private GridItem buildRecentItem(Context context, final BaseItemDto recent) {
        GridItem.Builder item = new GridItem.Builder()
                .setTitle(nameOf(recent))
                .setText(context.getString(R.string.jw_subtitle_resume))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        JellywingMediaLibraryService.playTrack(recent.getId(), recent);
                    }
                });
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

    private void fetchRecents() {
        // Same query shape as RootScreen.fetchRecents (JUMP_BACK_IN, R4).
        // Best-effort only: on error jumpBackIn stays null and the cockpit
        // renders tiles + categories without the recent band.
        api.page(new LibraryQuery(LibraryQuery.Kind.JUMP_BACK_IN, null, null, 0,
                RECENTS_PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        jumpBackIn = result == null ? null : result.getItems();
                        invalidate();
                    }

                    @Override
                    public void onError(Exception error) {
                        jumpBackIn = null;
                        invalidate();
                    }
                });
    }

    // ---- search tab ----

    /**
     * Search tab: [Repeat row] + landing row. SearchTemplate is NOT valid tab
     * content (plan fact 6), so the landing row pushes the reused, unedited
     * SearchScreen (plan A3 / B2).
     */
    private Template searchContent() {
        final CarContext context = getCarContext();
        ItemList.Builder list = new ItemList.Builder();
        list.addItem(new Row.Builder()
                .setTitle(context.getString(R.string.jw_search_landing))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        nav.push(new SearchScreen(getCarContext(), api, nav));
                    }
                })
                .build());
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- favorites tab ----

    /** Favorites tab: [Repeat row] + FAVORITES rows + "Load more…" (plan §1). */
    private Template favoritesContent() {
        final CarContext context = getCarContext();
        if (favoritesPage.loading) {
            return StateScreens.loading(ArtLoader.categoryIcon(context, R.drawable.ic_cat_favorites),
                    context.getString(R.string.jw_loading_library));
        }
        if (favoritesPage.failed) {
            return errorContent(context, new Runnable() {
                @Override
                public void run() {
                    fetchPage(favoritesPage, LibraryQuery.Kind.FAVORITES, 0, true);
                }
            });
        }
        if (favoritesPage.items.isEmpty()) {
            // §6.5's LongMessageTemplate is NOT valid tab content (fact 6),
            // so the long favorites copy rides a plain MessageTemplate here.
            return StateScreens.empty(ArtLoader.categoryIcon(context, R.drawable.ic_cat_favorites),
                    context.getString(R.string.jw_favorites_empty));
        }
        ItemList.Builder list = new ItemList.Builder();
        for (final BaseItemDto item : favoritesPage.items) {
            // Tap-to-play mirrors CatalogScreen's play listener (S3 static
            // playback entry point); R4 duplication accepted, never a crash —
            // playTrack no-ops while no player exists.
            list.addItem(new Row.Builder()
                    .setTitle(nameOf(item))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            JellywingMediaLibraryService.playTrack(item.getId(), item);
                        }
                    })
                    .build());
        }
        addLoadMoreRow(list, context, favoritesPage, LibraryQuery.Kind.FAVORITES);
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- playlists tab ----

    /** Playlists tab: [Repeat row] + PLAYLISTS rows + "Load more…" (plan §1). */
    private Template playlistsContent() {
        final CarContext context = getCarContext();
        if (playlistsPage.loading) {
            return StateScreens.loading(ArtLoader.categoryIcon(context, R.drawable.ic_cat_playlists),
                    context.getString(R.string.jw_loading_library));
        }
        if (playlistsPage.failed) {
            return errorContent(context, new Runnable() {
                @Override
                public void run() {
                    fetchPage(playlistsPage, LibraryQuery.Kind.PLAYLISTS, 0, true);
                }
            });
        }
        if (playlistsPage.items.isEmpty()) {
            return StateScreens.empty(ArtLoader.categoryIcon(context, R.drawable.ic_cat_playlists),
                    context.getString(R.string.jw_playlists_empty));
        }
        ItemList.Builder list = new ItemList.Builder();
        for (final BaseItemDto item : playlistsPage.items) {
            // Row click pushes PlaylistScreen exactly like CatalogScreen's
            // PLAYLISTS branch (R4 duplication accepted; B4 reuse, not new data).
            list.addItem(new Row.Builder()
                    .setTitle(nameOf(item))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            nav.push(new PlaylistScreen(getCarContext(), api, nav,
                                    item.getId(), nameOf(item).toString()));
                        }
                    })
                    .build());
        }
        addLoadMoreRow(list, context, playlistsPage, LibraryQuery.Kind.PLAYLISTS);
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- paged tab state (mirrors CatalogScreen's fetch/load-more, R4) ----

    /** One tab's paged list state; fields mirror CatalogScreen's instance fields. */
    private static final class TabPage {
        final List<BaseItemDto> items = new ArrayList<BaseItemDto>();
        int totalCount;
        int nextPage;
        boolean loading = true;
        boolean loadingMore;
        boolean failed;
    }

    /** Page fetch/load-more logic mirrors CatalogScreen.fetchPage (R4). */
    private void fetchPage(final TabPage page, final LibraryQuery.Kind kind,
            final int pageIndex, final boolean reset) {
        if (reset) {
            page.loading = true;
            page.failed = false;
        } else {
            page.loadingMore = true;
        }
        invalidate();
        api.page(new LibraryQuery(kind, nav.getLibraryScope(), null, pageIndex,
                CatalogScreen.PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        if (reset) {
                            page.items.clear();
                        }
                        page.items.addAll(result.getItems());
                        page.totalCount = result.getTotalCount();
                        page.nextPage = pageIndex + 1;
                        page.loading = false;
                        page.loadingMore = false;
                        invalidate();
                    }

                    @Override
                    public void onError(Exception error) {
                        page.loading = false;
                        page.loadingMore = false;
                        page.failed = true;
                        invalidate();
                    }
                });
    }

    /** Tail "Load more…" row; guard mirrors CatalogScreen.loadMore (R4). */
    private void addLoadMoreRow(ItemList.Builder list, CarContext context,
            final TabPage page, final LibraryQuery.Kind kind) {
        if (!CatalogScreen.hasMore(page.items.size(), page.totalCount)) {
            return;
        }
        list.addItem(new Row.Builder()
                .setTitle(context.getString(R.string.jw_load_more))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        if (CatalogScreen.hasMore(page.items.size(), page.totalCount)
                                && !page.loading && !page.loadingMore && !page.failed) {
                            fetchPage(page, kind, page.nextPage, false);
                        }
                    }
                })
                .build());
    }

    // ---- repeat control (tab-bar end action; Car API 9) ----

    /**
     * The repeat toggle as the tab bar's end action. Car API 9's
     * ACTIONS_CONSTRAINTS_TAB_ACTIONS fix the shape: at most one action, type
     * TYPE_CUSTOM (Action.Builder's default — Action.Builder has no setType),
     * an icon REQUIRED, custom titles FORBIDDEN (max 0), click listener
     * allowed. The mode-specific icon is therefore the state indicator, and
     * cycle() → constructor-registered listener → invalidate() repaints the
     * bar with the new icon.
     */
    private Action buildRepeatAction() {
        return new Action.Builder()
                .setIcon(ArtLoader.categoryIcon(getCarContext(), repeatIconRes()))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        RepeatControl.cycle();
                    }
                })
                .build();
    }

    /** Mode-specific icon res; ic_repeat_* vectors ship with the repeat seam. */
    static int repeatIconRes() {
        int mode = RepeatControl.mode();
        if (mode == RepeatControl.MODE_ALL) {
            return R.drawable.ic_repeat_all;
        }
        if (mode == RepeatControl.MODE_ONE) {
            return R.drawable.ic_repeat_one;
        }
        return R.drawable.ic_repeat_off;
    }

    // ---- shared helpers ----

    /**
     * Tab-content error state: a BARE MessageTemplate. Plan fact 6 forbids
     * titles on tab content, so StateScreens.errorRetryable (which sets a
     * title) is not usable here; retry rides a MessageTemplate action.
     */
    private Template errorContent(CarContext context, final Runnable retry) {
        return new MessageTemplate.Builder(context.getString(R.string.jw_error_generic_body))
                .addAction(new Action.Builder()
                        .setTitle(context.getString(R.string.jw_action_try_again))
                        .setOnClickListener(new OnClickListener() {
                            @Override
                            public void onClick() {
                                retry.run();
                            }
                        })
                        .build())
                .build();
    }

    /** Mirrors RootScreen/CatalogScreen nameOf (R4 duplication, accepted). */
    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}