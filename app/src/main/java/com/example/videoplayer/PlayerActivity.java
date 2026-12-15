package com.example.videoplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.media.AudioManager;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen player: lock, aspect modes, PiP, audio-only, repeat, shuffle, speed,
 * HW/SW decoding, audio/subtitle tracks, playlist, chapters and touch gestures.
 */
public class PlayerActivity extends Activity {

    private static final int REQ_SUBTITLE = 10;
    private static final long CONTROLS_TIMEOUT_MS = 4000;

    private static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f};
    private static final int[] RESIZE_MODES = {
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            AspectRatioFrameLayout.RESIZE_MODE_FILL};
    private static final String[] RESIZE_NAMES = {"Fit", "Crop to fill", "Stretch"};

    /** Picks only software decoders (falls back to all if none exist for the format). */
    private static final MediaCodecSelector SW_SELECTOR = (mime, secure, tunneling) -> {
        List<MediaCodecInfo> all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling);
        List<MediaCodecInfo> sw = new ArrayList<>();
        for (MediaCodecInfo info : all) {
            if (!info.hardwareAccelerated) sw.add(info);
        }
        return sw.isEmpty() ? all : sw;
    };

    private View root;
    private View controls;
    private PlayerView playerView;
    private ImageButton btnPrev, btnPlay, btnNext, btnLock, btnAspect, btnPip, btnHeadphones;
    private ImageButton btnRepeat, btnShuffle, btnRotate, btnUnlock, btnSubs, btnAudio;
    private TextView tvTitle, tvHw, tvTime, tvChapter, tvSpeed, tvIndicator, tvAudioOnly;
    private ChapterSeekBar seek;

    private ExoPlayer player;
    private final List<MediaItem> mediaItems = new ArrayList<>();
    private List<ChapterParser.Chapter> chapters = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private AudioManager audio;

    private boolean softwareDecoding;
    private boolean locked;
    private boolean audioOnly;
    private boolean controlsVisible = true;
    private boolean scrubbing;
    private boolean orientationChosen;
    private int resizeIdx;
    private int orientIdx = -1;
    private float speed = 1f;
    private int repeatMode = Player.REPEAT_MODE_OFF;
    private boolean shuffle;
    private int tick;

    // gesture state
    private GestureDetector gestures;
    private ScaleGestureDetector scaler;
    private int gestureMode; // 0 none, 1 seek, 2 brightness, 3 volume
    private long gestureStartPos;
    private long gestureTarget;
    private float gestureStartBrightness;
    private int gestureStartVolume;
    private float scaleAccum = 1f;
    private boolean longPressing;
    private float speedBeforeLongPress = 1f;

    private final Runnable hideControlsRunnable = () -> {
        if (player != null && player.isPlaying() && !scrubbing) hideControls();
    };
    private final Runnable hideIndicatorRunnable = () -> tvIndicator.setVisibility(View.GONE);
    private final Runnable hideUnlockRunnable = () -> btnUnlock.setVisibility(View.GONE);
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    // ---- lifecycle --------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_player);

        prefs = Util.prefs(this);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        softwareDecoding = prefs.getBoolean("sw", false);

        bindViews();
        setupClicks();
        setupGestures();
        tvHw.setText(softwareDecoding ? "SW" : "HW");
        btnPip.setVisibility(Build.VERSION.SDK_INT >= 26 ? View.VISIBLE : View.GONE);

        ViewCompat.setOnApplyWindowInsetsListener(controls, (v, insets) -> {
            Insets in = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(in.left, in.top, in.right, in.bottom);
            return insets;
        });

        createPlayer();
        loadFromIntent(getIntent());
        handler.post(ticker);
        scheduleHide();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        loadFromIntent(intent);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProgress();
    }

    @Override
    protected void onStop() {
        super.onStop();
        saveProgress();
        if (player != null && !audioOnly) player.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (player != null && player.isPlaying() && !audioOnly && !locked) enterPip();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration config) {
        super.onPictureInPictureModeChanged(inPip, config);
        controls.setVisibility(inPip ? View.GONE : (controlsVisible ? View.VISIBLE : View.GONE));
        if (inPip) {
            tvIndicator.setVisibility(View.GONE);
        }
    }

    private void hideSystemUi() {
        WindowInsetsControllerCompat c =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsetsCompat.Type.systemBars());
    }

    // ---- setup ------------------------------------------------------------

    private void bindViews() {
        root = findViewById(R.id.root);
        controls = findViewById(R.id.controls);
        playerView = findViewById(R.id.player_view);
        btnPrev = findViewById(R.id.btn_prev);
        btnPlay = findViewById(R.id.btn_play);
        btnNext = findViewById(R.id.btn_next);
        btnLock = findViewById(R.id.btn_lock);
        btnAspect = findViewById(R.id.btn_aspect);
        btnPip = findViewById(R.id.btn_pip);
        btnHeadphones = findViewById(R.id.btn_headphones);
        btnRepeat = findViewById(R.id.btn_repeat);
        btnShuffle = findViewById(R.id.btn_shuffle);
        btnRotate = findViewById(R.id.btn_rotate);
        btnUnlock = findViewById(R.id.btn_unlock);
        btnSubs = findViewById(R.id.btn_subs);
        btnAudio = findViewById(R.id.btn_audio);
        tvTitle = findViewById(R.id.tv_title);
        tvHw = findViewById(R.id.tv_hw);
        tvTime = findViewById(R.id.tv_time);
        tvChapter = findViewById(R.id.tv_chapter);
        tvSpeed = findViewById(R.id.tv_speed);
        tvIndicator = findViewById(R.id.indicator);
        tvAudioOnly = findViewById(R.id.audio_only);
        seek = findViewById(R.id.seek);
    }

    private void setupClicks() {
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_playlist).setOnClickListener(v -> act(this::showPlaylist));
        btnAudio.setOnClickListener(v -> act(() -> showTrackDialog(C.TRACK_TYPE_AUDIO)));
        btnSubs.setOnClickListener(v -> act(() -> showTrackDialog(C.TRACK_TYPE_TEXT)));
        tvHw.setOnClickListener(v -> act(this::toggleDecoder));
        btnPlay.setOnClickListener(v -> act(this::togglePlay));
        btnPrev.setOnClickListener(v -> act(() -> player.seekToPrevious()));
        btnNext.setOnClickListener(v -> act(() -> {
            if (player.hasNextMediaItem()) player.seekToNextMediaItem();
        }));
        btnLock.setOnClickListener(v -> setLocked(true));
        btnUnlock.setOnClickListener(v -> setLocked(false));
        btnAspect.setOnClickListener(v -> act(() -> setResize((resizeIdx + 1) % RESIZE_MODES.length, true)));
        btnPip.setOnClickListener(v -> enterPip());
        btnHeadphones.setOnClickListener(v -> act(() -> setAudioOnly(!audioOnly)));
        btnRepeat.setOnClickListener(v -> act(this::cycleRepeat));
        btnShuffle.setOnClickListener(v -> act(this::toggleShuffle));
        btnRotate.setOnClickListener(v -> act(this::cycleOrientation));
        tvSpeed.setOnClickListener(v -> act(this::showSpeedDialog));
        tvChapter.setOnClickListener(v -> act(this::showChapterDialog));

        seek.setListener(new ChapterSeekBar.Listener() {
            @Override
            public void onScrubStart() {
                scrubbing = true;
                handler.removeCallbacks(hideControlsRunnable);
            }

            @Override
            public void onScrubMove(long positionMs) {
                tvTime.setText(Util.fmtTime(positionMs) + " / " + Util.fmtTime(duration()));
                updateChapterLabel(positionMs);
            }

            @Override
            public void onScrubStop(long positionMs) {
                scrubbing = false;
                if (player != null) player.seekTo(positionMs);
                scheduleHide();
            }
        });
    }

    /** Runs a control action then restarts the auto-hide timer. */
    private void act(Runnable r) {
        if (player == null) return;
        r.run();
        scheduleHide();
    }

    // ---- player -----------------------------------------------------------

    private void createPlayer() {
        DefaultRenderersFactory rf = new DefaultRenderersFactory(this);
        rf.setEnableDecoderFallback(true);
        if (softwareDecoding) rf.setMediaCodecSelector(SW_SELECTOR);

        DefaultTrackSelector selector = new DefaultTrackSelector(this);
        player = new ExoPlayer.Builder(this, rf)
                .setTrackSelector(selector)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(10_000)
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_LOCAL);
        player.setPlaybackSpeed(speed);
        player.setRepeatMode(repeatMode);
        player.setShuffleModeEnabled(shuffle);
        if (audioOnly) {
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
        }
        player.addListener(new PlayerListener());
        playerView.setPlayer(player);
        playerView.setResizeMode(RESIZE_MODES[resizeIdx]);
    }

    private void loadFromIntent(Intent in) {
        List<String> uris = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        String[] ex = in.getStringArrayExtra("uris");
        String[] exTitles = in.getStringArrayExtra("titles");
        int index = in.getIntExtra("index", 0);
        if (ex != null && ex.length > 0) {
            for (int i = 0; i < ex.length; i++) {
                uris.add(ex[i]);
                titles.add(exTitles != null && i < exTitles.length
                        ? exTitles[i] : Util.displayName(this, Uri.parse(ex[i])));
            }
        } else if (in.getData() != null) {
            Uri d = in.getData();
            uris.add(d.toString());
            titles.add(Util.displayName(this, d));
            index = 0;
        }
        if (uris.isEmpty()) {
            Toast.makeText(this, "Nothing to play", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (index < 0 || index >= uris.size()) index = 0;

        mediaItems.clear();
        for (int i = 0; i < uris.size(); i++) {
            mediaItems.add(new MediaItem.Builder()
                    .setUri(uris.get(i))
                    .setMediaId(uris.get(i))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(titles.get(i)).build())
                    .build());
        }
        long start = Util.resumePos(this, mediaItems.get(index).mediaId);
        player.setMediaItems(mediaItems, index, start);
        player.prepare();
        player.play();
        onItemChanged();
        updateAllIcons();
    }

    private final class PlayerListener implements Player.Listener {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updatePlayIcon();
            if (isPlaying) scheduleHide();
            else handler.removeCallbacks(hideControlsRunnable);
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            updatePlayIcon();
            updateNavIcons();
            if (state == Player.STATE_ENDED) {
                MediaItem it = player.getCurrentMediaItem();
                if (it != null) Util.saveProgress(PlayerActivity.this, it.mediaId, 0, 0);
                showControls();
            }
        }

        @Override
        public void onMediaItemTransition(MediaItem item, int reason) {
            onItemChanged();
        }

        @Override
        public void onVideoSizeChanged(VideoSize size) {
            if (!orientationChosen && size.width > 0 && size.height > 0 && !audioOnly) {
                boolean landscape = size.width * size.pixelWidthHeightRatio >= size.height;
                setRequestedOrientation(landscape
                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
        }

        @Override
        public void onTracksChanged(Tracks tracks) {
            btnSubs.setAlpha(tracks.containsType(C.TRACK_TYPE_TEXT) ? 1f : 0.5f);
            btnAudio.setAlpha(tracks.containsType(C.TRACK_TYPE_AUDIO) ? 1f : 0.5f);
        }

        @Override
        public void onRepeatModeChanged(int mode) {
            updateToggleIcons();
            updateNavIcons();
        }

        @Override
        public void onShuffleModeEnabledChanged(boolean enabled) {
            updateToggleIcons();
            updateNavIcons();
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            Toast.makeText(PlayerActivity.this,
                    "Can't play this video" + (error.getMessage() != null
                            ? ": " + error.getErrorCodeName() : ""),
                    Toast.LENGTH_LONG).show();
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem();
                player.prepare();
                player.play();
            }
            showControls();
        }
    }

    private void onItemChanged() {
        MediaItem item = player.getCurrentMediaItem();
        if (item == null) return;
        CharSequence title = item.mediaMetadata.title;
        tvTitle.setText(title == null ? item.mediaId : title);
        updateNavIcons();

        chapters = new ArrayList<>();
        seek.setChapters(null);
        tvChapter.setVisibility(View.GONE);

        final String id = item.mediaId;
        if (id.startsWith("http://") || id.startsWith("https://")) return;
        io.execute(() -> {
            List<ChapterParser.Chapter> found = readChapters(Uri.parse(id));
            runOnUiThread(() -> {
                MediaItem now = player == null ? null : player.getCurrentMediaItem();
                if (now == null || !id.equals(now.mediaId) || found.isEmpty()) return;
                chapters = found;
                long[] starts = new long[found.size()];
                for (int i = 0; i < starts.length; i++) starts[i] = found.get(i).startMs;
                seek.setChapters(starts);
                tvChapter.setVisibility(View.VISIBLE);
                updateChapterLabel(player.getCurrentPosition());
            });
        });
    }

    private List<ChapterParser.Chapter> readChapters(Uri uri) {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r");
             FileInputStream in = new FileInputStream(pfd.getFileDescriptor())) {
            return ChapterParser.parse(in.getChannel());
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private long duration() {
        long d = player == null ? 0 : player.getDuration();
        return d == C.TIME_UNSET || d < 0 ? 0 : d;
    }

    private void updateProgress() {
        if (player == null) return;
        long dur = duration();
        long pos = Math.max(0, player.getCurrentPosition());
        if (!scrubbing) {
            seek.setState(pos, player.getBufferedPosition(), dur);
            tvTime.setText(Util.fmtTime(pos) + " / " + Util.fmtTime(dur));
            updateChapterLabel(pos);
        }
        if (++tick % 10 == 0) saveProgress();
    }

    private void updateChapterLabel(long pos) {
        if (chapters.isEmpty()) return;
        int idx = 0;
        for (int i = 0; i < chapters.size(); i++) {
            if (chapters.get(i).startMs <= pos) idx = i;
        }
        tvChapter.setText(chapters.get(idx).title);
    }

    private void saveProgress() {
        if (player == null) return;
        MediaItem it = player.getCurrentMediaItem();
        if (it == null) return;
        long dur = player.getDuration();
        if (dur > 0 && dur != C.TIME_UNSET) {
            Util.saveProgress(this, it.mediaId, player.getCurrentPosition(), dur);
        }
    }

    // ---- icons ------------------------------------------------------------

    private void updateAllIcons() {
        updatePlayIcon();
        updateNavIcons();
        updateToggleIcons();
        tvSpeed.setText(Float.toString(speed));
    }

    private void updatePlayIcon() {
        if (player == null) return;
        boolean showPause = player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED;
        btnPlay.setImageResource(showPause ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void updateNavIcons() {
        if (player == null) return;
        btnNext.setAlpha(player.hasNextMediaItem() ? 1f : 0.35f);
        btnPrev.setAlpha(1f);
    }

    private void updateToggleIcons() {
        btnRepeat.setImageResource(repeatMode == Player.REPEAT_MODE_ONE
                ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        btnRepeat.setAlpha(repeatMode == Player.REPEAT_MODE_OFF ? 0.45f : 1f);
        btnShuffle.setAlpha(shuffle ? 1f : 0.45f);
        btnHeadphones.setAlpha(audioOnly ? 1f : 0.45f);
    }

    // ---- actions ----------------------------------------------------------

    private void togglePlay() {
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.seekTo(player.getCurrentMediaItemIndex(), 0);
            player.play();
        } else if (player.getPlayWhenReady()) {
            player.pause();
        } else {
            player.play();
        }
    }

    private void cycleRepeat() {
        if (repeatMode == Player.REPEAT_MODE_OFF) {
            repeatMode = Player.REPEAT_MODE_ALL;
            toast("Repeat all");
        } else if (repeatMode == Player.REPEAT_MODE_ALL) {
            repeatMode = Player.REPEAT_MODE_ONE;
            toast("Repeat one");
        } else {
            repeatMode = Player.REPEAT_MODE_OFF;
            toast("Repeat off");
        }
        player.setRepeatMode(repeatMode);
    }

    private void toggleShuffle() {
        shuffle = !shuffle;
        player.setShuffleModeEnabled(shuffle);
        toast(shuffle ? "Shuffle on" : "Shuffle off");
    }

    private void setResize(int idx, boolean announce) {
        resizeIdx = idx;
        playerView.setResizeMode(RESIZE_MODES[idx]);
        if (announce) toast(RESIZE_NAMES[idx]);
    }

    private void cycleOrientation() {
        orientationChosen = true;
        orientIdx = (orientIdx + 1) % 3;
        switch (orientIdx) {
            case 0:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                toast("Landscape");
                break;
            case 1:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
                toast("Portrait");
                break;
            default:
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                toast("Auto rotate");
        }
    }

    private void setAudioOnly(boolean on) {
        audioOnly = on;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on).build());
        tvAudioOnly.setVisibility(on ? View.VISIBLE : View.GONE);
        updateToggleIcons();
        toast(on ? "Audio only: keeps playing in the background" : "Video on");
    }

    private void toggleDecoder() {
        softwareDecoding = !softwareDecoding;
        prefs.edit().putBoolean("sw", softwareDecoding).apply();
        tvHw.setText(softwareDecoding ? "SW" : "HW");

        int idx = player.getCurrentMediaItemIndex();
        long pos = Math.max(0, player.getCurrentPosition());
        boolean wasPlaying = player.getPlayWhenReady();
        player.release();
        createPlayer();
        player.setMediaItems(mediaItems, idx, pos);
        player.prepare();
        player.setPlayWhenReady(wasPlaying);
        onItemChanged();
        updateAllIcons();
        toast(softwareDecoding ? "Software decoding" : "Hardware decoding");
    }

    private void setLocked(boolean on) {
        locked = on;
        if (on) {
            controlsVisible = false;
            controls.setVisibility(View.GONE);
            btnUnlock.setVisibility(View.VISIBLE);
            handler.removeCallbacks(hideUnlockRunnable);
            handler.postDelayed(hideUnlockRunnable, 2500);
            toast("Controls locked");
        } else {
            btnUnlock.setVisibility(View.GONE);
            showControls();
        }
    }

    // ---- PiP --------------------------------------------------------------

    private void enterPip() {
        if (Build.VERSION.SDK_INT < 26 || player == null) return;
        Format f = player.getVideoFormat();
        Rational ratio = new Rational(16, 9);
        if (f != null && f.width > 0 && f.height > 0) {
            int w = f.width;
            int h = f.height;
            if (f.rotationDegrees == 90 || f.rotationDegrees == 270) {
                int t = w;
                w = h;
                h = t;
            }
            double r = (double) w / h;
            if (r > 2.39) r = 2.39;
            if (r < 1 / 2.39) r = 1 / 2.39;
            ratio = new Rational((int) Math.round(r * 1000), 1000);
        }
        try {
            enterPictureInPictureMode(new PictureInPictureParams.Builder()
                    .setAspectRatio(ratio).build());
        } catch (Exception e) {
            toast("Picture in picture isn't available");
        }
    }

    // ---- dialogs ----------------------------------------------------------

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title);
    }

    private void showSpeedDialog() {
        String[] names = new String[SPEEDS.length];
        int checked = 3;
        for (int i = 0; i < SPEEDS.length; i++) {
            names[i] = Float.toString(SPEEDS[i]) + "×";
            if (Math.abs(SPEEDS[i] - speed) < 0.01f) checked = i;
        }
        dialog("Playback speed").setSingleChoiceItems(names, checked, (d, which) -> {
            speed = SPEEDS[which];
            player.setPlaybackSpeed(speed);
            tvSpeed.setText(Float.toString(speed));
            d.dismiss();
        }).setOnDismissListener(d -> hideSystemUi()).show();
    }

    private void showPlaylist() {
        int n = mediaItems.size();
        String[] names = new String[n];
        for (int i = 0; i < n; i++) {
            CharSequence t = mediaItems.get(i).mediaMetadata.title;
            names[i] = (i + 1) + ".  " + (t == null ? mediaItems.get(i).mediaId : t);
        }
        dialog("Playlist (" + n + ")")
                .setSingleChoiceItems(names, player.getCurrentMediaItemIndex(), (d, which) -> {
                    player.seekTo(which, 0);
                    player.play();
                    d.dismiss();
                })
                .setOnDismissListener(d -> hideSystemUi())
                .show();
    }

    private void showChapterDialog() {
        if (chapters.isEmpty()) return;
        long pos = player.getCurrentPosition();
        int current = 0;
        String[] names = new String[chapters.size()];
        for (int i = 0; i < names.length; i++) {
            ChapterParser.Chapter c = chapters.get(i);
            names[i] = Util.fmtTime(c.startMs) + "    " + c.title;
            if (c.startMs <= pos) current = i;
        }
        dialog("Chapters")
                .setSingleChoiceItems(names, current, (d, which) -> {
                    player.seekTo(chapters.get(which).startMs);
                    d.dismiss();
                })
                .setOnDismissListener(d -> hideSystemUi())
                .show();
    }

    private String trackLabel(Format f, int n, int type) {
        StringBuilder sb = new StringBuilder();
        String lang = null;
        if (f.language != null && !"und".equals(f.language)) {
            lang = Locale.forLanguageTag(f.language).getDisplayLanguage();
            if (lang == null || lang.isEmpty()) lang = f.language;
        }
        if (f.label != null && !f.label.isEmpty()) {
            sb.append(f.label);
            if (lang != null && !f.label.toLowerCase(Locale.ROOT)
                    .contains(lang.toLowerCase(Locale.ROOT))) {
                sb.append(" (").append(lang).append(")");
            }
        } else if (lang != null) {
            sb.append(lang);
        } else {
            sb.append("Track ").append(n);
        }
        if (type == C.TRACK_TYPE_AUDIO) {
            if (f.sampleMimeType != null) {
                String m = f.sampleMimeType.substring(f.sampleMimeType.indexOf('/') + 1)
                        .replace("vnd.", "").toUpperCase(Locale.ROOT);
                sb.append("  ·  ").append(m);
            }
            if (f.channelCount > 0) sb.append("  ·  ").append(f.channelCount).append("ch");
        }
        return sb.toString();
    }

    private void showTrackDialog(int type) {
        Tracks tracks = player.getCurrentTracks();
        List<String> labels = new ArrayList<>();
        List<Tracks.Group> groups = new ArrayList<>();
        List<Integer> indexes = new ArrayList<>();
        int checked = 0;
        boolean anySelected = false;

        boolean isText = type == C.TRACK_TYPE_TEXT;
        if (isText) {
            labels.add("Off");
            groups.add(null);
            indexes.add(-1);
        }
        int n = 0;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                n++;
                labels.add(trackLabel(g.getTrackFormat(i), n, type));
                groups.add(g);
                indexes.add(i);
                if (g.isTrackSelected(i)) {
                    checked = labels.size() - 1;
                    anySelected = true;
                }
            }
        }
        if (isText && !anySelected) checked = 0;
        if (isText) {
            labels.add("Load subtitle file…");
            groups.add(null);
            indexes.add(-2);
        }
        if (labels.isEmpty()) {
            toast("No audio tracks");
            return;
        }

        dialog(isText ? "Subtitles" : "Audio track")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> {
                    d.dismiss();
                    int idx = indexes.get(which);
                    TrackSelectionParameters.Builder b =
                            player.getTrackSelectionParameters().buildUpon();
                    if (idx == -2) {
                        pickSubtitleFile();
                        return;
                    }
                    if (idx == -1) {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                    } else {
                        b.setTrackTypeDisabled(type, false);
                        b.setOverrideForType(new TrackSelectionOverride(
                                groups.get(which).getMediaTrackGroup(), idx));
                    }
                    player.setTrackSelectionParameters(b.build());
                })
                .setOnDismissListener(d -> hideSystemUi())
                .show();
    }

    private void pickSubtitleFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_SUBTITLE);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_SUBTITLE || result != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        String name = Util.displayName(this, uri);
        String lower = name.toLowerCase(Locale.ROOT);
        String mime = MimeTypes.APPLICATION_SUBRIP;
        if (lower.endsWith(".vtt")) mime = MimeTypes.TEXT_VTT;
        else if (lower.endsWith(".ass") || lower.endsWith(".ssa")) mime = MimeTypes.TEXT_SSA;
        else if (lower.endsWith(".ttml") || lower.endsWith(".xml") || lower.endsWith(".dfxp")) {
            mime = MimeTypes.APPLICATION_TTML;
        }

        int idx = player.getCurrentMediaItemIndex();
        MediaItem cur = mediaItems.get(idx);
        List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
        if (cur.localConfiguration != null) subs.addAll(cur.localConfiguration.subtitleConfigurations);
        subs.add(new MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLabel(name)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build());
        mediaItems.set(idx, cur.buildUpon().setSubtitleConfigurations(subs).build());

        long pos = player.getCurrentPosition();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
        player.setMediaItems(mediaItems, idx, pos);
        player.prepare();
        toast("Subtitles loaded");
    }

    // ---- controls visibility ---------------------------------------------

    private void showControls() {
        if (locked) return;
        controlsVisible = true;
        controls.animate().cancel();
        controls.setVisibility(View.VISIBLE);
        controls.setAlpha(1f);
        scheduleHide();
    }

    private void hideControls() {
        controlsVisible = false;
        controls.animate().alpha(0f).setDuration(200).withEndAction(() -> {
            if (!controlsVisible) controls.setVisibility(View.GONE);
        }).start();
    }

    private void scheduleHide() {
        handler.removeCallbacks(hideControlsRunnable);
        handler.postDelayed(hideControlsRunnable, CONTROLS_TIMEOUT_MS);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void showIndicator(String text, long holdMs) {
        tvIndicator.setText(text);
        tvIndicator.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideIndicatorRunnable);
        handler.postDelayed(hideIndicatorRunnable, holdMs);
    }

    // ---- gestures ---------------------------------------------------------

    private void setupGestures() {
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (locked) {
                    btnUnlock.setVisibility(View.VISIBLE);
                    handler.removeCallbacks(hideUnlockRunnable);
                    handler.postDelayed(hideUnlockRunnable, 2500);
                } else if (controlsVisible) {
                    hideControls();
                } else {
                    showControls();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (locked || player == null) return true;
                float w = root.getWidth();
                if (e.getX() < w / 3f) {
                    seekBy(-10_000);
                    showIndicator("⏪  10s", 600);
                } else if (e.getX() > w * 2f / 3f) {
                    seekBy(10_000);
                    showIndicator("10s  ⏩", 600);
                } else {
                    togglePlay();
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (locked || player == null || gestureMode != 0) return;
                longPressing = true;
                speedBeforeLongPress = speed;
                player.setPlaybackSpeed(2f);
                showIndicator("2× speed", 60_000);
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (locked || player == null || e1 == null || longPressing) return true;
                float totalX = e2.getX() - e1.getX();
                float totalY = e2.getY() - e1.getY();
                if (gestureMode == 0) {
                    float slop = Util.dp(PlayerActivity.this, 14);
                    if (Math.abs(totalX) < slop && Math.abs(totalY) < slop) return true;
                    if (Math.abs(totalX) > Math.abs(totalY)) {
                        if (duration() <= 0) return true;
                        gestureMode = 1;
                        gestureStartPos = player.getCurrentPosition();
                    } else if (e1.getX() < root.getWidth() / 2f) {
                        gestureMode = 2;
                        float b = getWindow().getAttributes().screenBrightness;
                        gestureStartBrightness = b >= 0 ? b : 0.5f;
                    } else {
                        gestureMode = 3;
                        gestureStartVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                    }
                }
                float h = Math.max(1, root.getHeight()) * 0.8f;
                if (gestureMode == 1) {
                    long delta = (long) (totalX / root.getWidth() * 120_000f);
                    gestureTarget = Math.max(0, Math.min(duration(), gestureStartPos + delta));
                    long shown = gestureTarget - gestureStartPos;
                    showIndicator(Util.fmtTime(gestureTarget) + "  (" + (shown >= 0 ? "+" : "-")
                            + Util.fmtTime(Math.abs(shown)) + ")", 60_000);
                } else if (gestureMode == 2) {
                    float v = Math.max(0.01f, Math.min(1f, gestureStartBrightness - totalY / h));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = v;
                    getWindow().setAttributes(lp);
                    showIndicator("Brightness  " + Math.round(v * 100) + "%", 60_000);
                } else if (gestureMode == 3) {
                    int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    float frac = Math.max(0f, Math.min(1f,
                            (float) gestureStartVolume / max - totalY / h));
                    int vol = Math.round(frac * max);
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0);
                    showIndicator("Volume  " + Math.round(100f * vol / max) + "%", 60_000);
                }
                return true;
            }
        });

        scaler = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector d) {
                        scaleAccum = 1f;
                        return !locked;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector d) {
                        scaleAccum *= d.getScaleFactor();
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector d) {
                        if (scaleAccum > 1.15f) setResize(1, true);
                        else if (scaleAccum < 0.87f) setResize(0, true);
                    }
                });

        root.setOnTouchListener((v, e) -> {
            scaler.onTouchEvent(e);
            if (scaler.isInProgress()) return true;
            gestures.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) endGesture();
            return true;
        });
    }

    private void endGesture() {
        if (gestureMode == 1 && player != null) {
            player.seekTo(gestureTarget);
        }
        if (longPressing && player != null) {
            player.setPlaybackSpeed(speedBeforeLongPress);
        }
        if (gestureMode != 0 || longPressing) {
            handler.removeCallbacks(hideIndicatorRunnable);
            handler.postDelayed(hideIndicatorRunnable, 500);
        }
        gestureMode = 0;
        longPressing = false;
    }

    private void seekBy(long deltaMs) {
        long target = Math.max(0, player.getCurrentPosition() + deltaMs);
        long dur = duration();
        if (dur > 0) target = Math.min(dur, target);
        player.seekTo(target);
    }

    // ---- keyboard / remote ------------------------------------------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (player == null || locked) return super.onKeyDown(keyCode, event);
        switch (keyCode) {
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                togglePlay();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                seekBy(-10_000);
                showIndicator("⏪  10s", 600);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                seekBy(10_000);
                showIndicator("10s  ⏩", 600);
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }
}
