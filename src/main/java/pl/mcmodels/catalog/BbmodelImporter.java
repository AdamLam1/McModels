package pl.mcmodels.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import pl.mcmodels.anim.Molang;
import pl.mcmodels.anim.ModelAnimation;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Importer modeli z Blockbench (.bbmodel) do wewnetrznego formatu ModelSpec.
 * Obslugiwane sa modele z osadzonymi teksturami PNG (formaty Block/Item, Modded Entity, Bedrock entity).
 */
public final class BbmodelImporter {
    public static final int MAX_PARTS = 64;
    public static final int MAX_CUBES = 400;
    public static final int MAX_TEXTURES = 8;
    public static final int MAX_TEXTURE_SIZE = 512;

    private BbmodelImporter() {}

    public static ModelSpec importBbmodel(String json) {
        JsonObject root;
        try {
            JsonElement el = JsonParser.parseString(json);
            if (!el.isJsonObject()) throw new IllegalArgumentException("Plik .bbmodel musi byc obiektem JSON.");
            root = el.getAsJsonObject();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Nieprawidlowy plik .bbmodel (bledny JSON).");
        }

        if (!root.has("elements") || !root.getAsJsonArray("elements").isJsonArray() || root.getAsJsonArray("elements").isEmpty()) {
            throw new IllegalArgumentException("Model nie zawiera zadnych elementow (kostek).");
        }

        float resW = 16, resH = 16;
        if (root.has("resolution") && root.get("resolution").isJsonObject()) {
            JsonObject res = root.getAsJsonObject("resolution");
            resW = ModelSpec.num(res, "width", 16);
            resH = ModelSpec.num(res, "height", 16);
        }

        // --- tekstury
        List<ModelSpec.Texture> textures = new ArrayList<>();
        List<float[]> uvSizes = new ArrayList<>();
        Map<Integer, byte[]> tempPng = new HashMap<>();
        JsonArray texArr = root.has("textures") && root.get("textures").isJsonArray() ? root.getAsJsonArray("textures") : new JsonArray();
        if (texArr.isEmpty()) throw new IllegalArgumentException("Model nie zawiera tekstur. Dodaj teksture PNG do projektu w Blockbench.");
        long totalBytes = 0;
        for (int i = 0; i < texArr.size(); i++) {
            if (!texArr.get(i).isJsonObject()) continue;
            JsonObject to = texArr.get(i).getAsJsonObject();
            String source = ModelSpec.str(to, "source", "");
            if (!source.startsWith("data:image/png;base64,")) {
                throw new IllegalArgumentException("Tekstura nr " + (i + 1) + " nie jest osadzona jako PNG. Zaznacz w Blockbench opcje osadzania tekstur (Embedded).");
            }
            byte[] png;
            try {
                png = Base64.getMimeDecoder().decode(source.substring("data:image/png;base64,".length()));
            } catch (Exception e) {
                throw new IllegalArgumentException("Nie mozna odkodowac tekstury nr " + (i + 1) + ".");
            }
            if (png.length > 3_000_000) throw new IllegalArgumentException("Tekstura nr " + (i + 1) + " jest za duza (limit 3 MB).");
            if (png.length < 8 || (png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') {
                throw new IllegalArgumentException("Tekstura nr " + (i + 1) + " nie jest plikiem PNG.");
            }
            int w, h;
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
                if (img == null) throw new IllegalArgumentException("Nie mozna odczytac tekstury nr " + (i + 1) + ".");
                w = img.getWidth();
                h = img.getHeight();
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalArgumentException("Nie mozna odczytac tekstury nr " + (i + 1) + ".");
            }
            if (w < 1 || h < 1 || w > MAX_TEXTURE_SIZE || h > MAX_TEXTURE_SIZE) {
                throw new IllegalArgumentException("Tekstura nr " + (i + 1) + " ma niedozwolony rozmiar (" + w + "x" + h + "). Maksimum to " + MAX_TEXTURE_SIZE + "x" + MAX_TEXTURE_SIZE + " px.");
            }
            ModelSpec.Texture t = new ModelSpec.Texture();
            t.name = ModelSpec.str(to, "name", "tex" + i + ".png");
            t.width = w;
            t.height = h;
            t.png = png;
            textures.add(t);
            tempPng.put(i, png);
            float uw = ModelSpec.num(to, "uv_width", 0f);
            float uh = ModelSpec.num(to, "uv_height", 0f);
            if (uw <= 0) uw = resW > 0 ? resW : w;
            if (uh <= 0) uh = resH > 0 ? resH : h;
            uvSizes.add(new float[]{uw, uh});
            totalBytes += png.length;
            if (textures.size() > MAX_TEXTURES) throw new IllegalArgumentException("Za duzo tekstur (maksymalnie " + MAX_TEXTURES + ").");
            if (totalBytes > 8_000_000) throw new IllegalArgumentException("Laczny rozmiar tekstur przekracza 8 MB.");
        }
        if (textures.isEmpty()) throw new IllegalArgumentException("Model nie zawiera zadnej tekstury PNG.");

        // --- elementy (kostki)
        Map<String, RawCube> cubesByUuid = new LinkedHashMap<>();
        Map<String, JsonObject> locators = new HashMap<>();
        int autoUuid = 0;
        int cubeCount = 0;
        for (JsonElement el : root.getAsJsonArray("elements")) {
            if (!el.isJsonObject()) continue;
            JsonObject eo = el.getAsJsonObject();
            if (eo.has("type") && "locator".equalsIgnoreCase(eo.get("type").getAsString())) {
                // lokator (punkt) - uzywany jako punkt chwytu przedmiotu (item_right / item_left)
                String uuid = ModelSpec.str(eo, "uuid", null);
                if (uuid != null) locators.put(uuid, eo);
                continue;
            }
            if (eo.has("type") && !"cube".equalsIgnoreCase(eo.get("type").getAsString())) continue;
            if (!eo.has("from") || !eo.has("to")) continue;
            if (eo.has("export") && eo.get("export").isJsonPrimitive() && !eo.get("export").getAsBoolean()) continue;
            cubeCount++;
            if (cubeCount > MAX_CUBES) throw new IllegalArgumentException("Model ma za duzo kostek (maksymalnie " + MAX_CUBES + ").");
            RawCube rc = new RawCube();
            rc.uuid = ModelSpec.str(eo, "uuid", "auto_" + (autoUuid++));
            rc.cube.from = readVec3(eo.getAsJsonArray("from"));
            rc.cube.to = readVec3(eo.getAsJsonArray("to"));
            for (int k = 0; k < 3; k++) {
                if (rc.cube.from[k] > rc.cube.to[k]) {
                    float tmp = rc.cube.from[k];
                    rc.cube.from[k] = rc.cube.to[k];
                    rc.cube.to[k] = tmp;
                }
                if (Math.abs(rc.cube.from[k]) > 512 || Math.abs(rc.cube.to[k]) > 512) {
                    throw new IllegalArgumentException("Kostka wykracza poza dozwolony zakres wspolrzednych (-512..512).");
                }
            }
            float[] origin = eo.has("origin") ? readVec3(eo.getAsJsonArray("origin")) : new float[]{0, 0, 0};
            float[] rot = new float[]{0, 0, 0};
            if (eo.has("rotation") && eo.get("rotation").isJsonArray()) rot = readVec3(eo.getAsJsonArray("rotation"));
            else if (eo.has("rot") && eo.get("rot").isJsonArray()) rot = readVec3(eo.getAsJsonArray("rot"));
            rc.origin = origin;
            rc.rot = rot;

            // box UV (format Bedrock / Modded Entity): gdy sciana nie ma zapisanych UV, wyznacz je z uv_offset
            Map<String, float[]> boxUv = null;
            boolean boxMode = (eo.has("box_uv") && eo.get("box_uv").isJsonPrimitive() && eo.get("box_uv").getAsBoolean()) || metaBoxUv(root);
            if (boxMode && eo.has("uv_offset") && eo.get("uv_offset").isJsonArray()) {
                JsonArray uo = eo.getAsJsonArray("uv_offset");
                float u0 = uo.size() > 0 ? uo.get(0).getAsFloat() : 0, v0 = uo.size() > 1 ? uo.get(1).getAsFloat() : 0;
                ModelSpec.Cube tmp = new ModelSpec.Cube();
                tmp.from = rc.cube.from.clone();
                tmp.to = rc.cube.to.clone();
                // Blockbench zaokragla rozmiar kostki w box UV w gore do pelnych pikseli
                for (int k = 0; k < 3; k++) tmp.to[k] = tmp.from[k] + (float) Math.ceil(Math.abs(tmp.to[k] - tmp.from[k]) - 0.0001f);
                ModelSpec.applyBoxUv(tmp, 0, u0, v0);
                boxUv = new HashMap<>();
                for (Map.Entry<String, ModelSpec.Face> fe : tmp.faces.entrySet()) boxUv.put(fe.getKey(), fe.getValue().uv);
                if (eo.has("mirror_uv") && eo.get("mirror_uv").isJsonPrimitive() && eo.get("mirror_uv").getAsBoolean()) {
                    for (float[] uv : boxUv.values()) {
                        float t = uv[0];
                        uv[0] = uv[2];
                        uv[2] = t;
                    }
                    float[] e = boxUv.get("east");
                    boxUv.put("east", boxUv.get("west"));
                    boxUv.put("west", e);
                }
            }

            if (eo.has("faces") && eo.get("faces").isJsonObject()) {
                JsonObject faces = eo.getAsJsonObject("faces");
                for (String fn : ModelSpec.FACES) {
                    if (!faces.has(fn) || !faces.get(fn).isJsonObject()) continue;
                    JsonObject fo = faces.getAsJsonObject(fn);
                    // sciana bez tekstury jest w Blockbench niewidoczna
                    if (fo.has("texture") && fo.get("texture").isJsonNull()) continue;
                    int tex = fo.has("texture") && !fo.get("texture").isJsonNull() ? fo.get("texture").getAsInt() : 0;
                    if (tex < 0 || tex >= textures.size()) tex = 0;
                    ModelSpec.Texture t = textures.get(tex);
                    float[] uvs = UV_SIZES(uvSizes, tex);
                    float[] uv;
                    if (fo.has("uv") && fo.get("uv").isJsonArray() && fo.get("uv").getAsJsonArray().size() >= 4) {
                        uv = readVec4(fo.getAsJsonArray("uv"));
                    } else if (boxUv != null && boxUv.containsKey(fn)) {
                        uv = boxUv.get(fn).clone();
                    } else {
                        uv = new float[]{0, 0, uvs[0], uvs[1]};
                    }
                    float sx = t.width / uvs[0];
                    float sy = t.height / uvs[1];
                    ModelSpec.Face f = new ModelSpec.Face();
                    f.tex = tex;
                    f.uv = new float[]{
                            ModelSpec.clamp(uv[0] * sx, 0, t.width),
                            ModelSpec.clamp(uv[1] * sy, 0, t.height),
                            ModelSpec.clamp(uv[2] * sx, 0, t.width),
                            ModelSpec.clamp(uv[3] * sy, 0, t.height)
                    };
                    if (fo.has("rotation")) f.rotation = Math.floorMod(Math.round(ModelSpec.num(fo, "rotation", 0)), 360);
                    rc.cube.faces.put(fn, f);
                }
            }
            if (rc.cube.faces.isEmpty()) continue;
            // inflate: powiekszenie kostki bez zmiany UV
            float inflate = ModelSpec.num(eo, "inflate", 0f);
            if (Math.abs(inflate) > 0.0001f && Math.abs(inflate) <= 16f) {
                for (int k = 0; k < 3; k++) {
                    rc.cube.from[k] -= inflate;
                    rc.cube.to[k] += inflate;
                    if (rc.cube.from[k] > rc.cube.to[k]) {
                        float mid = (rc.cube.from[k] + rc.cube.to[k]) / 2f;
                        rc.cube.from[k] = mid;
                        rc.cube.to[k] = mid;
                    }
                }
            }
            cubesByUuid.putIfAbsent(rc.uuid, rc);
        }
        if (cubesByUuid.isEmpty()) throw new IllegalArgumentException("Model nie zawiera zadnych widocznych scian kostek.");

        // --- grupy / kosci
        List<ModelSpec.Part> parts = new ArrayList<>();
        PartBuilder pb = new PartBuilder(parts);
        pb.locators = locators;
        Set<String> assigned = new HashSet<>();
        if (root.has("outliner") && root.get("outliner").isJsonArray()) {
            Map<String, JsonObject> groupData = new HashMap<>();
            if (root.has("groups") && root.get("groups").isJsonArray()) {
                for (JsonElement ge : root.getAsJsonArray("groups")) {
                    if (ge.isJsonObject() && ge.getAsJsonObject().has("uuid")) {
                        groupData.put(ge.getAsJsonObject().get("uuid").getAsString(), ge.getAsJsonObject());
                    }
                }
            }
            traverseOutliner(normalizeOutliner(root.getAsJsonArray("outliner"), groupData, 0), null, pb, cubesByUuid, assigned);
        }
        // elementy poza outlinerem trafiaja do glownej czesci "body"
        List<RawCube> orphans = new ArrayList<>();
        for (RawCube rc : cubesByUuid.values()) if (!assigned.contains(rc.uuid)) orphans.add(rc);
        if (!orphans.isEmpty() || parts.isEmpty()) {
            ModelSpec.Part rootPart = new ModelSpec.Part();
            rootPart.name = pb.unique("body");
            rootPart.parent = null;
            rootPart.role = "body";
            rootPart.pivot = new float[]{0, 0, 0};
            rootPart.rotation = new float[]{0, 0, 0};
            for (RawCube rc : orphans) {
                rootPart.cubes.add(convertCube(rc));
                assigned.add(rc.uuid);
            }
            if (!rootPart.cubes.isEmpty()) parts.add(rootPart);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("Model nie zawiera zadnych kostek.");
        if (parts.size() > MAX_PARTS) throw new IllegalArgumentException("Model ma za duzo czesci (maksymalnie " + MAX_PARTS + ").");

        ModelSpec spec = new ModelSpec();
        spec.name = ModelSpec.str(root, "name", "Model");
        spec.scale = 1f;
        spec.parts = parts;

        // usun nieuzywane tekstury i przenumeruj indeksy
        boolean[] used = new boolean[textures.size()];
        for (ModelSpec.Part p : parts) for (ModelSpec.Cube c : p.cubes) for (ModelSpec.Face f : c.faces.values()) used[f.tex] = true;
        int[] remap = new int[textures.size()];
        for (int i = 0; i < remap.length; i++) remap[i] = -1;
        List<ModelSpec.Texture> kept = new ArrayList<>();
        for (int i = 0; i < textures.size(); i++) {
            if (used[i]) {
                remap[i] = kept.size();
                kept.add(textures.get(i));
            }
        }
        if (kept.isEmpty()) throw new IllegalArgumentException("Model nie zawiera zadnych widocznych scian kostek.");
        for (ModelSpec.Part p : parts) for (ModelSpec.Cube c : p.cubes) for (ModelSpec.Face f : c.faces.values()) f.tex = remap[f.tex];
        spec.textures = kept;
        spec.animations = importAnimations(root, parts);
        return spec;
    }

    public static final int MAX_ANIMATIONS = 32;
    public static final int MAX_KEYFRAMES = 4000;

    /** Wczytuje sekcje "animations" (animatory kosci przypisane do grup po UUID lub nazwie). */
    private static List<ModelAnimation> importAnimations(JsonObject root, List<ModelSpec.Part> parts) {
        List<ModelAnimation> out = new ArrayList<>();
        if (!root.has("animations") || !root.get("animations").isJsonArray()) return out;
        Map<String, ModelSpec.Part> byUuid = new HashMap<>();
        Map<String, ModelSpec.Part> byName = new HashMap<>();
        for (ModelSpec.Part p : parts) {
            if (p.uuid != null) byUuid.put(p.uuid, p);
            byName.putIfAbsent(p.name.toLowerCase(Locale.ROOT), p);
        }
        int totalKeys = 0;
        for (JsonElement ae : root.getAsJsonArray("animations")) {
            if (!ae.isJsonObject()) continue;
            if (out.size() >= MAX_ANIMATIONS) break;
            JsonObject ao = ae.getAsJsonObject();
            ModelAnimation anim = new ModelAnimation();
            anim.name = ModelSpec.str(ao, "name", "animation");
            anim.loop = ModelSpec.str(ao, "loop", "once").toLowerCase(Locale.ROOT);
            anim.length = Math.max(0f, Math.min(600f, ModelSpec.num(ao, "length", 0f)));
            if (!ao.has("animators") || !ao.get("animators").isJsonObject()) continue;
            for (Map.Entry<String, JsonElement> en : ao.getAsJsonObject("animators").entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                JsonObject an = en.getValue().getAsJsonObject();
                String type = ModelSpec.str(an, "type", "bone");
                if (!"bone".equalsIgnoreCase(type)) continue; // effects/timeline - pomijamy
                ModelSpec.Part part = byUuid.get(en.getKey());
                if (part == null) {
                    String nm = ModelSpec.str(an, "name", null);
                    if (nm != null) part = byName.get(sanitizeName(nm).toLowerCase(Locale.ROOT));
                }
                if (part == null || !an.has("keyframes") || !an.get("keyframes").isJsonArray()) continue;
                ModelAnimation.BoneTrack track = new ModelAnimation.BoneTrack();
                track.part = part.name;
                for (JsonElement ke : an.getAsJsonArray("keyframes")) {
                    if (!ke.isJsonObject()) continue;
                    JsonObject ko = ke.getAsJsonObject();
                    String channel = ModelSpec.str(ko, "channel", "");
                    if (!ko.has("data_points") || !ko.get("data_points").isJsonArray()) continue;
                    JsonArray dps = ko.getAsJsonArray("data_points");
                    if (dps.isEmpty() || !dps.get(0).isJsonObject()) continue;
                    if (++totalKeys > MAX_KEYFRAMES) throw new IllegalArgumentException("Animacje maja za duzo klatek kluczowych (maksymalnie " + MAX_KEYFRAMES + ").");
                    ModelAnimation.Key key = new ModelAnimation.Key();
                    key.time = Math.max(0f, ModelSpec.num(ko, "time", 0f));
                    String interp = ModelSpec.str(ko, "interpolation", "linear").toLowerCase(Locale.ROOT);
                    key.interp = switch (interp) {
                        case "catmullrom", "step", "bezier" -> interp;
                        default -> "linear";
                    };
                    float def = channel.equals("scale") ? 1f : 0f;
                    key.pre = dataPoint(dps.get(0).getAsJsonObject(), def);
                    if (dps.size() > 1 && dps.get(1).isJsonObject()) key.post = dataPoint(dps.get(1).getAsJsonObject(), def);
                    ModelAnimation.Channel ch = switch (channel) {
                        case "rotation" -> track.rotation == null ? (track.rotation = new ModelAnimation.Channel()) : track.rotation;
                        case "position" -> track.position == null ? (track.position = new ModelAnimation.Channel()) : track.position;
                        case "scale" -> track.scale == null ? (track.scale = new ModelAnimation.Channel()) : track.scale;
                        default -> null;
                    };
                    if (ch != null) ch.keys.add(key);
                }
                for (ModelAnimation.Channel ch : new ModelAnimation.Channel[]{track.rotation, track.position, track.scale}) {
                    if (ch != null) ch.sort();
                }
                if (track.rotation != null || track.position != null || track.scale != null) anim.bones.add(track);
            }
            if (!anim.bones.isEmpty()) out.add(anim);
        }
        return out;
    }

    private static Molang.Value[] dataPoint(JsonObject dp, float def) {
        Molang.Value[] v = new Molang.Value[3];
        String[] axes = {"x", "y", "z"};
        for (int i = 0; i < 3; i++) {
            if (!dp.has(axes[i])) {
                v[i] = Molang.Value.of(def);
                continue;
            }
            JsonElement e = dp.get(axes[i]);
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && e.getAsString().isBlank()) v[i] = Molang.Value.of(def);
            else v[i] = ModelAnimation.valueFrom(e);
        }
        return v;
    }

    private static boolean metaBoxUv(JsonObject root) {
        if (!root.has("meta") || !root.get("meta").isJsonObject()) return false;
        JsonObject meta = root.getAsJsonObject("meta");
        return meta.has("box_uv") && meta.get("box_uv").isJsonPrimitive() && meta.get("box_uv").getAsBoolean();
    }

    private static float[] UV_SIZES(List<float[]> uvSizes, int tex) {
        return uvSizes.get(tex);
    }

    /** Grupa swieci, gdy jej nazwa zawiera "glow", "emissive" albo "swiec" (np. "oczy_glow", "swiecace"). */
    static boolean isGlowName(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("glow") || n.contains("emissive") || n.contains("swiec") || n.contains("świec");
    }

    private static ModelSpec.Cube convertCube(RawCube rc) {
        ModelSpec.Cube c = new ModelSpec.Cube();
        c.from = rc.cube.from.clone();
        c.to = rc.cube.to.clone();
        c.faces = new LinkedHashMap<>(rc.cube.faces);
        // rotacja elementu: item model obsluguje tylko jedna os, katy bedace wielokrotnoscia 22.5 w zakresie -45..45
        int axes = 0, axisIdx = 0;
        for (int k = 0; k < 3; k++) {
            if (Math.abs(rc.rot[k]) > 0.0001f) {
                axes++;
                axisIdx = k;
            }
        }
        if (axes == 0) return c;
        float angle = rc.rot[axisIdx];
        boolean ok = axes == 1 && Math.abs(angle) <= 45.0001f && Math.abs(angle / 22.5f - Math.round(angle / 22.5f)) < 0.01f;
        if (ok) {
            ModelSpec.ElementRotation er = new ModelSpec.ElementRotation();
            er.origin = rc.origin.clone();
            er.axis = axisIdx == 0 ? "x" : axisIdx == 1 ? "y" : "z";
            er.angle = angle;
            c.rotation = er;
        } else {
            // przyblizenie: obroc wierzcholki i utworz bryle ograniczajaca (bezpieczne dla klienta)
            float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
            float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            double rx = Math.toRadians(rc.rot[0]), ry = Math.toRadians(rc.rot[1]), rz = Math.toRadians(rc.rot[2]);
            for (int m = 0; m < 8; m++) {
                float x = ((m & 1) == 0 ? rc.cube.from[0] : rc.cube.to[0]) - rc.origin[0];
                float y = ((m & 2) == 0 ? rc.cube.from[1] : rc.cube.to[1]) - rc.origin[1];
                float z = ((m & 4) == 0 ? rc.cube.from[2] : rc.cube.to[2]) - rc.origin[2];
                double[] v = rotateXyz(x, y, z, rx, ry, rz);
                for (int k = 0; k < 3; k++) {
                    float val = (float) (v[k] + rc.origin[k]);
                    min[k] = Math.min(min[k], val);
                    max[k] = Math.max(max[k], val);
                }
            }
            c.from = min;
            c.to = max;
        }
        return c;
    }

    private static double[] rotateXyz(double x, double y, double z, double rx, double ry, double rz) {
        // R = Ry * Rx * Rz
        double cz = Math.cos(rz), sz = Math.sin(rz);
        double x1 = x * cz - y * sz, y1 = x * sz + y * cz, z1 = z;
        double cx = Math.cos(rx), sx = Math.sin(rx);
        double x2 = x1, y2 = y1 * cx - z1 * sx, z2 = y1 * sx + z1 * cx;
        double cy = Math.cos(ry), sy = Math.sin(ry);
        return new double[]{x2 * cy + z2 * sy, y2, -x2 * sy + z2 * cy};
    }

    private static void traverseOutliner(JsonArray arr, ModelSpec.Part parentPart, PartBuilder pb,
                                         Map<String, RawCube> cubes, Set<String> assigned) {
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                RawCube rc = cubes.get(el.getAsString());
                if (rc == null) pb.addLocator(el.getAsString(), parentPart);
                if (rc != null) {
                    if (parentPart == null) {
                        // element na najwyzszym poziomie - dolacz do czesci "body"
                        ModelSpec.Part body = pb.getOrCreateRootBody();
                        body.cubes.add(convertCube(rc));
                    } else {
                        parentPart.cubes.add(convertCube(rc));
                    }
                    assigned.add(rc.uuid);
                }
            } else if (el.isJsonObject()) {
                JsonObject go = el.getAsJsonObject();
                if (!go.has("nested") || !go.get("nested").isJsonArray()) {
                    // to moze byc zwykly element zapisany jako obiekt
                    String uuid = ModelSpec.str(go, "uuid", null);
                    if (uuid != null && cubes.containsKey(uuid)) {
                        RawCube rc = cubes.get(uuid);
                        if (parentPart == null) pb.getOrCreateRootBody().cubes.add(convertCube(rc));
                        else parentPart.cubes.add(convertCube(rc));
                        assigned.add(uuid);
                    }
                    continue;
                }
                if (go.has("export") && go.get("export").isJsonPrimitive() && !go.get("export").getAsBoolean()) {
                    markAssigned(go.getAsJsonArray("nested"), assigned);
                    continue;
                }
                String rawName = ModelSpec.str(go, "name", "part");
                ModelSpec.Part part = new ModelSpec.Part();
                part.name = pb.unique(sanitizeName(rawName));
                part.parent = parentPart != null ? parentPart.name : null;
                part.role = mapRole(rawName);
                part.glow = isGlowName(rawName);
                part.pivot = go.has("origin") ? readVec3(go.getAsJsonArray("origin")) : new float[]{0, 0, 0};
                part.rotation = go.has("rotation") ? readVec3(go.getAsJsonArray("rotation")) : new float[]{0, 0, 0};
                part.uuid = ModelSpec.str(go, "uuid", null);
                pb.parts.add(part);
                // elementy bezposrednio w grupie
                List<JsonElement> nested = new ArrayList<>();
                for (JsonElement ne : go.getAsJsonArray("nested")) nested.add(ne);
                List<JsonElement> groups = new ArrayList<>();
                for (JsonElement ne : nested) {
                    if (ne.isJsonPrimitive()) {
                        RawCube rc = cubes.get(ne.getAsString());
                        if (rc != null) {
                            part.cubes.add(convertCube(rc));
                            assigned.add(rc.uuid);
                        } else {
                            pb.addLocator(ne.getAsString(), part);
                        }
                    } else {
                        groups.add(ne);
                    }
                }
                if (!groups.isEmpty()) traverseOutliner(toArray(groups), part, pb, cubes, assigned);
            }
        }
    }

    /**
     * Sprowadza outliner do starego formatu (grupy z polem "nested"). Blockbench 5 zapisuje dane grup
     * w osobnej tablicy "groups", a w outlinerze tylko {uuid, children}.
     */
    private static JsonArray normalizeOutliner(JsonArray arr, Map<String, JsonObject> groupData, int depth) {
        JsonArray out = new JsonArray();
        if (depth > 64) return out;
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) {
                out.add(el);
                continue;
            }
            JsonObject node = el.getAsJsonObject();
            JsonArray kids = null;
            if (node.has("nested") && node.get("nested").isJsonArray()) kids = node.getAsJsonArray("nested");
            else if (node.has("children") && node.get("children").isJsonArray()) kids = node.getAsJsonArray("children");
            if (kids == null) {
                out.add(node);
                continue;
            }
            JsonObject g = new JsonObject();
            String uuid = ModelSpec.str(node, "uuid", null);
            JsonObject data = uuid != null ? groupData.get(uuid) : null;
            for (Map.Entry<String, JsonElement> e : node.entrySet()) {
                if (!e.getKey().equals("nested") && !e.getKey().equals("children")) g.add(e.getKey(), e.getValue());
            }
            if (data != null) {
                for (Map.Entry<String, JsonElement> e : data.entrySet()) {
                    if (!e.getKey().equals("nested") && !e.getKey().equals("children")) g.add(e.getKey(), e.getValue());
                }
            }
            g.add("nested", normalizeOutliner(kids, groupData, depth + 1));
            out.add(g);
        }
        return out;
    }

    /** Oznacza elementy pominietej grupy jako przypisane, aby nie trafily do czesci "body". */
    private static void markAssigned(JsonArray nested, Set<String> assigned) {
        for (JsonElement ne : nested) {
            if (ne.isJsonPrimitive()) assigned.add(ne.getAsString());
            else if (ne.isJsonObject()) {
                JsonObject o = ne.getAsJsonObject();
                if (o.has("nested") && o.get("nested").isJsonArray()) markAssigned(o.getAsJsonArray("nested"), assigned);
                else if (o.has("uuid")) assigned.add(ModelSpec.str(o, "uuid", ""));
            }
        }
    }

    private static JsonArray toArray(List<JsonElement> list) {
        JsonArray a = new JsonArray();
        for (JsonElement e : list) a.add(e);
        return a;
    }

    private static String sanitizeName(String raw) {
        String s = raw == null ? "part" : raw.trim();
        if (s.isEmpty()) s = "part";
        if (s.length() > 32) s = s.substring(0, 32);
        return s;
    }

    /** Rozpoznaje role kosci po nazwie z Blockbench (PL/EN). */
    public static String mapRole(String rawName) {
        if (rawName == null) return "static";
        String spaced = rawName.replaceAll("([a-ząćęłńóśźż])([A-ZĄĆĘŁŃÓŚŹŻ])", "$1 $2")
                .replaceAll("([A-Z])([A-Z][a-z])", "$1 $2")
                .toLowerCase(Locale.ROOT);
        String[] tok = spaced.split("[^a-ząćęłńóśźż0-9]+");
        Set<String> t = new HashSet<>();
        for (String x : tok) if (!x.isEmpty()) t.add(x);
        String lower = spaced.replace(" ", "");
        String folded = java.text.Normalizer.normalize(lower.replace('ł', 'l'), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        boolean itemWord = t.contains("item") || t.contains("held") || t.contains("przedmiot") || t.contains("chwyt") || t.contains("grip")
                || folded.contains("helditem") || folded.contains("przedmiot");
        if (itemWord) {
            boolean r = t.contains("right") || t.contains("r") || folded.contains("praw") || t.contains("main");
            boolean l = t.contains("left") || t.contains("l") || folded.contains("lew") || t.contains("off");
            if (r && !l) return "item_right";
            if (l && !r) return "item_left";
        }
        boolean right = t.contains("right") || t.contains("r") || lower.contains("praw");
        boolean left = t.contains("left") || t.contains("l") || lower.contains("lew");
        boolean arm = lower.contains("arm") || lower.contains("rek") || lower.contains("ręk") || lower.contains("hand") || lower.contains("dlon") || lower.contains("dłoń");
        boolean leg = lower.contains("leg") || lower.contains("nog") || lower.contains("thigh") || lower.contains("udo") || lower.contains("foot") || lower.contains("stop") || lower.contains("shoe") || lower.contains("but");
        boolean head = lower.contains("head") || lower.contains("glow") || lower.contains("głow") || lower.contains("skull") || lower.contains("lby") || lower.contains("łeb");
        boolean body = lower.contains("body") || lower.contains("torso") || lower.contains("korpus") || lower.contains("tulow") || lower.contains("tułów") || lower.contains("chest") || lower.contains("hips") || lower.contains("biodr");
        if (head) return "head";
        if (arm) {
            if (right && !left) return "arm_right";
            if (left && !right) return "arm_left";
            return "static";
        }
        if (leg) {
            if (right && !left) return "leg_right";
            if (left && !right) return "leg_left";
            return "static";
        }
        if (body) return "body";
        return "static";
    }

    private static float[] readVec3(JsonArray a) {
        if (a == null) return new float[]{0, 0, 0};
        float[] out = {0, 0, 0};
        for (int i = 0; i < 3 && i < a.size(); i++) out[i] = a.get(i).getAsFloat();
        return out;
    }

    private static float[] readVec4(JsonArray a) {
        float[] out = {0, 0, 0, 0};
        for (int i = 0; i < 4 && i < a.size(); i++) out[i] = a.get(i).getAsFloat();
        return out;
    }

    private static final class RawCube {
        String uuid;
        ModelSpec.Cube cube = new ModelSpec.Cube();
        float[] origin;
        float[] rot;
    }

    private static final class PartBuilder {
        final List<ModelSpec.Part> parts;
        final Set<String> names = new HashSet<>();
        ModelSpec.Part rootBody;
        Map<String, JsonObject> locators = new HashMap<>();

        /** Lokator o nazwie przedmiotu (item_right itp.) staje sie pusta czescia - punktem chwytu. */
        void addLocator(String uuid, ModelSpec.Part parent) {
            JsonObject lo = locators.remove(uuid);
            if (lo == null) return;
            if (lo.has("export") && lo.get("export").isJsonPrimitive() && !lo.get("export").getAsBoolean()) return;
            String rawName = ModelSpec.str(lo, "name", "locator");
            String role = mapRole(rawName);
            if (!role.startsWith("item_")) return;
            ModelSpec.Part p = new ModelSpec.Part();
            p.name = unique(sanitizeName(rawName));
            p.parent = parent != null ? parent.name : null;
            p.role = role;
            p.pivot = lo.has("position") && lo.get("position").isJsonArray() ? readVec3(lo.getAsJsonArray("position")) : new float[]{0, 0, 0};
            p.rotation = lo.has("rotation") && lo.get("rotation").isJsonArray() ? readVec3(lo.getAsJsonArray("rotation")) : new float[]{0, 0, 0};
            p.uuid = uuid;
            parts.add(p);
        }

        PartBuilder(List<ModelSpec.Part> parts) {
            this.parts = parts;
        }

        String unique(String base) {
            String n = base;
            int i = 2;
            while (!names.add(n.toLowerCase(Locale.ROOT))) {
                n = base + "_" + i;
                i++;
            }
            return n;
        }

        ModelSpec.Part getOrCreateRootBody() {
            if (rootBody != null) return rootBody;
            ModelSpec.Part p = new ModelSpec.Part();
            p.name = unique("body");
            p.parent = null;
            p.role = "body";
            p.pivot = new float[]{0, 0, 0};
            p.rotation = new float[]{0, 0, 0};
            rootBody = p;
            parts.add(0, p);
            return p;
        }
    }
}
