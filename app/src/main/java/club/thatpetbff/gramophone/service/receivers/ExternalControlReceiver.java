/*
 * Copyright (C) 2007 The Android Open Source Project Licensed under the Apache
 * License, Version 2.0 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0 Unless required by applicable law
 * or agreed to in writing, software distributed under the License is
 * distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language
 * governing permissions and limitations under the License.
 */

package club.thatpetbff.gramophone.service.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import club.thatpetbff.gramophone.service.MusicService;
import club.thatpetbff.gramophone.util.MusicUtil;

/**
 * Lets something outside the app favorite the song that is playing - a voice assistant
 * front end, a task runner, anything that can send an explicit broadcast.
 *
 * <h2>Why a broadcast at all</h2>
 * The alternative was to drive the player's own heart button through an accessibility
 * service, which is both fragile (it needs the screen on and unlocked, and the button
 * renders icon-only) and slow (it waits out a 60 s watchdog whenever it declines to act).
 * Favoriting from the outside by calling the media API directly is no good either: while
 * a song is the playing item the server rewrites its whole user-data row from the session
 * snapshot on every playback report, so a write that did not come from the playing client
 * is undone within seconds. This receiver keeps the write inside the player, where
 * {@link MusicUtil#setFavorite} arms that suppression, and needs no screen at all.
 *
 * <h2>Why not a media key</h2>
 * Android has no favorite keycode at all - {@code KeyEvent} stops at play/pause/next/
 * previous/stop - so a headset or remote cannot be the trigger, and the media session's
 * custom-action route needs the caller to be a notification-listening media controller,
 * which a task runner is not. An explicit broadcast is the only thing an ordinary app on
 * the device can send. (A {@code MediaSessionCompat} custom action would additionally make
 * the command visible to car head units; worth doing if anyone ever asks for that.)
 *
 * <h2>Security posture</h2>
 * Exported on purpose. The callers that matter (a task runner, an assistant) are ordinary
 * apps and cannot be granted a custom permission, so there is nothing to check beyond the
 * action itself. Blast radius is deliberately tiny: it can only move the favorite flag of
 * the song the already-logged-in user is playing right now, it authenticates nothing, reads
 * nothing, and does nothing whatsoever when the music service is not running.
 *
 * <p>Delete is the exception to "tiny": {@link MusicService#ACTION_DELETE_LIBRARY} removes
 * the playing item's file from the server for every client. It rides this receiver anyway
 * because that is where the phone-only trigger has to live, but it is the reason to keep the
 * component explicit and the action name off anything a third party can reach.
 */
public class ExternalControlReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, final Intent intent) {
        final String action = intent.getAction();
        if (!MusicService.ACTION_FAVORITE.equals(action)
                && !MusicService.ACTION_TOGGLE_FAVORITE.equals(action)
                && !MusicService.ACTION_DELETE_LIBRARY.equals(action)) {
            return;
        }

        final Intent service = new Intent(context, MusicService.class);
        service.setAction(action);
        try {
            context.startService(service);
        } catch (IllegalStateException e) {
            // The service only runs while playing, so a refused background start means there
            // is no current song to favorite. Nothing to recover from.
            Log.i(MusicUtil.FAVORITE_LOG, action + ": dropped, music service is not running");
        }
    }
}
