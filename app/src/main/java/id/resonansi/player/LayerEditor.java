package id.resonansi.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class LayerEditor {
    interface Listener {
        void apply(VideoLayers layers);
    }

    private static final int POSITION_X = 0;
    private static final int POSITION_Y = 1;
    private static final int SIZE = 2;
    private static final int TRANSPARENCY = 3;
    private static final int[] LABELS = {R.string.layer_x, R.string.layer_y, R.string.layer_size,
            R.string.layer_transparency};

    private final Activity activity;
    private final VideoAspect aspect;
    private final AlertDialog dialog;
    private final VisualizerView preview;
    private final LinearLayout coverOptions;
    private final LinearLayout titleOptions;
    private final Button choose;
    private final Button remove;
    private final Switch showTitle;
    private final EditText title;
    private final SeekBar[] sliders = new SeekBar[LABELS.length];
    private final TextView[] labels = new TextView[LABELS.length];
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();

    private Bitmap cover;
    private VideoLayers.Placement coverPlacement;
    private VideoLayers.Placement titlePlacement;
    private boolean editingCover = true;
    private boolean closed;
    private boolean loading;
    private float touchX;
    private float touchY;
    private int layerX;
    private int layerY;

    LayerEditor(Activity activity, PcmWindow pcm, VisualizerPreset preset, VideoAspect aspect,
            VideoLayers initial, String trackTitle, Runnable pickCover, Listener listener, Runnable dismissed) {
        this.activity = activity;
        this.aspect = aspect;
        cover = initial.cover;
        coverPlacement = initial.coverPlacement;
        titlePlacement = initial.titlePlacement;

        LinearLayout content = column();
        content.setPadding(dp(18), dp(6), dp(18), dp(8));
        preview = new VisualizerView(activity, pcm);
        preview.configure(preset);
        preview.setAspect(aspect);
        preview.setOnTouchListener(this::dragLayer);
        int previewHeight = Math.min(190, Math.max(90, activity.getResources()
                .getConfiguration().screenHeightDp / 3));
        content.addView(preview, new LinearLayout.LayoutParams(-1, dp(previewHeight)));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout controls = column();
        scroll.addView(controls);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

        RadioGroup layers = new RadioGroup(activity);
        layers.setOrientation(RadioGroup.HORIZONTAL);
        int coverId = addOption(layers, R.string.layer_cover);
        addOption(layers, R.string.layer_title);
        layers.check(coverId);
        controls.addView(layers);

        coverOptions = new LinearLayout(activity);
        choose = button(R.string.layer_choose_cover);
        choose.setOnClickListener(view -> pickCover.run());
        remove = button(R.string.layer_remove_cover);
        remove.setOnClickListener(view -> {
            cover = null;
            refreshPreview();
        });
        coverOptions.addView(choose, new LinearLayout.LayoutParams(0, dp(48), 1));
        coverOptions.addView(remove, new LinearLayout.LayoutParams(0, dp(48), 1));
        controls.addView(coverOptions);

        titleOptions = column();
        showTitle = new Switch(activity);
        showTitle.setText(R.string.layer_show_title);
        showTitle.setChecked(!initial.title.isEmpty());
        showTitle.setMinHeight(dp(48));
        titleOptions.addView(showTitle);
        title = new EditText(activity);
        title.setSingleLine();
        title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        title.setHint(R.string.layer_title);
        title.setText(initial.title.isEmpty() ? trackTitle : initial.title);
        title.setEnabled(showTitle.isChecked());
        titleOptions.addView(title);
        controls.addView(titleOptions);
        showTitle.setOnCheckedChangeListener((view, checked) -> {
            title.setEnabled(checked);
            refreshPreview();
        });
        title.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                refreshPreview();
            }

            @Override
            public void afterTextChanged(Editable text) {}
        });

        TextView dragHint = new TextView(activity);
        dragHint.setText(R.string.layer_drag_hint);
        controls.addView(dragHint);
        for (int i = 0; i < sliders.length; i++) addSlider(controls, i);

        layers.setOnCheckedChangeListener((group, checked) -> {
            editingCover = checked == coverId;
            syncControls();
        });
        syncControls();

        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.layer_edit)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.layer_apply, (view, action) -> listener.apply(snapshot()))
                .create();
        dialog.setOnDismissListener(view -> {
            closed = true;
            decoder.shutdownNow();
            preview.setPlaying(false);
            dismissed.run();
        });
    }

    void show() {
        dialog.show();
    }

    void dismiss() {
        dialog.dismiss();
    }

    void setPlaying(boolean playing) {
        preview.setPlaying(playing);
    }

    void loadCover(Uri uri) {
        if (closed || loading) return;
        loading = true;
        choose.setText(R.string.layer_loading_cover);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        refreshPreview();
        decoder.execute(() -> {
            Bitmap decoded;
            try {
                decoded = CoverImage.load(activity.getContentResolver(), uri);
            } catch (IOException | RuntimeException error) {
                decoded = null;
            }
            Bitmap result = decoded;
            activity.runOnUiThread(() -> {
                if (closed) return;
                loading = false;
                choose.setText(R.string.layer_choose_cover);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                if (result != null) cover = result;
                else Toast.makeText(activity, R.string.layer_invalid_cover, Toast.LENGTH_LONG).show();
                refreshPreview();
            });
        });
    }

    private void syncControls() {
        coverOptions.setVisibility(editingCover ? View.VISIBLE : View.GONE);
        titleOptions.setVisibility(editingCover ? View.GONE : View.VISIBLE);
        VideoLayers.Placement placement = editingCover ? coverPlacement : titlePlacement;
        sliders[SIZE].setMax(editingCover ? 85 : 16);
        sliders[SIZE].setProgress(placement.size - minimumSize());
        sliders[POSITION_X].setProgress(placement.x);
        sliders[POSITION_Y].setProgress(placement.y);
        sliders[TRANSPARENCY].setProgress(placement.transparency);
        refreshPreview();
    }

    private void storePlacement() {
        VideoLayers.Placement placement = new VideoLayers.Placement(sliders[POSITION_X].getProgress(),
                sliders[POSITION_Y].getProgress(), sliders[SIZE].getProgress() + minimumSize(),
                sliders[TRANSPARENCY].getProgress());
        if (editingCover) coverPlacement = placement;
        else titlePlacement = placement;
        refreshPreview();
    }

    private int minimumSize() {
        return editingCover ? 5 : 2;
    }

    private void refreshPreview() {
        choose.setEnabled(!loading);
        remove.setEnabled(!loading && cover != null);
        VideoLayers.Placement placement = editingCover ? coverPlacement : titlePlacement;
        int[] values = {placement.x, placement.y, placement.size, placement.transparency};
        for (int i = 0; i < labels.length; i++) {
            labels[i].setText(activity.getString(LABELS[i], values[i]));
        }
        preview.setLayers(snapshot());
    }

    private VideoLayers snapshot() {
        return new VideoLayers(cover, showTitle.isChecked() ? title.getText().toString().trim() : "",
                coverPlacement, titlePlacement);
    }

    private boolean dragLayer(View view, MotionEvent event) {
        float scale = aspect.scaleToFit(preview.getWidth(), preview.getHeight());
        float width = aspect.width * scale;
        float height = aspect.height * scale;
        if (width <= 0 || height <= 0) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                boolean missing = editingCover ? cover == null : !showTitle.isChecked() || title.length() == 0;
                if (missing || Math.abs(event.getX() - preview.getWidth() / 2f) > width / 2f
                        || Math.abs(event.getY() - preview.getHeight() / 2f) > height / 2f) return false;
                touchX = event.getX();
                touchY = event.getY();
                layerX = sliders[POSITION_X].getProgress();
                layerY = sliders[POSITION_Y].getProgress();
                return true;
            case MotionEvent.ACTION_MOVE:
                sliders[POSITION_X].setProgress(layerX + Math.round((event.getX() - touchX) * 100 / width));
                sliders[POSITION_Y].setProgress(layerY + Math.round((event.getY() - touchY) * 100 / height));
                storePlacement();
                return true;
            case MotionEvent.ACTION_UP:
                view.performClick();
                return true;
            default:
                return true;
        }
    }

    private int addOption(RadioGroup group, int label) {
        RadioButton button = new RadioButton(activity);
        int id = View.generateViewId();
        button.setId(id);
        button.setText(label);
        group.addView(button, new RadioGroup.LayoutParams(0, dp(48), 1));
        return id;
    }

    private void addSlider(LinearLayout controls, int index) {
        TextView label = new TextView(activity);
        SeekBar slider = new SeekBar(activity);
        slider.setId(View.generateViewId());
        slider.setMax(100);
        label.setLabelFor(slider.getId());
        controls.addView(label);
        controls.addView(slider, new LinearLayout.LayoutParams(-1, dp(44)));
        labels[index] = label;
        sliders[index] = slider;
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
                if (fromUser) storePlacement();
            }

            @Override
            public void onStartTrackingTouch(SeekBar view) {}

            @Override
            public void onStopTrackingTouch(SeekBar view) {}
        });
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private Button button(int label) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        return button;
    }

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }
}
