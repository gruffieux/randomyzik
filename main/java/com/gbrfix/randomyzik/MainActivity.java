package com.gbrfix.randomyzik;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.net.Uri;
import android.os.Build;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatToggleButton;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import android.os.PowerManager;
import android.provider.Settings;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class MainActivity extends AppCompatActivity implements SharedPreferences.OnSharedPreferenceChangeListener {
    final int MY_PERSMISSIONS_REQUEST_STORAGE = 1;
    final static int NOTIFICATION_ID = 2;
    final static String NOTIFICATION_CHANNEL = "Information channel";
    DbService dbService = null;
    MediaBrowserCompat mediaBrowser = null;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("mm:ss", Locale.US);
    private final Media currentTrack = new Media();

    private final MediaControllerCompat.Callback controllerCallback = new MediaControllerCompat.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackStateCompat state) {
            ImageButton playBtn = findViewById(R.id.play);
            ImageButton rewBtn = findViewById(R.id.rew);
            ImageButton fwdBtn = findViewById(R.id.fwd);

            int color = getColor(R.color.colorAccent);
            boolean enabled = state.getState() != PlaybackStateCompat.STATE_CONNECTING && state.getState() != PlaybackStateCompat.STATE_BUFFERING;
            playBtn.setEnabled(enabled);
            playBtn.setColorFilter(enabled ? color : Color.GRAY);
            playBtn.setImageResource(state.getState() == PlaybackStateCompat.STATE_PLAYING ? R.drawable.ic_action_pause : R.drawable.ic_action_play);

            enabled = state.getState() == PlaybackStateCompat.STATE_PLAYING;
            rewBtn.setEnabled(enabled);
            rewBtn.setColorFilter(enabled ? color : Color.GRAY);
            fwdBtn.setEnabled(enabled);
            fwdBtn.setColorFilter(enabled ? color : Color.GRAY);

            if (state.getState() == PlaybackStateCompat.STATE_STOPPED) {
                TextView positionLabel = findViewById(R.id.position);
                TextView durationLabel = findViewById(R.id.duration);
                ProgressBar progressBar = findViewById(R.id.progressBar);
                clearTrackInfoMsg();
                positionLabel.setText("");
                durationLabel.setText("");
                progressBar.setProgress(0);
                progressBar.setMax(0);
            }
        }

        @Override
        public void onSessionEvent(String event, final Bundle extras) {
            TextView positionLabel;
            ProgressBar progressBar;
            RecyclerView listView = findViewById(R.id.playlist);
            TrackCursorAdapter adapter = (TrackCursorAdapter) listView.getAdapter();

            switch (event) {
                case "onChangeMode":
                    AppCompatToggleButton modeBtn = findViewById(R.id.mode);
                    modeBtn.setChecked(extras.getInt("mode") == MediaProvider.MODE_ALBUM);
                    break;
                case "onTrackSelect":
                    currentTrack.setId(extras.getInt("id"));
                    currentTrack.setDbName(extras.getString("dbName"));
                    int duration = extras.getInt("duration");
                    String title = extras.getString("title");
                    String album = extras.getString("album");
                    currentTrack.setAlbum(album);
                    String artist = extras.getString("artist");
                    currentTrack.setArtist(artist);
                    int current = extras.getInt("current");
                    int total = extras.getInt("total");
                    positionLabel = findViewById(R.id.position);
                    positionLabel.setText(dateFormat.format(new Date(0)));
                    TextView durationLabel = findViewById(R.id.duration);
                    durationLabel.setText(dateFormat.format(new Date(duration)));
                    progressBar = findViewById(R.id.progressBar);
                    progressBar.setProgress(0);
                    progressBar.setMax(duration);
                    String msg = MediaProvider.getTrackCounter(current, total);
                    msg += " " + MediaProvider.getTrackLabel(title, album, artist);
                    infoMsg(msg, getColor(R.color.colorPrimaryDark));
                    if (adapter != null) {
                        adapter.setCurrentTrack(currentTrack);
                        adapter.getCurrentItems();
                    }
                    break;
                case "onTrackProgress":
                    int position = extras.getInt("position");
                    positionLabel = findViewById(R.id.position);
                    positionLabel.setText(dateFormat.format(new Date(position)));
                    progressBar = findViewById(R.id.progressBar);
                    progressBar.setProgress(position);
                    break;
                case "onTrackRead":
                    boolean last = extras.getBoolean("last");
                    if (last) {
                        if (adapter != null) {
                            adapter.setCurrentTrack(null);
                        }
                        infoMsg(getString(R.string.info_play_end), getColor(R.color.colorAccent));
                        infoNotification(0, getString(R.string.info_play_end), MainActivity.class);
                        Intent intent = new Intent(MainActivity.this, MediaPlaybackService.class);
                        intent.setAction("close");
                        startService(intent);
                    }
                    reloadList();
                    break;
                case "onError":
                    int code = extras.getInt("code");
                    String errorMsg = extras.getString("message");
                    infoMsg(errorMsg, Color.RED);
                    switch (code) {
                        case 2:
                            break;
                        case 1:
                            infoNotification(1, errorMsg, MainActivity.class);
                            break;
                        default:
                            Intent intent = new Intent(MainActivity.this, MediaPlaybackService.class);
                            intent.setAction("stop");
                            startService(intent);
                    }
                    break;
            }

            super.onSessionEvent(event, extras);
        }
    };

    private final MediaBrowserCompat.ConnectionCallback browserConnection = new MediaBrowserCompat.ConnectionCallback() {
        @Override
        public void onConnected() {
            try {
                // Get the token for the MediaSession
                MediaSessionCompat.Token token = mediaBrowser.getSessionToken();

                // Create a MediaControllerCompat
                MediaControllerCompat mediaController = new MediaControllerCompat(MainActivity.this, token);
                MediaControllerCompat.setMediaController(MainActivity.this, mediaController);

                mediaController.registerCallback(controllerCallback);
            } catch (IllegalStateException e) {
                Log.v("IllegalStateException", Objects.requireNonNull(e.getMessage()));
            }

            // Finish building the UI
            buildTransportControls();
        }

        @Override
        public void onConnectionSuspended() {
            // The Service has crashed. Disable transport controls until it automatically reconnects
        }

        @Override
        public void onConnectionFailed() {
            // The Service has refused our connection
        }

        void buildTransportControls() {
            ImageButton playBtn = findViewById(R.id.play);
            ImageButton rewBtn = findViewById(R.id.rew);
            ImageButton fwdBtn = findViewById(R.id.fwd);
            AppCompatToggleButton modeBtn = findViewById(R.id.mode);
            TextView positionLabel = findViewById(R.id.position);
            TextView durationLabel = findViewById(R.id.duration);
            ProgressBar progressBar = findViewById(R.id.progressBar);
            RecyclerView listView = findViewById(R.id.playlist);
            TrackCursorAdapter adapter = (TrackCursorAdapter)listView.getAdapter();

            int state = MediaControllerCompat.getMediaController(MainActivity.this).getPlaybackState().getState();
            int color = getColor(R.color.colorAccent);

            // Set media button state
            playBtn.setEnabled(true);
            playBtn.setColorFilter(color);
            playBtn.setImageResource(state == PlaybackStateCompat.STATE_PLAYING ? R.drawable.ic_action_pause : R.drawable.ic_action_play);
            rewBtn.setEnabled(state == PlaybackStateCompat.STATE_PLAYING);
            rewBtn.setColorFilter(state == PlaybackStateCompat.STATE_PLAYING ? color : Color.GRAY);
            fwdBtn.setEnabled(state == PlaybackStateCompat.STATE_PLAYING);
            fwdBtn.setColorFilter(state == PlaybackStateCompat.STATE_PLAYING ? color : Color.GRAY);

            // Set mode from settings
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(MainActivity.this);
            int mode = prefs.getInt("mode", MediaProvider.MODE_TRACK);
            modeBtn.setChecked(mode == MediaProvider.MODE_ALBUM);

            // Set controls info with current track
            if (state == PlaybackStateCompat.STATE_PLAYING || state == PlaybackStateCompat.STATE_PAUSED) {
                int duration, position;
                color = getColor(R.color.colorPrimaryDark);
                MediaMetadataCompat metaData = MediaControllerCompat.getMediaController(MainActivity.this).getMetadata();
                currentTrack.parseKeyMediaId(metaData.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
                currentTrack.setArtist(metaData.getString(MediaMetadata.METADATA_KEY_ARTIST));
                currentTrack.setAlbum(metaData.getString(MediaMetadata.METADATA_KEY_ALBUM));
                if (adapter != null) {
                    adapter.setCurrentTrack(currentTrack);
                    adapter.getCurrentItems();
                }
                duration = (int) metaData.getLong(MediaMetadata.METADATA_KEY_DURATION);
                Bundle extras = MediaControllerCompat.getMediaController(MainActivity.this).getExtras();
                position = extras != null ? extras.getInt("position") : 0;
                String msg = MediaProvider.getTrackCounter((int)metaData.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER), (int)metaData.getLong(MediaMetadata.METADATA_KEY_NUM_TRACKS));
                msg += " " + MediaProvider.getTrackLabel(metaData.getString(MediaMetadata.METADATA_KEY_TITLE), metaData.getString(MediaMetadata.METADATA_KEY_ALBUM), metaData.getString(MediaMetadata.METADATA_KEY_ARTIST));
                infoMsg(msg, color);
                progressBar.setMax(duration);
                progressBar.setProgress(position);
                durationLabel.setText(dateFormat.format(new Date(duration)));
                positionLabel.setText(dateFormat.format(new Date(position)));
            } else if (state == PlaybackStateCompat.STATE_STOPPED || state == PlaybackStateCompat.STATE_NONE) {
                clearTrackInfoMsg();
                durationLabel.setText("");
                positionLabel.setText("");
                progressBar.setMax(0);
                progressBar.setProgress(0);
                if (adapter != null) {
                    adapter.setCurrentTrack(null);
                    adapter.getCurrentItems();
                }
            }

            // Handle play button
            playBtn.setOnClickListener(v -> {
                int state1 = MediaControllerCompat.getMediaController(MainActivity.this).getPlaybackState().getState();
                if (state1 == PlaybackStateCompat.STATE_PLAYING) {
                    MediaControllerCompat.getMediaController(MainActivity.this).getTransportControls().pause();
                } else {
                    MediaControllerCompat.getMediaController(MainActivity.this).getTransportControls().play();
                }
            });

            // Handle rewind button
            rewBtn.setOnClickListener(v -> MediaControllerCompat.getMediaController(MainActivity.this).getTransportControls().skipToPrevious());

            // Handle forward button
            fwdBtn.setOnClickListener(v -> MediaControllerCompat.getMediaController(MainActivity.this).getTransportControls().skipToNext());

            // Handle mode switcher
            modeBtn.setOnCheckedChangeListener((compoundButton, b) -> {
                int val = b ? MediaProvider.MODE_ALBUM : MediaProvider.MODE_TRACK;

                // Save mode as preferences
                SharedPreferences.Editor editor = prefs.edit();
                editor.putInt("mode", val);
                editor.apply();

                // Send action to browser service (Depracated)
                Bundle args = new Bundle();
                args.putInt("mode", val);
                mediaBrowser.sendCustomAction("changeMode", args, null);
            });
        }
    };

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == MY_PERSMISSIONS_REQUEST_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Permission was granted, app can run
                init(1);
                if (mediaBrowser != null && !mediaBrowser.isConnected()) {
                    mediaBrowser.connect();
                }
            } else {
                // Permission denied, display info
                init(0);
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);
        setContentView(R.layout.main_activity);

        RecyclerView listView = findViewById(R.id.playlist);

        // Edge to edge compatibility
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { // Android 11+
            View mainView = findViewById(R.id.mainView);
            View navBack = findViewById(R.id.navBack);
            View rewBtn = findViewById(R.id.rew);
            View modeBtn = findViewById(R.id.mode);

            // Hide and show system bar
            Window window = getWindow();
            WindowInsetsControllerCompat windowInsetsController =
                    WindowCompat.getInsetsController(window, window.getDecorView());
            windowInsetsController.hide(WindowInsetsCompat.Type.systemBars());
            windowInsetsController.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            );

            // Handle insets to avoid hidden buttons
            ViewCompat.setOnApplyWindowInsetsListener(mainView, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());

                // Playlist
                listView.setPadding(systemBars.left, systemBars.top, 0, 0);

                // Floating navigation button
                ConstraintLayout.LayoutParams navParams = (ConstraintLayout.LayoutParams) navBack.getLayoutParams();
                navParams.topMargin = systemBars.top + 24;
                navParams.rightMargin = systemBars.right + 24;
                navBack.setLayoutParams(navParams);

                // Rewind button
                ConstraintLayout.LayoutParams rewParams = (ConstraintLayout.LayoutParams) rewBtn.getLayoutParams();
                rewParams.leftMargin = systemBars.left;
                rewBtn.setLayoutParams(rewParams);

                // Mode button
                ConstraintLayout.LayoutParams modeParams = (ConstraintLayout.LayoutParams) modeBtn.getLayoutParams();
                modeParams.rightMargin = systemBars.right;
                modeBtn.setLayoutParams(modeParams);

                return WindowInsetsCompat.CONSUMED;
            });
        }

        // Cursor adapter pour la listeView
        TrackCursorAdapter adapter = new TrackCursorAdapter(this, currentTrack);
        adapter.getRootItems();
        listView.setLayoutManager(new LinearLayoutManager(this));
        listView.setAdapter(adapter);

        // Important to verify the 3 cases to avoid MediaBrowser connection conflicts
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // Android 13+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, MY_PERSMISSIONS_REQUEST_STORAGE);
                return;
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { // Android 10-12
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, MY_PERSMISSIONS_REQUEST_STORAGE);
                return;
            }
        } else { // Android 9-
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, MY_PERSMISSIONS_REQUEST_STORAGE);
                return;
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL, "Information notification", NotificationManager.IMPORTANCE_LOW);
            channel.setVibrationPattern(null);
            notificationManager.createNotificationChannel(channel);
        }

        init(1);
    }

    @Override
    public boolean onCreateOptionsMenu(@NonNull Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_settings) {
            Intent settingsIntent = new Intent(this, SettingsActivity.class);
            startActivity(settingsIntent);
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Set the right permission for SDK version (cf manifest file)
        // Important to verify the 3 cases to avoid MediaBrowser connection conflicts
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // Android 13+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { // Android 10-12
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        } else { // Android 9-
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean amp = prefs.getBoolean("amp", false);

        if (amp) {
            updateCatalogs(true);
            boolean streaming = prefs.getBoolean("amp_streaming", false);
            if (!streaming) {
                ignoreBatteryOptimization();
            }
        } else {
            reloadList();
        }

        if (mediaBrowser != null) {
            mediaBrowser.connect();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (MediaControllerCompat.getMediaController(MainActivity.this) != null) {
            MediaControllerCompat.getMediaController(MainActivity.this).unregisterCallback(controllerCallback);
        }

        if (mediaBrowser != null) {
            mediaBrowser.disconnect();
        }
    }

    protected void init(int perms) {
        // On récup les éléments de l'UI
        ImageButton playBtn = findViewById(R.id.play);
        ImageButton rewBtn = findViewById(R.id.rew);
        ImageButton fwdBtn = findViewById(R.id.fwd);

        playBtn.setEnabled(false);
        playBtn.setColorFilter(Color.GRAY);
        rewBtn.setEnabled(false);
        rewBtn.setColorFilter(Color.GRAY);
        fwdBtn.setEnabled(false);
        fwdBtn.setColorFilter(Color.GRAY);

        // Read preferences
        AppCompatToggleButton modeBtn = findViewById(R.id.mode);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        int mode = prefs.getInt("mode", MediaProvider.MODE_TRACK);
        modeBtn.setChecked(mode == MediaProvider.MODE_ALBUM);

        // Write test preference
        SharedPreferences.Editor editor = prefs.edit();
        editor.putBoolean("test", false);
        editor.apply();

        try {
            if (perms == 1) {
                mediaBrowser = new MediaBrowserCompat(this, new ComponentName(this, MediaPlaybackService.class), browserConnection, null);

                dbService = new DbService(this);
                dbService.register();

                dbService.setDbSignalListener(new DbSignal() {
                    @Override
                    public void onScanStart() {
                        runOnUiThread(() -> {
                            TextView infoMsg = findViewById(R.id.infoMsg);
                            ColorStateList colors = infoMsg.getTextColors();
                            int color = getColor(R.color.colorAccent);
                            if (infoMsg.getText().equals("") || colors.getDefaultColor() != getColor(R.color.colorPrimaryDark)) {
                                infoMsg(getString(R.string.info_scanning), color);
                            }
                        });
                    }

                    @Override
                    public void onScanCompleted(int catalogId, int total, boolean update, boolean all) {
                        runOnUiThread(() -> {
                            if (all) {
                                TextView infoMsg = findViewById(R.id.infoMsg);
                                if (infoMsg.getText().equals(getString(R.string.info_scanning))) {
                                    infoMsg.setText("");
                                }
                            }
                            playBtn.setEnabled(true);
                        });
                        if (!update) {
                            return;
                        }
                        reloadList();
                    }

                    @Override
                    public void onError(String msg) {
                        runOnUiThread(() -> {
                            infoMsg(msg, Color.RED);
                            playBtn.setEnabled(false);
                            rewBtn.setEnabled(false);
                            fwdBtn.setEnabled(false);
                        });
                    }
                });
            } else {
                throw new Exception(getString(R.string.err_no_perms));
            }
        } catch (Exception e) {
            playBtn.setEnabled(false);
            rewBtn.setEnabled(false);
            fwdBtn.setEnabled(false);
            infoMsg(e.getMessage(), Color.RED);
        }

        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Sélection de la piste en cours
        TextView trackInfo = findViewById(R.id.infoMsg);
        RecyclerView listView = findViewById(R.id.playlist);
        trackInfo.setOnClickListener(v -> {
            TrackCursorAdapter adapter = (TrackCursorAdapter) listView.getAdapter();
            if (adapter != null && currentTrack.getId() > 0) {
                int pos = adapter.findView(currentTrack);
                if (pos != -1) {
                    listView.scrollToPosition(pos);
                }
            }
        });

        PreferenceManager.getDefaultSharedPreferences(this).registerOnSharedPreferenceChangeListener(this);
    }

    public void clearTrackInfoMsg() {
        TextView infoMsg = findViewById(R.id.infoMsg);
        ColorStateList colors = infoMsg.getTextColors();
        if (colors.getDefaultColor() == getColor(R.color.colorPrimaryDark)) {
            infoMsg.setText("");
        }
    }

    public void infoMsg(String msg, int color) {
        TextView infoMsg = findViewById(R.id.infoMsg);
        infoMsg.setTextColor(color);
        infoMsg.setText(msg);
    }

    public void infoNotification(int level, String contentText, Class activityClass) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        // Create an explicit intent for an Activity in your app
        Intent intent = new Intent(this, activityClass);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);

        // Build notification
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL);

        builder
                // Add the metadata for the currently playing track
                .setContentTitle(getString(level > 0 ? R.string.error : R.string.info))
                .setContentText(contentText)

                // Enable launching the app by clicking the notification
                .setContentIntent(pendingIntent)

                .setAutoCancel(true)

                // Make the transport controls visible on the lockscreen
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

                // Add an app icon and set its accent color
                // Be careful about the color
                .setSmallIcon(level > 0 ? android.R.drawable.ic_delete : android.R.drawable.ic_dialog_info)

                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(contentText));

        NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);

        notificationManager.notify(NOTIFICATION_ID, builder.build());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle bundle) {
        super.onSaveInstanceState(bundle);

        RecyclerView listView = findViewById(R.id.playlist);
        TrackCursorAdapter adapter = (TrackCursorAdapter) listView.getAdapter();

        if (adapter != null) {
            bundle.putString("listDb", adapter.getDbName());
            bundle.putInt("listLevel", adapter.getListLevel());
            bundle.putInt("listRoot", adapter.getRootId());
            bundle.putString("listArtist", adapter.getArtist());
            bundle.putString("listAlbum", adapter.getAlbum());
            bundle.putIntegerArrayList("parentPos", adapter.getParentPos());
        }
    }

    @Override
    public void onRestoreInstanceState(@NonNull Bundle bundle) {
        super.onRestoreInstanceState(bundle);

        RecyclerView listView = findViewById(R.id.playlist);
        TrackCursorAdapter adapter = (TrackCursorAdapter) listView.getAdapter();

        if (adapter != null) {
            adapter.setDbName(bundle.getString("listDb"));
            adapter.setListLevel(bundle.getInt("listLevel"));
            adapter.setRootId(bundle.getInt("listRoot"));
            adapter.setArtist(bundle.getString("listArtist"));
            adapter.setAlbum(bundle.getString("listAlbum"));
            adapter.setParentPos(bundle.getIntegerArrayList("parentPos"));
            adapter.getCurrentItems();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (dbService != null) {
            dbService.unregister();
        }

        PreferenceManager.getDefaultSharedPreferences(this).unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
    }

    public void ignoreBatteryOptimization(){
        Intent intent = new Intent();
        String packageName = getPackageName();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);

        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            intent.setAction(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + packageName));
            startActivity(intent);
        }
    }

    public void reloadList() {
        RecyclerView listView = findViewById(R.id.playlist);
        TrackCursorAdapter adapter = (TrackCursorAdapter) listView.getAdapter();
        if (adapter != null) {
            adapter.getCurrentItems();
        }
    }

    public void updateCatalogs(boolean reloadList) {
        AmpSession ampSession = AmpSession.getInstance(this);
        ampSession.getExecutor().execute(() -> {
            Map<String, String> cats;
            try {
                if (!ampSession.hasValidAuth()) {
                    ampSession.connect();
                }
                cats = ampSession.catalogs();
            } catch (Exception e) {
                cats = null;
            }
            final Map<String, String> catalogs = cats;
            if (catalogs != null) {
                ampSession.getHandler().post(() -> {
                    CharSequence[] entries = catalogs.keySet().toArray(new String[0]);
                    CharSequence[] values = catalogs.values().toArray(new String[0]);
                    SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(this).edit();
                    editor.putString("amp_catalog_entries", String.join(";", entries));
                    editor.putString("amp_catalog_values", String.join(";", values));
                    editor.apply();
                    if (reloadList) {
                        reloadList();
                    }
                });
            }
        });
    }
}
