package pl.mcmodels.anim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Bardzo maly interpreter wyrazen Molang uzywanych w klatkach kluczowych animacji Blockbench
 * (np. {@code math.sin(query.anim_time * 360) * 10}). Obslugiwane: liczby, + - * /, nawiasy,
 * operator warunkowy {@code a ? b : c}, porownania, funkcje {@code math.*} oraz zmienne
 * {@code query.anim_time}, {@code query.life_time}, {@code query.ground_speed},
 * {@code query.modified_move_speed}, {@code query.is_on_ground}, {@code query.is_sneaking},
 * {@code query.head_x_rotation}, {@code query.head_y_rotation}. Nieznane zmienne maja wartosc 0.
 */
public final class Molang {
    private Molang() {}

    /** Stan gracza dostepny dla wyrazen. */
    public static final class Ctx {
        public float animTime;
        public float lifeTime;
        public float groundSpeed;
        public float moveSpeed;
        public float onGround = 1f;
        public float sneaking;
        public float headPitch;
        public float headYaw;
    }

    public interface Expr {
        float eval(Ctx c);
    }

    /** Stala lub wyrazenie z kodem zrodlowym (do zapisu w JSON). */
    public static final class Value {
        public final String source; // null dla stalej
        public final float constant;
        private final Expr expr;

        private Value(String source, float constant, Expr expr) {
            this.source = source;
            this.constant = constant;
            this.expr = expr;
        }

        public static Value of(float v) {
            return new Value(null, v, null);
        }

        /** Tworzy wartosc z tekstu klatki; pusty tekst = 0, liczba = stala. Bledne wyrazenie = 0. */
        public static Value parse(String text) {
            if (text == null) return of(0f);
            String t = text.trim();
            if (t.isEmpty()) return of(0f);
            try {
                return of(Float.parseFloat(t.replace(',', '.')));
            } catch (NumberFormatException ignored) {
            }
            if (t.length() > 512) return of(0f);
            try {
                Expr e = compile(t);
                return new Value(t, 0f, e);
            } catch (RuntimeException e) {
                return of(0f);
            }
        }

        public boolean isConstant() {
            return expr == null;
        }

        public float get(Ctx c) {
            if (expr == null) return constant;
            float v = expr.eval(c);
            return Float.isFinite(v) ? v : 0f;
        }
    }

    public static Expr compile(String src) {
        Parser p = new Parser(tokenize(src));
        // wyrazenia wielowyrazeniowe ("a; b; return c") - bierzemy ostatnie z "return" lub pierwsze
        Expr e = p.statements();
        return e;
    }

    // ------------------------------------------------------------ lekser

    private record Tok(char kind, String text, float num) {}

    private static List<Tok> tokenize(String s) {
        List<Tok> out = new ArrayList<>();
        int i = 0;
        String lower = s.toLowerCase(Locale.ROOT);
        while (i < lower.length()) {
            char c = lower.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < lower.length() && Character.isDigit(lower.charAt(i + 1)))) {
                int j = i;
                while (j < lower.length() && (Character.isDigit(lower.charAt(j)) || lower.charAt(j) == '.')) j++;
                if (j < lower.length() && lower.charAt(j) == 'f') j++;
                String num = lower.substring(i, j).replace("f", "");
                out.add(new Tok('n', num, Float.parseFloat(num)));
                i = j;
            } else if (Character.isLetter(c) || c == '_') {
                int j = i;
                while (j < lower.length() && (Character.isLetterOrDigit(lower.charAt(j)) || lower.charAt(j) == '_' || lower.charAt(j) == '.')) j++;
                out.add(new Tok('i', lower.substring(i, j), 0));
                i = j;
            } else {
                String two = i + 1 < lower.length() ? lower.substring(i, i + 2) : "";
                if (two.equals("<=") || two.equals(">=") || two.equals("==") || two.equals("!=") || two.equals("&&") || two.equals("||") || two.equals("??")) {
                    out.add(new Tok('o', two, 0));
                    i += 2;
                } else if ("+-*/(),?:<>!;".indexOf(c) >= 0) {
                    out.add(new Tok('o', String.valueOf(c), 0));
                    i++;
                } else {
                    throw new IllegalArgumentException("Nieznany znak: " + c);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------ parser (zejscie rekurencyjne)

    private static final class Parser {
        final List<Tok> t;
        int p;

        Parser(List<Tok> t) {
            this.t = t;
        }

        boolean is(String op) {
            return p < t.size() && t.get(p).kind() == 'o' && t.get(p).text().equals(op);
        }

        void expect(String op) {
            if (!is(op)) throw new IllegalArgumentException("Oczekiwano " + op);
            p++;
        }

        Expr statements() {
            Expr result = null;
            while (p < t.size()) {
                if (p < t.size() && t.get(p).kind() == 'i' && t.get(p).text().equals("return")) {
                    p++;
                    return ternary();
                }
                Expr e = ternary();
                if (result == null) result = e;
                if (is(";")) p++;
                else break;
            }
            if (p < t.size()) throw new IllegalArgumentException("Nadmiarowe symbole");
            return result == null ? c -> 0f : result;
        }

        Expr ternary() {
            Expr cond = logical();
            if (is("?")) {
                p++;
                Expr a = ternary();
                if (is(":")) {
                    p++;
                    Expr b = ternary();
                    return c -> cond.eval(c) != 0f ? a.eval(c) : b.eval(c);
                }
                return c -> cond.eval(c) != 0f ? a.eval(c) : 0f;
            }
            if (is("??")) {
                p++;
                Expr b = ternary();
                return c -> cond.eval(c);
            }
            return cond;
        }

        Expr logical() {
            Expr l = comparison();
            while (is("&&") || is("||")) {
                String op = t.get(p++).text();
                Expr r = comparison();
                Expr a = l;
                l = op.equals("&&") ? c -> (a.eval(c) != 0f && r.eval(c) != 0f) ? 1f : 0f
                        : c -> (a.eval(c) != 0f || r.eval(c) != 0f) ? 1f : 0f;
            }
            return l;
        }

        Expr comparison() {
            Expr l = additive();
            while (is("<") || is(">") || is("<=") || is(">=") || is("==") || is("!=")) {
                String op = t.get(p++).text();
                Expr r = additive();
                Expr a = l;
                l = switch (op) {
                    case "<" -> c -> a.eval(c) < r.eval(c) ? 1f : 0f;
                    case ">" -> c -> a.eval(c) > r.eval(c) ? 1f : 0f;
                    case "<=" -> c -> a.eval(c) <= r.eval(c) ? 1f : 0f;
                    case ">=" -> c -> a.eval(c) >= r.eval(c) ? 1f : 0f;
                    case "==" -> c -> a.eval(c) == r.eval(c) ? 1f : 0f;
                    default -> c -> a.eval(c) != r.eval(c) ? 1f : 0f;
                };
            }
            return l;
        }

        Expr additive() {
            Expr l = multiplicative();
            while (is("+") || is("-")) {
                boolean plus = t.get(p++).text().equals("+");
                Expr r = multiplicative();
                Expr a = l;
                l = plus ? c -> a.eval(c) + r.eval(c) : c -> a.eval(c) - r.eval(c);
            }
            return l;
        }

        Expr multiplicative() {
            Expr l = unary();
            while (is("*") || is("/")) {
                boolean mul = t.get(p++).text().equals("*");
                Expr r = unary();
                Expr a = l;
                l = mul ? c -> a.eval(c) * r.eval(c) : c -> {
                    float d = r.eval(c);
                    return d == 0f ? 0f : a.eval(c) / d;
                };
            }
            return l;
        }

        Expr unary() {
            if (is("-")) {
                p++;
                Expr e = unary();
                return c -> -e.eval(c);
            }
            if (is("+")) {
                p++;
                return unary();
            }
            if (is("!")) {
                p++;
                Expr e = unary();
                return c -> e.eval(c) == 0f ? 1f : 0f;
            }
            return primary();
        }

        Expr primary() {
            if (p >= t.size()) throw new IllegalArgumentException("Niepelne wyrazenie");
            Tok tok = t.get(p);
            if (tok.kind() == 'n') {
                p++;
                float v = tok.num();
                return c -> v;
            }
            if (is("(")) {
                p++;
                Expr e = ternary();
                expect(")");
                return e;
            }
            if (tok.kind() == 'i') {
                p++;
                String name = tok.text();
                if (is("(")) {
                    p++;
                    List<Expr> args = new ArrayList<>();
                    if (!is(")")) {
                        args.add(ternary());
                        while (is(",")) {
                            p++;
                            args.add(ternary());
                        }
                    }
                    expect(")");
                    return function(name, args);
                }
                return variable(name);
            }
            throw new IllegalArgumentException("Nieoczekiwany symbol: " + tok.text());
        }
    }

    private static Expr arg(List<Expr> a, int i) {
        return i < a.size() ? a.get(i) : c -> 0f;
    }

    private static Expr function(String name, List<Expr> a) {
        String n = name.startsWith("math.") ? name.substring(5) : name;
        Expr a0 = arg(a, 0), a1 = arg(a, 1), a2 = arg(a, 2);
        final float d2r = (float) (Math.PI / 180.0);
        return switch (n) {
            case "sin" -> c -> (float) Math.sin(a0.eval(c) * d2r);
            case "cos" -> c -> (float) Math.cos(a0.eval(c) * d2r);
            case "asin" -> c -> (float) Math.toDegrees(Math.asin(a0.eval(c)));
            case "acos" -> c -> (float) Math.toDegrees(Math.acos(a0.eval(c)));
            case "atan" -> c -> (float) Math.toDegrees(Math.atan(a0.eval(c)));
            case "atan2" -> c -> (float) Math.toDegrees(Math.atan2(a0.eval(c), a1.eval(c)));
            case "abs" -> c -> Math.abs(a0.eval(c));
            case "sqrt" -> c -> (float) Math.sqrt(Math.max(0f, a0.eval(c)));
            case "pow" -> c -> (float) Math.pow(a0.eval(c), a1.eval(c));
            case "exp" -> c -> (float) Math.exp(a0.eval(c));
            case "ln" -> c -> (float) Math.log(a0.eval(c));
            case "floor" -> c -> (float) Math.floor(a0.eval(c));
            case "ceil" -> c -> (float) Math.ceil(a0.eval(c));
            case "round" -> c -> (float) Math.round(a0.eval(c));
            case "trunc" -> c -> (float) (long) a0.eval(c);
            case "sign" -> c -> Math.signum(a0.eval(c));
            case "min" -> c -> Math.min(a0.eval(c), a1.eval(c));
            case "max" -> c -> Math.max(a0.eval(c), a1.eval(c));
            case "mod" -> c -> {
                float m = a1.eval(c);
                return m == 0f ? 0f : a0.eval(c) % m;
            };
            case "clamp" -> c -> Math.max(a1.eval(c), Math.min(a2.eval(c), a0.eval(c)));
            case "lerp" -> c -> {
                float x = a0.eval(c);
                return x + (a1.eval(c) - x) * a2.eval(c);
            };
            case "lerprotate" -> c -> {
                float x = a0.eval(c), y = a1.eval(c);
                float d = ((y - x) % 360f + 540f) % 360f - 180f;
                return x + d * a2.eval(c);
            };
            case "hermite_blend" -> c -> {
                float x = a0.eval(c);
                return 3 * x * x - 2 * x * x * x;
            };
            case "pi" -> c -> (float) Math.PI;
            default -> c -> 0f;
        };
    }

    private static Expr variable(String name) {
        String n = name;
        if (n.startsWith("query.")) n = "q." + n.substring(6);
        if (n.startsWith("variable.")) n = "v." + n.substring(9);
        return switch (n) {
            case "math.pi" -> c -> (float) Math.PI;
            case "q.anim_time" -> c -> c.animTime;
            case "q.life_time", "q.time_stamp" -> c -> c.lifeTime;
            case "q.ground_speed" -> c -> c.groundSpeed;
            case "q.modified_move_speed" -> c -> c.moveSpeed;
            case "q.modified_distance_moved", "q.walk_distance" -> c -> c.lifeTime * c.groundSpeed;
            case "q.is_on_ground" -> c -> c.onGround;
            case "q.is_sneaking" -> c -> c.sneaking;
            case "q.head_x_rotation" -> c -> c.headPitch;
            case "q.head_y_rotation" -> c -> c.headYaw;
            case "q.delta_time" -> c -> 0.05f;
            case "true" -> c -> 1f;
            case "false" -> c -> 0f;
            default -> c -> 0f;
        };
    }
}
