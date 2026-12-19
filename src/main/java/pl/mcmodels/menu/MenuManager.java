package pl.mcmodels.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import pl.mcmodels.McModelsPlugin;
import pl.mcmodels.catalog.CatalogManager;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.Skin;
import pl.mcmodels.util.Msg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Menu /models: wybor skorek i modeli 3D, wgrywanie wlasnych, paczka zasobow. */
public final class MenuManager implements Listener {
    public enum MenuType {MAIN, SKINS, MODELS}

    private static final int PAGE_SIZE = 36;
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
        MenuType type;
        int page;
        final Inventory inventory;
        final Map<Integer, ClickAction> actions = new HashMap<>();
        String confirmKey;
        long confirmUntil;

        MenuSession(UUID viewer, MenuType type, Component title) {
            this.viewer = viewer;
            this.type = type;
            this.inventory = Bukkit.createInventory(this, 54, title);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private Component title(MenuType type) {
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
        MenuSession session = new MenuSession(player.getUniqueId(), type, title(type));
        session.page = page;
        open.put(player.getUniqueId(), session);
        render(session);
        player.openInventory(session.inventory);
    }

    public boolean isOpen(Player player) {
        MenuSession s = open.get(player.getUniqueId());
        return s != null && player.getOpenInventory().getTopInventory().getHolder() == s;
    }

    public void refreshMenus() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    public void refresh(Player player) {
        MenuSession s = open.get(player.getUniqueId());
        if (s == null) return;
        if (player.getOpenInventory().getTopInventory().getHolder() != s) return;
        render(s);
        player.updateInventory();
    }

    // ------------------------------------------------------------ renderowanie

    private void render(MenuSession s) {
        s.actions.clear();
        s.inventory.clear();
        switch (s.type) {
            case MAIN -> renderMain(s);
            case SKINS -> renderSkins(s);
            case MODELS -> renderModels(s);
        }
    }

    private void fillBorder(Inventory inv) {
        ItemStack pane = pane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, pane);
            inv.setItem(45 + i, pane);
        }
    }

    private void fillInterior(Inventory inv, Material mat) {
        ItemStack pane = pane(mat);
        for (int i = 9; i < 45; i++) inv.setItem(i, pane);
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

    private void sound(Player p, Sound s, float vol, float pitch) {
        p.playSound(p.getLocation(), s, vol, pitch);
    }

    private void click(Player p) {
        sound(p, Sound.UI_BUTTON_CLICK, 0.5f, 1.3f);
    }

    // ------------------------------------------------------------ menu glowne

    private void renderMain(MenuSession s) {
        Player p = Bukkit.getPlayer(s.viewer);
        if (p == null) return;
        Inventory inv = s.inventory;
        fillBorder(inv);
        fillInterior(inv, Material.GRAY_STAINED_GLASS_PANE);

        // akcenty wokol przyciskow
        ItemStack accent = pane(Material.PURPLE_STAINED_GLASS_PANE);
        int[] accents = {10, 12, 14, 16, 19, 21, 23, 25, 28, 30, 32, 34, 37, 39, 41, 43};
        for (int a : accents) inv.setItem(a, accent);

        Skin activeSkin = catalog.selectedSkin(s.viewer);
        CatalogModel activeModel = catalog.selectedModel(s.viewer);
        boolean pack = p.hasResourcePack();

        // naglowek - glowa gracza z podsumowaniem
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, m -> {
            m.setOwningPlayer(p);
            m.displayName(Msg.mm("<gradient:#7c5cff:#2ad4ff><bold>" + Msg.safe(p.getName()) + "</bold></gradient>"));
            List<Component> lore = new ArrayList<>();
            lore.add(Msg.mm("<gray>Skórka: <white>" + (activeSkin != null ? Msg.safe(activeSkin.name) : "domyślna") + "</white>"));
            lore.add(Msg.mm("<gray>Model 3D: <white>" + (activeModel != null ? Msg.safe(activeModel.name) : "brak") + "</white>"));
            lore.add(Msg.mm("<gray>Paczka zasobów: " + (pack ? "<green>wczytana ✔</green>" : "<red>brak ✖</red>")));
            m.lore(lore);
        });
        inv.setItem(4, head);

        // Skorki 2D
        Skin previewSkin = activeSkin;
        if (previewSkin == null) {
            List<Skin> all = catalog.skinsFor(s.viewer);
            if (!all.isEmpty()) previewSkin = all.get(0);
        }
        List<String> skinLore = new ArrayList<>();
        skinLore.add("<gray>Gotowe skórki postaci (64x64).</gray>");
        skinLore.add("<gray>Wymagają paczki zasobów, tak jak modele 3D.</gray>");
        skinLore.add("");
        skinLore.add("<gray>Aktualnie: <white>" + (activeSkin != null && activeModel == null ? Msg.safe(activeSkin.name) : (activeSkin != null ? Msg.safe(activeSkin.name) + " <dark_gray>(zasłonięta przez model 3D)</dark_gray>" : "domyślna skórka")) + "</white></gray>");
        skinLore.add("");
        skinLore.add("<yellow>Kliknij, aby przeglądać skórki »</yellow>");
        ItemStack skinBtn = previewSkin != null && previewSkin.visual != null
                ? modelIcon(p, previewSkin.visual, "<aqua><bold>Skórki 2D</bold></aqua>", skinLore)
                : item(Material.LEATHER_CHESTPLATE, "<aqua><bold>Skórki 2D</bold></aqua>", skinLore);
        inv.setItem(11, skinBtn);
        s.actions.put(11, (pl, c, ses) -> {
            click(pl);
            open(pl, MenuType.SKINS, 0);
        });

        // Modele 3D
        CatalogModel previewModel = activeModel;
        if (previewModel == null) {
            for (CatalogModel m : catalog.modelsFor(s.viewer)) {
                if (m.builtin) {
                    previewModel = m;
                    break;
                }
            }
        }
        List<String> modelLore = new ArrayList<>();
        modelLore.add("<gray>Stwórz własną postać z modelu 3D!</gray>");
        modelLore.add("<gray>Modele 3D wymagają paczki zasobów.</gray>");
        modelLore.add("");
        modelLore.add("<gray>Aktualnie: <white>" + (activeModel != null ? Msg.safe(activeModel.name) : "brak") + "</white></gray>");
        modelLore.add("");
        modelLore.add("<yellow>Kliknij, aby przeglądać modele 3D »</yellow>");
        ItemStack modelBtn = previewModel != null
                ? modelIcon(p, previewModel, "<gold><bold>Modele 3D</bold></gold>", modelLore)
                : item(Material.ARMOR_STAND, "<gold><bold>Modele 3D</bold></gold>", modelLore);
        inv.setItem(15, modelBtn);
        s.actions.put(15, (pl, c, ses) -> {
            click(pl);
            open(pl, MenuType.MODELS, 0);
        });

        // Paczka zasobow
        List<String> packLore = new ArrayList<>();
        if (pack) {
            packLore.add("<green>✔ Paczka zasobów jest wczytana.</green>");
            packLore.add("<gray>Widzisz modele 3D i skórki innych graczy.</gray>");
        } else {
            packLore.add("<red>✖ Paczka zasobów nie jest wczytana.</red>");
            packLore.add("<gray>Bez niej zobaczysz tylko oryginalne skórki graczy.</gray>");
            packLore.add("<gray>Skórki i modele 3D wymagają paczki.</gray>");
        }
        packLore.add("");
        packLore.add("<yellow>Kliknij, aby " + (pack ? "pobrać ponownie" : "pobrać paczkę") + " »</yellow>");
        inv.setItem(20, item(Material.BOOK, "<#2ad4ff><bold>Paczka zasobów</bold></#2ad4ff>", packLore));
        s.actions.put(20, (pl, c, ses) -> {
            click(pl);
            plugin.sendResourcePack(pl, true, true);
        });

        // Wgraj wlasny model
        List<String> uploadLore = new ArrayList<>();
        uploadLore.add("<gray>Wgraj własną skórkę 64x64 lub model 3D</gray>");
        uploadLore.add("<gray>z Blockbench (.bbmodel) przez przeglądarkę.</gray>");
        uploadLore.add("");
        uploadLore.add("<gray>Twoje skórki: <white>" + catalog.countSkins(s.viewer) + "/" + plugin.settings().maxSkinsPerPlayer + "</white></gray>");
        uploadLore.add("<gray>Twoje modele 3D: <white>" + catalog.countModels(s.viewer) + "/" + plugin.settings().maxModelsPerPlayer + "</white></gray>");
        uploadLore.add("");
        uploadLore.add("<yellow>Kliknij, aby otworzyć panel wgrywania »</yellow>");
        inv.setItem(24, item(Material.WRITABLE_BOOK, "<#9b7cff><bold>Wgraj własny model</bold></#9b7cff>", uploadLore));
        s.actions.put(24, (pl, c, ses) -> {
            click(pl);
            plugin.sendUploadLink(pl);
        });

        // Zdejmij model 3D
        List<String> offLore = new ArrayList<>();
        if (activeModel != null) {
            offLore.add("<gray>Zdejmij model 3D: <white>" + Msg.safe(activeModel.name) + "</white></gray>");
            offLore.add(activeSkin != null
                    ? "<gray>Zamiast niego pojawi się skórka: <white>" + Msg.safe(activeSkin.name) + "</white>.</gray>"
                    : "<gray>Zamiast niego wróci domyślny wygląd postaci.</gray>");
            offLore.add("");
            offLore.add("<yellow>Kliknij, aby zdjąć model »</yellow>");
        } else {
            offLore.add("<gray>Nie masz teraz założonego modelu 3D.</gray>");
        }
        inv.setItem(29, item(Material.BARRIER, "<red><bold>Zdejmij model 3D</bold></red>", offLore));
        s.actions.put(29, (pl, c, ses) -> {
            if (catalog.selectedModel(pl.getUniqueId()) == null) {
                sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                return;
            }
            catalog.clearModel(pl.getUniqueId(), pl.getName());
            plugin.applyAppearance(pl);
            sound(pl, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.1f);
            plugin.notifyPlayer(pl, "<yellow>Model 3D został zdjęty.</yellow>");
            render(ses);
            pl.updateInventory();
        });

        // Przywroc domyslny wyglad
        List<String> resetLore = new ArrayList<>();
        resetLore.add("<gray>Skórka i model 3D zostaną usunięte.</gray>");
        resetLore.add("<gray>Postać wróci do swojego oryginalnego wyglądu.</gray>");
        resetLore.add("");
        resetLore.add("<yellow>Kliknij, aby przywrócić »</yellow>");
        inv.setItem(33, item(Material.MILK_BUCKET, "<#ffd166><bold>Przywróć domyślny wygląd</bold></#ffd166>", resetLore));
        s.actions.put(33, (pl, c, ses) -> {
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
            render(ses);
            pl.updateInventory();
        });

        // Informacje
        List<String> infoLore = new ArrayList<>();
        infoLore.add("<gray>• Wybierz skórkę 2D lub model 3D.</gray>");
        infoLore.add("<gray>• Naciśnij <white>F5</white>, aby zobaczyć swój wygląd z tyłu.</gray>");
        infoLore.add("<gray>• Skórki i modele wymagają <white>paczki zasobów</white>.</gray>");
        infoLore.add("<gray>• Inni gracze widzą Twój wygląd, gdy mają paczkę.</gray>");
        infoLore.add("<gray>• W pierwszej osobie dłoń ma Twoją oryginalną skórkę.</gray>");
        infoLore.add("<gray>• Swoje pliki wgrasz przez panel w przeglądarce.</gray>");
        infoLore.add("<gray>• Aby usunąć własną rzecz: <white>Shift + prawy klik</white>.</gray>");
        inv.setItem(40, item(Material.COMPASS, "<#7ce7ff><bold>Informacje</bold></#7ce7ff>", infoLore));
        s.actions.put(40, (pl, c, ses) -> click(pl));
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

    private void renderListHeader(MenuSession s, String name, String desc, Material fallback) {
        fillBorder(s.inventory);
        fillInterior(s.inventory, Material.GRAY_STAINED_GLASS_PANE);
        List<String> lore = new ArrayList<>();
        lore.add(desc);
        s.inventory.setItem(4, item(fallback, name, lore));
    }

    private void renderNavigation(MenuSession s, int page, int maxPage) {
        Inventory inv = s.inventory;
        inv.setItem(45, item(Material.ARROW, "<yellow><bold>« Wróć do menu</bold></yellow>", List.of("<gray>Powrót do głównego menu.")));
        s.actions.put(45, (pl, c, ses) -> {
            click(pl);
            open(pl, MenuType.MAIN, 0);
        });
        if (page > 0) {
            inv.setItem(48, item(Material.SPECTRAL_ARROW, "<yellow><bold>« Poprzednia strona</bold></yellow>", List.of("<gray>Strona " + page + " z " + (maxPage + 1))));
            s.actions.put(48, (pl, c, ses) -> {
                click(pl);
                ses.page = page - 1;
                ses.confirmKey = null;
                render(ses);
                pl.updateInventory();
            });
        }
        inv.setItem(49, item(Material.PAPER, "<white><bold>Strona " + (page + 1) + " / " + (maxPage + 1) + "</bold></white>", List.of("<gray>Strony zmienisz strzałkami.</gray>")));
        if (page < maxPage) {
            inv.setItem(50, item(Material.SPECTRAL_ARROW, "<yellow><bold>Następna strona »</bold></yellow>", List.of("<gray>Strona " + (page + 2) + " z " + (maxPage + 1))));
            s.actions.put(50, (pl, c, ses) -> {
                click(pl);
                ses.page = page + 1;
                ses.confirmKey = null;
                render(ses);
                pl.updateInventory();
            });
        }
    }

    private boolean confirming(MenuSession s, String key) {
        return key.equals(s.confirmKey) && System.currentTimeMillis() < s.confirmUntil;
    }

    private boolean shiftRight(ClickType c) {
        return c.isShiftClick() && c.isRightClick();
    }

    private void renderSkins(MenuSession s) {
        Player p = Bukkit.getPlayer(s.viewer);
        if (p == null) return;
        Inventory inv = s.inventory;
        renderListHeader(s, "<aqua><bold>Skórki 2D</bold></aqua>", "<gray>Wybierz skórkę dla swojej postaci.</gray>", Material.LEATHER_CHESTPLATE);
        List<Skin> all = catalog.skinsFor(s.viewer);
        int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        if (s.page > maxPage) s.page = maxPage;
        if (s.page < 0) s.page = 0;
        CatalogManager.Choice ch = catalog.choice(s.viewer);
        boolean modelActive = ch.modelId != null;
        boolean pack = p.hasResourcePack();
        int start = s.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx >= all.size()) break;
            Skin sk = all.get(idx);
            int slot = 9 + i;
            String key = "skin:" + sk.id;
            boolean active = !modelActive && sk.id.equals(ch.skinId);
            boolean confirm = confirming(s, key);
            if (confirm) {
                inv.setItem(slot, item(Material.BARRIER, "<red><bold>Kliknij ponownie, aby usunąć</bold></red>",
                        List.of("<gray>Skórka: <white>" + Msg.safe(sk.name) + "</white>", "<red>Tej operacji nie można cofnąć.</red>")));
                s.actions.put(slot, (pl, c, ses) -> {
                    boolean ok = catalog.deleteCustomSkin(pl.getUniqueId(), pl.hasPermission("mcmodels.admin"), sk.id);
                    ses.confirmKey = null;
                    if (ok) {
                        sound(pl, Sound.ENTITY_ITEM_BREAK, 0.7f, 1.0f);
                        plugin.notifyPlayer(pl, "<green>Usunięto skórkę:</green> <white>" + Msg.safe(sk.name) + "</white>");
                    } else {
                        sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    }
                    render(ses);
                    pl.updateInventory();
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
            boolean canDelete = sk.isUploaded() && (s.viewer.equals(sk.owner) || p.hasPermission("mcmodels.admin"));
            if (canDelete) lore.add("<red>Shift + prawy klik: usuń</red>");
            String name = (active ? "<green><bold>" : "<aqua><bold>") + Msg.safe(sk.name) + (active ? "</bold></green>" : "</bold></aqua>");
            inv.setItem(slot, sk.visual != null ? modelIcon(p, sk.visual, name, lore) : item(Material.LEATHER_CHESTPLATE, name, lore));
            s.actions.put(slot, (pl, c, ses) -> {
                if (canDelete && shiftRight(c)) {
                    ses.confirmKey = key;
                    ses.confirmUntil = System.currentTimeMillis() + 5000;
                    sound(pl, Sound.UI_BUTTON_CLICK, 0.5f, 0.7f);
                    render(ses);
                    pl.updateInventory();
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
                    render(ses);
                    pl.updateInventory();
                } catch (IllegalArgumentException e) {
                    sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    plugin.notifyPlayer(pl, "<red>" + Msg.safe(e.getMessage()) + "</red>");
                }
            });
        }
        renderNavigation(s, s.page, maxPage);
        List<String> upLore = List.of("<gray>Wgraj własną skórkę 64x64 (PNG)</gray>", "<gray>przez panel w przeglądarce.</gray>", "", "<yellow>Kliknij, aby otworzyć panel »</yellow>");
        inv.setItem(53, item(Material.WRITABLE_BOOK, "<#9b7cff><bold>Wgraj własną skórkę</bold></#9b7cff>", upLore));
        s.actions.put(53, (pl, c, ses) -> {
            click(pl);
            plugin.sendUploadLink(pl);
        });
    }

    private void renderModels(MenuSession s) {
        Player p = Bukkit.getPlayer(s.viewer);
        if (p == null) return;
        Inventory inv = s.inventory;
        renderListHeader(s, "<gold><bold>Modele 3D</bold></gold>", "<gray>Wybierz model 3D dla swojej postaci.</gray>", Material.ARMOR_STAND);
        List<CatalogModel> all = catalog.modelsFor(s.viewer);
        int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        if (s.page > maxPage) s.page = maxPage;
        if (s.page < 0) s.page = 0;
        CatalogManager.Choice ch = catalog.choice(s.viewer);
        boolean pack = p.hasResourcePack();
        int start = s.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = start + i;
            if (idx >= all.size()) break;
            CatalogModel m = all.get(idx);
            int slot = 9 + i;
            String key = "model:" + m.id;
            boolean active = m.id.equals(ch.modelId);
            boolean confirm = confirming(s, key);
            if (confirm) {
                inv.setItem(slot, item(Material.BARRIER, "<red><bold>Kliknij ponownie, aby usunąć</bold></red>",
                        List.of("<gray>Model: <white>" + Msg.safe(m.name) + "</white>", "<red>Tej operacji nie można cofnąć.</red>")));
                s.actions.put(slot, (pl, c, ses) -> {
                    boolean ok = catalog.deleteCustomModel(pl.getUniqueId(), pl.hasPermission("mcmodels.admin"), m.id);
                    ses.confirmKey = null;
                    if (ok) {
                        sound(pl, Sound.ENTITY_ITEM_BREAK, 0.7f, 1.0f);
                        plugin.notifyPlayer(pl, "<green>Usunięto model 3D:</green> <white>" + Msg.safe(m.name) + "</white>");
                    } else {
                        sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    }
                    render(ses);
                    pl.updateInventory();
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
            if (!pack) lore.add("<yellow>Wymaga paczki zasobów - kliknij, aby ją pobrać.</yellow>");
            lore.add("");
            if (active) {
                lore.add("<green>✔ Aktualnie wybrany</green>");
                lore.add("<gray>Naciśnij <white>F5</white>, aby zobaczyć go z tyłu.</gray>");
            } else {
                lore.add("<yellow>Kliknij, aby wybrać »</yellow>");
            }
            boolean canDelete = m.isUploaded() && (s.viewer.equals(m.owner) || p.hasPermission("mcmodels.admin"));
            if (canDelete) lore.add("<red>Shift + prawy klik: usuń</red>");
            String name = (active ? "<green><bold>" : "<gold><bold>") + Msg.safe(m.name) + (active ? "</bold></green>" : "</bold></gold>");
            inv.setItem(slot, modelIcon(p, m, name, lore));
            s.actions.put(slot, (pl, c, ses) -> {
                if (canDelete && shiftRight(c)) {
                    ses.confirmKey = key;
                    ses.confirmUntil = System.currentTimeMillis() + 5000;
                    sound(pl, Sound.UI_BUTTON_CLICK, 0.5f, 0.7f);
                    render(ses);
                    pl.updateInventory();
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
                    render(ses);
                    pl.updateInventory();
                } catch (IllegalArgumentException e) {
                    sound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.8f);
                    plugin.notifyPlayer(pl, "<red>" + Msg.safe(e.getMessage()) + "</red>");
                }
            });
        }
        renderNavigation(s, s.page, maxPage);
        List<String> upLore = List.of("<gray>Wgraj własny model 3D z Blockbench</gray>", "<gray>(plik .bbmodel z osadzonymi teksturami).</gray>", "", "<yellow>Kliknij, aby otworzyć panel »</yellow>");
        inv.setItem(53, item(Material.WRITABLE_BOOK, "<#9b7cff><bold>Wgraj własny model 3D</bold></#9b7cff>", upLore));
        s.actions.put(53, (pl, c, ses) -> {
            click(pl);
            plugin.sendUploadLink(pl);
        });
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
        if (e.getInventory().getHolder() instanceof MenuSession session) {
            if (open.get(p.getUniqueId()) == session) open.remove(p.getUniqueId());
        }
        if (!(e.getInventory().getHolder() instanceof MenuSession)) {
            // jesli gracz zamknal menu w inny sposob, usun wpis tylko gdy to nie jest otwieranie nowego menu
            MenuSession cur = open.get(p.getUniqueId());
            if (cur != null && p.getOpenInventory().getTopInventory().getHolder() != cur) open.remove(p.getUniqueId());
        }
    }
}
