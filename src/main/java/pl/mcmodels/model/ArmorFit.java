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
    record Fitted(ArmorPiece piece, int part, float[] from, float[] to) {}

    /** Kostka nalezy do bryly czesci, gdy ma co najmniej taki ulamek objetosci najwiekszej kostki. */
    private static final float CORE_VOLUME = 0.45f;

    private ArmorFit() {}

    static List<Fitted> fit(ModelSpec spec, int head, int body, int armR, int armL, int legR, int legL) {
        List<Fitted> out = new ArrayList<>();
        Set<ArmorPiece> custom = new HashSet<>();
        for (ModelSpec.Armor a : spec.armor) {
            for (int i = 0; i < spec.parts.size(); i++) {
                if (!spec.parts.get(i).name.equals(a.part)) continue;
                custom.add(a.piece);
                out.add(new Fitted(a.piece, i, a.from, a.to));
                break;
            }
        }
        List<Fitted> auto = new ArrayList<>();
        // grubosci troche sie roznia, zeby stykajace sie sciany (np. tulow i rekaw) nie migotaly
        add(auto, spec, ArmorPiece.HELMET, head, 0f, 1f, 1.12f, 1f, 1f);
        add(auto, spec, ArmorPiece.CHEST, body, 0f, 1f, 1f, 0.9f, 0.6f);
        add(auto, spec, ArmorPiece.WAIST, body, 0f, 5f / 12f, 0.55f, 0f, 0.5f);
        add(auto, spec, ArmorPiece.ARM_RIGHT, armR, 5f / 12f, 1f, 1.08f, 1f, 0f);
        add(auto, spec, ArmorPiece.ARM_LEFT, armL, 5f / 12f, 1f, 1.08f, 1f, 0f);
        add(auto, spec, ArmorPiece.LEG_RIGHT, legR, 0.25f, 1f, 0.5f, 0.45f, 0f);
        add(auto, spec, ArmorPiece.LEG_LEFT, legL, 0.25f, 1f, 0.46f, 0.4f, 0f);
        add(auto, spec, ArmorPiece.BOOT_RIGHT, legR, 0f, 0.5f, 1f, 0f, 0.15f);
        add(auto, spec, ArmorPiece.BOOT_LEFT, legL, 0f, 0.5f, 0.96f, 0f, 0.12f);
        for (Fitted f : auto) if (!custom.contains(f.piece())) out.add(f);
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

    /** Granice duzych kostek lezacych w pasie wysokosci [y0, y1]: {x1, y1, z1, x2, y2, z2} albo null. */
    private static float[] bounds(List<ModelSpec.Cube> cubes, float y0, float y1, float minVolume) {
        List<ModelSpec.Cube> in = new ArrayList<>();
        float best = 0f;
        for (int pass = 0; pass < 2 && in.isEmpty(); pass++) {
            for (ModelSpec.Cube c : cubes) {
                if (c.rotation != null && c.rotation.angle != 0f && pass == 0) continue;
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
