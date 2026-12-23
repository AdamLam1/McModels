package pl.mcmodels.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import pl.mcmodels.anim.ModelAnimation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Opis modelu 3D gracza w ukladzie wspolrzednych postaci (jak w Blockbench):
 * 1 jednostka = 1 piksel modelu = 1/16 bloku, Y w gore, przod postaci to -Z (polnoc),
 * +X to prawa strona postaci, stopy w (0,0,0).
 * Model sklada sie z czesci (kosmow), kazda czesc renderowana jest jako osobny ItemDisplay.
 */
public final class ModelSpec {
    public static final int FORMAT = 1;
    public static final String[] FACES = {"north", "south", "east", "west", "up", "down"};

    public String name = "";
    public float scale = 1f;
    /** Wielkosc przedmiotow w dloniach wzgledem zwyklej (duze modele trzymaja wieksze narzedzia). */
    public float itemScale = 1f;
    /** Wysokosc sylwetki (px) bez kolcow i ozdob, od ktorej zalezy wielkosc ruchow; 0 = najwyzsza kostka. */
    public float height;
    public List<Texture> textures = new ArrayList<>();
    public List<Part> parts = new ArrayList<>();
    /** Animacje z Blockbench (opcjonalne). */
    public List<ModelAnimation> animations = new ArrayList<>();
    /** Wlasne wymiary elementow zbroi (opcjonalne); bez nich zbroja dopasowuje sie sama. */
    public List<Armor> armor = new ArrayList<>();

    /** Element zbroi: polozenie na teksturze zbroi 64x32 (pudelko u, v, w x h x d i widoczny pas wierszy). */
    public enum ArmorPiece {
        HELMET(0, 0, 0, 8, 8, 8, 0, 8, false),
        CHEST(1, 16, 16, 8, 12, 4, 0, 12, false),
        ARM_RIGHT(1, 40, 16, 4, 12, 4, 0, 7, false),
        ARM_LEFT(1, 40, 16, 4, 12, 4, 0, 7, true),
        WAIST(2, 16, 16, 8, 12, 4, 7, 12, false),
        LEG_RIGHT(2, 0, 16, 4, 12, 4, 0, 9, false),
        LEG_LEFT(2, 0, 16, 4, 12, 4, 0, 9, true),
        BOOT_RIGHT(3, 0, 16, 4, 12, 4, 6, 12, false),
        BOOT_LEFT(3, 0, 16, 4, 12, 4, 6, 12, true),
        /** Skrzydla elytry; granice podaje sie dla skrzydla bez obrotu, zawieszonego za ramieniem. */
        WING_LEFT(1, 22, 0, 10, 20, 2, 0, 20, false),
        WING_RIGHT(1, 22, 0, 10, 20, 2, 0, 20, true);

        /** 0 = helm, 1 = napiersnik, 2 = spodnie, 3 = buty. */
        public final int slot;
        public final int u, v, w, h, d, rowFrom, rowTo;
        public final boolean mirror;

        ArmorPiece(int slot, int u, int v, int w, int h, int d, int rowFrom, int rowTo, boolean mirror) {
            this.slot = slot;
            this.u = u;
            this.v = v;
            this.w = w;
            this.h = h;
            this.d = d;
            this.rowFrom = rowFrom;
            this.rowTo = rowTo;
            this.mirror = mirror;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean wing() {
            return this == WING_LEFT || this == WING_RIGHT;
        }

        /** Spodnie maja w grze osobna teksture. */
        public boolean leggings() {
            return slot == 2;
        }
    }

    public static final class Armor {
        public ArmorPiece piece;
        /** Nazwa czesci modelu, z ktora element sie porusza. */
        public String part;
        public float[] from = {0, 0, 0};
        public float[] to = {0, 0, 0};
        /** Obrot elementu wokol jego srodka (stopnie x, y, z; kolejnosc ZYX); null = bez obrotu. */
        public float[] rotation;
    }

    public static final class Texture {
        public String name = "tex.png";
        public int width;
        public int height;
        public byte[] png;
    }

    public static final class Part {
        public String name = "part";
        public String parent; // nazwa czesci nadrzednej lub null
        /** head, body, arm_left, arm_right, leg_left, leg_right, item_left, item_right, static */
        public String role = "static";
        /** UUID grupy z Blockbench (tylko podczas importu, nie jest zapisywany). */
        public transient String uuid;
        public float[] pivot = {0, 0, 0};
        public float[] rotation = {0, 0, 0}; // rotacja spoczynkowa (stopnie, X/Y/Z)
        /** Czesc swieci: zawsze pelna jasnosc, niezaleznie od swiatla otoczenia (oczy, lampki, plomienie). */
        public boolean glow;
        /** Bezwladnosc luznej czesci (0 = sztywna, 1 = zwykla); NaN = wg nazwy (ogon, wlosy, peleryna...). */
        public float sway = Float.NaN;
        public List<Cube> cubes = new ArrayList<>();
    }

    public static final class Cube {
        public float[] from = {0, 0, 0};
        public float[] to = {16, 16, 16};
        public ElementRotation rotation; // opcjonalna rotacja elementu
        /** Kostka swieci w ciemnosci (np. krysztal na kamiennej rece), gdy cala czesc nie ma pola glow. */
        public boolean glow;

        public boolean rotated() {
            return rotation != null && (rotation.euler != null || rotation.angle != 0f);
        }

        public Map<String, Face> faces = new LinkedHashMap<>();
    }

    public static final class ElementRotation {
        public float[] origin = {0, 0, 0};
        public String axis = "y";
        public float angle;
        /** Dowolny obrot wokol trzech osi (stopnie x, y, z; kolejnosc ZYX jak w Blockbench); null = axis + angle. */
        public float[] euler;
    }

    public static final class Face {
        public int tex;
        /** Wspolrzedne UV w pikselach tekstury: [u1, v1, u2, v2]. */
        public float[] uv = {0, 0, 16, 16};
        public int rotation; // 0, 90, 180, 270
    }

    public Texture texture(int index) {
        return textures.get(index);
    }

    /** Wyznacza UV w stylu Minecraft "box UV" i dodaje wszystkie 6 scian. */
    public static void applyBoxUv(Cube cube, int tex, float u, float v) {
        float w = Math.abs(cube.to[0] - cube.from[0]);
        float h = Math.abs(cube.to[1] - cube.from[1]);
        float d = Math.abs(cube.to[2] - cube.from[2]);
        cube.faces.clear();
        cube.faces.put("east", face(tex, u, v + d, u + d, v + d + h));
        cube.faces.put("north", face(tex, u + d, v + d, u + d + w, v + d + h));
        cube.faces.put("west", face(tex, u + d + w, v + d, u + 2 * d + w, v + d + h));
        cube.faces.put("south", face(tex, u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h));
        cube.faces.put("up", face(tex, u + d, v, u + d + w, v + d));
        cube.faces.put("down", face(tex, u + d + w, v, u + d + 2 * w, v + d));
    }

    private static Face face(int tex, float u1, float v1, float u2, float v2) {
        Face f = new Face();
        f.tex = tex;
        f.uv = new float[]{u1, v1, u2, v2};
        return f;
    }

    // ---------------------------------------------------------------- codec

    public static String toJson(ModelSpec spec) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("name", spec.name);
        root.addProperty("scale", spec.scale);
        if (spec.height > 0f) root.addProperty("height", spec.height);
        if (spec.itemScale != 1f) root.addProperty("item_scale", spec.itemScale);
        JsonArray texs = new JsonArray();
        for (Texture t : spec.textures) {
            JsonObject o = new JsonObject();
            o.addProperty("name", t.name);
            o.addProperty("width", t.width);
            o.addProperty("height", t.height);
            texs.add(o);
        }
        root.add("textures", texs);
        JsonArray parts = new JsonArray();
        for (Part p : spec.parts) {
            JsonObject po = new JsonObject();
            po.addProperty("name", p.name);
            if (p.parent != null) po.addProperty("parent", p.parent);
            po.addProperty("role", p.role);
            po.add("pivot", floats(p.pivot));
            po.add("rotation", floats(p.rotation));
            if (p.glow) po.addProperty("glow", true);
            if (!Float.isNaN(p.sway)) po.addProperty("sway", p.sway);
            JsonArray cubes = new JsonArray();
            for (Cube c : p.cubes) {
                JsonObject co = new JsonObject();
                co.add("from", floats(c.from));
                co.add("to", floats(c.to));
                if (c.rotation != null) {
                    JsonObject ro = new JsonObject();
                    ro.add("origin", floats(c.rotation.origin));
                    if (c.rotation.euler != null) ro.add("euler", floats(c.rotation.euler));
                    else {
                        ro.addProperty("axis", c.rotation.axis);
                        ro.addProperty("angle", c.rotation.angle);
                    }
                    co.add("rotation", ro);
                }
                if (c.glow) co.addProperty("glow", true);
                JsonObject faces = new JsonObject();
                for (Map.Entry<String, Face> e : c.faces.entrySet()) {
                    Face f = e.getValue();
                    JsonObject fo = new JsonObject();
                    fo.addProperty("tex", f.tex);
                    fo.add("uv", floats(f.uv));
                    if (f.rotation != 0) fo.addProperty("rotation", f.rotation);
                    faces.add(e.getKey(), fo);
                }
                co.add("faces", faces);
                cubes.add(co);
            }
            po.add("cubes", cubes);
            parts.add(po);
        }
        root.add("parts", parts);
        if (!spec.armor.isEmpty()) {
            JsonArray armor = new JsonArray();
            for (Armor a : spec.armor) {
                JsonObject o = new JsonObject();
                o.addProperty("piece", a.piece.key());
                o.addProperty("part", a.part);
                o.add("from", floats(a.from));
                o.add("to", floats(a.to));
                if (a.rotation != null) o.add("rotation", floats(a.rotation));
                armor.add(o);
            }
            root.add("armor", armor);
        }
        if (!spec.animations.isEmpty()) {
            JsonArray anims = new JsonArray();
            for (ModelAnimation a : spec.animations) anims.add(a.toJson());
            root.add("animations", anims);
        }
        return root.toString();
    }

    public static ModelSpec fromJson(String json) {
        JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        ModelSpec spec = new ModelSpec();
        spec.name = str(root, "name", "Model");
        spec.scale = clamp(num(root, "scale", 1f), 0.25f, 4f);
        spec.height = num(root, "height", 0f);
        spec.itemScale = clamp(num(root, "item_scale", 1f), 0.25f, 4f);
        if (root.has("textures")) {
            for (JsonElement el : root.getAsJsonArray("textures")) {
                JsonObject o = el.getAsJsonObject();
                Texture t = new Texture();
                t.name = str(o, "name", "tex.png");
                t.width = (int) o.get("width").getAsFloat();
                t.height = (int) o.get("height").getAsFloat();
                spec.textures.add(t);
            }
        }
        if (root.has("parts")) {
            for (JsonElement el : root.getAsJsonArray("parts")) {
                JsonObject po = el.getAsJsonObject();
                Part p = new Part();
                p.name = str(po, "name", "part");
                p.parent = po.has("parent") && !po.get("parent").isJsonNull() ? po.get("parent").getAsString() : null;
                p.role = str(po, "role", "static");
                p.pivot = floats(po.getAsJsonArray("pivot"), 3);
                p.rotation = floats(po.getAsJsonArray("rotation"), 3);
                p.glow = po.has("glow") && po.get("glow").isJsonPrimitive() && po.get("glow").getAsBoolean();
                if (po.has("sway")) p.sway = clamp(num(po, "sway", 0f), 0f, 3f);
                for (JsonElement ce : po.getAsJsonArray("cubes")) {
                    JsonObject co = ce.getAsJsonObject();
                    Cube c = new Cube();
                    c.from = floats(co.getAsJsonArray("from"), 3);
                    c.to = floats(co.getAsJsonArray("to"), 3);
                    if (co.has("rotation")) {
                        JsonObject ro = co.getAsJsonObject("rotation");
                        ElementRotation r = new ElementRotation();
                        r.origin = floats(ro.getAsJsonArray("origin"), 3);
                        r.axis = str(ro, "axis", "y");
                        r.angle = num(ro, "angle", 0);
                        if (ro.has("euler")) r.euler = floats(ro.getAsJsonArray("euler"), 3);
                        c.rotation = r;
                    }
                    c.glow = co.has("glow") && co.get("glow").getAsBoolean();
                    JsonObject faces = co.getAsJsonObject("faces");
                    for (String fn : FACES) {
                        if (!faces.has(fn)) continue;
                        JsonObject fo = faces.getAsJsonObject(fn);
                        Face f = new Face();
                        f.tex = fo.has("tex") ? fo.get("tex").getAsInt() : 0;
                        f.uv = floats(fo.getAsJsonArray("uv"), 4);
                        f.rotation = fo.has("rotation") ? fo.get("rotation").getAsInt() : 0;
                        c.faces.put(fn, f);
                    }
                    p.cubes.add(c);
                }
                spec.parts.add(p);
            }
        }
        if (root.has("armor") && root.get("armor").isJsonArray()) {
            for (JsonElement ae : root.getAsJsonArray("armor")) {
                try {
                    JsonObject o = ae.getAsJsonObject();
                    Armor a = new Armor();
                    a.piece = ArmorPiece.valueOf(str(o, "piece", "").toUpperCase(Locale.ROOT));
                    a.part = str(o, "part", "");
                    a.from = floats(o.getAsJsonArray("from"), 3);
                    a.to = floats(o.getAsJsonArray("to"), 3);
                    if (o.has("rotation")) a.rotation = floats(o.getAsJsonArray("rotation"), 3);
                    spec.armor.add(a);
                } catch (RuntimeException ignored) {
                    // uszkodzony wpis - element dopasuje sie automatycznie
                }
            }
        }
        if (root.has("animations") && root.get("animations").isJsonArray()) {
            for (JsonElement ae : root.getAsJsonArray("animations")) {
                try {
                    spec.animations.add(ModelAnimation.fromJson(ae.getAsJsonObject()));
                } catch (RuntimeException ignored) {
                    // uszkodzona animacja nie blokuje wczytania modelu
                }
            }
        }
        return spec;
    }

    public static JsonArray floats(float[] a) {
        JsonArray arr = new JsonArray();
        for (float f : a) arr.add(round(f));
        return arr;
    }

    public static float round(float f) {
        return Math.round(f * 10000f) / 10000f;
    }

    public static float[] floats(JsonArray arr, int n) {
        float[] out = new float[n];
        if (arr == null) return out;
        for (int i = 0; i < n && i < arr.size(); i++) out[i] = arr.get(i).getAsFloat();
        return out;
    }

    public static String str(JsonObject o, String key, String def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : def;
    }

    public static float num(JsonObject o, String key, float def) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsFloat() : def;
    }

    public static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    public String role(String partName) {
        for (Part p : parts) if (p.name.equals(partName)) return p.role.toLowerCase(Locale.ROOT);
        return "static";
    }
}
