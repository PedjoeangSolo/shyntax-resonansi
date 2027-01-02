package id.resonansi.player;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Imports, parses, edits, and stores Avee Player .viz templates (ZIP archive or plain JSON). */
final class VizTemplate {
    private static final int MAX_VIZ_BYTES = 48 * 1024 * 1024;
    private static final int MAX_ENTRIES = 500;
    private static final int MAX_SCENE_BYTES = 4 * 1024 * 1024;
    private static final String DIR_NAME = "viz-templates";
    private static final String SCENE_FILE = "scene.json";

    enum Type { IMAGE, BARS, PARTICLES, TEXT, BLUR, MOTION_BLUR, RGB_SPLIT, MIRROR }
    enum Blend { ALPHA, ADD, SCREEN }
    enum ShapePath { CIRCLE, HORIZONTAL_LINE, POLYGON }
    enum Segment { NONE, BARS, ROUND_BARS, SHARP_BARS, LINE }
    enum SpawnArea { HORIZONTAL_LINE, CIRCLE, POINT, RECTANGLE }
    enum MirrorMode { HORIZONTAL, VERTICAL, QUAD }
    enum StarterScene {
        CLASSIC("Kustom Dasar"),
        INFERNO_NEON("Inferno Neon"),
        RETRO_PULSE("Retro Pulse");

        final String label;
        StarterScene(String label) { this.label = label; }
    }

    static final String[] FONT_STYLES = {"Sans", "Serif", "Mono", "Condensed"};

    static final class Element {
        final Type type;
        final String label;
        final boolean visible;
        final float posX;
        final float posY;
        final float scaleX;
        final float scaleY;
        final float rotationDeg;
        final int colorFrom;
        final int colorTo;
        final Blend blend;
        final float beatScale;
        final float beatShake;
        final float spinSpeed;
        final String imageFile;
        final boolean useCover;
        final boolean circleMask;
        final ShapePath shapePath;
        final Segment segment;
        final Segment segment2;
        final int color2From;
        final int color2To;
        final float radius;
        final float barWidth;
        final float barHeight;
        final boolean mirror;
        final int sides;
        final float freqStart;
        final float freqEnd;
        final int barCount;
        final SpawnArea spawnArea;
        final float speed;
        final float gravityY;
        final float startSize;
        final float endSize;
        final float sineFreq;
        final float sineMag;
        final boolean beatSpeed;
        final float effectStrength;
        final MirrorMode mirrorMode;
        final String text;
        final float fontSize;
        final String fontRef;
        final JSONObject rawJson;

        Element(Type type, String label, boolean visible, float posX, float posY, float scaleX, float scaleY,
                float rotationDeg, int colorFrom, int colorTo, Blend blend, float beatScale, float beatShake,
                float spinSpeed, String imageFile, boolean useCover, boolean circleMask, ShapePath shapePath,
                Segment segment, Segment segment2, int color2From, int color2To, float radius, float barWidth,
                float barHeight, boolean mirror, int sides, float freqStart, float freqEnd, int barCount,
                SpawnArea spawnArea, float speed, float gravityY, float startSize, float endSize,
                float sineFreq, float sineMag, boolean beatSpeed, float effectStrength, MirrorMode mirrorMode,
                String text, float fontSize, String fontRef, JSONObject rawJson) {
            this.type = type;
            this.label = label;
            this.visible = visible;
            this.posX = posX;
            this.posY = posY;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
            this.rotationDeg = rotationDeg;
            this.colorFrom = colorFrom;
            this.colorTo = colorTo;
            this.blend = blend;
            this.beatScale = beatScale;
            this.beatShake = beatShake;
            this.spinSpeed = spinSpeed;
            this.imageFile = imageFile;
            this.useCover = useCover;
            this.circleMask = circleMask;
            this.shapePath = shapePath;
            this.segment = segment;
            this.segment2 = segment2;
            this.color2From = color2From;
            this.color2To = color2To;
            this.radius = radius;
            this.barWidth = barWidth;
            this.barHeight = barHeight;
            this.mirror = mirror;
            this.sides = sides;
            this.freqStart = freqStart;
            this.freqEnd = freqEnd;
            this.barCount = barCount;
            this.spawnArea = spawnArea;
            this.speed = speed;
            this.gravityY = gravityY;
            this.startSize = startSize;
            this.endSize = endSize;
            this.sineFreq = sineFreq;
            this.sineMag = sineMag;
            this.beatSpeed = beatSpeed;
            this.effectStrength = effectStrength;
            this.mirrorMode = mirrorMode;
            this.text = text;
            this.fontSize = fontSize;
            this.fontRef = fontRef == null ? "" : fontRef;
            this.rawJson = rawJson;
        }
    }

    final String id;
    final File directory;
    final List<Element> elements;

    private VizTemplate(String id, File directory, List<Element> elements) {
        this.id = id;
        this.directory = directory;
        this.elements = elements;
    }

    static boolean isGifSignature(byte[] bytes) {
        return bytes != null && bytes.length >= 6
                && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F'
                && bytes[3] == '8' && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a';
    }

    static boolean isZipSignature(byte[] bytes) {
        return bytes != null && bytes.length >= 4
                && bytes[0] == 0x50 && bytes[1] == 0x4b
                && (bytes[2] == 0x03 || bytes[2] == 0x05 || bytes[2] == 0x07)
                && (bytes[3] == 0x04 || bytes[3] == 0x06 || bytes[3] == 0x08);
    }

    static boolean looksLikeAveeSceneJson(String json) {
        if (json == null) return false;
        String trimmed = json.trim();
        if (!trimmed.startsWith("{")) return false;
        return trimmed.contains("\"compositions\"") || trimmed.contains("\"objType\"");
    }

    static VisualizerPreset importFromBytes(Context context, Uri sourceUri, byte[] data) throws IOException {
        if (data == null || data.length == 0) throw new IOException("Empty template file");
        String id = UUID.randomUUID().toString();
        File root = new File(context.getFilesDir(), DIR_NAME);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create template directory");
        File dir = new File(root, id);
        if (!dir.mkdirs()) throw new IOException("Cannot create template folder");

        try {
            String sceneJson;
            if (isZipSignature(data)) {
                sceneJson = extractZip(data, dir);
            } else {
                sceneJson = new String(data, StandardCharsets.UTF_8);
                if (!looksLikeAveeSceneJson(sceneJson)) {
                    throw new IOException("Not a supported Avee .viz template");
                }
                writeBytes(new File(dir, SCENE_FILE), data);
            }
            VizTemplate parsed = parse(id, dir, sceneJson, true);
            if (parsed.elements.isEmpty()) {
                throw new IOException("Avee .viz template contains no supported elements");
            }
            String name = cleanDisplayName(queryFileName(context, sourceUri));
            return new VisualizerPreset(name, VisualizerPreset.SPECTRUM, 0, 1, 100, id);
        } catch (IOException | JSONException | RuntimeException error) {
            deleteRecursive(dir);
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("Invalid Avee .viz template", error);
        }
    }

    static VizTemplate load(Context context, String templateId) {
        return load(context, templateId, false);
    }

    static VizTemplate loadForEditor(Context context, String templateId) {
        return load(context, templateId, true);
    }

    private static VizTemplate load(Context context, String templateId, boolean includeHidden) {
        if (templateId == null || templateId.isEmpty()) return null;
        File dir = new File(new File(context.getFilesDir(), DIR_NAME), templateId);
        File sceneFile = new File(dir, SCENE_FILE);
        if (!sceneFile.isFile()) return null;
        try {
            byte[] bytes = readAllBytes(sceneFile, MAX_SCENE_BYTES);
            return parse(templateId, dir, new String(bytes, StandardCharsets.UTF_8), includeHidden);
        } catch (IOException | JSONException | RuntimeException ignored) {
            return null;
        }
    }

    static VisualizerPreset createNewScene(Context context, String name) throws IOException {
        return createNewScene(context, name, StarterScene.CLASSIC);
    }

    static VisualizerPreset createNewScene(Context context, String name, StarterScene starter) throws IOException {
        String id = UUID.randomUUID().toString();
        File root = new File(context.getFilesDir(), DIR_NAME);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create template directory");
        File dir = new File(root, id);
        if (!dir.mkdirs()) throw new IOException("Cannot create template folder");
        List<JSONObject> initial = buildStarterElements(starter == null ? StarterScene.CLASSIC : starter);
        saveEditedElements(context, id, initial);
        String display = cleanDisplayName(name);
        return new VisualizerPreset(display, VisualizerPreset.SPECTRUM, 0, 1, 100, id);
    }

    private static List<JSONObject> buildStarterElements(StarterScene starter) {
        List<JSONObject> list = new ArrayList<>();
        try {
            if (starter == StarterScene.INFERNO_NEON) {
                JSONObject cover = createDefaultElementJson(Type.IMAGE);
                cover.put("_name", "Sampul Inferno");
                cover.put("measurePos", new JSONObject()
                        .put("measureWhat", new JSONObject().put("v", "Beat"))
                        .put("A", new JSONObject().put("v", 0.45)));
                list.add(cover);

                JSONObject bars = createDefaultElementJson(Type.BARS);
                bars.put("_name", "Spektrum Api (Sharp)");
                bars.put("Segment1", new JSONObject().put("v", "SharpBars")
                        .put("colorFrom", new JSONObject().put("v", 0xffff4500))
                        .put("colorTo", new JSONObject().put("v", 0xffffd166))
                        .put("barWidth", new JSONObject().put("v", 0.85))
                        .put("barHeightMultiplier", new JSONObject().put("v", 1.25)));
                bars.put("Segment2", new JSONObject().put("v", "Line")
                        .put("colorFrom", new JSONObject().put("v", 0xffffe599)));
                bars.put("blendMode", new JSONObject().put("v", "Add"));
                list.add(bars);

                JSONObject embers = createDefaultElementJson(Type.PARTICLES);
                embers.put("_name", "Bara Api");
                embers.put("SpawnArea", new JSONObject().put("v", "Circle"));
                embers.put("Speed", new JSONObject().put("v", 85.0));
                list.add(embers);

                list.add(createDefaultElementJson(Type.RGB_SPLIT));
                list.add(createDefaultElementJson(Type.TEXT));
            } else if (starter == StarterScene.RETRO_PULSE) {
                JSONObject bars = createDefaultElementJson(Type.BARS);
                bars.put("_name", "Retro Bars");
                bars.put("position", new JSONObject().put("v", "0.5 0.62"));
                bars.put("scale", new JSONObject().put("v", "0.86 0.75"));
                bars.put("ShapePath", new JSONObject().put("v", "HorizontalLine"));
                bars.put("Segment1", new JSONObject().put("v", "RoundBars")
                        .put("colorFrom", new JSONObject().put("v", 0xff75e7fc))
                        .put("colorTo", new JSONObject().put("v", 0xffc8b0ff))
                        .put("barWidth", new JSONObject().put("v", 0.75))
                        .put("barHeightMultiplier", new JSONObject().put("v", 1.15))
                        .put("mirror", new JSONObject().put("v", 1)));
                list.add(bars);

                JSONObject particles = createDefaultElementJson(Type.PARTICLES);
                particles.put("_name", "Bintang Neon");
                particles.put("SpawnArea", new JSONObject().put("v", "Point"));
                particles.put("ColorFrom", new JSONObject().put("v", 0xff75e7fc));
                particles.put("ColorTo", new JSONObject().put("v", 0x33c8b0ff));
                list.add(particles);

                list.add(createDefaultElementJson(Type.MOTION_BLUR));
                list.add(createDefaultElementJson(Type.MIRROR));
                list.add(createDefaultElementJson(Type.TEXT));
            } else {
                list.add(createDefaultElementJson(Type.IMAGE));
                list.add(createDefaultElementJson(Type.BARS));
                list.add(createDefaultElementJson(Type.PARTICLES));
                list.add(createDefaultElementJson(Type.TEXT));
            }
        } catch (JSONException error) {
            throw new IllegalStateException("Failed building starter scene", error);
        }
        return list;
    }

    static String importFontAsset(Context context, String templateId, Uri fontUri) throws IOException {
        if (templateId == null || templateId.isEmpty() || fontUri == null) {
            throw new IOException("Missing template or font");
        }
        File dir = new File(new File(context.getFilesDir(), DIR_NAME), templateId);
        if (!dir.isDirectory()) throw new IOException("Template folder not found");
        try (InputStream input = context.getContentResolver().openInputStream(fontUri)) {
            if (input == null) throw new IOException("Cannot open font");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            int maxFontBytes = 12 * 1024 * 1024;
            while ((read = input.read(buf)) != -1) {
                if (out.size() + read > maxFontBytes) throw new IOException("Font is too large");
                out.write(buf, 0, read);
            }
            if (out.size() == 0) throw new IOException("Font is empty");
            String fontName = "font_" + (Math.abs(UUID.randomUUID().getMostSignificantBits() % 900_000L) + 100_000L) + ".ttf";
            writeBytes(new File(dir, fontName), out.toByteArray());
            return "local:" + fontName;
        }
    }

    static String importImageAsset(Context context, String templateId, Uri imageUri) throws IOException {
        if (templateId == null || templateId.isEmpty() || imageUri == null) {
            throw new IOException("Missing template or image");
        }
        File dir = new File(new File(context.getFilesDir(), DIR_NAME), templateId);
        if (!dir.isDirectory()) throw new IOException("Template folder not found");
        try (InputStream input = context.getContentResolver().openInputStream(imageUri)) {
            if (input == null) throw new IOException("Cannot open image");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            int maxImageBytes = 16 * 1024 * 1024;
            while ((read = input.read(buf)) != -1) {
                if (out.size() + read > maxImageBytes) throw new IOException("Image is too large");
                out.write(buf, 0, read);
            }
            if (out.size() == 0) throw new IOException("Image is empty");
            String assetId = String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits() % 900_000_000L) + 100_000_000L);
            writeBytes(new File(dir, assetId), out.toByteArray());
            return "local:" + assetId;
        }
    }

    static File exportZipArchive(Context context, VisualizerPreset preset, File destinationDir) throws IOException {
        if (preset == null || !preset.hasVizTemplate()) throw new IOException("Not a .viz template");
        File sourceDir = new File(new File(context.getFilesDir(), DIR_NAME), preset.vizTemplate);
        File sceneFile = new File(sourceDir, SCENE_FILE);
        if (!sceneFile.isFile()) throw new IOException("Template scene.json not found");
        if (!destinationDir.isDirectory() && !destinationDir.mkdirs()) {
            throw new IOException("Cannot create export directory");
        }
        String safeBase = preset.name.replaceAll("[^a-zA-Z0-9._-]", "_").replaceAll("_+", "_");
        if (safeBase.isEmpty()) safeBase = "resonansi-template";
        File archive = File.createTempFile(safeBase + "-", ".viz", destinationDir);
        File[] files = sourceDir.listFiles();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(new FileOutputStream(archive))) {
            if (files != null) {
                for (File child : files) {
                    if (!child.isFile()) continue;
                    zip.putNextEntry(new ZipEntry(child.getName()));
                    byte[] content = readAllBytes(child, MAX_VIZ_BYTES);
                    zip.write(content);
                    zip.closeEntry();
                }
            }
        }
        return archive;
    }

    static void saveEditedElements(Context context, String templateId, List<JSONObject> editedElements)
            throws IOException {
        if (templateId == null || templateId.isEmpty()) throw new IOException("Missing template ID");
        File dir = new File(new File(context.getFilesDir(), DIR_NAME), templateId);
        if (!dir.isDirectory()) throw new IOException("Template folder not found");
        try {
            JSONArray array = new JSONArray();
            for (JSONObject obj : editedElements) array.put(obj);
            JSONObject comp = new JSONObject().put("elements", array);
            JSONObject root = new JSONObject().put("compositions", new JSONArray().put(comp));
            writeBytes(new File(dir, SCENE_FILE), root.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (JSONException error) {
            throw new IOException("Unable to serialize scene", error);
        }
    }

    static JSONObject createDefaultElementJson(Type type) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("visible", new JSONObject().put("v", 1));
            switch (type) {
                case BARS:
                    obj.put("_name", "Spektrum Bars");
                    obj.put("objType", "Bars");
                    obj.put("position", new JSONObject().put("v", "0.5 0.5"));
                    obj.put("scale", new JSONObject().put("v", "0.7 0.7"));
                    obj.put("ShapePath", new JSONObject().put("v", "Circle").put("radius", new JSONObject().put("v", 1.0)));
                    obj.put("Segment1", new JSONObject().put("v", "RoundBars")
                            .put("colorFrom", new JSONObject().put("v", 0xffff6a3d))
                            .put("colorTo", new JSONObject().put("v", 0xffffd166))
                            .put("barWidth", new JSONObject().put("v", 0.7))
                            .put("barHeightMultiplier", new JSONObject().put("v", 1.0)));
                    break;
                case PARTICLES:
                    obj.put("_name", "Partikel Bara");
                    obj.put("objType", "Particles");
                    obj.put("SpawnArea", new JSONObject().put("v", "HorizontalLine"));
                    obj.put("Speed", new JSONObject().put("v", 70.0));
                    obj.put("gravity", new JSONObject().put("v", "0.0 -55.0"));
                    obj.put("ColorFrom", new JSONObject().put("v", 0xffffb347));
                    obj.put("ColorTo", new JSONObject().put("v", 0x33ff3300));
                    obj.put("startSize", new JSONObject().put("v", 6.0));
                    obj.put("endSize", new JSONObject().put("v", 1.0));
                    obj.put("blendMode", new JSONObject().put("v", "Add"));
                    obj.put("MeasureOverallSpeed", new JSONObject()
                            .put("measureWhat", new JSONObject().put("v", "Beat"))
                            .put("A", new JSONObject().put("v", 1.4)));
                    break;
                case TEXT:
                    obj.put("_name", "Judul & Waktu");
                    obj.put("objType", "Text");
                    obj.put("text", new JSONObject().put("v", "{Title} · {TimeCurrent}"));
                    obj.put("position", new JSONObject().put("v", "0.5 0.88"));
                    obj.put("fontSize", new JSONObject().put("v", 30.0));
                    obj.put("color", new JSONObject().put("v", Color.WHITE));
                    break;
                case BLUR:
                    obj.put("_name", "Blur Effect");
                    obj.put("objType", "BlurEffect");
                    obj.put("blurRadius", new JSONObject().put("v", 0.5));
                    break;
                case MOTION_BLUR:
                    obj.put("_name", "Motion Blur");
                    obj.put("objType", "MotionBlurEffect");
                    obj.put("amount", new JSONObject().put("v", 0.55));
                    break;
                case RGB_SPLIT:
                    obj.put("_name", "RGB Split Glitch");
                    obj.put("objType", "RgbSplitEffect");
                    obj.put("amount", new JSONObject().put("v", 0.45));
                    obj.put("measureAmount", new JSONObject()
                            .put("measureWhat", new JSONObject().put("v", "Beat"))
                            .put("A", new JSONObject().put("v", 1.0)));
                    break;
                case MIRROR:
                    obj.put("_name", "Mirror Effect");
                    obj.put("objType", "MirrorEffect");
                    obj.put("mirrorMode", new JSONObject().put("v", "Horizontal"));
                    break;
                default:
                    obj.put("_name", "Sampul Putar");
                    obj.put("objType", "Image");
                    obj.put("customImage", new JSONObject().put("v", "internalres:albumart"));
                    obj.put("position", new JSONObject().put("v", "0.5 0.5"));
                    obj.put("scale", new JSONObject().put("v", "0.42 0.42"));
                    obj.put("maskShape", new JSONObject().put("v", "Circle"));
                    obj.put("measureScale", new JSONObject()
                            .put("measureWhat", new JSONObject().put("v", "Beat"))
                            .put("A", new JSONObject().put("v", 0.35)));
                    obj.put("measureRot", new JSONObject()
                            .put("measureWhat", new JSONObject().put("v", "TotalTime"))
                            .put("A", new JSONObject().put("v", 1.0)));
                    break;
            }
            return obj;
        } catch (JSONException error) {
            throw new IllegalStateException("Failed creating default element", error);
        }
    }

    static void delete(Context context, String templateId) {
        if (templateId == null || templateId.isEmpty()) return;
        File dir = new File(new File(context.getFilesDir(), DIR_NAME), templateId);
        deleteRecursive(dir);
    }

    private static String extractZip(byte[] zipBytes, File dir) throws IOException {
        String sceneJson = null;
        long totalBytes = 0;
        int entryCount = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (++entryCount > MAX_ENTRIES) throw new IOException("Too many files in .viz archive");
                String safeName = sanitizeEntryName(entry.getName());
                if (safeName.isEmpty()) continue;

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > MAX_VIZ_BYTES) throw new IOException(".viz archive is too large");
                    out.write(buffer, 0, read);
                }
                byte[] content = out.toByteArray();
                String lower = safeName.toLowerCase(Locale.ROOT);
                if (SCENE_FILE.equals(lower) || (sceneJson == null && lower.endsWith(".json"))) {
                    if (content.length > MAX_SCENE_BYTES) throw new IOException("scene.json is too large");
                    sceneJson = new String(content, StandardCharsets.UTF_8);
                    writeBytes(new File(dir, SCENE_FILE), content);
                } else {
                    writeBytes(new File(dir, safeName), content);
                }
                zip.closeEntry();
            }
        }
        if (sceneJson == null) throw new IOException("Missing scene.json in .viz archive");
        return sceneJson;
    }

    static VizTemplate parse(String id, File dir, String sceneJson, boolean includeHidden) throws JSONException {
        JSONObject root = new JSONObject(sceneJson);
        List<Element> elements = new ArrayList<>();
        JSONArray compositions = root.optJSONArray("compositions");
        if (compositions != null && compositions.length() > 0) {
            int mainIndex = compositions.length() - 1;
            if (hasRenderableElements(compositions.optJSONObject(0))) {
                mainIndex = 0;
            } else {
                for (int i = compositions.length() - 1; i >= 0; i--) {
                    if (hasRenderableElements(compositions.optJSONObject(i))) {
                        mainIndex = i;
                        break;
                    }
                }
            }
            collectComposition(compositions, mainIndex, dir, elements, new HashSet<>(), 0, includeHidden);
        } else {
            JSONArray direct = root.optJSONArray("elements");
            if (direct != null) {
                collectElements(null, direct, dir, elements, new HashSet<>(), 0, includeHidden);
            }
        }
        return new VizTemplate(id, dir, elements);
    }

    private static boolean hasRenderableElements(JSONObject comp) {
        if (comp == null) return false;
        JSONArray arr = comp.optJSONArray("elements");
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject el = arr.optJSONObject(i);
            if (el == null) continue;
            if (isSupportedObjType(el.optString("objType", ""))) return true;
        }
        return false;
    }

    private static boolean isSupportedObjType(String type) {
        return "Image".equals(type) || "Bars".equals(type) || "Particles".equals(type)
                || "Text".equals(type) || "BlurEffect".equals(type) || "MotionBlurEffect".equals(type)
                || "RgbSplitEffect".equals(type) || "MirrorEffect".equals(type);
    }

    private static void collectComposition(JSONArray compositions, int index, File dir,
            List<Element> out, Set<Integer> visiting, int depth, boolean includeHidden) {
        if (compositions == null || index < 0 || index >= compositions.length() || depth > 4) return;
        if (!visiting.add(index)) return;
        JSONObject comp = compositions.optJSONObject(index);
        if (comp != null) {
            JSONArray arr = comp.optJSONArray("elements");
            if (arr != null) collectElements(compositions, arr, dir, out, visiting, depth, includeHidden);
        }
        visiting.remove(index);
    }

    private static void collectElements(JSONArray compositions, JSONArray arr, File dir,
            List<Element> out, Set<Integer> visiting, int depth, boolean includeHidden) {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject el = arr.optJSONObject(i);
            if (el == null) continue;
            boolean visible = optBool(el, "visible", true);
            if (!visible && !includeHidden) continue;
            String objType = el.optString("objType", "");
            if ("Image".equals(objType)) {
                String imgRef = optStringVal(el, "customImage", "");
                if (imgRef.startsWith("composition:")) {
                    int refIdx = parseIntSafe(imgRef.substring("composition:".length()), -1);
                    if (refIdx >= 0) {
                        collectComposition(compositions, refIdx, dir, out, visiting, depth + 1, includeHidden);
                        continue;
                    }
                }
                Element parsed = parseImage(el, dir, imgRef, visible);
                if (parsed != null) out.add(parsed);
            } else if ("Bars".equals(objType)) {
                out.add(parseBars(el, visible));
            } else if ("Particles".equals(objType)) {
                out.add(parseParticles(el, dir, visible));
            } else if ("Text".equals(objType)) {
                Element parsed = parseText(el, visible);
                if (parsed != null) out.add(parsed);
            } else if ("BlurEffect".equals(objType)) {
                out.add(parseEffect(el, Type.BLUR, "Blur Effect", visible));
            } else if ("MotionBlurEffect".equals(objType)) {
                out.add(parseEffect(el, Type.MOTION_BLUR, "Motion Blur", visible));
            } else if ("RgbSplitEffect".equals(objType)) {
                out.add(parseEffect(el, Type.RGB_SPLIT, "RGB Split", visible));
            } else if ("MirrorEffect".equals(objType)) {
                out.add(parseEffect(el, Type.MIRROR, "Mirror Effect", visible));
            }
        }
    }

    private static Element parseImage(JSONObject el, File dir, String imgRef, boolean visible) {
        float[] pos = readPosition(el);
        float[] scale = readVec2(el, "scale", 1f, 1f);
        float rot = readFloat(el, "rotation", 0f);
        int color = readColor(el, "color", Color.WHITE);
        Blend blend = readBlend(el);
        float beatScale = readBeatAmount(el, "measureScale");
        float beatShake = readBeatAmount(el, "measurePos");
        float spinSpeed = readSpinSpeed(el);
        boolean circleMask = hasCircleMask(el);

        String fileName = resolveImageFile(dir, imgRef);
        boolean useCover = fileName == null && (imgRef.isEmpty() || "internalres:albumart".equalsIgnoreCase(imgRef));
        if (fileName == null && !useCover) return null;

        String label = readLabel(el, useCover ? "Sampul / Album Art" : "Gambar (" + fileName + ")");
        return new Element(Type.IMAGE, label, visible, pos[0], pos[1], scale[0], scale[1], rot,
                color, color, blend, beatScale, beatShake, spinSpeed, fileName, useCover, circleMask,
                ShapePath.CIRCLE, Segment.BARS, Segment.NONE, Color.WHITE, Color.WHITE, 1f, 0.7f, 1f,
                false, 6, 0f, 1f, VisualizerRenderer.BAND_COUNT, SpawnArea.HORIZONTAL_LINE, 0f, 0f, 0f, 0f,
                0f, 0f, false, 0f, MirrorMode.HORIZONTAL, "", 0f, "", el);
    }

    private static Element parseBars(JSONObject el, boolean visible) {
        float[] pos = readPosition(el);
        float[] scale = readVec2(el, "scale", 0.6f, 0.6f);
        float rot = readFloat(el, "rotation", 0f);
        Blend blend = readBlend(el);
        float beatScale = readBeatAmount(el, "measureScale");
        float beatShake = readBeatAmount(el, "measurePos");
        float spinSpeed = readSpinSpeed(el);

        ShapePath shapePath = ShapePath.CIRCLE;
        float radius = 1f;
        int sides = 6;
        JSONObject shapeObj = el.optJSONObject("ShapePath");
        if (shapeObj != null) {
            String v = shapeObj.optString("v", "Circle");
            if ("HorizontalLine".equalsIgnoreCase(v)) shapePath = ShapePath.HORIZONTAL_LINE;
            else if ("SidedPolygon".equalsIgnoreCase(v)) shapePath = ShapePath.POLYGON;
            else shapePath = ShapePath.CIRCLE;
            radius = clamp(readFloat(shapeObj, "radius", 1f), 0.25f, 2.5f);
            sides = Math.max(3, Math.min(12, Math.round(readFloat(shapeObj, "sides", 6f))));
        }

        Segment segment = Segment.BARS;
        int colorFrom = 0xffff6a3d;
        int colorTo = 0xffffd166;
        float barWidth = 0.7f;
        float barHeight = 1.0f;
        boolean mirror = false;
        JSONObject segObj = el.optJSONObject("Segment1");
        if (segObj != null) {
            segment = parseSegmentType(segObj.optString("v", "Bars"), Segment.BARS);
            colorFrom = readColor(segObj, "colorFrom", Color.WHITE);
            colorTo = readColor(segObj, "colorTo", colorFrom);
            barWidth = clamp(readFloat(segObj, "barWidth", 0.7f), 0.15f, 2.0f);
            barHeight = clamp(Math.abs(readFloat(segObj, "barHeightMultiplier", 1.0f)), 0.2f, 2.5f);
            mirror = optBool(segObj, "mirror", false);
        }

        Segment segment2 = Segment.NONE;
        int color2From = colorFrom;
        int color2To = colorTo;
        JSONObject seg2Obj = el.optJSONObject("Segment2");
        if (seg2Obj != null) {
            segment2 = parseSegmentType(seg2Obj.optString("v", "None"), Segment.NONE);
            color2From = readColor(seg2Obj, "colorFrom", colorFrom);
            color2To = readColor(seg2Obj, "colorTo", color2From);
        }

        float freqStart = clamp(readFloat(el, "freqStart", 0f), 0f, 0.9f);
        float freqEnd = clamp(readFloat(el, "freqEnd", 1f), freqStart + 0.1f, 1f);
        int barCount = Math.max(12, Math.min(64, Math.round(readFloat(el, "barCount", VisualizerRenderer.BAND_COUNT))));

        String label = readLabel(el, "Bars (" + shapePath.name().toLowerCase(Locale.ROOT) + ")");
        return new Element(Type.BARS, label, visible, pos[0], pos[1], scale[0], scale[1], rot,
                colorFrom, colorTo, blend, beatScale, beatShake, spinSpeed, null, false, false,
                shapePath, segment, segment2, color2From, color2To, radius, barWidth, barHeight,
                mirror, sides, freqStart, freqEnd, barCount, SpawnArea.HORIZONTAL_LINE, 0f, 0f, 0f, 0f,
                0f, 0f, false, 0f, MirrorMode.HORIZONTAL, "", 0f, "", el);
    }

    private static Element parseParticles(JSONObject el, File dir, boolean visible) {
        float[] pos = readPosition(el);
        float[] scale = readVec2(el, "scale", 1f, 1f);
        Blend blend = readBlend(el);
        int colorFrom = readColor(el, "ColorFrom", 0xffff9e44);
        int colorTo = readColor(el, "ColorTo", 0x44ff3d00);
        float speed = readFloat(el, "Speed", 50f);
        float[] gravity = readVec2(el, "gravity", 0f, 40f);
        float startSize = clamp(readFloat(el, "startSize", 5f), 1.5f, 28f);
        float endSize = clamp(readFloat(el, "endSize", 1f), 0.5f, 24f);
        float sineFreq = readFloat(el, "sideSineWaveFreq", 4f);
        float sineMag = readFloat(el, "sideSineWaveMag", 1.2f);
        boolean beatSpeed = readBeatAmount(el, "MeasureOverallSpeed") > 0f;
        String spriteFile = resolveImageFile(dir, optStringVal(el, "customImage", ""));
        SpawnArea spawnArea = parseSpawnArea(optStringVal(el, "SpawnArea", "HorizontalLine"));

        String label = readLabel(el, "Partikel");
        return new Element(Type.PARTICLES, label, visible, pos[0], pos[1], scale[0], scale[1], 0f,
                colorFrom, colorTo, blend, 0f, 0f, 0f, spriteFile, false, false,
                ShapePath.CIRCLE, Segment.BARS, Segment.NONE, Color.WHITE, Color.WHITE, 1f, 0.7f, 1f,
                false, 6, 0f, 1f, VisualizerRenderer.BAND_COUNT, spawnArea, speed, gravity[1], startSize,
                endSize, sineFreq, sineMag, beatSpeed, 0f, MirrorMode.HORIZONTAL, "", 0f, "", el);
    }

    private static Element parseText(JSONObject el, boolean visible) {
        String text = optStringVal(el, "text", "").trim();
        if (text.isEmpty()) return null;
        float[] pos = readPosition(el);
        int color = readColor(el, "color", Color.WHITE);
        float fontSize = clamp(readFloat(el, "fontSize", 32f), 12f, 140f);
        String fontRef = optStringVal(el, "font", optStringVal(el, "typeFace", ""));
        String label = readLabel(el, "Teks (" + (text.length() > 16 ? text.substring(0, 16) : text) + ")");
        return new Element(Type.TEXT, label, visible, pos[0], pos[1], 1f, 1f, readFloat(el, "rotation", 0f),
                color, color, Blend.ALPHA, readBeatAmount(el, "measureScale"), readBeatAmount(el, "measurePos"),
                0f, null, false, false, ShapePath.CIRCLE, Segment.BARS, Segment.NONE, Color.WHITE, Color.WHITE,
                1f, 0.7f, 1f, false, 6, 0f, 1f, VisualizerRenderer.BAND_COUNT, SpawnArea.HORIZONTAL_LINE,
                0f, 0f, 0f, 0f, 0f, 0f, false, 0f, MirrorMode.HORIZONTAL, text, fontSize, fontRef, el);
    }

    private static Element parseEffect(JSONObject el, Type type, String fallbackName, boolean visible) {
        float strength = 0.5f;
        float beatAmount = readBeatAmount(el, "measureAmount");
        if (type == Type.BLUR) {
            strength = clamp(readFloat(el, "blurRadius", readFloat(el, "blurMultiplier", 0.5f)), 0.1f, 2.0f);
        } else if (type == Type.MOTION_BLUR) {
            strength = clamp(readFloat(el, "amount", readFloat(el, "blurAmount", 0.55f)), 0.1f, 0.88f);
        } else if (type == Type.RGB_SPLIT) {
            strength = clamp(readFloat(el, "amount", readFloat(el, "splitAmount", 0.45f)), 0.1f, 2.0f);
            if (beatAmount == 0f) beatAmount = 0.8f;
        }
        MirrorMode mirrorMode = MirrorMode.HORIZONTAL;
        if (type == Type.MIRROR) {
            String m = optStringVal(el, "mirrorMode", "Horizontal").toLowerCase(Locale.ROOT);
            if (m.contains("quad") || m.contains("both")) mirrorMode = MirrorMode.QUAD;
            else if (m.contains("vert")) mirrorMode = MirrorMode.VERTICAL;
        }
        String label = readLabel(el, fallbackName);
        return new Element(type, label, visible, 0.5f, 0.5f, 1f, 1f, 0f,
                Color.WHITE, Color.WHITE, Blend.ALPHA, beatAmount, 0f, 0f, null, false, false,
                ShapePath.CIRCLE, Segment.NONE, Segment.NONE, Color.WHITE, Color.WHITE, 1f, 0.7f, 1f,
                false, 6, 0f, 1f, VisualizerRenderer.BAND_COUNT, SpawnArea.HORIZONTAL_LINE, 0f, 0f, 0f, 0f,
                0f, 0f, false, strength, mirrorMode, "", 0f, "", el);
    }

    private static Segment parseSegmentType(String raw, Segment fallback) {
        if ("None".equalsIgnoreCase(raw)) return Segment.NONE;
        if ("Line".equalsIgnoreCase(raw)) return Segment.LINE;
        if ("SharpBars".equalsIgnoreCase(raw)) return Segment.SHARP_BARS;
        if ("RoundBars".equalsIgnoreCase(raw)) return Segment.ROUND_BARS;
        if ("Bars".equalsIgnoreCase(raw)) return Segment.BARS;
        return fallback;
    }

    static SpawnArea parseSpawnArea(String raw) {
        if (raw == null) return SpawnArea.HORIZONTAL_LINE;
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("circle") || lower.contains("ring")) return SpawnArea.CIRCLE;
        if (lower.contains("point") || lower.contains("center")) return SpawnArea.POINT;
        if (lower.contains("rect") || lower.contains("box")) return SpawnArea.RECTANGLE;
        return SpawnArea.HORIZONTAL_LINE;
    }

    private static String resolveImageFile(File dir, String imgRef) {
        if (dir == null || imgRef == null || imgRef.isEmpty()) return null;
        if (imgRef.startsWith("local:")) {
            String candidate = sanitizeEntryName(imgRef.substring("local:".length()));
            if (!candidate.isEmpty() && new File(dir, candidate).isFile()) return candidate;
        } else if (!imgRef.startsWith("internalres:") && !imgRef.startsWith("composition:")) {
            String candidate = sanitizeEntryName(imgRef);
            if (!candidate.isEmpty() && new File(dir, candidate).isFile()) return candidate;
        }
        return null;
    }

    private static boolean hasCircleMask(JSONObject el) {
        String shape = optStringVal(el, "maskShape", "").toLowerCase(Locale.ROOT);
        if (shape.contains("circle")) return true;
        String mask = optStringVal(el, "maskImage", "").toLowerCase(Locale.ROOT);
        return mask.contains("circle") || mask.contains("round");
    }

    private static float readSpinSpeed(JSONObject el) {
        JSONObject obj = el.optJSONObject("measureRot");
        if (obj == null) obj = el.optJSONObject("measureRotation");
        if (obj == null) return 0f;
        String what = optStringVal(obj, "measureWhat", "");
        if ("Nothing".equalsIgnoreCase(what) || what.isEmpty()) return 0f;
        float a = readFloat(obj, "A", 0.5f);
        return clamp(a, -4f, 4f);
    }

    private static String readLabel(JSONObject el, String fallback) {
        String name = el.optString("_name", "").trim();
        return name.isEmpty() ? fallback : name;
    }

    private static float[] readPosition(JSONObject el) {
        if (el.has("position")) return readVec2(el, "position", 0.5f, 0.5f);
        return readVec2(el, "alignmentPosition", 0.5f, 0.5f);
    }

    private static float[] readVec2(JSONObject parent, String key, float defX, float defY) {
        JSONObject obj = parent.optJSONObject(key);
        if (obj == null) return new float[]{defX, defY};
        return parseVec2(obj.optString("v", ""), defX, defY);
    }

    static float[] parseVec2(String raw, float defX, float defY) {
        if (raw == null || raw.trim().isEmpty()) return new float[]{defX, defY};
        String[] parts = raw.trim().split("\\s+");
        if (parts.length < 2) return new float[]{defX, defY};
        try {
            return new float[]{Float.parseFloat(parts[0]), Float.parseFloat(parts[1])};
        } catch (NumberFormatException ignored) {
            return new float[]{defX, defY};
        }
    }

    private static float readFloat(JSONObject parent, String key, float fallback) {
        JSONObject obj = parent.optJSONObject(key);
        if (obj == null) return fallback;
        Object v = obj.opt("v");
        if (v instanceof Number) return ((Number) v).floatValue();
        if (v instanceof String) {
            try {
                return Float.parseFloat(((String) v).trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static boolean optBool(JSONObject parent, String key, boolean fallback) {
        JSONObject obj = parent.optJSONObject(key);
        if (obj == null) return fallback;
        Object v = obj.opt("v");
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        if (v instanceof String) return !"0".equals(v) && !"false".equalsIgnoreCase((String) v);
        return fallback;
    }

    private static String optStringVal(JSONObject parent, String key, String fallback) {
        JSONObject obj = parent.optJSONObject(key);
        if (obj == null) return fallback;
        return obj.optString("v", fallback);
    }

    private static Blend readBlend(JSONObject el) {
        String mode = optStringVal(el, "blendMode", "Alpha").toLowerCase(Locale.ROOT);
        if (mode.contains("add")) return Blend.ADD;
        if (mode.contains("screen")) return Blend.SCREEN;
        return Blend.ALPHA;
    }

    private static float readBeatAmount(JSONObject el, String key) {
        JSONObject obj = el.optJSONObject(key);
        if (obj == null) return 0f;
        String what = optStringVal(obj, "measureWhat", "");
        if ("Nothing".equalsIgnoreCase(what) || what.isEmpty()) return 0f;
        float amount = readFloat(obj, "A", 0f);
        return clamp(Math.abs(amount), 0f, 1.5f);
    }

    private static int readColor(JSONObject parent, String key, int fallback) {
        JSONObject obj = parent.optJSONObject(key);
        if (obj == null) return fallback;
        String type = obj.optString("t", "");
        Object val = obj.opt("v");
        if (val instanceof Number) return ((Number) val).intValue();
        if (val instanceof String) {
            String s = ((String) val).trim();
            if (type.contains("hsla")) return parseHslaColor(s, fallback);
            if (s.startsWith("#")) {
                try {
                    return Color.parseColor(s);
                } catch (IllegalArgumentException ignored) {
                    return fallback;
                }
            }
            try {
                return (int) Long.parseLong(s);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    static int parseHslaColor(String raw, int fallback) {
        if (raw == null) return fallback;
        String[] parts = raw.trim().split("\\s+");
        if (parts.length < 3) return fallback;
        try {
            float h = clamp(Float.parseFloat(parts[0]), 0f, 1f) * 360f;
            float s = clamp(Float.parseFloat(parts[1]), 0f, 1f);
            float l = clamp(Float.parseFloat(parts[2]), 0f, 1f);
            float a = parts.length >= 4 ? clamp(Float.parseFloat(parts[3]), 0f, 1f) : 1f;
            return hslToArgb(h, s, l, a);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static int hslToArgb(float h, float s, float l, float a) {
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c / 2f;
        float r, g, b;
        if (h < 60f) { r = c; g = x; b = 0; }
        else if (h < 120f) { r = x; g = c; b = 0; }
        else if (h < 180f) { r = 0; g = c; b = x; }
        else if (h < 240f) { r = 0; g = x; b = c; }
        else if (h < 300f) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        int ai = Math.round(clamp(a, 0f, 1f) * 255f);
        int ri = Math.round(clamp(r + m, 0f, 1f) * 255f);
        int gi = Math.round(clamp(g + m, 0f, 1f) * 255f);
        int bi = Math.round(clamp(b + m, 0f, 1f) * 255f);
        return (ai << 24) | (ri << 16) | (gi << 8) | bi;
    }

    static String formatTimestamp(long ms) {
        long totalSeconds = Math.max(0L, ms / 1000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    static String sanitizeEntryName(String entryName) {
        if (entryName == null) return "";
        String base = entryName.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.trim();
        if (base.isEmpty() || ".".equals(base) || "..".equals(base)) return "";
        return base.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    static String cleanDisplayName(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) return "Template Avee";
        String name = fileName.trim();
        if (name.toLowerCase(Locale.ROOT).endsWith(".viz")) {
            name = name.substring(0, name.length() - 4);
        } else if (name.toLowerCase(Locale.ROOT).endsWith(".json")) {
            name = name.substring(0, name.length() - 5);
        }
        name = name.replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) return "Template Avee";
        return name.length() > 48 ? name.substring(0, 48).trim() : name;
    }

    private static String queryFileName(Context context, Uri uri) {
        if (uri == null) return null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = context.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
            } catch (RuntimeException ignored) {
                // Fall back to URI path segment.
            }
        }
        return uri.getLastPathSegment();
    }

    private static int parseIntSafe(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void writeBytes(File file, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
    }

    private static byte[] readAllBytes(File file, int maxBytes) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) != -1) {
                if (out.size() + read > maxBytes) throw new IOException("File too large");
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursive(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
