/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.car.app.model.Badge;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;

import com.bumptech.glide.Glide;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.auth.Credentials;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Async cover-art loading (design spec §3): Glide fetch off the main thread,
 * small LRU of decoded {@link CarIcon}s, and a main-thread completion callback
 * so the calling screen can {@code invalidate()}. A miss or failure degrades to
 * the §2.8 generated gradient placeholder — never to a blank frame.
 *
 * <p>Also owns the icon-tint infrastructure the screens share: the single
 * accent tint target (design spec §1.4), the category-vector tinting helper,
 * the favorites heart badge, and the placeholder gradients.
 */
public final class ArtLoader {

    /** The one accent, jw_accent #00A4DC (design spec §1.2/§1.4). */
    public static final CarColor ACCENT = CarColor.createCustom(0xFF00A4DC, 0xFF00A4DC);

    /** jw_accent_bright #52BCF0 — generated genre cover top stop (§1.2). */
    private static final int GENRE_GRADIENT_TOP = 0xFF52BCF0;
    /** jw_surface_elevated #1A212B — generated genre cover bottom stop. */
    private static final int GENRE_GRADIENT_BOTTOM = 0xFF1A212B;
    /** jw_surface_divider #2A3340 — generic fallback cover top stop. */
    private static final int GENERIC_GRADIENT_TOP = 0xFF2A3340;
    /** jw_surface_base #0E1116 — generic fallback cover bottom stop. */
    private static final int GENERIC_GRADIENT_BOTTOM = 0xFF0E1116;

    private static final int ART_PX = 512;
    private static final int MAX_CACHE_ITEMS = 48;

    private final LruCache<String, CarIcon> cache =
            new LruCache<String, CarIcon>(MAX_CACHE_ITEMS);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<String> inFlight = Collections.synchronizedSet(new HashSet<String>());

    /** Cached art for {@code url}, or null when not loaded yet. */
    public CarIcon peek(String url) {
        return url == null ? null : cache.get(url);
    }

    /**
     * Fetch {@code url} off the main thread and cache the result; {@code
     * onLoaded} always runs on the main thread (success, miss, or failure) so
     * the screen can repaint. Never blocks the caller.
     */
    public void load(final Context context, final String url, final Runnable onLoaded) {
        if (url == null || url.isEmpty() || cache.get(url) != null) {
            onLoaded.run();
            return;
        }
        if (!inFlight.add(url)) {
            // Already fetching; the in-flight completion invalidates the screen.
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Drawable drawable = Glide.with(context.getApplicationContext())
                            .load(Uri.parse(url))
                            .submit(ART_PX, ART_PX)
                            .get();
                    if (drawable instanceof BitmapDrawable) {
                        cache.put(url, new CarIcon.Builder(
                                IconCompat.createWithBitmap(((BitmapDrawable) drawable).getBitmap()))
                                .build());
                    }
                } catch (Exception e) {
                    // Degrade to the §2.8 placeholder; the screen keeps its fallback art.
                } finally {
                    inFlight.remove(url);
                }
                mainHandler.post(onLoaded);
            }
        });
    }

    /**
     * The server URL from the host façade, or null when the host is
     * unavailable (stub mode / tests). Never hardcoded (order guardrail);
     * art URLs resolve to the §2.8 placeholder when this is null.
     */
    public static String safeServerUrl() {
        try {
            return Credentials.serverUrl();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /** Category vector tinted with the single accent (design spec §1.4). */
    public static CarIcon categoryIcon(Context context, int drawableRes) {
        return new CarIcon.Builder(IconCompat.createWithResource(context, drawableRes))
                .setTint(ACCENT)
                .build();
    }

    /**
     * Favorites heart badge (design spec §6.1): the §2.6 heart path tinted
     * with the accent. Badge.Builder has no setIconTint in 1.7.0 — the tint
     * lives on the CarIcon.
     */
    public static Badge favoriteBadge(Context context) {
        CarIcon heart = new CarIcon.Builder(
                IconCompat.createWithResource(context, R.drawable.ic_cat_favorites))
                .setTint(ACCENT)
                .build();
        return new Badge.Builder().setIcon(heart).build();
    }

    /**
     * §2.8 generated placeholder cover: bright vertical gradient for genres,
     * dark gradient for the generic fallback. Fixed-color image, so host theme
     * cannot wash it out.
     */
    public static CarIcon placeholderIcon(Context context, boolean genre) {
        int[] colors = genre
                ? new int[]{GENRE_GRADIENT_TOP, GENRE_GRADIENT_BOTTOM}
                : new int[]{GENERIC_GRADIENT_TOP, GENERIC_GRADIENT_BOTTOM};
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        gradient.setBounds(0, 0, ART_PX, ART_PX);
        Bitmap bitmap = Bitmap.createBitmap(ART_PX, ART_PX, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        gradient.draw(canvas);
        return new CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build();
    }
}