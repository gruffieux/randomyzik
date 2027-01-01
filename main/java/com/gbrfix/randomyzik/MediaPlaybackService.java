package com.gbrfix.randomyzik;

import static android.support.v4.media.MediaBrowserCompat.MediaItem.FLAG_BROWSABLE;
import static android.support.v4.media.MediaBrowserCompat.MediaItem.FLAG_PLAYABLE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_PAUSE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SKIP_TO_NEXT;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.MediaStore;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import android.support.v4.media.MediaBrowserCompat;

import androidx.core.app.NotificationManagerCompat;
import androidx.media.MediaBrowserServiceCompat;

import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import androidx.media.session.MediaButtonReceiver;
import androidx.preference.PreferenceManager;

import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.util.Log;
import android.util.Size;
import android.view.KeyEvent;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.io.IOException;
import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

/**
 * Created by gab on 14.01.2018.
 */

public class MediaPlaybackService extends MediaBrowserServiceCompat implements MediaPlayer.OnCompletionListener, MediaPlayer.OnPreparedListener, MediaPlayer.OnSeekCompleteListener, MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {
    public final static int NOTIFICATION_ID = 1;
    public static int TEST_DURATION = 100;
    public static int THUMBNAIL_SIZE = 300;
    public final static String NOTIFICATION_CHANNEL = "MediaPlayback channel";
    private MediaSessionCompat session;
    private PlaybackStateCompat.Builder stateBuilder;
    private MediaMetadataCompat.Builder metaDataBuilder;
    private MediaPlayer player = null;
    private MediaProvider provider = null;
    private ProgressThread progress = null;
    private PowerManager.WakeLock wakeLock = null;
    private AudioFocusRequest focusRequest;
    private MediaSessionCallback mediaSessionCallback;
    private AmpSessionCallback ampSessionCallback;
    private boolean changeFocus = true;
    private boolean streaming = false;

    @Nullable
    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid, @Nullable Bundle rootHints) {
        return new BrowserRoot(getString(R.string.app_name)+"_ROOT_ID", null);
    }

    @Override
    public void onLoadChildren(@NonNull String parentId, @NonNull Result<List<MediaBrowserCompat.MediaItem>> result) {
        //  Browsing not allowed
        if (TextUtils.equals(getString(R.string.app_name)+"_EMPTY_ROOT_ID", parentId)) {
            result.sendResult(new ArrayList<>());
            return;
        }

        // Assume for example that the music catalog is already loaded/cached.
        List<MediaBrowserCompat.MediaItem> mediaItems = new ArrayList<>();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String rawEntries = prefs.getString("amp_catalog_entries", "");
        String rawValues = prefs.getString("amp_catalog_values", "");
        String[] entries = rawEntries.isEmpty() ? new String[0] : rawEntries.split(";");
        String[] values = rawEntries.isEmpty() ? new String[0] : rawValues.split(";");

        // Check if this is the root menu:
        if (TextUtils.equals(getString(R.string.app_name)+"_ROOT_ID", parentId)) {
            // Build the MediaItem objects for the top level,
            // and put them in the mediaItems list...
            MediaDescriptionCompat descItem1 = new MediaDescriptionCompat.Builder()
                    .setMediaId(getString(R.string.app_name)+"_ITEM1")
                    .setTitle(getString(R.string.auto_item1))
                    .build();
            MediaBrowserCompat.MediaItem item1 = new MediaBrowserCompat.MediaItem(descItem1, FLAG_BROWSABLE);
            mediaItems.add(item1);
            if (entries.length > 0 && !entries[0].isEmpty()) {
                MediaDescriptionCompat descItem2 = new MediaDescriptionCompat.Builder()
                        .setMediaId(getString(R.string.app_name) + "_ITEM2")
                        .setTitle(getString(R.string.auto_item2))
                        .build();
                MediaBrowserCompat.MediaItem item2 = new MediaBrowserCompat.MediaItem(descItem2, FLAG_BROWSABLE);
                mediaItems.add(item2);
            }
        } else {
            // Examine the passed parentMediaId to see which submenu we're at,
            // and put the children of that menu in the mediaItems list...
            if (TextUtils.equals(getString(R.string.app_name)+"_ITEM1", parentId)) {
                //Bitmap icon = BitmapFactory.decodeResource(getResources(), R.drawable.ic_action_playlist);
                Uri iconUri = Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.ic_action_playlist);
                MediaDescriptionCompat description = new MediaDescriptionCompat.Builder()
                        .setMediaId("MUSIC_FOLDER")
                        .setTitle(getString(R.string.auto_item1_folder))
                        .setIconUri(iconUri)
                        .build();
                MediaBrowserCompat.MediaItem item = new MediaBrowserCompat.MediaItem(description, FLAG_PLAYABLE);
                mediaItems.add(item);
            } else if (TextUtils.equals(getString(R.string.app_name)+"_ITEM2", parentId)) {
                //Bitmap icon = BitmapFactory.decodeResource(getResources(), R.drawable.ic_action_playlist);
                Uri iconUri = Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.ic_action_playlist);
                int count = Math.min(entries.length, values.length);
                for (int i = 0; i < count; i++) {
                    if (entries[i].isEmpty() || values[i].isEmpty()) {
                        continue;
                    }
                    MediaDescriptionCompat description = new MediaDescriptionCompat.Builder()
                            .setMediaId("AMP_" + values[i])
                            .setTitle(entries[i])
                            .setIconUri(iconUri)
                            .build();
                    MediaBrowserCompat.MediaItem item = new MediaBrowserCompat.MediaItem(description, FLAG_PLAYABLE);
                    mediaItems.add(item);
                }
            }
        }

        result.sendResult(mediaItems);
    }

    @Override
    public void onCreate() {
        super.onCreate();

        // Create a media session
        session = new MediaSessionCompat(this, MediaPlaybackService.class.getSimpleName());

        // Enable callbacks from media buttons and transport controls
        session.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);

        // Set an initial playback state with ACTION_PLAY, so media buttons can start the player
        stateBuilder = new PlaybackStateCompat.Builder().setActions(ACTION_PLAY | ACTION_PLAY_PAUSE | ACTION_SKIP_TO_NEXT | ACTION_SKIP_TO_PREVIOUS);
        stateBuilder.addCustomAction("modeByTrack", "ModeTrack", R.drawable.ic_action_track);
        stateBuilder.addCustomAction("modeByAlbum", "ModeAlbum", R.drawable.ic_action_album);
        session.setPlaybackState(stateBuilder.build());

        // Set metadata builder
        metaDataBuilder = new MediaMetadataCompat.Builder();

        // Set session token so that client activities can communicate with it
        setSessionToken(session.getSessionToken());

        progress = new ProgressThread();
        player = new MediaPlayer();
        provider = new MediaProvider(this, DAOBase.DEFAULT_NAME);
        mediaSessionCallback = new MediaSessionCallback();
        ampSessionCallback = new AmpSessionCallback();

        init();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Audiofocus compatibility
            AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(this)
                .build();
            player.setAudioAttributes(attributes);
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL, "MediaPlayback notification", NotificationManager.IMPORTANCE_LOW);
            channel.setVibrationPattern(null);
            channel.setShowBadge(false);
            notificationManager.createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : "";

        // Lecture d'une playlist
        if ("play".equals(action)) {
            Bundle extras = intent.getExtras();
            int id = extras != null ? extras.getInt("mediaId", 0) : 0;
            String mediaId = "MUSIC_FOLDER";
            if (id > 0) {
                mediaId = "AMP_" + id;
            }
            session.getController().getTransportControls().playFromMediaId(mediaId, extras);
        }

        // Arrêt forcé, on sauve la piste en cours
        if ("stop".equals(action)) {
            int id = provider.getCurrentId();
            if (id > 0) {
                saveTrack(id, (int)session.getController().getPlaybackState().getPosition());
            }
            session.getController().getTransportControls().stop();
        }

        // Arrêt intentionnel, on annule la sauvegarde
        if ("close".equals(action)) {
            saveTrack(0, 0);
            session.getController().getTransportControls().stop();
        }

        MediaButtonReceiver.handleIntent(session, intent);

        return super.onStartCommand(intent, flags, startId);
    }

    @Override
    public void onCustomAction(@NonNull String action, Bundle extras, @NonNull Result<Bundle> result) {
        if ("changeMode".equals(action)) {
            provider.setMode(extras.getInt("mode"));
        }

        if ("stop".equals(action)) {
            session.getController().getTransportControls().stop();
        }

        super.onCustomAction(action, extras, result);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        session.release();
        player.release();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            manager.deleteNotificationChannel(NOTIFICATION_CHANNEL);
        }
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_GAIN: // Your app has been granted audio focus again
                // Raise volume to normal, restart playback if necessary
                player.setVolume(1f, 1f);
                changeFocus = true;
                session.getController().getTransportControls().play();
                break;
            case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT:
            case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE:
                changeFocus = false;
                session.getController().getTransportControls().play();
                break;
            case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK:
                player.setVolume(1f, 1f);
                break;
            case AudioManager.AUDIOFOCUS_LOSS: // Permanent loss of audio focus
                changeFocus = true;
                session.getController().getTransportControls().pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT: // Pause playback
                changeFocus = false;
                session.getController().getTransportControls().pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: // Lower the volume, keep playing
                player.setVolume(0.5f, 0.5f);
                break;
        }
    }

    private void init() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean test = prefs.getBoolean("test", false);
        boolean amp = prefs.getBoolean("amp", false);

        // Set session callback and provider db
        if (amp) {
            streaming = prefs.getBoolean("amp_streaming", false);
            session.setCallback(streaming ? mediaSessionCallback : ampSessionCallback);
            try {
                provider.setDbName(AmpSession.getInstance(getApplicationContext()).dbName());
            } catch (MalformedURLException e) {
                throw new RuntimeException(e);
            }
        }
        else {
            streaming = false;
            session.setCallback(mediaSessionCallback);
            provider.setDbName(test ? "test-" + DAOBase.DEFAULT_NAME : DAOBase.DEFAULT_NAME);
        }

        // Restore current track and play mode
        int currentId = prefs.getInt("currentId_" + provider.getDbName(), 0);
        int position = prefs.getInt("position_" + provider.getDbName(), 0);
        int mode = prefs.getInt("mode", MediaProvider.MODE_TRACK);
        provider.setMode(mode);
        if (provider.checkMediaId(currentId)) {
            provider.setSelectId(currentId);
            provider.setPosition(position);
        }
    }

    private void loadMediaThumbnail(String uri) {
        Glide.with(this)
                .asBitmap()
                .load(uri)
                .override(THUMBNAIL_SIZE, THUMBNAIL_SIZE)
                .listener(new RequestListener<>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, @Nullable Object model, @NonNull Target<Bitmap> target, boolean isFirstResource) {
                        session.setMetadata(metaDataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, null).build());
                        return false;
                    }
                    @Override
                    public boolean onResourceReady(@NonNull Bitmap resource, @NonNull Object model, Target<Bitmap> target, @NonNull DataSource dataSource, boolean isFirstResource) {
                        session.setMetadata(metaDataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, resource).build());
                        return false;
                    }
                }).submit();
    }

    private void prepareMediaStreaming(int mediaId) throws IOException {
        AmpSession ampSession = AmpSession.getInstance(this);
        String url = ampSession.streaming_url(mediaId, 0);
        String thumbnailUri = ampSession.get_art_url(mediaId);
        //session.setMetadata(metaDataBuilder.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, thumbnailUri).build());

        loadMediaThumbnail(thumbnailUri);

        player.setDataSource(url);
        player.prepareAsync();
        stateBuilder.setState(PlaybackStateCompat.STATE_BUFFERING, 0, 0);
        session.setPlaybackState(stateBuilder.build());
    }

    private void saveTrack(int id, int position) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        SharedPreferences.Editor editor = prefs.edit();

        // Sauve piste en cours
        editor.putInt("currentId_" + provider.getDbName(), id);
        editor.putInt("position_" + provider.getDbName(), position);
        editor.apply();
    }

    private int requestAudioFocus() {
        if (!changeFocus) {
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }

        AudioManager manager = (AudioManager)getSystemService(Context.AUDIO_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return manager.requestAudioFocus(focusRequest);
        }

        return manager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    private void abandonAudioFocus() {
        if (!changeFocus) {
            return;
        }

        AudioManager manager = (AudioManager)getSystemService(Context.AUDIO_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.abandonAudioFocusRequest(focusRequest);
        }

        manager.abandonAudioFocus(this);
    }

    private void keepAwake() {
        if (wakeLock != null && wakeLock.isHeld()) {
            return; // Avoid multiple wake lock
        }
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Randomyzik::AmpWakelock");
        wakeLock.acquire();
    }

    private void letSleep() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    private Media mediaFromMetadata() {
        Media media = new Media();

        MediaMetadataCompat metadata = session.getController().getMetadata();
        
        media.parseKeyMediaId(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
        media.setTitle(metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
        media.setAlbum(metadata.getString(MediaMetadata.METADATA_KEY_ALBUM));
        media.setArtist(metadata.getString(MediaMetadata.METADATA_KEY_ARTIST));
        media.setDuration((int)metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));

        return media;
    }

    @Override
    public void onPrepared(MediaPlayer mp) {
        mp.setOnSeekCompleteListener(this);
        mp.setOnCompletionListener(this);

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean test = prefs.getBoolean("test", false);

        // Seek position
        if (test) {
            mp.seekTo(mp.getDuration() - TEST_DURATION);
            return;
        } else if (provider.getPosition() > 0) {
            mp.seekTo(provider.getPosition());
            provider.setPosition(0);
            return;
        }

        // Start player
        progress.start(mp);
        mp.start();

        // Upddate state
        stateBuilder.setState(PlaybackStateCompat.STATE_PLAYING, mp.getCurrentPosition(), 1.0f);
        session.setPlaybackState(stateBuilder.build());

        showNotification();
    }

    @Override
    public void onSeekComplete(MediaPlayer mp) {
        progress.start(mp);
        mp.start();

        // Upddate state
        stateBuilder.setState(PlaybackStateCompat.STATE_PLAYING, mp.getCurrentPosition(), 1.0f);
        session.setPlaybackState(stateBuilder.build());

        showNotification();
    }

    @Override
    public void onCompletion(MediaPlayer mp) {
        provider.updateState("read");

        boolean last = provider.getTotalRead() == provider.getTotal() - 1;
        Bundle args = new Bundle();
        args.putBoolean("last", last);
        session.sendSessionEvent("onTrackRead", args);

        if (!last) {
            progress.stop();
            session.getController().getTransportControls().play();
        } else {
            saveTrack(0, 0);
            session.getController().getTransportControls().stop();
            showNotification(getString(R.string.info), getString(R.string.info_play_end), android.R.drawable.ic_dialog_info);
        }
    }

    @Override
    public boolean onError(MediaPlayer mp, int what, int extra) {
        String msg = getString(R.string.err_media_player, what, extra);
        Log.v("MediaPlayer error", msg);

        Bundle args = new Bundle();
        args.putInt("code", 1);
        args.putString("message", msg);
        session.sendSessionEvent("onError", args);
        session.getController().getTransportControls().skipToNext();
        showNotification(getString(R.string.error), msg, android.R.drawable.ic_delete);

        return true;
    }

    private class MediaSessionCallback extends MediaSessionCompat.Callback {
        private final BecomingNoisyReceiver myNoisyAudioReceiver = new BecomingNoisyReceiver();
        private final IntentFilter intentFilter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        private boolean myNoisyAudioRegistred = false;
        @Override
        public boolean onMediaButtonEvent(Intent mediaButtonEvent) {
            KeyEvent ke = mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);

            // Handle custom event
            if (ke != null && ke.getAction() == KeyEvent.ACTION_UP) {
                switch (ke.getKeyCode()) {
                    case KeyEvent.KEYCODE_MEDIA_PLAY:
                        session.getController().getTransportControls().play();
                        return true;
                    case KeyEvent.KEYCODE_MEDIA_PAUSE:
                        session.getController().getTransportControls().pause();
                        return true;
                    case KeyEvent.KEYCODE_MEDIA_NEXT:
                        session.getController().getTransportControls().skipToNext();
                        return true;
                    case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                        session.getController().getTransportControls().skipToPrevious();
                        return true;
                }
            }

            return super.onMediaButtonEvent(mediaButtonEvent);
        }

        public void onCustomAction(@NonNull String action, Bundle extras) {
            boolean byTrack = "modeByTrack".equals(action);
            boolean byAlbum = "modeByAlbum".equals(action);

            if (byTrack || byAlbum) {
                int mode = byAlbum ? MediaProvider.MODE_ALBUM : MediaProvider.MODE_TRACK;

                // Save mode as preferences
                SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(MediaPlaybackService.this);
                SharedPreferences.Editor editor = prefs.edit();
                editor.putInt("mode", mode);
                editor.apply();

                provider.setMode(mode);

                Bundle args = new Bundle();
                args.putInt("mode", mode);
                session.sendSessionEvent("onChangeMode", args);
            }
        }

        @Override
        public void onPlay() {
            int res = changeFocus ? requestAudioFocus() : AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (res != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                return;
            }

            try {
                startService(new Intent(MediaPlaybackService.this, MediaPlaybackService.class));
                registerReceiver(myNoisyAudioReceiver, intentFilter);
                myNoisyAudioRegistred = true;

                if (!progress.isStarted()) {
                    player.reset();
                    player.setOnPreparedListener(MediaPlaybackService.this);
                    player.setOnErrorListener(MediaPlaybackService.this);

                    Media media = provider.selectTrack();

                    session.setActive(true);

                    // Prepare media player
                    if (streaming) {
                        AmpSession ampSession = AmpSession.getInstance(getApplicationContext());
                        ampSession.waitTaskComplete();
                        if (ampSession.hasValidAuth()) {
                            prepareMediaStreaming(media.getMediaId());
                        } else {
                            ampSession.getExecutor().execute(() -> {
                                try {
                                    ampSession.connect();
                                } catch (Exception e) {
                                    Bundle args = new Bundle();
                                    args.putString("message", e.getMessage());
                                    args.putInt("code", 1);
                                    session.setPlaybackState(new PlaybackStateCompat.Builder()
                                            .setState(PlaybackStateCompat.STATE_ERROR, 0, 0)
                                            .setErrorMessage(PlaybackStateCompat.ERROR_CODE_AUTHENTICATION_EXPIRED, e.getMessage() + "... " + getString(R.string.auto_warning))
                                            .build());
                                    session.sendSessionEvent("onError", args);
                                    showNotification(getString(R.string.error), e.getMessage(), android.R.drawable.ic_delete);
                                    return;
                                }
                                ampSession.getHandler().post(() -> {
                                    try {
                                        prepareMediaStreaming(media.getMediaId());
                                    } catch (Exception e) {
                                        Bundle args = new Bundle();
                                        args.putString("message", e.getMessage());
                                        session.sendSessionEvent("onError", args);
                                    }
                                });
                            });
                            stateBuilder.setState(PlaybackStateCompat.STATE_CONNECTING, 0, 0);
                            session.setPlaybackState(stateBuilder.build());
                        }
                    } else {
                        Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, media.getMediaId());
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            try {
                                Bitmap thumbnail = getContentResolver().loadThumbnail(uri, new Size(THUMBNAIL_SIZE, THUMBNAIL_SIZE), null);
                                session.setMetadata(metaDataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, thumbnail).build());
                            } catch (IOException e) {
                                session.setMetadata(metaDataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, null).build());
                            }
                        }
                        player.setDataSource(MediaPlaybackService.this, uri);
                        player.prepare();
                    }

                    int duration = streaming ? media.getDuration() * 1000 : player.getDuration();

                    // Set session MediaMetadata
                    metaDataBuilder.putString(MediaMetadata.METADATA_KEY_MEDIA_ID, media.keyMediaId())
                            .putString(MediaMetadata.METADATA_KEY_TITLE, media.getTitle())
                            .putString(MediaMetadata.METADATA_KEY_ALBUM, media.getAlbum())
                            .putString(MediaMetadata.METADATA_KEY_ARTIST, media.getArtist())
                            .putLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER, provider.getTotalRead()+1)
                            .putLong(MediaMetadata.METADATA_KEY_NUM_TRACKS, provider.getTotal())
                            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
                    session.setMetadata(metaDataBuilder.build());

                    // Send session event
                    Bundle bundle = new Bundle();
                    bundle.putInt("id", media.getId());
                    bundle.putString("title", media.getTitle());
                    bundle.putString("album", media.getAlbum());
                    bundle.putString("artist", media.getArtist());
                    bundle.putInt("duration", duration);
                    bundle.putString("albumKey", media.getAlbumKey());
                    bundle.putInt("current", provider.getTotalRead()+1);
                    bundle.putInt("total", provider.getTotal());
                    bundle.putString("dbName", provider.getDbName());
                    session.sendSessionEvent("onTrackSelect", bundle);
                } else {
                    player.start();
                    progress.resume();
                    stateBuilder.setState(PlaybackStateCompat.STATE_PLAYING, player.getCurrentPosition(), 1.0f);
                    session.setPlaybackState(stateBuilder.build());
                    showNotification();
                }
            } catch (PlayEndException e) {
                Bundle args = new Bundle();
                args.putInt("code", 2);
                args.putString("message", e.getMessage());
                session.sendSessionEvent("onError", args);
                //session.getController().getTransportControls().stop();
                session.setPlaybackState(new PlaybackStateCompat.Builder()
                        .setState(PlaybackStateCompat.STATE_ERROR, 0, 0)
                        .setErrorMessage(PlaybackStateCompat.ERROR_CODE_END_OF_QUEUE, e.getMessage() + "... " + getString(R.string.auto_warning))
                        .build());
            } catch (Exception e) {
                Bundle args = new Bundle();
                args.putString("message", e.getMessage());
                session.sendSessionEvent("onError", args);
            }
        }

        @Override
        public void onPlayFromMediaId(String mediaId, Bundle extras) {
            int id = provider.getCurrentId();
            if (id > 0) {
                saveTrack(id, (int)session.getController().getPlaybackState().getPosition());
            }

            // Change settings and reinit the service
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(MediaPlaybackService.this);
            SharedPreferences.Editor editor = prefs.edit();
            if (mediaId.equals("MUSIC_FOLDER")) {
                editor.putBoolean("amp", false);
            } else if (mediaId.startsWith("AMP_")) {
                String catId = mediaId.substring(4);
                editor.putBoolean("amp", true);
                editor.putString("amp_catalog", catId);
            }
            editor.apply();

            // Reinit objects
            init();

            // Stop in any case
            session.getController().getTransportControls().stop();

            // Selected track
            int selectId = extras != null ? extras.getInt("selectId") : 0;
            if (selectId > 0) {
                provider.setSelectId(selectId);
                provider.setPosition(0);
            }

            // Play collection, ampache catalog or selected track
            session.getController().getTransportControls().play();
        }

        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            if (TextUtils.isEmpty(query)) {
                // The user provided generic string e.g. 'Play music'
                session.getController().getTransportControls().play();
            } else {
                super.onPlayFromSearch(query, extras);
            }
        }

        @Override
        public void onPause() {
            player.pause();
            progress.suspend();

            abandonAudioFocus();

            if (myNoisyAudioRegistred) {
                unregisterReceiver(myNoisyAudioReceiver);
                myNoisyAudioRegistred = false;
            }

            stateBuilder.setState(PlaybackStateCompat.STATE_PAUSED, player.getCurrentPosition(), 0);
            session.setPlaybackState(stateBuilder.build());

            showNotification();

            // On sauvegarde la position de piste en cours
            saveTrack(provider.getCurrentId(), player.getCurrentPosition());
        }

        @Override
        public void onSkipToPrevious() {
            saveTrack(0, 0);
            progress.stop();
            provider.setPosition(0);
            provider.setSelectId(provider.getCurrentId());
            session.getController().getTransportControls().play();
        }

        @Override
        public void onSkipToNext() {
            saveTrack(0, 0);
            progress.stop();
            provider.setPosition(0);
            provider.updateState("skip");
            session.getController().getTransportControls().play();
        }

        @Override
        public void onStop() {
            if (player.isPlaying()) {
                player.stop();
            }
            if (progress.isStarted()) {
                progress.stop();
            }

            abandonAudioFocus();

            if (myNoisyAudioRegistred) {
                unregisterReceiver(myNoisyAudioReceiver);
                myNoisyAudioRegistred = false;
            }

            // Submit unconnection task
            if (session.isActive()) {
                AmpSession ampSession = AmpSession.getInstance(getApplicationContext());
                Future<?> task = ampSession.getExecutor().submit(() -> {
                    try {
                        if (ampSession.hasValidAuth()) {
                            ampSession.unconnect();
                        }
                    } catch (Exception e) {
                        Bundle args = new Bundle();
                        args.putString("message", e.getMessage());
                        session.sendSessionEvent("onError", args);
                    }
                });
                ampSession.setTask(task);
            }

            // Upddate state
            stateBuilder.setState(PlaybackStateCompat.STATE_STOPPED, 0, 0);
            session.setPlaybackState(stateBuilder.build());
            session.setActive(false);

            stopForeground(true);

            stopSelf();
        }
    }

    private class AmpSessionCallback extends MediaSessionCallback {
        @Override
        public void onPlay() {
            try {
                startService(new Intent(MediaPlaybackService.this, MediaPlaybackService.class));
                AmpSession ampSession = AmpSession.getInstance(getApplicationContext());
                ampSession.waitTaskComplete();

                if (!progress.isStarted()) {
                    Media media = provider.selectTrack();
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(MediaPlaybackService.this);
                    boolean test = prefs.getBoolean("test", false);
                    int duration = test ? TEST_DURATION : media.getDuration() * 1000;

                    // Set session MediaMetadata
                    metaDataBuilder.putString(MediaMetadata.METADATA_KEY_MEDIA_ID, media.keyMediaId())
                            .putString(MediaMetadata.METADATA_KEY_TITLE, media.getTitle())
                            .putString(MediaMetadata.METADATA_KEY_ALBUM, media.getAlbum())
                            .putString(MediaMetadata.METADATA_KEY_ARTIST, media.getArtist())
                            .putLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER, provider.getTotalRead()+1) // A tester
                            .putLong(MediaMetadata.METADATA_KEY_NUM_TRACKS, provider.getTotal()) // A tester
                            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
                    session.setMetadata(metaDataBuilder.build());

                    // Start localplay
                    ampSession.getExecutor().execute(() -> {
                        try {
                            if (!ampSession.hasValidAuth()) {
                                ampSession.connect();
                            }
                            if (!session.isActive()) {
                                ampSession.checkAction("stop", null);
                            }
                            loadMediaThumbnail(ampSession.get_art_url(media.getMediaId()));
                            ampSession.localplay_add(media.getMediaId());
                            ampSession.localplay_play();
                            keepAwake();
                        } catch (Exception e) {
                            Bundle args = new Bundle();
                            args.putString("message", e.getMessage());
                            session.sendSessionEvent("onError", args);
                            return;
                        }
                        ampSession.getHandler().post(() -> {
                            session.setActive(true);
                            progress.start(duration, MediaPlaybackService.this);

                            // Send session event
                            Bundle bundle = new Bundle();
                            bundle.putInt("id", media.getId());
                            bundle.putString("title", media.getTitle());
                            bundle.putString("album", media.getAlbum());
                            bundle.putString("artist", media.getArtist());
                            bundle.putInt("duration", duration);
                            bundle.putString("albumKey", media.getAlbumKey());
                            bundle.putInt("current", provider.getTotalRead()+1);
                            bundle.putInt("total", provider.getTotal());
                            bundle.putString("dbName", provider.getDbName());
                            session.sendSessionEvent("onTrackSelect", bundle);

                            // Update state and notif
                            stateBuilder.setState(PlaybackStateCompat.STATE_PLAYING, 0, 1.0f);
                            session.setPlaybackState(stateBuilder.build());
                            showNotification();
                        });
                    });
                } else {
                    long position = session.getController().getPlaybackState().getPosition();
                    ampSession.getExecutor().execute(() -> {
                        try {
                            if (!ampSession.hasValidAuth()) {
                                ampSession.connect();
                            }
                            ampSession.checkAction("pause", mediaFromMetadata());
                            ampSession.localplay_play();
                            keepAwake();
                        } catch (Exception e) {
                            Bundle args = new Bundle();
                            args.putString("message", e.getMessage());
                            session.sendSessionEvent("onError", args);
                            return;
                        }
                        ampSession.getHandler().post(() -> {
                            progress.resume();
                            stateBuilder.setState(PlaybackStateCompat.STATE_PLAYING, position, 1.0f);
                            session.setPlaybackState(stateBuilder.build());
                            showNotification();
                        });
                    });
                }
            } catch (PlayEndException e) {
                Bundle args = new Bundle();
                args.putInt("code", 2);
                args.putString("message", e.getMessage());
                session.sendSessionEvent("onError", args);
                session.getController().getTransportControls().stop();
            } catch (Exception e) {
                Bundle args = new Bundle();
                args.putString("message", e.getMessage());
                session.sendSessionEvent("onError", args);
            }
        }

        @Override
        public void onPause() {
            AmpSession ampSession = AmpSession.getInstance(getApplicationContext());
            ampSession.getExecutor().execute(() -> {
                try {
                    if (!ampSession.hasValidAuth()) {
                        ampSession.connect();
                    }
                    ampSession.checkAction("play", mediaFromMetadata());
                    ampSession.localplay_pause();
                } catch (Exception e) {
                    Bundle args = new Bundle();
                    args.putString("message", e.getMessage());
                    session.sendSessionEvent("onError", args);
                    return;
                } finally {
                    letSleep();
                }
                ampSession.getHandler().post(() -> {
                    progress.suspend();
                    int position = (int)session.getController().getPlaybackState().getPosition();
                    stateBuilder.setState(PlaybackStateCompat.STATE_PAUSED, position, 0);
                    session.setPlaybackState(stateBuilder.build());
                    showNotification();
                    saveTrack(provider.getCurrentId(), position);
                });
            });
        }

        @Override
        public void onStop() {
            progress.stop();

            // Submit unconnection task
            if (session.isActive()) {
                AmpSession ampSession = AmpSession.getInstance(getApplicationContext());
                Future<?> task = ampSession.getExecutor().submit(() -> {
                    try {
                        if (!ampSession.hasValidAuth()) {
                            ampSession.connect();
                        }
                        ampSession.checkAction(null, mediaFromMetadata());
                        ampSession.localplay_stop();
                        ampSession.unconnect();
                    } catch (Exception e) {
                        Bundle args = new Bundle();
                        args.putString("message", e.getMessage());
                        session.sendSessionEvent("onError", args);
                    }
                });
                ampSession.setTask(task);
            }

            stateBuilder.setState(PlaybackStateCompat.STATE_STOPPED, 0, 0);
            session.setPlaybackState(stateBuilder.build());
            session.setActive(false);

            letSleep();
            stopForeground(true);
            stopSelf();
        }
    }

    private void showNotification() {
        MediaControllerCompat controller = session.getController();
        MediaMetadataCompat mediaMetadata = controller.getMetadata();
        String title = mediaMetadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        String album = mediaMetadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
        String artist = mediaMetadata.getString(MediaMetadataCompat.METADATA_KEY_ARTIST);
        Bitmap thumbnail = mediaMetadata.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART);
        String contentTitle = MediaProvider.getTrackLabel(title, "", "");
        String contentText = MediaProvider.getTrackLabel("", album, artist);

        // Create an explicit intent for an Activity in your app
        Intent intent = new Intent(MediaPlaybackService.this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(MediaPlaybackService.this, 0, intent, PendingIntent.FLAG_IMMUTABLE);

        // Create an action intent for stopping the service
        Intent stopIntent = new Intent(this, MediaPlaybackService.class);
        stopIntent.setAction("close");
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        // Build notification
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL);

        builder
            // Add the metadata for the currently playing track
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            //.setSubText(provider.getSummary())

            // Enable launching the app by clicking the notification
            .setContentIntent(pendingIntent)

            // Stop the service when the notification is swiped away
            .setDeleteIntent(stopPendingIntent)

            // Make the transport controls visible on the lockscreen
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

            // Add an app icon and set its accent color
            // Be careful about the color
            .setSmallIcon(R.drawable.ic_stat_audio)
            .setLargeIcon(thumbnail)

            // Add a pause button
            .addAction(new NotificationCompat.Action(
                controller.getPlaybackState().getState() == PlaybackStateCompat.STATE_PLAYING ? R.drawable.ic_action_pause : R.drawable.ic_action_play, "Resume",
                MediaButtonReceiver.buildMediaButtonPendingIntent(this, ACTION_PLAY_PAUSE)))

            // Add a cancel button
            .addAction(new NotificationCompat.Action(
                R.drawable.ic_action_cancel, "Stop", stopPendingIntent))

            // Take advantage of MediaStyle features
            .setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1));

        // Display the notification and place the service in the foreground
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, builder.build());
        }
    }

    private void showNotification(String title, String msg, int icon) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        // Create an explicit intent for an Activity in your app
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(MediaPlaybackService.this, 0, intent, PendingIntent.FLAG_IMMUTABLE);

        // Build notification
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL);

        builder
                // Add the metadata for the currently playing track
                .setContentTitle(title)
                .setContentText(msg)

                // Enable launching the app by clicking the notification
                .setContentIntent(pendingIntent)

                .setAutoCancel(true)

                // Make the transport controls visible on the lockscreen
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

                // Add an app icon and set its accent color
                // Be careful about the color
                .setSmallIcon(icon)

                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(msg));

        NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);

        notificationManager.notify(3, builder.build());
    }

    private class BecomingNoisyReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                session.getController().getTransportControls().pause();
            }
        }
    }

    private class ProgressThread implements Runnable {
        private Thread blinker = null;
        private boolean threadSuspended;
        private int currentPosition;
        private int total;
        private MediaPlayer mp;
        private MediaPlayer.OnCompletionListener callback;

        public void start(MediaPlayer mp) {
            currentPosition = 0;
            this.mp = mp;
            total = mp.getDuration();
            threadSuspended = false;
            blinker = new Thread(this);
            blinker.start();
            this.callback = null;
        }

        public void start(int duration, MediaPlayer.OnCompletionListener callback) {
            currentPosition = 0;
            total = duration;
            threadSuspended = false;
            blinker = new Thread(this);
            blinker.start();
            mp = null;
            this.callback = callback;
        }

        public void suspend() {
            threadSuspended = true;
        }

        public void resume() {
            threadSuspended = false;
            synchronized (blinker) {
                blinker.notify();
            }
        }

        public void stop() {
            if (blinker != null) {
                blinker.interrupt();
                blinker = null;
            }
        }

        public boolean isStarted() {
            return blinker != null && !blinker.isInterrupted();
        }

        @Override
        public void run() {
            Bundle extras = new Bundle();

            while (currentPosition < total) {
                try {
                    Thread.sleep(1000);
                    currentPosition = mp != null ? mp.getCurrentPosition() : currentPosition + 1000;
                    PlaybackStateCompat state = session.getController().getPlaybackState();
                    stateBuilder.setState(state.getState(), currentPosition, state.getPlaybackSpeed());
                    session.setPlaybackState(stateBuilder.build());
                    extras.putInt("position", currentPosition);
                    session.sendSessionEvent("onTrackProgress", extras);
                    session.setExtras(extras);
                    if (threadSuspended) {
                        synchronized (blinker) {
                            blinker.wait();
                        }
                    }
                } catch (Exception e) {
                    return;
                }
            }

            if (callback != null) {
                callback.onCompletion(null);
            }
        }
    }
}
