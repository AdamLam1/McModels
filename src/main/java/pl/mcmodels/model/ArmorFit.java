package pl.mcmodels.model;

import pl.mcmodels.catalog.ModelSpec;
import pl.mcmodels.catalog.ModelSpec.ArmorPiece;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dopasowuje elementy zbroi do ksztaltu modelu. Kazdy element to jedna bryla o stalym modelu w paczce
 * ({@link pl.mcmodels.pack.ArmorPack}), ktora encja ItemDisplay rozciaga do wymiarow czesci modelu.
 *
 * <p>Wymiary biora sie z najwiekszych kostek czesci (bez ozdob, np. rogow, anten czy plecaka), wiec dziala to
 * takze dla modeli wgranych przez graczy. Model moze podac wlasne wymiary w polu {@code armor}; zastepuja
 * one wszystkie automatyczne elementy tego samego rodzaju.</p>
 */
final class ArmorFit {
    /** Element zbroi: czesc modelu, do ktorej jest przyczepiony, i jego granice w ukladzie modelu (px). */
    record Fitted(ArmorPiece piece, int part, float[] from, float[] to, float[] rotation) {
        Fitted(ArmorPiece piece, int part, float[] from, float[] to) {
            this(piece, part, from, to, null);
        }
    }

    /** Kostka nalezy do bryly czesci, gdy ma co najmniej taki ulamek objetosci najwiekszej kostki. */
    private static final float CORE_VOLUME = 0.45f;

    /** Detal wystajacy ze zbroi nie bardziej niz o tyle (px) zostaje pod nia schowany. */
    private static final float DETAIL = 1.3f;

    private ArmorFit() {}

    static List<Fitted> fit(ModelSpec spec, int head, int body, int armR, int armL, int legR, int legL) {
        List<Fitted> out = new ArrayList<>();
        Set<ArmorPiece> custom = new HashSet<>();
        for (ModelSpec.Armor a : spec.armor) {
            for (int i = 0; i < spec.parts.size(); i++) {
                if (!spec.parts.get(i).name.equals(a.part)) continue;
                custom.add(a.piece);
                out.add(new Fitted(a.piece, i, a.from, a.to, a.rotation));
                break;
            }
        }
        List<Fitted> auto = new ArrayList<>();
        // grubosci troche sie roznia, zeby stykajace sie sciany (np. tulow i rekaw) nie migotaly
        add(auto, spec, ArmorPiece.HELMET, head, 0f, 1f, 1.12f, 1f, 1f);
        add(auto, spec, ArmorPiece.CHEST, body, 0f, 1f, 1f, 0.9f, 0.6f);
        add(auto, spec, ArmorPiece.WAIST, body, 0f, 5f / 12f, 0.7f, 0f, 0.5f);
        add(auto, spec, ArmorPiece.ARM_RIGHT, armR, 5f / 12f, 1f, 1.08f, 1f, 0f);
        add(auto, spec, ArmorPiece.ARM_LEFT, armL, 5f / 12f, 1f, 1.08f, 1f, 0f);
        add(auto, spec, ArmorPiece.LEG_RIGHT, legR, 0.25f, 1f, 0.5f, 0.45f, 0f);
        add(auto, spec, ArmorPiece.LEG_LEFT, legL, 0.25f, 1f, 0.46f, 0.4f, 0f);
        add(auto, spec, ArmorPiece.BOOT_RIGHT, legR, 0f, 0.5f, 1f, 0f, 0.15f);
        add(auto, spec, ArmorPiece.BOOT_LEFT, legL, 0f, 0.5f, 0.96f, 0f, 0.12f);
        List<ModelSpec.Cube> headCubes = head < 0 ? List.of() : withDetails(spec, head);
        for (Fitted f : auto) coverDetails(f, f.piece() == ArmorPiece.HELMET ? headCubes : spec.parts.get(f.part()).cubes);
        waistUnderChest(auto);
        mirror(auto, ArmorPiece.ARM_RIGHT, ArmorPiece.ARM_LEFT);
        mirror(auto, ArmorPiece.LEG_RIGHT, ArmorPiece.LEG_LEFT);
        mirror(auto, ArmorPiece.BOOT_RIGHT, ArmorPiece.BOOT_LEFT);
        for (Fitted f : auto) if (!custom.contains(f.piece())) out.add(f);
        if (!custom.contains(ArmorPiece.WING_LEFT)) wings(out, spec, head, armR, armL, legR, legL);
        return out;
    }

    /**
     * @param lo   poczatek pasa wysokosci czesci (0 = dol, 1 = gora), ktory zakrywa element
     * @param side grubosc elementu z bokow, {@code up}/{@code down} - z gory i z dolu (px)
     */
    private static void add(List<Fitted> out, ModelSpec spec, ArmorPiece piece, int part, float lo, float hi,
                            float side, float up, float down) {
        if (part < 0) return;
        List<ModelSpec.Cube> cubes = spec.parts.get(part).cubes;
        float[] full = bounds(cubes, -Float.MAX_VALUE, Float.MAX_VALUE, 0.1f);
        if (full == null) return;
        float bottom = full[1], len = full[4] - full[1];
        float y0 = bottom + len * lo, y1 = bottom + len * hi;
        // dlugie konczyny (enderman, golem): naramiennik i but nie rozciagaja sie na polowe reki lub nogi
        float width = Math.max(full[3] - full[0], full[5] - full[2]);
        float max = Math.max(7.5f, width * 1.6f);
        if (piece == ArmorPiece.ARM_RIGHT || piece == ArmorPiece.ARM_LEFT) y0 = Math.max(y0, y1 - max);
        if (piece == ArmorPiece.BOOT_RIGHT || piece == ArmorPiece.BOOT_LEFT) y1 = Math.min(y1, y0 + max);
        float[] b = bounds(cubes, y0, y1, CORE_VOLUME);
        if (b == null) b = full;
        out.add(new Fitted(piece, part,
                new float[]{b[0] - side, y0 - down, b[2] - side},
                new float[]{b[3] + side, y1 + up, b[5] + side}));
    }

    /**
     * Skrzydla elytry (jak w grze: 12x22x4 px, zawieszone 5 px od osi plecow) w skali tulowia, za wszystkim, co model
     * ma na plecach. Model z wlasnymi skrzydlami lata na nich i elytry nie potrzebuje.
     */
    private static void wings(List<Fitted> out, ModelSpec spec, int... limbs) {
        for (ModelSpec.Part p : spec.parts) {
            String n = p.name.toLowerCase(java.util.Locale.ROOT);
            if (n.contains("wing") || n.contains("skrzyd")) return;
        }
        // skrzydla wisza tam, gdzie napiersnik (wieloczesciowy: obrys wszystkich elementow)
        float[] b = null;
        int body = -1;
        for (Fitted f : out) {
            if (f.piece() != ArmorPiece.CHEST || body >= 0 && f.part() != body) continue;
            body = f.part();
            if (b == null) b = new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            for (int k = 0; k < 3; k++) {
                b[k] = Math.min(b[k], f.from()[k] + 0.9f);
                b[k + 3] = Math.max(b[k + 3], f.to()[k] - 0.9f);
            }
        }
        if (b == null) return;
        float mid = (b[0] + b[3]) / 2f, back = b[5];
        for (ModelSpec.Cube c : withDetails(spec, body)) {
            float lo = Math.min(c.from[1], c.to[1]), hi = Math.max(c.from[1], c.to[1]);
            float x0 = Math.min(c.from[0], c.to[0]), x1 = Math.max(c.from[0], c.to[0]);
            // liczy sie to, co lezy na srodku plecow, a nie np. kolce na barkach
            if (hi < (b[1] + b[4]) / 2f || lo > b[4] || x1 < mid - 1f || x0 > mid + 1f) continue;
            back = Math.max(back, Math.max(c.from[2], c.to[2]));
        }
        // garb i biodra nizej na plecach: zlozona elytra odchyla sie o 15 stopni, wiec im nizej, tym wiecej jest miejsca
        float push = back;
        for (int i = 0; i < spec.parts.size(); i++) {
            ModelSpec.Part p = spec.parts.get(i);
            if (Sway.defaultAmount(p.name) > 0f || inside(spec, i, limbs)) continue;
            for (ModelSpec.Cube c : p.cubes) {
                float hi = Math.max(c.from[1], c.to[1]);
                float x0 = Math.min(c.from[0], c.to[0]), x1 = Math.max(c.from[0], c.to[0]);
                if (c.rotated() || hi < b[1] - (b[4] - b[1]) || x1 < mid - 1f || x0 > mid + 1f) continue;
                push = Math.max(push, Math.max(c.from[2], c.to[2]) - 0.268f * Math.max(0f, b[4] - hi) + 0.6f);
            }
        }
        back = Math.min(push, back + 4f);
        float w = Math.max(0.7f, Math.min(1.9f, (b[3] - b[0]) / 8f));
        float top = b[4], h = Math.max(0.7f, Math.min(1.7f, ((b[4] - b[1]) / 12f + w) / 2f));
        // konce skrzydel nie wchodza w ziemie
        h = Math.max(0.5f, Math.min(h, (top - 1f) / 21f));
        float arm = 5f * w, z0 = back - 0.8f, z1 = back + 3.2f;
        // uklad modelu: +X = prawa strona postaci; kazde skrzydlo wisi od swojego barku w strone kregoslupa
        out.add(new Fitted(ArmorPiece.WING_LEFT, body, new float[]{mid - arm - w, top - 21f * h, z0}, new float[]{mid - arm + 11f * w, top + h, z1}));
        // odrobine inna glebokosc: skrzydla zachodza na siebie i nie moga migotac
        out.add(new Fitted(ArmorPiece.WING_RIGHT, body, new float[]{mid + arm - 11f * w, top - 21f * h, z0 + 0.06f}, new float[]{mid + arm + w, top + h, z1 + 0.06f}));
    }

    /** Czy czesc jest jedna z podanych albo ich potomkiem. */
    private static boolean inside(ModelSpec spec, int part, int[] roots) {
        for (int steps = 0; part >= 0 && steps <= spec.parts.size(); steps++) {
            for (int r : roots) if (r == part) return true;
            String parent = spec.parts.get(part).parent;
            part = -1;
            for (int i = 0; parent != null && i < spec.parts.size(); i++) if (spec.parts.get(i).name.equals(parent)) part = i;
        }
        return false;
    }

    /** Kostki czesci i jej nieruchomych potomkow (np. opaska na glowie). */
    private static List<ModelSpec.Cube> withDetails(ModelSpec spec, int part) {
        List<ModelSpec.Cube> out = new ArrayList<>(spec.parts.get(part).cubes);
        Set<String> names = new HashSet<>(Set.of(spec.parts.get(part).name));
        for (boolean more = true; more; ) {
            more = false;
            for (ModelSpec.Part p : spec.parts) {
                if (p.parent == null || !names.contains(p.parent) || !"static".equalsIgnoreCase(p.role) || !names.add(p.name)) continue;
                out.addAll(p.cubes);
                more = true;
            }
        }
        return out;
    }

    /** Powieksza element, zeby male detale (palce, pasy, klamry) nie przebijaly zbroi; duze ozdoby zostaja na wierzchu. */
    private static void coverDetails(Fitted f, List<ModelSpec.Cube> cubes) {
        float[] a = f.from(), b = f.to(), a0 = a.clone(), b0 = b.clone();
        ArmorPiece p = f.piece();
        boolean leg = p == ArmorPiece.LEG_RIGHT || p == ArmorPiece.LEG_LEFT;
        // buty: takze dlugie noski i pazury
        float limitZ = p == ArmorPiece.BOOT_RIGHT || p == ArmorPiece.BOOT_LEFT ? 2.2f : DETAIL;
        // drugi przebieg lapie detale przyczepione do detali (np. palce do stopy)
        for (int n = 0; n < cubes.size() * 2; n++) {
            ModelSpec.Cube c = cubes.get(n % cubes.size());
            if (c.rotated()) continue;
            float[] lo = new float[3], hi = new float[3];
            boolean touches = true;
            for (int k = 0; k < 3; k++) {
                lo[k] = Math.min(c.from[k], c.to[k]);
                hi[k] = Math.max(c.from[k], c.to[k]);
                if (hi[k] <= a[k] + 0.05f || lo[k] >= b[k] - 0.05f) touches = false;
            }
            if (!touches) continue;
            float limitX = leg ? 0.3f : DETAIL;
            // policzki pod krawedzia helmu zostaja odsloniete
            if (p != ArmorPiece.HELMET || hi[1] * 2f > a0[1] + b0[1]) {
                a[0] = grow(a[0], a0[0], lo[0], -1f, limitX);
                b[0] = grow(b[0], b0[0], hi[0], 1f, limitX);
            }
            // przod helmu jest odsloniety, wiec nos i pysk moga wystawac
            boolean face = p == ArmorPiece.HELMET && (lo[1] + hi[1]) < a0[1] + b0[1];
            if (!face) a[2] = grow(a[2], a0[2], lo[2], -1f, limitZ);
            b[2] = grow(b[2], b0[2], hi[2], 1f, DETAIL);
            if (p == ArmorPiece.HELMET) b[1] = grow(b[1], b0[1], hi[1], 1f, DETAIL);
            if (p == ArmorPiece.ARM_RIGHT || p == ArmorPiece.ARM_LEFT) b[1] = grow(b[1], b0[1], hi[1], 1f, 0.6f);
        }
    }

    /** Pas spodni miesci sie pod napiersnikiem (rowne sciany by migotaly). */
    private static void waistUnderChest(List<Fitted> list) {
        Fitted chest = null, waist = null;
        for (Fitted f : list) {
            if (f.piece() == ArmorPiece.CHEST) chest = f;
            if (f.piece() == ArmorPiece.WAIST) waist = f;
        }
        if (chest == null || waist == null) return;
        for (int k = 0; k < 3; k += 2) {
            waist.from()[k] = Math.max(waist.from()[k], chest.from()[k] + 0.25f);
            waist.to()[k] = Math.min(waist.to()[k], chest.to()[k] - 0.25f);
        }
    }

    private static float grow(float now, float base, float detail, float dir, float limit) {
        float out = (detail - base) * dir;
        if (out <= -0.12f || out > limit) return now;
        float want = detail + dir * 0.12f;
        return dir > 0f ? Math.max(now, want) : Math.min(now, want);
    }

    /** Prawy i lewy element maja te sama wielkosc, takze gdy konczyny roznia sie detalami. */
    private static void mirror(List<Fitted> list, ArmorPiece right, ArmorPiece left) {
        Fitted r = null, l = null;
        for (Fitted f : list) {
            if (f.piece() == right) r = f;
            if (f.piece() == left) l = f;
        }
        if (r == null || l == null) return;
        // tylko dla modeli zbudowanych symetrycznie
        if (Math.abs(r.from()[0] + l.to()[0]) > 2f || Math.abs(r.to()[0] + l.from()[0]) > 2f || Math.abs(r.to()[1] - l.to()[1]) > 2f) return;
        float in = Math.min(r.from()[0], -l.to()[0]), out = Math.max(r.to()[0], -l.from()[0]);
        r.from()[0] = in;
        r.to()[0] = out;
        l.from()[0] = -out;
        l.to()[0] = -in;
        for (int k = 1; k < 3; k++) {
            float a = Math.min(r.from()[k], l.from()[k]), b = Math.max(r.to()[k], l.to()[k]);
            r.from()[k] = a;
            r.to()[k] = b;
            // odrobine mniejszy lewy element: stykajace sie sciany nie migocza
            l.from()[k] = a + 0.04f;
            l.to()[k] = b - 0.04f;
        }
    }

    /** Granice duzych kostek lezacych w pasie wysokosci [y0, y1]: {x1, y1, z1, x2, y2, z2} albo null. */
    private static float[] bounds(List<ModelSpec.Cube> cubes, float y0, float y1, float minVolume) {
        List<ModelSpec.Cube> in = new ArrayList<>();
        float best = 0f;
        for (int pass = 0; pass < 2 && in.isEmpty(); pass++) {
            for (ModelSpec.Cube c : cubes) {
                if (c.rotated() && pass == 0) continue;
                float lo = Math.min(c.from[1], c.to[1]), hi = Math.max(c.from[1], c.to[1]);
                float common = Math.min(hi, y1) - Math.max(lo, y0);
                // kostka ma lezec glownie w pasie albo zajmowac jego spora czesc
                if (common <= 0f || (common < (hi - lo) * 0.5f && common < (y1 - y0) * 0.5f)) continue;
                in.add(c);
                best = Math.max(best, volume(c));
            }
        }
        float[] r = null;
        for (ModelSpec.Cube c : in) {
            if (volume(c) < best * minVolume) continue;
            if (r == null) r = new float[]{Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            for (int k = 0; k < 3; k++) {
                r[k] = Math.min(r[k], Math.min(c.from[k], c.to[k]));
                r[k + 3] = Math.max(r[k + 3], Math.max(c.from[k], c.to[k]));
            }
        }
        return r;
    }

    private static float volume(ModelSpec.Cube c) {
        return Math.abs((c.to[0] - c.from[0]) * (c.to[1] - c.from[1]) * (c.to[2] - c.from[2]));
    }
}
