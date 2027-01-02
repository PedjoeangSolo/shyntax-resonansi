package id.resonansi.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.Locale;

@UnstableApi
final class ExportSetup {
    interface DraftListener {
        void accept(ExportDraft draft);
    }

    interface Listener {
        void export(VideoAspect aspect, AudioClip clip, VideoLayers layers, ExportQuality quality);
    }

    private final ExoPlayer player;
    private final MediaItem source;
    private final VisualizerView preview;
    private final TextView dimensions;
    private final QueueStore.Track track;
    private final VisualizerPreset preset;
    private final ExportDraft restored;
    private final DraftListener saveDraft;
    private ExportQuality quality = ExportQuality.HD;
    private final TextView hint;
    private final TextView startLabel;
    private final TextView endLabel;
    private final TextView length;
    private final SeekBar start;
    private final SeekBar end;
    private final Button play;
    private final AlertDialog dialog;
    private final Activity activity;

    private VideoAspect aspect = VideoAspect.LANDSCAPE;
    private VideoLayers layers = VideoLayers.EMPTY;
    private LayerEditor layerEditor;
    private long durationMs;
    private long sourceDurationMs;
    private boolean loaded;
    private boolean prepareClip = true;

    ExportSetup(Activity activity, QueueStore.Track track, VisualizerPreset preset, Listener listener,
            Runnable pickCover, Runnable dismissed, ExportDraft restored, DraftListener saveDraft) {
        this.activity = activity;
        this.track = track;
        this.preset = preset;
        this.restored = restored;
        this.saveDraft = saveDraft;
        if (restored != null) {
            aspect = restored.aspect;
            quality = restored.quality;
            layers = restored.layers;
        }
        source = track.mediaItem();
        PcmWindow pcm = new PcmWindow();
        player = AudioGraph.create(activity, pcm);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(12));
        ScrollView scroller = new ScrollView(activity);
        scroller.addView(form);

        preview = new VisualizerView(activity, pcm);
        preview.configure(preset);
        preview.setLayers(layers);
        form.addView(preview, new LinearLayout.LayoutParams(-1, dp(218)));

        RadioGroup ratios = new RadioGroup(activity);
        ratios.setOrientation(RadioGroup.HORIZONTAL);
        for (VideoAspect choice : VideoAspect.values()) {
            RadioButton button = new RadioButton(activity);
            button.setId(View.generateViewId());
            button.setText(choice.label);
            button.setOnClickListener(view -> { showAspect(choice); persist(); });
            ratios.addView(button, new RadioGroup.LayoutParams(0, dp(48), 1));
            if (choice == aspect) ratios.check(button.getId());
        }
        form.addView(ratios);
        dimensions = text(form);
        showAspect(aspect);
        RadioGroup resolutions = new RadioGroup(activity);
        resolutions.setOrientation(RadioGroup.HORIZONTAL);
        for (ExportQuality option : ExportQuality.values()) {
            RadioButton button = new RadioButton(activity);
            button.setId(View.generateViewId());
            button.setText(option.label);
            button.setOnClickListener(view -> {
                quality = option;
                updateEstimate();
                persist();
            });
            resolutions.addView(button, new RadioGroup.LayoutParams(0, dp(48), 1));
            if (option == quality) resolutions.check(button.getId());
        }
        form.addView(resolutions);

        Button editLayers = new Button(activity);
        editLayers.setAllCaps(false);
        editLayers.setText(R.string.layer_edit);
        editLayers.setOnClickListener(view -> {
            CharSequence metadataTitle = player.getMediaMetadata().title;
            String title = metadataTitle == null || track.title.contentEquals(metadataTitle)
                    ? track.title.replaceFirst("\\.[A-Za-z0-9]{2,5}$", "") : metadataTitle.toString();
            layerEditor = new LayerEditor(activity, pcm, preset, aspect, layers, title, pickCover,
                    updated -> {
                        layers = updated;
                        preview.setLayers(updated);
                        persist();
                    }, () -> layerEditor = null);
            layerEditor.setPlaying(player.isPlaying());
            layerEditor.show();
        });
        form.addView(editLayers, new LinearLayout.LayoutParams(-1, dp(48)));

        hint = text(form);
        hint.setText(R.string.export_loading_audio);
        startLabel = text(form);
        start = slider(form, startLabel, R.string.export_clip_start);
        endLabel = text(form);
        end = slider(form, endLabel, R.string.export_clip_end);
        length = text(form);
        start.setOnSeekBarChangeListener(rangeChange(true));
        end.setOnSeekBarChangeListener(rangeChange(false));
        setTrimVisible(false);

        play = new Button(activity);
        play.setAllCaps(false);
        play.setEnabled(false);
        play.setText(R.string.export_play_clip);
        play.setOnClickListener(view -> togglePlayback());
        form.addView(play, new LinearLayout.LayoutParams(-1, dp(50)));

        dialog = new AlertDialog.Builder(activity)
                .setTitle(track.title)
                .setView(scroller)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.export_start, (view, button) -> listener.export(aspect, selectedClip(), layers, quality))
                .create();
        dialog.setOnDismissListener(view -> {
            if (layerEditor != null) layerEditor.dismiss();
            player.release();
            dismissed.run();
        });

        player.addListener(new Player.Listener() {
            @Override
            public void onEvents(Player player, Player.Events events) {
                if (!loaded && player.getPlaybackState() == Player.STATE_READY) {
                    loaded = true;
                    long duration = player.getDuration();
                    sourceDurationMs = duration;
                    if (duration > 0 && player.isCurrentMediaItemSeekable()) {
                        durationMs = duration;
                        int ticks = (int) Math.min(durationMs, 20_000);
                        start.setMax(ticks);
                        end.setMax(ticks);
                        end.setProgress(ticks);
                        if (restored != null && restored.to > restored.from) {
                            int last = (int) Math.round(ticks * Math.min(1, restored.to / (double) duration));
                            int first = (int) Math.round(ticks * Math.min(1, restored.from / (double) duration));
                            end.setProgress(Math.max(1, last));
                            start.setProgress(Math.min(end.getProgress() - 1, first));
                        }
                        hint.setText(R.string.export_clip_instruction);
                        setTrimVisible(true);
                        showRange();
                    } else {
                        hint.setText(R.string.export_clip_full_only);
                    }
                    updateEstimate();
                    persist();
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                }
                preview.setPlaying(player.isPlaying());
                if (layerEditor != null) layerEditor.setPlaying(player.isPlaying());
                boolean active = player.getPlayWhenReady() && player.getPlayerError() == null
                        && player.getPlaybackState() != Player.STATE_ENDED;
                play.setEnabled(loaded);
                play.setText(active ? R.string.export_pause_clip : R.string.export_play_clip);
                if (player.getPlayerError() != null) hint.setText(R.string.export_preview_error);
            }
        });
    }

    void show() {
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        player.setMediaItem(source);
        player.prepare();
    }

    void loadCover(Uri uri) {
        if (layerEditor != null) layerEditor.loadCover(uri);
    }

    void pause() {
        player.pause();
    }

    void dismiss() {
        dialog.dismiss();
    }

    private void showAspect(VideoAspect choice) {
        aspect = choice;
        preview.setAspect(choice);
        updateEstimate();
    }

    private SeekBar.OnSeekBarChangeListener rangeChange(boolean movingStart) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (movingStart && progress >= end.getProgress()) {
                    start.setProgress(end.getProgress() - 1);
                } else if (!movingStart && progress <= start.getProgress()) {
                    end.setProgress(start.getProgress() + 1);
                }
                player.pause();
                prepareClip = true;
                hint.setText(R.string.export_clip_instruction);
                showRange();
                persist();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        };
    }

    private void setTrimVisible(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        startLabel.setVisibility(visibility);
        start.setVisibility(visibility);
        endLabel.setVisibility(visibility);
        end.setVisibility(visibility);
        length.setVisibility(visibility);
    }

    private void showRange() {
        long from = position(start);
        long to = position(end);
        startLabel.setText(activity.getString(R.string.export_clip_from, time(from)));
        endLabel.setText(activity.getString(R.string.export_clip_to, time(to)));
        length.setText(activity.getString(R.string.export_clip_length, time(to - from)));
        start.setContentDescription(startLabel.getText());
        end.setContentDescription(endLabel.getText());
        updateEstimate();
    }

    private void persist() {
        if (!loaded) {
            if (restored != null) saveDraft.accept(new ExportDraft(track, preset, aspect, quality,
                    restored.from, restored.to, layers));
            return;
        }
        saveDraft.accept(new ExportDraft(track, preset, aspect, quality,
                durationMs > 0 ? position(start) : 0, durationMs > 0 ? position(end) : 0, layers));
    }

    private void updateEstimate() {
        long lengthMs = durationMs > 0 ? position(end) - position(start) : sourceDurationMs;
        String resolution = activity.getString(R.string.export_resolution, quality.pixels(aspect.width),
                quality.pixels(aspect.height), quality.fps);
        dimensions.setText(lengthMs > 0
                ? activity.getString(R.string.export_estimate, resolution,
                        quality.estimatedMegabytes(lengthMs)) : resolution);
    }

    private static String time(long milliseconds) {
        return String.format(Locale.ROOT, "%d:%02d.%03d",
                milliseconds / 60_000, milliseconds / 1_000 % 60, milliseconds % 1_000);
    }

    private long position(SeekBar slider) {
        return Math.round(durationMs * (slider.getProgress() / (double) slider.getMax()));
    }

    private AudioClip selectedClip() {
        return durationMs > 0
                ? AudioClip.within(position(start), position(end), durationMs) : AudioClip.FULL;
    }

    private void togglePlayback() {
        if (!prepareClip && player.getPlayWhenReady() && player.getPlayerError() == null
                && player.getPlaybackState() != Player.STATE_ENDED) {
            player.pause();
            return;
        }
        if (prepareClip || player.getPlayerError() != null) {
            player.setMediaItem(selectedClip().applyTo(source));
            player.prepare();
            prepareClip = false;
        } else if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.seekToDefaultPosition();
        }
        player.play();
    }

    private TextView text(LinearLayout form) {
        TextView view = new TextView(activity);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(26));
        form.addView(view);
        return view;
    }

    private SeekBar slider(LinearLayout form, TextView label, int description) {
        SeekBar view = new SeekBar(activity);
        view.setId(View.generateViewId());
        view.setContentDescription(activity.getText(description));
        label.setLabelFor(view.getId());
        form.addView(view, new LinearLayout.LayoutParams(-1, dp(42)));
        return view;
    }

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }
}
