package pl.mcmodels.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import pl.mcmodels.McModelsPlugin;
import pl.mcmodels.catalog.CatalogManager;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.Skin;
import pl.mcmodels.menu.GuiTitle.Overlay;
import pl.mcmodels.menu.GuiTitle.Seg;
import pl.mcmodels.pack.ResourcePackBuilder;
import pl.mcmodels.util.Msg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static pl.mcmodels.menu.GuiTitle.segs;

/**
 * Menu /models: wybor skorek i modeli 3D, wgrywanie wlasnych, paczka zasobow.
 *
 * <p>Gracz z wczytana paczka zasobow widzi wlasne GUI (tlo, przyciski i teksty z paczki, patrz {@link GuiTitle});
 * bez paczki - klasyczne menu ze skrzyni i szyb. Wlasne GUI ma stan w tytule okna, wiec kazda zmiana
 * (zaznaczenie, strona, potwierdzenie usuwania) otwiera okno ponownie z nowym tytulem.</p>
 */
public final class MenuManager implements Listener {
    public enum MenuType {MAIN, SKINS, MODELS}

    private static final int PAGE_SIZE = 36;
    // kolory wlasnego GUI
    private static final int C_WHITE = 0xFFFFFF;
    private static final int C_TEXT = 0xE4E8FF;
    private static final int C_GRAY = 0x9AA3C7;
    private static final int C_DARK = 0x5D6488;
    private static final int C_SHADOW = 0x0B0C12;
    private static final int C_PURPLE = 0x7C5CFF;
    private static final int C_CYAN = 0x2AD4FF;
    private static final int C_SKINS = 0x8FF0FF;
    private static final int C_MODELS = 0xFFD27A;

    private final McModelsPlugin plugin;
    private final CatalogManager catalog;
    private final Map<UUID, MenuSession> open = new HashMap<>();

    public MenuManager(McModelsPlugin plugin, CatalogManager catalog) {
        this.plugin = plugin;
        this.catalog = catalog;
    }

    @FunctionalInterface
    private interface ClickAction {
        void click(Player player, ClickType click, MenuSession session);
    }

    public static final class MenuSession implements InventoryHolder {
        final UUID viewer;
        final MenuType type;
        int page;
        /** Wlasne GUI z paczki zasobow (true) albo klasyczne menu (false). */
        final boolean custom;
        Inventory inventory;
        Component shownTitle;
        Component title;
        final ItemStack[] items = new ItemStack[54];
        final Map<Integer, ClickAction> actions = new HashMap<>();
        GuiTitle gui;
        String confirmKey;
        long confirmUntil;

        MenuSession(UUID viewer, MenuType type, int page, boolean custom) {
            this.viewer = viewer;
            this.type = type;
            this.page = page;
            this.custom = custom;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private Component vanillaTitle(MenuType type) {
        return switch (type) {
            case MAIN -> Msg.mm("<dark_gray>» <gradient:#7c5cff:#2ad4ff><bold>McModels</bold></gradient> <gray>- Wygląd postaci</gray>");
            case SKINS -> Msg.mm("<dark_gray>» <gradient:#7c5cff:#2ad4ff><bold>McModels</bold></gradient> <gray>- Skórki 2D</gray>");
            case MODELS -> Msg.mm("<dark_gray>» <gradient:#7c5cff:#2ad4ff><bold>McModels</bold></gradient> <gray>- Modele 3D</gray>");
        };
    }

    public void openMain(Player player) {
        open(player, MenuType.MAIN, 0);
    }

    private void open(Player player, MenuType type, int page) {
        boolean custom = plugin.settings().customGui && player.hasResourcePack();
        MenuSession session = new MenuSession(player.getUniqueId(), type, page, custom);
        open.put(player.getUniqueId(), session);
        show(player, session);
    }

    /** Renderuje menu i pokazuje je graczowi; nowe okno tylko gdy zmienil sie tytul (stan wlasnego GUI). */
    private void show(Player player, MenuSession s) {
        render(s);
        if (s.inventory == null || !s.title.equals(s.shownTitle)) {
            Inventory inv = Bukkit.createInventory(s, 54, s.title);
            inv.setContents(s.items);
            s.inventory = inv;
            s.shownTitle = s.title;
            open.put(player.getUniqueId(), s);
            player.openInventory(inv);
        } else {
            s.inventory.setContents(s.items);
            player.updateInventory();
        }
    }

    public boolean isOpen(Player player) {
        MenuSession s = open.get(player.getUniqueId());
        return s != null && s.inventory != null && player.getOpenInventory().getTopInventory() == s.inventory;
    }

    public void refreshMenus() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    public void refresh(Player player) {
        if (!isOpen(player)) return;
        show(player, open.get(player.getUniqueId()));
    }

    // ------------------------------------------------------------ renderowanie

    private void render(MenuSession s) {
        s.actions.clear();
        java.util.Arrays.fill(s.items, null);
        s.gui = s.custom ? new GuiTitle() : null;
        Player p = Bukkit.getPlayer(s.viewer);
        if (p != null) {
            switch (s.type) {
                case MAIN -> {
                    if (s.custom) renderMainGui(s, p);
                    else renderMain(s, p);
                }
                case SKINS -> renderSkins(s, p);
                case MODELS -> renderModels(s, p);
            }
        }
        s.title = s.custom ? s.gui.build() : vanillaTitle(s.type);
    }

    /** Wstawia przedmiot do slotu; we wlasnym GUI dostaje on styl dymka podpowiedzi z paczki. */
    private void set(MenuSession s, int slot, ItemStack st) {
        if (st != null && s.custom) st.editMeta(m -> m.setTooltipStyle(new NamespacedKey(plugin, ResourcePackBuilder.TOOLTIP_STYLE)));
        s.items[slot] = st;
    }

    private void button(MenuSession s, int slot, ItemStack st, ClickAction action) {
        set(s, slot, st);
        if (action != null) s.actions.put(slot, action);
    }

    /** Ponowne narysowanie po kliknieciu (we wlasnym GUI moze otworzyc okno z nowym tytulem). */
    private void redraw(Player p, MenuSession s) {
        if (open.get(p.getUniqueId()) != s) return;
        show(p, s);
    }

    private void fillBorder(MenuSession s) {
        ItemStack pane = pane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < 9; i++) {
            set(s, i, pane.clone());
            set(s, 45 + i, pane.clone());
        }
    }

    private void fillInterior(MenuSession s, Material mat) {
        ItemStack pane = pane(mat);
        for (int i = 9; i < 45; i++) set(s, i, pane.clone());
    }

    private ItemStack pane(Material mat) {
        ItemStack st = new ItemStack(mat);
        st.editMeta(m -> m.displayName(Component.text(" ")));
        return st;
    }

    private ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack st = new ItemStack(mat);
        st.editMeta(m -> {
            m.displayName(Msg.mm(name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> l = new ArrayList<>();
                for (String line : lore) l.add(Msg.mm(line));
                m.lore(l);
            }
            m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        });
        return st;
    }

    /** Niewidzialny przedmiot z podpowiedzia - przycisk namalowany na tle wlasnego GUI. */
    private ItemStack blank(String name, List<String> lore) {
        ItemStack st = item(Material.PAPER, name, lore);
        st.editMeta(m -> m.setItemModel(new NamespacedKey(plugin, ResourcePackBuilder.GUI_BLANK_MODEL)));
        return st;
    }

    private void sound(Player p, Sound s, float vol, float pitch) {
        p.playSound(p.getLocation(), s, vol, pitch);
    }

    private void click(Player p) {
        sound(p, Sound.UI_BUTTON_CLICK, 0.5f, 1.3f);
    }

    // ------------------------------------------------------------ wspolne opisy i akcje menu glownego

    private record MainState(Skin activeSkin, CatalogModel activeModel, boolean pack) {}

    private MainState state(MenuSession s, Player p) {
        return new MainState(catalog.selectedSkin(s.viewer), catalog.selectedModel(s.viewer), p.hasResourcePack());
    }

    private List<String> skinLore(MainState st) {
        Skin activeSkin = st.activeSkin();
        CatalogModel activeModel = st.activeModel();
        List<String> l = new ArrayList<>();
        l.add("<gray>Gotowe skórki postaci (64x64).</gray>");
        l.add("<gray>Wymagają paczki zasobów, tak jak modele 3D.</gray>");
        l.add("");
        l.add("<gray>Aktualnie: <white>" + (activeSkin != null && activeModel == null ? Msg.safe(activeSkin.name) : (activeSkin != null ? Msg.safe(activeSkin.name) + " <dark_gray>(zasłonięta przez model 3D)</dark_gray>" : "domyślna skórka")) + "</white></gray>");
        l.add("");
        l.add("<yellow>Kliknij, aby przeglądać skórki »</yellow>");
        return l;
    }

    private List<String> modelLore(MainState st) {
        List<String> l = new ArrayList<>();
        l.add("<gray>Stwórz własną postać z modelu 3D!</gray>");
        l.add("<gray>Modele 3D wymagają paczki zasobów.</gray>");
        l.add("");
        l.add("<gray>Aktualnie: <white>" + (st.activeModel() != null ? Msg.safe(st.activeModel().name) : "brak") + "</white></gray>");
        l.add("");
        l.add("<yellow>Kliknij, aby przeglądać modele 3D »</yellow>");
        return l;
    }

    private List<String> packLore(boolean pack) {
        List<String> l = new ArrayList<>();
        if (pack) {
            l.add("<green>✔ Paczka zasobów jest wczytana.</green>");
            l.add("<gray>Widzisz modele 3D i skórki innych graczy.</gray>");
        } else {
            l.add("<red>✖ Paczka zasobów nie jest wczytana.</red>");
            l.add("<gray>Bez niej zobaczysz tylko oryginalne skórki graczy.</gray>");
            l.add("<gray>Skórki i modele 3D wymagają paczki.</gray>");
        }
        l.add("");
        l.add("<yellow>Kliknij, aby " + (pack ? "pobrać ponownie" : "pobrać paczkę") + " »</yellow>");
        return l;
    }

    private List<String> uploadLore(UUID viewer) {
        List<String> l = new ArrayList<>();
        l.add("<gray>Wgraj własną skórkę 64x64 lub model 3D</gray>");
        l.add("<gray>z Blockbench (.bbmodel) przez przeglądarkę.</gray>");
        l.add("");
        l.add("<gray>Twoje skórki: <white>" + catalog.countSkins(viewer) + "/" + plugin.settings().maxSkinsPerPlayer + "</white></gray>");
        l.add("<gray>Twoje modele 3D: <white>" + catalog.countModels(viewer) + "/" + plugin.settings().maxModelsPerPlayer + "</white></gray>");
        l.add("");
        l.add("<yellow>Kliknij, aby otworzyć panel wgrywania »</yellow>");
        return l;
    }

    private List<String> removeLore(MainState st) {
        List<String> l = new ArrayList<>();
        if (st.activeModel() != null) {
            l.add("<gray>Zdejmij model 3D: <white>" + Msg.safe(st.activeModel().name) + "</white></gray>");
            l.add(st.activeSkin() != null
                    ? "<gray>Zamiast niego pojawi się skórka: <white>" + Msg.safe(st.activeSkin().name) + "</white>.</gray>"
                    : "<gray>Zamiast niego wróci domyślny wygląd postaci.</gray>");
            l.add("");
            l.add("<yellow>Kliknij, aby zdjąć model »</yellow>");
        } else {
            l.add("<gray>Nie masz teraz założonego modelu 3D.</gray>");
        }
        return l;
    }

    private List<String> resetLore() {
        return List.of("<gray>Skórka i model 3D zostaną usunięte.</gray>",
                "<gray>Postać wróci do swojego oryginalnego wyglądu.</gray>", "",
                "<yellow>Kliknij, aby przywrócić »</yellow>");
    }

    private List<String> infoLore() {
        return List.of("<gray>• Wybierz skórkę 2D lub model 3D.</gray>",
                "<gray>• Naciśnij <white>F5</white>, aby zobaczyć swój wygląd z tyłu.</gray>",
                "<gray>• Skórki i modele wymagają <white>paczki zasobów</white>.</gray>",
                "<gray>• Inni gracze widzą Twój wygląd, gdy mają paczkę.</gray>",
                "<gray>• W pierwszej osobie dłoń ma Twoją oryginalną skórkę.</gray>",
                "<gray>• Swoje pliki wgrasz przez panel w przeglądarce.</gray>",
                "<gray>• Aby usunąć własną rzecz: <white>Shift + prawy klik</white>.</gray>");
    }

    private void openSkins(Player pl, ClickType c, MenuSession ses) {
        click(pl);
        open(pl, MenuType.SKINS, 0);
    }
    private void openModels(Player pl, ClickType c, MenuSession ses) {
        click(pl);
        open(pl, MenuType.MODELS, 0);
    }
    private void packAction(Player pl, ClickType c, MenuSession ses) {
        click(pl);
        plugin.sendResourcePack(pl, true, true);
    }
    private void uploadAction(Player pl, ClickType c, MenuSession ses) {
        click(pl);
        plugin.sendUploadLink(pl);
    }
    private void removeAction(Player pl, ClickType c, MenuSession ses) {
        if (catalog.selectedModel(pl.getUniqueId()) == null) {
            sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
            return;
        }
        catalog.clearModel(pl.getUniqueId(), pl.getName());
        plugin.applyAppearance(pl);
        sound(pl, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.1f);
        plugin.notifyPlayer(pl, "<yellow>Model 3D został zdjęty.</yellow>");
        redraw(pl, ses);
    }
    private void resetAction(Player pl, ClickType c, MenuSession ses) {
        CatalogManager.Choice ch = catalog.choice(pl.getUniqueId());
        if (ch.skinId == null && ch.modelId == null) {
            sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
            plugin.notifyPlayer(pl, "<gray>Masz już domyślny wygląd.</gray>");
            return;
        }
        catalog.clearAll(pl.getUniqueId(), pl.getName());
        plugin.applyAppearance(pl);
        sound(pl, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
        plugin.notifyPlayer(pl, "<green>Przywrócono domyślny wygląd postaci.</green>");
        redraw(pl, ses);
    }

    private ItemStack profileHead(Player p, MainState st, boolean withHelp) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, m -> {
            m.setOwningPlayer(p);
            m.displayName(Msg.mm("<gradient:#7c5cff:#2ad4ff><bold>" + Msg.safe(p.getName()) + "</bold></gradient>"));
            List<Component> lore = new ArrayList<>();
            lore.add(Msg.mm("<gray>Skórka: <white>" + (st.activeSkin() != null ? Msg.safe(st.activeSkin().name) : "domyślna") + "</white>"));
            lore.add(Msg.mm("<gray>Model 3D: <white>" + (st.activeModel() != null ? Msg.safe(st.activeModel().name) : "brak") + "</white>"));
            lore.add(Msg.mm("<gray>Paczka zasobów: " + (st.pack() ? "<green>wczytana ✔</green>" : "<red>brak ✖</red>")));
            if (withHelp) {
                lore.add(Component.empty());
                for (String line : infoLore()) lore.add(Msg.mm(line));
            }
            m.lore(lore);
        });
        return head;
    }

    /** Podglad w menu glownym: wybrany element (albo pierwszy) i nastepny z listy. */
    private static <T> List<T> previews(List<T> all, T selected, int count) {
        List<T> out = new ArrayList<>();
        if (all.isEmpty()) return out;
        int start = selected != null ? Math.max(0, all.indexOf(selected)) : 0;
        for (int i = 0; i < Math.min(count, all.size()); i++) out.add(all.get((start + i) % all.size()));
        return out;
    }

    // ------------------------------------------------------------ menu glowne: klasyczne

    private void renderMain(MenuSession s, Player p) {
        MainState st = state(s, p);
        fillBorder(s);
        fillInterior(s, Material.GRAY_STAINED_GLASS_PANE);
        ItemStack accent = pane(Material.PURPLE_STAINED_GLASS_PANE);
        int[] accents = {10, 12, 14, 16, 19, 21, 23, 25, 28, 30, 32, 34, 37, 39, 41, 43};
        for (int a : accents) set(s, a, accent.clone());

        set(s, 4, profileHead(p, st, false));

        Skin previewSkin = st.activeSkin();
        if (previewSkin == null) {
            List<Skin> all = catalog.skinsFor(s.viewer);
            if (!all.isEmpty()) previewSkin = all.get(0);
        }
        ItemStack skinBtn = previewSkin != null && previewSkin.visual != null
                ? modelIcon(p, previewSkin.visual, "<aqua><bold>Skórki 2D</bold></aqua>", skinLore(st))
                : item(Material.LEATHER_CHESTPLATE, "<aqua><bold>Skórki 2D</bold></aqua>", skinLore(st));
        button(s, 11, skinBtn, this::openSkins);

        CatalogModel previewModel = st.activeModel() != null ? st.activeModel() : firstBuiltin(s.viewer);
        ItemStack modelBtn = previewModel != null
                ? modelIcon(p, previewModel, "<gold><bold>Modele 3D</bold></gold>", modelLore(st))
                : item(Material.ARMOR_STAND, "<gold><bold>Modele 3D</bold></gold>", modelLore(st));
        button(s, 15, modelBtn, this::openModels);

        button(s, 20, item(Material.BOOK, "<#2ad4ff><bold>Paczka zasobów</bold></#2ad4ff>", packLore(st.pack())), this::packAction);
        button(s, 24, item(Material.WRITABLE_BOOK, "<#9b7cff><bold>Wgraj własny model</bold></#9b7cff>", uploadLore(s.viewer)), this::uploadAction);
        button(s, 29, item(Material.BARRIER, "<red><bold>Zdejmij model 3D</bold></red>", removeLore(st)), this::removeAction);
        button(s, 33, item(Material.MILK_BUCKET, "<#ffd166><bold>Przywróć domyślny wygląd</bold></#ffd166>", resetLore()), this::resetAction);
        button(s, 40, item(Material.COMPASS, "<#7ce7ff><bold>Informacje</bold></#7ce7ff>", infoLore()), (pl, c, ses) -> click(pl));
    }

    private CatalogModel firstBuiltin(UUID viewer) {
        for (CatalogModel m : catalog.modelsFor(viewer)) if (m.builtin) return m;
        List<CatalogModel> all = catalog.modelsFor(viewer);
        return all.isEmpty() ? null : all.get(0);
    }

    // ------------------------------------------------------------ menu glowne: wlasne GUI

    private void renderMainGui(MenuSession s, Player p) {
        MainState st = state(s, p);
        GuiTitle g = s.gui;
        g.glyph(GuiTitle.BG_MAIN, 0);

        // karta "Skorki 2D" (kolumny 0-3, rzedy 0-2) i "Modele 3D" (kolumny 5-8)
        List<String> sl = skinLore(st), ml = modelLore(st);
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 4; c++) {
                button(s, r * 9 + c, blank("<#8ff0ff><bold>Skórki 2D</bold></#8ff0ff>", sl), this::openSkins);
                button(s, r * 9 + 5 + c, blank("<#ffd27a><bold>Modele 3D</bold></#ffd27a>", ml), this::openModels);
            }
        }
        List<Skin> skins = catalog.skinsFor(s.viewer);
        List<Skin> skinPrev = previews(skins, st.activeSkin(), 2);
        for (int i = 0; i < skinPrev.size(); i++) {
            Skin sk = skinPrev.get(i);
            if (sk.visual != null) button(s, 10 + i, modelIcon(p, sk.visual, "<#8ff0ff><bold>Skórki 2D</bold></#8ff0ff>", sl), this::openSkins);
        }
        List<CatalogModel> models = catalog.modelsFor(s.viewer);
        CatalogModel firstModel = st.activeModel() != null ? st.activeModel() : firstBuiltin(s.viewer);
        List<CatalogModel> modelPrev = previews(models, firstModel, 2);
        for (int i = 0; i < modelPrev.size(); i++) {
            button(s, 15 + i, modelIcon(p, modelPrev.get(i), "<#ffd27a><bold>Modele 3D</bold></#ffd27a>", ml), this::openModels);
        }

        // profil i pasek stanu
        set(s, 13, profileHead(p, st, true));
        for (int i = 27; i < 36; i++) {
            set(s, i, blank("<gradient:#7c5cff:#2ad4ff><bold>Twój wygląd</bold></gradient>", statusLore(st)));
        }

        // szerokie przyciski 2x2: rzad 4 i 5, kolumny 0-3 i 5-8 (ikona + podpis)
        String[] names = {"<#a58bff><bold>Paczka zasobów</bold></#a58bff>", "<#5fd3ff><bold>Wgraj własny model</bold></#5fd3ff>",
                "<#ff7d8e><bold>Zdejmij model 3D</bold></#ff7d8e>", "<#ffc766><bold>Przywróć domyślny wygląd</bold></#ffc766>"};
        List<List<String>> lores = List.of(packLore(st.pack()), uploadLore(s.viewer), removeLore(st), resetLore());
        ClickAction[] acts = {this::packAction, this::uploadAction, this::removeAction, this::resetAction};
        int[] firstSlot = {36, 41, 45, 50};
        for (int i = 0; i < 4; i++) {
            for (int k = 0; k < 4; k++) button(s, firstSlot[i] + k, blank(names[i], lores.get(i)), acts[i]);
        }
        boolean noModel = st.activeModel() == null;
        if (noModel) g.slotOverlay(Overlay.DISABLED, 45);

        // teksty
        List<Seg> head = new ArrayList<>(GuiTitle.gradient("McModels", C_PURPLE, C_CYAN, true));
        head.add(new Seg("  ·  Wygląd postaci", C_GRAY, false));
        g.shadowText(head, 8, 6, C_SHADOW);
        g.centered(List.of(new Seg("Skórki 2D", C_SKINS, true)), 43, 21, C_SHADOW);
        g.centered(List.of(new Seg("Modele 3D", C_MODELS, true)), 133, 21, C_SHADOW);
        String skinName = st.activeSkin() != null ? st.activeSkin().name : "Domyślna";
        String modelName = st.activeModel() != null ? st.activeModel().name : "Brak";
        g.centered(segs(GuiTitle.fit(skinName, 66, false), st.activeSkin() != null ? C_WHITE : C_GRAY), 43, 58, C_SHADOW);
        g.centered(segs(GuiTitle.fit(modelName, 66, false), st.activeModel() != null ? C_WHITE : C_GRAY), 133, 58, C_SHADOW);
        g.centered(segs("F5", C_CYAN, ": zobacz swój wygląd z tyłu", C_GRAY), 88, 76, C_SHADOW);
        String[] labels = {"Paczka", "Wgraj", "Zdejmij", "Przywróć"};
        int[] lx = {28, 118, 28, 118};
        int[] ly = {94, 94, 112, 112};
        for (int i = 0; i < 4; i++) {
            boolean off = i == 2 && noModel;
            if (off) g.text(segs(labels[i], C_DARK), lx[i], ly[i]);
            else g.shadowText(segs(labels[i], C_WHITE), lx[i], ly[i], C_SHADOW);
        }
    }

    private List<String> statusLore(MainState st) {
        List<String> l = new ArrayList<>();
        l.add("<gray>Skórka: <white>" + (st.activeSkin() != null ? Msg.safe(st.activeSkin().name) : "domyślna") + "</white>");
        l.add("<gray>Model 3D: <white>" + (st.activeModel() != null ? Msg.safe(st.activeModel().name) : "brak") + "</white>");
        l.add("");
        l.addAll(infoLore());
        return l;
    }

    private static String plural(int n, String one, String few, String many) {
        int m10 = n % 10, m100 = n % 100;
        String w = n == 1 ? one : (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) ? few : many;
        return n + " " + w;
    }

    private ItemStack modelIcon(Player viewer, CatalogModel m, String name, List<String> lore) {
        ItemStack st = plugin.displays().createIconItem(m.id, m.fallbackIcon(), viewer.hasResourcePack());
        st.editMeta(meta -> {
            meta.displayName(Msg.mm(name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> l = new ArrayList<>();
                for (String line : lore) l.add(Msg.mm(line));
                meta.lore(l);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        });
        return st;
    }

    // ------------------------------------------------------------ listy

    /** Wspolna oprawa listy: naglowek, nawigacja, przycisk wgrywania; we wlasnym GUI tez tekst i nakladki. */
    private void renderListChrome(MenuSession s, int maxPage, String headName, String headDesc, Material headIcon,
                                  String guiName, int guiColor, String countText, int activeSlot, int confirmSlot,
                                  boolean anyDeletable, String uploadName, List<String> uploadLore) {
        int page = s.page;
        if (!s.custom) {
            fillBorder(s);
            for (int i = 9; i < 45; i++) if (s.items[i] == null) set(s, i, pane(Material.GRAY_STAINED_GLASS_PANE));
            set(s, 4, item(headIcon, headName, List.of(headDesc)));
        }
        ItemStack back = s.custom ? blank("<#ff7d8e><bold>« Wróć do menu</bold></#ff7d8e>", List.of("<gray>Powrót do głównego menu.</gray>"))
                : item(Material.ARROW, "<yellow><bold>« Wróć do menu</bold></yellow>", List.of("<gray>Powrót do głównego menu."));
        button(s, 45, back, (pl, c, ses) -> {
            click(pl);
            open(pl, MenuType.MAIN, 0);
        });
        if (page > 0) {
            String n = "<yellow><bold>« Poprzednia strona</bold></yellow>";
            List<String> l = List.of("<gray>Strona " + page + " z " + (maxPage + 1));
            button(s, 48, s.custom ? blank(n, l) : item(Material.SPECTRAL_ARROW, n, l), (pl, c, ses) -> {
                click(pl);
                ses.page = page - 1;
                ses.confirmKey = null;
                redraw(pl, ses);
            });
        }
        String pn = "<white><bold>Strona " + (page + 1) + " / " + (maxPage + 1) + "</bold></white>";
        List<String> pl0 = List.of("<gray>Strony zmienisz strzałkami.</gray>");
        set(s, 49, s.custom ? blank(pn, pl0) : item(Material.PAPER, pn, pl0));
        if (page < maxPage) {
            String n = "<yellow><bold>Następna strona »</bold></yellow>";
            List<String> l = List.of("<gray>Strona " + (page + 2) + " z " + (maxPage + 1));
            button(s, 50, s.custom ? blank(n, l) : item(Material.SPECTRAL_ARROW, n, l), (pl, c, ses) -> {
                click(pl);
                ses.page = page + 1;
                ses.confirmKey = null;
                redraw(pl, ses);
            });
        }
        button(s, 53, s.custom ? blank(uploadName, uploadLore) : item(Material.WRITABLE_BOOK, uploadName, uploadLore), this::uploadAction);

        if (!s.custom) return;
        GuiTitle g = s.gui;
        g.glyph(GuiTitle.BG_LIST, 0);
        if (activeSlot >= 0) g.slotOverlay(Overlay.SELECTED, activeSlot);
        if (confirmSlot >= 0) g.slotOverlay(Overlay.DELETE, confirmSlot);
        if (page <= 0) g.slotOverlay(Overlay.DISABLED, 48);
        if (page >= maxPage) g.slotOverlay(Overlay.DISABLED, 50);
        g.shadowText(GuiTitle.gradient(guiName, guiColor, C_WHITE, true), 8, 6, C_SHADOW);
        g.rightAligned(segs(countText, C_GRAY), 168, 6, null);
        String hint = anyDeletable ? "LPM: wybierz · Shift+PPM: usuń" : "Kliknij, aby wybrać";
        g.centered(segs(GuiTitle.fit(hint, 156, false), C_GRAY), 88, 94, null);
        g.centered(segs((page + 1) + "/" + (maxPage + 1), C_WHITE), 88, 112, C_SHADOW);
    }

    private boolean confirming(MenuSession s, String key) {
        return key.equals(s.confirmKey) && System.currentTimeMillis() < s.confirmUntil;
    }

    private boolean shiftRight(ClickType c) {
        return c.isShiftClick() && c.isRightClick();
    }

    private void renderSkins(MenuSession s, Player p) {
        List<Skin> all = catalog.skinsFor(s.viewer);
        int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        if (s.page > maxPage) s.page = maxPage;
        if (s.page < 0) s.page = 0;
        CatalogManager.Choice ch = catalog.choice(s.viewer);
        boolean modelActive = ch.modelId != null;
        boolean pack = p.hasResourcePack();
        int base = s.custom ? 0 : 9;
        int activeSlot = -1, confirmSlot = -1;
        boolean anyDeletable = false;
        int start = s.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx >= all.size()) break;
            Skin sk = all.get(idx);
            int slot = base + i;
            String key = "skin:" + sk.id;
            boolean active = !modelActive && sk.id.equals(ch.skinId);
            boolean canDelete = sk.isUploaded() && (s.viewer.equals(sk.owner) || p.hasPermission("mcmodels.admin"));
            anyDeletable |= canDelete;
            if (active) activeSlot = slot;
            if (confirming(s, key)) {
                confirmSlot = slot;
                button(s, slot, item(Material.BARRIER, "<red><bold>Kliknij ponownie, aby usunąć</bold></red>",
                        List.of("<gray>Skórka: <white>" + Msg.safe(sk.name) + "</white>", "<red>Tej operacji nie można cofnąć.</red>")), (pl, c, ses) -> {
                    boolean ok = catalog.deleteCustomSkin(pl.getUniqueId(), pl.hasPermission("mcmodels.admin"), sk.id);
                    ses.confirmKey = null;
                    if (ok) {
                        sound(pl, Sound.ENTITY_ITEM_BREAK, 0.7f, 1.0f);
                        plugin.notifyPlayer(pl, "<green>Usunięto skórkę:</green> <white>" + Msg.safe(sk.name) + "</white>");
                    } else {
                        sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    }
                    redraw(pl, ses);
                });
                continue;
            }
            List<String> lore = new ArrayList<>();
            if (!sk.description.isEmpty()) {
                for (String line : sk.description.split("\n")) lore.add("<gray>" + Msg.safe(line) + "</gray>");
                lore.add("");
            }
            lore.add("<gray>Typ: <white>Skórka 2D (64x64)</white> • <white>" + (sk.model == org.bukkit.profile.PlayerTextures.SkinModel.SLIM ? "slim" : "klasyczna") + "</white></gray>");
            String src = sourceLore(s.viewer, sk.builtin, sk.importFile, sk.owner, sk.author, true);
            if (src != null) lore.add(src);
            if (!pack) lore.add("<yellow>Wymaga paczki zasobów - kliknij, aby ją pobrać.</yellow>");
            lore.add("");
            if (active) {
                lore.add("<green>✔ Aktualnie wybrana</green>");
            } else if (sk.id.equals(ch.skinId) && modelActive) {
                lore.add("<yellow>Skórka zapasowa (zasłonięta przez model 3D)</yellow>");
                lore.add("<yellow>Kliknij, aby użyć samej skórki »</yellow>");
            } else {
                lore.add("<yellow>Kliknij, aby wybrać »</yellow>");
            }
            if (canDelete) lore.add("<red>Shift + prawy klik: usuń</red>");
            String name = (active ? "<green><bold>" : "<aqua><bold>") + Msg.safe(sk.name) + (active ? "</bold></green>" : "</bold></aqua>");
            button(s, slot, sk.visual != null ? modelIcon(p, sk.visual, name, lore) : item(Material.LEATHER_CHESTPLATE, name, lore), (pl, c, ses) -> {
                if (canDelete && shiftRight(c)) {
                    ses.confirmKey = key;
                    ses.confirmUntil = System.currentTimeMillis() + 5000;
                    sound(pl, Sound.UI_BUTTON_CLICK, 0.5f, 0.7f);
                    redraw(pl, ses);
                    return;
                }
                try {
                    catalog.selectSkin(pl.getUniqueId(), pl.getName(), sk.id);
                    plugin.applyAppearance(pl);
                    sound(pl, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
                    ses.confirmKey = null;
                    if (pl.hasResourcePack()) {
                        plugin.notifyPlayer(pl, "<green>Wybrano skórkę:</green> <white>" + Msg.safe(sk.name) + "</white> <gray>- naciśnij F5, aby zobaczyć ją z tyłu.</gray>");
                    } else {
                        plugin.notifyPlayer(pl, "<green>Wybrano skórkę:</green> <white>" + Msg.safe(sk.name) + "</white>");
                        plugin.notifyPlayer(pl, "<yellow>Zaakceptuj paczkę zasobów, aby zobaczyć swoją skórkę.</yellow>");
                        plugin.sendResourcePack(pl, true, false);
                    }
                    redraw(pl, ses);
                } catch (IllegalArgumentException e) {
                    sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    plugin.notifyPlayer(pl, "<red>" + Msg.safe(e.getMessage()) + "</red>");
                }
            });
        }
        renderListChrome(s, maxPage, "<aqua><bold>Skórki 2D</bold></aqua>", "<gray>Wybierz skórkę dla swojej postaci.</gray>",
                Material.LEATHER_CHESTPLATE, "Skórki 2D", C_SKINS, plural(all.size(), "skórka", "skórki", "skórek"),
                activeSlot, confirmSlot, anyDeletable, "<#9b7cff><bold>Wgraj własną skórkę</bold></#9b7cff>",
                List.of("<gray>Wgraj własną skórkę 64x64 (PNG)</gray>", "<gray>przez panel w przeglądarce.</gray>", "", "<yellow>Kliknij, aby otworzyć panel »</yellow>"));
    }

    private void renderModels(MenuSession s, Player p) {
        List<CatalogModel> all = catalog.modelsFor(s.viewer);
        int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        if (s.page > maxPage) s.page = maxPage;
        if (s.page < 0) s.page = 0;
        CatalogManager.Choice ch = catalog.choice(s.viewer);
        boolean pack = p.hasResourcePack();
        int base = s.custom ? 0 : 9;
        int activeSlot = -1, confirmSlot = -1;
        boolean anyDeletable = false;
        int start = s.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx >= all.size()) break;
            CatalogModel m = all.get(idx);
            int slot = base + i;
            String key = "model:" + m.id;
            boolean active = m.id.equals(ch.modelId);
            boolean canDelete = m.isUploaded() && (s.viewer.equals(m.owner) || p.hasPermission("mcmodels.admin"));
            anyDeletable |= canDelete;
            if (active) activeSlot = slot;
            if (confirming(s, key)) {
                confirmSlot = slot;
                button(s, slot, item(Material.BARRIER, "<red><bold>Kliknij ponownie, aby usunąć</bold></red>",
                        List.of("<gray>Model: <white>" + Msg.safe(m.name) + "</white>", "<red>Tej operacji nie można cofnąć.</red>")), (pl, c, ses) -> {
                    boolean ok = catalog.deleteCustomModel(pl.getUniqueId(), pl.hasPermission("mcmodels.admin"), m.id);
                    ses.confirmKey = null;
                    if (ok) {
                        sound(pl, Sound.ENTITY_ITEM_BREAK, 0.7f, 1.0f);
                        plugin.notifyPlayer(pl, "<green>Usunięto model 3D:</green> <white>" + Msg.safe(m.name) + "</white>");
                    } else {
                        sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    }
                    redraw(pl, ses);
                });
                continue;
            }
            List<String> lore = new ArrayList<>();
            if (!m.description.isEmpty()) {
                for (String line : m.description.split("\n")) lore.add("<gray>" + Msg.safe(line) + "</gray>");
                lore.add("");
            }
            int cubes = 0;
            for (var part : m.spec.parts) cubes += part.cubes.size();
            lore.add("<gray>Model 3D • części: <white>" + m.spec.parts.size() + "</white> • kostki: <white>" + cubes + "</white></gray>");
            String src = sourceLore(s.viewer, m.builtin, m.importFile, m.owner, m.author, false);
            if (src != null) lore.add(src);
            if (m.credit != null) lore.add("<gray>Autor modelu: <white>" + Msg.safe(m.credit) + "</white></gray>");
            if (!pack) lore.add("<yellow>Wymaga paczki zasobów - kliknij, aby ją pobrać.</yellow>");
            lore.add("");
            if (active) {
                lore.add("<green>✔ Aktualnie wybrany</green>");
                lore.add("<gray>Naciśnij <white>F5</white>, aby zobaczyć go z tyłu.</gray>");
            } else {
                lore.add("<yellow>Kliknij, aby wybrać »</yellow>");
            }
            if (canDelete) lore.add("<red>Shift + prawy klik: usuń</red>");
            String name = (active ? "<green><bold>" : "<gold><bold>") + Msg.safe(m.name) + (active ? "</bold></green>" : "</bold></gold>");
            button(s, slot, modelIcon(p, m, name, lore), (pl, c, ses) -> {
                if (canDelete && shiftRight(c)) {
                    ses.confirmKey = key;
                    ses.confirmUntil = System.currentTimeMillis() + 5000;
                    sound(pl, Sound.UI_BUTTON_CLICK, 0.5f, 0.7f);
                    redraw(pl, ses);
                    return;
                }
                try {
                    catalog.selectModel(pl.getUniqueId(), pl.getName(), m.id);
                    plugin.applyAppearance(pl);
                    sound(pl, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f);
                    ses.confirmKey = null;
                    if (pl.hasResourcePack()) {
                        plugin.notifyPlayer(pl, "<green>Wybrano model 3D:</green> <white>" + Msg.safe(m.name) + "</white> <gray>- naciśnij F5, aby zobaczyć go z tyłu.</gray>");
                    } else {
                        plugin.notifyPlayer(pl, "<green>Wybrano model 3D:</green> <white>" + Msg.safe(m.name) + "</white>");
                        plugin.notifyPlayer(pl, "<yellow>Zaakceptuj paczkę zasobów, aby zobaczyć swój model 3D.</yellow>");
                        plugin.sendResourcePack(pl, true, false);
                    }
                    redraw(pl, ses);
                } catch (IllegalArgumentException e) {
                    sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    plugin.notifyPlayer(pl, "<red>" + Msg.safe(e.getMessage()) + "</red>");
                }
            });
        }
        renderListChrome(s, maxPage, "<gold><bold>Modele 3D</bold></gold>", "<gray>Wybierz model 3D dla swojej postaci.</gray>",
                Material.ARMOR_STAND, "Modele 3D", C_MODELS, plural(all.size(), "model", "modele", "modeli"),
                activeSlot, confirmSlot, anyDeletable, "<#9b7cff><bold>Wgraj własny model 3D</bold></#9b7cff>",
                List.of("<gray>Wgraj własny model 3D z Blockbench</gray>", "<gray>(plik .bbmodel z osadzonymi teksturami).</gray>", "", "<yellow>Kliknij, aby otworzyć panel »</yellow>"));
    }

    /** Linia opisu pochodzenia elementu (null dla wbudowanych). */
    private String sourceLore(UUID viewer, boolean builtin, String importFile, UUID owner, UUID author, boolean female) {
        if (builtin) return null;
        if (importFile != null) return "<gray>Źródło: <aqua>" + (female ? "skórka serwerowa" : "model serwerowy") + "</aqua></gray>";
        if (owner == null) {
            String who = author == null ? "?" : (viewer.equals(author) ? "Ciebie" : authorName(author));
            return "<gray>Źródło: <green>" + (female ? "udostępniona" : "udostępniony") + "</green> przez <white>" + Msg.safe(who) + "</white></gray>";
        }
        return "<gray>Autor: <white>Ty</white> (" + (female ? "wgrana" : "wgrany") + " przez Ciebie)</gray>";
    }

    private String authorName(UUID uuid) {
        CatalogManager.Choice c = catalog.choiceIfPresent(uuid);
        if (c != null && c.name != null && !c.name.isEmpty()) return c.name;
        String n = Bukkit.getOfflinePlayer(uuid).getName();
        return n == null ? "?" : n;
    }

    // ------------------------------------------------------------ zdarzenia

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder() instanceof MenuSession session)) return;
        e.setCancelled(true);
        if (top != session.inventory) return;
        if (e.getClickedInventory() == null || e.getClickedInventory().getType() == InventoryType.PLAYER) return;
        if (!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(session.viewer)) return;
        int raw = e.getRawSlot();
        ClickAction action = session.actions.get(raw);
        if (action != null) {
            try {
                action.click(p, e.getClick(), session);
            } catch (Exception ex) {
                plugin.getLogger().warning("Blad obslugi klikniecia w menu: " + ex);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof MenuSession) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        MenuSession cur = open.get(p.getUniqueId());
        if (cur == null) return;
        // zamkniete zostalo aktualne okno menu (a nie poprzednie, zastapione nowym tytulem)
        if (e.getInventory() == cur.inventory) open.remove(p.getUniqueId());
    }
}
