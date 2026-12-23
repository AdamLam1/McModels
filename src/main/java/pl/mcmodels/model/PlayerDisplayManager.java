package pl.mcmodels.model;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.ItemDisplay.ItemDisplayTransform;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MainHand;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import pl.mcmodels.McModelsPlugin;
import pl.mcmodels.anim.ModelAnimation;
import pl.mcmodels.anim.Molang;
import pl.mcmodels.catalog.CatalogManager;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.ModelSpec;
import pl.mcmodels.catalog.Skin;
import pl.mcmodels.config.Settings;
import pl.mcmodels.pack.ResourcePackBuilder;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Renderuje wyglad graczy (modele 3D oraz skorki 2D) przy uzyciu encji ItemDisplay
 * (jedna na czesc modelu), animuje je jak postac gracza w Minecrafcie (chod, glowa, kucanie,
 * zamach reki, pozy przedmiotow, plywanie, lot na elytrze, siedzenie, spanie) oraz odtwarza
 * animacje z Blockbench. Dodatkowo wyswietla przedmioty trzymane w dloniach modelu oraz nick.
 *
 * <p>Uklad wspolrzednych modelu jest taki jak w Blockbench: 1 jednostka = 1 piksel, Y w gore,
 * przod postaci to -Z, prawa strona postaci to +X. Katy animacji liczone sa wzorami z modelu
 * gracza Minecrafta (HumanoidModel) i przeliczane do tego ukladu.</p>
 */
public final class PlayerDisplayManager {
    /** Skala: 32 px modelu = 1.8 bloku. */
    private static final float HEIGHT_FACTOR = 0.9f;
    private static final float DEG = (float) (Math.PI / 180.0);
    private static final float PI = (float) Math.PI;
    private static final int VISIBILITY_INTERVAL = 10;
    private static final int RANGE_HYSTERESIS = 8;
    /** Najnizsza wysokosc dloni z przedmiotem (px nad ziemia). */
    private static final float HOLD_HEIGHT = 12.5f;
    /** Reka dluzsza niz ta (px) jest unoszona, gdy trzyma przedmiot. */
    private static final float LONG_ARM = 14f;
    /** Jaka czesc stalego uniesienia reki z animacji zostaje, gdy reka trzyma przedmiot. */
    private static final float HOLD_LOOP = 0.35f;
    /** Co ile tickow ponawiac ukrycie zwyklej zbroi u wlasciciela (gra moze ja przywrocic, odswiezajac ekwipunek). */
    private static final int ARMOR_RESEND = 20;

    // role czesci (indeksy tablic katow 0..5)
    private static final int HEAD = 0, BODY = 1, ARM_R = 2, ARM_L = 3, LEG_R = 4, LEG_L = 5, ITEM_R = 6, ITEM_L = 7, STATIC = 8;

    /** Obrot przedmiotu wzgledem dloni (jak w ItemInHandLayer, po uwzglednieniu obrotu renderera ItemDisplay). */
    private static final Quaternionf ITEM_ROT = new Quaternionf().rotationZ(PI).rotateX(-PI / 2f);

    private final McModelsPlugin plugin;
    private final Settings settings;
    private final CatalogManager catalog;

    private final Map<UUID, ActiveModel> active = new HashMap<>();
    /** Widz -> (id encji -> encja) ukryte przez plugin (oryginalne postacie graczy). */
    private final Map<UUID, Map<Integer, Entity>> hiddenByViewer = new HashMap<>();
    /** Widz -> (id encji -> encja) pokazane przez plugin (encje modeli sa domyslnie niewidoczne). */
    private final Map<UUID, Map<Integer, Entity>> shownByViewer = new HashMap<>();
    /** Widz -> gracze z modelem w zasiegu aktualizacji (z histereza). */
    private final Map<UUID, Set<UUID>> inRange = new HashMap<>();
    /** Gracze, ktorym ukryto ich wlasne cialo (tylko klientowo), bo widza swoj model 3D. */
    private final Set<UUID> selfHidden = new HashSet<>();
    /** Ostatnio widziane flagi encji ukrytego wlasciciela; zmiana = serwer nadpisal ukrycie u klienta. */
    private final Map<UUID, Integer> selfFlags = new HashMap<>();
    private final Set<UUID> selfResend = new HashSet<>();
    private final Map<UUID, Long> lastRespawn = new HashMap<>();
    /** Wlasciciele, ktorym ukryto zwykla zbroje (tylko u nich), bo widza ja na swoim modelu. */
    private final Map<UUID, HiddenArmor> armorHidden = new HashMap<>();
    /** Znacznik kopii zbroi bez wygladu wyslanej do klienta wlasciciela. */
    private final NamespacedKey armorMark;
    private long ticks;
    private final BodyMask mask = new BodyMask();

    public PlayerDisplayManager(McModelsPlugin plugin, Settings settings, CatalogManager catalog) {
        this.plugin = plugin;
        this.settings = settings;
        this.catalog = catalog;
        this.armorMark = new NamespacedKey(plugin, "hidden_armor");
    }

    // ------------------------------------------------------------ szkielet modelu

    /** @param roles role czesci (0..5), ktorymi rusza animacja; kodowy ruch tych czesci jest wtedy wylaczany */
    /** @param stride dlugosc kroku (px na jeden pelny cykl animacji chodu) albo 0, gdy animacja nie rusza stopami */
    private record AnimEntry(ModelAnimation anim, ModelAnimation.Kind kind, int[] partIdx, boolean[] roles, float stride) {}

    /** Trwajaca animacja jednorazowa (atak, skok, obrazenia, smierc, gest, emotka). */
    private static final class Play {
        AnimEntry entry;
        float time;
        /** Wygaszanie po przerwaniu: 1 = gra w pelni, 0 = koniec. */
        float fade = 1f;
        boolean stopping;

        void start(AnimEntry e) {
            entry = e;
            time = 0f;
            fade = 1f;
            stopping = false;
        }

        boolean active() {
            return entry != null;
        }

        /** Plynne wejscie i zejscie animacji, ktora zastepuje inne. */
        float weight() {
            if (!entry.anim().override) return 1f;
            float w = Math.min(1f, (time + 0.05f) / FADE);
            if ("once".equalsIgnoreCase(entry.anim().loop)) w = Math.min(w, (entry.anim().effectiveLength() - time) / FADE);
            return Math.max(0f, w) * fade;
        }

        void advance(float dt) {
            if (entry == null) return;
            time += dt;
            if (stopping) fade -= dt / FADE;
            if (fade <= 0f || entry.anim().wrapTime(time) < 0f) entry = null;
        }
    }

    /** Czas przejscia miedzy animacjami (s). */
    private static final float FADE = 0.15f;

    /** Niezmienne dane szkieletu wyznaczane raz dla modelu. */
    private static final class Rig {
        final ModelSpec spec;
        final int n;
        final int[] parent;
        final int[] role;
        final int[] order;
        final float[][] pivot;
        final float[][] rest;
        final float[] topY;
        final int body, head, armR, armL, itemR, itemL;
        final float topPx, h;
        final float[] handR, handL;
        /** 1 = czesc prawej reki (z potomkami), 2 = lewej, 0 = inna. */
        final int[] armSide;
        /** Punkt chwytu przedmiotu w ukladzie modelu (grupa item_* albo koniec reki); null = brak reki. */
        final float[] gripR, gripL;
        /** O ile (radiany) uniesc reke trzymajaca przedmiot, zeby przy dlugich rekach nie wlokl sie po ziemi. */
        final float liftR, liftL;
        /** Jaka czesc skretu rak do srodka z pozy gracza wystarcza, zeby dlugie rece spotkaly sie przed tulowiem, a nie za nim. */
        final float cross;
        final List<ArmorFit.Fitted> armor;
        /** Granice helmu na glowie (px) albo null. */
        final float[] headBox;
        /** Czesci chowane, gdy gracz ma elytre. */
        final boolean[] cape;
        final List<AnimEntry> anims = new ArrayList<>();
        final java.util.EnumMap<ModelAnimation.Kind, List<AnimEntry>> byKind = new java.util.EnumMap<>(ModelAnimation.Kind.class);
        /** Nogi, ich potomkowie i przodkowie: w marszu atak ich nie rusza, zeby postac nie slizgala sie po ziemi. */
        final boolean[] lower;
        /** Nogi z potomkami. */
        final boolean[] leg;
        /** Granice kostek czesci, w ktore mozna trafic (px, uklad czesci); null = nie trafia sie w nia (blask, wlosy). */
        final float[][] hitBox;
        /** Najdalszy punkt sylwetki od osi postaci (px, w poziomie). */
        final float reach;
        final Sway sway;

        Rig(ModelSpec spec) {
            this.spec = spec;
            n = spec.parts.size();
            parent = new int[n];
            role = new int[n];
            pivot = new float[n][];
            rest = new float[n][];
            topY = new float[n];
            Map<String, Integer> index = new HashMap<>();
            for (int i = 0; i < n; i++) index.putIfAbsent(spec.parts.get(i).name, i);
            int[] rawRole = new int[n];
            float top = 1f;
            for (int i = 0; i < n; i++) {
                ModelSpec.Part p = spec.parts.get(i);
                Integer pi = p.parent == null ? null : index.get(p.parent);
                parent[i] = pi == null || pi == i ? -1 : pi;
                rawRole[i] = roleCode(p.role);
                pivot[i] = p.pivot == null || p.pivot.length < 3 ? new float[3] : p.pivot;
                rest[i] = p.rotation == null || p.rotation.length < 3 ? new float[3] : p.rotation;
                float ty = -Float.MAX_VALUE;
                for (ModelSpec.Cube c : p.cubes) {
                    ty = Math.max(ty, Math.max(c.from[1], c.to[1]));
                    top = Math.max(top, Math.max(c.from[1], c.to[1]));
                }
                topY[i] = ty == -Float.MAX_VALUE ? pivot[i][1] : ty;
            }
            // ochrona przed cyklami w hierarchii
            for (int i = 0; i < n; i++) {
                int cur = parent[i], steps = 0;
                while (cur >= 0 && steps <= n) {
                    cur = parent[cur];
                    steps++;
                }
                if (steps > n) parent[i] = -1;
            }
            // czesc konczyny zagniezdzona w czesci o tej samej roli (np. przedramie w ramieniu) porusza sie z rodzicem
            for (int i = 0; i < n; i++) {
                int r = rawRole[i];
                role[i] = r;
                if (r <= LEG_L || r == ITEM_R || r == ITEM_L) {
                    for (int a = parent[i]; a >= 0; a = parent[a]) {
                        if (rawRole[a] == r) {
                            role[i] = STATIC;
                            break;
                        }
                    }
                }
            }
            // kolejnosc: rodzice przed dziecmi
            order = new int[n];
            boolean[] done = new boolean[n];
            int[] pos = {0};
            for (int i = 0; i < n; i++) visit(i, done, pos);
            topPx = top;
            h = Math.max(0.25f, Math.min(8f, (spec.height > 0f ? spec.height : top) / 32f));
            body = find(BODY, true);
            head = find(HEAD, false);
            armR = find(ARM_R, false);
            armL = find(ARM_L, false);
            itemR = find(ITEM_R, false);
            itemL = find(ITEM_L, false);
            handR = handAnchor(armR, 1f);
            handL = handAnchor(armL, -1f);
            armSide = new int[n];
            for (int i = 0; i < n; i++) {
                for (int a = i; a >= 0; a = parent[a]) {
                    int r = role[a];
                    if (r == ARM_R) { armSide[i] = 1; break; }
                    if (r == ARM_L) { armSide[i] = 2; break; }
                    if (r == HEAD || r == BODY || r == LEG_R || r == LEG_L) break;
                }
            }
            gripR = armR < 0 ? null : (itemR >= 0 ? pivot[itemR] : handR);
            gripL = armL < 0 ? null : (itemL >= 0 ? pivot[itemL] : handL);
            cross = Math.min(crossing(armR, gripR), crossing(armL, gripL));
            liftR = holdLift(armR, gripR);
            liftL = holdLift(armL, gripL);
            cape = new boolean[n];
            for (int i : order) {
                String name = spec.parts.get(i).name.toLowerCase(java.util.Locale.ROOT);
                cape[i] = name.contains("cape") || name.contains("peleryna") || parent[i] >= 0 && cape[parent[i]];
            }
            armor = ArmorFit.fit(spec, head, body, armR, armL, find(LEG_R, false), find(LEG_L, false));
            float[] hb = null;
            for (ArmorFit.Fitted f : armor) {
                if (f.piece() != ModelSpec.ArmorPiece.HELMET || f.part() != head) continue;
                hb = new float[]{f.from()[0], f.from()[1], f.from()[2], f.to()[0], f.to()[1], f.to()[2]};
                break;
            }
            headBox = hb;
            lower = new boolean[n];
            leg = new boolean[n];
            for (int i = 0; i < n; i++) {
                for (int a = i; a >= 0; a = parent[a]) if (role[a] == LEG_R || role[a] == LEG_L) lower[i] = leg[i] = true;
                if (role[i] == LEG_R || role[i] == LEG_L) for (int a = parent[i]; a >= 0; a = parent[a]) lower[a] = true;
            }
            // animacje z Blockbench
            for (ModelAnimation a : spec.animations) {
                ModelAnimation.Kind kind = a.kind();
                if (kind == null || a.bones.isEmpty()) continue;
                int[] idx = new int[a.bones.size()];
                boolean[] roles = new boolean[6];
                for (int b = 0; b < idx.length; b++) {
                    Integer pi = index.get(a.bones.get(b).part);
                    idx[b] = pi == null ? -1 : pi;
                    if (pi != null && role[pi] <= LEG_L) roles[role[pi]] = true;
                }
                // atak i kucanie zastepujace cala poze: bez kodowego zamachu i pochylenia
                if (a.override && (kind == ModelAnimation.Kind.ATTACK || kind == ModelAnimation.Kind.SNEAK)) java.util.Arrays.fill(roles, true);
                AnimEntry e = new AnimEntry(a, kind, idx, roles, 0f);
                if (kind == ModelAnimation.Kind.WALK || kind == ModelAnimation.Kind.RUN || kind == ModelAnimation.Kind.SNEAK_WALK) {
                    e = new AnimEntry(a, kind, idx, roles, stride(e));
                }
                anims.add(e);
                byKind.computeIfAbsent(kind, x -> new ArrayList<>()).add(e);
            }
            Matrix4f[] still = pose(this, new float[n][3], new float[n][3], new float[n][], null);
            Vector3f[] centers = new Vector3f[n], pivots = new Vector3f[n];
            float[] amounts = new float[n];
            boolean[] underHead = new boolean[n], walked = new boolean[n];
            hitBox = new float[n][];
            float far = 0f;
            for (int i = 0; i < n; i++) {
                ModelSpec.Part p = spec.parts.get(i);
                for (int a = i; a >= 0; a = parent[a]) underHead[i] |= role[a] == HEAD;
                amounts[i] = Float.isNaN(p.sway) ? Sway.defaultAmount(p.name) : p.sway;
                pivots[i] = still[i].transformPosition(new Vector3f(pivot[i][0], pivot[i][1], pivot[i][2]));
                float[] box = bounds(p.cubes);
                if (box == null) continue;
                centers[i] = still[i].transformPosition(new Vector3f((box[0] + box[3]) / 2f, (box[1] + box[4]) / 2f, (box[2] + box[5]) / 2f));
                boolean solid = !p.glow && !p.name.toLowerCase(Locale.ROOT).startsWith("fx") && p.cubes.stream().anyMatch(c -> !c.glow);
                if (!solid || amounts[i] > 0f && !p.name.toLowerCase(Locale.ROOT).matches("(tail|ogon).*")) continue;
                hitBox[i] = box;
                Vector3f v = new Vector3f();
                for (int c = 0; c < 8; c++) {
                    still[i].transformPosition(v.set(box[(c & 1) * 3], box[1 + (c >> 1 & 1) * 3], box[2 + (c >> 2) * 3]));
                    far = Math.max(far, (float) Math.hypot(v.x, v.z));
                }
            }
            reach = far;
            for (AnimEntry e : anims) {
                if (e.kind() != ModelAnimation.Kind.WALK && e.kind() != ModelAnimation.Kind.RUN) continue;
                for (int i : e.partIdx()) if (i >= 0) walked[i] = true;
            }
            sway = Sway.build(parent, underHead, still, centers, pivots, amounts, walked);
        }

        /** Granice kostek razem z ich wlasnym obrotem. */
        private static float[] bounds(List<ModelSpec.Cube> cubes) {
            if (cubes.isEmpty()) return null;
            float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            Vector3f v = new Vector3f();
            for (ModelSpec.Cube c : cubes) {
                Matrix4f m = new Matrix4f();
                if (c.rotated()) {
                    float[] o = c.rotation.origin, e = c.rotation.euler;
                    if (e == null) {
                        e = new float[3];
                        e["x".equals(c.rotation.axis) ? 0 : "z".equals(c.rotation.axis) ? 2 : 1] = c.rotation.angle;
                    }
                    m.translate(o[0], o[1], o[2]).rotateZYX(e[2] * DEG, e[1] * DEG, e[0] * DEG).translate(-o[0], -o[1], -o[2]);
                }
                for (int k = 0; k < 8; k++) {
                    m.transformPosition(v.set((k & 1) == 0 ? c.from[0] : c.to[0], (k & 2) == 0 ? c.from[1] : c.to[1], (k & 4) == 0 ? c.from[2] : c.to[2]));
                    for (int a = 0; a < 3; a++) {
                        b[a] = Math.min(b[a], v.get(a));
                        b[a + 3] = Math.max(b[a + 3], v.get(a));
                    }
                }
            }
            return b;
        }

        /**
         * Dlugosc kroku animacji: z jaka predkoscia stopa stojaca na ziemi odjezdza do tylu. Dzieki temu chod
         * da sie odtwarzac tak szybko, jak porusza sie postac, i stopy nie slizgaja sie po ziemi.
         */
        private float stride(AnimEntry e) {
            float len = e.anim().effectiveLength();
            if (len < 0.05f) return 0f;
            final int steps = 64;
            float sum = 0f;
            int cnt = 0;
            for (int leg : new int[]{LEG_R, LEG_L}) {
                int foot = -1;
                float low = Float.MAX_VALUE;
                float[] box = null;
                for (int i = 0; i < n; i++) {
                    boolean mine = false;
                    for (int a = i; a >= 0; a = parent[a]) mine |= role[a] == leg;
                    float[] b = mine ? bounds(spec.parts.get(i).cubes) : null;
                    if (b != null && b[1] < low - 0.01f) {
                        low = b[1];
                        foot = i;
                        box = b;
                    }
                }
                if (foot < 0) continue;
                float[] y = new float[steps], z = new float[steps];
                float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
                for (int t = 0; t < steps; t++) {
                    float[][] r = new float[n][3], q = new float[n][3], sc = new float[n][];
                    new Layers(new Molang.Ctx(), r, q, sc, new ArrayList<>()).add(e, len * t / steps, 1f, null);
                    Vector3f v = pose(this, r, q, sc, null)[foot]
                            .transformPosition(new Vector3f((box[0] + box[3]) / 2f, box[1], (box[2] + box[5]) / 2f));
                    y[t] = v.y;
                    z[t] = v.z;
                    mn = Math.min(mn, v.y);
                    mx = Math.max(mx, v.y);
                }
                float floor = mn + (mx - mn) * 0.2f + 0.1f;
                for (int t = 0; t < steps; t++) {
                    int next = (t + 1) % steps;
                    float v = z[next] - z[t];
                    if (y[t] > floor || y[next] > floor || v <= 0f) continue;
                    sum += v * steps;
                    cnt++;
                }
            }
            float px = cnt < 6 ? 0f : sum / cnt;
            return px < 6f ? 0f : px;
        }

        /** Macierze czesci (uklad modelu): spoczynek + animacje Blockbench + bezwladnosc luznych czesci. */
        static Matrix4f[] pose(Rig rig, float[][] rot, float[][] pos, float[][] scale, Quaternionf[] loose) {
            Matrix4f[] nf = new Matrix4f[rig.n];
            for (int idx = 0; idx < rig.n; idx++) {
                int i = rig.order[idx];
                Matrix4f m = rig.parent[i] >= 0 ? new Matrix4f(nf[rig.parent[i]]) : new Matrix4f();
                float[] pv = rig.pivot[i];
                float[] rs = rig.rest[i];
                m.translate(pv[0] + pos[i][0], pv[1] + pos[i][1], pv[2] + pos[i][2]);
                if (loose != null && loose[i] != null) m.rotate(loose[i]);
                float rx = rs[0] + rot[i][0], ry = rs[1] + rot[i][1], rz = rs[2] + rot[i][2];
                if (rx != 0f || ry != 0f || rz != 0f) m.rotateZYX(rz * DEG, ry * DEG, rx * DEG);
                if (scale[i] != null) m.scale(nonZero(scale[i][0]), nonZero(scale[i][1]), nonZero(scale[i][2]));
                m.translate(-pv[0], -pv[1], -pv[2]);
                nf[i] = m;
            }
            return nf;
        }

        List<AnimEntry> of(ModelAnimation.Kind kind) {
            return byKind.getOrDefault(kind, List.of());
        }

        private void visit(int i, boolean[] done, int[] pos) {
            if (done[i]) return;
            done[i] = true;
            if (parent[i] >= 0) visit(parent[i], done, pos);
            order[pos[0]++] = i;
        }

        private int find(int r, boolean preferRoot) {
            int first = -1;
            for (int i = 0; i < n; i++) {
                if (role[i] != r) continue;
                if (!preferRoot) return i;
                if (first < 0) first = i;
                if (parent[i] < 0 && !spec.parts.get(i).cubes.isEmpty()) return i;
            }
            return first;
        }

        private float holdLift(int arm, float[] grip) {
            if (arm < 0) return 0f;
            float len = pivot[arm][1] - grip[1];
            if (len < LONG_ARM || grip[1] >= HOLD_HEIGHT) return 0f;
            return (float) Math.acos(clamp((pivot[arm][1] - HOLD_HEIGHT) / len, 0.5f, 1f));
        }

        private float crossing(int arm, float[] grip) {
            if (arm < 0) return 1f;
            float len = pivot[arm][1] - grip[1];
            // gracz: bark 5 px od osi, reka 10 px
            return len < LONG_ARM ? 1f : clamp(Math.abs(pivot[arm][0]) / len * 2f, 0.25f, 1f);
        }

        /** Domyslny punkt chwytu: dolny koniec reki, przy przedniej scianie (jak w modelu gracza). */
        private float[] handAnchor(int arm, float side) {
            if (arm < 0) return null;
            float[] mn = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
            float[] mx = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            boolean any = false;
            for (int i = 0; i < n; i++) {
                // kostki samej reki i jej statycznych potomkow (np. dlon, rekawica)
                boolean belongs = i == arm;
                for (int a = parent[i]; !belongs && a >= 0; a = parent[a]) {
                    if (a == arm) belongs = role[i] == STATIC;
                    if (role[a] != STATIC && a != arm) break;
                }
                if (!belongs) continue;
                for (ModelSpec.Cube c : spec.parts.get(i).cubes) {
                    for (int k = 0; k < 3; k++) {
                        mn[k] = Math.min(mn[k], Math.min(c.from[k], c.to[k]));
                        mx[k] = Math.max(mx[k], Math.max(c.from[k], c.to[k]));
                    }
                    any = true;
                }
            }
            float[] pv = pivot[arm];
            if (!any) return new float[]{pv[0] + side * h, pv[1] - 10f * h, pv[2] - 2f * h};
            float depth = mx[2] - mn[2];
            return new float[]{(mn[0] + mx[0]) / 2f, mn[1], (mn[2] + mx[2]) / 2f - Math.min(2f * h, depth / 2f)};
        }

        static int roleCode(String r) {
            if (r == null) return STATIC;
            return switch (r.toLowerCase(Locale.ROOT)) {
                case "head" -> HEAD;
                case "body" -> BODY;
                case "arm_right" -> ARM_R;
                case "arm_left" -> ARM_L;
                case "leg_right" -> LEG_R;
                case "leg_left" -> LEG_L;
                case "item_right" -> ITEM_R;
                case "item_left" -> ITEM_L;
                default -> STATIC;
            };
        }
    }

    // ------------------------------------------------------------ stan aktywnego modelu

    private static final class ActiveModel {
        final UUID owner;
        final CatalogModel model;
        final Rig rig;
        final List<ResourcePackBuilder.RenderPart> renderParts;
        final List<PartState> parts = new ArrayList<>();
        /** Elementy noszonej zbroi (encje istnieja tylko dla zajetych slotow). */
        final List<ArmorState> armor = new ArrayList<>();
        final ArmorItems.Look[] looks = new ArmorItems.Look[4];
        /**
         * Niewidzialne encje, na ktorych "jada" czesci modelu: jedna dla innych graczy, druga dla wlasciciela.
         * Przesuwa sie tylko je, wiec czesci nigdy nie rozjezdzaja sie wzgledem siebie; te wlasciciela klient gry
         * dodatkowo wiezie na postaci gracza (pakiet z NmsSelfHider), wiec model nie zostaje za nim w tyle.
         */
        ItemDisplay root, ownRoot;
        ItemDisplay rightItem;
        ItemDisplay leftItem;
        /** Dynia, glowa moba albo inny przedmiot noszony na glowie (tylko dla innych; wlascicielowi rysuje go gra). */
        ItemDisplay hat;
        ItemStack lastHat;
        final Matrix4f lastHatMat = new Matrix4f().zero();
        TextDisplay nametag;
        /** Ile jeszcze tickow ponawiac posadzenie kopii wlasciciela na jego postaci. */
        int mountSoon;
        int lastPassengers;
        double lastHeight = -1;
        final Sway.State loose;
        float prevYaw = Float.NaN, prevBodyYaw = Float.NaN;
        /** Predkosc chodu (bloki/s) wygladzona; ujemna = tylem. */
        float gaitSpeed;
        /** Wydluzenie kroku w animacjach chodu, biegu i skradania. */
        float walkGain = 1f, runGain = 1f, sneakGain = 1f;
        /** Ile tickow model ma byc jeszcze czerwony po zranieniu i czy teraz jest. */
        int flash;
        boolean flashed;
        boolean glowing;
        /** Na ile reka jest zajeta celowaniem, blokiem, jedzeniem itp. (0-1). */
        float aimR, aimL;
        /** Rozlozenie elytry (radiany, jak ElytraAnimationState w grze). */
        float wingX = 15f * DEG, wingY, wingZ = -15f * DEG;
        org.bukkit.Color glowColor;
        /** Ticki od smierci. */
        int deathTicks;
        /** Tick, w ktorym gracz trafil w czyjs model (wtedy zamach jest ciosem, a nie kopaniem). */
        long hitTick = -1;
        /** Ostatnia poza: macierze czesci, polozenie stop i wielkosc piksela (do trafien). */
        Matrix4f[] pose;
        Location poseBase;
        float posePx;
        ItemStack lastRight;
        ItemStack lastLeft;
        final Matrix4f lastRightMat = new Matrix4f().zero();
        final Matrix4f lastLeftMat = new Matrix4f().zero();
        ItemDisplayTransform lastRightCtx;
        ItemDisplayTransform lastLeftCtx;
        Component lastName;
        int nameMode = -1;

        // ruch
        Location lastPos;
        float walkPos;
        float walkSpeed;
        float groundSpeed;
        /** Obrot tulowia liczony jak w kliencie gry (NaN = jeszcze nieznany). */
        float bodyYaw = Float.NaN;
        float sneak;
        float swim;
        float fly;
        /** Poza w powietrzu i pochylenie w biegu dla modeli bez wlasnych animacji skoku i biegu (0..1). */
        float air, lean;
        int glideTicks;
        int age;
        // zamach reki
        boolean swinging;
        int swingTick;
        int swingDuration = 6;
        boolean swingOffhand;
        /** Ostatni obiekt zamachu odczytany z serwera (LivingEntity#getCurrentSwing). */
        Object lastServerSwing;
        /** Ostatnio ustawione oswietlenie encji (blok*16+niebo), -1 = jeszcze nie ustawione. */
        int lastLight = -1;
        boolean swingPolled;
        // animacje z Blockbench
        float walkAnimTime;
        final Play attackPlay = new Play(), jumpPlay = new Play(), hurtPlay = new Play(), deathPlay = new Play(),
                fidgetPlay = new Play(), emotePlay = new Play();
        /** Kolejny wariant ataku (kilka animacji ataku gra na zmiane). */
        int attackVariant;
        /** Wiek, w ktorym zagra nastepny gest w spoczynku. */
        int nextFidget = 200;
        float run;
        float moving;
        final Molang.Ctx ctx = new Molang.Ctx();

        /** Liczba widzow, ktorzy widza encje modelu (poza wlascicielem). */
        int viewers;
        boolean ownerSees;
        float lastScale = -1;

        ActiveModel(UUID owner, CatalogModel model) {
            this.owner = owner;
            this.model = model;
            this.rig = new Rig(model.spec);
            this.loose = new Sway.State(rig.sway.bones.size());
            this.renderParts = ResourcePackBuilder.computeRenderParts(model.spec);
        }

        List<Entity> entities() {
            List<Entity> out = new ArrayList<>(parts.size() * 2 + 5);
            if (root != null) out.add(root);
            if (ownRoot != null) out.add(ownRoot);
            for (PartState ps : parts) {
                out.add(ps.display);
                out.add(ps.own);
            }
            for (ArmorState as : armor) {
                out.add(as.display);
                out.add(as.own);
            }
            if (rightItem != null) out.add(rightItem);
            if (leftItem != null) out.add(leftItem);
            if (hat != null) out.add(hat);
            if (nametag != null) out.add(nametag);
            return out;
        }
    }

    private static final class PartState {
        final int partIndex;
        /** Kopia widoczna dla innych graczy (bez zabarwienia). */
        final ItemDisplay display;
        /** Kopia widoczna tylko dla wlasciciela (zabarwiona; shader ukrywa ja w pierwszej osobie). */
        final ItemDisplay own;
        final int renderIndex;
        /** Czesc swiecaca - zawsze pelna jasnosc. */
        final boolean glow;
        /** Przesuniecie geometrii w modelu (px) - kompensowane przy liczeniu pozycji encji. */
        final Vector3f shift;
        /** Ostatnia transformacja wyslana kopii dla innych / kopii wlasciciela (zero = wymus wyslanie). */
        final Matrix4f lastMat = new Matrix4f().zero();
        final Matrix4f lastOwnMat = new Matrix4f().zero();

        PartState(int partIndex, ItemDisplay display, ItemDisplay own, int renderIndex, float[] shift, boolean glow) {
            this.partIndex = partIndex;
            this.glow = glow;
            this.display = display;
            this.own = own;
            this.renderIndex = renderIndex;
            this.shift = new Vector3f(shift[0], shift[1], shift[2]);
        }
    }

    /** Element zbroi na modelu; kopie jak w {@link PartState}. */
    private static final class ArmorState {
        final ArmorFit.Fitted fit;
        /** Druga warstwa z sama ozdoba (armor trim). */
        final boolean trim;
        final ItemDisplay display, own;
        final Vector3f center;
        /** Rozmiar elementu wzgledem szescianu 16 px z paczki. */
        final Vector3f size;
        /** Zawias skrzydla elytry i srodek skrzydla bez obrotu; null = zwykla zbroja. */
        final Vector3f hinge, rest;
        /** Obrot elementu wzgledem czesci. */
        final Quaternionf tilt = new Quaternionf();
        final Matrix4f lastMat = new Matrix4f().zero();
        final Matrix4f lastOwnMat = new Matrix4f().zero();

        ArmorState(ArmorFit.Fitted fit, boolean trim, ItemDisplay display, ItemDisplay own) {
            this.fit = fit;
            this.trim = trim;
            this.display = display;
            this.own = own;
            float[] a = fit.from(), b = fit.to();
            center = new Vector3f((a[0] + b[0]) / 2f, (a[1] + b[1]) / 2f, (a[2] + b[2]) / 2f);
            size = new Vector3f(b[0] - a[0], b[1] - a[1], b[2] - a[2]).div(16f);
            float[] r = fit.rotation();
            if (r != null) tilt.rotationZYX(r[2] * DEG, r[1] * DEG, r[0] * DEG);
            if (fit.piece().wing()) {
                boolean left = fit.piece() == ModelSpec.ArmorPiece.WING_LEFT;
                hinge = new Vector3f(left ? a[0] + (b[0] - a[0]) / 12f : b[0] - (b[0] - a[0]) / 12f, b[1] - (b[1] - a[1]) / 22f, a[2] + (b[2] - a[2]) / 4f);
                rest = new Vector3f(center);
            } else {
                hinge = rest = null;
            }
        }

        /** Obraca skrzydlo elytry wokol zawiasu przy barku (katy gry dla lewego skrzydla, w radianach). */
        void spread(float x, float y, float z) {
            if (hinge == null) return;
            float side = fit.piece() == ModelSpec.ArmorPiece.WING_LEFT ? 1f : -1f;
            // gra liczy os Y w dol, a model w gore: znaki obrotow X i Y sa odwrotne
            tilt.rotationZYX(side * z, -side * y, -x);
            tilt.transform(center.set(rest).sub(hinge)).add(hinge);
        }
    }

    public boolean hasActiveModel(UUID uuid) {
        return active.containsKey(uuid);
    }

    public String activeModelId(UUID uuid) {
        ActiveModel am = active.get(uuid);
        return am == null ? null : am.model.id;
    }

    // ------------------------------------------------------------ widocznosc

    /** Ukrywa/pokazuje oryginalna postac gracza (encje widoczne domyslnie). */
    private void setHidden(Player viewer, Entity entity, boolean hide) {
        if (viewer == null || !viewer.isOnline() || entity == null) return;
        if (entity instanceof Player target && mask.works(viewer)) {
            // widzowi w trybie obserwatora gra rysuje niewidzialnych jako duchy, wiec on nie dostaje tej postaci wcale
            boolean ghosts = viewer.getGameMode() == GameMode.SPECTATOR;
            if (!ghosts) mask.hide(viewer, target, hide);
            setRemoved(viewer, target, hide && ghosts);
            if (ghosts) mask.hide(viewer, target, false);
            return;
        }
        setRemoved(viewer, entity, hide);
    }

    private void setRemoved(Player viewer, Entity entity, boolean hide) {
        Map<Integer, Entity> map = hiddenByViewer.computeIfAbsent(viewer.getUniqueId(), k -> new HashMap<>());
        int id = entity.getEntityId();
        if (hide) {
            if (!map.containsKey(id) || viewer.canSee(entity)) {
                map.put(id, entity);
                viewer.hideEntity(plugin, entity);
            }
        } else if (map.remove(id) != null) {
            try {
                viewer.showEntity(plugin, entity);
            } catch (Exception ignored) {
            }
        }
    }

    /** Pokazuje/ukrywa encje modelu (domyslnie niewidoczne dla wszystkich). */
    private void setShown(Player viewer, Entity entity, boolean show) {
        if (viewer == null || entity == null || !entity.isValid()) return;
        Map<Integer, Entity> map = shownByViewer.computeIfAbsent(viewer.getUniqueId(), k -> new HashMap<>());
        int id = entity.getEntityId();
        if (show) {
            // serwer zapomina o pokazaniu encji, ktora trafila do niewczytanego chunka (teleport) - wtedy pokazujemy ja znowu
            if (!map.containsKey(id) || !viewer.canSee(entity)) {
                map.put(id, entity);
                viewer.showEntity(plugin, entity);
            }
        } else if (map.remove(id) != null) {
            try {
                viewer.hideEntity(plugin, entity);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean isPackReady(Player viewer) {
        return viewer.hasResourcePack();
    }

    private void setSelfHidden(Player viewer, boolean hide) {
        UUID uuid = viewer.getUniqueId();
        if (mask.works(viewer)) {
            mask.hide(viewer, viewer, hide);
            hide = false;
        }
        if (hide) {
            if (selfHidden.add(uuid)) {
                NmsSelfHider.setInvisible(viewer, true);
                selfFlags.put(uuid, NmsSelfHider.sharedFlags(viewer));
            }
        } else {
            selfFlags.remove(uuid);
            selfResend.remove(uuid);
            if (selfHidden.remove(uuid)) NmsSelfHider.setInvisible(viewer, false);
        }
    }

    /**
     * Pilnuje ukrycia wlasnego ciala. Gdy flagi gracza sie zmienia, serwer wysyla je klientowi
     * jeszcze w tym samym ticku (po zadaniach pluginow), kasujac niewidocznosc - wiec ponawiamy
     * ukrycie w nastepnym ticku. Pakiet idzie tylko po zmianie flag.
     */
    private void keepSelfHidden() {
        if (selfHidden.isEmpty()) return;
        for (UUID uuid : selfHidden) {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || !p.isOnline()) continue;
            if (selfResend.remove(uuid)) {
                NmsSelfHider.setInvisible(p, true);
                updateCounter++;
            }
            int now = NmsSelfHider.sharedFlags(p);
            Integer before = selfFlags.put(uuid, now);
            if (before == null || before != now) selfResend.add(uuid);
        }
    }

    private boolean withinRange(Player viewer, Player target) {
        if (viewer.getWorld() != target.getWorld()) return false;
        Set<UUID> set = inRange.computeIfAbsent(viewer.getUniqueId(), k -> new HashSet<>());
        double r = settings.updateRange;
        boolean was = set.contains(target.getUniqueId());
        double lim = was ? r + RANGE_HYSTERESIS : r;
        boolean now = viewer.getLocation().distanceSquared(target.getLocation()) <= lim * lim;
        if (now) set.add(target.getUniqueId());
        else set.remove(target.getUniqueId());
        return now;
    }

    /** Cien modelu; niewidzialny gracz go nie rzuca, bo zdradzalby jego miejsce. */
    private float shadow(Player player, ActiveModel am) {
        if (isInvisible(player)) return 0f;
        return clamp(am.rig.reach * HEIGHT_FACTOR * am.rig.spec.scale / 16f * 0.55f, 0.5f, 1f) * (float) settings.modelScale;
    }

    private static boolean isInvisible(Player p) {
        return p.isInvisible() || p.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    /** Zasady widocznosci nicku z druzyn (jak w kliencie Minecrafta). */
    private static boolean teamAllowsName(Player viewer, Player target) {
        Scoreboard sb = viewer.getScoreboard();
        Team tt = sb.getEntryTeam(target.getName());
        if (tt == null) return true;
        Team vt = sb.getEntryTeam(viewer.getName());
        boolean same = tt.equals(vt);
        return switch (tt.getOption(Team.Option.NAME_TAG_VISIBILITY)) {
            case NEVER -> false;
            case FOR_OTHER_TEAMS -> same;
            case FOR_OWN_TEAM -> !same;
            default -> true;
        };
    }

    private static boolean friendlyCanSee(Player viewer, Player target) {
        Scoreboard sb = viewer.getScoreboard();
        Team tt = sb.getEntryTeam(target.getName());
        return tt != null && tt.equals(sb.getEntryTeam(viewer.getName())) && tt.canSeeFriendlyInvisibles();
    }

    /** Przelicza, kto ma widziec jakie encje (graczy i ich modele). */
    public void refreshVisibility() {
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        for (ActiveModel am : active.values()) am.viewers = 0;
        for (Player viewer : online) {
            if (!viewer.isOnline()) continue;
            boolean ready = isPackReady(viewer);
            UUID viewerId = viewer.getUniqueId();
            ActiveModel ownAm = active.get(viewerId);
            // wlasne cialo ukrywamy tylko wtedy, gdy widzimy swoj model 3D (pakiet tylko do klienta gracza)
            setSelfHidden(viewer, ownAm != null && ready && viewer.getGameMode() != GameMode.SPECTATOR);
            if (ownAm != null) {
                boolean ownVisible = ready && viewer.getGameMode() != GameMode.SPECTATOR && showsBody(viewer, ownAm);
                if (ownVisible && !ownAm.ownerSees) ownAm.mountSoon = 5;
                ownAm.ownerSees = ownVisible;
                setShown(viewer, ownAm.root, false);
                setShown(viewer, ownAm.ownRoot, ownVisible);
                for (PartState ps : ownAm.parts) {
                    setShown(viewer, ps.display, false);
                    setShown(viewer, ps.own, ownVisible);
                }
                for (ArmorState as : ownAm.armor) {
                    setShown(viewer, as.display, false);
                    setShown(viewer, as.own, ownVisible);
                }
                // wlasny przedmiot w dloni i nick rysuje dla wlasciciela klient Minecrafta
                setShown(viewer, ownAm.rightItem, false);
                setShown(viewer, ownAm.leftItem, false);
                if (ownAm.hat != null) setShown(viewer, ownAm.hat, false);
                setShown(viewer, ownAm.nametag, false);
            }
            for (Player target : online) {
                if (target.equals(viewer)) continue;
                ActiveModel am = active.get(target.getUniqueId());
                if (am == null) {
                    setHidden(viewer, target, false);
                    continue;
                }
                boolean near = ready && withinRange(viewer, target);
                // poza zasiegiem aktualizacji model jest ukryty - widz dostaje zwykla postac gracza
                setHidden(viewer, target, near);
                boolean alive = showsBody(target, am) && target.getGameMode() != GameMode.SPECTATOR;
                // jak isInvisibleTo w grze: niewidzialnego widzi tylko druzyna z seeFriendlyInvisibles
                boolean hiddenFromViewer = isInvisible(target) && !friendlyCanSee(viewer, target);
                boolean modelVisible = near && alive && !hiddenFromViewer;
                boolean itemsVisible = near && alive && settings.heldItems;
                // jak w grze: zbroja niewidzialnego gracza pozostaje widoczna
                boolean armorVisible = near && alive;
                boolean nameVisible = near && alive && settings.nametags && !hiddenFromViewer
                        && target.getPassengers().isEmpty() && teamAllowsName(viewer, target);
                boolean any = modelVisible || itemsVisible || (armorVisible && !am.armor.isEmpty());
                setShown(viewer, am.root, any);
                setShown(viewer, am.ownRoot, false);
                for (PartState ps : am.parts) {
                    setShown(viewer, ps.display, modelVisible);
                    setShown(viewer, ps.own, false);
                }
                for (ArmorState as : am.armor) {
                    setShown(viewer, as.display, armorVisible);
                    setShown(viewer, as.own, false);
                }
                setShown(viewer, am.rightItem, itemsVisible);
                setShown(viewer, am.leftItem, itemsVisible);
                if (am.hat != null) setShown(viewer, am.hat, armorVisible);
                setShown(viewer, am.nametag, nameVisible);
                if (any || nameVisible) am.viewers++;
            }
        }
    }

    // ------------------------------------------------------------ cykl zycia

    /** Wywolywane po zmianie wyboru gracza lub przeladowaniu. */
    public void applyPlayer(Player player) {
        if (!player.isOnline()) return;
        UUID uuid = player.getUniqueId();
        // po odrodzeniu / zmianie swiata klient tworzy encje gracza od nowa, bez naszej flagi
        if (selfHidden.contains(uuid)) selfResend.add(uuid);
        CatalogModel want = wanted(uuid);
        ActiveModel cur = active.get(uuid);
        if (cur != null && (want == null || !cur.model.id.equals(want.id) || cur.model.spec != want.spec || !inWorld(cur, player.getWorld()))) {
            removeActive(uuid);
            cur = null;
        }
        if (want != null && cur == null) {
            spawnActive(player, want);
        }
        ActiveModel am = active.get(uuid);
        if (am != null) updatePose(player, am, true);
        refreshVisibility();
    }

    /** Wybrany wyglad gracza: model 3D albo skorka 2D (renderowana jako model). */
    private CatalogModel wanted(UUID uuid) {
        CatalogModel want = catalog.selectedModel(uuid);
        if (want == null) {
            Skin skin = catalog.selectedSkin(uuid);
            if (skin != null) want = skin.visual;
        }
        return want;
    }

    private static boolean inWorld(ActiveModel am, World world) {
        for (PartState ps : am.parts) {
            if (ps.display.isValid() && ps.display.getWorld() != world) return false;
        }
        return true;
    }

    private void spawnActive(Player player, CatalogModel model) {
        ActiveModel am = new ActiveModel(player.getUniqueId(), model);
        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (world == null) return;
        try {
            am.root = spawnRoot(world, loc);
            am.ownRoot = spawnRoot(world, loc);
            // cien pod stopami, jak u zwyklych postaci
            am.root.setShadowRadius(shadow(player, am));
            am.root.setShadowStrength(1f);
            for (int ri = 0; ri < am.renderParts.size(); ri++) {
                ResourcePackBuilder.RenderPart rp = am.renderParts.get(ri);
                ItemDisplay shared = spawnDisplay(world, loc, createPartItem(model.id, ri, false));
                ItemDisplay own;
                try {
                    own = spawnDisplay(world, loc, createPartItem(model.id, ri, true));
                } catch (Exception e) {
                    shared.remove();
                    throw e;
                }
                boolean glow = model.spec.parts.get(rp.partIndex()).glow;
                if (glow) {
                    shared.setBrightness(FULL_BRIGHT);
                    own.setBrightness(FULL_BRIGHT);
                }
                am.parts.add(new PartState(rp.partIndex(), shared, own, ri, rp.shift(), glow));
                am.root.addPassenger(shared);
                am.ownRoot.addPassenger(own);
            }
            am.rightItem = spawnDisplay(world, loc, null);
            am.leftItem = spawnDisplay(world, loc, null);
            am.rightItem.setItemDisplayTransform(ItemDisplayTransform.THIRDPERSON_RIGHTHAND);
            am.leftItem.setItemDisplayTransform(ItemDisplayTransform.THIRDPERSON_LEFTHAND);
            am.root.addPassenger(am.rightItem);
            am.root.addPassenger(am.leftItem);
            am.nametag = world.spawn(loc, TextDisplay.class, ent -> {
                ent.setVisibleByDefault(false);
                ent.setPersistent(false);
                ent.setInvulnerable(true);
                ent.setGravity(false);
                ent.setSilent(true);
                ent.setBillboard(Display.Billboard.CENTER);
                ent.setAlignment(TextDisplay.TextAlignment.CENTER);
                ent.setShadowed(false);
                ent.setSeeThrough(true);
                ent.setDefaultBackground(false);
                ent.setBrightness(new Display.Brightness(15, 15));
                ent.setViewRange(1.0f);
                ent.setTeleportDuration(GLIDE_TICKS);
                ent.text(Component.text(player.getName()));
            });
        } catch (Exception e) {
            plugin.getLogger().warning("Nie udalo sie utworzyc wyswietlania modelu dla " + player.getName() + ": " + e);
            for (Entity ent : am.entities()) {
                try {
                    if (ent != null) ent.remove();
                } catch (Exception ignored) {
                }
            }
            return;
        }
        active.put(player.getUniqueId(), am);
    }

    /** Pusta encja, ktora wozi czesci modelu; klient przesuwa ja plynnie jak innych graczy. */
    private ItemDisplay spawnRoot(World world, Location loc) {
        ItemDisplay e = spawnDisplay(world, flat(loc, 0), null);
        e.setTeleportDuration(GLIDE_TICKS);
        return e;
    }

    private static Location flat(Location l, double up) {
        return new Location(l.getWorld(), l.getX(), l.getY() + up, l.getZ());
    }

    private ItemDisplay spawnDisplay(World world, Location loc, ItemStack item) {
        // bez obrotu gracza: encja obracalaby razem z soba cala poze
        return world.spawn(flat(loc, 0), ItemDisplay.class, ent -> {
            // encje modelu sa niewidoczne, dopoki refreshVisibility nie pokaze ich wybranym graczom
            ent.setVisibleByDefault(false);
            ent.setPersistent(false);
            ent.setInvulnerable(true);
            ent.setGravity(false);
            ent.setSilent(true);
            ent.setItemDisplayTransform(ItemDisplayTransform.NONE);
            ent.setBillboard(Display.Billboard.FIXED);
            ent.setViewRange((float) settings.viewRange);
            ent.setShadowRadius(0f);
            ent.setShadowStrength(0f);
            ent.setInterpolationDuration(POSE_TICKS);
            ent.setTeleportDuration(1);
            if (item != null) ent.setItemStack(item);
            ent.setTransformation(new org.bukkit.util.Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1f, 1f, 1f), new Quaternionf()));
        });
    }

    public ItemStack createPartItem(String modelId, int renderIndex, boolean ownCopy) {
        return createPartItem(modelId, renderIndex, ownCopy, false);
    }

    @SuppressWarnings("UnstableApiUsage")
    private ItemStack createPartItem(String modelId, int renderIndex, boolean ownCopy, boolean hurt) {
        ItemStack stack = new ItemStack(Material.PAPER);
        if (hurt) {
            stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.DYED_COLOR, io.papermc.paper.datacomponent.item.DyedItemColor
                    .dyedItemColor(org.bukkit.Color.fromRGB(ownCopy ? pl.mcmodels.pack.ArmorPack.ownLeatherColor(HURT_COLOR) : HURT_COLOR)));
        }
        stack.editMeta(meta -> {
            meta.setItemModel(new NamespacedKey(plugin, (ownCopy ? "mmt_" : "mm_") + modelId + "_r" + renderIndex));
            meta.setHideTooltip(true);
        });
        return stack;
    }

    public ItemStack createIconItem(String modelId, Material fallback, boolean hasPack) {
        if (!hasPack) {
            return new ItemStack(fallback);
        }
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(meta -> meta.setItemModel(new NamespacedKey(plugin, "icon_" + modelId)));
        return stack;
    }

    private void dropDisplay(Entity e) {
        if (e == null) return;
        int id = e.getEntityId();
        for (Map<Integer, Entity> map : hiddenByViewer.values()) map.remove(id);
        for (Map<Integer, Entity> map : shownByViewer.values()) map.remove(id);
        try {
            e.remove();
        } catch (Exception ignored) {
        }
    }

    private void removeActive(UUID uuid) {
        ActiveModel am = active.remove(uuid);
        if (am == null) return;
        for (Entity e : am.entities()) dropDisplay(e);
        Player owner = Bukkit.getPlayer(uuid);
        if (owner != null && owner.isOnline()) {
            syncOwnArmor(owner, false);
            syncCamera(owner, null);
        }
        for (Set<UUID> set : inRange.values()) set.remove(uuid);
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        removeActive(uuid);
        hiddenByViewer.remove(uuid);
        shownByViewer.remove(uuid);
        inRange.remove(uuid);
        selfHidden.remove(uuid);
        selfFlags.remove(uuid);
        selfResend.remove(uuid);
        armorHidden.remove(uuid);
        lastRespawn.remove(uuid);
        vanillaHits.remove(uuid);
        mask.forget(player);
        int playerEntityId = player.getEntityId();
        for (Map<Integer, Entity> map : hiddenByViewer.values()) map.remove(playerEntityId);
        refreshVisibility();
    }

    public void removeAll() {
        for (UUID uuid : new ArrayList<>(active.keySet())) removeActive(uuid);
        showAllHidden();
        mask.close();
    }

    /** Pokazuje wszystkim widzom wszystko, co plugin wczesniej ukryl. */
    public void showAllHidden() {
        for (UUID uuid : new ArrayList<>(selfHidden)) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) NmsSelfHider.setInvisible(p, false);
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player target : Bukkit.getOnlinePlayers()) mask.hide(viewer, target, false);
        }
        selfHidden.clear();
        selfFlags.clear();
        selfResend.clear();
        for (Map.Entry<UUID, Map<Integer, Entity>> e : hiddenByViewer.entrySet()) {
            Player viewer = Bukkit.getPlayer(e.getKey());
            if (viewer == null || !viewer.isOnline()) continue;
            for (Entity entity : e.getValue().values()) {
                try {
                    viewer.showEntity(plugin, entity);
                } catch (Exception ignored) {
                }
            }
        }
        hiddenByViewer.clear();
        shownByViewer.clear();
        inRange.clear();
    }

    /** Usuwa i odtwarza wszystkie modele (np. po zmianie skali w configu). */
    public void respawnAll() {
        for (UUID uuid : new ArrayList<>(active.keySet())) removeActive(uuid);
        showAllHidden();
        refreshVisibility();
        for (Player p : Bukkit.getOnlinePlayers()) applyPlayer(p);
    }

    // ------------------------------------------------------------ zdarzenia

    /** Zamach reki (uderzenie, kopanie, stawianie bloku, uzycie przedmiotu). */
    public void onSwing(Player player, boolean offhand) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am == null) return;
        startSwing(am, offhand, swingDuration(player), am.hitTick != ticks && works(player));
    }

    /** Kopanie zamiast walki: gracz celuje w blok w zasiegu reki, a nie w istote. */
    private static boolean works(Player player) {
        return player.getTargetBlockExact(5) != null && player.getTargetEntity(4) == null;
    }

    /** work = kopanie, stawianie bloku lub uzycie przedmiotu: zwykly zamach zamiast bojowej animacji calego ciala. */
    private static void startSwing(ActiveModel am, boolean offhand, int duration, boolean work) {
        // jak w grze: zamach zaczyna sie od nowa dopiero po polowie poprzedniego
        if (!am.swinging || am.swingTick >= duration / 2 || am.swingTick < 0) {
            am.swingTick = 0;
            am.swinging = true;
            am.swingDuration = duration;
            am.swingOffhand = offhand;
            List<AnimEntry> attacks = am.rig.of(ModelAnimation.Kind.ATTACK);
            if (attacks.isEmpty()) return;
            Play p = am.attackPlay;
            if (work && attacks.getFirst().anim().override) {
                if (p.active()) p.stopping = true;
                am.emotePlay.stopping = true;
                return;
            }
            // dlugi atak (np. uderzenie o ziemie) nie zaczyna sie od nowa przy kazdym kliknieciu
            if (p.active() && p.entry.anim().override && p.time < p.entry.anim().effectiveLength() * 0.7f) return;
            p.start(attacks.get(am.attackVariant++ % attacks.size()));
            am.emotePlay.stopping = true;
        }
    }

    // --- zamachy wykonywane przez serwer (stawianie bloku, uzycie przedmiotu, interakcja z encja)
    // W 26.x klient wysyla pakiet zamachu (PlayerArmSwingEvent) tylko przy lewym kliknieciu; zamach po prawym
    // kliknieciu robi sam serwer (swingAndResetAttackStrength) bez zdarzenia Bukkit. Odczytujemy wiec stan
    // zamachu postaci: LivingEntity#getCurrentSwing() zwraca nowy obiekt przy kazdym nowym zamachu.
    private static Method handleMethod, currentSwingMethod, swingHandMethod, swingDurationMethod;
    private static boolean swingPollBroken;

    private void pollServerSwing(Player player, ActiveModel am) {
        if (swingPollBroken) return;
        try {
            if (handleMethod == null) {
                handleMethod = player.getClass().getMethod("getHandle");
                Object h = handleMethod.invoke(player);
                currentSwingMethod = h.getClass().getMethod("getCurrentSwing");
            }
            Object handle = handleMethod.invoke(player);
            Object swing = currentSwingMethod.invoke(handle);
            if (!am.swingPolled) {
                // pierwszy odczyt: zamach sprzed pojawienia sie modelu nie jest nowym zamachem
                am.swingPolled = true;
                am.lastServerSwing = swing;
                return;
            }
            if (swing == null || swing == am.lastServerSwing) return;
            am.lastServerSwing = swing;
            if (swingHandMethod == null) {
                swingHandMethod = swing.getClass().getMethod("hand");
                swingDurationMethod = swing.getClass().getMethod("durationTicks");
            }
            boolean offhand = "OFF_HAND".equals(String.valueOf(swingHandMethod.invoke(swing)));
            int duration = ((Number) swingDurationMethod.invoke(swing)).intValue();
            startSwing(am, offhand, Math.max(1, duration), true);
        } catch (Throwable t) {
            swingPollBroken = true;
            plugin.getLogger().warning("Nie mozna odczytac zamachow z serwera (" + t + ") - zamach tylko przy PlayerArmSwingEvent.");
        }
    }

    /** Animacja smierci modelu trwa dluzej niz postac gracza, wiec model zostaje widoczny do jej konca. */
    private static boolean showsBody(Player p, ActiveModel am) {
        return !p.isDead() || am.deathPlay.active() || am.deathTicks < FALL_TICKS && am.rig.of(ModelAnimation.Kind.DEATH).isEmpty();
    }

    public void onHurt(Player player) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am == null) return;
        am.flash = HURT_TICKS;
        List<AnimEntry> hurt = am.rig.of(ModelAnimation.Kind.HURT);
        // jak w grze: zraniona postac na chwile przebiera nogami
        if (hurt.isEmpty()) am.walkSpeed = 1.5f;
        else if (!am.attackPlay.active()) playFirst(am.hurtPlay, hurt);
    }

    public void onDeath(Player player) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am == null) return;
        am.deathTicks = 0;
        am.attackPlay.entry = am.hurtPlay.entry = am.emotePlay.entry = am.jumpPlay.entry = null;
        playFirst(am.deathPlay, am.rig.of(ModelAnimation.Kind.DEATH));
    }

    public void onJump(Player player) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am != null) playFirst(am.jumpPlay, am.rig.of(ModelAnimation.Kind.JUMP));
    }

    private static void playFirst(Play play, List<AnimEntry> list) {
        if (!list.isEmpty()) play.start(list.get(0));
    }

    /** Nazwy emotek aktualnego modelu gracza. */
    public List<String> emotes(Player player) {
        ActiveModel am = active.get(player.getUniqueId());
        List<String> out = new ArrayList<>();
        if (am != null) for (AnimEntry e : am.rig.of(ModelAnimation.Kind.EMOTE)) out.add(e.anim().emoteName());
        return out;
    }

    /** Uruchamia emotke; konczy ja ruch, atak albo ponowne uzycie komendy. */
    public boolean playEmote(Player player, String name) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am == null) return false;
        for (AnimEntry e : am.rig.of(ModelAnimation.Kind.EMOTE)) {
            if (!e.anim().emoteName().equalsIgnoreCase(name)) continue;
            am.emotePlay.start(e);
            return true;
        }
        return false;
    }

    public boolean stopEmote(Player player) {
        ActiveModel am = active.get(player.getUniqueId());
        if (am == null || !am.emotePlay.active()) return false;
        am.emotePlay.stopping = true;
        return true;
    }

    private static int swingDuration(Player p) {
        PotionEffect haste = p.getPotionEffect(PotionEffectType.HASTE);
        if (haste != null) return Math.max(1, 6 - (1 + haste.getAmplifier()));
        PotionEffect fatigue = p.getPotionEffect(PotionEffectType.MINING_FATIGUE);
        if (fatigue != null) return 6 + (1 + fatigue.getAmplifier()) * 2;
        return 6;
    }

    // ------------------------------------------------------------ petla animacji

    public void tick() {
        long start = System.nanoTime();
        try {
            tickModels();
        } finally {
            tickNanos += (System.nanoTime() - start - tickNanos) / 100.0;
        }
    }

    /** Srednia praca pluginu w jednym ticku (ns). */
    private double tickNanos;

    /** Ile milisekund ticku serwera zajmuja modele (srednia z ostatnich sekund, /models info). */
    public double tickMillis() {
        return tickNanos / 1e6;
    }

    private void tickModels() {
        ticks++;
        if (ticks % 20 == 0) {
            lastUpdateRate = updateCounter;
            updateCounter = 0;
        }
        keepSelfHidden();
        if (active.isEmpty()) return;
        boolean visTick = ticks % VISIBILITY_INTERVAL == 0;
        if (visTick) {
            // model przeladowany (import, /models reload) - odtworz encje z nowa definicja
            for (ActiveModel am : new ArrayList<>(active.values())) {
                CatalogModel want = wanted(am.owner);
                if (want == null || want.spec != am.model.spec || !want.id.equals(am.model.id)) {
                    Player p = Bukkit.getPlayer(am.owner);
                    if (p != null && p.isOnline()) applyPlayer(p);
                }
            }
            refreshVisibility();
            for (ActiveModel am : active.values()) {
                remount(am);
                if (ticks % 20 == 0) checkTracked(am);
                Player p = Bukkit.getPlayer(am.owner);
                if (p != null) {
                    syncCamera(p, am);
                    syncGlow(p, am);
                }
            }
        }
        flyProjectiles();
        for (ActiveModel am : new ArrayList<>(active.values())) {
            Player p = Bukkit.getPlayer(am.owner);
            if (p == null || !p.isOnline()) {
                removeActive(am.owner);
                refreshVisibility();
                continue;
            }
            if (!allValid(am) || !inWorld(am, p.getWorld())) {
                // encje zniknely (np. /kill, rozladowany chunk) lub gracz zmienil swiat - odtworz model
                long last = lastRespawn.getOrDefault(am.owner, -1000L);
                if (ticks - last >= 40) {
                    lastRespawn.put(am.owner, ticks);
                    removeActive(am.owner);
                    applyPlayer(p);
                }
                continue;
            }
            // po dalekiej teleportacji encje trafiaja do niewczytanych chunkow i serwer gubi ich widzow - tworzymy je od nowa
            if (am.lastPos != null && am.lastPos.getWorld() == p.getWorld() && am.lastPos.distanceSquared(p.getLocation()) > FAR_JUMP * FAR_JUMP) {
                removeActive(am.owner);
                applyPlayer(p);
                continue;
            }
            pollServerSwing(p, am);
            // nikt nie widzi modelu - wystarczy rzadka aktualizacja, aby encje podazaly za graczem
            boolean audience = am.ownerSees || am.viewers > 0;
            if (!audience && (ticks + am.owner.hashCode()) % 20 != 0) {
                advanceState(p, am);
                continue;
            }
            updatePose(p, am, false);
        }
        if (armorDirty) {
            armorDirty = false;
            refreshVisibility();
        }
        for (ActiveModel am : active.values()) {
            Player p = Bukkit.getPlayer(am.owner);
            if (p != null) syncOwnArmor(p, settings.armor && am.ownerSees);
        }
    }

    private static boolean allValid(ActiveModel am) {
        for (Entity e : am.entities()) if (e == null || !e.isValid()) return false;
        return true;
    }

    /** Aktualizuje liczniki ruchu i zamachu bez liczenia pozy. */
    private void advanceState(Player player, ActiveModel am) {
        Location base = player.getLocation();
        am.lastPos = base;
        am.walkSpeed = 0f;
        if (am.swinging && ++am.swingTick >= am.swingDuration) {
            am.swinging = false;
            am.swingTick = 0;
        }
    }

    private enum ArmPose { EMPTY, ITEM, BLOCK, BOW, THROW_TRIDENT, CROSSBOW_CHARGE, CROSSBOW_HOLD, SPYGLASS, TOOT_HORN, BRUSH, EAT, DRINK }

    private void updatePose(Player player, ActiveModel am, boolean force) {
        Rig rig = am.rig;
        Location base = player.getLocation();
        World world = base.getWorld();
        if (world == null) return;
        float scalePx = HEIGHT_FACTOR * rig.spec.scale * (float) settings.modelScale * playerScale(player);
        float k = scalePx / 16f;
        float h = rig.h;
        am.age++;

        // --- ruch (jak WalkAnimationState w grze)
        Pose pose = player.getPose();
        boolean riding = player.isInsideVehicle();
        boolean sleeping = pose == Pose.SLEEPING;
        boolean gliding = player.isGliding() || pose == Pose.FALL_FLYING;
        boolean riptide = player.isRiptiding() || pose == Pose.SPIN_ATTACK;
        boolean visSwim = pose == Pose.SWIMMING;
        boolean crouch = pose == Pose.SNEAKING;
        double dx = 0, dy = 0, dz = 0;
        if (am.lastPos != null && am.lastPos.getWorld() == world) {
            dx = base.getX() - am.lastPos.getX();
            dy = base.getY() - am.lastPos.getY();
            dz = base.getZ() - am.lastPos.getZ();
        }
        am.lastPos = base;
        double dist = Math.sqrt(dx * dx + dz * dz);
        boolean teleported = dist > 4.0;
        updateElytra(am, gliding, crouch, dx, dy, dz);
        if (teleported) {
            am.walkPos = 0;
            am.walkSpeed = 0;
            dist = 0;
        } else {
            float target = riding || sleeping || player.isDead() ? 0f : (float) Math.min(dist * 4.0, 1.0);
            am.walkSpeed += (target - am.walkSpeed) * 0.4f;
            if (am.walkSpeed < 0.001f) am.walkSpeed = 0f;
            am.walkPos += am.walkSpeed;
            if (am.walkPos > 100000f) am.walkPos -= 100000f;
        }
        am.groundSpeed = (float) dist * 20f;
        am.deathTicks = player.isDead() ? am.deathTicks + 1 : 0;
        am.sneak += ((crouch ? 1f : 0f) - am.sneak) * 0.5f;
        if (Math.abs(am.sneak) < 0.001f) am.sneak = 0f;
        am.swim = approach(am.swim, visSwim ? 1f : 0f, 0.09f);
        am.glideTicks = gliding ? am.glideTicks + 1 : 0;
        float flyScale = Math.min(1f, am.glideTicks * am.glideTicks / 100f);
        am.fly = approach(am.fly, gliding || player.isFlying() ? 1f : 0f, 0.1f);
        // na elytrze rece i nogi machaja tym slabiej, im szybszy lot (HumanoidModel.setupAnim, speedValue)
        float limbs = 1f;
        if (am.glideTicks > 4) {
            float v = (float) ((dx * dx + dy * dy + dz * dz) / 0.2);
            limbs = 1f / Math.max(1f, v * v * v);
        }
        float sit = riding ? 1f : 0f;
        if (am.swinging && ++am.swingTick >= am.swingDuration) {
            am.swinging = false;
            am.swingTick = 0;
        }
        float attack = am.swinging ? am.swingTick / (float) am.swingDuration : 0f;

        if (Float.isNaN(am.bodyYaw) || riding || sleeping) am.bodyYaw = player.getBodyYaw();
        else am.bodyYaw = turnBody(am.bodyYaw, base.getYaw(), teleported ? 0 : dx, teleported ? 0 : dz, attack > 0f, player.isBlocking());
        float bodyYaw = am.bodyYaw;
        float netHeadYaw = wrapDegrees(base.getYaw() - bodyYaw);
        float pitch = base.getPitch();
        float hx = pitch * DEG, hy = netHeadYaw * DEG;
        boolean rightMain = player.getMainHand() != MainHand.LEFT;

        ItemStack mainStack = player.getInventory().getItemInMainHand();
        ItemStack offStack = player.getInventory().getItemInOffHand();
        boolean holdsRight = !(rightMain ? mainStack : offStack).getType().isAir();
        boolean holdsLeft = !(rightMain ? offStack : mainStack).getType().isAir();

        // --- animacje z Blockbench (wartosci dodawane do pozycji spoczynkowej czesci)
        int n = rig.n;
        float[][] bbRot = new float[n][3], bbPos = new float[n][3], bbScale = new float[n][];
        List<AnimEntry> playing = new ArrayList<>();
        boolean fullSneak = false;
        if (!rig.anims.isEmpty()) {
            float dt = 0.05f;
            float life = am.age * dt;
            float other = Math.max(am.swim, Math.max(am.fly, sit));
            float move = Math.min(1f, am.walkSpeed * 1.5f);
            am.moving = move;
            float wIdle = (1f - move) * (1f - other);
            float wWalk = move * (1f - other);
            boolean hasWalk = !rig.of(ModelAnimation.Kind.WALK).isEmpty(), hasRun = !rig.of(ModelAnimation.Kind.RUN).isEmpty();
            am.run = approach(am.run, hasRun && (player.isSprinting() || !hasWalk) ? 1f : 0f, 0.2f);
            float creep = rig.of(ModelAnimation.Kind.SNEAK_WALK).isEmpty() ? 0f : move;
            advanceGait(am, dx, dz, teleported, k, creep * am.sneak);
            Molang.Ctx ctx = am.ctx;
            ctx.lifeTime = life;
            ctx.groundSpeed = am.groundSpeed;
            ctx.moveSpeed = am.walkSpeed;
            ctx.onGround = player.isOnGround() ? 1f : 0f;
            ctx.sneaking = crouch ? 1f : 0f;
            ctx.headPitch = pitch;
            ctx.headYaw = netHeadYaw;
            float[] hold = new float[n];
            for (int i = 0; i < n; i++) {
                // rece stale uniesione przez animacje (zombie) z przedmiotem opuszczaja sie, by nie zaslanial twarzy
                hold[i] = rig.role[i] == ARM_R && holdsRight || rig.role[i] == ARM_L && holdsLeft ? HOLD_LOOP : 1f;
            }
            Layers layers = new Layers(ctx, bbRot, bbPos, bbScale, playing);
            // kolejnosc warstw: ruch, pozy, a na wierzchu animacje jednorazowe
            for (AnimEntry e : rig.of(ModelAnimation.Kind.LOOP)) layers.add(e, life, 1f, hold);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.IDLE)) layers.add(e, life, wIdle, hold);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.WALK)) layers.add(e, am.walkAnimTime * e.anim().effectiveLength(), wWalk * (1f - am.run), null, rig.leg, am.walkGain);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.RUN)) layers.add(e, am.walkAnimTime * e.anim().effectiveLength(), wWalk * am.run, null, rig.leg, am.runGain);
            updateFidget(am, wIdle);
            if (am.fidgetPlay.active()) layers.add(am.fidgetPlay.entry, am.fidgetPlay.time, am.fidgetPlay.weight() * wIdle, null);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.SNEAK)) {
                fullSneak |= e.anim().override;
                layers.add(e, life, am.sneak * (1f - creep), null);
            }
            for (AnimEntry e : rig.of(ModelAnimation.Kind.SNEAK_WALK)) layers.add(e, am.walkAnimTime * e.anim().effectiveLength(), am.sneak * creep, null, rig.leg, am.sneakGain);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.SWIM)) layers.add(e, life, am.swim, null);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.FLY)) layers.add(e, life, am.fly, null);
            for (AnimEntry e : rig.of(ModelAnimation.Kind.SIT)) layers.add(e, life, sit, null);
            // emotke przerywa ruch, kucanie, wejscie do pojazdu
            if (move > 0.15f || crouch || other > 0.1f) am.emotePlay.stopping = true;
            float[] still = new float[n];
            for (int i = 0; i < n; i++) still[i] = rig.lower[i] ? 1f - Math.max(move, sit) : 1f;
            for (Play p : new Play[]{am.jumpPlay, am.emotePlay, am.hurtPlay, am.attackPlay, am.deathPlay}) {
                if (!p.active()) continue;
                boolean fullBody = p == am.deathPlay || p == am.emotePlay || !p.entry.anim().override;
                layers.add(p.entry, p.time, p.weight(), fullBody ? null : still);
                p.advance(dt);
            }
            if (!player.isDead()) am.deathPlay.entry = null;
        }
        boolean[] noWalk = suppressed(playing, ModelAnimation.Kind.WALK, ModelAnimation.Kind.RUN, ModelAnimation.Kind.SNEAK_WALK);
        boolean[] noAttack = suppressed(playing, ModelAnimation.Kind.ATTACK);
        boolean[] noSneak = suppressed(playing, ModelAnimation.Kind.SNEAK);
        if (fullSneak) java.util.Arrays.fill(noSneak, true);
        boolean[] noSit = suppressed(playing, ModelAnimation.Kind.SIT);
        boolean[] noSwim = suppressed(playing, ModelAnimation.Kind.SWIM);
        boolean[] noFly = suppressed(playing, ModelAnimation.Kind.FLY);

        // --- katy jak w HumanoidModel (konwencja gry: X w dol, os Y modelu w dol)
        float[][] vr = new float[6][3];
        float[][] vo = new float[6][3];
        float headX = hx;
        if (gliding && !noFly[HEAD]) headX = -PI / 4f;
        else if (am.swim > 0f && !noSwim[HEAD]) headX = rotLerp(am.swim, hx, visSwim ? -PI / 4f : hx);
        vr[HEAD][0] = headX;
        vr[HEAD][1] = hy;
        float wp = am.walkPos * 0.6662f, ws = am.walkSpeed * limbs;
        for (int r : new int[]{ARM_R, ARM_L, LEG_R, LEG_L}) {
            if (noWalk[r]) continue;
            // czesci z wlasna animacja lotu przestaja w locie maszerowac
            float amp = ws * (r == LEG_R || r == LEG_L ? 1.4f : 1f) * (noFly[r] ? 1f - am.fly : 1f);
            vr[r][0] = (float) Math.cos(r == ARM_R || r == LEG_L ? wp + PI : wp) * amp;
        }
        if (riding) {
            if (!noSit[ARM_R]) vr[ARM_R][0] += -PI / 5f;
            if (!noSit[ARM_L]) vr[ARM_L][0] += -PI / 5f;
            if (!noSit[LEG_R]) vr[LEG_R] = new float[]{-1.4137167f, PI / 10f, 0.07853982f};
            if (!noSit[LEG_L]) vr[LEG_L] = new float[]{-1.4137167f, -PI / 10f, -0.07853982f};
        }

        // modele bez wlasnych animacji: w skoku podkurczaja nogi i rozkladaja rece, w sprincie pochylaja sie do przodu
        boolean calm = riding || sleeping || gliding || riptide || player.isDead() || player.isFlying() || player.isClimbing() || am.swim > 0f || player.isInWater();
        boolean jumps = rig.of(ModelAnimation.Kind.JUMP).isEmpty();
        am.air = approach(am.air, jumps && !calm && !player.isOnGround() ? 1f : 0f, player.isOnGround() ? 0.34f : 0.2f);
        am.lean = approach(am.lean, rig.of(ModelAnimation.Kind.RUN).isEmpty() && !calm && player.isSprinting() && !crouch ? 1f : 0f, 0.15f);
        if (am.air > 0f) {
            float a = am.air * am.air * (3f - 2f * am.air), fall = clamp((float) -dy * 1.2f, 0f, 1f) * a;
            for (int r : new int[]{ARM_R, ARM_L, LEG_R, LEG_L}) vr[r][0] *= 1f - 0.6f * a;
            vr[LEG_R][0] -= 0.45f * a;
            vr[LEG_L][0] += 0.3f * a;
            if (!holdsRight) vr[ARM_R][2] += 0.3f * a + 0.7f * fall;
            if (!holdsLeft) vr[ARM_L][2] -= 0.3f * a + 0.7f * fall;
        }

        // katy rak zwyklej postaci (bez zmian z animacji modelu): przy jej dloni klient wlasciciela rysuje przedmiot
        float[][] cv = new float[6][3];
        cv[ARM_R][0] = (float) Math.cos(wp + PI) * ws + (riding ? -PI / 5f : 0f);
        cv[ARM_L][0] = (float) Math.cos(wp) * ws + (riding ? -PI / 5f : 0f);

        // pozy rak zalezne od przedmiotow
        ArmPose mainPose = armPose(player, mainStack, EquipmentSlot.HAND, am);
        ArmPose offPose = armPose(player, offStack, EquipmentSlot.OFF_HAND, am);
        ArmPose rightPose = rightMain ? mainPose : offPose;
        ArmPose leftPose = rightMain ? offPose : mainPose;
        if (twoHanded(rightPose)) leftPose = (rightMain ? offStack : mainStack).getType().isAir() ? ArmPose.EMPTY : ArmPose.ITEM;
        if (twoHanded(leftPose)) rightPose = (rightMain ? mainStack : offStack).getType().isAir() ? ArmPose.EMPTY : ArmPose.ITEM;
        int useTicks = player.getActiveItemUsedTime();
        ItemStack using = player.getActiveItem();
        if (rightMain) {
            for (float[][] v : new float[][][]{vr, cv}) {
                poseArm(v, rig.cross, false, leftPose, hx, hy, crouch, useTicks, using);
                poseArm(v, rig.cross, true, rightPose, hx, hy, crouch, useTicks, using);
            }
        } else {
            for (float[][] v : new float[][][]{vr, cv}) {
                poseArm(v, rig.cross, true, rightPose, hx, hy, crouch, useTicks, using);
                poseArm(v, rig.cross, false, leftPose, hx, hy, crouch, useTicks, using);
            }
        }

        float liftR = rightPose == ArmPose.ITEM && rig.liftR > 0f ? Math.max(0f, rig.liftR - PI / 10f) + 0.35f * am.sneak : 0f;
        float liftL = leftPose == ArmPose.ITEM && rig.liftL > 0f ? Math.max(0f, rig.liftL - PI / 10f) + 0.35f * am.sneak : 0f;
        vr[ARM_R][0] -= liftR;
        vr[ARM_L][0] -= liftL;

        // zamach reki (setupAttackAnimation)
        float bodyTwist = 0f;
        if (attack > 0f) {
            boolean leftArm = am.swingOffhand == rightMain;
            int arm = leftArm ? ARM_L : ARM_R;
            bodyTwist = (float) Math.sin(Math.sqrt(attack) * PI * 2f) * 0.2f;
            if (leftArm) bodyTwist = -bodyTwist;
            swingArm(cv[arm], attack, vr[HEAD][0], bodyTwist);
            cv[BODY][1] = bodyTwist;
            if (noAttack[BODY]) bodyTwist = 0f;
            if (!noAttack[arm]) swingArm(vr[arm], attack, vr[HEAD][0], bodyTwist);
        }
        vr[BODY][1] = bodyTwist;

        // kucanie (ramiona i glowa sa przyczepione do tulowia, wiec dziedzicza jego pochylenie)
        float sn = am.sneak;
        boolean hasBody = rig.body >= 0;
        vr[BODY][0] += 0.17f * am.lean;
        if (sn > 0f) {
            if (!noSneak[BODY]) {
                vr[BODY][0] += 0.5f * sn;
                vo[BODY][1] += 3.2f * sn;
            }
            for (int arm : new int[]{ARM_R, ARM_L}) {
                if (noSneak[arm]) continue;
                if (hasBody) vr[arm][0] += (0.4f - 0.5f) * sn;
                else {
                    vr[arm][0] += 0.4f * sn;
                    vo[arm][1] += 3.2f * sn;
                }
            }
            if (!noSneak[HEAD]) vo[HEAD][1] += (hasBody ? 1.0f : 4.2f) * sn;
            if (!noSneak[LEG_R]) vo[LEG_R][2] += 4f * sn;
            if (!noSneak[LEG_L]) vo[LEG_L][2] += 4f * sn;
        }
        // oddech: lekkie kolysanie rak w miejscu
        float age = am.age;
        // bez kolysania (idle-sway: false) stojacy model nie zmienia sie, wiec nie wysyla zadnych aktualizacji
        float sway = settings.idleSway ? 1f : 0f;
        if (rightPose != ArmPose.SPYGLASS) {
            vr[ARM_R][2] += ((float) Math.cos(age * 0.09f) * 0.05f) * sway + 0.05f;
            vr[ARM_R][0] += (float) Math.sin(age * 0.067f) * 0.05f * sway;
        }
        if (leftPose != ArmPose.SPYGLASS) {
            vr[ARM_L][2] -= ((float) Math.cos(age * 0.09f) * 0.05f) * sway + 0.05f;
            vr[ARM_L][0] -= (float) Math.sin(age * 0.067f) * 0.05f * sway;
        }
        // plywanie: ramiona pracuja nad glowa, nogi wykonuja ruch nozycowy
        if (am.swim > 0f) {
            float s = am.swim;
            float stroke = (float) Math.max(0, Math.sin(age * 0.26f));
            float kick = (float) Math.cos(age * 0.6f) * 0.35f;
            if (!noSwim[ARM_R]) {
                vr[ARM_R][0] = lerp(s, vr[ARM_R][0], -PI * 0.9f + stroke * 0.9f);
                vr[ARM_R][2] = lerp(s, vr[ARM_R][2], -0.25f - stroke * 0.9f);
            }
            if (!noSwim[ARM_L]) {
                vr[ARM_L][0] = lerp(s, vr[ARM_L][0], -PI * 0.9f + stroke * 0.9f);
                vr[ARM_L][2] = lerp(s, vr[ARM_L][2], 0.25f + stroke * 0.9f);
            }
            if (!noSwim[LEG_R]) vr[LEG_R][0] = lerp(s, vr[LEG_R][0], kick);
            if (!noSwim[LEG_L]) vr[LEG_L][0] = lerp(s, vr[LEG_L][0], -kick);
        }

        cv[BODY][0] = 0.5f * sn;
        cv[ARM_R][0] -= 0.1f * sn;
        cv[ARM_L][0] -= 0.1f * sn;
        cv[ARM_R][2] += 0.05f;
        cv[ARM_L][2] -= 0.05f;

        // celowanie, tarcza, jedzenie: poze reki ustala przedmiot, wiec animacja chodu czy spoczynku jej nie przechyla
        boolean acts = am.attackPlay.active() || am.emotePlay.active() || am.deathPlay.active();
        am.aimR = approach(am.aimR, !acts && (aims(rightPose) || twoHanded(leftPose)) ? 1f : 0f, 0.25f);
        am.aimL = approach(am.aimL, !acts && (aims(leftPose) || twoHanded(rightPose)) ? 1f : 0f, 0.25f);
        if (am.aimR > 0f || am.aimL > 0f) {
            for (int i = 0; i < n; i++) {
                float keep = rig.armSide[i] == 1 ? 1f - am.aimR : rig.armSide[i] == 2 ? 1f - am.aimL : 1f;
                if (keep < 1f) for (int a = 0; a < 3; a++) bbRot[i][a] *= keep;
            }
        }

        // --- uklad czesci bez animacji kodowej (spoczynek + animacje Blockbench)
        Matrix4f[] nf = Rig.pose(rig, bbRot, bbPos, bbScale, loose(am, dx, dy, dz, teleported, bodyYaw, base.getYaw(), hx, k));
        // --- animacja kodowa w ukladzie modelu: tulow pochyla sie wokol szyi, ramiona i glowa sa do niego przyczepione
        Matrix4f[] cf = new Matrix4f[n];
        for (int i = 0; i < n; i++) {
            if (rig.role[i] != BODY) continue;
            float[] pv = rig.pivot[i];
            Vector3f lean = nf[i].transformPosition(new Vector3f(pv[0], rig.topY[i], pv[2]));
            cf[i] = around(lean, vr[BODY], vo[BODY], h);
        }
        Matrix4f cBody = hasBody ? cf[rig.body] : null;
        for (int idx = 0; idx < n; idx++) {
            int i = rig.order[idx];
            int r = rig.role[i];
            if (r == BODY) continue;
            if (r == ARM_R || r == ARM_L || r == HEAD || r == LEG_R || r == LEG_L) {
                float[] pv = rig.pivot[i];
                Vector3f p = nf[i].transformPosition(new Vector3f(pv[0], pv[1], pv[2]));
                if (r == ARM_R || r == ARM_L) {
                    Matrix4f local = around(p, vr[r], vo[r], h);
                    cf[i] = cBody != null ? new Matrix4f(cBody).mul(local) : local;
                } else if (r == HEAD) {
                    // glowa podaza za tulowiem, ale patrzy tam, gdzie gracz (bez dziedziczenia pochylenia)
                    Matrix4f local = around(p, vr[r], vo[r], h);
                    if (cBody != null) {
                        Vector3f moved = cBody.transformPosition(new Vector3f(p));
                        local = new Matrix4f().translation(moved.sub(p)).mul(local);
                    }
                    cf[i] = local;
                } else {
                    cf[i] = around(p, vr[r], vo[r], h);
                }
            } else {
                cf[i] = rig.parent[i] >= 0 ? cf[rig.parent[i]] : null;
            }
        }

        // --- uklad korzenia: obrot ciala, pozy calej postaci
        Matrix4f root = new Matrix4f();
        if (am.sneak > 0f && !fullSneak) root.translate(0f, -2f * h * am.sneak, 0f);
        BlockFace bed = sleeping ? bedFacing(player) : null;
        if (sleeping) {
            // jak w grze: obrot wg kierunku lozka, a bez lozka wg obrotu ciala
            float rot;
            if (bed != null) {
                float off = (rig.topPx * k - 0.35f) / k;
                root.translate(-bed.getModX() * off, 0f, -bed.getModZ() * off);
                rot = switch (bed) {
                    case SOUTH -> 90f;
                    case NORTH -> 270f;
                    case EAST -> 180f;
                    default -> 0f;
                };
            } else {
                rot = bodyYaw; // LivingEntityRenderer.setupRotations: YP(bodyRot) gdy brak lozka
            }
            root.rotateY(rot * DEG).rotateZ(90f * DEG).rotateY(270f * DEG);
        } else {
            root.rotateY((180f - bodyYaw) * DEG);
            // bez wlasnej animacji smierci model przewraca sie na bok jak zwykla postac
            if (am.deathTicks > 0 && rig.of(ModelAnimation.Kind.DEATH).isEmpty()) {
                root.rotateZ(Math.min(1f, (float) Math.sqrt((am.deathTicks - 1) / 20f * 1.6f)) * 90f * DEG);
            }
            if (riptide) {
                root.rotateX((-90f - pitch) * DEG).rotateY(am.age * -75f * DEG);
            } else if (gliding) {
                root.rotateX(flyScale * (-90f - pitch) * DEG);
            } else if (am.swim > 0f) {
                float target = player.isInWater() ? -90f - pitch : -90f;
                root.rotateX(am.swim * target * DEG);
                if (visSwim) root.translate(0f, -16f * h, 0.3f * 16f * h);
            }
        }

        // --- czesci modelu
        Matrix4f[] g = new Matrix4f[n];
        for (int i = 0; i < n; i++) {
            Matrix4f m = new Matrix4f(root);
            if (cf[i] != null) m.mul(cf[i]);
            g[i] = m.mul(nf[i]);
        }
        am.pose = g;
        am.poseBase = base;
        am.posePx = k;
        updateFlash(am);
        boolean scaleChanged = am.lastScale != scalePx;
        am.lastScale = scalePx;
        float shadow = shadow(player, am);
        if (am.root.getShadowRadius() != shadow) am.root.setShadowRadius(shadow);
        updateArmor(player, am);
        Vector3f tmpV = new Vector3f();
        int others = am.viewers;
        // czesci jada na encji prowadzacej, wiec wystarczy przesunac ja (takze bez widzow, zeby nie zostala w starym chunku)
        float height = (float) player.getHeight();
        boolean stood = am.lastHeight != height;
        am.lastHeight = height;
        currentRecipients = Math.max(others, 1);
        moveRoot(am.root, flat(base, 0));
        currentRecipients = 1;
        moveRoot(am.ownRoot, flat(base, height));
        if (am.ownerSees) mountOwn(player, am);
        // drobne, powolne zmiany (np. kolysanie rak w spoczynku) zbieramy i wysylamy co SLOW_TICKS tickow
        boolean slowTick = am.age % SLOW_TICKS == 0;
        // wlasciciel w F5: przedmiot rysuje jego klient przy dloni zwyklej postaci, wiec w jego kopii modelu
        // reka obraca sie w barku (i w razie potrzeby zmienia dlugosc) tak, by dlon trafila w ten przedmiot
        OwnArm ownR = null, ownL = null;
        if (am.ownerSees && !sleeping && !gliding && !riptide && am.swim <= 0f) {
            float vf = VANILLA_SCALE / scalePx;
            Matrix4f cr = new Matrix4f().translation(0f, 2f * (h - vf) * sn, 0f).mul(root)
                    .mul(around(new Vector3f(0f, 24f * vf, 0f), cv[BODY], new float[]{0f, 3.2f * sn, 0f}, vf));
            if (holdsRight) ownR = OwnArm.reach(g, rig.armR, rig.pivot, rig.gripR, clientHand(cr, cv[ARM_R], 1f, vf));
            if (holdsLeft) ownL = OwnArm.reach(g, rig.armL, rig.pivot, rig.gripL, clientHand(cr, cv[ARM_L], -1f, vf));
        }
        boolean ownForce = force || scaleChanged || stood;
        int own = am.ownerSees ? 1 : 0;
        for (PartState ps : am.parts) {
            int i = ps.partIndex;
            float[] pv = rig.pivot[i];
            g[i].transformPosition(tmpV.set(pv[0] - ps.shift.x, pv[1] - ps.shift.y, pv[2] - ps.shift.z));
            Matrix4f mat = new Matrix4f().set3x3(g[i]).scale(scalePx);
            // jak w grze: elytra zastepuje peleryne
            if (rig.cape[i] && wearsElytra(am)) mat.scale(0.001f);
            // kazda kopia tylko wtedy, gdy ktos ja widzi; niewidoczna dogoni stan, gdy pojawi sie widz
            sync(ps.display, ps.lastMat, new Vector3f(tmpV).mul(k), mat, others, force || scaleChanged, slowTick);
            OwnArm oa = rig.armSide[i] == 1 ? ownR : rig.armSide[i] == 2 ? ownL : null;
            if (oa == null) {
                sync(ps.own, ps.lastOwnMat, new Vector3f(tmpV).mul(k).sub(0f, height, 0f), mat, own, ownForce, slowTick);
            } else {
                sync(ps.own, ps.lastOwnMat, oa.point(tmpV).mul(k).sub(0f, height, 0f), oa.rotation(g[i]), oa.scale(g[i]).mul(scalePx), own,
                        ownForce, slowTick);
            }
        }

        for (ArmorState as : am.armor) {
            int i = as.fit.part();
            as.spread(am.wingX, am.wingY, am.wingZ);
            Vector3f c = g[i].transformPosition(tmpV.set(as.center));
            Vector3f s = g[i].getScale(new Vector3f()).mul(as.size).mul(scalePx);
            Quaternionf q = g[i].getUnnormalizedRotation(new Quaternionf()).mul(as.tilt);
            sync(as.display, as.lastMat, new Vector3f(c).mul(k), q, s, others, force || scaleChanged, slowTick);
            OwnArm oa = rig.armSide[i] == 1 ? ownR : rig.armSide[i] == 2 ? ownL : null;
            Vector3f at = new Vector3f(c);
            if (oa != null) {
                at = oa.point(c);
                q = oa.rotation(g[i]).mul(as.tilt);
                s = oa.scale(g[i]).mul(as.size).mul(scalePx);
            }
            sync(as.own, as.lastOwnMat, at.mul(k).sub(0f, height, 0f), q, s, own, ownForce, slowTick);
        }

        if (am.hat != null && others > 0) {
            // proporcje jak w grze: blok ma 10 px przy glowie 8 px, a glowa moba (8 px na dole bloku) jest powiekszona 1,1875 razy
            float[] b = rig.headBox;
            Matrix4f hg = g[rig.head];
            boolean skull = ArmorItems.isSkull(am.lastHat);
            Vector3f s = new Vector3f(b[3] - b[0], b[4] - b[1], b[5] - b[2]).div(9.9f).mul(skull ? 1.1875f : 0.625f);
            Vector3f c = hg.transformPosition(tmpV.set((b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f + (skull ? 4f * s.y : 0f), (b[2] + b[5]) / 2f));
            sync(am.hat, am.lastHatMat, new Vector3f(c).mul(k), hg.getUnnormalizedRotation(new Quaternionf()).rotateY(skull ? 0f : PI),
                    s.mul(hg.getScale(new Vector3f())).mul(scalePx), others, force || scaleChanged, slowTick);
        }

        // --- oswietlenie jak w grze: cala postac swieci swiatlem z miejsca gracza, a nie z pozycji kazdej czesci
        // (bez tego czesc lub przedmiot wchodzacy w blok - np. przy stawianiu bloku - robi sie czarny)
        if (force || am.age % 4 == 0 || am.lastLight < 0) updateLight(player, am);

        // --- przedmioty w dloniach (widza je tylko inni gracze)
        if (others == 0) {
            am.lastRightMat.zero();
            am.lastLeftMat.zero();
            currentRecipients = 0;
            if (am.age % 20 == 0) moveDisplay(am.nametag, flat(base, 0), false);
        } else if (settings.heldItems) {
            currentRecipients = others;
            float itemScale = Math.max(0.45f, Math.min(1.8f, scalePx)) * rig.spec.itemScale;
            ItemStack rightStack = rightMain ? mainStack : offStack;
            ItemStack leftStack = rightMain ? offStack : mainStack;
            am.lastRight = updateHeldItem(am.rightItem, rightStack, am.lastRight);
            am.lastLeft = updateHeldItem(am.leftItem, leftStack, am.lastLeft);
            placeHeldItem(am, am.rightItem, true, g, root, cBody, vr, vo, k, itemScale, force, slowTick);
            placeHeldItem(am, am.leftItem, false, g, root, cBody, vr, vo, k, itemScale, force, slowTick);
        }

        // --- nick nad glowa (tylko dla innych graczy)
        currentRecipients = Math.max(1, others);
        if (settings.nametags && am.nametag != null && others > 0) {
            if (force || am.age % 20 == 1 || am.lastName == null) {
                Component name = player.teamDisplayName();
                if (!name.equals(am.lastName)) {
                    am.lastName = name;
                    am.nametag.text(name);
                }
            }
            int mode = crouch ? 1 : 0;
            if (mode != am.nameMode) {
                am.nameMode = mode;
                // jak w grze: skradajacy sie gracz ma przygaszony nick, niewidoczny przez sciany i z mniejszej odleglosci
                am.nametag.setSeeThrough(mode == 0);
                am.nametag.setTextOpacity(mode == 0 ? (byte) -1 : (byte) 0x40);
                am.nametag.setViewRange(mode == 0 ? 1.0f : 0.5f);
            }
            double ratio = Math.max(0.1, player.getHeight() / 1.8);
            double nameY = rig.topPx * k * ratio + 0.3;
            moveDisplay(am.nametag, new Location(world, base.getX(), base.getY() + nameY, base.getZ()), force);
        }
        currentRecipients = 1;
    }

    private static final Display.Brightness FULL_BRIGHT = new Display.Brightness(15, 15);

    private static void updateLight(Player player, ActiveModel am) {
        org.bukkit.block.Block b = player.getEyeLocation().getBlock();
        int block = b.getLightFromBlocks(), sky = b.getLightFromSky();
        if (player.getFireTicks() > 0) block = 15; // plonaca postac jest w pelni jasna
        int key = block * 16 + sky;
        if (key == am.lastLight) return;
        am.lastLight = key;
        Display.Brightness br = new Display.Brightness(block, sky);
        for (PartState ps : am.parts) {
            if (ps.glow) continue;
            if (ps.display != null && ps.display.isValid()) ps.display.setBrightness(br);
            if (ps.own != null && ps.own.isValid()) ps.own.setBrightness(br);
        }
        for (ArmorState as : am.armor) {
            if (as.display.isValid()) as.display.setBrightness(br);
            if (as.own.isValid()) as.own.setBrightness(br);
        }
        if (am.rightItem != null && am.rightItem.isValid()) am.rightItem.setBrightness(br);
        if (am.leftItem != null && am.leftItem.isValid()) am.leftItem.setBrightness(br);
        if (am.hat != null && am.hat.isValid()) am.hat.setBrightness(br);
    }

    /** Role, ktorych kodowy ruch zastepuja wlasnie grajace animacje podanych rodzajow. */
    private static boolean[] suppressed(List<AnimEntry> playing, ModelAnimation.Kind... kinds) {
        boolean[] out = new boolean[6];
        for (AnimEntry e : playing) {
            for (ModelAnimation.Kind k : kinds) {
                if (e.kind() != k) continue;
                for (int r = 0; r < 6; r++) out[r] |= e.roles()[r];
            }
        }
        return out;
    }

    /** Co kilkanascie sekund stojaca postac wykonuje losowy gest. */
    private static void updateFidget(ActiveModel am, float wIdle) {
        List<AnimEntry> list = am.rig.of(ModelAnimation.Kind.FIDGET);
        if (list.isEmpty()) return;
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        if (am.fidgetPlay.active()) {
            am.fidgetPlay.advance(0.05f);
            if (!am.fidgetPlay.active() || wIdle < 0.05f) {
                am.fidgetPlay.entry = null;
                am.nextFidget = am.age + rnd.nextInt(200, 500);
            }
        } else if (am.age >= am.nextFidget && wIdle > 0.95f && !am.emotePlay.active()) {
            am.fidgetPlay.start(list.get(rnd.nextInt(list.size())));
        }
    }

    /** Sklada animacje z Blockbench w jedna poze (wartosci dodawane do pozycji spoczynkowej czesci). */
    private record Layers(Molang.Ctx ctx, float[][] rot, float[][] pos, float[][] scale, List<AnimEntry> playing) {
        /** @param partWeight dodatkowa waga dla kazdej czesci albo null */
        void add(AnimEntry e, float time, float weight, float[] partWeight) {
            add(e, time, weight, partWeight, null, 1f);
        }

        /** @param legs czesci, ktorych wymach jest mnozony przez gain (dluzszy krok) */
        void add(AnimEntry e, float time, float weight, float[] partWeight, boolean[] legs, float gain) {
            if (weight <= 0.001f) return;
            float at = e.anim().wrapTime(time);
            if (at < 0f) return;
            playing.add(e);
            ctx.animTime = at;
            boolean over = e.anim().override;
            float[] tmp = new float[3];
            for (int b = 0; b < e.partIdx().length; b++) {
                int i = e.partIdx()[b];
                if (i < 0) continue;
                float w = weight, own = partWeight == null ? 1f : partWeight[i];
                float more = legs != null && legs[i] ? gain : 1f;
                if (over) {
                    w *= own;
                    own = 1f;
                    for (int c = 0; c < 3; c++) {
                        rot[i][c] *= 1f - w;
                        pos[i][c] *= 1f - w;
                        if (scale[i] != null) scale[i][c] = 1f + (scale[i][c] - 1f) * (1f - w);
                    }
                }
                ModelAnimation.BoneTrack tr = e.anim().bones.get(b);
                if (ModelAnimation.sample(tr.rotation, at, ctx, tmp)) {
                    // konwencja Blockbench: obrot X i Y odwrocony
                    rot[i][0] -= tmp[0] * w * own * more;
                    rot[i][1] -= tmp[1] * w;
                    rot[i][2] += tmp[2] * w;
                }
                if (ModelAnimation.sample(tr.position, at, ctx, tmp)) {
                    pos[i][0] -= tmp[0] * w;
                    pos[i][1] += tmp[1] * w;
                    pos[i][2] += tmp[2] * w;
                }
                if (ModelAnimation.sample(tr.scale, at, ctx, tmp)) {
                    if (scale[i] == null) scale[i] = new float[]{1f, 1f, 1f};
                    for (int c = 0; c < 3; c++) scale[i][c] *= 1f + (tmp[c] - 1f) * w;
                }
            }
        }
    }

    /** Uklad przedmiotu w dloni: grupa item_right/item_left z Blockbench albo koniec reki. */
    private void placeHeldItem(ActiveModel am, ItemDisplay disp, boolean right, Matrix4f[] g, Matrix4f root, Matrix4f cBody,
                               float[][] vr, float[][] vo, float k, float itemScale, boolean force, boolean slowTick) {
        if (disp == null || !disp.isValid()) return;
        Rig rig = am.rig;
        int item = right ? rig.itemR : rig.itemL;
        int arm = right ? rig.armR : rig.armL;
        Matrix4f frame;
        float[] anchor;
        if (item >= 0) {
            frame = g[item];
            anchor = rig.pivot[item];
        } else if (arm >= 0) {
            frame = g[arm];
            anchor = right ? rig.handR : rig.handL;
        } else {
            // model bez rak: przedmiot unosi sie obok postaci i porusza tak, jakby trzymala go reka gracza
            int r = right ? ARM_R : ARM_L;
            float side = right ? 1f : -1f, h = rig.h;
            frame = new Matrix4f(root);
            if (cBody != null) frame.mul(cBody);
            frame.mul(around(new Vector3f(side * 7f * h, 22f * h, 0f), vr[r], vo[r], h));
            anchor = new float[]{side * 8f * h, 12f * h, -2f * h};
        }
        Vector3f p = frame.transformPosition(new Vector3f(anchor[0], anchor[1], anchor[2]));
        Matrix4f mat = new Matrix4f().set3x3(frame).rotate(ITEM_ROT).scale(itemScale);
        sync(disp, right ? am.lastRightMat : am.lastLeftMat, p.mul(k), mat, currentRecipients, force, slowTick);
    }

    /** Ustawia przedmiot tylko wtedy, gdy sie zmienil (zmiana slotu, podniesienie, wyrzucenie, zamiana rak). */
    private static ItemStack updateHeldItem(ItemDisplay disp, ItemStack now, ItemStack last) {
        if (disp == null || !disp.isValid()) return last;
        boolean empty = now == null || now.getType().isAir();
        boolean lastEmpty = last == null || last.getType().isAir();
        if (empty && lastEmpty) return last;
        if (!empty && !lastEmpty && now.isSimilar(last)) return last;
        ItemStack copy = empty ? null : now.clone();
        if (copy != null) copy.setAmount(1);
        disp.setItemStack(copy);
        return copy;
    }

    private static ArmPose armPose(Player player, ItemStack stack, EquipmentSlot hand, ActiveModel am) {
        if (stack == null || stack.getType().isAir()) return ArmPose.EMPTY;
        Material type = stack.getType();
        boolean usingThis = player.hasActiveItem() && player.getActiveItemHand() == hand;
        if (usingThis) {
            if (player.isBlocking() || type == Material.SHIELD) return ArmPose.BLOCK;
            if (type == Material.BOW) return ArmPose.BOW;
            if (type == Material.CROSSBOW) return ArmPose.CROSSBOW_CHARGE;
            if (type == Material.TRIDENT || type.name().endsWith("_SPEAR")) return ArmPose.THROW_TRIDENT;
            if (type == Material.SPYGLASS) return ArmPose.SPYGLASS;
            if (type == Material.GOAT_HORN) return ArmPose.TOOT_HORN;
            if (type == Material.BRUSH) return ArmPose.BRUSH;
            ArmPose consume = consumePose(stack);
            if (consume != null) return consume;
        }
        if (!am.swinging && type == Material.CROSSBOW && stack.getItemMeta() instanceof CrossbowMeta cm && cm.hasChargedProjectiles()) {
            return ArmPose.CROSSBOW_HOLD;
        }
        return ArmPose.ITEM;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static ArmPose consumePose(ItemStack stack) {
        try {
            io.papermc.paper.datacomponent.item.Consumable c = stack.getData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE);
            if (c != null) {
                return switch (c.animation()) {
                    case DRINK -> ArmPose.DRINK;
                    case EAT -> ArmPose.EAT;
                    case BLOCK -> ArmPose.BLOCK;
                    case BOW -> ArmPose.BOW;
                    case SPYGLASS -> ArmPose.SPYGLASS;
                    case TOOT_HORN -> ArmPose.TOOT_HORN;
                    case BRUSH -> ArmPose.BRUSH;
                    case TRIDENT, SPEAR -> ArmPose.THROW_TRIDENT;
                    default -> null;
                };
            }
        } catch (Throwable ignored) {
        }
        return stack.getType().isEdible() ? ArmPose.EAT : null;
    }

    /** Pozy, w ktorych reka jest zajeta przedmiotem. */
    private static boolean aims(ArmPose p) {
        return p != ArmPose.EMPTY && p != ArmPose.ITEM;
    }

    private static boolean twoHanded(ArmPose p) {
        return p == ArmPose.BOW || p == ArmPose.CROSSBOW_CHARGE || p == ArmPose.CROSSBOW_HOLD;
    }

    /** Pozy rak jak w HumanoidModel.poseRightArm/poseLeftArm (+ jedzenie i picie). */
    private static void poseArm(float[][] vr, float cross, boolean right, ArmPose pose, float hx, float hy, boolean crouch, int useTicks, ItemStack using) {
        int a = right ? ARM_R : ARM_L;
        float side = right ? 1f : -1f;
        switch (pose) {
            case EMPTY -> vr[a][1] = 0f;
            case ITEM -> {
                vr[a][0] = vr[a][0] * 0.5f - PI / 10f;
                vr[a][1] = 0f;
            }
            case BLOCK -> {
                vr[a][0] = vr[a][0] * 0.5f - 0.9424779f;
                vr[a][1] = -side * 0.5235988f;
            }
            case BOW -> {
                if (right) {
                    vr[ARM_R][1] = -0.1f + hy;
                    vr[ARM_L][1] = 0.1f + hy + 0.4f * cross;
                } else {
                    vr[ARM_R][1] = -0.1f + hy - 0.4f * cross;
                    vr[ARM_L][1] = 0.1f + hy;
                }
                vr[ARM_R][0] = -PI / 2f + hx;
                vr[ARM_L][0] = -PI / 2f + hx;
            }
            case THROW_TRIDENT -> {
                vr[a][0] = vr[a][0] * 0.5f - PI;
                vr[a][1] = 0f;
            }
            case CROSSBOW_CHARGE -> {
                int hold = right ? ARM_R : ARM_L, other = right ? ARM_L : ARM_R;
                int quick = using == null ? 0 : using.getEnchantmentLevel(Enchantment.QUICK_CHARGE);
                float max = Math.max(1, 25 - 5 * quick);
                vr[hold][1] = (right ? -0.8f : 0.8f) * cross;
                vr[hold][0] = -0.97079635f;
                vr[other][0] = vr[hold][0];
                float f = Math.max(0f, Math.min(useTicks, max)) / max;
                vr[other][1] = lerp(f, 0.4f, 0.85f) * (right ? cross : -cross);
                vr[other][0] = lerp(f, vr[other][0], -PI / 2f);
            }
            case CROSSBOW_HOLD -> {
                int hold = right ? ARM_R : ARM_L, other = right ? ARM_L : ARM_R;
                vr[hold][1] = (right ? -0.3f : 0.3f) * cross + hy;
                vr[other][1] = (right ? 0.6f : -0.6f) * cross + hy;
                vr[hold][0] = -PI / 2f + hx + 0.1f;
                vr[other][0] = -1.5f + hx;
            }
            case SPYGLASS -> {
                vr[a][0] = clamp(hx - 1.9198622f - (crouch ? 0.2617994f : 0f), -2.4f, 3.3f);
                vr[a][1] = hy - side * 0.2617994f;
            }
            case TOOT_HORN -> {
                vr[a][0] = clamp(hx, -1.2f, 1.2f) - 1.4835298f;
                vr[a][1] = hy - side * PI / 6f;
            }
            case BRUSH -> {
                vr[a][0] = vr[a][0] * 0.5f - PI / 5f;
                vr[a][1] = 0f;
            }
            case EAT, DRINK -> {
                // reka z przedmiotem przy ustach, lekkie kiwanie w rytm jedzenia
                float bob = (float) Math.sin(useTicks * (pose == ArmPose.EAT ? 1.9f : 1.2f)) * 0.08f;
                vr[a][0] = -1.35f + clamp(hx, -0.6f, 0.6f) * 0.5f + bob;
                vr[a][1] = -side * 0.45f;
                vr[a][2] = 0f;
            }
        }
    }

    /**
     * Transformacja czesci w ukladzie modelu: obrot wokol punktu p o katy w konwencji gry
     * (xRot, yRot, zRot; po przeliczeniu do ukladu Blockbench X i Y zmieniaja znak) plus przesuniecie (px, os Y gry w dol).
     */
    private static Matrix4f around(Vector3f p, float[] rot, float[] off, float h) {
        Matrix4f m = new Matrix4f().translation(p.x - off[0] * h, p.y - off[1] * h, p.z + off[2] * h);
        if (rot[0] != 0f || rot[1] != 0f || rot[2] != 0f) m.rotateZYX(rot[2], -rot[1], -rot[0]);
        return m.translate(-p.x, -p.y, -p.z);
    }

    /**
     * Obrot tulowia jak w LivingEntity.tick/tickHeadTurn. Serwer nie liczy go dla graczy (pilnuje tylko, by glowa
     * nie odchylala sie o wiecej niz 50 stopni), wiec bez tego idacy model mial tulow skrecony w bok.
     */
    static float turnBody(float body, float yaw, double dx, double dz, boolean attacking, boolean blocking) {
        float target = body;
        if (dx * dx + dz * dz > 0.0025) {
            float walk = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
            // cofanie sie: tulow zostaje przodem w strone patrzenia
            target = Math.abs(wrapDegrees(yaw - walk)) > 95f ? walk - 180f : walk;
        }
        if (attacking) target = yaw;
        body += wrapDegrees(target - body) * 0.3f;
        float max = blocking ? 15f : 50f;
        float head = wrapDegrees(yaw - body);
        if (Math.abs(head) > max) body += head - Math.signum(head) * max;
        return wrapDegrees(body);
    }

    private static BlockFace bedFacing(Player player) {
        try {
            BlockData data = player.getLocation().getBlock().getBlockData();
            if (data instanceof Bed bed) return bed.getFacing();
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Przesuwa encje tylko wtedy, gdy faktycznie zmienila pozycje (porownanie z aktualna pozycja). */
    private static void moveDisplay(Display disp, Location target, boolean force) {
        if (disp == null || !disp.isValid()) return;
        Location cur = disp.getLocation();
        double dx = cur.getX() - target.getX(), dy = cur.getY() - target.getY(), dz = cur.getZ() - target.getZ();
        boolean moved = force || cur.getWorld() != target.getWorld() || dx * dx + dy * dy + dz * dz > 1e-8;
        if (moved) {
            disp.teleport(target);
            updateCounter += currentRecipients;
        }
    }

    /** Liczba graczy, do ktorych trafia biezaca zmiana (do licznika pakietow). */
    private static int currentRecipients = 1;

    /** Skala modelu gracza w grze (PlayerRenderer): 1 piksel postaci = 0.9375/16 bloku. */
    private static final float VANILLA_SCALE = 0.9375f;

    /** Dlon zwyklej postaci (w ukladzie modelu), przy ktorej klient wlasciciela rysuje przedmiot. */
    private static Vector3f clientHand(Matrix4f body, float[] rot, float side, float vf) {
        Matrix4f arm = new Matrix4f(body).mul(around(new Vector3f(side * 5f * vf, 22f * vf, 0f), rot, new float[3], vf));
        return arm.transformPosition(new Vector3f(side * 6f * vf, 12f * vf, -2f * vf));
    }

    private static void swingArm(float[] arm, float attack, float headX, float twist) {
        float f = 1f - attack;
        f *= f;
        f *= f;
        f = 1f - f;
        float f1 = (float) Math.sin(f * PI);
        float f2 = (float) Math.sin(attack * PI) * -(headX - 0.7f) * 0.75f;
        arm[0] -= f1 * 1.2f + f2;
        arm[1] += twist * 2f;
        arm[2] += (float) Math.sin(attack * PI) * -0.4f;
    }

    /** Reka w kopii wlasciciela: bark zostaje na miejscu, a obrot i dlugosc prowadza dlon do przedmiotu. */
    private record OwnArm(Vector3f shoulder, Matrix4f toArm, Matrix4f arm, Quaternionf turn, Vector3f stretch) {
        /** Granice zmiany dlugosci reki, przy ktorych jeszcze wyglada naturalnie. */
        private static final float MIN = 0.6f, MAX = 1.3f;

        static OwnArm reach(Matrix4f[] g, int part, float[][] pivot, float[] grip, Vector3f hand) {
            if (part < 0 || grip == null) return null;
            Matrix4f arm = new Matrix4f(g[part]);
            float[] pv = pivot[part];
            arm.translate(pv[0], pv[1], pv[2]);
            Vector3f shoulder = arm.transformPosition(new Vector3f());
            Vector3f local = new Vector3f(grip[0] - pv[0], grip[1] - pv[1], grip[2] - pv[2]);
            Vector3f to = new Vector3f(hand).sub(shoulder);
            float want = to.length();
            if (want < 0.5f || local.length() < 0.5f) return null;
            // zmiana dlugosci tylko wzdluz reki: s z rownania |dlon po zmianie| = odleglosc do przedmiotu
            int axis = local.maxComponent();
            float along = local.get(axis), rest = local.lengthSquared() - along * along;
            float s = clamp((float) Math.sqrt(Math.max(0f, want * want - rest)) / Math.abs(along), MIN, MAX);
            Vector3f stretch = new Vector3f(1f, 1f, 1f);
            stretch.setComponent(axis, s);
            Vector3f from = arm.transformDirection(new Vector3f(local).mul(stretch));
            Quaternionf turn = new Quaternionf().rotationTo(from, to);
            return new OwnArm(shoulder, new Matrix4f(arm).invert(), arm, turn, stretch);
        }

        /** Punkt reki (w ukladzie modelu) po obrocie w barku. */
        Vector3f point(Vector3f p) {
            Vector3f v = toArm.transformPosition(new Vector3f(p)).mul(stretch);
            return turn.transform(arm.transformDirection(v)).add(shoulder);
        }

        Quaternionf rotation(Matrix4f part) {
            return new Quaternionf(turn).mul(part.getUnnormalizedRotation(new Quaternionf()));
        }

        Vector3f scale(Matrix4f part) {
            return part.getScale(new Vector3f()).mul(stretch);
        }
    }

    /** Zmiana (macierzy albo polozenia w blokach) ponizej tego progu jest "powolna" i moze poczekac na slowTick. */
    private static final float SLOW_EPS = 0.012f;
    /** Odstep (w tickach) wysylania powolnych zmian; klient interpoluje je przez tyle samo tickow. */
    private static final int SLOW_TICKS = 4;
    /** Przez ile tickow klient dochodzi do nowej pozy (2 = nierowne pakiety nie szarpia ruchem). */
    private static final int POSE_TICKS = 2;
    /** Przez ile tickow klient przesuwa model innego gracza (tyle samo co zwykle postacie). */
    private static final int GLIDE_TICKS = 3;
    /** Jak dlugo zraniony model jest czerwony i jak dlugo widac przewracajace sie cialo (jak w grze). */
    private static final int HURT_TICKS = 10, FALL_TICKS = 20;

    private static float maxDiff(Matrix4f a, Matrix4f b) {
        float d = 0f;
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) d = Math.max(d, Math.abs(a.get(c, r) - b.get(c, r)));
        }
        return d;
    }

    /** Macierz 3x3 rozlozona na obrot i skale; gdy sie nie da (odbicie, skos), klient dostaje cala macierz. */
    private static void sync(ItemDisplay disp, Matrix4f last, Vector3f off, Matrix4f mat, int recipients, boolean force, boolean slowTick) {
        Vector3f x = new Vector3f(mat.m00(), mat.m01(), mat.m02()), y = new Vector3f(mat.m10(), mat.m11(), mat.m12()),
                z = new Vector3f(mat.m20(), mat.m21(), mat.m22());
        Vector3f scale = new Vector3f(x.length(), y.length(), z.length());
        float skew = Math.max(Math.abs(x.dot(y)) / (scale.x * scale.y),
                Math.max(Math.abs(y.dot(z)) / (scale.y * scale.z), Math.abs(x.dot(z)) / (scale.x * scale.z)));
        if (skew < 0.02f && x.cross(y, new Vector3f()).dot(z) > 0f) {
            sync(disp, last, off, mat.getUnnormalizedRotation(new Quaternionf()), scale, recipients, force, slowTick);
        } else {
            send(disp, last, new Matrix4f().translation(off).mul(mat), null, recipients, force, slowTick);
        }
    }

    /**
     * Polozenie wzgledem encji prowadzacej, obrot i skala ida osobno: macierz klient rozklada za kazdym razem inaczej,
     * przez co element o roznej skali na osiach krecilby sie miedzy klatkami.
     */
    private static void sync(ItemDisplay disp, Matrix4f last, Vector3f off, Quaternionf rot, Vector3f scale, int recipients,
                             boolean force, boolean slowTick) {
        send(disp, last, new Matrix4f().translationRotateScale(off, rot, scale),
                new org.bukkit.util.Transformation(off, rot, scale, new Quaternionf()), recipients, force, slowTick);
    }

    /**
     * Wysyla poze tylko przy zmianie: szybka zmiana od razu, drobna i powolna co SLOW_TICKS tickow z interpolacja
     * na tyle tickow - ruch pozostaje plynny, a pakietow jest kilka razy mniej.
     */
    private static void send(ItemDisplay disp, Matrix4f last, Matrix4f mat, org.bukkit.util.Transformation tr, int recipients,
                             boolean force, boolean slowTick) {
        if (recipients <= 0 || disp == null || !disp.isValid()) {
            last.zero();
            return;
        }
        float d = maxDiff(mat, last);
        int interp;
        if (force) interp = 1;
        else if (d > SLOW_EPS) interp = POSE_TICKS;
        else if (d > 1e-4f && slowTick) interp = SLOW_TICKS;
        else return;
        if (disp.getInterpolationDuration() != interp) disp.setInterpolationDuration(interp);
        last.set(mat);
        if (tr != null) disp.setTransformation(tr);
        else disp.setTransformationMatrix(mat);
        // start interpolacji od biezacego ticka - klient plynnie przechodzi do nowej pozy
        disp.setInterpolationDelay(0);
        updateCounter += recipients;
    }

    private static void moveRoot(ItemDisplay root, Location target) {
        if (root == null || !root.isValid()) return;
        Location cur = root.getLocation();
        if (cur.getWorld() == target.getWorld() && cur.distanceSquared(target) < 1e-8) return;
        root.teleport(target, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
        updateCounter += currentRecipients;
    }

    /** Czesci, ktore cos zsadzilo z encji prowadzacej (np. inny plugin), wracaja na miejsce. */
    private static void remount(ActiveModel am) {
        if (am.root == null || !am.root.isValid() || am.ownRoot == null || !am.ownRoot.isValid()) return;
        for (PartState ps : am.parts) {
            ride(ps.display, am.root);
            ride(ps.own, am.ownRoot);
        }
        for (ArmorState as : am.armor) {
            ride(as.display, am.root);
            ride(as.own, am.ownRoot);
        }
        ride(am.rightItem, am.root);
        ride(am.leftItem, am.root);
        ride(am.hat, am.root);
    }

    private static void ride(Entity e, Entity root) {
        if (e != null && e.isValid() && !root.equals(e.getVehicle())) root.addPassenger(e);
    }

    /** Klient wlasciciela wiezie jego kopie modelu na postaci; ponawiane, bo gra moze to zapomniec (odrodzenie, jazda). */
    private void mountOwn(Player player, ActiveModel am) {
        int riders = player.getPassengers().size();
        if (riders != am.lastPassengers) {
            am.lastPassengers = riders;
            am.mountSoon = 3;
        }
        if (am.mountSoon <= 0 && am.age % 20 != 0) return;
        if (am.mountSoon > 0) am.mountSoon--;
        NmsSelfHider.mount(player, am.ownRoot);
        updateCounter++;
    }

    // ------------------------------------------------------------ chod, bezwladnosc, zranienie, kamera

    /** Skok (w blokach) miedzy tickami, po ktorym encje modelu powstaja na nowo. */
    private static final double FAR_JUMP = 40;

    /**
     * Kontrola widocznosci: gdy serwer uwaza, ze widz ma dana encje pokazana, a mimo to jej nie wysyla, pokazujemy ja jeszcze raz.
     * Sprawdzane sa tylko widoczne encje modelu, ktorego encje prowadzaca widz juz dostal.
     */
    private void checkTracked(ActiveModel am) {
        for (boolean own : new boolean[]{false, true}) {
            ItemDisplay root = own ? am.ownRoot : am.root;
            if (root == null || !root.isValid()) continue;
            Set<Player> to = root.getTrackedBy();
            if (to.isEmpty()) continue;
            for (Entity e : root.getPassengers()) {
                Set<Player> has = e.getTrackedBy();
                if (has.size() >= to.size()) continue;
                for (Player v : to) {
                    Map<Integer, Entity> shown = shownByViewer.get(v.getUniqueId());
                    if (has.contains(v) || shown == null || !shown.containsKey(e.getEntityId())) continue;
                    v.hideEntity(plugin, e);
                    v.showEntity(plugin, e);
                    retracked++;
                }
            }
        }
    }

    /** Ile razy trzeba bylo ponownie pokazac zgubiona encje (diagnostyka). */
    private long retracked;

    private static float playerScale(Player p) {
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.SCALE);
        return a == null ? 1f : clamp((float) a.getValue(), 0.1f, 8f);
    }

    /** Animacja chodu idzie tak szybko, jak postac: dlugosc kroku znamy z ruchu stop, wiec nie slizgaja sie po ziemi. */
    private static void advanceGait(ActiveModel am, double dx, double dz, boolean teleported, float k, float creep) {
        if (teleported) dx = dz = 0;
        double yaw = Math.toRadians(Float.isNaN(am.bodyYaw) ? 0f : am.bodyYaw);
        double dist = Math.sqrt(dx * dx + dz * dz);
        double ahead = -Math.sin(yaw) * dx + Math.cos(yaw) * dz;
        float speed = (float) (dist * 20.0) * (ahead < -0.3 * dist ? -1f : 1f);
        am.gaitSpeed += (speed - am.gaitSpeed) * 0.45f;
        if (am.walkSpeed < 0.01f) return;
        float[] walk = cycle(am.rig, ModelAnimation.Kind.WALK), run = cycle(am.rig, ModelAnimation.Kind.RUN),
                sneak = cycle(am.rig, ModelAnimation.Kind.SNEAK_WALK);
        // cykl na sekunde wg dlugosci kroku; bez niej tempo z animacji
        am.walkGain = gain(walk, am, k);
        am.runGain = gain(run, am, k);
        am.sneakGain = gain(sneak, am, k);
        float rate = lerp(creep, lerp(am.run, cadence(walk, am, k, am.walkGain, MAX_CADENCE), cadence(run, am, k, am.runGain, MAX_CADENCE * 1.3f)),
                cadence(sneak, am, k, am.sneakGain, MAX_CADENCE));
        am.walkAnimTime += rate * 0.05f;
    }

    /** Dlugosc (s) i krok (px) pierwszej animacji danego rodzaju; null = brak. */
    private static float[] cycle(Rig rig, ModelAnimation.Kind kind) {
        List<AnimEntry> list = rig.of(kind);
        return list.isEmpty() ? null : new float[]{list.getFirst().anim().effectiveLength(), list.getFirst().stride()};
    }

    /** O ile wydluzyc krok: za wolna animacja nadrabia po czesci tempem, a po czesci szerszym wymachem nog. */
    private static float gain(float[] cycle, ActiveModel am, float k) {
        if (cycle == null || cycle[0] <= 0.01f || cycle[1] <= 0f) return 1f;
        float slow = Math.abs(am.gaitSpeed) * cycle[0] / (cycle[1] * k);
        return slow <= 1f ? 1f : Math.min(MAX_GAIN, (float) Math.pow(slow, 0.45));
    }

    private static float cadence(float[] cycle, ActiveModel am, float k, float gain, float max) {
        if (cycle == null || cycle[0] <= 0.01f) return 1f;
        float natural = 1f / cycle[0];
        if (cycle[1] <= 0f) return natural * clamp(am.walkSpeed / 0.86f, 0.5f, 1.8f);
        max = Math.max(max, natural);
        return clamp(am.gaitSpeed / (cycle[1] * k * gain), -max, max);
    }

    /** Najszybszy chod (cykle na sekunde, tyle co zwykla postac) i najwieksze wydluzenie kroku. */
    private static final float MAX_CADENCE = 1.85f, MAX_GAIN = 1.65f;

    private Quaternionf[] loose(ActiveModel am, double dx, double dy, double dz, boolean teleported, float bodyYaw, float yaw, float headX, float k) {
        if (!settings.looseParts) return null;
        float bodyTurn = Float.isNaN(am.prevBodyYaw) ? 0f : -wrapDegrees(bodyYaw - am.prevBodyYaw) * DEG;
        float headTurn = Float.isNaN(am.prevYaw) ? 0f : -wrapDegrees(yaw - am.prevYaw) * DEG;
        am.prevBodyYaw = bodyYaw;
        am.prevYaw = yaw;
        if (teleported || Math.abs(dy) > 8) {
            am.loose.reset();
            return null;
        }
        Vector3f vel = new Vector3f((float) dx, (float) dy, (float) dz).rotateY(-(180f - bodyYaw) * DEG);
        return am.rig.sway.step(am.loose, am.rig.n, vel, bodyTurn, headTurn, headX, k, 1f - Math.max(am.swim, am.fly));
    }

    private void updateFlash(ActiveModel am) {
        boolean red = am.flash > 0 || am.deathTicks > 0 && am.rig.of(ModelAnimation.Kind.DEATH).isEmpty();
        if (am.flash > 0) am.flash--;
        if (red == am.flashed) return;
        am.flashed = red;
        for (PartState ps : am.parts) {
            if (ps.display.isValid()) ps.display.setItemStack(createPartItem(am.model.id, ps.renderIndex, false, red));
            if (ps.own.isValid()) ps.own.setItemStack(createPartItem(am.model.id, ps.renderIndex, true, red));
        }
    }

    /** Barwa zranionego modelu (czesci mnozy sie przez nia kolor tekstury). */
    private static final int HURT_COLOR = 0xFF8080;

    /** Kamera F5 dalej od duzych modeli; modyfikator jest tymczasowy, wiec nie zapisuje sie w danych gracza. */
    private void syncCamera(Player player, ActiveModel am) {
        org.bukkit.attribute.AttributeInstance a = player.getAttribute(org.bukkit.attribute.Attribute.CAMERA_DISTANCE);
        if (a == null) return;
        NamespacedKey key = new NamespacedKey(plugin, "model_camera");
        double add = 0;
        if (am != null && settings.cameraDistance && am.ownerSees) {
            double px = HEIGHT_FACTOR * am.rig.spec.scale * settings.modelScale / 16.0;
            double size = Math.max(am.rig.topPx * px / 2.0, am.rig.reach * px / 1.2);
            add = Math.round(4.0 * Math.max(0.0, Math.min(1.5, size - 1.0)) * 10.0) / 10.0;
        }
        org.bukkit.attribute.AttributeModifier cur = a.getModifier(key);
        if (cur == null ? add == 0 : Math.abs(cur.getAmount() - add) < 1e-6) return;
        if (cur != null) a.removeModifier(key);
        if (add > 0) a.addTransientModifier(new org.bukkit.attribute.AttributeModifier(key, add, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER));
    }

    // ------------------------------------------------------------ trafienia w model

    private final Set<org.bukkit.entity.Projectile> projectiles = new HashSet<>();
    /** Napastnik -> tick, w ktorym gra sama zaliczyla mu trafienie w istote. */
    private final Map<UUID, Long> vanillaHits = new HashMap<>();

    private record ModelHit(Player target, double distance) {}

    /** Pierwszy model na drodze odcinka (poza zwykla postacia gracza, bo ta gra sprawdza sama). */
    private ModelHit hitModel(org.bukkit.util.Vector from, org.bukkit.util.Vector dir, double max, World world, double grow, Entity skip) {
        ModelHit best = null;
        for (ActiveModel am : active.values()) {
            if (am.pose == null || am.poseBase.getWorld() != world) continue;
            Player p = Bukkit.getPlayer(am.owner);
            if (p == null || p.equals(skip) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || isInvisible(p)) continue;
            Location b = am.poseBase;
            double far = max + 6 * am.posePx * 16;
            if (from.distanceSquared(b.toVector()) > far * far) continue;
            if (p.getBoundingBox().rayTrace(from, dir, max) != null) continue;
            Vector3f o = new Vector3f((float) (from.getX() - b.getX()), (float) (from.getY() - b.getY()), (float) (from.getZ() - b.getZ())).div(am.posePx);
            Vector3f d = new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()).div(am.posePx);
            for (int i = 0; i < am.rig.n; i++) {
                float[] box = am.rig.hitBox[i];
                if (box == null || Math.abs(am.pose[i].determinant()) < 1e-3f) continue;
                Matrix4f inv = am.pose[i].invert(new Matrix4f());
                float g = 0.5f + (float) (grow / am.posePx);
                float t = slab(inv.transformPosition(new Vector3f(o)), inv.transformDirection(new Vector3f(d)), box, g);
                if (t >= 0f && t <= max && (best == null || t < best.distance())) best = new ModelHit(p, t);
            }
        }
        return best;
    }

    /** Odleglosc wejscia polprostej w pudelko powiekszone o g albo -1. */
    static float slab(Vector3f o, Vector3f d, float[] box, float g) {
        float lo = 0f, hi = Float.MAX_VALUE;
        for (int a = 0; a < 3; a++) {
            float mn = box[a] - g, mx = box[a + 3] + g, v = d.get(a), s = o.get(a);
            if (Math.abs(v) < 1e-7f) {
                if (s < mn || s > mx) return -1f;
                continue;
            }
            float t1 = (mn - s) / v, t2 = (mx - s) / v;
            lo = Math.max(lo, Math.min(t1, t2));
            hi = Math.min(hi, Math.max(t1, t2));
        }
        return lo <= hi ? lo : -1f;
    }

    public void onVanillaAttack(Player attacker) {
        vanillaHits.put(attacker.getUniqueId(), ticks);
    }

    /** Klikniecie w powietrze lub blok, na ktorego drodze stoi czesc modelu: zalicza zwykly cios. @return czy trafil */
    public boolean onLeftClick(Player attacker) {
        if (!settings.preciseHitboxes || active.isEmpty() || attacker.getGameMode() == GameMode.SPECTATOR || !isPackReady(attacker)) return false;
        if (vanillaHits.getOrDefault(attacker.getUniqueId(), -1L) == ticks) return false;
        org.bukkit.attribute.AttributeInstance range = attacker.getAttribute(org.bukkit.attribute.Attribute.ENTITY_INTERACTION_RANGE);
        double max = range == null ? 3.0 : range.getValue();
        Location eye = attacker.getEyeLocation();
        org.bukkit.util.Vector dir = eye.getDirection();
        ModelHit hit = hitModel(eye.toVector(), dir, max, eye.getWorld(), 0.0, attacker);
        if (hit == null || !seesModel(attacker, hit.target()) || attacker.getVehicle() == hit.target()) return false;
        if (hit.distance() > 0.05 && eye.getWorld().rayTraceBlocks(eye, dir, hit.distance(), org.bukkit.FluidCollisionMode.NEVER, false) != null) return false;
        onVanillaAttack(attacker);
        ActiveModel am = active.get(attacker.getUniqueId());
        if (am != null) am.hitTick = ticks;
        attacker.attack(hit.target());
        return true;
    }

    /** Zmiana trybu gry zmienia to, kogo gracz ma widziec. */
    public void refreshSoon() {
        armorDirty = true;
    }

    private boolean seesModel(Player viewer, Player target) {
        ActiveModel am = active.get(target.getUniqueId());
        Map<Integer, Entity> shown = shownByViewer.get(viewer.getUniqueId());
        return am != null && shown != null && shown.containsKey(am.root.getEntityId());
    }

    /** Podswietlenie (glowing) rysuje sie na modelu, w kolorze druzyny jak w grze. */
    private static void syncGlow(Player player, ActiveModel am) {
        boolean glow = player.isGlowing() || player.hasPotionEffect(PotionEffectType.GLOWING);
        org.bukkit.Color color = null;
        if (glow) {
            Team t = Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(player.getName());
            if (t != null && t.hasColor()) color = org.bukkit.Color.fromRGB(t.color().value());
        }
        if (glow == am.glowing && java.util.Objects.equals(color, am.glowColor)) return;
        am.glowing = glow;
        am.glowColor = color;
        for (Entity e : am.entities()) {
            if (e == am.root || e == am.ownRoot || e == am.nametag) continue;
            e.setGlowing(glow);
            ((Display) e).setGlowColorOverride(color);
        }
    }

    public void onProjectile(org.bukkit.entity.Projectile p) {
        if (settings.preciseHitboxes && !active.isEmpty() && !(p instanceof org.bukkit.entity.FishHook)) projectiles.add(p);
    }

    /** Strzaly i inne pociski trafiaja w widoczny model, zanim przeleca obok zwyklej postaci. */
    private void flyProjectiles() {
        if (projectiles.isEmpty()) return;
        for (java.util.Iterator<org.bukkit.entity.Projectile> it = projectiles.iterator(); it.hasNext(); ) {
            org.bukkit.entity.Projectile p = it.next();
            if (!p.isValid() || p.getTicksLived() > 1200 || p instanceof org.bukkit.entity.AbstractArrow a && a.isInBlock()) {
                it.remove();
                continue;
            }
            org.bukkit.util.Vector v = p.getVelocity();
            double len = v.length();
            if (len < 0.05) continue;
            Entity shooter = p.getShooter() instanceof Entity e ? e : null;
            org.bukkit.util.Vector dir = v.clone().multiply(1.0 / len);
            Location at = p.getLocation();
            ModelHit hit = hitModel(at.toVector(), dir, len, p.getWorld(), 0.1, shooter);
            if (hit == null) continue;
            if (hit.distance() > 0.05 && p.getWorld().rayTraceBlocks(at, dir, hit.distance(), org.bukkit.FluidCollisionMode.NEVER, true) != null) continue;
            it.remove();
            p.hitEntity(hit.target());
        }
    }

    // ------------------------------------------------------------ teleportacja

    /** Przed teleportem: widzowie w miejscu docelowym od razu przestaja widziec zwykla postac, zamiast mignac nia na chwile. */
    public void onTeleport(Player player, Location to) {
        if (to == null || to.getWorld() == null) return;
        double lim = settings.updateRange * settings.updateRange;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player) || other.getWorld() != to.getWorld() || other.getLocation().distanceSquared(to) > lim) continue;
            if (active.containsKey(player.getUniqueId()) && isPackReady(other)) setHidden(other, player, true);
            if (active.containsKey(other.getUniqueId()) && isPackReady(player)) setHidden(player, other, true);
        }
        armorDirty = true;
    }

    // ------------------------------------------------------------ zbroja

    /** Tworzy, zmienia i usuwa elementy zbroi zgodnie z tym, co gracz ma na sobie. */
    private void updateArmor(Player player, ActiveModel am) {
        boolean changed = updateHat(player, am);
        for (int slot = 0; slot < 4; slot++) {
            ArmorItems.Look look = settings.armor ? ArmorItems.look(ArmorItems.worn(player, slot), slot) : null;
            ArmorItems.Look before = am.looks[slot];
            if (java.util.Objects.equals(look, before)) continue;
            am.looks[slot] = look;
            final int s = slot;
            if (look != null && before != null && sameShape(look.material(), before.material()) && (look.trim() == null) == (before.trim() == null)) {
                // ten sam zestaw elementow, inny material
                for (ArmorState as : am.armor) {
                    if (as.fit.piece().slot != s) continue;
                    as.display.setItemStack(ArmorItems.displayItem(armorMark, look, as.fit.piece(), false, as.trim));
                    as.own.setItemStack(ArmorItems.displayItem(armorMark, look, as.fit.piece(), true, as.trim));
                }
                continue;
            }
            changed = true;
            am.armor.removeIf(as -> {
                if (as.fit.piece().slot != s) return false;
                dropDisplay(as.display);
                dropDisplay(as.own);
                return true;
            });
            if (look == null) continue;
            for (ArmorFit.Fitted f : am.rig.armor) {
                if (f.piece().slot != s || !pl.mcmodels.pack.ArmorPack.available(look.material(), f.piece())) continue;
                Location loc = player.getLocation();
                for (boolean trim : look.trim() == null ? new boolean[]{false} : new boolean[]{false, true}) {
                    ArmorState as = new ArmorState(f, trim,
                            spawnDisplay(loc.getWorld(), loc, ArmorItems.displayItem(armorMark, look, f.piece(), false, trim)),
                            spawnDisplay(loc.getWorld(), loc, ArmorItems.displayItem(armorMark, look, f.piece(), true, trim)));
                    am.root.addPassenger(as.display);
                    am.ownRoot.addPassenger(as.own);
                    am.armor.add(as);
                }
            }
        }
        if (changed) {
            am.lastLight = -1; // nowe encje potrzebuja oswietlenia
            armorDirty = true;
        }
    }

    /** Przedmiot na glowie, ktory nie jest helmem (dynia, glowa moba, blok). */
    private boolean updateHat(Player player, ActiveModel am) {
        ItemStack hat = settings.armor && am.rig.headBox != null && ArmorItems.isHat(ArmorItems.worn(player, 0)) ? ArmorItems.worn(player, 0) : null;
        if (hat == null) {
            if (am.hat == null) return false;
            dropDisplay(am.hat);
            am.hat = null;
            am.lastHat = null;
            return true;
        }
        boolean fresh = am.hat == null || !am.hat.isValid();
        if (fresh) {
            am.hat = spawnDisplay(player.getWorld(), player.getLocation(), null);
            am.hat.setItemDisplayTransform(ItemDisplayTransform.HEAD);
            am.root.addPassenger(am.hat);
            am.lastHat = null;
            am.lastHatMat.zero();
        }
        am.lastHat = updateHeldItem(am.hat, hat, am.lastHat);
        return fresh;
    }

    /** Czy oba materialy maja te same elementy (zolw to sam helm, elytra to skrzydla). */
    private static boolean sameShape(String a, String b) {
        for (String odd : new String[]{"turtle_scute", pl.mcmodels.pack.ArmorPack.ELYTRA}) if (a.equals(odd) != b.equals(odd)) return false;
        return true;
    }

    private static boolean wearsElytra(ActiveModel am) {
        return am.looks[1] != null && am.looks[1].material().equals(pl.mcmodels.pack.ArmorPack.ELYTRA);
    }

    /** Elytra jak w grze: zlozona na plecach, uchylona przy kucaniu, w locie rozlozona tym szerzej, im plasciej leci gracz. */
    private static void updateElytra(ActiveModel am, boolean gliding, boolean crouch, double dx, double dy, double dz) {
        float x = 15f * DEG, y = 0f, z = -15f * DEG;
        if (gliding) {
            float open = 1f;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dy < 0 && len > 1e-4) open = 1f - (float) Math.pow(-dy / len, 1.5);
            x = lerp(open, 15f, 20f) * DEG;
            z = lerp(open, -15f, -90f) * DEG;
        } else if (crouch) {
            // w grze 40 stopni, ale tu skrzydla pochylaja sie juz razem z tulowiem (28,6)
            x = 11.4f * DEG;
            y = 5f * DEG;
            z = -45f * DEG;
        }
        am.wingX += (x - am.wingX) * 0.3f;
        am.wingY += (y - am.wingY) * 0.3f;
        am.wingZ += (z - am.wingZ) * 0.3f;
    }

    /** Pojawily sie lub zniknely encje zbroi - trzeba je pokazac widzom. */
    private boolean armorDirty;

    private static final class HiddenArmor {
        final ItemStack[] sent = new ItemStack[4];
        /** Ile kolejnych tickow wysylac jeszcze raz (serwer moze odeslac oryginal w tym samym ticku). */
        final int[] resend = new int[4];
    }

    /** Klient wlasciciela dostaje swoja zbroje bez wygladu na postaci, bo widzi ja na modelu. */
    private void syncOwnArmor(Player player, boolean hide) {
        UUID uuid = player.getUniqueId();
        HiddenArmor ha = armorHidden.get(uuid);
        if (ha == null) {
            if (!hide) return;
            armorHidden.put(uuid, ha = new HiddenArmor());
        }
        boolean periodic = (ticks + uuid.hashCode()) % ARMOR_RESEND == 0;
        for (int slot = 0; slot < 4; slot++) {
            ItemStack now = ArmorItems.worn(player, slot);
            if (!hide || ArmorItems.look(now, slot) == null) {
                if (ha.sent[slot] != null) player.sendEquipmentChange(player, ArmorItems.SLOTS[slot], now);
                ha.sent[slot] = null;
                ha.resend[slot] = 0;
                continue;
            }
            if (!now.equals(ha.sent[slot])) {
                ha.sent[slot] = now.clone();
                ha.resend[slot] = 2;
            }
            if (ha.resend[slot] > 0 || periodic) {
                if (ha.resend[slot] > 0) ha.resend[slot]--;
                player.sendEquipmentChange(player, ArmorItems.SLOTS[slot], ArmorItems.hidden(armorMark, now));
            }
        }
        if (!hide) armorHidden.remove(uuid);
    }

    /** Gra gracza dostala od serwera swiezy ekwipunek (klikniecie, otwarcie okna, odrodzenie). */
    public void onInventoryRefresh(Player player) {
        HiddenArmor ha = armorHidden.get(player.getUniqueId());
        if (ha != null) java.util.Arrays.fill(ha.resend, 2);
    }

    /** Oryginal zbroi z kopii odeslanej przez klienta w trybie kreatywnym albo null, gdy to zwykly przedmiot. */
    public ItemStack restoreArmor(ItemStack stack) {
        return ArmorItems.restored(armorMark, stack);
    }

    /** Licznik zmian encji (przesuniecie/transformacja) - kazda zmiana to pakiet do widzow. */
    private static long updateCounter;
    private long lastUpdateRate;

    /** Liczba aktualizacji encji modeli w ostatniej sekundzie (diagnostyka wydajnosci, /models info). */
    public long updatesPerSecond() {
        return lastUpdateRate;
    }

    /** Ile razy trzeba bylo ponownie pokazac encje zgubiona przez serwer (/models info). */
    public long retracked() {
        return retracked;
    }

    /** Liczba aktywnych modeli graczy. */
    public int activeModels() {
        return active.size();
    }

    private static float nonZero(float v) {
        return Math.abs(v) < 1e-4f ? 1e-4f : v;
    }

    private static float approach(float cur, float target, float step) {
        if (cur < target) return Math.min(target, cur + step);
        return Math.max(target, cur - step);
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float wrapDegrees(float d) {
        d %= 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private static float rotLerp(float t, float a, float b) {
        float d = (b - a) % (2f * PI);
        if (d < -PI) d += 2f * PI;
        if (d >= PI) d -= 2f * PI;
        return a + t * d;
    }
}
