package club.thatpetbff.gramophone.service;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.app.Service;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.Process;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.media3.common.Player;

import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import club.thatpetbff.gramophone.App;
import club.thatpetbff.gramophone.BuildConfig;
import club.thatpetbff.gramophone.R;
import club.thatpetbff.gramophone.glide.BlurTransformation;
import club.thatpetbff.gramophone.glide.CustomGlideRequest;
import club.thatpetbff.gramophone.model.Playlist;
import club.thatpetbff.gramophone.model.Song;
import club.thatpetbff.gramophone.service.notifications.PlayingNotification;
import club.thatpetbff.gramophone.service.notifications.PlayingNotificationMarshmallow;
import club.thatpetbff.gramophone.service.notifications.PlayingNotificationNougat;
import club.thatpetbff.gramophone.service.playback.LocalPlayer;
import club.thatpetbff.gramophone.service.playback.Playback;
import club.thatpetbff.gramophone.service.playback.PlaybackListener;
import club.thatpetbff.gramophone.service.receivers.MediaButtonIntentReceiver;
import club.thatpetbff.gramophone.util.LibraryDeleteUtil;
import club.thatpetbff.gramophone.util.MusicUtil;
import club.thatpetbff.gramophone.util.PreferenceUtil;
import club.thatpetbff.gramophone.util.Util;
import club.thatpetbff.gramophone.views.widgets.AppWidgetAlbum;
import club.thatpetbff.gramophone.views.widgets.AppWidgetCard;
import club.thatpetbff.gramophone.views.widgets.AppWidgetClassic;

import org.jellyfin.apiclient.interaction.EmptyResponse;
import org.jellyfin.apiclient.interaction.Response;
import org.jellyfin.apiclient.model.session.PlaybackProgressInfo;
import org.jellyfin.apiclient.model.session.PlaybackStartInfo;
import org.jellyfin.apiclient.model.session.PlaybackStopInfo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO;
import static androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED;
import static androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM;

public class MusicService extends Service implements SharedPreferences.OnSharedPreferenceChangeListener {
    public static final String PACKAGE_NAME = BuildConfig.APPLICATION_ID;

    public static final String ACTION_TOGGLE = PACKAGE_NAME + ".toggle";
    public static final String ACTION_PLAY = PACKAGE_NAME + ".play";
    public static final String ACTION_PLAY_PLAYLIST = PACKAGE_NAME + ".play.playlist";
    public static final String ACTION_PAUSE = PACKAGE_NAME + ".pause";
    public static final String ACTION_STOP = PACKAGE_NAME + ".stop";
    public static final String ACTION_SKIP = PACKAGE_NAME + ".skip";
    public static final String ACTION_REWIND = PACKAGE_NAME + ".rewind";
    public static final String ACTION_QUIT = PACKAGE_NAME + ".quit";
    public static final String ACTION_PENDING_QUIT = PACKAGE_NAME + ".quit.pending";
    /**
     * Favorite the song that is playing, without ever un-favoriting it: asking twice is the
     * same as asking once. This is the entry point for control from outside the app
     * ({@link club.thatpetbff.gramophone.service.receivers.ExternalControlReceiver}), where
     * the sender cannot see the heart and a flip would be a coin toss.
     */
    public static final String ACTION_FAVORITE = PACKAGE_NAME + ".favorite";
    /**
     * Flip the favorite flag of the playing song either way. For senders that mirror a
     * physical control, e.g. a headset or remote favorite key.
     */
    public static final String ACTION_TOGGLE_FAVORITE = PACKAGE_NAME + ".toggle.favorite";

    /**
     * Delete the song that is playing from the server library. This is what a voice command
     * of "I do not like this" means to the user who set it up, and it is the one external
     * command here that cannot be taken back: the item and its file go away for every client
     * and every device, not just this one.
     * <p>
     * Inside the app the same call sits behind a confirmation dialog
     * ({@link club.thatpetbff.gramophone.dialogs.DeleteFromLibraryDialog}). The external path
     * has no dialog because there is nothing to confirm on - a command that arrives with the
     * screen off would otherwise have to ask twice and say nothing the first time. That is a
     * deliberate trade, not an oversight: whoever can send this broadcast can delete whatever
     * the logged-in user is playing, which is why the receiver takes an explicit component
     * and the action name is not something to hand out casually.
     */
    public static final String ACTION_DELETE_LIBRARY = PACKAGE_NAME + ".delete.library";

    public static final String INTENT_EXTRA_PLAYLIST = PACKAGE_NAME + ".extra.playlist";
    public static final String INTENT_EXTRA_SHUFFLE = PACKAGE_NAME + ".extra.shuffle";
    public static final String INTENT_EXTRA_WIDGET_UPDATE = PACKAGE_NAME + ".extra.widget.update";
    public static final String INTENT_EXTRA_WIDGET_NAME = PACKAGE_NAME + ".extra.widget.name";

    public static final String STATE_CHANGED = PACKAGE_NAME + ".state.changed";
    public static final String META_CHANGED = PACKAGE_NAME + ".meta.changed";
    public static final String QUEUE_CHANGED = PACKAGE_NAME + ".queue.changed";

    public static final String REPEAT_MODE_CHANGED = PACKAGE_NAME + ".repeat.changed";
    public static final String SHUFFLE_MODE_CHANGED = PACKAGE_NAME + ".shuffle.changed";

    public static final int TRACK_STARTED = 9;
    public static final int TRACK_CHANGED = 1;
    public static final int TRACK_ENDED = 2;

    /**
     * Id of an item whose server playback reports must be skipped, armed when its favorite
     * state is toggled. Reports about the playing item make the server rewrite its whole
     * user data row (including IsFavorite) from a session snapshot that predates the
     * toggle, silently undoing the favorite. The window must outlive the server's stale
     * session (it expires on inactivity) so the next report re-creates it from fresh data.
     */
    public static volatile String sSuppressServerReportsForItemId;

    public static final String GUARD_PREFS = "favorites_guard";
    public static final String GUARD_KEY = "suppress_report_item_id";

    /**
     * Report-suppression lookup for the given item id, lazily restoring the guard from
     * disk: toggling a favorite and then reopening the app must NOT let the restore-time
     * Sessions/Playing reports re-persist the server's pre-toggle snapshot.
     */
    public static boolean isServerReportSuppressed(String itemId) {
        if (sSuppressServerReportsForItemId == null) {
            sSuppressServerReportsForItemId = App.getInstance()
                    .getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                    .getString(GUARD_KEY, null);
        }
        return itemId != null && itemId.equals(sSuppressServerReportsForItemId);
    }

    public static void clearServerReportSuppression() {
        sSuppressServerReportsForItemId = null;
        App.getInstance().getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                .edit().remove(GUARD_KEY).apply();
    }

    public static final int SAVE_QUEUE = 0;
    public static final int LOAD_QUEUE = 9;

    private final IBinder musicBinder = new MusicBinder();

    public boolean pendingQuit = false;

    private final AppWidgetAlbum appWidgetAlbum = AppWidgetAlbum.getInstance();
    private final AppWidgetCard appWidgetCard = AppWidgetCard.getInstance();
    private final AppWidgetClassic appWidgetClassic = AppWidgetClassic.getInstance();

    private Playback playback;

    public QueueManager queueManager;

    private boolean queuesRestored;

    private PlayingNotification playingNotification;
    private MediaSessionCompat mediaSession;
    private PowerManager.WakeLock wakeLock;

    private Handler uiThreadHandler;
    private ThrottledSeekHandler throttledSeekHandler;
    private QueueHandler queueHandler;
    private ProgressHandler progressHandler;

    private HandlerThread progressHandlerThread;
    private HandlerThread queueHandlerThread;

    public final QueueManager.QueueCallbacks queueCallbacks = new QueueManager.QueueCallbacks() {
        @Override
        public void onQueueChanged() {
            playback.setQueue(queueManager.getPlayingQueue(), queueManager.getPosition(), queueManager.getRestoredProgress(), queueManager.isResetCurrentSong());
            saveState();
            notifyChange(QUEUE_CHANGED);
        }

        @Override
        public void onRepeatModeChanged() {
            playback.setRepeatMode(queueManager.getRepeatMode());
            notifyChange(REPEAT_MODE_CHANGED);
        }

        @Override
        public void onShuffleModeChanged() {
            notifyChange(SHUFFLE_MODE_CHANGED);
        }
    };

    private final PlaybackListener playbackCallbacks = new PlaybackListener() {
        @Override
        public void onStateChanged(int state) {
            notifyChange(STATE_CHANGED);

            if (state == Player.STATE_ENDED) {
                playingNotification.stop();
                releaseWakeLock();
            }
        }

        @Override
        public void onReadyChanged(boolean ready, int reason) {
            notifyChange(STATE_CHANGED);

            if (ready) {
                ensureStartedForPlayback();
                progressHandler.sendEmptyMessage(TRACK_STARTED);
            } else if (reason == PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                progressHandler.sendEmptyMessage(TRACK_ENDED);
            }
        }

        @Override
        public void onTrackChanged(int reason) {
            acquireWakeLock(30000);

            if (reason == MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                progressHandler.sendEmptyMessage(TRACK_CHANGED);
                queueManager.setNextPosition();
            } else if (reason == MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                progressHandler.sendEmptyMessage(TRACK_CHANGED);
            }

            notifyChange(STATE_CHANGED);
            notifyChange(META_CHANGED);
        }
    };

    private final BroadcastReceiver becomingNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, @NonNull Intent intent) {
            if (intent.getAction().equals(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) {
                pause();
            }
        }
    };

    private final BroadcastReceiver widgetIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(final Context context, final Intent intent) {
            final String command = intent.getStringExtra(INTENT_EXTRA_WIDGET_NAME);
            final int[] ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS);

            switch (command) {
                case AppWidgetClassic.NAME:
                    appWidgetClassic.notifyChange(MusicService.this, META_CHANGED, ids);
                    break;
                case AppWidgetAlbum.NAME:
                    appWidgetAlbum.notifyChange(MusicService.this, META_CHANGED, ids);
                    break;
                case AppWidgetCard.NAME:
                    appWidgetCard.notifyChange(MusicService.this, META_CHANGED, ids);
                    break;
            }
        }
    };

    private static final long MEDIA_SESSION_ACTIONS = PlaybackStateCompat.ACTION_PLAY
            | PlaybackStateCompat.ACTION_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
            | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            | PlaybackStateCompat.ACTION_STOP
            | PlaybackStateCompat.ACTION_SEEK_TO;

    @Override
    public void onCreate() {
        super.onCreate();

        final PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, getClass().getName());
        wakeLock.setReferenceCounted(false);

        playback = new LocalPlayer(this);
        playback.setListener(playbackCallbacks);
        playback.setVolume(PreferenceUtil.getInstance(this).getGainOffset());

        queueManager = new QueueManager(this, queueCallbacks);

        progressHandlerThread = new HandlerThread(ProgressHandler.class.getName());
        progressHandlerThread.start();
        progressHandler = new ProgressHandler(this, progressHandlerThread.getLooper());

        queueHandlerThread = new HandlerThread(QueueHandler.class.getName(), Process.THREAD_PRIORITY_BACKGROUND);
        queueHandlerThread.start();
        queueHandler = new QueueHandler(this, queueHandlerThread.getLooper());

        throttledSeekHandler = new ThrottledSeekHandler(new Handler());
        uiThreadHandler = new Handler();

        ContextCompat.registerReceiver(this, widgetIntentReceiver, new IntentFilter(INTENT_EXTRA_WIDGET_UPDATE), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, becomingNoisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED);

        PreferenceUtil.getInstance(this).registerOnSharedPreferenceChangedListener(this);

        initNotification();
        initMediaSession();
        restoreState();

        mediaSession.setActive(true);
    }

    private void initMediaSession() {
        ComponentName mediaButtonReceiverComponentName = new ComponentName(getApplicationContext(), MediaButtonIntentReceiver.class);

        Intent mediaButtonIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
        mediaButtonIntent.setComponent(mediaButtonReceiverComponentName);

        PendingIntent mediaButtonReceiverPendingIntent = PendingIntent.getBroadcast(getApplicationContext(), 0, mediaButtonIntent, PendingIntent.FLAG_IMMUTABLE);

        mediaSession = new MediaSessionCompat(this, getResources().getString(R.string.app_name), mediaButtonReceiverComponentName, mediaButtonReceiverPendingIntent);
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override
            public void onPlay() {
                play();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onSkipToNext() {
                playNextSong();
            }

            @Override
            public void onSkipToPrevious() {
                back();
            }

            @Override
            public void onStop() {
                quit();
            }

            @Override
            public void onSeekTo(long pos) {
                seek((int) pos);
            }

            @Override
            public boolean onMediaButtonEvent(Intent mediaButtonEvent) {
                return MediaButtonIntentReceiver.handleIntent(MusicService.this, mediaButtonEvent);
            }
        });

        mediaSession.setMediaButtonReceiver(mediaButtonReceiverPendingIntent);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null) {
            if (intent.getAction() != null) {
                String action = intent.getAction();
                switch (action) {
                    case ACTION_TOGGLE:
                        if (isPlaying()) {
                            pause();
                        } else {
                            play();
                        }
                        break;
                    case ACTION_PAUSE:
                        pause();
                        break;
                    case ACTION_PLAY:
                        play();
                        break;
                    case ACTION_PLAY_PLAYLIST:
                        Playlist playlist = intent.getParcelableExtra(INTENT_EXTRA_PLAYLIST);
                        int shuffleMode = intent.getIntExtra(INTENT_EXTRA_SHUFFLE, queueManager.getShuffleMode());
                        if (playlist != null) {
                            List<Song> playlistSongs = new ArrayList<>();
                            if (!playlistSongs.isEmpty()) {
                                if (shuffleMode == QueueManager.SHUFFLE_MODE_SHUFFLE) {
                                    int startPosition = new Random().nextInt(playlistSongs.size());
                                    openQueue(playlistSongs, startPosition, true);
                                    queueManager.setShuffleMode(shuffleMode);
                                } else {
                                    openQueue(playlistSongs, 0, true);
                                }
                            } else {
                                Toast.makeText(getApplicationContext(), R.string.playlist_is_empty, Toast.LENGTH_LONG).show();
                            }
                        } else {
                            Toast.makeText(getApplicationContext(), R.string.playlist_is_empty, Toast.LENGTH_LONG).show();
                        }
                        break;
                    case ACTION_REWIND:
                        back();
                        break;
                    case ACTION_SKIP:
                        playNextSong();
                        break;
                    case ACTION_STOP:
                    case ACTION_QUIT:
                        pendingQuit = false;
                        quit();
                        break;
                    case ACTION_PENDING_QUIT:
                        pendingQuit = true;
                        break;
                    case ACTION_DELETE_LIBRARY: {
                        final Song current = queueManager.getCurrentSong();
                        if (current == null || TextUtils.isEmpty(current.id)) {
                            Log.i(LibraryDeleteUtil.TAG, action + ": nothing is playing");
                            break;
                        }
                        // Irreversible, so name the thing that is about to be removed in the
                        // log before the request goes out: if anyone ever asks what the voice
                        // command took, this is the record.
                        Log.i(LibraryDeleteUtil.TAG, "external delete request for "
                                + current.id + " (" + current.title + ")");
                        LibraryDeleteUtil.deleteFromLibrary(this, current.id);
                        break;
                    }
                    case ACTION_FAVORITE:
                    case ACTION_TOGGLE_FAVORITE: {
                        // Deliberately not launched from an activity: a voice command reaches
                        // this while the screen is off, so it has to work with no UI at all.
                        final Song current = queueManager.getCurrentSong();
                        if (current == null || TextUtils.isEmpty(current.id)) {
                            Log.i(MusicUtil.FAVORITE_LOG, action + ": nothing is playing");
                            break;
                        }
                        if (ACTION_FAVORITE.equals(action)) {
                            MusicUtil.setFavorite(current, true);
                        } else {
                            MusicUtil.toggleFavorite(current);
                        }
                        break;
                    }
                }
            }
        }

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(widgetIntentReceiver);
        unregisterReceiver(becomingNoisyReceiver);

        progressHandler.sendEmptyMessage(TRACK_ENDED);
        mediaSession.setActive(false);
        quit();
        releaseResources();
        PreferenceUtil.getInstance(this).unregisterOnSharedPreferenceChangedListener(this);
        wakeLock.release();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return musicBinder;
    }

    private static final class QueueHandler extends Handler {
        @NonNull
        private final WeakReference<MusicService> mService;

        public QueueHandler(final MusicService service, @NonNull final Looper looper) {
            super(looper);
            mService = new WeakReference<>(service);
        }

        @Override
        public void handleMessage(@NonNull Message msg) {
            final MusicService service = mService.get();
            switch (msg.what) {
                case LOAD_QUEUE:
                    service.restoreQueuesAndPositionIfNecessary();
                    break;
                case SAVE_QUEUE:
                    service.queueManager.saveQueue();
                    break;
            }
        }
    }

    public void saveState() {
        queueHandler.removeMessages(SAVE_QUEUE);
        queueHandler.sendEmptyMessage(SAVE_QUEUE);

        PreferenceUtil.getInstance(this).setProgress(getSongProgressMillis());
    }

    private void restoreState() {
        queueHandler.removeMessages(LOAD_QUEUE);
        queueHandler.sendEmptyMessage(LOAD_QUEUE);
    }

    private synchronized void restoreQueuesAndPositionIfNecessary() {
        if (!queuesRestored && queueManager.getPlayingQueue().isEmpty()) {
            queueManager.restoreQueue();
        }

        queuesRestored = true;
    }

    private void quit() {
        pause();
        playingNotification.stop();

        stopSelf();
    }

    private void releaseResources() {
        progressHandler.removeCallbacksAndMessages(null);
        progressHandlerThread.quitSafely();

        queueHandler.removeCallbacksAndMessages(null);
        queueHandlerThread.quitSafely();

        playback.stop();
        mediaSession.release();
    }

    public boolean isPlaying() {
        return playback != null && playback.isPlaying();
    }

    public boolean isLoading() {
        return playback != null && playback.isLoading();
    }

    public void playPreviousSong() {
        queueManager.setPreviousPosition();
        playback.previous();
    }

    public void playNextSong() {
        queueManager.setNextPosition();
        playback.next();
    }

    public void initNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !PreferenceUtil.getInstance(this).getClassicNotification()) {
            playingNotification = new PlayingNotificationNougat();
        } else {
            playingNotification = new PlayingNotificationMarshmallow();
        }

        playingNotification.init(this);
    }

    public void updateNotification() {
        if (playingNotification != null && queueManager.getCurrentSong() != null) {
            playingNotification.update();
        }
    }

    private void updateMediaSessionState() {
        mediaSession.setPlaybackState(
            new PlaybackStateCompat.Builder()
                .setActions(MEDIA_SESSION_ACTIONS)
                .setState(isPlaying() ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED, getSongProgressMillis(), 1)
                .build());
    }

    @SuppressLint("CheckResult")
    private void updateMediaSessionMetadata() {
        final Song song = queueManager.getCurrentSong();

        if (song == null) {
            mediaSession.setMetadata(null);
            return;
        }

        final MediaMetadataCompat.Builder metaData = new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artistName)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, song.artistName)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song.albumName)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, song.duration)
            .putLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER, queueManager.getPosition() + 1)
            .putLong(MediaMetadataCompat.METADATA_KEY_YEAR, song.year)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, null);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            metaData.putLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS, queueManager.getPlayingQueue().size());
        }

        if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ||
                (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q && PreferenceUtil.getInstance(this).getShowAlbumCover())
        ) {
            final Point screenSize = Util.getScreenSize(MusicService.this);
            final RequestBuilder<Bitmap> request = CustomGlideRequest.Builder
                .from(MusicService.this, song.primary, song.blurHash)
                .bitmap().build();

            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && PreferenceUtil.getInstance(this).getBlurAlbumCover()) {
                request.transform(new BlurTransformation.Builder(MusicService.this).build());
            }

            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    request.into(new CustomTarget<Bitmap>(screenSize.x, screenSize.y) {
                        @Override
                        public void onLoadFailed(Drawable drawable) {
                            super.onLoadFailed(drawable);
                            mediaSession.setMetadata(metaData.build());
                        }

                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, Transition<? super Bitmap> glideAnimation) {
                            Bitmap.Config config = resource.getConfig();
                            Bitmap copy = resource.copy(config, false);

                            metaData.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, copy);
                            mediaSession.setMetadata(metaData.build());
                        }

                        @Override
                        public void onLoadCleared(Drawable drawable) {
                            super.onLoadFailed(drawable);
                            mediaSession.setMetadata(metaData.build());
                        }
                    });
                }
            });
        } else {
            mediaSession.setMetadata(metaData.build());
        }
    }

    public void runOnUiThread(Runnable runnable) {
        uiThreadHandler.post(runnable);
    }

    public synchronized void openQueue(@Nullable final List<Song> playingQueue, final int startPosition, final boolean startPlaying) {
        queueHandler.removeMessages(LOAD_QUEUE);
        queuesRestored = true;

        if (playingQueue != null && !playingQueue.isEmpty() && startPosition >= 0 && startPosition < playingQueue.size()) {
            queueManager.setPlayingQueueAndPosition(playingQueue, startPosition);
            playback.setQueue(queueManager.getPlayingQueue(), queueManager.getPosition(), 0, true);
            if (startPlaying) play();
            saveState();
            notifyChange(STATE_CHANGED);
            notifyChange(META_CHANGED);
            notifyChange(QUEUE_CHANGED);
        }
    }

    public void playSongAt(final int position) {
        if (position < 0 || position >= queueManager.getPlayingQueue().size()) {
            return;
        }

        queueManager.setPosition(position);
        playback.setQueue(queueManager.getPlayingQueue(), queueManager.getPosition(), 0, true);
        play();
        saveState();
        notifyChange(STATE_CHANGED);
        notifyChange(META_CHANGED);
        notifyChange(QUEUE_CHANGED);
    }

    public void pause() {
        if (playback.isPlaying()) {
            playback.pause();
        }
    }

    public synchronized void clearPlayingQueue() {
        pause();
        queueManager.clearQueue();
        saveState();
        notifyChange(QUEUE_CHANGED);
        notifyChange(STATE_CHANGED);
        notifyChange(META_CHANGED);
    }

    public void play() {
        ensureStartedForPlayback();

        if (queueManager.getCurrentSong() != null
                && (playback.isErrored() || !playback.hasMediaItems())) {
            // Refresh the media source before starting: a play tap after the
            // stream died in the background (network loss, expired transcode
            // session, logged-out headers) or after a player error would
            // otherwise resume the dead/stale in-memory stream - or do
            // nothing at all on an errored player. Rebuilding the queue
            // generates fresh stream URLs and auth headers, exactly like a
            // full app restart does, so the user no longer has to kill and
            // relaunch the app to get playback back.
            playback.setQueue(queueManager.getPlayingQueue(), queueManager.getPosition(), 0, true);
        }

        if (!playback.isPlaying()) {
            playback.start();
        }
    }

    private void ensureStartedForPlayback() {
        // Give this service the "started" lifecycle while audio is playing so it
        // survives the last activity unbinding. The service is created by the
        // activities with BIND_AUTO_CREATE only; on OEM skins that clear the
        // app's task when it leaves the foreground (press Home), that final
        // unbind destroyed a bound-only service - and onDestroy() released
        // ExoPlayer, killing playback a few seconds into the song. That was the
        // "plays a few seconds after reopening the app, then stops" bug. A
        // self startService on an already-running service is allowed from any
        // app state and only re-enters onStartCommand (no action = no-op), so
        // it also cannot trigger the background-FGS watchdog loops that the
        // old restart dance caused.
        try {
            startService(new Intent(this, MusicService.class));
        } catch (Exception ignored) {
            // Rare: start not permitted from the current app state. The service
            // is only alive because something else started it, so nothing to do.
        }
    }

    public void back() {
        if (getSongProgressMillis() > 5000) {
            seek(0);
        } else {
            playPreviousSong();
        }
    }

    public int getSongProgressMillis() {
        return playback.getProgress();
    }

    public int getSongDurationMillis() {
        return playback.getDuration();
    }

    public synchronized int seek(int millis) {
        playback.setProgress(millis);
        throttledSeekHandler.notifySeek();
        return millis;
    }

    private void notifyChange(@NonNull final String what) {
        handleChangeInternal(what);
        sendChangeInternal(what);
    }

    private void sendChangeInternal(final String what) {
        // Target the broadcast at our own package. Apps targeting Android 14+ (API 34) no longer
        // deliver IMPLICIT broadcasts to context-registered RECEIVER_NOT_EXPORTED receivers, so an
        // untargeted Intent(action) silently fails to reach AbsMusicServiceActivity's receiver. That
        // left the player/Up-Next UI never refreshing on queue/meta changes (e.g. picking a
        // language), so it kept rendering the previous queue. Setting the package makes the broadcast
        // explicit and deliverable again.
        sendBroadcast(new Intent(what).setPackage(getPackageName()));

        appWidgetAlbum.notifyChange(this, what, null);
        appWidgetClassic.notifyChange(this, what, null);
        appWidgetCard.notifyChange(this, what, null);
    }

    private void handleChangeInternal(@NonNull final String what) {
        switch (what) {
            case STATE_CHANGED:
                if (!isPlaying()) {
                    PreferenceUtil.getInstance(this).setProgress(getSongProgressMillis());
                }

                updateNotification();
                updateMediaSessionState();
                break;
            case META_CHANGED:
                updateNotification();
                updateMediaSessionMetadata();
                updateMediaSessionState();
                PreferenceUtil.getInstance(this).setPosition(queueManager.getPosition());
                PreferenceUtil.getInstance(this).setProgress(getSongProgressMillis());
                break;
            case QUEUE_CHANGED:
                updateMediaSessionMetadata();
                break;
        }
    }

    public MediaSessionCompat getMediaSession() {
        return mediaSession;
    }

    public void releaseWakeLock() {
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    public void acquireWakeLock(long milli) {
        wakeLock.acquire(milli);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        switch (key) {
            case PreferenceUtil.SHOW_ALBUM_COVER:
            case PreferenceUtil.BLUR_ALBUM_COVER:
                updateMediaSessionMetadata();
                break;
            case PreferenceUtil.COLORED_NOTIFICATION:
                updateNotification();
                break;
            case PreferenceUtil.CLASSIC_NOTIFICATION:
                initNotification();
                updateNotification();
                break;
            case PreferenceUtil.GAIN_OFFSET:
                playback.setVolume(PreferenceUtil.getInstance(this).getGainOffset());
                break;
        }
    }

    public class MusicBinder extends Binder {
        @NonNull
        public MusicService getService() {
            return MusicService.this;
        }
    }

    private class ThrottledSeekHandler implements Runnable {
        // milliseconds to throttle before calling run to aggregate events
        private static final long THROTTLE = 500;
        private final Handler mHandler;

        public ThrottledSeekHandler(Handler handler) {
            mHandler = handler;
        }

        public void notifySeek() {
            mHandler.removeCallbacks(this);
            mHandler.postDelayed(this, THROTTLE);
        }

        @Override
        public void run() {
            notifyChange(STATE_CHANGED);
        }
    }

    private static final class ProgressHandler extends Handler {
        private final WeakReference<MusicService> mService;

        private ScheduledExecutorService executorService;
        private Future<?> task;
        /** Guards against logging the same held-back report once every 10 s. */
        private String lastSuppressedProgressLog;

        public ProgressHandler(MusicService service, Looper looper) {
            super(looper);

            mService = new WeakReference<>(service);
        }

        @Override
        public void handleMessage(@NonNull final Message msg) {
            Song song = mService.get().queueManager.getCurrentSong();
            if (song == null) return;

            switch (msg.what) {
                case TRACK_STARTED:
                    onStart();
                case TRACK_CHANGED:
                    onNext();
                    break;
                case TRACK_ENDED:
                    onStop();
            }
        }

        public void onStart() {
            if (executorService != null) executorService.shutdownNow();

            executorService = Executors.newScheduledThreadPool(1);
            task = executorService.scheduleAtFixedRate(this::onProgress, 10, 10, TimeUnit.SECONDS);
        }

        public void onNext() {
            Song current = mService.get().queueManager.getCurrentSong();
            if (current == null) return;

            // A re-Start for the item whose favorite was just toggled (pause/resume,
            // re-prepare, skip back, or the queue restore after an app reopen) would
            // rewrite its user data from the server's stale session instance; hold it
            // back for as long as that item is the current one.
            if (isServerReportSuppressed(current.id)) {
                Log.i(MusicUtil.FAVORITE_LOG, "held back Start report for " + current.id);
                return;
            }

            if (sSuppressServerReportsForItemId != null) {
                Log.i(MusicUtil.FAVORITE_LOG, "report suppression lifted: current song is now "
                        + current.id);
            }
            clearServerReportSuppression();

            PlaybackStartInfo startInfo = new PlaybackStartInfo();

            startInfo.setItemId(current.id);
            startInfo.setVolumeLevel(mService.get().playback.getVolume());
            startInfo.setCanSeek(true);
            startInfo.setIsPaused(false);

            App.getApiClient().ensureWebSocket();
            App.getApiClient().ReportPlaybackStartAsync(startInfo, new EmptyResponse());
        }

        public void onProgress() {
            PlaybackProgressInfo progressInfo = new PlaybackProgressInfo();
            Song current = mService.get().queueManager.getCurrentSong();
            String user = App.getApiClient().getCurrentUserId();
            Date time = new Date(System.currentTimeMillis());

            if (current == null) {
                return;
            }

            // The server re-saves the whole user data row of the playing item from its
            // session snapshot on every progress report, and that snapshot does not see
            // favorite writes made mid-session - a song favorited while playing gets
            // reverted by the next tick. Do not report (nor mark played) for an item
            // whose favorite state was just toggled; see MusicUtil.toggleFavorite.
            if (isServerReportSuppressed(current.id)) {
                // Once per armed guard, not once per tick - this runs every 10 s.
                if (!current.id.equals(lastSuppressedProgressLog)) {
                    lastSuppressedProgressLog = current.id;
                    Log.i(MusicUtil.FAVORITE_LOG,
                            "held back Progress reports for " + current.id);
                }
                return;
            }
            lastSuppressedProgressLog = null;

            // TODO these cause a wrong thread error
            long progress = mService.get().getSongProgressMillis();
            double duration = mService.get().getSongDurationMillis();
            if (progress / duration > 0.9) {
                App.getApiClient().MarkPlayedAsync(current.id, user, time, new Response<>());
            }

            progressInfo.setItemId(current.id);
            progressInfo.setPositionTicks(progress * 10000);
            progressInfo.setVolumeLevel(mService.get().playback.getVolume());
            progressInfo.setIsPaused(!mService.get().playback.isPlaying());
            progressInfo.setPlaySessionId(Integer.toString(current.id.hashCode()));
            progressInfo.setCanSeek(true);

            App.getApiClient().ReportPlaybackProgressAsync(progressInfo, new EmptyResponse());
        }

        public void onStop() {
            PlaybackStopInfo info = new PlaybackStopInfo();
            long progress = mService.get().getSongProgressMillis();

            info.setItemId(mService.get().queueManager.getCurrentSong().id);
            info.setPositionTicks(progress * 10000);

            if (task != null) task.cancel(true);
            if (executorService != null) executorService.shutdownNow();
        }
    }
}
