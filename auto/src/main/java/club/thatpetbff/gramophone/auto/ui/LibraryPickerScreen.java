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
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * Library browser (design spec §3.2): one row per server library. Selecting
 * one sets the parentId scope on {@link Nav} and pops back to the root; the
 * scope then scopes every catalog query for the session. Libraries have no
 * art, so rows ship the §2.8 generic gradient placeholder.
 */
public class LibraryPickerScreen extends Screen {

    private static final int PAGE_SIZE = 100;

    private final JellyfinApi api;
    private final Nav nav;

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> libraries;

    public LibraryPickerScreen(CarContext carContext, JellyfinApi api, Nav nav) {
        super(carContext);
        if (api == null || nav == null) {
            throw new IllegalArgumentException("api and nav must not be null");
        }
        this.api = api;
        this.nav = nav;
        fetch();
    }

    private void fetch() {
        loading = true;
        failed = false;
        api.page(new LibraryQuery(LibraryQuery.Kind.LIBRARIES, null, null, 0, PAGE_SIZE,
                LibraryQuery.Sort.NAME), new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                libraries = result.getItems();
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
                            fetch();
                        }
                    });
        }
        if (libraries == null || libraries.isEmpty()) {
            return StateScreens.empty(stateIcon(context),
                    context.getString(R.string.jw_libraries_empty));
        }

        ItemList.Builder items = new ItemList.Builder();
        for (final BaseItemDto library : libraries) {
            items.addItem(new Row.Builder()
                    .setTitle(nameOf(library))
                    .setImage(ArtLoader.placeholderIcon(context, false))
                    .setOnClickListener(new androidx.car.app.model.OnClickListener() {
                        @Override
                        public void onClick() {
                            nav.setLibraryScope(library.getId());
                            nav.popToRoot();
                        }
                    })
                    .build());
        }
        return new ListTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(context.getString(R.string.jw_action_libraries))
                        .build())
                .setSingleList(items.build())
                .build();
    }

    private androidx.car.app.model.CarIcon stateIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_app_attribution);
    }

    private static CharSequence nameOf(BaseItemDto library) {
        String name = library.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}