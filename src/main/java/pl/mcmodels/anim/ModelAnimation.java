package pl.mcmodels.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Animacja z Blockbench (sekcja "animations" pliku .bbmodel) zapisana w ukladzie czesci modelu.
 * Wartosci klatek sa w konwencji Blockbench/Bedrock: obrot w stopniach (X i Y odwrocone przy
 * wyswietlaniu), przesuniecie w pikselach (X odwrocone), skala jako mnoznik.
 */
public final class ModelAnimation {
    /** Rozpoznawane rodzaje animacji (po nazwie). */
    public enum Kind {
        IDLE, WALK, RUN, SNEAK, SNEAK_WALK, ATTACK, SWIM, FLY, SIT,
        /** Jednorazowe: skok, obrazenia, smierc, przypadkowy gest w spoczynku. */
        JUMP, HURT, DEATH, FIDGET,
        /** Uruchamiana komenda /models emote. */
        EMOTE,
        /** Dowolna inna animacja zapetlona - gra stale (np. ogon, skrzydla). */
        LOOP
    }

    public String name = "animation";
    /** loop, once, hold */
    public String loop = "loop";
    /** Zastepuje nizsze animacje na czesciach, ktorymi rusza (jak "override" w Blockbench); false = dodaje sie do nich. */
    public boolean override;
    /** Dlugosc w sekundach. */
    public float length;
    public List<BoneTrack> bones = new ArrayList<>();

    public static final class BoneTrack {
        public String part;
        public Channel rotation;
        public Channel position;
        public Channel scale;
    }

    public static final class Channel {
        public final List<Key> keys = new ArrayList<>();

        public void sort() {
            keys.sort(Comparator.comparingDouble(k -> k.time));
        }

        public boolean isEmpty() {
            return keys.isEmpty();
        }
    }

    public static final class Key {
        public float time;
        public Molang.Value[] pre = new Molang.Value[3];
        public Molang.Value[] post; // null = jak pre
        /** linear, catmullrom, step, bezier */
        public String interp = "linear";

        Molang.Value[] out() {
            return post != null ? post : pre;
        }
    }

    /** Rodzaj animacji wyznaczony z nazwy (PL/EN); jednorazowa o nieznanej nazwie to emotka. */
    public Kind kind() {
        String full = baseName(name);
        if (full.startsWith("emote_") || full.startsWith("emotka_")) return Kind.EMOTE;
        // warianty tego samego rodzaju: "attack 1", "attack 2"
        String n = full.replaceAll("_?\\d+$", "");
        if (matches(n, "idle", "stand", "standing", "breath", "breathing", "spoczynek", "bezczynnosc", "stanie", "oddech")) return Kind.IDLE;
        if (matches(n, "walk", "walking", "move", "moving", "chod", "chodzenie", "ruch")) return Kind.WALK;
        if (matches(n, "run", "running", "sprint", "sprinting", "bieg", "bieganie")) return Kind.RUN;
        if (matches(n, "sneak_walk", "crouch_walk", "crouch_run", "skradanie_chod")) return Kind.SNEAK_WALK;
        if (matches(n, "sneak", "sneaking", "crouch", "crouching", "kucanie", "skradanie", "kuc")) return Kind.SNEAK;
        if (matches(n, "attack", "swing", "hit", "punch", "atak", "uderzenie", "cios", "zamach")) return Kind.ATTACK;
        if (matches(n, "swim", "swimming", "plywanie", "plyw")) return Kind.SWIM;
        if (matches(n, "fly", "flying", "glide", "gliding", "elytra", "latanie", "lot", "szybowanie")) return Kind.FLY;
        if (matches(n, "sit", "sitting", "ride", "riding", "siedzenie", "jazda", "siad")) return Kind.SIT;
        if (matches(n, "jump", "jumping", "skok")) return Kind.JUMP;
        if (matches(n, "hurt", "damage", "obrazenia")) return Kind.HURT;
        if (matches(n, "death", "die", "dying", "smierc")) return Kind.DEATH;
        if (matches(n, "fidget", "gest")) return Kind.FIDGET;
        if ("loop".equalsIgnoreCase(loop)) return Kind.LOOP;
        return Kind.EMOTE;
    }

    /** Nazwa emotki wpisywana w komendzie: "animation.santa.emote_dance" -> "dance". */
    public String emoteName() {
        return baseName(name).replaceFirst("^(emote|emotka)_", "");
    }

    private static boolean matches(String n, String... names) {
        for (String s : names) if (n.equals(s)) return true;
        return false;
    }

    /** "animation.smok.walk" -> "walk", "Chód" -> "chod". */
    public static String baseName(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT).replace('ł', 'l');
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        int dot = s.lastIndexOf('.');
        if (dot >= 0 && dot < s.length() - 1) s = s.substring(dot + 1);
        return s.replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    public float effectiveLength() {
        if (length > 0.0001f) return length;
        float max = 0f;
        for (BoneTrack b : bones) {
            for (Channel ch : new Channel[]{b.rotation, b.position, b.scale}) {
                if (ch == null) continue;
                for (Key k : ch.keys) max = Math.max(max, k.time);
            }
        }
        return max;
    }

    /** Czas animacji po uwzglednieniu trybu petli; -1 gdy jednorazowa animacja juz sie skonczyla. */
    public float wrapTime(float t) {
        float len = effectiveLength();
        if (len <= 0.0001f) return 0f;
        if ("loop".equalsIgnoreCase(loop)) {
            float r = t % len;
            return r < 0 ? r + len : r;
        }
        if ("hold".equalsIgnoreCase(loop)) return Math.min(t, len);
        return t > len ? -1f : t;
    }

    // ------------------------------------------------------------ probkowanie

    /** Wartosc kanalu w chwili t (wynik zapisywany do out[0..2]); false gdy kanal pusty. */
    public static boolean sample(Channel ch, float t, Molang.Ctx ctx, float[] out) {
        if (ch == null || ch.keys.isEmpty()) return false;
        List<Key> keys = ch.keys;
        int n = keys.size();
        if (n == 1 || t <= keys.get(0).time) {
            read(keys.get(0).pre, ctx, out);
            return true;
        }
        Key last = keys.get(n - 1);
        if (t >= last.time) {
            read(last.out(), ctx, out);
            return true;
        }
        int i = 0;
        while (i < n - 2 && keys.get(i + 1).time <= t) i++;
        Key before = keys.get(i), after = keys.get(i + 1);
        float span = after.time - before.time;
        float a = span <= 0f ? 1f : (t - before.time) / span;
        String ib = before.interp == null ? "linear" : before.interp;
        String ia = after.interp == null ? "linear" : after.interp;
        float[] b = new float[3], c = new float[3];
        read(before.out(), ctx, b);
        read(after.pre, ctx, c);
        if (ib.equals("step")) {
            System.arraycopy(b, 0, out, 0, 3);
        } else if (ib.equals("catmullrom") || ia.equals("catmullrom")) {
            float[] p0 = new float[3], p3 = new float[3];
            if (i > 0) read(keys.get(i - 1).out(), ctx, p0);
            else System.arraycopy(b, 0, p0, 0, 3);
            if (i + 2 < n) read(keys.get(i + 2).pre, ctx, p3);
            else System.arraycopy(c, 0, p3, 0, 3);
            for (int k = 0; k < 3; k++) out[k] = catmullRom(a, p0[k], b[k], c[k], p3[k]);
        } else {
            for (int k = 0; k < 3; k++) out[k] = b[k] + (c[k] - b[k]) * a;
        }
        return true;
    }

    private static void read(Molang.Value[] v, Molang.Ctx ctx, float[] out) {
        for (int k = 0; k < 3; k++) out[k] = v[k] == null ? 0f : v[k].get(ctx);
    }

    private static float catmullRom(float t, float p0, float p1, float p2, float p3) {
        float v0 = (p2 - p0) * 0.5f, v1 = (p3 - p1) * 0.5f;
        float t2 = t * t, t3 = t * t2;
        return (2 * p1 - 2 * p2 + v0 + v1) * t3 + (-3 * p1 + 3 * p2 - 2 * v0 - v1) * t2 + v0 * t + p1;
    }

    // ------------------------------------------------------------ zapis / odczyt (format wewnetrzny)

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("loop", loop);
        o.addProperty("length", length);
        if (override) o.addProperty("override", true);
        JsonArray arr = new JsonArray();
        for (BoneTrack b : bones) {
            JsonObject bo = new JsonObject();
            bo.addProperty("part", b.part);
            if (b.rotation != null) bo.add("rotation", channelJson(b.rotation));
            if (b.position != null) bo.add("position", channelJson(b.position));
            if (b.scale != null) bo.add("scale", channelJson(b.scale));
            arr.add(bo);
        }
        o.add("bones", arr);
        return o;
    }

    private static JsonArray channelJson(Channel ch) {
        JsonArray arr = new JsonArray();
        for (Key k : ch.keys) {
            JsonObject ko = new JsonObject();
            ko.addProperty("t", k.time);
            ko.add("v", valuesJson(k.pre));
            if (k.post != null) ko.add("post", valuesJson(k.post));
            if (k.interp != null && !k.interp.equals("linear")) ko.addProperty("i", k.interp);
            arr.add(ko);
        }
        return arr;
    }

    private static JsonArray valuesJson(Molang.Value[] v) {
        JsonArray a = new JsonArray();
        for (Molang.Value x : v) {
            if (x == null) a.add(0);
            else if (x.isConstant()) a.add(x.constant);
            else a.add(x.source);
        }
        return a;
    }

    public static ModelAnimation fromJson(JsonObject o) {
        ModelAnimation a = new ModelAnimation();
        a.name = o.has("name") ? o.get("name").getAsString() : "animation";
        a.loop = o.has("loop") ? o.get("loop").getAsString() : "loop";
        a.length = o.has("length") ? o.get("length").getAsFloat() : 0f;
        a.override = o.has("override") && o.get("override").getAsBoolean();
        if (o.has("bones") && o.get("bones").isJsonArray()) {
            for (JsonElement be : o.getAsJsonArray("bones")) {
                JsonObject bo = be.getAsJsonObject();
                BoneTrack b = new BoneTrack();
                b.part = bo.get("part").getAsString();
                b.rotation = channelFrom(bo, "rotation");
                b.position = channelFrom(bo, "position");
                b.scale = channelFrom(bo, "scale");
                a.bones.add(b);
            }
        }
        return a;
    }

    private static Channel channelFrom(JsonObject bo, String key) {
        if (!bo.has(key) || !bo.get(key).isJsonArray()) return null;
        Channel ch = new Channel();
        for (JsonElement ke : bo.getAsJsonArray(key)) {
            JsonObject ko = ke.getAsJsonObject();
            Key k = new Key();
            k.time = ko.get("t").getAsFloat();
            k.pre = valuesFrom(ko.getAsJsonArray("v"));
            if (ko.has("post")) k.post = valuesFrom(ko.getAsJsonArray("post"));
            k.interp = ko.has("i") ? ko.get("i").getAsString() : "linear";
            ch.keys.add(k);
        }
        ch.sort();
        return ch.isEmpty() ? null : ch;
    }

    private static Molang.Value[] valuesFrom(JsonArray arr) {
        Molang.Value[] v = new Molang.Value[3];
        for (int i = 0; i < 3; i++) {
            if (arr == null || i >= arr.size()) {
                v[i] = Molang.Value.of(0f);
                continue;
            }
            JsonElement e = arr.get(i);
            v[i] = valueFrom(e);
        }
        return v;
    }

    /** Liczba lub tekst (Molang) z JSON. */
    public static Molang.Value valueFrom(JsonElement e) {
        if (e == null || e.isJsonNull()) return Molang.Value.of(0f);
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isNumber()) return Molang.Value.of(p.getAsFloat());
            if (p.isBoolean()) return Molang.Value.of(p.getAsBoolean() ? 1f : 0f);
            return Molang.Value.parse(p.getAsString());
        }
        return Molang.Value.of(0f);
    }
}
