/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.LongMessageTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Template;

/**
 * Loading / empty / error template factories (design spec §3.9). 1.7.0 has no
 * EmptyTemplate or LoadingTemplate, so every screen renders these instead of a
 * blank frame.
 *
 * <p>Pure JVM by contract: strings (resolved from resources by the caller) and
 * {@link CarIcon}s are passed in, so {@code TemplateFactoryTest} can assert the
 * composition without a {@code CarContext}.
 */
public final class StateScreens {

    private StateScreens() {
    }

    /**
     * First-load state for a screen that will then render real content.
     * {@code icon} is the screen's category vector; {@code message} is the
     * per-screen loading copy.
     */
    public static Template loading(CarIcon icon, CharSequence message) {
        return new MessageTemplate.Builder(message)
                .setLoading(true)
                .setIcon(icon)
                .build();
    }

    /**
     * Short empty state (one-line copy, e.g. "No albums yet."). {@code icon} is
     * the screen's category vector.
     */
    public static Template empty(CarIcon icon, CharSequence message) {
        return new MessageTemplate.Builder(message)
                .setIcon(icon)
                .build();
    }

    /**
     * Long empty state for copy that exceeds one line (design spec §6.5);
     * rendered with {@link LongMessageTemplate}.
     */
    public static Template emptyLongMessage(CharSequence message) {
        return new LongMessageTemplate.Builder(message).build();
    }

    /**
     * Retryable error state: short body copy plus a retry {@link Action} whose
     * label is {@code retryLabel} (the resolved "Try again" string). The retry
     * listener re-runs the screen's fetch; the screen re-renders in place.
     */
    public static Template errorRetryable(CarIcon icon, CharSequence title, CharSequence body,
            CharSequence retryLabel, Runnable retry) {
        MessageTemplate.Builder builder = new MessageTemplate.Builder(body)
                .setTitle(title)
                .setIcon(icon)
                .addAction(new Action.Builder().setTitle(retryLabel)
                        .setOnClickListener(wrap(retry))
                        .build());
        return builder.build();
    }

    /**
     * Non-retryable error state (auth expiry): its own copy, deliberately NO
     * retry action — retrying a dead session is a lie (design spec §3.9).
     */
    public static Template errorAuthExpired(CarIcon icon, CharSequence title, CharSequence body) {
        return new MessageTemplate.Builder(body)
                .setTitle(title)
                .setIcon(icon)
                .build();
    }

    private static OnClickListener wrap(final Runnable retry) {
        return new OnClickListener() {
            @Override
            public void onClick() {
                retry.run();
            }
        };
    }
}