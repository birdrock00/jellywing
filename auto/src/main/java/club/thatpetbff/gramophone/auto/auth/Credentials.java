/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.auth;

import org.jellyfin.apiclient.interaction.ApiClient;

import java.lang.reflect.Method;

/**
 * Thin façade over the :app credential plumbing (ADJ-3): the same server the
 * phone app uses, reached through the host's {@code App.ensureAuthenticatedApiClient()},
 * {@code App.getApiClient()} and {@code PreferenceUtil} (keys {@code server} /
 * {@code user}). This class NEVER stores or logs tokens; it only hands out the
 * already-authenticated client and the non-secret server/user values.
 *
 * <p>Why reflection: Option A wires the dependency :app → :auto (the library
 * merges into the app APK), so :auto CANNOT import :app classes at compile
 * time — a direct import would be a circular project dependency (orchestrator
 * adjudication 2026-12-15). The host classes are guaranteed present at runtime
 * in the merged APK, so this façade resolves them reflectively. Per the
 * adjudication, ALL host-app reflection lives in THIS file — no other :auto
 * source may import, reference, or reflect {@code club.thatpetbff.gramophone.*}.
 *
 * <p>Fail-fast contract: if the host class or a method is absent, callers get
 * an {@link IllegalStateException} naming what is missing and that live mode
 * requires the Jellywing host app merged into the APK — never a raw
 * ClassNotFoundException/NPE. Targets are validated once (Class.forName +
 * getMethod) and the {@link Method} objects are cached.
 *
 * <p>Uses classic reflection rather than {@code java.lang.invoke.MethodHandle}:
 * D8 rejects MethodHandle.invoke/invokeExact below API 26 and this module's
 * minSdk is 23.
 */
public final class Credentials {

    private static final String APP_CLASS_NAME = "club.thatpetbff.gramophone.App";
    private static final String PREFERENCE_UTIL_CLASS_NAME = "club.thatpetbff.gramophone.util.PreferenceUtil";
    private static final String HOST_REQUIREMENT =
            "live mode requires the Jellywing host app merged into the APK (:app depends on :auto, not vice versa)";

    private static volatile boolean initialized;
    private static Method ensureAuthenticatedApiClient;
    private static Method getApiClient;
    private static Method getAppInstance;
    private static Method preferenceUtilGetInstance;
    private static Method preferenceUtilGetServer;

    private Credentials() {
    }

    /**
     * The shared, rehydrated {@link ApiClient}. Rehydrates the in-memory client
     * from saved credentials first (no network I/O), then returns it.
     *
     * @throws IllegalStateException when the host app is absent or the user is
     *         not signed in.
     */
    public static ApiClient requireApiClient() {
        init();
        try {
            ensureAuthenticatedApiClient.invoke(null);
            Object client = getApiClient.invoke(null);
            if (client == null) {
                throw new IllegalStateException("Not signed in to Jellyfin; open the phone app first");
            }
            return (ApiClient) client;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to reach the Jellywing host ApiClient: " + t, t);
        }
    }

    /** The configured server URL (never hardcoded; comes from :app preferences). */
    public static String serverUrl() {
        init();
        try {
            Object app = getAppInstance.invoke(null);
            Object preferences = preferenceUtilGetInstance.invoke(null, app);
            return (String) preferenceUtilGetServer.invoke(preferences);
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to read the Jellyfin server URL from host preferences: " + t, t);
        }
    }

    /** Current user id, or null when signed out / host unavailable. */
    public static String userId() {
        try {
            return requireApiClient().getCurrentUserId();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /** True when the host app classes are reachable (never throws). */
    public static boolean isHostAvailable() {
        try {
            init();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private static synchronized void init() {
        if (initialized) {
            return;
        }
        try {
            Class<?> appClass = Class.forName(APP_CLASS_NAME);
            Class<?> preferenceUtilClass = Class.forName(PREFERENCE_UTIL_CLASS_NAME);
            Class<?> apiClientClass = Class.forName(ApiClient.class.getName());

            ensureAuthenticatedApiClient = requireMethod(appClass, "ensureAuthenticatedApiClient");
            getApiClient = requireMethod(appClass, "getApiClient");
            getAppInstance = requireMethod(appClass, "getInstance");
            preferenceUtilGetInstance = requireMethod(preferenceUtilClass, "getInstance",
                    android.content.Context.class);
            preferenceUtilGetServer = requireMethod(preferenceUtilClass, "getServer");

            initialized = true;
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Jellywing host app classes are missing (" + e.getMessage()
                    + "); " + HOST_REQUIREMENT, e);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Jellywing host app API changed; missing method " + e.getMessage()
                    + "; " + HOST_REQUIREMENT, e);
        } catch (Throwable t) {
            throw new IllegalStateException("Could not initialize the Jellywing host façade: " + t
                    + "; " + HOST_REQUIREMENT, t);
        }
    }

    private static Method requireMethod(Class<?> owner, String name, Class<?>... parameters)
            throws NoSuchMethodException {
        return owner.getMethod(name, parameters);
    }
}