/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Template;

import club.thatpetbff.gramophone.auto.R;

/**
 * Now playing (design spec §5): a THIN {@link MediaPlaybackTemplate} — the
 * host renders the native transport UI from the MediaLibrarySession state.
 * S2 creates NO player and NO session; S3's MediaLibraryService owns them and
 * the host paints from them. This screen supplies the template + header only.
 *
 * <p>Requires the androidx.car.app.MEDIA_TEMPLATES permission (S1 manifest)
 * and minCarApiLevel 8 (S1 manifest meta-data).
 */
public class NowPlayingScreen extends Screen {

    public NowPlayingScreen(CarContext carContext) {
        super(carContext);
    }

    /**
     * Builds the now-playing {@link MediaPlaybackTemplate}. Pure JVM by
     * contract (plan A5): the caller resolves the header title and passes it
     * in, so {@code TemplateFactoryTest} can assert the composition without a
     * {@code CarContext} — the same pattern {@link StateScreens} uses for the
     * loading/empty/error frames.
     */
    static Template buildTemplate(CharSequence headerTitle) {
        return new MediaPlaybackTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(headerTitle)
                        .build())
                .build();
    }

    /**
     * Same template as {@link #buildTemplate(CharSequence)} plus an end
     * header action for the queue. The caller resolves both titles and
     * supplies the click listener, keeping this seam pure JVM: the
     * single-argument overload and its test stay untouched.
     */
    static Template buildTemplate(CharSequence headerTitle, CharSequence upNextTitle,
            OnClickListener onUpNext) {
        Header.Builder header = new Header.Builder().setTitle(headerTitle);
        if (onUpNext != null) {
            header.addEndHeaderAction(new Action.Builder()
                    .setTitle(upNextTitle)
                    .setOnClickListener(onUpNext)
                    .build());
        }
        return new MediaPlaybackTemplate.Builder()
                .setHeader(header.build())
                .build();
    }

    @Override
    public Template onGetTemplate() {
        final CarContext context = getCarContext();
        // No Nav is passed to this screen's constructor at its existing
        // call sites, so the Up next action pushes via the CarContext
        // ScreenManager directly.
        return buildTemplate(context.getString(R.string.jw_root_header),
                context.getString(R.string.jw_up_next),
                new OnClickListener() {
                    @Override
                    public void onClick() {
                        context.getCarService(ScreenManager.class)
                                .push(new QueueScreen(context));
                    }
                });
    }
}
