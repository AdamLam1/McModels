package pl.mcmodels.menu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tytul okna skrzyni jako warstwy wlasnego GUI (technika znana z serwerow typu Hypixel).
 *
 * <p>Klient rysuje tytul w punkcie (8, 6) okna, po tle skrzyni, a przed przedmiotami. Tytul sklada sie wiec z:
 * glifu tla zaslaniajacego cale okno (czcionka {@code mcmodels:gui}), nakladek 18x18 w miejscu slotow,
 * znakow odstepu o dodatnich i ujemnych szerokosciach (przesuwaja "kursor") oraz tekstow pisanych
 * czcionkami {@code mcmodels:t<y>} - kopiami czcionki domyslnej przesunietymi w dol tak, by gorna
 * krawedz liter wypadala w wierszu y okna. Wspolrzedne w metodach to piksele GUI wzgledem lewego
 * gornego rogu okna (176 x 222).</p>
 *
 * <p>Pozycje pionowe glifow ustala {@code ascent}: gorna krawedz glifu = 6 + 7 - ascent.</p>
 */
public final class GuiTitle {
    public static final Key GUI_FONT = Key.key("mcmodels", "gui");
    private static final Key DEFAULT_FONT = Key.key("minecraft", "default");
    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    /** Wiersze (gorna krawedz liter), dla ktorych paczka ma przesuniete kopie czcionki domyslnej. 6 = zwykly tytul. */
    public static final int[] TEXT_ROWS = {7, 21, 22, 58, 59, 76, 77, 94, 95, 112, 113};

    /** Glif czcionki GUI: znak, plik tekstury (bez .png), gorna krawedz w oknie, wysokosc i szerokosc w px. */
    public record Glyph(char ch, String texture, int top, int height, int width) {
        public int ascent() {
            return 13 - top;
        }
    }

    public static final char BG_MAIN = '\uE000';
    public static final char BG_LIST = '\uE001';
    private static final char SEL0 = '\uE010';
    private static final char DEL0 = '\uE020';
    private static final char DIM0 = '\uE030';

    public static final List<Glyph> GLYPHS = new ArrayList<>();

    static {
        GLYPHS.add(new Glyph(BG_MAIN, "bg_main", 0, 221, 176));
        GLYPHS.add(new Glyph(BG_LIST, "bg_list", 0, 221, 176));
        for (int r = 0; r < 6; r++) {
            int top = 17 + 18 * r;
            GLYPHS.add(new Glyph((char) (SEL0 + r), "sel", top, 18, 18));
            GLYPHS.add(new Glyph((char) (DEL0 + r), "del", top, 18, 18));
            GLYPHS.add(new Glyph((char) (DIM0 + r), "dim", top, 18, 18));
        }
    }

    /** Znaki odstepu: '\uF000' + k = +2^k px, '\uF010' + k = -2^k px (k = 0..9). */
    public static Map<String, Integer> spaceAdvances() {
        Map<String, Integer> m = new HashMap<>();
        for (int k = 0; k < 10; k++) {
            m.put(String.valueOf((char) (0xF000 + k)), 1 << k);
            m.put(String.valueOf((char) (0xF010 + k)), -(1 << k));
        }
        return m;
    }

    /** Fragment tekstu: tresc, kolor RGB, pogrubienie. */
    public record Seg(String text, int rgb, boolean bold) {}

    private final List<Component> parts = new ArrayList<>();
    /** Polozenie "kursora" w px okna (klient zaczyna tytul w x = 8). */
    private int cursor = 8;

    public GuiTitle glyph(char ch, int x) {
        moveTo(x);
        parts.add(Component.text(String.valueOf(ch)).font(GUI_FONT).color(WHITE));
        cursor += advance(ch);
        return this;
    }

    /** Nakladka 18x18 na slocie (0..53) gornej czesci okna. */
    public GuiTitle slotOverlay(Overlay type, int slot) {
        int row = slot / 9, col = slot % 9;
        char base = switch (type) {
            case SELECTED -> SEL0;
            case DELETE -> DEL0;
            case DISABLED -> DIM0;
        };
        return glyph((char) (base + row), 7 + 18 * col);
    }

    public enum Overlay {SELECTED, DELETE, DISABLED}

    /** Tekst z lewa krawedzia w x i gorna krawedzia liter w wierszu y (6 lub jeden z {@link #TEXT_ROWS}). */
    public GuiTitle text(List<Seg> segs, int x, int y) {
        moveTo(x);
        Key font = fontFor(y);
        for (Seg s : segs) {
            parts.add(Component.text(s.text()).font(font).color(TextColor.color(s.rgb()))
                    .decoration(TextDecoration.BOLD, s.bold()));
        }
        cursor += width(segs);
        return this;
    }

    /** Tekst z cieniem (cien rysowany o 1 px w prawo i w dol). */
    public GuiTitle shadowText(List<Seg> segs, int x, int y, int shadowRgb) {
        List<Seg> sh = new ArrayList<>();
        for (Seg s : segs) sh.add(new Seg(s.text(), shadowRgb, s.bold()));
        text(sh, x + 1, y + 1);
        return text(segs, x, y);
    }

    public GuiTitle centered(List<Seg> segs, int centerX, int y, Integer shadowRgb) {
        int x = centerX - (width(segs) - 1) / 2;
        return shadowRgb == null ? text(segs, x, y) : shadowText(segs, x, y, shadowRgb);
    }

    public GuiTitle rightAligned(List<Seg> segs, int rightX, int y, Integer shadowRgb) {
        int x = rightX - (width(segs) - 1);
        return shadowRgb == null ? text(segs, x, y) : shadowText(segs, x, y, shadowRgb);
    }

    public Component build() {
        return Component.text("").children(parts);
    }

    // ------------------------------------------------------------ pomocnicze

    private void moveTo(int x) {
        int d = x - cursor;
        if (d == 0) return;
        StringBuilder sb = new StringBuilder();
        int a = Math.abs(d);
        int base = d > 0 ? 0xF000 : 0xF010;
        for (int k = 9; k >= 0; k--) {
            while (a >= (1 << k)) {
                sb.append((char) (base + k));
                a -= 1 << k;
            }
        }
        parts.add(Component.text(sb.toString()).font(GUI_FONT));
        cursor = x;
    }

    private static int advance(char ch) {
        for (Glyph g : GLYPHS) if (g.ch() == ch) return g.width() + 1;
        return 0;
    }

    private static Key fontFor(int y) {
        if (y == 6) return DEFAULT_FONT;
        for (int r : TEXT_ROWS) if (r == y) return Key.key("mcmodels", "t" + y);
        throw new IllegalArgumentException("Brak czcionki dla wiersza " + y);
    }

    // ------------------------------------------------------------ szerokosci czcionki domyslnej

    private static final Map<Integer, Integer> WIDTHS = new HashMap<>();
    private static JsonObject fontData;

    /** Dane czcionki domyslnej (uklad znakow + szerokosci), generowane przez tools/gui_assets.py. */
    public static synchronized JsonObject fontData() {
        if (fontData == null) {
            try (InputStream in = GuiTitle.class.getResourceAsStream("/pack/gui/font_default.json")) {
                if (in == null) throw new IllegalStateException("Brak /pack/gui/font_default.json");
                fontData = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            for (Map.Entry<String, JsonElement> e : fontData.getAsJsonObject("widths").entrySet()) {
                WIDTHS.put(e.getKey().codePointAt(0), e.getValue().getAsInt());
            }
        }
        return fontData;
    }

    public static int width(String s, boolean bold) {
        fontData();
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            w += WIDTHS.getOrDefault(cp, 6) + (bold ? 1 : 0);
            i += Character.charCount(cp);
        }
        return w;
    }

    public static int width(List<Seg> segs) {
        int w = 0;
        for (Seg s : segs) w += width(s.text(), s.bold());
        return w;
    }

    /** Przycina tekst do maksymalnej szerokosci, dodajac wielokropek. */
    public static String fit(String s, int maxWidth, boolean bold) {
        if (width(s, bold) <= maxWidth) return s;
        String dots = "...";
        int limit = maxWidth - width(dots, bold);
        StringBuilder sb = new StringBuilder();
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int cw = width(new String(Character.toChars(cp)), bold);
            if (w + cw > limit) break;
            sb.appendCodePoint(cp);
            w += cw;
            i += Character.charCount(cp);
        }
        return sb.toString().stripTrailing() + dots;
    }

    public static List<Seg> segs(Object... spec) {
        // segs("tekst", 0xRRGGBB, "tekst2", 0xRRGGBB, ...) - bez pogrubienia
        List<Seg> out = new ArrayList<>();
        for (int i = 0; i + 1 < spec.length; i += 2) out.add(new Seg((String) spec[i], (Integer) spec[i + 1], false));
        return out;
    }

    /** Tekst z gradientem koloru (kolor liczony na kazda litere). */
    public static List<Seg> gradient(String s, int from, int to, boolean bold) {
        List<Seg> out = new ArrayList<>();
        int n = s.codePointCount(0, s.length());
        int idx = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            float t = n <= 1 ? 0f : idx / (float) (n - 1);
            int r = Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
            int g = Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
            int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
            out.add(new Seg(new String(Character.toChars(cp)), (r << 16) | (g << 8) | b, bold));
            i += Character.charCount(cp);
            idx++;
        }
        return out;
    }
}
