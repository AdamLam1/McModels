package pl.mcmodels.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.profile.PlayerTextures;
import pl.mcmodels.McModelsPlugin;
import pl.mcmodels.config.Settings;
import pl.mcmodels.pack.ResourcePackBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Katalog skinow i modeli (wbudowanych + wgranych przez graczy) oraz wybory graczy. */
public final class CatalogManager {
    private final McModelsPlugin plugin;
    private final Settings settings;
    private final SecureRandom random = new SecureRandom();

    private final Map<String, Skin> skins = new LinkedHashMap<>();
    private final Map<String, CatalogModel> models = new LinkedHashMap<>();
    private final Map<UUID, Choice> choices = new HashMap<>();
    private final List<String> builtinSkinOrder = new ArrayList<>();
    private final List<String> builtinModelOrder = new ArrayList<>();

    private final File skinsDir;
    private final File modelsDir;
    private final File importDir;
    private final File packDir;
    private final File packFile;
    private final File dataFile;

    private ResourcePackBuilder.PackData packData;
    private Runnable packChanged = () -> {};
    private Consumer<UUID> selectionInvalidated = u -> {};
    /** Raport z ostatniego importu folderu import/ (dla administratora). */
    private final List<String> importReport = new ArrayList<>();
    private int importedModels;
    private int importedSkins;

    public static final class Choice {
        public String name;
        public String skinId;
        public String modelId;
    }

    public CatalogManager(McModelsPlugin plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        File folder = plugin.getDataFolder();
        this.skinsDir = new File(folder, "skins");
        this.modelsDir = new File(folder, "models");
        this.importDir = new File(folder, "import");
        this.packDir = new File(folder, "pack");
        this.packFile = new File(packDir, "pack.zip");
        this.dataFile = new File(folder, "data.yml");
        skinsDir.mkdirs();
        modelsDir.mkdirs();
        packDir.mkdirs();
        importDir.mkdirs();
    }

    public void setPackChangedCallback(Runnable r) {
        this.packChanged = r == null ? () -> {} : r;
    }

    public void setSelectionInvalidatedCallback(Consumer<UUID> c) {
        this.selectionInvalidated = c == null ? u -> {} : c;
    }

    // ------------------------------------------------------------ ladowanie

    public void loadAll() {
        skins.clear();
        models.clear();
        choices.clear();
        builtinSkinOrder.clear();
        builtinModelOrder.clear();
        loadBuiltin();
        loadImported();
        loadCustom();
        loadChoices();
        rebuildPack(packData != null);
        plugin.getLogger().info("Zaladowano " + skins.size() + " skorek i " + models.size() + " modeli 3D"
                + " (z folderu import/: " + importedModels + " modeli, " + importedSkins + " skorek).");
    }

    public File importDir() {
        return importDir;
    }

    public List<String> importReport() {
        return List.copyOf(importReport);
    }

    public int importedModels() {
        return importedModels;
    }

    public int importedSkins() {
        return importedSkins;
    }

    // ------------------------------------------------------------ folder import/ (modele serwerowe)

    /**
     * Wczytuje modele i skorki dodane przez administratora do folderu {@code plugins/McModels/import/}:
     * pliki .bbmodel (Blockbench) staja sie modelami 3D, a pliki .png 64x64 - skorkami.
     * Opcjonalny plik import/catalog.yml pozwala ustawic nazwe, opis, uprawnienie i skale.
     */
    private void loadImported() {
        importReport.clear();
        importedModels = 0;
        importedSkins = 0;
        importDir.mkdirs();
        writeImportReadme();
        File metaFile = new File(importDir, "catalog.yml");
        YamlConfiguration meta = metaFile.isFile() ? YamlConfiguration.loadConfiguration(metaFile) : new YamlConfiguration();
        File[] files = importDir.listFiles(File::isFile);
        if (files == null) return;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            String fileName = f.getName();
            String lower = fileName.toLowerCase(Locale.ROOT);
            boolean isModel = lower.endsWith(".bbmodel");
            boolean isSkin = lower.endsWith(".png");
            if (!isModel && !isSkin) continue;
            String base = fileName.substring(0, fileName.lastIndexOf('.'));
            ConfigurationSection m = meta.getConfigurationSection(metaKey(fileName));
            if (m == null) m = meta.getConfigurationSection(metaKey(base));
            if (m != null && !m.getBoolean("enabled", true)) {
                importReport.add("~ " + fileName + ": wylaczony w catalog.yml");
                continue;
            }
            String id = uniqueImportId(slug(base));
            String niceBase = isSkin ? base.replaceAll("(?i)[_-]slim$", "") : base;
            String name = displayName(m != null ? m.getString("name") : null, niceBase.isEmpty() ? base : niceBase);
            String description = m != null ? m.getString("description", "") : "";
            String permission = m != null ? m.getString("permission", null) : null;
            if (permission != null && permission.isBlank()) permission = null;
            try {
                if (isModel) {
                    if (f.length() > 64L * 1024 * 1024) throw new IllegalArgumentException("plik jest wiekszy niz 64 MB");
                    ModelSpec spec = BbmodelImporter.importBbmodel(Files.readString(f.toPath(), StandardCharsets.UTF_8));
                    if (m != null && m.isSet("scale")) spec.scale = ModelSpec.clamp((float) m.getDouble("scale", 1.0), 0.25f, 4f);
                    CatalogModel cm = new CatalogModel(id, name, description, spec, false, null);
                    cm.importFile = fileName;
                    cm.permission = permission;
                    models.put(id, cm);
                    importedModels++;
                    int cubes = 0;
                    for (ModelSpec.Part p : spec.parts) cubes += p.cubes.size();
                    importReport.add("+ " + fileName + " -> model '" + name + "' (id: " + id + ", czesci: " + spec.parts.size() + ", kostki: " + cubes + ")");
                } else {
                    byte[] png = Files.readAllBytes(f.toPath());
                    if (!isValidSkinPng(png)) throw new IllegalArgumentException("skorka musi byc plikiem PNG 64x64 (maks. 1,5 MB)");
                    String modelStr = m != null ? m.getString("model", null) : null;
                    boolean slim = modelStr != null ? "SLIM".equalsIgnoreCase(modelStr) : lower.endsWith("_slim.png") || lower.endsWith("-slim.png");
                    Skin sk = new Skin(id, name, description, false, null, png, slim ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC);
                    sk.importFile = fileName;
                    sk.permission = permission;
                    skins.put(id, sk);
                    attachSkinVisual(sk);
                    importedSkins++;
                    importReport.add("+ " + fileName + " -> skorka '" + name + "' (id: " + id + ", " + (slim ? "slim" : "klasyczna") + ")");
                }
            } catch (Exception e) {
                String why = e instanceof IllegalArgumentException && e.getMessage() != null ? e.getMessage() : e.toString();
                importReport.add("! " + fileName + ": " + why);
                plugin.getLogger().warning("Pomijam plik import/" + fileName + ": " + why);
            }
        }
    }

    /** Klucz sekcji catalog.yml (kropki w nazwie pliku zamieniane na podkreslenia, bo YAML traktuje je jak sciezke). */
    private static String metaKey(String fileName) {
        return fileName.replace('.', '_');
    }

    private static String displayName(String configured, String base) {
        String n = configured != null && !configured.isBlank() ? configured.trim() : base.replace('_', ' ').replace('-', ' ').trim();
        if (n.isEmpty()) n = "Model";
        if (n.length() > 32) n = n.substring(0, 32).trim();
        return n;
    }

    /** Zamienia nazwe pliku na identyfikator zgodny z paczka zasobow ([a-z0-9_]). */
    public static String slug(String raw) {
        String s = raw == null ? "" : raw.replace('ł', 'l').replace('Ł', 'L');
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
            if (ok) sb.append(ch);
            else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '_') sb.append('_');
            if (sb.length() >= 40) break;
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '_') sb.setLength(sb.length() - 1);
        return sb.length() == 0 ? "model" : sb.toString();
    }

    private String uniqueImportId(String slug) {
        String id = "srv_" + slug;
        int i = 2;
        while (skins.containsKey(id) || models.containsKey(id)) id = "srv_" + slug + "_" + (i++);
        return id;
    }

    /** Znacznik wersji README - starsze, wygenerowane przez plugin README zostaja odswiezone. */
    private static final String README_VERSION = "[README v4]";

    private void writeImportReadme() {
        File readme = new File(importDir, "README.txt");
        if (readme.exists()) {
            try {
                String cur = Files.readString(readme.toPath(), StandardCharsets.UTF_8);
                // nadpisz tylko README wygenerowane przez plugin (starsza wersja); wlasne pliki admina zostaw
                if (cur.contains(README_VERSION) || !cur.startsWith("McModels - folder import/")) return;
            } catch (IOException e) {
                return;
            }
        }
        String text = """
                McModels - folder import/ (modele i skorki serwerowe)
                ======================================================
                %s

                Wrzuc tutaj pliki, aby dodac je do katalogu dla WSZYSTKICH graczy:
                  * *.bbmodel  - model 3D z Blockbench (tekstury musza byc osadzone w pliku, PNG),
                  * *.png      - skorka 64x64 (konczaca sie na _slim.png = model ramion slim).

                Potem wpisz /models reload albo /models import scan (lub zrestartuj serwer).
                Raport importu: /models import

                Jak przygotowac model w Blockbench:
                  * przod postaci patrzy w strone -Z (polnoc), stopy na wysokosci Y = 0,
                    ok. 32 piksele wzrostu = wysokosc gracza (1,8 bloku),
                  * grupy (kosci) nazwij tak, aby animowaly sie jak cialo gracza:
                      head / glowa            - obraca sie razem z glowa gracza,
                      body / tulow / korpus   - tulow (pochyla sie przy kucaniu),
                      right_arm / prawa_reka, left_arm / lewa_reka  - rece (chodzenie, zamach,
                                                naciaganie luku, jedzenie, tarcza...),
                      right_leg / prawa_noga, left_leg / lewa_noga  - nogi (chodzenie, siedzenie),
                      ...glow / ...swiec...  - grupa swieci (pelna jasnosc w nocy, np. oczy_glow),
                      item_right / przedmiot_prawy  - punkt chwytu przedmiotu w prawej dloni,
                      item_left  / przedmiot_lewy   - punkt chwytu przedmiotu w lewej dloni
                                                (pusta grupa albo lokator wewnatrz grupy reki;
                                                bez niej przedmiot trafia na koniec reki;
                                                wlasciciel w widoku F5 widzi przedmiot rysowany przez
                                                swoja gre przy dloni zwyklej postaci - jesli punkt chwytu
                                                lezy gdzie indziej, w jego widoku reka z przedmiotem
                                                przesuwa sie do tego miejsca, inni widza model bez zmian),
                    pozostale grupy sa statyczne (podazaja za rodzicem),
                  * punkt obrotu (pivot) grupy = staw (bark, biodro, szyja) - moze byc dowolnie
                    przesuniety wzgledem kostek.

                Animacje z Blockbench (zakladka Animate, zapisane w pliku .bbmodel):
                  * kanaly rotation / position / scale, interpolacja linear, catmullrom, step,
                    wartosci liczbowe albo wyrazenia Molang (np. math.sin(query.anim_time * 180) * 30),
                  * nazwa animacji (np. "animation.smok.walk" - liczy sie czesc po ostatniej kropce):
                      idle   / spoczynek  - gdy gracz stoi,
                      walk   / chod       - przy chodzeniu (tempo zgodne z ruchem gracza),
                      sneak  / kucanie    - przy kucaniu,
                      run    / bieg       - przy sprincie,
                      sneak_walk          - przy chodzeniu w kucki,
                      attack / atak       - przy uderzeniu (attack_1, attack_2... = warianty),
                      jump   / skok       - przy skoku,
                      hurt   / obrazenia  - po otrzymaniu obrazen,
                      death  / smierc     - po smierci,
                      fidget / gest       - co kilkanascie sekund, gdy gracz stoi,
                      emote_<nazwa>       - po komendzie /models emote <nazwa>,
                      swim   / plywanie   - przy plywaniu,
                      fly    / lot        - przy lataniu (elytra, tryb kreatywny),
                      sit    / siedzenie  - w pojezdzie (kon, lodka, wozek),
                    kazda inna animacja z petla (Loop Mode: loop) gra stale (np. ogon, skrzydla),
                  * animacje Blockbench nakladaja sie na animacje gracza; jesli animacja walk
                    rusza nogami, wbudowane machanie nogami zostaje wylaczone.

                Opcjonalny plik catalog.yml (w tym folderze) - klucz to nazwa pliku z kropkami zamienionymi na _:

                  smok_bbmodel:
                    name: "Smok Ognisty"
                    description: "Model dla VIP-ow"
                    permission: "mcmodels.model.smok"   # bez tego model jest dostepny dla kazdego
                    scale: 1.2                          # 0.25 - 4.0
                  krolowa_slim_png:
                    name: "Krolowa"
                    model: SLIM
                  stary_model_bbmodel:
                    enabled: false
                """.formatted(README_VERSION);
        try {
            Files.writeString(readme.toPath(), text, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void loadBuiltin() {
        try (InputStream in = plugin.getResource("builtin/catalog.json")) {
            if (in == null) {
                plugin.getLogger().warning("Brak pliku builtin/catalog.json w pluginie - katalog wbudowany jest pusty.");
                return;
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("skins")) {
                JsonObject o = el.getAsJsonObject();
                String id = o.get("id").getAsString();
                String file = o.get("file").getAsString();
                byte[] png = readResource("builtin/" + file);
                if (png == null) {
                    plugin.getLogger().warning("Brak pliku skorki wbudowanej: " + file);
                    continue;
                }
                PlayerTextures.SkinModel model = "SLIM".equalsIgnoreCase(ModelSpec.str(o, "model", "CLASSIC"))
                        ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC;
                Skin s = new Skin(id, ModelSpec.str(o, "name", id), ModelSpec.str(o, "description", ""), true, null, png, model);
                skins.put(id, s);
                attachSkinVisual(s);
                builtinSkinOrder.add(id);
            }
            for (JsonElement el : root.getAsJsonArray("models")) {
                JsonObject o = el.getAsJsonObject();
                String id = o.get("id").getAsString();
                String specFile = o.get("spec").getAsString();
                byte[] specBytes = readResource("builtin/" + specFile);
                if (specBytes == null) {
                    plugin.getLogger().warning("Brak pliku modelu wbudowanego: " + specFile);
                    continue;
                }
                ModelSpec spec;
                try {
                    spec = ModelSpec.fromJson(new String(specBytes, StandardCharsets.UTF_8));
                } catch (Exception e) {
                    plugin.getLogger().warning("Uszkodzony model wbudowany " + id + ": " + e.getMessage());
                    continue;
                }
                boolean ok = true;
                JsonArray texFiles = o.getAsJsonArray("textures");
                if (texFiles == null || texFiles.size() != spec.textures.size()) {
                    plugin.getLogger().warning("Niezgodna liczba tekstur modelu wbudowanego " + id);
                    continue;
                }
                for (int i = 0; i < texFiles.size(); i++) {
                    byte[] png = readResource("builtin/" + texFiles.get(i).getAsString());
                    if (png == null) {
                        plugin.getLogger().warning("Brak tekstury " + texFiles.get(i).getAsString() + " modelu " + id);
                        ok = false;
                        break;
                    }
                    spec.textures.get(i).png = png;
                }
                if (!ok) continue;
                CatalogModel m = new CatalogModel(id, ModelSpec.str(o, "name", id), ModelSpec.str(o, "description", ""), spec, true, null);
                m.credit = ModelSpec.str(o, "credit", null);
                models.put(id, m);
                builtinModelOrder.add(id);
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Blad wczytywania katalogu wbudowanego: " + e);
        }
    }

    private byte[] readResource(String path) {
        try (InputStream in = plugin.getResource(path)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    private void loadCustom() {
        if (!dataFile.isFile()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection cs = data.getConfigurationSection("custom-skins");
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection s = cs.getConfigurationSection(id);
                if (s == null) continue;
                File f = new File(skinsDir, id + ".png");
                if (!f.isFile()) continue;
                try {
                    byte[] png = Files.readAllBytes(f.toPath());
                    if (!isValidSkinPng(png)) {
                        plugin.getLogger().warning("Pomijam uszkodzona skorke gracza: " + id);
                        continue;
                    }
                    PlayerTextures.SkinModel model = "SLIM".equalsIgnoreCase(s.getString("model", "CLASSIC"))
                            ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC;
                    UUID owner = parseUuid(s.getString("owner"));
                    Skin sk = new Skin(id, s.getString("name", id), s.getString("description", ""), false, owner, png, model);
                    UUID author = parseUuid(s.getString("author"));
                    if (author != null) sk.author = author;
                    skins.put(id, sk);
                    attachSkinVisual(sk);
                } catch (Exception e) {
                    plugin.getLogger().warning("Pomijam uszkodzona skorke gracza: " + id + " (" + e.getMessage() + ")");
                }
            }
        }
        ConfigurationSection cm = data.getConfigurationSection("custom-models");
        if (cm != null) {
            for (String id : cm.getKeys(false)) {
                ConfigurationSection s = cm.getConfigurationSection(id);
                if (s == null) continue;
                File dir = new File(modelsDir, id);
                File specFile = new File(dir, "model.json");
                if (!specFile.isFile()) continue;
                try {
                    ModelSpec spec = ModelSpec.fromJson(Files.readString(specFile.toPath(), StandardCharsets.UTF_8));
                    boolean ok = !spec.textures.isEmpty();
                    for (int i = 0; i < spec.textures.size(); i++) {
                        File tf = new File(dir, "tex_" + i + ".png");
                        if (!tf.isFile()) {
                            ok = false;
                            break;
                        }
                        byte[] png = Files.readAllBytes(tf.toPath());
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
                        if (img == null) {
                            ok = false;
                            break;
                        }
                        spec.textures.get(i).png = png;
                    }
                    if (!ok) {
                        plugin.getLogger().warning("Pomijam uszkodzony model gracza: " + id);
                        continue;
                    }
                    UUID owner = parseUuid(s.getString("owner"));
                    CatalogModel model = new CatalogModel(id, s.getString("name", id), s.getString("description", ""), spec, false, owner);
                    UUID author = parseUuid(s.getString("author"));
                    if (author != null) model.author = author;
                    models.put(id, model);
                } catch (Exception e) {
                    plugin.getLogger().warning("Pomijam uszkodzony model gracza: " + id + " (" + e.getMessage() + ")");
                }
            }
        }
    }

    private UUID parseUuid(String s) {
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void loadChoices() {
        if (!dataFile.isFile()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection ps = data.getConfigurationSection("players");
        if (ps == null) return;
        for (String key : ps.getKeys(false)) {
            UUID uuid = parseUuid(key);
            if (uuid == null) continue;
            ConfigurationSection s = ps.getConfigurationSection(key);
            if (s == null) continue;
            Choice c = new Choice();
            c.name = s.getString("name", "");
            c.skinId = s.getString("skin", null);
            c.modelId = s.getString("model", null);
            if (c.skinId != null && !skins.containsKey(c.skinId)) c.skinId = null;
            if (c.modelId != null && !models.containsKey(c.modelId)) c.modelId = null;
            choices.put(uuid, c);
        }
    }

    private void saveData() {
        YamlConfiguration data = new YamlConfiguration();
        for (Skin s : skins.values()) {
            if (!s.isUploaded()) continue;
            String p = "custom-skins." + s.id + ".";
            data.set(p + "name", s.name);
            data.set(p + "description", s.description);
            data.set(p + "model", s.model.name());
            data.set(p + "owner", s.owner == null ? "" : s.owner.toString());
            data.set(p + "author", s.author == null ? "" : s.author.toString());
        }
        for (CatalogModel m : models.values()) {
            if (!m.isUploaded()) continue;
            String p = "custom-models." + m.id + ".";
            data.set(p + "name", m.name);
            data.set(p + "description", m.description);
            data.set(p + "owner", m.owner == null ? "" : m.owner.toString());
            data.set(p + "author", m.author == null ? "" : m.author.toString());
        }
        for (Map.Entry<UUID, Choice> e : choices.entrySet()) {
            Choice c = e.getValue();
            if (c.skinId == null && c.modelId == null && (c.name == null || c.name.isEmpty())) continue;
            String p = "players." + e.getKey() + ".";
            data.set(p + "name", c.name == null ? "" : c.name);
            data.set(p + "skin", c.skinId);
            data.set(p + "model", c.modelId);
        }
        try {
            File tmp = new File(dataFile.getParentFile(), "data.yml.tmp");
            data.save(tmp);
            Files.move(tmp.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            plugin.getLogger().severe("Nie mozna zapisac data.yml: " + e);
        }
    }

    // ------------------------------------------------------------ dostep

    public Skin skin(String id) {
        return id == null ? null : skins.get(id);
    }

    public CatalogModel model(String id) {
        return id == null ? null : models.get(id);
    }

    public Collection<CatalogModel> allModels() {
        return models.values();
    }

    public Collection<Skin> allSkins() {
        return skins.values();
    }

    /** Skorki dostepne dla gracza: wlasne prywatne, serwerowe/udostepnione, wbudowane. */
    public List<Skin> skinsFor(UUID player) {
        Player perms = Bukkit.getPlayer(player);
        List<Skin> out = new ArrayList<>();
        for (Skin s : skins.values()) {
            if (!s.builtin && !s.isPublic() && s.owner.equals(player)) out.add(s);
        }
        for (Skin s : skins.values()) {
            if (!s.builtin && s.isPublic() && s.usableBy(player, perms)) out.add(s);
        }
        for (String id : builtinSkinOrder) {
            Skin s = skins.get(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    /** Modele dostepne dla gracza: wlasne prywatne, serwerowe/udostepnione, wbudowane. */
    public List<CatalogModel> modelsFor(UUID player) {
        Player perms = Bukkit.getPlayer(player);
        List<CatalogModel> out = new ArrayList<>();
        for (CatalogModel m : models.values()) {
            if (!m.builtin && !m.isPublic() && m.owner.equals(player)) out.add(m);
        }
        for (CatalogModel m : models.values()) {
            if (!m.builtin && m.isPublic() && m.usableBy(player, perms)) out.add(m);
        }
        for (String id : builtinModelOrder) {
            CatalogModel m = models.get(id);
            if (m != null) out.add(m);
        }
        return out;
    }

    /** Liczba prywatnych skorek gracza (limit z configu). */
    public int countSkins(UUID owner) {
        int n = 0;
        for (Skin s : skins.values()) if (s.isUploaded() && owner.equals(s.owner)) n++;
        return n;
    }

    /** Liczba prywatnych modeli gracza (limit z configu). */
    public int countModels(UUID owner) {
        int n = 0;
        for (CatalogModel m : models.values()) if (m.isUploaded() && owner.equals(m.owner)) n++;
        return n;
    }

    public Choice choiceIfPresent(UUID uuid) {
        return choices.get(uuid);
    }

    public Choice choice(UUID uuid) {
        return choices.computeIfAbsent(uuid, k -> new Choice());
    }

    public Skin selectedSkin(UUID uuid) {
        Choice c = choices.get(uuid);
        if (c == null || c.skinId == null) return null;
        Skin s = skins.get(c.skinId);
        if (s == null || !s.usableBy(uuid, Bukkit.getPlayer(uuid))) return null;
        return s;
    }

    public CatalogModel selectedModel(UUID uuid) {
        Choice c = choices.get(uuid);
        if (c == null || c.modelId == null) return null;
        CatalogModel m = models.get(c.modelId);
        if (m == null || !m.usableBy(uuid, Bukkit.getPlayer(uuid))) return null;
        return m;
    }

    public void selectSkin(UUID uuid, String playerName, String skinId) {
        Skin s = skin(skinId);
        if (s == null || !s.usableBy(uuid, Bukkit.getPlayer(uuid))) throw new IllegalArgumentException("Ta skorka nie jest dostepna.");
        Choice c = choice(uuid);
        c.name = playerName;
        c.skinId = skinId;
        c.modelId = null;
        saveData();
    }

    public void selectModel(UUID uuid, String playerName, String modelId) {
        CatalogModel m = model(modelId);
        if (m == null || !m.usableBy(uuid, Bukkit.getPlayer(uuid))) throw new IllegalArgumentException("Ten model nie jest dostepny.");
        Choice c = choice(uuid);
        c.name = playerName;
        c.modelId = modelId;
        saveData();
    }

    public void clearModel(UUID uuid, String playerName) {
        Choice c = choice(uuid);
        c.name = playerName;
        c.modelId = null;
        saveData();
    }

    public void clearSkin(UUID uuid, String playerName) {
        Choice c = choice(uuid);
        c.name = playerName;
        c.skinId = null;
        saveData();
    }

    public void clearAll(UUID uuid, String playerName) {
        Choice c = choice(uuid);
        c.name = playerName;
        c.skinId = null;
        c.modelId = null;
        saveData();
    }

    // ------------------------------------------------------------ dodawanie / usuwanie

    public static boolean isValidSkinPng(byte[] png) {
        if (png == null || png.length < 8 || png.length > 1_500_000) return false;
        if ((png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') return false;
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            return img != null && img.getWidth() == 64 && img.getHeight() == 64;
        } catch (Exception e) {
            return false;
        }
    }

    public static String sanitizeName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        raw = raw.trim();
        boolean lastSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-' || ch == '.' || ch == '!') {
                sb.append(ch);
                lastSpace = false;
            } else if (Character.isWhitespace(ch) || ch == ' ') {
                if (!lastSpace && sb.length() > 0) {
                    sb.append(' ');
                    lastSpace = true;
                }
            }
            if (sb.length() >= 24) break;
        }
        return sb.toString().trim();
    }

    private String newId() {
        while (true) {
            byte[] b = new byte[5];
            random.nextBytes(b);
            StringBuilder sb = new StringBuilder("u");
            for (byte x : b) sb.append(String.format("%02x", x));
            String id = sb.toString();
            if (!skins.containsKey(id) && !models.containsKey(id)) return id;
        }
    }

    public Skin addCustomSkin(UUID owner, String playerName, String name, String description, byte[] png, PlayerTextures.SkinModel model) {
        return addCustomSkin(owner, playerName, name, description, png, model, false);
    }

    /** Dodaje skorke wgrana przez gracza; {@code shared} = od razu dostepna dla wszystkich (bez limitu). */
    public Skin addCustomSkin(UUID owner, String playerName, String name, String description, byte[] png, PlayerTextures.SkinModel model, boolean shared) {
        String clean = sanitizeName(name);
        if (clean.length() < 3) throw new IllegalArgumentException("Nazwa musi miec od 3 do 24 znakow (litery, cyfry, spacja, _ - . !).");
        if (!isValidSkinPng(png)) throw new IllegalArgumentException("Skorka musi byc plikiem PNG o wymiarach 64x64 pikseli (maks. 1,5 MB).");
        if (!shared && countSkins(owner) >= settings.maxSkinsPerPlayer) {
            throw new IllegalArgumentException("Osiagnieto limit wlasnych skorek (" + settings.maxSkinsPerPlayer + "). Usun jakas skorke, aby dodac nowa.");
        }
        String id = newId();
        Skin s = new Skin(id, clean, description == null ? "" : description.trim(), false, owner, png, model == null ? PlayerTextures.SkinModel.CLASSIC : model);
        if (shared) s.owner = null;
        try {
            Files.write(new File(skinsDir, id + ".png").toPath(), png);
        } catch (IOException e) {
            throw new IllegalArgumentException("Nie udalo sie zapisac pliku skorki na serwerze.");
        }
        skins.put(id, s);
        attachSkinVisual(s);
        Choice c = choice(owner);
        c.name = playerName;
        saveData();
        rebuildPack(true);
        return s;
    }

    public CatalogModel addCustomModel(UUID owner, String playerName, String name, String description, ModelSpec spec) {
        return addCustomModel(owner, playerName, name, description, spec, false);
    }

    /** Dodaje model wgrany przez gracza; {@code shared} = od razu dostepny dla wszystkich (bez limitu). */
    public CatalogModel addCustomModel(UUID owner, String playerName, String name, String description, ModelSpec spec, boolean shared) {
        String clean = sanitizeName(name);
        if (clean.length() < 3) throw new IllegalArgumentException("Nazwa musi miec od 3 do 24 znakow (litery, cyfry, spacja, _ - . !).");
        if (spec == null || spec.parts.isEmpty() || spec.textures.isEmpty()) throw new IllegalArgumentException("Model nie zawiera zadnych czesci.");
        if (!shared && countModels(owner) >= settings.maxModelsPerPlayer) {
            throw new IllegalArgumentException("Osiagnieto limit wlasnych modeli (" + settings.maxModelsPerPlayer + "). Usun jakis model, aby dodac nowy.");
        }
        String id = newId();
        File dir = new File(modelsDir, id);
        dir.mkdirs();
        try {
            for (int i = 0; i < spec.textures.size(); i++) {
                Files.write(new File(dir, "tex_" + i + ".png").toPath(), spec.textures.get(i).png);
            }
            Files.writeString(new File(dir, "model.json").toPath(), ModelSpec.toJson(spec), StandardCharsets.UTF_8);
        } catch (IOException e) {
            deleteRecursively(dir);
            throw new IllegalArgumentException("Nie udalo sie zapisac modelu na serwerze.");
        }
        CatalogModel m = new CatalogModel(id, clean, description == null ? "" : description.trim(), spec, false, owner);
        if (shared) m.owner = null;
        models.put(id, m);
        Choice c = choice(owner);
        c.name = playerName;
        saveData();
        rebuildPack(true);
        return m;
    }

    /** Usuwa skorke gracza. Zwraca true, jesli usunieto. */
    public boolean deleteCustomSkin(UUID requester, boolean admin, String id) {
        Skin s = skins.get(id);
        if (s == null || !s.isUploaded()) return false;
        if (!admin && !requester.equals(s.owner)) return false;
        skins.remove(id);
        try {
            Files.deleteIfExists(new File(skinsDir, id + ".png").toPath());
        } catch (IOException ignored) {
        }
        List<UUID> affected = new ArrayList<>();
        for (Map.Entry<UUID, Choice> e : choices.entrySet()) {
            if (id.equals(e.getValue().skinId)) {
                e.getValue().skinId = null;
                affected.add(e.getKey());
            }
        }
        saveData();
        rebuildPack(true);
        for (UUID u : affected) selectionInvalidated.accept(u);
        return true;
    }

    public boolean deleteCustomModel(UUID requester, boolean admin, String id) {
        CatalogModel m = models.get(id);
        if (m == null || !m.isUploaded()) return false;
        if (!admin && !requester.equals(m.owner)) return false;
        models.remove(id);
        deleteRecursively(new File(modelsDir, id));
        List<UUID> affected = new ArrayList<>();
        for (Map.Entry<UUID, Choice> e : choices.entrySet()) {
            if (id.equals(e.getValue().modelId)) {
                e.getValue().modelId = null;
                affected.add(e.getKey());
            }
        }
        saveData();
        rebuildPack(true);
        for (UUID u : affected) selectionInvalidated.accept(u);
        return true;
    }

    // ------------------------------------------------------------ udostepnianie (administrator)

    /**
     * Udostepnia wszystkim graczom model lub skorke wgrana przez gracza (shared = true)
     * albo przywraca ja jako prywatna autora (shared = false). Zwraca komunikat bledu albo null.
     */
    public String setShared(String id, boolean shared) {
        CatalogModel m = models.get(id);
        Skin s = m == null ? skins.get(id) : null;
        if (m == null && s == null) return "Nie ma modelu ani skorki o id " + id + ".";
        boolean uploaded = m != null ? m.isUploaded() : s.isUploaded();
        if (!uploaded) return "Modele wbudowane i serwerowe (z folderu import/) sa zawsze publiczne.";
        UUID author = m != null ? m.author : s.author;
        if (!shared && author == null) return "Nie znam autora tego elementu - nie mozna go uczynic prywatnym (mozesz go usunac).";
        UUID newOwner = shared ? null : author;
        if (m != null) m.owner = newOwner;
        else s.owner = newOwner;
        saveData();
        if (!shared) {
            // gracze (poza autorem), ktorzy uzywali tego elementu, wracaja do domyslnego wygladu
            for (Map.Entry<UUID, Choice> e : choices.entrySet()) {
                if (e.getKey().equals(author)) continue;
                if (id.equals(e.getValue().modelId) || id.equals(e.getValue().skinId)) selectionInvalidated.accept(e.getKey());
            }
        }
        return null;
    }

    /** Ustawia graczowi model lub skorke (komenda administratora). Cudze prywatne elementy sa niedozwolone. */
    public void forceSelect(UUID uuid, String playerName, String id) {
        CatalogModel m = models.get(id);
        if (m != null) {
            if (!m.isPublic() && !m.owner.equals(uuid)) throw new IllegalArgumentException("To prywatny model innego gracza - najpierw go udostepnij (/models share " + id + ").");
            if (!m.usableBy(uuid, Bukkit.getPlayer(uuid))) throw new IllegalArgumentException("Gracz nie ma uprawnienia " + m.permission + " wymaganego przez ten model.");
            Choice c = choice(uuid);
            c.name = playerName;
            c.modelId = id;
            saveData();
            return;
        }
        Skin s = skins.get(id);
        if (s != null) {
            if (!s.isPublic() && !s.owner.equals(uuid)) throw new IllegalArgumentException("To prywatna skorka innego gracza - najpierw ja udostepnij (/models share " + id + ").");
            if (!s.usableBy(uuid, Bukkit.getPlayer(uuid))) throw new IllegalArgumentException("Gracz nie ma uprawnienia " + s.permission + " wymaganego przez te skorke.");
            Choice c = choice(uuid);
            c.name = playerName;
            c.skinId = id;
            c.modelId = null;
            saveData();
            return;
        }
        throw new IllegalArgumentException("Nie ma modelu ani skorki o id " + id + ".");
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursively(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ------------------------------------------------------------ paczka zasobow

    /** Tworzy wizualizacje skorki (model z tekstury 64x64) dodawana do paczki zasobow. */
    private void attachSkinVisual(Skin s) {
        try {
            ModelSpec spec = PlayerSkinModel.build(s.png, s.model);
            s.visual = new CatalogModel("skin_" + s.id, s.name, s.description, spec, s.builtin, s.owner);
        } catch (Exception e) {
            s.visual = null;
            plugin.getLogger().warning("Nie udalo sie zbudowac wizualizacji skorki " + s.id + ": " + e);
        }
    }

    public void rebuildPack(boolean notify) {
        try {
            List<CatalogModel> visuals = new ArrayList<>(models.values());
            for (Skin s : skins.values()) if (s.visual != null) visuals.add(s.visual);
            ResourcePackBuilder.PackData data = ResourcePackBuilder.build(visuals);
            File tmp = new File(packDir, "pack.zip.tmp");
            Files.write(tmp.toPath(), data.zip());
            Files.move(tmp.toPath(), packFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            boolean changed = packData == null || !packData.sha1().equals(data.sha1());
            packData = data;
            if (notify && changed) packChanged.run();
        } catch (Exception e) {
            plugin.getLogger().severe("Nie udalo sie zbudowac paczki zasobow: " + e);
        }
    }

    public ResourcePackBuilder.PackData packData() {
        return packData;
    }

    public byte[] packBytes() {
        try {
            return Files.readAllBytes(packFile.toPath());
        } catch (IOException e) {
            return packData == null ? new byte[0] : packData.zip();
        }
    }
}
