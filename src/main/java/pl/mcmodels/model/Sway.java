package pl.mcmodels.model;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Bezwladnosc luznych czesci modelu (ogon, wlosy, peleryna, szalik, broda, pnacza): zostaja w tyle przy biegu,
 * unosza sie przy spadaniu i zarzucaja przy obrocie, a potem sprezyscie wracaja. Rozpoznawane po nazwie czesci
 * albo wlaczane polem "sway" w opisie modelu (0 = sztywna, 1 = zwykla sila).
 *
 * <p>Uklad jak w modelu: przod to -Z, prawa strona +X, Y w gore; obrot zapisany jako wektor (os * kat w radianach).</p>
 */
final class Sway {
    /** Obrot (rad) na kazdy blok/tick predkosci wzgledem powietrza. */
    private static final float DRAG = 2.1f;
    private static final float STIFF = 0.22f, DAMP = 0.42f;
    private static final float MAX_ANGLE = 1.05f;
    private static final float REST = 1.5e-3f;

    record Bone(int part, Vector3f dir, Vector3f center, Quaternionf toParent, float amp, float limit, float stiff,
                boolean drag, boolean onHead, boolean first) {}

    final List<Bone> bones = new ArrayList<>();

    /** Domyslna sila dla czesci o tej nazwie; 0 = czesc sztywna. */
    static float defaultAmount(String name) {
        String n = pl.mcmodels.anim.ModelAnimation.baseName(name);
        if (n.contains("hat_tip")) return 0.5f;
        float best = 0f;
        for (String t : n.split("[_0-9]+")) {
            best = Math.max(best, switch (t) {
                case "cape", "cloak", "peleryna", "plaszcz" -> 1f;
                case "hair", "wlosy", "wlos", "ponytail", "kucyk", "scarf", "szalik", "tail", "ogon", "ribbon", "wstazka" -> 0.8f;
                case "vine", "pnacze", "plume", "pioropusz", "tabard", "skirt", "spodnica" -> 0.6f;
                case "beard", "broda", "opaska", "headband" -> 0.4f;
                case "antena", "antenna", "ear", "ucho" -> 0.3f;
                default -> 0f;
            });
        }
        return best;
    }

    /**
     * @param rest     macierze czesci w spoczynku (uklad modelu)
     * @param centers  srodek geometrii kazdej czesci (w spoczynku) albo null dla pustej
     * @param pivots   punkt obrotu kazdej czesci w spoczynku
     * @param amounts  sila bezwladnosci kazdej czesci
     * @param walked   czesci poruszane przez animacje chodu (ped do przodu jest juz w animacji)
     */
    static Sway build(int[] parent, boolean[] underHead, Matrix4f[] rest, Vector3f[] centers, Vector3f[] pivots,
                      float[] amounts, boolean[] walked) {
        Sway s = new Sway();
        int n = parent.length;
        for (int i = 0; i < n; i++) {
            if (amounts[i] <= 0f || centers[i] == null) continue;
            Vector3f dir = new Vector3f(centers[i]).sub(pivots[i]);
            if (dir.length() < 0.3f) continue;
            dir.normalize();
            int up = 0, down = 0;
            for (int a = parent[i]; a >= 0; a = parent[a]) if (amounts[a] > 0f && centers[a] != null) up++;
            for (int j = 0; j < n; j++) {
                int d = 0;
                for (int a = j; a >= 0 && a != i; a = parent[a]) {
                    if (amounts[a] > 0f && centers[a] != null) d++;
                    if (parent[a] < 0) d = 0;
                    if (parent[a] == i) {
                        down = Math.max(down, d);
                        break;
                    }
                }
            }
            int chain = up + down + 1;
            float share = 1f / (float) Math.sqrt(chain);
            Quaternionf toParent = new Quaternionf();
            if (parent[i] >= 0) rest[parent[i]].getUnnormalizedRotation(toParent).conjugate();
            s.bones.add(new Bone(i, dir, centers[i], toParent, amounts[i] * share, MAX_ANGLE * Math.min(1f, 1.5f / chain),
                    STIFF * (float) Math.pow(0.8, up), !walked[i], underHead[i], up == 0));
        }
        return s;
    }

    /** Stan sprezyn jednej postaci. */
    static final class State {
        private final Vector3f[] angle, speed;
        private final Vector3f smooth = new Vector3f(), lag = new Vector3f();
        private float bodyTurn, headTurn;

        State(int n) {
            angle = new Vector3f[n];
            speed = new Vector3f[n];
            for (int i = 0; i < n; i++) {
                angle[i] = new Vector3f();
                speed[i] = new Vector3f();
            }
        }

        void reset() {
            for (Vector3f v : angle) v.zero();
            for (Vector3f v : speed) v.zero();
            smooth.zero();
            lag.zero();
            bodyTurn = headTurn = 0f;
        }
    }

    /**
     * Jeden tick sprezyn.
     *
     * @param vel      predkosc postaci (bloki/tick) w ukladzie modelu
     * @param bodyTurn obrot tulowia w tym ticku (rad, dookola osi Y modelu)
     * @param headTurn obrot glowy w tym ticku
     * @param headX    pochylenie glowy (rad, dodatnie = patrzy w dol)
     * @param px       wielkosc piksela modelu w blokach
     * @param strength 0..1; w locie i podczas plywania poza jest juz ulozona przez animacje
     * @return obroty czesci (w ukladzie rodzica) albo null dla nieruchomych
     */
    Quaternionf[] step(State st, int parts, Vector3f vel, float bodyTurn, float headTurn, float headX, float px, float strength) {
        if (bones.isEmpty()) return null;
        st.smooth.lerp(vel, 0.5f);
        st.lag.lerp(st.smooth, 0.12f);
        st.bodyTurn += (bodyTurn - st.bodyTurn) * 0.6f;
        st.headTurn += (headTurn - st.headTurn) * 0.6f;
        Quaternionf[] out = null;
        for (int b = 0; b < bones.size(); b++) {
            Bone bone = bones.get(b);
            float turn = bone.onHead ? st.headTurn : st.bodyTurn;
            // ruch punktu czesci wzgledem powietrza
            float vx = st.smooth.x, vz = st.smooth.z;
            if (!bone.drag) {
                vx -= st.lag.x;
                vz -= st.lag.z;
            }
            Vector3f air = new Vector3f(vx + turn * bone.center.z * px, st.smooth.y * 0.8f, vz - turn * bone.center.x * px).mul(-DRAG * strength * bone.amp);
            Vector3f want = new Vector3f(bone.dir).cross(air);
            boolean hangs = bone.dir.y < -0.6f;
            if (hangs) {
                // luzna czesc nie moze wejsc w cialo
                Vector3f move = want.cross(bone.dir, new Vector3f());
                if (bone.center.z > 1.5f) move.z = Math.max(move.z, -0.04f);
                else if (bone.center.z < -1.5f) move.z = Math.min(move.z, 0.04f);
                if (bone.center.x > 3f) move.x = Math.max(move.x, -0.1f);
                else if (bone.center.x < -3f) move.x = Math.min(move.x, 0.1f);
                want = new Vector3f(bone.dir).cross(move);
                // wlosy i broda wisza pionowo, gdy glowa sie pochyla
                if (bone.onHead && bone.first) want.x += headX * 0.7f * Math.min(1f, bone.amp * 1.5f);
            }
            float len = want.length();
            if (len > bone.limit) want.mul(bone.limit / len);
            Vector3f a = st.angle[b], v = st.speed[b];
            v.add((want.x - a.x) * bone.stiff - v.x * DAMP, (want.y - a.y) * bone.stiff - v.y * DAMP, (want.z - a.z) * bone.stiff - v.z * DAMP);
            a.add(v);
            float ang = a.length();
            if (ang < REST && v.length() < REST && len < REST) {
                a.zero();
                v.zero();
                continue;
            }
            Vector3f axis = bone.toParent.transform(new Vector3f(a).div(Math.max(1e-6f, ang)));
            if (out == null) out = new Quaternionf[parts];
            out[bone.part] = new Quaternionf().rotationAxis(ang, axis);
        }
        return out;
    }
}
