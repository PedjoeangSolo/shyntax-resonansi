package id.resonansi.player;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@UnstableApi
public final class PlayerActivity extends Activity {
    private static final int PICK_AUDIO = 40;
    private static final int SAVE_VIDEO = 41;
    private static final int PICK_COVER = 42;
    private static final int IMPORT_PRESET = 43;
    private static final int LIBRARY_ACCESS = 44;
    private static final int PICK_BACKGROUND = 45;
    private static final int QUEUE_ROWS = 60;
    private static final int BACKGROUND = 0xff0d131b;
    private static final int PANEL = 0xff15212d;
    private static final int BORDER = 0xff283a4b;
    private static final int TEXT = 0xffedf5fa;
    private static final int SECONDARY = 0xffa7bac8;
    private static final int ACCENT = 0xffcdfa79;
    private final ExecutorService presetFiles = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Playback playback;
    private PcmWindow pcm;
    private Player.Listener playerListener;
    private List<QueueStore.Track> tracks;
    private QueueStore store;
    private ExoPlayer player;
    private VisualizerView visualizer;
    private LinearLayout queue;
    private TextView count;
    private TextView title;
    private TextView status;
    private TextView elapsed;
    private TextView total;
    private SeekBar seek;
    private Button previous;
    private Button play;
    private Button next;
    private Button shuffle;
    private Button repeat;
    private Button sleepTimer;
    private Dialog fullscreen;
    private VisualizerView fullscreenView;
    private PresetStore presets;
    private PlaylistStore playlists;
    private VisualizerPreset preset;
    private TextView presetInfo;
    private VideoExport videoExport;
    private ExportSetup exportSetup;
    private ExportDraft.Store draftStore;
    private ExportDraft draft;
    private Button export;
    private Button cancelExport;
    private TextView exportStatus;
    private boolean seeking;
    private String playbackError;
    private final Runnable progress = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            updateExportStatus();
            renderSleepTimer();
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        draftStore = new ExportDraft.Store(this);
        draft = draftStore.load();
        playback = Playback.acquire(this);
        pcm = playback.pcm;
        store = playback.store;
        tracks = playback.tracks;
        presets = new PresetStore(this);
        playlists = new PlaylistStore(this);
        preset = presets.active(store.visualStyle(), store.palette());
        videoExport = new VideoExport(this, new VideoExport.Listener() {
            @Override
            public void changed() {
                renderExport();
            }

            @Override
            public void notifyUser(String message) {
                Toast.makeText(PlayerActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
        player = playback.player;

        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        setContentView(createScreen());
        playerListener = new Player.Listener() {
            @Override
            public void onMediaItemTransition(MediaItem item, int reason) {
                playbackError = null;
            }

            @Override
            public void onEvents(Player player, Player.Events events) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    renderQueue();
                }
                if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED)
                        || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    renderPlaybackModes();
                    renderPlayback();
                }
                if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)
                        || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                        || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                        || events.contains(Player.EVENT_IS_PLAYING_CHANGED)
                        || events.contains(Player.EVENT_PLAYER_ERROR)) {
                    renderPlayback();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                playbackError = "Audio gagal dibuka. Pilih ulang file atau putar trek lain.";
            }
        };
        player.addListener(playerListener);
        presetFiles.execute(() -> {
            BackgroundImage.restore(getApplicationContext());
            runOnUiThread(() -> visualizer.invalidate());
        });
        renderPlayback();
        renderQueue();
        renderAppearance();
        renderPlaybackModes();
        renderExport();
    }

    @Override
    protected void onStart() {
        super.onStart();
        handler.post(progress);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Started while visible so that playback can continue after leaving the app.
        startService(new Intent(this, PlaybackService.class));
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(progress);
        if (exportSetup != null) exportSetup.pause();
        saveQueue();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (exportSetup != null) exportSetup.dismiss();
        if (fullscreen != null) fullscreen.dismiss();
        presetFiles.shutdownNow();
        videoExport.dispose();
        player.removeListener(playerListener);
        Playback.release();
        super.onDestroy();
    }

    private View createScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            }
            return insets;
        });
        LinearLayout content = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int width = View.MeasureSpec.getSize(widthMeasureSpec);
                int side = Math.max(dp(20), (width - dp(640)) / 2);
                if (getPaddingLeft() != side) setPadding(side, dp(16), side, dp(24));
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);

        LinearLayout header = row();
        TextView brand = label("Shyntax Resonansi", 21, TEXT, true);
        brand.setLetterSpacing(-.035f);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        Button add = button("+ Audio");
        add.setContentDescription("Tambah audio");
        styleButton(add, true);
        add.setOnClickListener(view -> openPicker());
        header.addView(add, new LinearLayout.LayoutParams(-2, dp(48)));
        content.addView(header);

        LinearLayout hero = column();
        hero.setPadding(dp(14), dp(14), dp(14), dp(12));
        hero.setBackground(surface(PANEL, BORDER, 22));
        addWithTop(content, hero, 18);

        visualizer = new VisualizerView(this, pcm);
        visualizer.setBackground(surface(PANEL, 0, 14));
        visualizer.setClipToOutline(true);
        hero.addView(visualizer, new LinearLayout.LayoutParams(-1, dp(226)));
        visualizer.setOnClickListener(view -> showFullscreen());

        title = label("", 22, TEXT, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        addWithTop(hero, title, 14);
        status = label("", 13, SECONDARY, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addWithTop(hero, status, 3);

        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setContentDescription("Posisi pemutaran");
        seek.setPadding(dp(5), 0, dp(5), 0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                long duration = player.getDuration();
                if (!user || duration <= 0) return;
                long position = duration * value / bar.getMax();
                if (seeking) elapsed.setText(time(position));
                else player.seekTo(position);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                long duration = player.getDuration();
                if (duration > 0) player.seekTo(duration * bar.getProgress() / bar.getMax());
            }
        });
        hero.addView(seek, new LinearLayout.LayoutParams(-1, dp(42)));
        LinearLayout times = row();
        elapsed = label("0:00", 12, SECONDARY, false);
        elapsed.setTypeface(Typeface.MONOSPACE);
        total = label("–:––", 12, SECONDARY, false);
        total.setTypeface(Typeface.MONOSPACE);
        total.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(total, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(times);

        LinearLayout transport = row();
        transport.setGravity(Gravity.CENTER);
        previous = transportButton(transport, "⏮", "Trek sebelumnya", 55, false);
        previous.setOnClickListener(view -> player.seekToPrevious());
        play = transportButton(transport, "▶", "Putar", 72, true);
        play.setOnClickListener(view -> togglePlayback());
        next = transportButton(transport, "⏭", "Trek berikutnya", 55, false);
        next.setOnClickListener(view -> player.seekToNextMediaItem());
        addWithTop(hero, transport, 10);

        LinearLayout playbackModes = row();
        shuffle = button("Acak");
        shuffle.setOnClickListener(view -> {
            player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
            renderPlaybackModes();
            renderPlayback();
            saveSettings();
        });
        repeat = button("Ulang");
        repeat.setOnClickListener(view -> {
            player.setRepeatMode((player.getRepeatMode() + 1) % 3);
            renderPlaybackModes();
            renderPlayback();
            saveSettings();
        });
        playbackModes.addView(shuffle, weighted());
        playbackModes.addView(repeat, weighted());
        addWithTop(hero, playbackModes, 6);

        LinearLayout collections = row();
        Button library = button("Pustaka musik");
        styleButton(library, false);
        library.setOnClickListener(view -> openLibrary());
        collections.addView(library, weighted());
        Button playlist = button("Playlist");
        styleButton(playlist, false);
        playlist.setOnClickListener(view -> showPlaylists());
        collections.addView(playlist, weighted());
        addWithTop(content, collections, 18);

        LinearLayout presetRow = row();
        LinearLayout presetSummary = column();
        presetSummary.addView(label("Preset visualizer", 19, TEXT, true));
        presetInfo = label("", 13, SECONDARY, false);
        presetSummary.addView(presetInfo);
        presetRow.addView(presetSummary, new LinearLayout.LayoutParams(0, -2, 1));
        Button edit = button("Kelola preset");
        styleButton(edit, false);
        edit.setOnClickListener(view -> showPresets());
        presetRow.addView(edit, new LinearLayout.LayoutParams(-2, dp(48)));
        addWithTop(content, presetRow, 22);

        LinearLayout lookRow = row();
        Button picture = button("Gambar latar");
        styleButton(picture, false);
        picture.setOnClickListener(view -> showBackground());
        lookRow.addView(picture, weighted());
        Button expand = button("Layar penuh");
        styleButton(expand, false);
        expand.setOnClickListener(view -> showFullscreen());
        lookRow.addView(expand, weighted());
        addWithTop(content, lookRow, 9);

        addWithTop(content, label("Suara", 19, TEXT, true), 22);
        LinearLayout soundRow = row();
        Button equalizer = button("Equalizer");
        styleButton(equalizer, false);
        equalizer.setOnClickListener(view -> showEqualizer());
        soundRow.addView(equalizer, weighted());
        sleepTimer = button("Timer tidur");
        styleButton(sleepTimer, false);
        sleepTimer.setOnClickListener(view -> chooseSleepTimer());
        soundRow.addView(sleepTimer, weighted());
        addWithTop(content, soundRow, 9);

        addWithTop(content, label("Video", 19, TEXT, true), 22);
        LinearLayout exportRow = row();
        export = button("Ekspor MP4");
        styleButton(export, true);
        export.setOnClickListener(view -> {
            if (videoExport.state() == VideoExport.State.READY) openVideoDestination();
            else if (videoExport.state() == VideoExport.State.IDLE) chooseExportTrack();
        });
        exportRow.addView(export, weighted());
        cancelExport = button("Batal");
        styleButton(cancelExport, false);
        cancelExport.setOnClickListener(view -> videoExport.cancel());
        exportRow.addView(cancelExport, weighted());
        addWithTop(content, exportRow, 9);
        exportStatus = label("", 13, SECONDARY, false);
        addWithTop(content, exportStatus, 4);

        LinearLayout queueHeader = row();
        queueHeader.addView(label("Antrean", 19, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        count = label("", 13, SECONDARY, false);
        queueHeader.addView(count);
        addWithTop(content, queueHeader, 22);
        queue = column();
        addWithTop(content, queue, 8);
        return scroll;
    }

    private void updateProgress() {
        long duration = player.getDuration();
        long position = player.getCurrentPosition();
        total.setText(duration == C.TIME_UNSET ? "–:––" : time(duration));
        if (seeking) return;
        elapsed.setText(time(position));
        seek.setProgress(duration > 0 ? (int) (seek.getMax() * Math.min(position, duration) / duration) : 0);
    }

    private void togglePlayback() {
        if (tracks.isEmpty()) {
            openPicker();
            return;
        }
        if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlayerError() == null) {
            player.pause();
        } else {
            if (player.getPlaybackState() == Player.STATE_ENDED) player.seekToDefaultPosition();
            if (player.getPlayerError() != null) {
                playbackError = null;
                player.prepare();
            }
            player.play();
        }
    }

    private void renderPlayback() {
        boolean available = !tracks.isEmpty();
        int index = player.getCurrentMediaItemIndex();
        CharSequence metadataTitle = player.getMediaMetadata().title;
        title.setText(available && index < tracks.size()
                ? (TextUtils.isEmpty(metadataTitle) ? tracks.get(index).title : metadataTitle)
                : "Belum ada audio");
        boolean playing = player.isPlaying();
        boolean showPause = available && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED && player.getPlayerError() == null;
        if (!available) status.setText("Tambahkan file dari perangkat untuk mulai memutar.");
        else if (playbackError != null) status.setText(playbackError);
        else if (player.getPlaybackState() == Player.STATE_BUFFERING) status.setText("Memuat audio…");
        else if (playing) status.setText("Sedang diputar");
        else if (player.getPlaybackState() == Player.STATE_ENDED) status.setText("Pemutaran selesai");
        else status.setText("Dijeda");

        play.setText(showPause ? "Ⅱ" : "▶");
        play.setContentDescription(!available ? "Tambah audio" : showPause ? "Jeda" : "Putar");
        enable(previous, available);
        enable(next, available && player.hasNextMediaItem());
        seek.setEnabled(available && player.isCurrentMediaItemSeekable());
        visualizer.setPlaying(playing);
        if (fullscreenView != null) fullscreenView.setPlaying(playing);
        updateProgress();
    }

    private void renderPlaybackModes() {
        boolean shuffled = player.getShuffleModeEnabled();
        shuffle.setText(shuffled ? "Acak aktif" : "Acak nonaktif");
        styleButton(shuffle, shuffled);
        int mode = player.getRepeatMode();
        repeat.setText(mode == Player.REPEAT_MODE_ONE ? "Ulang satu"
                : mode == Player.REPEAT_MODE_ALL ? "Ulang semua" : "Ulang nonaktif");
        styleButton(repeat, mode != Player.REPEAT_MODE_OFF);
    }

    private void showEqualizer() {
        AudioTone tone = playback.tone;
        if (!tone.available()) {
            Toast.makeText(this, "Perangkat ini tidak menyediakan equalizer.", Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout form = column();
        form.setPadding(dp(20), dp(8), dp(20), dp(8));
        Switch power = new Switch(this);
        power.setText("Aktifkan equalizer");
        power.setChecked(tone.enabled());
        power.setOnCheckedChangeListener((view, checked) -> tone.setEnabled(checked));
        form.addView(power, new LinearLayout.LayoutParams(-1, dp(48)));

        int minimum = tone.minimum();
        SeekBar[] bars = new SeekBar[tone.bandCount()];
        for (int i = 0; i < bars.length; i++) {
            final int band = i;
            int hertz = tone.centerHertz(band);
            String name = hertz >= 1000 ? String.format(Locale.ROOT, "%.1f kHz", hertz / 1000f) : hertz + " Hz";
            TextView value = label("", 13, SECONDARY, false);
            addWithTop(form, value, 8);
            SeekBar bar = new SeekBar(this);
            bar.setContentDescription(name);
            bar.setMax(tone.maximum() - minimum);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar source, int progress, boolean fromUser) {
                    value.setText(String.format(Locale.ROOT, "%s  %+.1f dB", name, (progress + minimum) / 100f));
                    if (!fromUser) return;
                    tone.setLevel(band, progress + minimum);
                    power.setChecked(true);
                }

                @Override
                public void onStartTrackingTouch(SeekBar source) {}

                @Override
                public void onStopTrackingTouch(SeekBar source) {}
            });
            value.setText(String.format(Locale.ROOT, "%s  %+.1f dB", name, tone.level(band) / 100f));
            bar.setProgress(tone.level(band) - minimum);
            form.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));
            bars[band] = bar;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Equalizer").setView(scroll)
                .setNeutralButton("Datar", null)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.show();
        // Set after show() so that resetting keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
            for (int band = 0; band < bars.length; band++) {
                tone.setLevel(band, 0);
                bars[band].setProgress(-minimum);
            }
        });
    }

    /** The visualizer alone on the whole screen, which stays awake until it is tapped. */
    void showFullscreen() {
        if (fullscreen != null) return;
        fullscreen = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        fullscreenView = new VisualizerView(this, pcm);
        fullscreenView.configure(preset);
        fullscreenView.setPlaying(player.isPlaying());
        fullscreenView.setOnClickListener(view -> fullscreen.dismiss());
        fullscreen.setContentView(fullscreenView);
        fullscreen.setOnDismissListener(dialog -> {
            fullscreen = null;
            fullscreenView = null;
        });
        fullscreen.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        fullscreen.show();
        fullscreenView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    boolean fullscreenOpen() {
        return fullscreen != null && fullscreen.isShowing();
    }

    private void showBackground() {
        String[] choices = {"Pilih gambar", "Redupkan sedikit", "Redupkan sedang", "Redupkan banyak",
                "Hapus gambar"};
        int[] dims = {15, BackgroundImage.DEFAULT_DIM, 65};
        new AlertDialog.Builder(this).setTitle("Gambar latar").setItems(choices, (dialog, choice) -> {
            if (choice == 0) {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                openDocumentPicker(pick, PICK_BACKGROUND);
                return;
            }
            if (choice == choices.length - 1) BackgroundImage.remove(this);
            else BackgroundImage.setDim(this, dims[choice - 1]);
            visualizer.invalidate();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseBackground(Uri uri) {
        presetFiles.execute(() -> {
            boolean chosen = true;
            try {
                BackgroundImage.choose(getApplicationContext(), uri);
            } catch (IOException | RuntimeException error) {
                Log.w("ResonansiBackground", "Unable to use the picture", error);
                chosen = false;
            }
            boolean stored = chosen;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (stored) visualizer.invalidate();
                else Toast.makeText(this, "Gambar tidak dapat dibuka.", Toast.LENGTH_LONG).show();
            });
        });
    }

    private void chooseSleepTimer() {
        int[] minutes = {0, 15, 30, 60};
        String[] choices = {"Mati", "15 menit", "30 menit", "60 menit"};
        new AlertDialog.Builder(this).setTitle("Timer tidur").setItems(choices, (dialog, choice) -> {
            playback.sleepAfter(minutes[choice]);
            renderSleepTimer();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void renderSleepTimer() {
        int left = playback.sleepMinutesLeft();
        String text = left == 0 ? "Timer tidur" : "Tidur " + left + " mnt";
        if (!TextUtils.equals(sleepTimer.getText(), text)) {
            sleepTimer.setText(text);
            styleButton(sleepTimer, left > 0);
        }
    }

    private void renderAppearance() {
        visualizer.configure(preset);
        presetInfo.setText(getString(R.string.preset_summary, preset.name, VisualizerPreset.STYLES[preset.style]));
    }

    private void applyPreset(VisualizerPreset selection) {
        preset = selection;
        presets.activate(selection);
        renderAppearance();
    }

    private void showPresets() {
        List<VisualizerPreset> saved = presets.presets();
        String[] names = new String[saved.size() + 2];
        names[0] = getString(R.string.preset_new);
        names[1] = getString(R.string.preset_import);
        for (int i = 0; i < saved.size(); i++) names[i + 2] = saved.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle(R.string.preset_manage)
                .setItems(names, (dialog, choice) -> {
                    if (choice == 0) {
                        VisualizerPreset current = new VisualizerPreset(
                                getString(R.string.preset_default_name), preset.style, preset.palette,
                                preset.background, preset.response,
                                preset.size, preset.thickness, preset.smoothness, preset.hue);
                        editPreset(-1, current);
                    } else if (choice == 1) {
                        openPresetFile();
                    } else {
                        showPresetActions(choice - 2, saved.get(choice - 2));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showPresetActions(int index, VisualizerPreset selected) {
        String[] actions = {getString(R.string.preset_apply), getString(R.string.preset_edit),
                getString(R.string.preset_share), getString(R.string.preset_delete)};
        new AlertDialog.Builder(this).setTitle(selected.name).setItems(actions, (dialog, choice) -> {
            if (choice == 0) applyPreset(selected);
            else if (choice == 1) editPreset(index, selected);
            else if (choice == 2) sharePreset(selected);
            else new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.preset_delete_prompt, selected.name))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.preset_delete, (confirm, button) -> presets.delete(index))
                    .show();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void sharePreset(VisualizerPreset selected) {
        try {
            Intent share = PresetTransfer.shareIntent(this, selected);
            startActivity(Intent.createChooser(share, getText(R.string.preset_share)));
        } catch (IOException | RuntimeException error) {
            Toast.makeText(this, R.string.preset_share_error, Toast.LENGTH_LONG).show();
        }
    }

    private void openPresetFile() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*");
        picker.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain",
                "application/octet-stream"});
        openDocumentPicker(picker, IMPORT_PRESET);
    }

    private void importPreset(Uri uri) {
        presetFiles.execute(() -> {
            try {
                VisualizerPreset imported = PresetTransfer.read(this, uri);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    presets.save(-1, imported);
                    applyPreset(imported);
                    Toast.makeText(this, R.string.preset_imported, Toast.LENGTH_SHORT).show();
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, R.string.preset_import_error, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void editPreset(int index, VisualizerPreset selected) {
        LinearLayout form = column();
        form.setPadding(dp(20), dp(8), dp(20), dp(14));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        VisualizerView preview = new VisualizerView(this, pcm);
        preview.configure(selected);
        preview.setPlaying(player.isPlaying());
        form.addView(preview, new LinearLayout.LayoutParams(-1, dp(122)));

        EditText name = new EditText(this);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        name.setHint(R.string.preset_name);
        name.setText(selected.name);
        addWithTop(form, name, 8);
        Spinner style = presetField(form, R.string.preset_style, VisualizerPreset.STYLES, selected.style);
        Spinner tint = presetField(form, R.string.preset_color, VisualizerPreset.COLORS, selected.palette);
        Spinner background = presetField(form, R.string.preset_background,
                VisualizerPreset.BACKGROUNDS, selected.background);

        TextView response = label("", 14, SECONDARY, true);
        addWithTop(form, response, 8);
        SeekBar amount = new SeekBar(this);
        amount.setContentDescription(getString(R.string.preset_sensitivity));
        amount.setMax(VisualizerPreset.MAX_RESPONSE - VisualizerPreset.MIN_RESPONSE);
        amount.setProgress(selected.response - VisualizerPreset.MIN_RESPONSE);
        form.addView(amount, new LinearLayout.LayoutParams(-1, dp(42)));
        SeekBar[] shape = {
                percentSlider(form, "Ukuran %d%%", VisualizerPreset.MIN_SIZE, VisualizerPreset.MAX_SIZE, selected.size),
                percentSlider(form, "Ketebalan %d%%", VisualizerPreset.MIN_THICKNESS,
                        VisualizerPreset.MAX_THICKNESS, selected.thickness),
                percentSlider(form, "Kehalusan gerak %d%%", 0, VisualizerPreset.MAX_SMOOTHNESS, selected.smoothness),
                percentSlider(form, "Rona warna kustom %d\u00b0", 0, VisualizerPreset.MAX_HUE, selected.hue)};
        Runnable update = () -> {
            VisualizerPreset draft = draftPreset(name, style, tint, background, amount, shape);
            response.setText(getString(R.string.preset_response, draft.response));
            preview.configure(draft);
        };
        AdapterView.OnItemSelectedListener onSelection = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                update.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };
        style.setOnItemSelectedListener(onSelection);
        tint.setOnItemSelectedListener(onSelection);
        background.setOnItemSelectedListener(onSelection);
        amount.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                update.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        for (SeekBar bar : shape) {
            // Keep the label listener set by percentSlider and also redraw the preview.
            SeekBar.OnSeekBarChangeListener label = (SeekBar.OnSeekBarChangeListener) bar.getTag();
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar source, int progress, boolean fromUser) {
                    label.onProgressChanged(source, progress, fromUser);
                    update.run();
                }

                @Override
                public void onStartTrackingTouch(SeekBar source) {}

                @Override
                public void onStopTrackingTouch(SeekBar source) {}
            });
        }
        update.run();

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(index < 0 ? R.string.preset_new : R.string.preset_edit)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.preset_save, null)
                .create();
        dialog.setOnDismissListener(ignored -> preview.setPlaying(false));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            VisualizerPreset draft = draftPreset(name, style, tint, background, amount, shape);
            if (draft.name.isEmpty()) {
                name.setError(getString(R.string.preset_name_required));
                return;
            }
            presets.save(index, draft);
            applyPreset(draft);
            dialog.dismiss();
        });
    }

    /** A labelled slider; its label listener is also kept in the tag so callers can extend it. */
    private SeekBar percentSlider(LinearLayout form, String format, int minimum, int maximum, int value) {
        TextView text = label("", 14, SECONDARY, true);
        addWithTop(form, text, 8);
        SeekBar bar = new SeekBar(this);
        bar.setMax(maximum - minimum);
        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar source, int progress, boolean fromUser) {
                String caption = String.format(Locale.ROOT, format, progress + minimum);
                text.setText(caption);
                source.setContentDescription(caption);
            }

            @Override
            public void onStartTrackingTouch(SeekBar source) {}

            @Override
            public void onStopTrackingTouch(SeekBar source) {}
        };
        bar.setTag(listener);
        bar.setOnSeekBarChangeListener(listener);
        bar.setProgress(value - minimum);
        listener.onProgressChanged(bar, value - minimum, false);
        form.addView(bar, new LinearLayout.LayoutParams(-1, dp(42)));
        return bar;
    }

    private Spinner presetField(LinearLayout form, int title, String[] entries, int choice) {
        TextView text = label(getString(title), 14, SECONDARY, true);
        addWithTop(form, text, 6);
        Spinner field = new Spinner(this);
        field.setId(View.generateViewId());
        text.setLabelFor(field.getId());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        field.setAdapter(adapter);
        field.setSelection(choice);
        form.addView(field, new LinearLayout.LayoutParams(-1, dp(44)));
        return field;
    }

    private static VisualizerPreset draftPreset(EditText name, Spinner style, Spinner tint,
            Spinner background, SeekBar response, SeekBar[] shape) {
        return new VisualizerPreset(name.getText().toString().trim(), style.getSelectedItemPosition(),
                tint.getSelectedItemPosition(), background.getSelectedItemPosition(),
                response.getProgress() + VisualizerPreset.MIN_RESPONSE,
                shape[0].getProgress() + VisualizerPreset.MIN_SIZE,
                shape[1].getProgress() + VisualizerPreset.MIN_THICKNESS,
                shape[2].getProgress(), shape[3].getProgress());
    }

    private void chooseExportTrack() {
        if (tracks.isEmpty()) {
            if (draft != null) configureExport(draft.track, draft);
            return;
        }
        List<QueueStore.Track> candidates = new ArrayList<>(tracks);
        String[] names = new String[candidates.size()];
        for (int i = 0; i < names.length; i++) names[i] = candidates.get(i).title;
        int current = Math.max(0, Math.min(names.length - 1, player.getCurrentMediaItemIndex()));
        int[] selected = {current};
        AlertDialog.Builder chooser = new AlertDialog.Builder(this)
                .setTitle(R.string.export_track)
                .setSingleChoiceItems(names, current, (dialog, index) -> selected[0] = index)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.export_continue, (dialog, button) ->
                        configureExport(candidates.get(selected[0]), null));
        if (draft != null) chooser.setNeutralButton(R.string.resume_draft,
                (dialog, button) -> configureExport(draft.track, draft));
        chooser.show();
    }

    private void configureExport(QueueStore.Track track, ExportDraft restored) {
        player.pause();
        VisualizerPreset activePreset = restored == null ? preset : restored.preset;
        exportSetup = new ExportSetup(this, track, activePreset,
                (aspect, clip, layers, quality) ->
                        videoExport.start(track.uri, track.title, activePreset, aspect, clip, layers, quality),
                this::openCoverFile, () -> exportSetup = null, restored, this::saveDraft);
        exportSetup.show();
    }

    private void saveDraft(ExportDraft updated) {
        try {
            draftStore.save(updated);
            draft = updated;
        } catch (IOException error) {
            Toast.makeText(this, R.string.draft_save_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void openCoverFile() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        openDocumentPicker(pick, PICK_COVER);
    }

    private void openDocumentPicker(Intent picker, int request) {
        try {
            startActivityForResult(picker, request);
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, R.string.document_picker_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void openVideoDestination() {
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("video/mp4");
        save.putExtra(Intent.EXTRA_TITLE, videoExport.suggestedName());
        try {
            startActivityForResult(save, SAVE_VIDEO);
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, R.string.export_no_picker, Toast.LENGTH_LONG).show();
        }
    }

    private void renderExport() {
        VideoExport.State state = videoExport.state();
        boolean idle = state == VideoExport.State.IDLE;
        boolean ready = state == VideoExport.State.READY;
        boolean saving = state == VideoExport.State.SAVING;
        export.setText(ready ? R.string.export_save : R.string.export_button);
        enable(export, ready || (idle && (!tracks.isEmpty() || draft != null)));
        cancelExport.setText(ready ? R.string.export_discard : R.string.export_cancel);
        cancelExport.setVisibility(idle || saving ? View.GONE : View.VISIBLE);
        updateExportStatus();
    }

    private void updateExportStatus() {
        VideoExport.State state = videoExport.state();
        int percent = videoExport.progressPercent();
        CharSequence statusText;
        if (state == VideoExport.State.ANALYZING || state == VideoExport.State.RENDERING) {
            String stage = getString(state == VideoExport.State.ANALYZING
                    ? R.string.export_analyzing : R.string.export_rendering);
            statusText = percent < 0 ? stage : getString(R.string.export_progress, stage, percent);
        } else if (state == VideoExport.State.READY) {
            statusText = getText(R.string.export_ready);
        } else if (state == VideoExport.State.SAVING) {
            statusText = getText(R.string.export_saving);
        } else {
            statusText = getText(tracks.isEmpty() ? R.string.export_empty : R.string.export_format);
        }
        if (!TextUtils.equals(exportStatus.getText(), statusText)) exportStatus.setText(statusText);
    }

    private void renderQueue() {
        renderExport();
        queue.removeAllViews();
        count.setText(tracks.size() + " trek");
        if (tracks.isEmpty()) {
            TextView empty = label("File yang ditambahkan akan muncul di sini.", 14, SECONDARY, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            empty.setBackground(surface(PANEL, BORDER, 14));
            queue.addView(empty);
            return;
        }
        int active = player.getCurrentMediaItemIndex();
        // Building a view per track is slow for a whole library, so show the part around the current one.
        int first = Math.max(0, Math.min(active - QUEUE_ROWS / 2, tracks.size() - QUEUE_ROWS));
        int last = Math.min(tracks.size(), first + QUEUE_ROWS);
        if (tracks.size() > QUEUE_ROWS) {
            Button all = button("Lihat semua antrean");
            styleButton(all, false);
            all.setOnClickListener(view -> showWholeQueue());
            queue.addView(all, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        for (int i = first; i < last; i++) {
            final int index = i;
            QueueStore.Track track = tracks.get(i);
            LinearLayout entry = row();
            entry.setBackground(surface(PANEL, i == active ? ACCENT : BORDER, 14));
            TextView select = label(track.title, 15, i == active ? ACCENT : TEXT, i == active);
            select.setGravity(Gravity.CENTER_VERTICAL);
            select.setMaxLines(2);
            select.setEllipsize(TextUtils.TruncateAt.END);
            select.setPadding(dp(14), dp(8), dp(8), dp(8));
            select.setMinimumHeight(dp(52));
            select.setSelected(i == active);
            select.setOnClickListener(view -> playTrack(index));
            entry.addView(select, new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = button("×");
            remove.setTextSize(22);
            remove.setContentDescription("Hapus " + track.title + " dari antrean");
            remove.setBackground(touchSurface(PANEL, 0, 14));
            remove.setOnClickListener(view -> removeTrack(index));
            entry.addView(remove, new LinearLayout.LayoutParams(dp(48), dp(48)));
            addWithTop(queue, entry, queue.getChildCount() == 0 ? 0 : 6);
        }
    }

    private void openPicker() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("audio/*");
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, PICK_AUDIO);
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, "Pemilih file tidak tersedia.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == SAVE_VIDEO) {
            if (data.getData() != null) videoExport.save(data.getData());
            return;
        }
        if (request == PICK_COVER) {
            if (exportSetup != null && data.getData() != null) exportSetup.loadCover(data.getData());
            return;
        }
        if (request == PICK_BACKGROUND) {
            if (data.getData() != null) chooseBackground(data.getData());
            return;
        }
        if (request == IMPORT_PRESET) {
            if (data.getData() != null) importPreset(data.getData());
            return;
        }
        if (request != PICK_AUDIO) return;
        Set<Uri> selected = new LinkedHashSet<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) selected.add(clip.getItemAt(i).getUri());
        }
        if (data.getData() != null) selected.add(data.getData());
        Set<Uri> existing = queuedUris();
        List<QueueStore.Track> added = new ArrayList<>();
        boolean temporary = false;
        for (Uri uri : selected) {
            if (uri == null || !existing.add(uri)) continue;
            boolean persistent = retainAccess(uri);
            temporary |= !persistent;
            added.add(new QueueStore.Track(uri, displayName(uri), persistent));
        }
        addTracks(added);
        if (temporary) Toast.makeText(this, "Beberapa file hanya dapat diputar pada sesi ini.", Toast.LENGTH_LONG).show();
    }

    private Set<Uri> queuedUris() {
        Set<Uri> queued = new LinkedHashSet<>();
        for (QueueStore.Track track : tracks) queued.add(track.uri);
        return queued;
    }

    private void addTracks(List<QueueStore.Track> added) {
        if (added.isEmpty()) {
            Toast.makeText(this, "Tidak ada file baru untuk ditambahkan.", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean start = tracks.isEmpty();
        List<MediaItem> items = new ArrayList<>(added.size());
        for (QueueStore.Track track : added) items.add(track.mediaItem());
        tracks.addAll(added);
        player.addMediaItems(items);
        if (start) {
            player.prepare();
            player.play();
        }
        saveQueue();
        renderQueue();
        renderPlayback();
    }

    private void playTrack(int index) {
        playbackError = null;
        player.seekToDefaultPosition(index);
        if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
        player.play();
        saveQueue();
    }

    private void showWholeQueue() {
        String[] names = new String[tracks.size()];
        for (int i = 0; i < names.length; i++) names[i] = tracks.get(i).title;
        new AlertDialog.Builder(this).setTitle("Antrean")
                .setItems(names, (dialog, index) -> {
                    if (index < tracks.size()) playTrack(index);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String libraryPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void openLibrary() {
        if (checkSelfPermission(libraryPermission()) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{libraryPermission()}, LIBRARY_ACCESS);
            return;
        }
        Toast.makeText(this, "Membaca pustaka musik…", Toast.LENGTH_SHORT).show();
        presetFiles.execute(() -> {
            List<MusicLibrary.Song> songs;
            try {
                songs = MusicLibrary.load(this);
            } catch (RuntimeException error) {
                Log.w("ResonansiLibrary", "Unable to read the music library", error);
                songs = null;
            }
            List<MusicLibrary.Song> loaded = songs;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (loaded == null || loaded.isEmpty()) {
                    Toast.makeText(this, loaded == null ? "Pustaka musik tidak dapat dibaca."
                            : "Belum ada musik di perangkat ini.", Toast.LENGTH_LONG).show();
                } else {
                    showCategories(loaded);
                }
            });
        });
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != LIBRARY_ACCESS) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) openLibrary();
        else Toast.makeText(this, "Izinkan akses musik di Pengaturan, atau gunakan + Audio.",
                Toast.LENGTH_LONG).show();
    }

    private void showCategories(List<MusicLibrary.Song> songs) {
        String[] categories = {"Folder", "Album", "Artis", "Genre", "Semua lagu"};
        new AlertDialog.Builder(this).setTitle("Pustaka musik")
                .setItems(categories, (dialog, choice) -> {
                    if (choice == categories.length - 1) showSongs("Semua lagu", songs);
                    else showGroups(categories[choice], MusicLibrary.group(songs, choice));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showGroups(String title, List<MusicLibrary.Group> groups) {
        String[] names = new String[groups.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = groups.get(i).name + " (" + groups.get(i).songs.size() + ")";
        }
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(names, (dialog, choice) ->
                        showSongs(groups.get(choice).name, groups.get(choice).songs))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showSongs(String title, List<MusicLibrary.Song> songs) {
        String[] names = new String[songs.size()];
        for (int i = 0; i < names.length; i++) names[i] = songs.get(i).title + " · " + songs.get(i).artist;
        boolean[] chosen = new boolean[songs.size()];
        new AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(names, chosen, (dialog, index, checked) -> chosen[index] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton("Tambah semua", (dialog, button) -> addSongs(songs, null))
                .setPositiveButton("Tambah terpilih", (dialog, button) -> addSongs(songs, chosen))
                .show();
    }

    /** Library files stay readable through the media permission, so they are kept in the saved queue. */
    private void addSongs(List<MusicLibrary.Song> songs, boolean[] chosen) {
        Set<Uri> existing = queuedUris();
        List<QueueStore.Track> added = new ArrayList<>();
        for (int i = 0; i < songs.size(); i++) {
            MusicLibrary.Song song = songs.get(i);
            if ((chosen == null || chosen[i]) && existing.add(song.uri())) {
                added.add(new QueueStore.Track(song.uri(), song.title, true));
            }
        }
        addTracks(added);
    }

    private boolean retainAccess(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return true;
        } catch (SecurityException error) {
            return false;
        }
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String title = cursor.getString(0);
                if (!TextUtils.isEmpty(title)) return title;
            }
        } catch (RuntimeException ignored) {
            // Some providers grant stream access without offering metadata.
        }
        return "Audio";
    }

    private void removeTrack(int index) {
        QueueStore.Track removed = tracks.remove(index);
        player.removeMediaItem(index);
        releaseAccess(removed);
        saveQueue();
        renderQueue();
        renderPlayback();
    }

    /** Gives up file access once the queue, the export draft and the playlists no longer need it. */
    private void releaseAccess(QueueStore.Track removed) {
        if (!removed.persistent || queuedUris().contains(removed.uri) || playlists.contains(removed.uri)
                || (draft != null && draft.track.uri.equals(removed.uri))) return;
        try {
            getContentResolver().releasePersistableUriPermission(removed.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Library files have no such grant, or the provider already revoked it.
        }
    }

    private void showPlaylists() {
        List<String> names = playlists.names();
        String[] entries = new String[names.size() + 1];
        entries[0] = "Simpan antrean sebagai playlist";
        for (int i = 0; i < names.size(); i++) {
            entries[i + 1] = names.get(i) + " (" + playlists.tracks(names.get(i)).size() + ")";
        }
        new AlertDialog.Builder(this).setTitle("Playlist")
                .setItems(entries, (dialog, choice) -> {
                    if (choice == 0) namePlaylist();
                    else showPlaylistActions(names.get(choice - 1));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void namePlaylist() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "Antrean masih kosong.", Toast.LENGTH_SHORT).show();
            return;
        }
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        name.setHint("Nama playlist");
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Simpan playlist")
                .setMessage("Nama yang sama akan mengganti playlist lama.")
                .setView(name)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Simpan", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String chosen = name.getText().toString().trim();
            if (chosen.isEmpty()) {
                name.setError("Masukkan nama playlist");
                return;
            }
            List<QueueStore.Track> replaced = playlists.tracks(chosen);
            playlists.save(chosen, tracks);
            for (QueueStore.Track track : replaced) releaseAccess(track);
            Toast.makeText(this, "Playlist disimpan.", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
    }

    private void showPlaylistActions(String name) {
        String[] actions = {"Putar", "Tambahkan ke antrean", "Hapus playlist"};
        new AlertDialog.Builder(this).setTitle(name).setItems(actions, (dialog, choice) -> {
            if (choice == 0) {
                replaceQueue(playlists.tracks(name));
            } else if (choice == 1) {
                Set<Uri> existing = queuedUris();
                List<QueueStore.Track> added = new ArrayList<>();
                for (QueueStore.Track track : playlists.tracks(name)) {
                    if (existing.add(track.uri)) added.add(track);
                }
                addTracks(added);
            } else {
                new AlertDialog.Builder(this).setMessage("Hapus playlist \u201c" + name + "\u201d?")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Hapus", (confirm, button) -> {
                            List<QueueStore.Track> removed = playlists.tracks(name);
                            playlists.delete(name);
                            for (QueueStore.Track track : removed) releaseAccess(track);
                        })
                        .show();
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void replaceQueue(List<QueueStore.Track> replacement) {
        if (replacement.isEmpty()) {
            Toast.makeText(this, "Playlist ini kosong.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<QueueStore.Track> previousTracks = new ArrayList<>(tracks);
        tracks.clear();
        tracks.addAll(replacement);
        List<MediaItem> items = new ArrayList<>(replacement.size());
        for (QueueStore.Track track : replacement) items.add(track.mediaItem());
        playbackError = null;
        player.setMediaItems(items, true);
        player.prepare();
        player.play();
        for (QueueStore.Track track : previousTracks) releaseAccess(track);
        saveQueue();
        renderQueue();
        renderPlayback();
    }

    private void saveQueue() {
        playback.save();
    }

    private void saveSettings() {
        store.saveSettings(preset.style, preset.palette, player.getRepeatMode(), player.getShuffleModeEnabled());
    }

    private Button transportButton(LinearLayout parent, String icon, String description, int width, boolean primary) {
        Button button = button(icon);
        button.setTextSize(23);
        button.setContentDescription(description);
        styleButton(button, primary);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(width), dp(50));
        params.setMarginStart(dp(4));
        params.setMarginEnd(dp(4));
        parent.addView(button, params);
        return button;
    }

    private Button button(String title) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextColor(TEXT);
        button.setTextSize(13);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setMinWidth(0);
        button.setMinHeight(0);
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        button.setStateListAnimator(null);
        return button;
    }

    private void styleButton(Button button, boolean selected) {
        button.setBackground(touchSurface(selected ? ACCENT : PANEL, selected ? 0 : BORDER, 12));
        button.setTextColor(selected ? BACKGROUND : TEXT);
    }

    private RippleDrawable touchSurface(int color, int border, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x447c9ab0), surface(color, border, radius),
                surface(Color.WHITE, 0, radius));
    }

    private GradientDrawable surface(int color, int border, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        if (border != 0) background.setStroke(dp(1), border);
        return background;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        params.setMarginStart(dp(3));
        params.setMarginEnd(dp(3));
        return params;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void addWithTop(LinearLayout parent, View child, int spacing) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(spacing);
        parent.addView(child, params);
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private static void enable(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : .45f);
    }

    private int dp(float units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }

    private static String time(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000);
        if (seconds >= 3600) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
