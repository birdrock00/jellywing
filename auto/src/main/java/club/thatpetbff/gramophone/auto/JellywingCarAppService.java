/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto;

import android.content.Intent;

import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.validation.HostValidator;

import club.thatpetbff.gramophone.auto.auth.StubApiSelector;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.ui.Nav;
import club.thatpetbff.gramophone.auto.ui.RootScreen;
import club.thatpetbff.gramophone.auto.ui.TabHostScreen;

/**
 * Android Auto entry service (ADJ-5): hosts the car template UI supplied by
 * S1/S2. No I/O happens here — the session wires the catalog seam
 * ({@link StubApiSelector}) into {@link RootScreen} and a {@link Nav} over the
 * framework-registered {@link ScreenManager}.
 *
 * <p>Host validator is {@code ALLOW_ALL_HOSTS_VALIDATOR} for development; the
 * package is {@code androidx.car.app.validation} (1.7.0).
 */
public class JellywingCarAppService extends CarAppService {

    @Override
    public HostValidator createHostValidator() {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
    }

    @Override
    public Session onCreateSession() {
        return new Session() {
            @Override
            public Screen onCreateScreen(Intent intent) {
                CarContext ctx = getCarContext();
                JellyfinApi api = StubApiSelector.select();
                ScreenManager screenManager = ctx.getCarService(ScreenManager.class);
                if (screenManager == null) {
                    // Nav rejects a null manager; the documented fallback
                    // (Screen.getScreenManager() from the first attached screen)
                    // cannot be reached without one, so fail fast and loudly.
                    throw new IllegalStateException(
                            "ScreenManager service is unavailable on this head unit");
                }
                Nav nav = new Nav(screenManager);
                // jellywing-auto-bottombar: the session root is the four-tab
                // host; RootScreen is superseded (retained for its test seams).
                return new TabHostScreen(ctx, api, nav);
            }
        };
    }
}