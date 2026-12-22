package pl.mcmodels.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.ModelSpec;
import pl.mcmodels.menu.GuiTitle;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generuje paczke zasobow z modelami (definicje przedmiotow, modele, tekstury).
 *
 * <p>Silnik Minecrafta ogranicza wspolrzedne elementow modelu do zakresu [-16, 32].
 * Kazda czesc modelu jest wiec dzielona na grupy kostek, ktore mieszcza sie w tym
 * zakresie (przesuniete o wektor {@code shift}); {@link pl.mcmodels.model.PlayerDisplayManager}
 * kompensuje to przesuniecie, przesuwajac encje ItemDisplay.</p>
 */
public final class ResourcePackBuilder {
    public static final int RESOURCE_PACK_FORMAT = 104;
    public static final String NS = "mcmodels";
    /** Dozwolony zakres wspolrzednych elementow modelu w kliencie Minecrafta. */
    public static final float LIMIT_LOW = -16f;
    public static final float LIMIT_HIGH = 32f;
    private static final float MAX_SPAN = LIMIT_HIGH - LIMIT_LOW;

    public record PackData(byte[] zip, String sha1, int modelCount, int partCount) {}

    /** Pojedynczy ItemDisplay: czesc modelu + grupa kostek + przesuniecie w przestrzeni czesci (px). */
    public record RenderPart(int partIndex, float[] shift) {}

    private ResourcePackBuilder() {}

    // ------------------------------------------------------------ podzial na grupy

    private static float[] cubeBoundsMin(ModelSpec.Cube c, float[] pivot, float[] shift) {
        float[] mn = new float[3];
        for (int k = 0; k < 3; k++) {
            mn[k] = Math.min(c.from[k], c.to[k]) - pivot[k] + shift[k];
        }
        return mn;
    }

    private static float[] cubeBoundsMax(ModelSpec.Cube c, float[] pivot, float[] shift) {
        float[] mx = new float[3];
        for (int k = 0; k < 3; k++) {
            mx[k] = Math.max(c.from[k], c.to[k]) - pivot[k] + shift[k];
        }
        return mx;
    }

    /** Granice kostki w ukladzie czesci (bez przesuniecia), z uwzglednieniem origin rotacji. */
    private static void expandBounds(ModelSpec.Cube c, float[] pivot, float[] mn, float[] mx) {
        for (int k = 0; k < 3; k++) {
            float lo = Math.min(c.from[k], c.to[k]) - pivot[k];
            float hi = Math.max(c.from[k], c.to[k]) - pivot[k];
            if (c.rotation != null) {
                float o = c.rotation.origin[k] - pivot[k];
                lo = Math.min(lo, o);
                hi = Math.max(hi, o);
            }
            mn[k] = Math.min(mn[k], lo);
            mx[k] = Math.max(mx[k], hi);
        }
    }

    /**
     * Dzieli kostki kazdej czesci na grupy, ktore po przesunieciu mieszcza sie w zakresie
     * [-16, 32] kazdej osi. Kolejnosc wynikowa odpowiada indeksom renderowanych czesci
     * (mm_&lt;id&gt;_r&lt;indeks&gt;).
     */
    public static List<RenderPart> computeRenderParts(ModelSpec spec) {
        List<RenderPart> out = new ArrayList<>();
        for (int pi = 0; pi < spec.parts.size(); pi++) {
            ModelSpec.Part part = spec.parts.get(pi);
            float[] pivot = part.pivot == null || part.pivot.length < 3 ? new float[3] : part.pivot;
            int start = 0;
            while (start < part.cubes.size()) {
                float[] mn = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
                float[] mx = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
                int end = start;
                for (int ci = start; ci < part.cubes.size(); ci++) {
                    float[] cmn = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
                    float[] cmx = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
                    expandBounds(part.cubes.get(ci), pivot, cmn, cmx);
                    float[] tmn = new float[3], tmx = new float[3];
                    boolean fits = true;
                    for (int k = 0; k < 3; k++) {
                        tmn[k] = Math.min(mn[k], cmn[k]);
                        tmx[k] = Math.max(mx[k], cmx[k]);
                        if (tmx[k] - tmn[k] > MAX_SPAN - 0.001f) fits = false;
                    }
                    if (!fits && ci > start) break;
                    for (int k = 0; k < 3; k++) {
                        mn[k] = tmn[k];
                        mx[k] = tmx[k];
                    }
                    end = ci + 1;
                    if (!fits) break; // pojedyncza kostka wieksza niz 48 px - reszta zostanie przycieta
                }
                if (end <= start) end = start + 1;
                float[] shift = new float[3];
                for (int k = 0; k < 3; k++) {
                    // renderer przedmiotow traktuje model jak szescian 0..16 i odejmuje (8,8,8) przed
                    // obrotem, wiec elementy dostaja +8 na kazdej osi; zakres [-16, 32] liczymy z tym dodatkiem
                    float extra = 8f;
                    float lower = LIMIT_LOW - extra - mn[k]; // shift >= lower  => mn + shift + extra >= -16
                    float upper = LIMIT_HIGH - extra - mx[k]; // shift <= upper => mx + shift + extra <= 32
                    if (lower > upper) shift[k] = lower;
                    else shift[k] = Math.max(lower, Math.min(upper, 0f));
                }
                out.add(new RenderPart(pi, shift));
                start = end;
            }
        }
        return out;
    }

    // ------------------------------------------------------------ budowa paczki

    public static PackData build(List<CatalogModel> models) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(256 * 1024);
            ZipOutputStream zip = new ZipOutputStream(bos);
            List<CatalogModel> sorted = new ArrayList<>(models);
            sorted.sort(Comparator.comparing(m -> m.id));
            int partCount = 0;

            JsonObject pack = new JsonObject();
            JsonObject packInner = new JsonObject();
            packInner.addProperty("pack_format", RESOURCE_PACK_FORMAT);
            packInner.addProperty("min_format", RESOURCE_PACK_FORMAT);
            packInner.addProperty("max_format", RESOURCE_PACK_FORMAT);
            packInner.addProperty("description", "McModels - modele postaci");
            pack.add("pack", packInner);
            put(zip, "pack.mcmeta", pack.toString().getBytes(StandardCharsets.UTF_8));
            // shader przedmiotu: ukrywa wlasna kopie modelu w pierwszej osobie (patrz item.vsh)
            put(zip, "assets/minecraft/shaders/core/item.vsh", loadResource("/pack/item.vsh"));
            put(zip, "assets/minecraft/shaders/core/item.fsh", loadResource("/pack/item.fsh"));
            addGui(zip);
            for (Map.Entry<String, String> f : ArmorPack.files().entrySet()) {
                put(zip, f.getKey(), f.getValue().getBytes(StandardCharsets.UTF_8));
            }

            for (CatalogModel model : sorted) {
                ModelSpec spec = model.spec;
                String id = model.id;
                // tekstury
                for (int t = 0; t < spec.textures.size(); t++) {
                    if (spec.textures.get(t).png == null) continue;
                    put(zip, "assets/" + NS + "/textures/item/" + NS + "/" + id + "_" + t + ".png", spec.textures.get(t).png);
                }
                // czesci modelu (kazda grupa kostek = osobny model przedmiotu)
                List<RenderPart> renderParts = computeRenderParts(spec);
                for (int ri = 0; ri < renderParts.size(); ri++) {
                    RenderPart rp = renderParts.get(ri);
                    ModelSpec.Part part = spec.parts.get(rp.partIndex());
                    String path = id + "_r" + ri;
                    JsonObject modelJson = buildPartModelJson(id, spec, part, part.pivot, rp.shift(), false);
                    put(zip, "assets/" + NS + "/models/mm/" + path + ".json", modelJson.toString().getBytes(StandardCharsets.UTF_8));
                    put(zip, "assets/" + NS + "/items/mm_" + path + ".json", itemDefinition(NS + ":mm/" + path).getBytes(StandardCharsets.UTF_8));
                    // kopia dla wlasciciela: model z tintindex + definicja z zabarwieniem stalym
                    JsonObject ownModelJson = buildPartModelJson(id, spec, part, part.pivot, rp.shift(), true);
                    put(zip, "assets/" + NS + "/models/mmt/" + path + ".json", ownModelJson.toString().getBytes(StandardCharsets.UTF_8));
                    put(zip, "assets/" + NS + "/items/mmt_" + path + ".json", tintedItemDefinition(NS + ":mmt/" + path).getBytes(StandardCharsets.UTF_8));
                    partCount++;
                }
                // ikona do menu (zlozony model w pozycji neutralnej)
                JsonObject icon = buildIconModelJson(id, spec);
                put(zip, "assets/" + NS + "/models/icon/" + id + ".json", icon.toString().getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/" + NS + "/items/icon_" + id + ".json", itemDefinition(NS + ":icon/" + id).getBytes(StandardCharsets.UTF_8));
            }
            zip.finish();
            zip.close();
            byte[] data = bos.toByteArray();
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            String sha1 = HexFormat.of().formatHex(md.digest(data));
            return new PackData(data, sha1, sorted.size(), partCount);
        } catch (Exception e) {
            throw new RuntimeException("Nie udalo sie zbudowac paczki zasobow", e);
        }
    }

    // ------------------------------------------------------------ wlasne GUI menu (patrz GuiTitle)

    /** Klucz niewidzialnego przedmiotu (przycisk namalowany na tle GUI). */
    public static final String GUI_BLANK_MODEL = "gui_blank";
    /** Styl dymka podpowiedzi przedmiotow w menu. */
    public static final String TOOLTIP_STYLE = "menu";

    private static void addGui(ZipOutputStream zip) throws IOException {
        // tekstury glifow
        java.util.Set<String> textures = new java.util.TreeSet<>();
        for (GuiTitle.Glyph g : GuiTitle.GLYPHS) textures.add(g.texture());
        for (String t : textures) {
            put(zip, "assets/" + NS + "/textures/font/gui/" + t + ".png", loadResource("/pack/gui/" + t + ".png"));
        }
        // czcionka GUI: odstepy + glify tla i nakladek
        JsonObject font = new JsonObject();
        JsonArray providers = new JsonArray();
        JsonObject space = new JsonObject();
        space.addProperty("type", "space");
        JsonObject adv = new JsonObject();
        GuiTitle.spaceAdvances().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> adv.addProperty(e.getKey(), e.getValue()));
        space.add("advances", adv);
        providers.add(space);
        for (GuiTitle.Glyph g : GuiTitle.GLYPHS) {
            JsonObject b = new JsonObject();
            b.addProperty("type", "bitmap");
            b.addProperty("file", NS + ":font/gui/" + g.texture() + ".png");
            b.addProperty("ascent", g.ascent());
            b.addProperty("height", g.height());
            JsonArray chars = new JsonArray();
            chars.add(String.valueOf(g.ch()));
            b.add("chars", chars);
            providers.add(b);
        }
        font.add("providers", providers);
        put(zip, "assets/" + NS + "/font/gui.json", font.toString().getBytes(StandardCharsets.UTF_8));
        // kopie czcionki domyslnej przesuniete w dol (tekst w dowolnym wierszu okna)
        JsonObject def = GuiTitle.fontData();
        for (int y : GuiTitle.TEXT_ROWS) {
            int shift = y - 6;
            JsonObject f = new JsonObject();
            JsonArray pr = new JsonArray();
            JsonObject ref = new JsonObject();
            ref.addProperty("type", "reference");
            ref.addProperty("id", "minecraft:include/space");
            pr.add(ref);
            for (var el : def.getAsJsonArray("providers")) {
                JsonObject src = el.getAsJsonObject();
                JsonObject b = new JsonObject();
                b.addProperty("type", "bitmap");
                b.addProperty("file", src.get("file").getAsString());
                b.addProperty("height", src.get("height").getAsInt());
                b.addProperty("ascent", src.get("ascent").getAsInt() - shift);
                b.add("chars", src.get("chars"));
                pr.add(b);
            }
            f.add("providers", pr);
            put(zip, "assets/" + NS + "/font/t" + y + ".json", f.toString().getBytes(StandardCharsets.UTF_8));
        }
        // dymek podpowiedzi (9-slice jak waniliowy)
        String tip = "assets/" + NS + "/textures/gui/sprites/tooltip/" + TOOLTIP_STYLE;
        put(zip, tip + "_background.png", loadResource("/pack/gui/tooltip/menu_background.png"));
        put(zip, tip + "_background.png.mcmeta", nineSlice(9, false).getBytes(StandardCharsets.UTF_8));
        put(zip, tip + "_frame.png", loadResource("/pack/gui/tooltip/menu_frame.png"));
        put(zip, tip + "_frame.png.mcmeta", nineSlice(10, true).getBytes(StandardCharsets.UTF_8));
        // niewidzialny przedmiot
        put(zip, "assets/" + NS + "/items/" + GUI_BLANK_MODEL + ".json",
                "{\"model\":{\"type\":\"minecraft:empty\"}}".getBytes(StandardCharsets.UTF_8));
    }

    private static String nineSlice(int border, boolean stretchInner) {
        return "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":100,\"height\":100,\"border\":" + border
                + (stretchInner ? ",\"stretch_inner\":true" : "") + "}}}";
    }

    public static String itemDefinition(String model) {
        JsonObject root = new JsonObject();
        JsonObject m = new JsonObject();
        m.addProperty("type", "minecraft:model");
        m.addProperty("model", model);
        root.add("model", m);
        return root.toString();
    }

    /** Zabarwienie (ARGB) kopii modelu widocznej tylko dla wlasciciela; rozpoznawane przez shader item.vsh. */
    // prawie biale, aby z shaderami (Iris), ktore pomijaja item.vsh, kopia nie byla zabarwiona
    public static final int OWN_COPY_TINT = 0xFFFEFFFD;

    /** Definicja przedmiotu z trybem "constant" - kolor wierzcholkow rgb(254, 255, 253) dla wlasnej kopii. */
    public static String tintedItemDefinition(String model) {
        JsonObject root = new JsonObject();
        JsonObject m = new JsonObject();
        m.addProperty("type", "minecraft:model");
        m.addProperty("model", model);
        JsonArray tints = new JsonArray();
        JsonObject tint = new JsonObject();
        tint.addProperty("type", "minecraft:constant");
        tint.addProperty("value", OWN_COPY_TINT);
        tints.add(tint);
        m.add("tints", tints);
        root.add("model", m);
        return root.toString();
    }

    public static String partItemModelKey(String modelId, int renderIndex) {
        return NS + ":mm_" + modelId + "_r" + renderIndex;
    }

    /** Klucz modelu przedmiotu dla wlasnej kopii modelu gracza (widocznej tylko dla niego, ukrywanej w 1. osobie). */
    public static String ownPartItemModelKey(String modelId, int renderIndex) {
        return NS + ":mmt_" + modelId + "_r" + renderIndex;
    }

    private static byte[] loadResource(String path) throws IOException {
        try (java.io.InputStream in = ResourcePackBuilder.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Brak zasobu " + path);
            return in.readAllBytes();
        }
    }

    public static String iconItemModelKey(String modelId) {
        return NS + ":icon_" + modelId;
    }

    /** Model pojedynczej grupy kostek czesci; wspolrzedne = kostka - pivot + shift, przyciete do [-16, 32]. */
    private static JsonObject buildPartModelJson(String modelId, ModelSpec spec, ModelSpec.Part part, float[] pivot, float[] shift, boolean tinted) {
        JsonObject root = baseModel(spec, modelId);
        JsonArray elements = new JsonArray();
        for (ModelSpec.Cube cube : part.cubes) {
            float[] off = new float[3];
            for (int k = 0; k < 3; k++) {
                float pv = pivot != null && k < pivot.length ? pivot[k] : 0f;
                // renderer przedmiotow (ItemDisplay/slot) odejmuje (8,8,8) od wspolrzednych modelu - kompensacja
                off[k] = -pv + (shift != null && k < shift.length ? shift[k] : 0f) + 8f;
            }
            // renderer ItemDisplay obraca przedmiot o 180 stopni wokol Y - geometrie obracamy z gory o 180,
            // dzieki czemu czesc wyglada dokladnie jak w Blockbench (takze przy osi obrotu poza srodkiem kostki)
            JsonObject eo = cubeElement(spec, cube, off, 1f, tinted, true);
            if (eo != null) elements.add(eo);
        }
        root.add("elements", elements);
        return root;
    }

    /** Ikona: caly model w ukladzie autorskim, wysrodkowany w (8,8,8) i zmieszczony w [-16, 32]. */
    private static JsonObject buildIconModelJson(String modelId, ModelSpec spec) {
        JsonObject root = baseModel(spec, modelId);
        float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (ModelSpec.Part p : spec.parts) {
            for (ModelSpec.Cube c : p.cubes) {
                for (int k = 0; k < 3; k++) {
                    min[k] = Math.min(min[k], Math.min(c.from[k], c.to[k]));
                    max[k] = Math.max(max[k], Math.max(c.from[k], c.to[k]));
                }
            }
        }
        float[] center = new float[3];
        float span = 1f;
        for (int k = 0; k < 3; k++) {
            boolean empty = min[k] > max[k];
            center[k] = empty ? 0f : (min[k] + max[k]) / 2f;
            if (!empty) span = Math.max(span, max[k] - min[k]);
        }
        float fs = span > 46f ? 46f / span : 1f;
        JsonArray elements = new JsonArray();
        for (ModelSpec.Part p : spec.parts) {
            for (ModelSpec.Cube c : p.cubes) {
                float[] off = new float[3];
                for (int k = 0; k < 3; k++) off[k] = 8f - center[k] * fs;
                JsonObject eo = cubeElement(spec, c, off, fs, false, false);
                if (eo != null) elements.add(eo);
            }
        }
        root.add("elements", elements);
        JsonObject display = new JsonObject();
        JsonObject gui = new JsonObject();
        JsonArray rot = new JsonArray();
        rot.add(30); rot.add(225); rot.add(0);
        JsonArray trans = new JsonArray();
        trans.add(0); trans.add(0); trans.add(0);
        JsonArray scale = new JsonArray();
        scale.add(0.55); scale.add(0.55); scale.add(0.55);
        gui.add("rotation", rot);
        gui.add("translation", trans);
        gui.add("scale", scale);
        display.add("gui", gui);
        root.add("display", display);
        return root;
    }

    private static JsonObject baseModel(ModelSpec spec, String modelId) {
        JsonObject root = new JsonObject();
        root.addProperty("ambientocclusion", false);
        JsonObject textures = new JsonObject();
        for (int t = 0; t < spec.textures.size(); t++) {
            textures.addProperty(String.valueOf(t), NS + ":item/" + NS + "/" + modelId + "_" + t);
        }
        if (!spec.textures.isEmpty()) {
            textures.addProperty("particle", NS + ":item/" + NS + "/" + modelId + "_0");
        }
        root.add("textures", textures);
        return root;
    }

    /**
     * Pojedynczy element modelu. Wspolrzedne wynikowe: coord * fs + off, przyciete do [-16, 32].
     * Gdy {@code tinted}, sciany dostaja tintindex 0 (potrzebny, by stalowe zabarwienie z definicji przedmiotu dzialalo).
     */
    private static JsonObject cubeElement(ModelSpec spec, ModelSpec.Cube cube, float[] off, float fs, boolean tinted, boolean rot180) {
        JsonObject eo = new JsonObject();
        float[] f = new float[3], t = new float[3];
        for (int k = 0; k < 3; k++) {
            float a = clamp(cube.from[k] * fs + off[k], LIMIT_LOW, LIMIT_HIGH);
            float b = clamp(cube.to[k] * fs + off[k], LIMIT_LOW, LIMIT_HIGH);
            if (rot180 && k != 1) {
                // obrot o 180 stopni wokol osi Y przechodzacej przez srodek modelu przedmiotu (8, *, 8)
                a = 16f - a;
                b = 16f - b;
            }
            f[k] = Math.min(a, b);
            t[k] = Math.max(a, b);
        }
        JsonArray from = new JsonArray(), to = new JsonArray();
        for (int k = 0; k < 3; k++) {
            from.add(ModelSpec.round(f[k]));
            to.add(ModelSpec.round(t[k]));
        }
        eo.add("from", from);
        eo.add("to", to);
        if (cube.rotation != null) {
            JsonObject ro = new JsonObject();
            JsonArray origin = new JsonArray();
            for (int k = 0; k < 3; k++) {
                float o = clamp(cube.rotation.origin[k] * fs + off[k], LIMIT_LOW, LIMIT_HIGH);
                if (rot180 && k != 1) o = 16f - o;
                origin.add(ModelSpec.round(o));
            }
            ro.add("origin", origin);
            ro.addProperty("axis", cube.rotation.axis);
            float angle = cube.rotation.angle;
            // obrot o 180 wokol Y zmienia znak katow wokol osi X i Z
            if (rot180 && !"y".equals(cube.rotation.axis)) angle = -angle;
            ro.addProperty("angle", ModelSpec.round(angle));
            ro.addProperty("rescale", false);
            eo.add("rotation", ro);
        }
        JsonObject faces = new JsonObject();
        for (Map.Entry<String, ModelSpec.Face> fe : cube.faces.entrySet()) {
            ModelSpec.Face fc = fe.getValue();
            if (fc.tex < 0 || fc.tex >= spec.textures.size()) continue;
            ModelSpec.Texture tex = spec.textures.get(fc.tex);
            if (tex.width <= 0 || tex.height <= 0) continue;
            JsonObject fo = new JsonObject();
            JsonArray uv = new JsonArray();
            uv.add(ModelSpec.round(clamp(fc.uv[0] / tex.width * 16f, 0, 16)));
            uv.add(ModelSpec.round(clamp(fc.uv[1] / tex.height * 16f, 0, 16)));
            uv.add(ModelSpec.round(clamp(fc.uv[2] / tex.width * 16f, 0, 16)));
            uv.add(ModelSpec.round(clamp(fc.uv[3] / tex.height * 16f, 0, 16)));
            fo.add("uv", uv);
            fo.addProperty("texture", "#" + fc.tex);
            if (tinted) fo.addProperty("tintindex", 0);
            String faceName = fe.getKey();
            int rot = Math.floorMod(fc.rotation, 360);
            if (rot180) {
                // sciany boczne zamieniaja sie miejscami, gorna i dolna obracaja teksture o 180
                switch (faceName) {
                    case "north" -> faceName = "south";
                    case "south" -> faceName = "north";
                    case "east" -> faceName = "west";
                    case "west" -> faceName = "east";
                    default -> rot = Math.floorMod(rot + 180, 360);
                }
            }
            if (rot == 90 || rot == 180 || rot == 270) fo.addProperty("rotation", rot);
            faces.add(faceName, fo);
        }
        if (faces.isEmpty()) return null;
        eo.add("faces", faces);
        return eo;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTimeLocal(LocalDateTime.of(2025, 1, 1, 0, 0));
        zip.putNextEntry(e);
        zip.write(data);
        zip.closeEntry();
    }
}
