package pl.mcmodels.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.key.Key;
import pl.mcmodels.catalog.ModelSpec;
import pl.mcmodels.catalog.ModelSpec.ArmorPiece;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Modele zbroi w paczce zasobow: szescian 16x16x16 px na kazdy element i material. Tekstury pochodza z gry gracza
 * (assets/minecraft/textures/entity/equipment), wiec paczka ich nie kopiuje, a zbroja pasuje do paczki tekstur gracza.
 */
public final class ArmorPack {
    /** Materialy = nazwy wygladu zbroi w grze (equippable asset_id). */
    public static final List<String> MATERIALS = List.of(
            "leather", "chainmail", "iron", "gold", "copper", "diamond", "netherite", "turtle_scute");
    /** Elytra: osobna tekstura i dwa skrzydla zamiast napiersnika. */
    public static final String ELYTRA = "elytra";
    /** Wzory ozdob zbroi; ich tekstury w grze sa szare, a kolor materialu nadaje zabarwienie. */
    public static final List<String> TRIMS = List.of("bolt", "coast", "dune", "eye", "flow", "host", "raiser", "rib", "sentry",
            "shaper", "silence", "snout", "spire", "tide", "vex", "ward", "wayfinder", "wild");
    /** Kolory zabarwienia dobrane do palet gry; "_darker" = ozdoba z tego samego materialu co zbroja. */
    private static final Map<String, Integer> TRIM_COLORS = Map.ofEntries(
            Map.entry("amethyst", 0xC783FF), Map.entry("copper", 0xFA8662), Map.entry("copper_darker", 0x904833),
            Map.entry("diamond", 0x8CFFFF), Map.entry("diamond_darker", 0x0ED3D0), Map.entry("emerald", 0x3DFF7E),
            Map.entry("gold", 0xFFC234), Map.entry("gold_darker", 0xF0982A), Map.entry("iron", 0xF7FFFF),
            Map.entry("iron_darker", 0xB5C3C4), Map.entry("lapis", 0x3472C5), Map.entry("netherite", 0x5C5356),
            Map.entry("netherite_darker", 0x3B3031), Map.entry("quartz", 0xFFFFFF), Map.entry("redstone", 0xFC2609),
            Map.entry("resin", 0xFFA02C));
    /** Wyglad zbroi bez zadnej warstwy: nic nie rysuje na postaci. */
    public static final Key HIDDEN_ASSET = Key.key("mcmodels", "hidden");
    public static final int DEFAULT_LEATHER = 0xA06540;

    /** Kolor skory we wlasnej kopii ma w dolnych 4 bitach skladowych znacznik rozpoznawany przez item.vsh. */
    private static final int OWN_MARK = 0x0D060B;

    private ArmorPack() {}

    public static int ownLeatherColor(int rgb) {
        return (rgb & 0xF0F0F0) | OWN_MARK;
    }

    public static boolean available(String material, ArmorPiece piece) {
        if (material.equals(ELYTRA) || piece.wing()) return material.equals(ELYTRA) && piece.wing();
        return MATERIALS.contains(material) && (!material.equals("turtle_scute") || piece == ArmorPiece.HELMET);
    }

    /** Kolor ozdoby z danego materialu na danej zbroi; nieznany material (z innej paczki) = jasnoszary. */
    public static int trimColor(String trimMaterial, String armorMaterial) {
        Integer own = trimMaterial.equals(armorMaterial) ? TRIM_COLORS.get(trimMaterial + "_darker") : null;
        return own != null ? own : TRIM_COLORS.getOrDefault(trimMaterial, 0xE0E0E0);
    }

    public static String itemModel(String material, ArmorPiece piece, boolean own) {
        return (own ? "armort_" : "armor_") + material + "_" + piece.key();
    }

    /** Pliki paczki: sciezka -> JSON. */
    static Map<String, String> files() {
        Map<String, String> out = new TreeMap<>();
        JsonArray sources = new JsonArray();
        List<String> all = new java.util.ArrayList<>(MATERIALS);
        all.add(ELYTRA);
        for (String material : all) {
            for (boolean legs : new boolean[]{false, true}) {
                if (legs && (material.equals("turtle_scute") || material.equals(ELYTRA))) continue;
                sources.add(atlasSource(texture(material, legs)));
                if (material.equals("leather")) sources.add(atlasSource(texture("leather_overlay", legs)));
            }
            for (ArmorPiece piece : ArmorPiece.values()) {
                if (!available(material, piece)) continue;
                boolean leather = material.equals("leather");
                String path = material + "_" + piece.key();
                out.put("assets/mcmodels/models/armor/" + path + ".json", model(material, piece, leather).toString());
                for (boolean own : new boolean[]{false, true}) {
                    out.put("assets/mcmodels/items/" + itemModel(material, piece, own) + ".json",
                            definition("mcmodels:armor/" + path, leather, own).toString());
                }
            }
        }
        for (String trim : TRIMS) {
            String name = "trim_" + trim;
            for (boolean legs : new boolean[]{false, true}) sources.add(atlasSource(texture(name, legs)));
            for (ArmorPiece piece : ArmorPiece.values()) {
                if (piece.wing()) continue;
                String path = name + "_" + piece.key();
                out.put("assets/mcmodels/models/armor/" + path + ".json", model(name, piece, false).toString());
                for (boolean own : new boolean[]{false, true}) {
                    out.put("assets/mcmodels/items/" + itemModel(name, piece, own) + ".json",
                            definition("mcmodels:armor/" + path, true, own).toString());
                }
            }
        }
        JsonObject atlas = new JsonObject();
        atlas.add("sources", sources);
        // atlasy z paczek sa laczone z atlasem gry
        out.put("assets/minecraft/atlases/items.json", atlas.toString());
        out.put("assets/mcmodels/equipment/hidden.json", "{\"layers\":{}}");
        return out;
    }

    private static String texture(String name, boolean legs) {
        if (name.equals(ELYTRA)) return "minecraft:entity/equipment/wings/elytra";
        if (name.startsWith("trim_")) return "minecraft:trims/entity/" + (legs ? "humanoid_leggings/" : "humanoid/") + name.substring(5);
        return "minecraft:entity/equipment/" + (legs ? "humanoid_leggings/" : "humanoid/") + name;
    }

    private static JsonObject atlasSource(String texture) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:single");
        o.addProperty("resource", texture);
        return o;
    }

    private static JsonObject definition(String model, boolean leather, boolean own) {
        JsonArray tints = new JsonArray();
        JsonObject first = new JsonObject();
        if (leather) {
            first.addProperty("type", "minecraft:dye");
            first.addProperty("default", 0xFF000000 | (own ? ownLeatherColor(DEFAULT_LEATHER) : DEFAULT_LEATHER));
        } else {
            first = constant(own);
        }
        tints.add(first);
        tints.add(constant(own));
        JsonObject m = new JsonObject();
        m.addProperty("type", "minecraft:model");
        m.addProperty("model", model);
        m.add("tints", tints);
        JsonObject root = new JsonObject();
        root.add("model", m);
        return root;
    }

    private static JsonObject constant(boolean own) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:constant");
        o.addProperty("value", own ? ResourcePackBuilder.OWN_COPY_TINT : 0xFFFFFFFF);
        return o;
    }

    private static JsonObject model(String material, ArmorPiece piece, boolean leather) {
        JsonObject root = new JsonObject();
        root.addProperty("ambientocclusion", false);
        JsonObject tex = new JsonObject();
        boolean legs = piece.leggings();
        tex.addProperty("0", texture(material, legs));
        tex.addProperty("particle", texture(material, legs));
        if (leather) tex.addProperty("1", texture("leather_overlay", legs));
        root.add("textures", tex);
        JsonArray elements = new JsonArray();
        // ozdoba lezy tuz nad zbroja (i nad druga warstwa skory)
        addElements(elements, piece, 0, material.startsWith("trim_") ? 0.08f : 0f);
        if (leather) addElements(elements, piece, 1, 0.03f);
        root.add("elements", elements);
        return root;
    }

    /** Pudelko zbroi; jak w grze widac tez jej wnetrze, wiec kazda sciana ma cienka kopie zwrocona do srodka. */
    private static void addElements(JsonArray out, ArmorPiece piece, int layer, float grow) {
        JsonObject box = element(piece, layer, grow);
        out.add(box);
        JsonObject faces = box.getAsJsonObject("faces");
        float lo = -grow, hi = 16f + grow;
        for (String name : faces.keySet()) {
            float[] a = {lo, lo, lo}, b = {hi, hi, hi};
            int axis = switch (name) {
                case "east", "west" -> 0;
                case "up", "down" -> 1;
                default -> 2;
            };
            boolean high = name.equals("east") || name.equals("up") || name.equals("south");
            a[axis] = b[axis] = high ? hi : lo;
            String back = switch (name) {
                case "east" -> "west";
                case "west" -> "east";
                case "up" -> "down";
                case "down" -> "up";
                case "north" -> "south";
                default -> "north";
            };
            JsonObject face = faces.getAsJsonObject(name).deepCopy();
            JsonArray uv = face.getAsJsonArray("uv");
            JsonArray turned = new JsonArray();
            // ta sama tekstura ogladana od tylu: boki odbite w poziomie, gora i dol w pionie
            for (int i : axis == 1 ? new int[]{0, 3, 2, 1} : new int[]{2, 1, 0, 3}) turned.add(uv.get(i));
            face.add("uv", turned);
            JsonObject inner = new JsonObject();
            inner.add(back, face);
            JsonObject o = new JsonObject();
            o.add("from", ModelSpec.floats(a));
            o.add("to", ModelSpec.floats(b));
            o.add("faces", inner);
            out.add(o);
        }
    }

    private static JsonObject element(ArmorPiece p, int layer, float grow) {
        // uklad UV jak w pudelkach modelu gracza (tekstura 64x32); z bokow brany jest tylko widoczny pas wierszy
        float u = p.u, v = p.v, w = p.w, d = p.d, r0 = v + d + p.rowFrom, r1 = v + d + p.rowTo;
        Map<String, float[]> uv = new LinkedHashMap<>();
        // uklad modelu: +X = prawa strona postaci, przod = -Z
        uv.put("east", new float[]{u, r0, u + d, r1});
        uv.put("north", new float[]{u + d, r0, u + d + w, r1});
        uv.put("west", new float[]{u + d + w, r0, u + 2 * d + w, r1});
        uv.put("south", new float[]{u + 2 * d + w, r0, u + 2 * d + 2 * w, r1});
        if (p.rowFrom == 0) uv.put("up", new float[]{u + d, v, u + d + w, v + d});
        if (p.rowTo == p.h) uv.put("down", new float[]{u + d + w, v, u + d + 2 * w, v + d});
        JsonObject faces = new JsonObject();
        for (Map.Entry<String, float[]> e : uv.entrySet()) {
            String name = e.getKey();
            float[] t = e.getValue().clone();
            if (p.mirror) {
                // lewa konczyna to odbicie prawej
                if (name.equals("east")) t = uv.get("west").clone();
                else if (name.equals("west")) t = uv.get("east").clone();
                float x = t[0];
                t[0] = t[2];
                t[2] = x;
            }
            JsonObject f = new JsonObject();
            f.add("uv", ModelSpec.floats(new float[]{t[0] / 4f, t[1] / 2f, t[2] / 4f, t[3] / 2f}));
            f.addProperty("texture", "#" + layer);
            f.addProperty("tintindex", layer);
            // renderer ItemDisplay obraca model o 180 stopni wokol Y (patrz ResourcePackBuilder#cubeElement)
            switch (name) {
                case "north" -> name = "south";
                case "south" -> name = "north";
                case "east" -> name = "west";
                case "west" -> name = "east";
                // gora i dol: w ukladzie tekstur gry przod postaci lezy przy wiekszym v
                case "down" -> f.add("uv", ModelSpec.floats(new float[]{t[0] / 4f, t[3] / 2f, t[2] / 4f, t[1] / 2f}));
                default -> { }
            }
            faces.add(name, f);
        }
        JsonObject o = new JsonObject();
        o.add("from", ModelSpec.floats(new float[]{-grow, -grow, -grow}));
        o.add("to", ModelSpec.floats(new float[]{16f + grow, 16f + grow, 16f + grow}));
        o.add("faces", faces);
        return o;
    }
}
