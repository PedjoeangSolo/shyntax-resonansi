package id.resonansi.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Renders an imported Avee Player .viz template with effects onto a live preview or export Canvas. */
@SuppressWarnings("deprecation")
final class VizRenderer {
    private static final int MAX_IMAGE_DIM = 1920;
    private static final int PARTICLE_COUNT = 56;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint effectPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path clipPath = new Path();
    private final RectF rect = new RectF();
    private final PorterDuffXfermode addMode = new PorterDuffXfermode(PorterDuff.Mode.ADD);
    private final PorterDuffXfermode screenMode = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);
    private final ColorMatrixColorFilter redFilter;
    private final ColorMatrixColorFilter cyanFilter;
    private final Typeface defaultTypeface = Typeface.create("sans-serif-medium", Typeface.BOLD);

    private String loadedTemplateId;
    private long loadedSceneStamp;
    private VizTemplate loadedTemplate;
    private boolean hasPostEffects;
    private final Map<String, Bitmap> bitmaps = new HashMap<>();
    private final Map<String, Movie> movies = new HashMap<>();
    private final Map<String, Bitmap> movieFrames = new HashMap<>();
    private final Map<String, Typeface> fonts = new HashMap<>();

    private Bitmap frameBuffer;
    private Canvas frameCanvas;
    private Bitmap scratchBuffer;
    private Canvas scratchCanvas;
    private Bitmap trailBuffer;
    private Canvas trailCanvas;
    private Bitmap blurBuffer;
    private Canvas blurCanvas;

    private String trackTitle = "";
    private String trackArtist = "";
    private Bitmap trackCover;
    private float phase;
    private long lastDrawTimeMs;

    void setTrackMetadata(String title, String artist, Bitmap cover) {
        trackTitle = title == null ? "" : title.trim();
        trackArtist = artist == null ? "" : artist.trim();
        trackCover = cover;
    }

    VizRenderer() {
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        ColorMatrix red = new ColorMatrix(new float[]{
                1, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0, 0, 0, 1, 0
        });
        ColorMatrix cyan = new ColorMatrix(new float[]{
                0, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, 1, 0
        });
        redFilter = new ColorMatrixColorFilter(red);
        cyanFilter = new ColorMatrixColorFilter(cyan);
    }

    boolean draw(Context context, Canvas canvas, int width, int height,
            VisualizerPreset preset, float[] values, VideoLayers layers,
            long positionMs, long durationMs) {
        if (context == null || preset == null || !preset.hasVizTemplate()) return false;
        ensureLoaded(context, preset.vizTemplate);
        if (loadedTemplate == null || loadedTemplate.elements.isEmpty()) return false;

        float bass = computeBass(values, preset.response);
        phase += 0.033f * (1f + bass * 1.4f);
        lastDrawTimeMs = positionMs > 0L ? positionMs : Math.round(phase * 1000f);

        Canvas target = canvas;
        if (hasPostEffects) {
            ensureBuffers(width, height);
            target = frameCanvas;
        }
        target.drawColor(Color.BLACK);

        for (VizTemplate.Element el : loadedTemplate.elements) {
            if (!el.visible) continue;
            switch (el.type) {
                case IMAGE:
                    drawImage(target, width, height, el, bass, layers);
                    break;
                case BARS:
                    drawBars(target, width, height, el, values, preset.response, bass);
                    break;
                case PARTICLES:
                    drawParticles(target, width, height, el, bass);
                    break;
                case TEXT:
                    drawText(target, width, height, el, bass, layers, positionMs, durationMs);
                    break;
                case BLUR:
                    if (hasPostEffects) applyBlur(width, height, el.effectStrength);
                    break;
                case MOTION_BLUR:
                    if (hasPostEffects) applyMotionBlur(width, height, el.effectStrength);
                    break;
                case RGB_SPLIT:
                    if (hasPostEffects) applyRgbSplit(width, height, el.effectStrength, el.beatScale, bass);
                    break;
                case MIRROR:
                    if (hasPostEffects) applyMirror(width, height, el.mirrorMode);
                    break;
            }
        }

        if (hasPostEffects) {
            effectPaint.reset();
            effectPaint.setFilterBitmap(true);
            canvas.drawBitmap(frameBuffer, 0, 0, effectPaint);
        }

        paint.setXfermode(null);
        paint.setColorFilter(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        return true;
    }

    void release() {
        recycleBitmaps();
        recycleBuffer(frameBuffer);
        recycleBuffer(scratchBuffer);
        recycleBuffer(trailBuffer);
        recycleBuffer(blurBuffer);
        frameBuffer = null;
        scratchBuffer = null;
        trailBuffer = null;
        blurBuffer = null;
    }

    private void ensureLoaded(Context context, String templateId) {
        File sceneFile = new File(new File(new File(context.getFilesDir(), "viz-templates"), templateId), "scene.json");
        long stamp = sceneFile.lastModified();
        if (templateId.equals(loadedTemplateId) && stamp == loadedSceneStamp) return;
        recycleBitmaps();
        loadedTemplateId = templateId;
        loadedSceneStamp = stamp;
        loadedTemplate = VizTemplate.load(context, templateId);
        hasPostEffects = false;
        if (loadedTemplate == null) return;
        for (VizTemplate.Element el : loadedTemplate.elements) {
            if ((el.type == VizTemplate.Type.IMAGE || el.type == VizTemplate.Type.PARTICLES)
                    && el.imageFile != null && !bitmaps.containsKey(el.imageFile) && !movies.containsKey(el.imageFile)) {
                File assetFile = new File(loadedTemplate.directory, el.imageFile);
                Movie gif = decodeAnimatedGif(assetFile);
                if (gif != null) {
                    movies.put(el.imageFile, gif);
                } else {
                    Bitmap decoded = decodeBounded(assetFile);
                    if (decoded != null) bitmaps.put(el.imageFile, decoded);
                }
            }
            if (el.type == VizTemplate.Type.TEXT && !el.fontRef.isEmpty() && !fonts.containsKey(el.fontRef)) {
                Typeface tf = resolveTypeface(loadedTemplate.directory, el.fontRef);
                if (tf != null) fonts.put(el.fontRef, tf);
            }
            if (el.type == VizTemplate.Type.BLUR || el.type == VizTemplate.Type.MOTION_BLUR
                    || el.type == VizTemplate.Type.RGB_SPLIT || el.type == VizTemplate.Type.MIRROR) {
                hasPostEffects = true;
            }
        }
    }

    private void ensureBuffers(int width, int height) {
        if (frameBuffer != null && frameBuffer.getWidth() == width && frameBuffer.getHeight() == height) {
            return;
        }
        recycleBuffer(frameBuffer);
        recycleBuffer(scratchBuffer);
        recycleBuffer(trailBuffer);
        recycleBuffer(blurBuffer);
        frameBuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        frameCanvas = new Canvas(frameBuffer);
        scratchBuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        scratchCanvas = new Canvas(scratchBuffer);
        trailBuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        trailCanvas = new Canvas(trailBuffer);
        blurBuffer = null;
        blurCanvas = null;
    }

    private void applyBlur(int width, int height, float strength) {
        int divisor = Math.max(3, Math.min(12, Math.round(4f + strength * 5f)));
        int bw = Math.max(8, width / divisor);
        int bh = Math.max(8, height / divisor);
        if (blurBuffer == null || blurBuffer.getWidth() != bw || blurBuffer.getHeight() != bh) {
            recycleBuffer(blurBuffer);
            blurBuffer = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            blurCanvas = new Canvas(blurBuffer);
        }
        effectPaint.reset();
        effectPaint.setFilterBitmap(true);
        rect.set(0, 0, bw, bh);
        blurCanvas.drawBitmap(frameBuffer, null, rect, effectPaint);
        rect.set(0, 0, width, height);
        frameCanvas.drawBitmap(blurBuffer, null, rect, effectPaint);
    }

    private void applyMotionBlur(int width, int height, float strength) {
        int trailAlpha = Math.max(25, Math.min(210, Math.round(strength * 210f)));
        effectPaint.reset();
        effectPaint.setFilterBitmap(true);
        effectPaint.setAlpha(trailAlpha);
        frameCanvas.drawBitmap(trailBuffer, 0, 0, effectPaint);

        effectPaint.setAlpha(255);
        trailCanvas.drawColor(Color.BLACK);
        trailCanvas.drawBitmap(frameBuffer, 0, 0, effectPaint);
    }

    private void applyRgbSplit(int width, int height, float strength, float beatScale, float bass) {
        float offset = Math.min(width, height) * 0.014f * strength * (0.35f + bass * beatScale * 1.4f);
        if (offset < 1f) return;

        scratchCanvas.drawColor(Color.BLACK);
        effectPaint.reset();
        effectPaint.setFilterBitmap(true);
        scratchCanvas.drawBitmap(frameBuffer, 0, 0, effectPaint);

        frameCanvas.drawColor(Color.BLACK);
        effectPaint.setColorFilter(redFilter);
        frameCanvas.drawBitmap(scratchBuffer, -offset, 0, effectPaint);

        effectPaint.setColorFilter(cyanFilter);
        effectPaint.setXfermode(addMode);
        frameCanvas.drawBitmap(scratchBuffer, offset, 0, effectPaint);
        effectPaint.setXfermode(null);
        effectPaint.setColorFilter(null);
    }

    private void applyMirror(int width, int height, VizTemplate.MirrorMode mode) {
        effectPaint.reset();
        effectPaint.setFilterBitmap(true);
        scratchCanvas.drawBitmap(frameBuffer, 0, 0, effectPaint);

        if (mode == VizTemplate.MirrorMode.HORIZONTAL || mode == VizTemplate.MirrorMode.QUAD) {
            int save = frameCanvas.save();
            frameCanvas.clipRect(width * 0.5f, 0, width, height);
            frameCanvas.scale(-1f, 1f, width * 0.5f, height * 0.5f);
            frameCanvas.drawBitmap(scratchBuffer, 0, 0, effectPaint);
            frameCanvas.restoreToCount(save);
        }
        if (mode == VizTemplate.MirrorMode.VERTICAL || mode == VizTemplate.MirrorMode.QUAD) {
            scratchCanvas.drawBitmap(frameBuffer, 0, 0, effectPaint);
            int save = frameCanvas.save();
            frameCanvas.clipRect(0, height * 0.5f, width, height);
            frameCanvas.scale(1f, -1f, width * 0.5f, height * 0.5f);
            frameCanvas.drawBitmap(scratchBuffer, 0, 0, effectPaint);
            frameCanvas.restoreToCount(save);
        }
    }

    private void recycleBitmaps() {
        for (Bitmap bmp : bitmaps.values()) recycleBuffer(bmp);
        bitmaps.clear();
        for (Bitmap frame : movieFrames.values()) recycleBuffer(frame);
        movieFrames.clear();
        movies.clear();
        fonts.clear();
    }

    private static void recycleBuffer(Bitmap bmp) {
        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
    }

    private static Movie decodeAnimatedGif(File file) {
        if (!file.isFile()) return null;
        byte[] header = new byte[6];
        try (FileInputStream in = new FileInputStream(file)) {
            if (in.read(header) < 6 || !VizTemplate.isGifSignature(header)) return null;
        } catch (IOException ignored) {
            return null;
        }
        Movie movie = Movie.decodeFile(file.getAbsolutePath());
        if (movie == null || movie.width() <= 0 || movie.height() <= 0 || movie.duration() <= 0) {
            return null;
        }
        return movie;
    }

    private Bitmap resolveMovieFrame(String imageFile) {
        Movie movie = movies.get(imageFile);
        if (movie == null) return null;
        int w = Math.min(MAX_IMAGE_DIM, movie.width());
        int h = Math.min(MAX_IMAGE_DIM, movie.height());
        Bitmap frame = movieFrames.get(imageFile);
        if (frame == null || frame.isRecycled() || frame.getWidth() != w || frame.getHeight() != h) {
            recycleBuffer(frame);
            frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            movieFrames.put(imageFile, frame);
        }
        int dur = Math.max(1, movie.duration());
        movie.setTime((int) (lastDrawTimeMs % dur));
        Canvas c = new Canvas(frame);
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        movie.draw(c, 0, 0);
        return frame;
    }

    private Typeface resolveTypeface(File dir, String fontRef) {
        if (fontRef == null || fontRef.isEmpty()) return defaultTypeface;
        if (fontRef.startsWith("local:") && dir != null) {
            String safe = VizTemplate.sanitizeEntryName(fontRef.substring("local:".length()));
            File fontFile = new File(dir, safe);
            if (fontFile.isFile()) {
                try {
                    return Typeface.createFromFile(fontFile);
                } catch (RuntimeException ignored) {
                    return defaultTypeface;
                }
            }
        }
        String lower = fontRef.toLowerCase(Locale.ROOT);
        if (lower.contains("serif")) return Typeface.create(Typeface.SERIF, Typeface.BOLD);
        if (lower.contains("mono")) return Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        if (lower.contains("condensed")) return Typeface.create("sans-serif-condensed", Typeface.BOLD);
        return defaultTypeface;
    }

    private static Bitmap decodeBounded(File file) {
        if (!file.isFile()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int max = Math.max(bounds.outWidth, bounds.outHeight);
        while (max / sample > MAX_IMAGE_DIM) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }

    private static float computeBass(float[] values, int response) {
        if (values == null || values.length == 0) return 0f;
        int count = Math.min(8, values.length);
        float sum = 0f;
        for (int i = 0; i < count; i++) sum += Math.abs(values[i]);
        return Math.min(1f, (sum / count) * response / 100f);
    }

    static float sampleBand(float[] values, float freqStart, float freqEnd, int barIndex, int barCount) {
        if (values == null || values.length == 0 || barCount <= 0) return 0f;
        float t = barCount == 1 ? 0f : (float) barIndex / (barCount - 1);
        float norm = freqStart + (freqEnd - freqStart) * t;
        float idx = Math.max(0f, Math.min(values.length - 1, norm * (values.length - 1)));
        int lo = (int) Math.floor(idx);
        int hi = Math.min(values.length - 1, lo + 1);
        float frac = idx - lo;
        return Math.abs(values[lo]) * (1f - frac) + Math.abs(values[hi]) * frac;
    }

    private void applyBlend(VizTemplate.Blend blend) {
        if (blend == VizTemplate.Blend.ADD) paint.setXfermode(addMode);
        else if (blend == VizTemplate.Blend.SCREEN) paint.setXfermode(screenMode);
        else paint.setXfermode(null);
    }

    private float shakeOffsetX(int width, float beatShake, float bass) {
        if (beatShake <= 0.001f) return 0f;
        return (float) Math.sin(phase * 19.3f) * width * 0.018f * beatShake * bass;
    }

    private float shakeOffsetY(int height, float beatShake, float bass) {
        if (beatShake <= 0.001f) return 0f;
        return (float) Math.cos(phase * 23.7f) * height * 0.018f * beatShake * bass;
    }

    private void drawImage(Canvas canvas, int width, int height, VizTemplate.Element el,
            float bass, VideoLayers layers) {
        Bitmap bmp = null;
        if (el.imageFile != null) {
            bmp = movies.containsKey(el.imageFile) ? resolveMovieFrame(el.imageFile) : bitmaps.get(el.imageFile);
        }
        if (bmp == null && el.useCover) {
            bmp = (layers != null && layers.cover != null) ? layers.cover : trackCover;
        }
        if (bmp == null || bmp.isRecycled()) return;

        float beat = 1f + bass * el.beatScale * 0.22f;
        float cx = width * el.posX + shakeOffsetX(width, el.beatShake, bass);
        float cy = height * el.posY + shakeOffsetY(height, el.beatShake, bass);

        float drawW;
        float drawH;
        float imgAspect = (float) bmp.getWidth() / Math.max(1, bmp.getHeight());
        float canvasAspect = (float) width / Math.max(1, height);
        if (el.scaleX >= 0.95f && el.scaleY >= 0.95f && !el.circleMask) {
            if (imgAspect > canvasAspect) {
                drawH = height * el.scaleY * beat;
                drawW = drawH * imgAspect;
            } else {
                drawW = width * el.scaleX * beat;
                drawH = drawW / imgAspect;
            }
        } else {
            float ref = Math.min(width, height);
            drawW = ref * el.scaleX * beat;
            drawH = ref * el.scaleY * beat;
            if (Math.abs(el.scaleX - el.scaleY) < 0.01f && !el.circleMask) {
                if (imgAspect >= 1f) drawH = drawW / imgAspect;
                else drawW = drawH * imgAspect;
            }
        }

        int save = canvas.save();
        canvas.translate(cx, cy);
        float rot = el.rotationDeg + phase * el.spinSpeed * 28f;
        if (Math.abs(rot) > 0.01f) canvas.rotate(rot);
        if (el.circleMask) {
            clipPath.reset();
            clipPath.addCircle(0f, 0f, Math.min(drawW, drawH) * 0.5f, Path.Direction.CW);
            canvas.clipPath(clipPath);
        }
        rect.set(-drawW * 0.5f, -drawH * 0.5f, drawW * 0.5f, drawH * 0.5f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setColorFilter(null);
        paint.setAlpha(Color.alpha(el.colorFrom));
        applyBlend(el.blend);
        canvas.drawBitmap(bmp, null, rect, paint);
        paint.setXfermode(null);
        canvas.restoreToCount(save);
    }

    private void drawBars(Canvas canvas, int width, int height, VizTemplate.Element el,
            float[] values, int response, float bass) {
        if (values == null || values.length == 0) return;
        drawBarsSegment(canvas, width, height, el, el.segment, el.colorFrom, el.colorTo, 1f, values, response, bass);
        if (el.segment2 != VizTemplate.Segment.NONE) {
            drawBarsSegment(canvas, width, height, el, el.segment2, el.color2From, el.color2To, 1.08f, values, response, bass);
        }
    }

    private void drawBarsSegment(Canvas canvas, int width, int height, VizTemplate.Element el,
            VizTemplate.Segment seg, int colorFrom, int colorTo, float heightScale,
            float[] values, int response, float bass) {
        if (seg == VizTemplate.Segment.NONE) return;
        int bands = Math.max(12, Math.min(64, el.barCount));
        float beat = 1f + bass * el.beatScale * 0.16f;
        float cx = width * el.posX + shakeOffsetX(width, el.beatShake, bass);
        float cy = height * el.posY + shakeOffsetY(height, el.beatShake, bass);
        float minDim = Math.min(width, height);

        int save = canvas.save();
        canvas.translate(cx, cy);
        float rot = el.rotationDeg + phase * el.spinSpeed * 22f;
        if (Math.abs(rot) > 0.01f) canvas.rotate(rot);
        applyBlend(el.blend);
        paint.setColorFilter(null);

        if (el.shapePath == VizTemplate.ShapePath.HORIZONTAL_LINE) {
            float span = width * Math.min(1f, Math.max(0.25f, el.scaleX)) * beat;
            float left = -span * 0.5f;
            float step = span / bands;
            float barW = Math.max(2f, step * Math.min(0.9f, el.barWidth * 0.8f));
            float maxAmp = height * 0.28f * el.barHeight * heightScale * Math.min(1.5f, Math.max(0.35f, el.scaleY));

            if (seg == VizTemplate.Segment.LINE) {
                path.reset();
                for (int i = 0; i < bands; i++) {
                    float level = Math.min(1f, sampleBand(values, el.freqStart, el.freqEnd, i, bands) * response / 100f);
                    float x = left + i * step + step * 0.5f;
                    float y = -level * maxAmp;
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2.5f, minDim * 0.008f));
                paint.setColor(colorFrom);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < bands; i++) {
                    float level = Math.min(1f, sampleBand(values, el.freqStart, el.freqEnd, i, bands) * response / 100f);
                    float amp = Math.max(3f, level * maxAmp);
                    float x = left + i * step;
                    paint.setColor(lerpColor(colorFrom, colorTo, level));
                    if (seg == VizTemplate.Segment.SHARP_BARS) {
                        path.reset();
                        path.moveTo(x, 0);
                        path.lineTo(x + barW * 0.5f, -amp);
                        path.lineTo(x + barW, 0);
                        path.close();
                        canvas.drawPath(path, paint);
                    } else {
                        float corner = seg == VizTemplate.Segment.ROUND_BARS ? barW * 0.5f : 2f;
                        canvas.drawRoundRect(x, -amp, x + barW, 0, corner, corner, paint);
                    }
                    if (el.mirror) {
                        paint.setAlpha(Math.round(Color.alpha(paint.getColor()) * 0.65f));
                        canvas.drawRoundRect(x, 2f, x + barW, 2f + amp * 0.7f, 2f, 2f, paint);
                    }
                }
            }
        } else {
            float radius = minDim * 0.24f * el.radius * Math.min(1.6f, Math.max(0.35f, el.scaleX)) * beat;
            float maxAmp = minDim * 0.19f * el.barHeight * heightScale;
            int total = bands * 2;

            if (seg == VizTemplate.Segment.LINE) {
                path.reset();
                for (int i = 0; i < total; i++) {
                    int idx = i < bands ? i : total - i - 1;
                    double angle = 2.0 * Math.PI * i / total - Math.PI / 2.0;
                    float rBase = el.shapePath == VizTemplate.ShapePath.POLYGON
                            ? polygonRadius(radius, el.sides, angle) : radius;
                    float level = Math.min(1f, sampleBand(values, el.freqStart, el.freqEnd, idx, bands) * response / 100f);
                    float r = rBase + minDim * 0.014f + level * maxAmp;
                    float px = (float) Math.cos(angle) * r;
                    float py = (float) Math.sin(angle) * r;
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                path.close();
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, minDim * 0.007f));
                paint.setColor(colorFrom);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
            } else if (seg == VizTemplate.Segment.SHARP_BARS) {
                paint.setStyle(Paint.Style.FILL);
                float halfBase = Math.max(2f, minDim * 0.006f * el.barWidth);
                for (int i = 0; i < total; i++) {
                    int idx = i < bands ? i : total - i - 1;
                    double angle = 2.0 * Math.PI * i / total - Math.PI / 2.0;
                    float rBase = el.shapePath == VizTemplate.ShapePath.POLYGON
                            ? polygonRadius(radius, el.sides, angle) : radius;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    float px = -sin * halfBase;
                    float py = cos * halfBase;
                    float level = Math.min(1f, sampleBand(values, el.freqStart, el.freqEnd, idx, bands) * response / 100f);
                    float amp = minDim * 0.016f + level * maxAmp;
                    paint.setColor(lerpColor(colorFrom, colorTo, level));
                    path.reset();
                    path.moveTo(cos * rBase - px, sin * rBase - py);
                    path.lineTo(cos * (rBase + amp), sin * (rBase + amp));
                    path.lineTo(cos * rBase + px, sin * rBase + py);
                    path.close();
                    canvas.drawPath(path, paint);
                }
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, minDim * 0.008f * el.barWidth));
                paint.setStrokeCap(seg == VizTemplate.Segment.ROUND_BARS ? Paint.Cap.ROUND : Paint.Cap.BUTT);
                for (int i = 0; i < total; i++) {
                    int idx = i < bands ? i : total - i - 1;
                    double angle = 2.0 * Math.PI * i / total - Math.PI / 2.0;
                    float rBase = el.shapePath == VizTemplate.ShapePath.POLYGON
                            ? polygonRadius(radius, el.sides, angle) : radius;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    float level = Math.min(1f, sampleBand(values, el.freqStart, el.freqEnd, idx, bands) * response / 100f);
                    float amp = minDim * 0.014f + level * maxAmp;
                    paint.setColor(lerpColor(colorFrom, colorTo, level));
                    canvas.drawLine(cos * rBase, sin * rBase, cos * (rBase + amp), sin * (rBase + amp), paint);
                    if (el.mirror) {
                        float inner = Math.max(rBase * 0.35f, rBase - amp * 0.55f);
                        paint.setAlpha(Math.round(Color.alpha(paint.getColor()) * 0.65f));
                        canvas.drawLine(cos * inner, sin * inner, cos * rBase, sin * rBase, paint);
                    }
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        paint.setXfermode(null);
        canvas.restoreToCount(save);
    }

    private static float polygonRadius(float radius, int sides, double angle) {
        double sector = 2.0 * Math.PI / sides;
        double offset = ((angle % sector) + sector) % sector - sector * 0.5;
        return (float) (radius * Math.cos(sector * 0.5) / Math.max(0.35, Math.cos(offset)));
    }

    private void drawParticles(Canvas canvas, int width, int height, VizTemplate.Element el, float bass) {
        float minDim = Math.min(width, height);
        float dir = el.gravityY < 0f ? -1f : 1f;
        float speedFactor = (Math.abs(el.speed) / 80f + 0.35f) * (el.beatSpeed ? (1f + bass * 0.9f) : 1f);
        Bitmap sprite = el.imageFile != null ? bitmaps.get(el.imageFile) : null;
        paint.setStyle(Paint.Style.FILL);
        applyBlend(el.blend);

        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float seed1 = hash(i * 17 + 3);
            float seed2 = hash(i * 31 + 11);
            float seed3 = hash(i * 53 + 7);
            float life = (phase * 0.32f * speedFactor * (0.6f + seed2 * 0.8f) + seed1) % 1f;
            float wobble = (float) Math.sin(phase * Math.max(1f, Math.abs(el.sineFreq) * 0.4f) + i)
                    * minDim * 0.018f * Math.min(3f, Math.abs(el.sineMag));
            float x;
            float y;
            if (el.spawnArea == VizTemplate.SpawnArea.CIRCLE || el.spawnArea == VizTemplate.SpawnArea.POINT) {
                double angle = seed3 * Math.PI * 2.0;
                float startR = el.spawnArea == VizTemplate.SpawnArea.CIRCLE ? minDim * 0.16f : 0f;
                float dist = startR + life * minDim * 0.52f;
                x = width * el.posX + (float) Math.cos(angle) * dist + wobble;
                y = height * el.posY + (float) Math.sin(angle) * dist;
            } else if (el.spawnArea == VizTemplate.SpawnArea.RECTANGLE) {
                x = width * seed3 + wobble;
                y = height * hash(i * 71 + 19) + (life - 0.5f) * height * 0.25f * dir;
            } else {
                x = width * seed3 + wobble;
                y = dir > 0f ? height * life : height * (1f - life);
            }

            float sizePx = Math.max(1.5f, (el.startSize + (el.endSize - el.startSize) * life)
                    * (minDim / 720f) * (1f + bass * 0.35f));
            int color = lerpColor(el.colorFrom, el.colorTo, life);
            int alpha = Math.max(0, Math.min(255,
                    Math.round(Color.alpha(color) * (float) Math.sin(life * Math.PI))));

            if (sprite != null && !sprite.isRecycled()) {
                float r = sizePx * 2.2f;
                paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                paint.setAlpha(alpha);
                rect.set(x - r, y - r, x + r, y + r);
                canvas.drawBitmap(sprite, null, rect, paint);
            } else {
                paint.setColorFilter(null);
                paint.setColor(color);
                paint.setAlpha(alpha);
                canvas.drawCircle(x, y, sizePx, paint);
            }
        }
        paint.setColorFilter(null);
        paint.setXfermode(null);
    }

    private void drawText(Canvas canvas, int width, int height, VizTemplate.Element el,
            float bass, VideoLayers layers, long positionMs, long durationMs) {
        String title = (layers != null && !layers.title.isEmpty())
                ? layers.title : (!trackTitle.isEmpty() ? trackTitle : "Resonansi");
        String artist = trackArtist;
        String combined = artist.isEmpty() ? title : artist + " — " + title;
        String current = VizTemplate.formatTimestamp(positionMs);
        String total = durationMs > 0 ? VizTemplate.formatTimestamp(durationMs) : "--:--";
        String remaining = durationMs > 0
                ? VizTemplate.formatTimestamp(Math.max(0L, durationMs - positionMs)) : "--:--";

        String content = el.text
                .replace("{Title}", title)
                .replace("{MarkedArtistAndTitle}", combined)
                .replace("{Artist}", artist)
                .replace("{TimeCurrent}", current)
                .replace("{TimeLength}", total)
                .replace("{TimeRemaining}", remaining)
                .trim();
        if (content.isEmpty()) return;

        float minDim = Math.min(width, height);
        float sizePx = el.fontSize * (minDim / 720f) * (1f + bass * el.beatScale * 0.12f);
        Typeface tf = !el.fontRef.isEmpty() ? fonts.get(el.fontRef) : null;
        textPaint.setTypeface(tf != null ? tf : defaultTypeface);
        textPaint.setTextSize(Math.max(12f, sizePx));
        textPaint.setColor(el.colorFrom);
        textPaint.setShadowLayer(sizePx * 0.1f, 0, sizePx * 0.04f, Color.argb(180, 0, 0, 0));

        int save = canvas.save();
        canvas.translate(
                width * el.posX + shakeOffsetX(width, el.beatShake, bass),
                height * el.posY + shakeOffsetY(height, el.beatShake, bass));
        if (Math.abs(el.rotationDeg) > 0.01f) canvas.rotate(el.rotationDeg);
        canvas.drawText(content, 0, sizePx * 0.35f, textPaint);
        canvas.restoreToCount(save);
    }

    private static float hash(int n) {
        int x = (n << 13) ^ n;
        return 1f - ((x * (x * x * 15731 + 789221) + 1376312589) & 0x7fffffff) / 1073741824f * 0.5f;
    }

    private static int lerpColor(int a, int b, float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        int aa = Color.alpha(a) + Math.round((Color.alpha(b) - Color.alpha(a)) * clamped);
        int rr = Color.red(a) + Math.round((Color.red(b) - Color.red(a)) * clamped);
        int gg = Color.green(a) + Math.round((Color.green(b) - Color.green(a)) * clamped);
        int bb = Color.blue(a) + Math.round((Color.blue(b) - Color.blue(a)) * clamped);
        return Color.argb(aa, rr, gg, bb);
    }
}
