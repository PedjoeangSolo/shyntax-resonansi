package id.resonansi.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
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
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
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
    private static final int PICK_VIZ_IMAGE = 44;
    private static final int PICK_VIZ_FONT = 45;
    private static final int BACKGROUND = 0xff0d131b;
    private static final int PANEL = 0xff15212d;
    private static final int BORDER = 0xff283a4b;
    private static final int TEXT = 0xffedf5fa;
    private static final int SECONDARY = 0xffa7bac8;
    private static final int ACCENT = 0xffcdfa79;
    private final ExecutorService presetFiles = Executors.newSingleThreadExecutor();
    private VisualizerPreset pendingVizPreset;
    private List<org.json.JSONObject> pendingVizLayers;
    private int pendingVizLayerIndex = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final PcmWindow pcm = new PcmWindow();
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
    private PresetStore presets;
    private VisualizerPreset preset;
    private TextView presetInfo;
    private AudioEq audioEq;
    private TextView eqInfo;
    private AudioMetadata currentMetadata;
    private String loadedMetadataUri;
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
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        draftStore = new ExportDraft.Store(this);
        draft = draftStore.load();
        store = new QueueStore(this);
        tracks = store.restoreTracks();
        presets = new PresetStore(this);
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
        audioEq = new AudioEq(this);
        player = AudioGraph.create(this, pcm);
        player.setRepeatMode(store.repeatMode());
        player.setShuffleModeEnabled(store.shuffle());
        audioEq.attach(player.getAudioSessionId());

        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        setContentView(createScreen());
        player.addListener(new Player.Listener() {
            @Override
            public void onMediaItemTransition(MediaItem item, int reason) {
                playbackError = null;
                loadCurrentTrackMetadata();
            }

            @Override
            public void onEvents(Player player, Player.Events events) {
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)
                        || events.contains(Player.EVENT_AUDIO_SESSION_ID)) {
                    audioEq.attach(PlayerActivity.this.player.getAudioSessionId());
                }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    renderQueue();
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
        });
        if (!tracks.isEmpty()) {
            int index = 0;
            for (int i = 0; i < tracks.size(); i++) {
                if (tracks.get(i).uri.toString().equals(store.activeUri())) {
                    index = i;
                    break;
                }
            }
            long position = tracks.get(index).uri.toString().equals(store.activeUri()) ? store.position() : 0;
            List<MediaItem> items = new ArrayList<>(tracks.size());
            for (QueueStore.Track track : tracks) items.add(track.mediaItem());
            player.setMediaItems(items, index, position);
            player.prepare();
            loadCurrentTrackMetadata();
        }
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
    protected void onStop() {
        handler.removeCallbacks(progress);
        player.pause();
        if (exportSetup != null) exportSetup.pause();
        saveQueue();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (exportSetup != null) exportSetup.dismiss();
        presetFiles.shutdownNow();
        videoExport.dispose();
        if (audioEq != null) audioEq.release();
        if (currentMetadata != null && currentMetadata.cover != null && !currentMetadata.cover.isRecycled()) {
            currentMetadata.cover.recycle();
        }
        player.release();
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
        TextView brand = label("Resonansi", 26, TEXT, true);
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
        addWithTop(content, presetRow, 18);

        LinearLayout eqRow = row();
        LinearLayout eqSummary = column();
        eqSummary.addView(label(getString(R.string.eq_title), 19, TEXT, true));
        eqInfo = label(audioEq.summary(), 13, SECONDARY, false);
        eqSummary.addView(eqInfo);
        eqRow.addView(eqSummary, new LinearLayout.LayoutParams(0, -2, 1));
        Button eqButton = button(getString(R.string.eq_button));
        styleButton(eqButton, false);
        eqButton.setOnClickListener(view -> showEqualizerDialog());
        eqRow.addView(eqButton, new LinearLayout.LayoutParams(-2, dp(48)));
        addWithTop(content, eqRow, 14);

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
        visualizer.setPlaybackTime(position, duration == C.TIME_UNSET ? 0L : duration);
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
        String[] names = new String[saved.size() + 3];
        names[0] = getString(R.string.preset_new);
        names[1] = getString(R.string.viz_scene_new);
        names[2] = getString(R.string.preset_import);
        for (int i = 0; i < saved.size(); i++) names[i + 3] = saved.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle(R.string.preset_manage)
                .setItems(names, (dialog, choice) -> {
                    if (choice == 0) {
                        VisualizerPreset current = new VisualizerPreset(
                                getString(R.string.preset_default_name), preset.style, preset.palette,
                                preset.background, preset.response);
                        editPreset(-1, current);
                    } else if (choice == 1) {
                        createNewVizScene();
                    } else if (choice == 2) {
                        openPresetFile();
                    } else {
                        showPresetActions(choice - 3, saved.get(choice - 3));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void createNewVizScene() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setText(R.string.viz_scene_default_name);
        input.setHint(R.string.preset_name);
        int pad = dp(20);
        LinearLayout box = column();
        box.setPadding(pad, dp(8), pad, dp(8));
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        VizTemplate.StarterScene[] starters = VizTemplate.StarterScene.values();
        String[] starterLabels = new String[starters.length];
        for (int i = 0; i < starters.length; i++) starterLabels[i] = starters[i].label;
        Spinner starterPicker = presetField(box, R.string.viz_scene_starter, starterLabels, 0);

        new AlertDialog.Builder(this)
                .setTitle(R.string.viz_scene_new)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.preset_save, (dialog, which) -> {
                    VizTemplate.StarterScene chosen = starters[starterPicker.getSelectedItemPosition()];
                    String title = input.getText().toString().trim();
                    if (title.isEmpty() || title.equals(getString(R.string.viz_scene_default_name))) {
                        title = chosen == VizTemplate.StarterScene.CLASSIC
                                ? getString(R.string.viz_scene_default_name) : chosen.label;
                    }
                    try {
                        VisualizerPreset created = VizTemplate.createNewScene(this, title, chosen);
                        presets.save(-1, created);
                        applyPreset(created);
                        editVizLayers(created);
                    } catch (IOException error) {
                        Toast.makeText(this, R.string.viz_layers_error, Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }

    private void showPresetActions(int index, VisualizerPreset selected) {
        boolean isViz = selected.hasVizTemplate();
        String[] actions = isViz
                ? new String[]{getString(R.string.preset_apply), getString(R.string.viz_layers_edit),
                        getString(R.string.preset_edit), getString(R.string.preset_share),
                        getString(R.string.preset_delete)}
                : new String[]{getString(R.string.preset_apply), getString(R.string.preset_edit),
                        getString(R.string.preset_share), getString(R.string.preset_delete)};
        new AlertDialog.Builder(this).setTitle(selected.name).setItems(actions, (dialog, choice) -> {
            if (choice == 0) {
                applyPreset(selected);
            } else if (isViz && choice == 1) {
                editVizLayers(selected);
            } else {
                int mapped = isViz ? choice - 1 : choice;
                if (mapped == 1) editPreset(index, selected);
                else if (mapped == 2) sharePreset(selected);
                else new AlertDialog.Builder(this)
                        .setMessage(getString(R.string.preset_delete_prompt, selected.name))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.preset_delete, (confirm, button) -> presets.delete(index))
                        .show();
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void editVizLayers(VisualizerPreset selected) {
        VizTemplate template = VizTemplate.loadForEditor(this, selected.vizTemplate);
        if (template == null) {
            Toast.makeText(this, R.string.viz_layers_error, Toast.LENGTH_SHORT).show();
            return;
        }
        List<org.json.JSONObject> rawLayers = new ArrayList<>();
        for (VizTemplate.Element el : template.elements) {
            if (el.rawJson != null) rawLayers.add(el.rawJson);
        }
        showVizLayerList(selected, template.elements, rawLayers);
    }

    private void showVizLayerList(VisualizerPreset selected, List<VizTemplate.Element> elements,
            List<org.json.JSONObject> rawLayers) {
        String[] rows = new String[rawLayers.size() + 1];
        rows[0] = getString(R.string.viz_layers_add);
        for (int i = 0; i < rawLayers.size(); i++) {
            org.json.JSONObject obj = rawLayers.get(i);
            org.json.JSONObject vis = obj.optJSONObject("visible");
            boolean shown = vis == null || vis.optInt("v", 1) != 0;
            String label = obj.optString("_name", obj.optString("objType", "Layer"));
            rows[i + 1] = (shown ? "[✓] " : "[ ] ") + label;
        }
        new AlertDialog.Builder(this)
                .setTitle(selected.name + " · " + getString(R.string.viz_layers_edit))
                .setItems(rows, (dialog, which) -> {
                    if (which == 0) {
                        showAddVizLayerDialog(selected, elements, rawLayers);
                    } else {
                        showSingleVizLayerActions(selected, elements, rawLayers, which - 1);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAddVizLayerDialog(VisualizerPreset selected, List<VizTemplate.Element> elements,
            List<org.json.JSONObject> rawLayers) {
        VizTemplate.Type[] types = {
                VizTemplate.Type.RGB_SPLIT, VizTemplate.Type.MOTION_BLUR, VizTemplate.Type.BLUR,
                VizTemplate.Type.MIRROR, VizTemplate.Type.PARTICLES, VizTemplate.Type.BARS,
                VizTemplate.Type.IMAGE, VizTemplate.Type.TEXT
        };
        String[] labels = {
                "RGB Split Glitch", "Motion Blur", "Blur Effect", "Mirror Effect",
                "Partikel Bara", "Spektrum Bars", "Sampul Putar (Circle Mask)", "Judul & Waktu ({TimeCurrent})"
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.viz_layers_add)
                .setItems(labels, (dialog, which) -> {
                    rawLayers.add(VizTemplate.createDefaultElementJson(types[which]));
                    saveVizLayerEdits(selected, rawLayers);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showSingleVizLayerActions(VisualizerPreset selected, List<VizTemplate.Element> elements,
            List<org.json.JSONObject> rawLayers, int idx) {
        org.json.JSONObject target = rawLayers.get(idx);
        String objType = target.optString("objType", "");
        boolean hasImage = "Image".equals(objType) || "Particles".equals(objType);
        boolean hasFont = "Text".equals(objType);
        List<String> opts = new ArrayList<>();
        opts.add(getString(R.string.viz_layer_properties));
        if (hasImage) opts.add(getString(R.string.viz_layer_image));
        if (hasFont) opts.add(getString(R.string.viz_layer_font));
        opts.add(getString(R.string.viz_layers_toggle));
        opts.add(getString(R.string.viz_layers_up));
        opts.add(getString(R.string.viz_layers_down));
        opts.add(getString(R.string.viz_layers_remove));

        String title = target.optString("_name", objType.isEmpty() ? "Layer" : objType);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(opts.toArray(new String[0]), (dialog, choice) -> {
                    if (choice == 0) {
                        editVizLayerProperties(selected, rawLayers, idx);
                        return;
                    }
                    int offset = (hasImage || hasFont) ? 1 : 0;
                    if (hasImage && choice == 1) {
                        pendingVizPreset = selected;
                        pendingVizLayers = rawLayers;
                        pendingVizLayerIndex = idx;
                        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        picker.addCategory(Intent.CATEGORY_OPENABLE);
                        picker.setType("image/*");
                        openDocumentPicker(picker, PICK_VIZ_IMAGE);
                        return;
                    }
                    if (hasFont && choice == 1) {
                        pendingVizPreset = selected;
                        pendingVizLayers = rawLayers;
                        pendingVizLayerIndex = idx;
                        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        picker.addCategory(Intent.CATEGORY_OPENABLE);
                        picker.setType("*/*");
                        openDocumentPicker(picker, PICK_VIZ_FONT);
                        return;
                    }
                    int action = choice - offset;
                    if (action == 1) {
                        try {
                            org.json.JSONObject vis = target.optJSONObject("visible");
                            boolean shown = vis == null || vis.optInt("v", 1) != 0;
                            target.put("visible", new org.json.JSONObject().put("v", shown ? 0 : 1));
                        } catch (org.json.JSONException ignored) {
                            return;
                        }
                    } else if (action == 2 && idx > 0) {
                        rawLayers.set(idx, rawLayers.get(idx - 1));
                        rawLayers.set(idx - 1, target);
                    } else if (action == 3 && idx < rawLayers.size() - 1) {
                        rawLayers.set(idx, rawLayers.get(idx + 1));
                        rawLayers.set(idx + 1, target);
                    } else if (action == 4 && rawLayers.size() > 1) {
                        rawLayers.remove(idx);
                    }
                    saveVizLayerEdits(selected, rawLayers);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void editVizLayerProperties(VisualizerPreset selected, List<org.json.JSONObject> rawLayers, int idx) {
        org.json.JSONObject target = rawLayers.get(idx);
        String objType = target.optString("objType", "");
        String title = target.optString("_name", objType);

        if ("MirrorEffect".equals(objType)) {
            String[] modes = {"Horizontal", "Vertical", "Quad"};
            new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setItems(modes, (dialog, which) -> {
                        try {
                            target.put("mirrorMode", new org.json.JSONObject().put("v", modes[which]));
                            saveVizLayerEdits(selected, rawLayers);
                        } catch (org.json.JSONException ignored) {}
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }

        LinearLayout form = column();
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        if ("Text".equals(objType)) {
            TextView hint = label(getString(R.string.viz_layer_text), 13, SECONDARY, true);
            form.addView(hint);
            EditText textInput = new EditText(this);
            textInput.setSingleLine();
            org.json.JSONObject curText = target.optJSONObject("text");
            textInput.setText(curText != null ? curText.optString("v", "{Title}") : "{Title}");
            form.addView(textInput, new LinearLayout.LayoutParams(-1, -2));

            TextView sizeLabel = label("", 13, SECONDARY, true);
            addWithTop(form, sizeLabel, 10);
            SeekBar sizeBar = new SeekBar(this);
            sizeBar.setMax(90);
            org.json.JSONObject curSize = target.optJSONObject("fontSize");
            int initSize = curSize != null ? Math.max(14, Math.min(104, (int) Math.round(curSize.optDouble("v", 32)))) : 32;
            sizeBar.setProgress(initSize - 14);
            sizeLabel.setText(getString(R.string.viz_layer_scale, initSize));
            sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                    sizeLabel.setText(getString(R.string.viz_layer_scale, v + 14));
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            form.addView(sizeBar, new LinearLayout.LayoutParams(-1, dp(40)));

            Spinner fontStylePicker = presetField(form, R.string.viz_layer_font_style, VizTemplate.FONT_STYLES, 0);

            new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setView(form)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.preset_save, (d, w) -> {
                        try {
                            String txt = textInput.getText().toString().trim();
                            if (!txt.isEmpty()) target.put("text", new org.json.JSONObject().put("v", txt));
                            target.put("fontSize", new org.json.JSONObject().put("v", sizeBar.getProgress() + 14));
                            String chosenFont = VizTemplate.FONT_STYLES[fontStylePicker.getSelectedItemPosition()];
                            org.json.JSONObject existingFont = target.optJSONObject("font");
                            if (existingFont == null || !existingFont.optString("v", "").startsWith("local:")) {
                                target.put("font", new org.json.JSONObject().put("v", chosenFont));
                            }
                            saveVizLayerEdits(selected, rawLayers);
                        } catch (org.json.JSONException ignored) {}
                    })
                    .show();
            return;
        }

        if ("BlurEffect".equals(objType) || "MotionBlurEffect".equals(objType) || "RgbSplitEffect".equals(objType)) {
            String key = "BlurEffect".equals(objType) ? "blurRadius" : "amount";
            org.json.JSONObject cur = target.optJSONObject(key);
            int initPct = cur != null ? Math.max(10, Math.min(100, (int) Math.round(cur.optDouble("v", 0.5) * 100))) : 50;
            TextView strengthLabel = label(getString(R.string.viz_layer_strength, initPct), 13, SECONDARY, true);
            form.addView(strengthLabel);
            SeekBar bar = new SeekBar(this);
            bar.setMax(90);
            bar.setProgress(initPct - 10);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                    strengthLabel.setText(getString(R.string.viz_layer_strength, v + 10));
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            form.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));
            new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setView(form)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.preset_save, (d, w) -> {
                        try {
                            double value = (bar.getProgress() + 10) / 100.0;
                            target.put(key, new org.json.JSONObject().put("v", value));
                            saveVizLayerEdits(selected, rawLayers);
                        } catch (org.json.JSONException ignored) {}
                    })
                    .show();
            return;
        }

        // Image / Bars / Particles: position, scale, rotation, beat reactivity, & frequency range
        ScrollView propScroll = new ScrollView(this);
        propScroll.addView(form);

        org.json.JSONObject curPos = target.has("position") ? target.optJSONObject("position")
                : target.optJSONObject("alignmentPosition");
        float[] pos = curPos != null ? VizTemplate.parseVec2(curPos.optString("v", "0.5 0.5"), 0.5f, 0.5f)
                : new float[]{0.5f, 0.5f};
        int initPosX = Math.max(0, Math.min(100, Math.round(pos[0] * 100f)));
        int initPosY = Math.max(0, Math.min(100, Math.round(pos[1] * 100f)));

        TextView posXLabel = label(getString(R.string.viz_layer_pos_x, initPosX), 13, SECONDARY, true);
        form.addView(posXLabel);
        SeekBar posXBar = new SeekBar(this);
        posXBar.setMax(100);
        posXBar.setProgress(initPosX);
        posXBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                posXLabel.setText(getString(R.string.viz_layer_pos_x, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(posXBar, new LinearLayout.LayoutParams(-1, dp(38)));

        TextView posYLabel = label(getString(R.string.viz_layer_pos_y, initPosY), 13, SECONDARY, true);
        addWithTop(form, posYLabel, 6);
        SeekBar posYBar = new SeekBar(this);
        posYBar.setMax(100);
        posYBar.setProgress(initPosY);
        posYBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                posYLabel.setText(getString(R.string.viz_layer_pos_y, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(posYBar, new LinearLayout.LayoutParams(-1, dp(38)));

        org.json.JSONObject curScale = target.optJSONObject("scale");
        float[] sc = curScale != null ? VizTemplate.parseVec2(curScale.optString("v", "0.7 0.7"), 0.7f, 0.7f) : new float[]{0.7f, 0.7f};
        int initScale = Math.max(20, Math.min(160, Math.round(sc[0] * 100f)));
        TextView scaleLabel = label(getString(R.string.viz_layer_scale, initScale), 13, SECONDARY, true);
        addWithTop(form, scaleLabel, 6);
        SeekBar scaleBar = new SeekBar(this);
        scaleBar.setMax(140);
        scaleBar.setProgress(initScale - 20);
        scaleBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                scaleLabel.setText(getString(R.string.viz_layer_scale, v + 20));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(scaleBar, new LinearLayout.LayoutParams(-1, dp(38)));

        org.json.JSONObject curRot = target.optJSONObject("rotation");
        int initRot = curRot != null ? (((int) Math.round(curRot.optDouble("v", 0.0))) % 360 + 360) % 360 : 0;
        TextView rotLabel = label(getString(R.string.viz_layer_rotation, initRot), 13, SECONDARY, true);
        addWithTop(form, rotLabel, 6);
        SeekBar rotBar = new SeekBar(this);
        rotBar.setMax(360);
        rotBar.setProgress(initRot);
        rotBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                rotLabel.setText(getString(R.string.viz_layer_rotation, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(rotBar, new LinearLayout.LayoutParams(-1, dp(38)));

        org.json.JSONObject curBeat = target.optJSONObject("measureScale");
        int initBeat = 0;
        if (curBeat != null && curBeat.optJSONObject("A") != null) {
            initBeat = Math.max(0, Math.min(150, (int) Math.round(curBeat.optJSONObject("A").optDouble("v", 0.0) * 100)));
        }
        TextView beatLabel = label(getString(R.string.viz_layer_beat, initBeat), 13, SECONDARY, true);
        addWithTop(form, beatLabel, 6);
        SeekBar beatBar = new SeekBar(this);
        beatBar.setMax(150);
        beatBar.setProgress(initBeat);
        beatBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                beatLabel.setText(getString(R.string.viz_layer_beat, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(beatBar, new LinearLayout.LayoutParams(-1, dp(38)));

        Spinner colorPicker = null;
        Spinner freqPicker = null;
        SeekBar barsCountBar = null;
        if ("Bars".equals(objType) || "Particles".equals(objType)) {
            colorPicker = presetField(form, R.string.preset_color, VisualizerPreset.COLORS, 0);
        }
        if ("Bars".equals(objType)) {
            String[] freqLabels = {"Penuh (0–100%)", "Bass (0–30%)", "Vokal / Mid (25–75%)", "Treble (60–100%)"};
            freqPicker = presetField(form, R.string.viz_layer_freq, freqLabels, 0);
            org.json.JSONObject curBars = target.optJSONObject("barCount");
            int initBars = curBars != null ? Math.max(12, Math.min(64, curBars.optInt("v", 40))) : 40;
            TextView barsLabel = label(getString(R.string.viz_layer_bars, initBars), 13, SECONDARY, true);
            addWithTop(form, barsLabel, 6);
            barsCountBar = new SeekBar(this);
            barsCountBar.setMax(52);
            barsCountBar.setProgress(initBars - 12);
            barsCountBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                    barsLabel.setText(getString(R.string.viz_layer_bars, v + 12));
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            form.addView(barsCountBar, new LinearLayout.LayoutParams(-1, dp(38)));
        }
        Spinner finalColorPicker = colorPicker;
        Spinner finalFreqPicker = freqPicker;
        SeekBar finalBarsCountBar = barsCountBar;

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(propScroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.preset_save, (d, w) -> {
                    try {
                        String pText = String.format(Locale.US, "%.2f %.2f",
                                posXBar.getProgress() / 100f, posYBar.getProgress() / 100f);
                        target.put("position", new org.json.JSONObject().put("v", pText));
                        float sv = (scaleBar.getProgress() + 20) / 100f;
                        String sText = String.format(Locale.US, "%.2f %.2f", sv, sv);
                        target.put("scale", new org.json.JSONObject().put("v", sText));
                        target.put("rotation", new org.json.JSONObject().put("v", rotBar.getProgress()));
                        double bv = beatBar.getProgress() / 100.0;
                        target.put("measureScale", new org.json.JSONObject()
                                .put("measureWhat", new org.json.JSONObject().put("v", bv > 0.01 ? "Beat" : "Nothing"))
                                .put("A", new org.json.JSONObject().put("v", bv)));
                        if (finalColorPicker != null) {
                            int tint = VisualizerPreset.TINTS[finalColorPicker.getSelectedItemPosition()];
                            if ("Bars".equals(objType)) {
                                org.json.JSONObject seg = target.optJSONObject("Segment1");
                                if (seg == null) seg = new org.json.JSONObject().put("v", "RoundBars");
                                seg.put("colorFrom", new org.json.JSONObject().put("v", tint));
                                seg.put("colorTo", new org.json.JSONObject().put("v", tint));
                                target.put("Segment1", seg);
                            } else if ("Particles".equals(objType)) {
                                target.put("ColorFrom", new org.json.JSONObject().put("v", tint));
                            }
                        }
                        if (finalFreqPicker != null && finalBarsCountBar != null) {
                            float[][] ranges = {{0f, 1f}, {0f, 0.30f}, {0.25f, 0.75f}, {0.60f, 1f}};
                            float[] r = ranges[finalFreqPicker.getSelectedItemPosition()];
                            target.put("freqStart", new org.json.JSONObject().put("v", r[0]));
                            target.put("freqEnd", new org.json.JSONObject().put("v", r[1]));
                            target.put("barCount", new org.json.JSONObject().put("v", finalBarsCountBar.getProgress() + 12));
                        }
                        saveVizLayerEdits(selected, rawLayers);
                    } catch (org.json.JSONException ignored) {}
                })
                .show();
    }

    private void showEqualizerDialog() {
        LinearLayout form = column();
        form.setPadding(dp(20), dp(12), dp(20), dp(12));
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText(R.string.eq_enable);
        toggle.setChecked(audioEq.isEnabled());
        form.addView(toggle, new LinearLayout.LayoutParams(-1, -2));

        Spinner presetPicker = presetField(form, R.string.eq_preset, AudioEq.PRESET_NAMES, audioEq.presetIndex());

        int initBass = audioEq.bassStrength() / 10;
        TextView bassLabel = label(getString(R.string.eq_bass, initBass), 13, SECONDARY, true);
        addWithTop(form, bassLabel, 10);
        SeekBar bassBar = new SeekBar(this);
        bassBar.setMax(100);
        bassBar.setProgress(initBass);
        bassBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean f) {
                bassLabel.setText(getString(R.string.eq_bass, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        form.addView(bassBar, new LinearLayout.LayoutParams(-1, dp(40)));

        new AlertDialog.Builder(this)
                .setTitle(R.string.eq_title)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.preset_save, (d, w) -> {
                    audioEq.attach(player.getAudioSessionId());
                    audioEq.update(toggle.isChecked(), presetPicker.getSelectedItemPosition(),
                            bassBar.getProgress() * 10);
                    if (eqInfo != null) eqInfo.setText(audioEq.summary());
                })
                .show();
    }

    private void loadCurrentTrackMetadata() {
        MediaItem current = player.getCurrentMediaItem();
        if (current == null || current.localConfiguration == null) {
            loadedMetadataUri = null;
            visualizer.setTrackMetadata(null);
            return;
        }
        Uri uri = current.localConfiguration.uri;
        String key = uri.toString();
        if (key.equals(loadedMetadataUri)) return;
        loadedMetadataUri = key;
        String fallback = current.mediaMetadata.title != null ? current.mediaMetadata.title.toString() : "";
        presetFiles.execute(() -> {
            AudioMetadata meta = AudioMetadata.read(this, uri, fallback);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !key.equals(loadedMetadataUri)) {
                    if (meta.cover != null && !meta.cover.isRecycled()) meta.cover.recycle();
                    return;
                }
                AudioMetadata old = currentMetadata;
                currentMetadata = meta;
                visualizer.setTrackMetadata(meta);
                if (old != null && old.cover != null && !old.cover.isRecycled()) old.cover.recycle();
            });
        });
    }

    private void replaceVizLayerImage(Uri imageUri) {
        VisualizerPreset targetPreset = pendingVizPreset;
        List<org.json.JSONObject> layers = pendingVizLayers;
        int idx = pendingVizLayerIndex;
        pendingVizPreset = null;
        pendingVizLayers = null;
        pendingVizLayerIndex = -1;
        if (targetPreset == null || layers == null || idx < 0 || idx >= layers.size()) return;
        presetFiles.execute(() -> {
            try {
                String ref = VizTemplate.importImageAsset(this, targetPreset.vizTemplate, imageUri);
                layers.get(idx).put("customImage", new org.json.JSONObject().put("v", ref));
                VizTemplate.saveEditedElements(this, targetPreset.vizTemplate, layers);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (targetPreset.vizTemplate.equals(preset.vizTemplate)) visualizer.invalidate();
                    Toast.makeText(this, R.string.viz_layers_saved, Toast.LENGTH_SHORT).show();
                    editVizLayers(targetPreset);
                });
            } catch (IOException | org.json.JSONException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, R.string.viz_layers_error, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void replaceVizLayerFont(Uri fontUri) {
        VisualizerPreset targetPreset = pendingVizPreset;
        List<org.json.JSONObject> layers = pendingVizLayers;
        int idx = pendingVizLayerIndex;
        pendingVizPreset = null;
        pendingVizLayers = null;
        pendingVizLayerIndex = -1;
        if (targetPreset == null || layers == null || idx < 0 || idx >= layers.size()) return;
        presetFiles.execute(() -> {
            try {
                String ref = VizTemplate.importFontAsset(this, targetPreset.vizTemplate, fontUri);
                layers.get(idx).put("font", new org.json.JSONObject().put("v", ref));
                VizTemplate.saveEditedElements(this, targetPreset.vizTemplate, layers);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (targetPreset.vizTemplate.equals(preset.vizTemplate)) visualizer.invalidate();
                    Toast.makeText(this, R.string.viz_layers_saved, Toast.LENGTH_SHORT).show();
                    editVizLayers(targetPreset);
                });
            } catch (IOException | org.json.JSONException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, R.string.viz_layers_error, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void saveVizLayerEdits(VisualizerPreset selected, List<org.json.JSONObject> rawLayers) {
        try {
            VizTemplate.saveEditedElements(this, selected.vizTemplate, rawLayers);
            if (selected.vizTemplate.equals(preset.vizTemplate)) {
                visualizer.invalidate();
            }
            Toast.makeText(this, R.string.viz_layers_saved, Toast.LENGTH_SHORT).show();
            editVizLayers(selected);
        } catch (IOException error) {
            Toast.makeText(this, R.string.viz_layers_error, Toast.LENGTH_LONG).show();
        }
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
        Runnable update = () -> {
            VisualizerPreset draft = draftPreset(name, style, tint, background, amount, selected.vizTemplate);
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
            VisualizerPreset draft = draftPreset(name, style, tint, background, amount, selected.vizTemplate);
            if (draft.name.isEmpty()) {
                name.setError(getString(R.string.preset_name_required));
                return;
            }
            presets.save(index, draft);
            applyPreset(draft);
            dialog.dismiss();
        });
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
            Spinner background, SeekBar response, String vizTemplate) {
        return new VisualizerPreset(name.getText().toString().trim(), style.getSelectedItemPosition(),
                tint.getSelectedItemPosition(), background.getSelectedItemPosition(),
                response.getProgress() + VisualizerPreset.MIN_RESPONSE, vizTemplate);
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
        for (int i = 0; i < tracks.size(); i++) {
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
            select.setOnClickListener(view -> {
                playbackError = null;
                player.seekToDefaultPosition(index);
                if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
                player.play();
                saveQueue();
            });
            entry.addView(select, new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = button("×");
            remove.setTextSize(22);
            remove.setContentDescription("Hapus " + track.title + " dari antrean");
            remove.setBackground(touchSurface(PANEL, 0, 14));
            remove.setOnClickListener(view -> removeTrack(index));
            entry.addView(remove, new LinearLayout.LayoutParams(dp(48), dp(48)));
            addWithTop(queue, entry, i == 0 ? 0 : 6);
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
        if (request == IMPORT_PRESET) {
            if (data.getData() != null) importPreset(data.getData());
            return;
        }
        if (request == PICK_VIZ_IMAGE) {
            if (data.getData() != null) replaceVizLayerImage(data.getData());
            return;
        }
        if (request == PICK_VIZ_FONT) {
            if (data.getData() != null) replaceVizLayerFont(data.getData());
            return;
        }
        if (request != PICK_AUDIO) return;
        Set<Uri> selected = new LinkedHashSet<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) selected.add(clip.getItemAt(i).getUri());
        }
        if (data.getData() != null) selected.add(data.getData());
        Set<Uri> existing = new LinkedHashSet<>();
        for (QueueStore.Track track : tracks) existing.add(track.uri);
        List<MediaItem> added = new ArrayList<>();
        boolean start = tracks.isEmpty();
        boolean temporary = false;
        for (Uri uri : selected) {
            if (uri == null || !existing.add(uri)) continue;
            boolean persistent = retainAccess(uri);
            temporary |= !persistent;
            QueueStore.Track track = new QueueStore.Track(uri, displayName(uri), persistent);
            tracks.add(track);
            added.add(track.mediaItem());
        }
        if (added.isEmpty()) {
            Toast.makeText(this, "Tidak ada file baru untuk ditambahkan.", Toast.LENGTH_SHORT).show();
            return;
        }
        player.addMediaItems(added);
        if (start) {
            player.prepare();
            player.play();
        }
        saveQueue();
        renderQueue();
        renderPlayback();
        if (temporary) Toast.makeText(this, "Beberapa file hanya dapat diputar pada sesi ini.", Toast.LENGTH_LONG).show();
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
        if (removed.persistent && (draft == null || !draft.track.uri.equals(removed.uri))) {
            try {
                getContentResolver().releasePersistableUriPermission(removed.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // The provider may already have revoked access.
            }
        }
        saveQueue();
        renderQueue();
        renderPlayback();
    }

    private void saveQueue() {
        MediaItem current = player.getCurrentMediaItem();
        store.save(tracks, current == null ? "" : current.mediaId, player.getCurrentPosition());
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
