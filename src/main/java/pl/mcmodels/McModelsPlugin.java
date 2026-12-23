package pl.mcmodels;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.OfflinePlayer;
import pl.mcmodels.catalog.CatalogManager;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.Skin;
import pl.mcmodels.config.Settings;
import pl.mcmodels.menu.MenuManager;
import pl.mcmodels.model.PlayerDisplayManager;
import pl.mcmodels.util.Msg;
import pl.mcmodels.web.WebServer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class McModelsPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final UUID PACK_UUID = UUID.nameUUIDFromBytes("mcmodels-resource-pack".getBytes());

    private Settings settings;
    private CatalogManager catalog;
    private WebServer web;
    private PlayerDisplayManager displays;
    private MenuManager menus;
    private BukkitTask tickTask;

    private final Map<UUID, UUID> lastPackUuid = new HashMap<>();
    private final Set<UUID> packDeclined = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(this);
        catalog = new CatalogManager(this, settings);
        displays = new PlayerDisplayManager(this, settings, catalog);
        menus = new MenuManager(this, catalog);
        web = new WebServer(this, settings, catalog);
        try {
            web.start();
        } catch (IOException e) {
            getLogger().severe("Nie mozna uruchomic serwera HTTP na " + settings.webHost + ":" + settings.webPort + " - " + e.getMessage());
            getLogger().severe("Paczka zasobow i panel wgrywania nie beda dzialac, dopoki port nie bedzie wolny.");
        }
        catalog.setPackChangedCallback(this::onPackChanged);
        catalog.setSelectionInvalidatedCallback(this::onSelectionInvalidated);
        catalog.loadAll();

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(menus, this);
        PluginCommand cmd = getCommand("models");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        // /reload lub PluginManager.enablePlugin przy dzialajacym serwerze
        for (Player p : Bukkit.getOnlinePlayers()) {
            displays.applyPlayer(p);
        }
        tickTask = Bukkit.getScheduler().runTaskTimer(this, displays::tick, 1L, 1L);
        getLogger().info("McModels wlaczony (Paper 26.4).");
    }

    @Override
    public void onDisable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (displays != null) displays.removeAll();
        if (web != null) web.stop();
    }

    // ------------------------------------------------------------ dostep dla innych klas

    public Settings settings() {
        return settings;
    }

    public CatalogManager catalog() {
        return catalog;
    }

    public PlayerDisplayManager displays() {
        return displays;
    }

    public String webBaseUrl() {
        if (web == null) return null;
        return web.baseUrl();
    }

    public void notifyPlayer(Player player, String miniMessage) {
        player.sendMessage(Msg.mm(settings.prefix + miniMessage));
    }

    /** Odswieza wyglad gracza (skorka 2D lub model 3D) na podstawie zapisanego wyboru. */
    public void applyAppearance(Player player) {
        if (player == null || !player.isOnline()) return;
        displays.applyPlayer(player);
    }

    public void refreshMenus() {
        if (menus != null) menus.refreshMenus();
    }

    private void onPackChanged() {
        displays.refreshVisibility();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasResourcePack()) sendResourcePack(p, false, false);
        }
        refreshMenus();
    }

    private void onSelectionInvalidated(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p != null && p.isOnline()) {
            applyAppearance(p);
            if (menus != null) menus.refresh(p);
        }
    }

    // ------------------------------------------------------------ paczka zasobow

    public void sendResourcePack(Player player, boolean prompt, boolean notify) {
        String base = webBaseUrl();
        if (base == null || catalog.packData() == null) {
            if (notify) notifyPlayer(player, "<red>Paczka zasobow jest chwilowo niedostepna (serwer HTTP nie dziala).</red>");
            return;
        }
        UUID uuid = lastPackUuid.get(player.getUniqueId());
        if (uuid == null || (prompt && packDeclined.contains(player.getUniqueId()))) {
            uuid = (prompt && packDeclined.contains(player.getUniqueId())) ? UUID.randomUUID() : PACK_UUID;
        }
        byte[] hash = HexFormat.of().parseHex(catalog.packData().sha1());
        String url = base + "/pack.zip";
        Component title = Msg.mm("<gradient:#7c5cff:#2ad4ff><bold>McModels</bold></gradient> <gray>- paczka zasobów z modelami 3D</gray>");
        player.setResourcePack(uuid, url, hash, title, settings.forceResourcePack);
        lastPackUuid.put(player.getUniqueId(), uuid);
        packDeclined.remove(player.getUniqueId());
        if (notify) notifyPlayer(player, "<yellow>Wysłano paczkę zasobów - zaakceptuj ją, aby widzieć modele 3D.</yellow>");
    }

    public void sendUploadLink(Player player) {
        if (!player.hasPermission("mcmodels.upload")) {
            notifyPlayer(player, "<red>Nie masz uprawnien do wgrywania wlasnych modeli (mcmodels.upload).</red>");
            return;
        }
        boolean external = settings.publicUrl != null && !settings.publicUrl.isEmpty();
        if (web == null || (!web.isRunning() && !external)) {
            notifyPlayer(player, "<red>Panel wgrywania jest chwilowo niedostepny (serwer HTTP nie dziala).</red>");
            return;
        }
        String url = web.createUploadLink(player);
        if (url == null || !url.startsWith("http")) {
            notifyPlayer(player, "<red>Nie mozna utworzyc linku do panelu wgrywania.</red>");
            return;
        }
        if (menus.isOpen(player)) player.closeInventory();

        Component open = Component.text("[ Otwórz panel wgrywania ]")
                .color(NamedTextColor.AQUA)
                .decorate(TextDecoration.BOLD)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(Msg.mm("<gray>Kliknij, aby otworzyć panel w przeglądarce</gray>")));
        Component copy = Component.text(url)
                .color(NamedTextColor.YELLOW)
                .clickEvent(ClickEvent.copyToClipboard(url))
                .hoverEvent(HoverEvent.showText(Msg.mm("<gray>Kliknij, aby skopiować link</gray>")));
        player.sendMessage(Component.empty());
        player.sendMessage(Msg.mm(settings.prefix + "<gradient:#7c5cff:#2ad4ff><bold>Panel wgrywania modeli</bold></gradient>"));
        player.sendMessage(Msg.mm("<dark_gray>» </dark_gray>").append(open));
        player.sendMessage(Msg.mm("<dark_gray>» </dark_gray><gray>albo skopiuj link: </gray>").append(copy));
        player.sendMessage(Msg.mm("<dark_gray>» </dark_gray><gray>Link jest ważny <white>" + settings.tokenMinutes + " min</white>. Możesz wgrać skórkę 64x64 (PNG) lub model 3D z Blockbench (.bbmodel).</gray>"));
        player.sendMessage(Component.empty());
        player.playSound(player.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
    }

    // ------------------------------------------------------------ zdarzenia

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        displays.applyPlayer(p);
        if (settings.sendPackOnJoin) {
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (p.isOnline() && !p.hasResourcePack()) sendResourcePack(p, false, false);
            }, 15L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        displays.handleQuit(p);
        lastPackUuid.remove(p.getUniqueId());
        packDeclined.remove(p.getUniqueId());
        if (menus.isOpen(p)) {
            // InventoryCloseEvent ogarnie mape
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            displays.applyPlayer(p);
        }, 2L);
    }

    /** Zamach reki: uderzenie, kopanie, stawianie bloku, uzycie przedmiotu (pakiet zamachu od klienta). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onArmSwing(PlayerAnimationEvent e) {
        displays.onSwing(e.getPlayer(), e.getAnimationType() == PlayerAnimationType.OFF_ARM_SWING);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() > 0) displays.onHurt(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent e) {
        displays.onDeath(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJump(com.destroystokyo.paper.event.player.PlayerJumpEvent e) {
        displays.onJump(e.getPlayer());
    }

    /** Cios w czesc modelu wystajaca poza zwykla postac: gra widzi tu klikniecie w powietrze albo w blok za modelem. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onLeftClick(org.bukkit.event.player.PlayerInteractEvent e) {
        boolean block = e.getAction() == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK;
        if (!block && e.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_AIR) return;
        if (displays.onLeftClick(e.getPlayer()) && block) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(org.bukkit.event.player.PlayerGameModeChangeEvent e) {
        displays.refreshSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {
        displays.onVanillaAttack(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(org.bukkit.event.entity.ProjectileLaunchEvent e) {
        displays.onProjectile(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(org.bukkit.event.player.PlayerTeleportEvent e) {
        displays.onTeleport(e.getPlayer(), e.getTo());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p) displays.onInventoryRefresh(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) displays.onInventoryRefresh(p);
    }

    /** Tryb kreatywny: klient odsyla cale przedmioty, takze kopie zbroi bez wygladu - przywracamy oryginal. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCreativeSlot(InventoryCreativeEvent e) {
        ItemStack original = displays.restoreArmor(e.getCursor());
        if (original != null) e.setCursor(original);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Bukkit.getScheduler().runTask(this, () -> displays.applyPlayer(e.getPlayer()));
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent e) {
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED, DOWNLOADED -> {
                packDeclined.remove(uuid);
                displays.refreshVisibility();
                refreshMenus();
                if (e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
                    if (packNotified.remove(uuid)) {
                        Bukkit.getScheduler().runTaskLater(this, () -> {
                            if (p.isOnline()) notifyPlayer(p, "<green>Paczka zasobów wczytana - modele 3D są widoczne.</green>");
                        }, 2L);
                    }
                }
            }
            case ACCEPTED -> {
                packDeclined.remove(uuid);
                packNotified.add(uuid);
            }
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL -> {
                packDeclined.add(uuid);
                displays.refreshVisibility();
                refreshMenus();
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (!p.isOnline()) return;
                    notifyPlayer(p, "<red>Paczka zasobów nie została wczytana - modele 3D nie będą widoczne.</red>");
                    if (catalog.selectedModel(uuid) != null || catalog.selectedSkin(uuid) != null) {
                        notifyPlayer(p, "<yellow>Twój wygląd (skórka lub model 3D) jest zapisany, ale zobaczysz go dopiero po wczytaniu paczki. Kliknij „Paczka zasobów” w menu /models, aby spróbować ponownie.</yellow>");
                    }
                }, 5L);
            }
            default -> {
            }
        }
    }

    private final Set<UUID> packNotified = new HashSet<>();

    // ------------------------------------------------------------ komenda /models

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Tej komendy moze uzywac tylko gracz.");
                return true;
            }
            if (!p.hasPermission("mcmodels.use")) {
                notifyPlayer(p, "<red>Nie masz uprawnien do menu modeli (mcmodels.use).</red>");
                return true;
            }
            menus.openMain(p);
            return true;
        }
        String sub = args[0].toLowerCase();
        switch (sub) {
            case "upload", "wgraj" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tej komendy moze uzywac tylko gracz.");
                    return true;
                }
                sendUploadLink(p);
            }
            case "reload" -> {
                if (!sender.hasPermission("mcmodels.reload")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.reload).</red>");
                    return true;
                }
                reloadPlugin();
                send(sender, "<green>Przeladowano konfiguracje i katalog. Zmiany hosta/portu HTTP wymagaja restartu serwera.</green>");
                send(sender, "<gray>Folder import/: <white>" + catalog.importedModels() + "</white> modeli, <white>" + catalog.importedSkins()
                        + "</white> skorek. Szczegoly: <white>/models import</white></gray>");
            }
            case "import" -> {
                if (!sender.hasPermission("mcmodels.admin")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
                    return true;
                }
                if (args.length >= 2 && (args[1].equalsIgnoreCase("scan") || args[1].equalsIgnoreCase("skanuj"))) {
                    reloadPlugin();
                }
                List<String> report = catalog.importReport();
                send(sender, "<gold>Folder <white>" + Msg.safe(catalog.importDir().getPath()) + "</white></gold>");
                if (report.isEmpty()) {
                    send(sender, "<gray>Brak plikow. Wrzuc tam pliki .bbmodel (modele 3D) lub .png 64x64 (skorki) i wpisz <white>/models import scan</white>. Instrukcja: import/README.txt</gray>");
                } else {
                    for (String line : report) {
                        String color = line.startsWith("+") ? "green" : line.startsWith("!") ? "red" : "gray";
                        send(sender, "<" + color + ">" + Msg.safe(line) + "</" + color + ">");
                    }
                }
                if (args.length < 2) send(sender, "<gray>Aby wczytac zmiany w folderze: <white>/models import scan</white></gray>");
            }
            case "list", "lista" -> listCommand(sender, args);
            case "use", "wybierz", "zaloz" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tej komendy moze uzywac tylko gracz.");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "<yellow>Uzycie: /models use <id></yellow> <gray>(id znajdziesz w /models list)</gray>");
                    return true;
                }
                selectById(p, args[1]);
            }
            case "off", "zdejmij" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tej komendy moze uzywac tylko gracz.");
                    return true;
                }
                catalog.clearAll(p.getUniqueId(), p.getName());
                applyAppearance(p);
                menus.refresh(p);
                notifyPlayer(p, "<green>Przywrocono domyslny wyglad postaci.</green>");
            }
            case "emote", "emotka", "emotki" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Tej komendy moze uzywac tylko gracz.");
                    return true;
                }
                emoteCommand(p, args.length < 2 ? null : args[1]);
            }
            case "set", "ustaw" -> {
                if (!sender.hasPermission("mcmodels.admin")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
                    return true;
                }
                if (args.length < 3) {
                    send(sender, "<yellow>Uzycie: /models set <gracz> <id|none></yellow>");
                    return true;
                }
                OfflinePlayer target = findPlayer(args[1]);
                if (target == null) {
                    send(sender, "<red>Nie znam gracza " + Msg.safe(args[1]) + ".</red>");
                    return true;
                }
                String tname = target.getName() == null ? args[1] : target.getName();
                try {
                    if (args[2].equalsIgnoreCase("none") || args[2].equalsIgnoreCase("brak")) {
                        catalog.clearAll(target.getUniqueId(), tname);
                    } else {
                        catalog.forceSelect(target.getUniqueId(), tname, args[2]);
                    }
                } catch (IllegalArgumentException ex) {
                    send(sender, "<red>" + Msg.safe(ex.getMessage()) + "</red>");
                    return true;
                }
                Player online = target.getPlayer();
                if (online != null) {
                    applyAppearance(online);
                    menus.refresh(online);
                    if (!online.hasResourcePack()) sendResourcePack(online, true, false);
                }
                send(sender, "<green>Ustawiono wyglad gracza " + Msg.safe(tname) + ": <white>" + Msg.safe(args[2]) + "</white>.</green>");
            }
            case "share", "udostepnij", "unshare", "prywatny" -> {
                if (!sender.hasPermission("mcmodels.admin")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "<yellow>Uzycie: /models " + sub + " <id></yellow>");
                    return true;
                }
                boolean shared = sub.equals("share") || sub.equals("udostepnij");
                String err = catalog.setShared(args[1], shared);
                if (err != null) {
                    send(sender, "<red>" + Msg.safe(err) + "</red>");
                    return true;
                }
                displays.refreshVisibility();
                refreshMenus();
                send(sender, shared
                        ? "<green>Udostepniono wszystkim: <white>" + Msg.safe(args[1]) + "</white>.</green>"
                        : "<green>Element <white>" + Msg.safe(args[1]) + "</white> jest znowu prywatny (tylko dla autora).</green>");
            }
            case "delete", "usun" -> {
                if (!sender.hasPermission("mcmodels.admin")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "<yellow>Uzycie: /models delete <id></yellow>");
                    return true;
                }
                String id = args[1];
                CatalogModel m = catalog.model(id);
                Skin sk = catalog.skin(id);
                if ((m != null && m.importFile != null) || (sk != null && sk.importFile != null)) {
                    String f = m != null ? m.importFile : sk.importFile;
                    send(sender, "<red>To element serwerowy - usun plik <white>import/" + Msg.safe(f) + "</white> i wpisz /models import scan.</red>");
                    return true;
                }
                UUID self = sender instanceof Player p ? p.getUniqueId() : new UUID(0, 0);
                boolean ok = m != null ? catalog.deleteCustomModel(self, true, id) : catalog.deleteCustomSkin(self, true, id);
                if (ok) refreshMenus();
                send(sender, ok ? "<green>Usunieto: <white>" + Msg.safe(id) + "</white>.</green>" : "<red>Nie mozna usunac " + Msg.safe(id) + " (nie istnieje albo jest wbudowany).</red>");
            }
            case "info" -> {
                send(sender, "<gray>McModels <white>" + getPluginMeta().getVersion() + "</white> • skórki: <white>" + catalog.allSkins().size()
                        + "</white> • modele 3D: <white>" + catalog.allModels().size()
                        + "</white> • aktywne modele: <white>" + displays.activeModels()
                        + "</white> • aktualizacje encji: <white>" + displays.updatesPerSecond() + "/s</white> • czas: <white>" + String.format(java.util.Locale.ROOT, "%.2f", displays.tickMillis()) + " ms/tick</white> • odzyskane: <white>" + displays.retracked()
                        + "</white> • HTTP: " + (web.isRunning() ? "<green>dziala (" + webBaseUrl() + ")</green>" : "<red>nie dziala</red>"));
            }
            case "reset" -> {
                if (!sender.hasPermission("mcmodels.admin")) {
                    send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "<yellow>Uzycie: /models reset <gracz></yellow>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    send(sender, "<red>Gracz nie jest online.</red>");
                    return true;
                }
                catalog.clearAll(target.getUniqueId(), target.getName());
                applyAppearance(target);
                menus.refresh(target);
                send(sender, "<green>Zresetowano wyglad gracza " + target.getName() + ".</green>");
            }
            default -> help(sender);
        }
        return true;
    }

    private void emoteCommand(Player p, String name) {
        if (!p.hasPermission("mcmodels.use")) {
            notifyPlayer(p, "<red>Nie masz uprawnien (mcmodels.use).</red>");
            return;
        }
        List<String> emotes = displays.emotes(p);
        if (emotes.isEmpty()) {
            notifyPlayer(p, "<yellow>Twoj obecny wyglad nie ma emotek.</yellow>");
        } else if (name != null && (name.equalsIgnoreCase("stop") || name.equalsIgnoreCase("koniec"))) {
            displays.stopEmote(p);
        } else if (name == null || !displays.playEmote(p, name)) {
            StringBuilder sb = new StringBuilder("<gray>Emotki (kliknij):</gray>");
            for (String e : emotes) sb.append(" <click:run_command:'/models emote ").append(e).append("'><aqua>[").append(Msg.safe(e)).append("]</aqua></click>");
            notifyPlayer(p, sb.toString());
        }
    }

    private void help(CommandSender sender) {
        send(sender, "<gold>Komendy McModels:</gold>");
        send(sender, "<white>/models</white> <gray>- menu wyboru wygladu</gray>");
        send(sender, "<white>/models emote [nazwa]</white> <gray>- emotki modelu (taniec, ryk, machanie...)</gray>");
        send(sender, "<white>/models upload</white> <gray>- link do panelu wgrywania wlasnych modeli (.bbmodel) i skorek</gray>");
        send(sender, "<white>/models list</white> <gray>- dostepne modele i skorki (z id)</gray>");
        send(sender, "<white>/models use <id></white> <gray>- zaloz model/skorke, </gray><white>/models off</white> <gray>- zdejmij</gray>");
        send(sender, "<white>/models info</white>");
        if (sender.hasPermission("mcmodels.admin")) {
            send(sender, "<gold>Administrator:</gold>");
            send(sender, "<white>/models import [scan]</white> <gray>- modele serwerowe z folderu import/ (.bbmodel, .png)</gray>");
            send(sender, "<white>/models list all</white> <gray>- wszystko, takze prywatne modele graczy</gray>");
            send(sender, "<white>/models set <gracz> <id|none></white> <gray>- ustaw graczowi wyglad</gray>");
            send(sender, "<white>/models share|unshare <id></white> <gray>- udostepnij model gracza wszystkim / cofnij</gray>");
            send(sender, "<white>/models delete <id></white> <gray>- usun wgrany model/skorke</gray>");
            send(sender, "<white>/models reset <gracz></white>, <white>/models reload</white>");
        }
    }

    private OfflinePlayer findPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null && cached.hasPlayedBefore() ? cached : null;
    }

    private String sourceLabel(boolean builtin, String importFile, UUID owner, UUID author, boolean skin) {
        String e = skin ? "a" : "y";
        if (builtin) return "<dark_aqua>wbudowan" + e + "</dark_aqua>";
        if (importFile != null) return "<aqua>serwerow" + e + "</aqua> <dark_gray>(" + Msg.safe(importFile) + ")</dark_gray>";
        String who = author == null ? "?" : nameOf(author);
        if (owner == null) return "<green>udostepnion" + e + "</green> <dark_gray>(autor: " + Msg.safe(who) + ")</dark_gray>";
        return "<yellow>prywatn" + e + "</yellow> <dark_gray>(" + Msg.safe(nameOf(owner)) + ")</dark_gray>";
    }

    private String nameOf(UUID uuid) {
        CatalogManager.Choice c = catalog.choiceIfPresent(uuid);
        if (c != null && c.name != null && !c.name.isEmpty()) return c.name;
        String n = Bukkit.getOfflinePlayer(uuid).getName();
        return n == null ? uuid.toString().substring(0, 8) : n;
    }

    private void listCommand(CommandSender sender, String[] args) {
        boolean all = args.length >= 2 && (args[1].equalsIgnoreCase("all") || args[1].equalsIgnoreCase("wszystko"));
        if (all && !sender.hasPermission("mcmodels.admin")) {
            send(sender, "<red>Brak uprawnien (mcmodels.admin).</red>");
            return;
        }
        List<CatalogModel> ms;
        List<Skin> ss;
        if (all || !(sender instanceof Player)) {
            ms = new ArrayList<>(catalog.allModels());
            ss = new ArrayList<>(catalog.allSkins());
        } else {
            Player p = (Player) sender;
            ms = catalog.modelsFor(p.getUniqueId());
            ss = catalog.skinsFor(p.getUniqueId());
        }
        send(sender, "<gold>Modele 3D (" + ms.size() + "):</gold>");
        for (CatalogModel m : ms) {
            send(sender, "<white>" + Msg.safe(m.id) + "</white> <gray>- " + Msg.safe(m.name) + "</gray> " + sourceLabel(m.builtin, m.importFile, m.owner, m.author, false)
                    + (m.permission != null ? " <red>[" + Msg.safe(m.permission) + "]</red>" : ""));
        }
        send(sender, "<gold>Skorki (" + ss.size() + "):</gold>");
        for (Skin s : ss) {
            send(sender, "<white>" + Msg.safe(s.id) + "</white> <gray>- " + Msg.safe(s.name) + "</gray> " + sourceLabel(s.builtin, s.importFile, s.owner, s.author, true)
                    + (s.permission != null ? " <red>[" + Msg.safe(s.permission) + "]</red>" : ""));
        }
        if (sender instanceof Player) send(sender, "<gray>Zaloz: <white>/models use <id></white></gray>");
    }

    private void selectById(Player p, String id) {
        if (!p.hasPermission("mcmodels.use")) {
            notifyPlayer(p, "<red>Nie masz uprawnien (mcmodels.use).</red>");
            return;
        }
        try {
            if (catalog.model(id) != null) {
                catalog.selectModel(p.getUniqueId(), p.getName(), id);
                notifyPlayer(p, "<green>Wybrano model 3D:</green> <white>" + Msg.safe(catalog.model(id).name) + "</white>");
            } else if (catalog.skin(id) != null) {
                catalog.selectSkin(p.getUniqueId(), p.getName(), id);
                notifyPlayer(p, "<green>Wybrano skorke:</green> <white>" + Msg.safe(catalog.skin(id).name) + "</white>");
            } else {
                notifyPlayer(p, "<red>Nie ma modelu ani skorki o id " + Msg.safe(id) + ". Zobacz /models list</red>");
                return;
            }
        } catch (IllegalArgumentException ex) {
            notifyPlayer(p, "<red>" + Msg.safe(ex.getMessage()) + "</red>");
            return;
        }
        applyAppearance(p);
        menus.refresh(p);
        if (!p.hasResourcePack()) sendResourcePack(p, true, true);
    }

    private void send(CommandSender sender, String mm) {
        if (sender instanceof Player p) notifyPlayer(p, mm);
        else sender.sendMessage(Msg.plain(Msg.mm(mm)));
    }

    private void reloadPlugin() {
        settings.reload();
        catalog.loadAll();
        displays.respawnAll();
        refreshMenus();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> opts = new ArrayList<>();
            if (sender.hasPermission("mcmodels.upload")) opts.add("upload");
            opts.add("info");
            opts.add("list");
            opts.add("use");
            opts.add("off");
            opts.add("emote");
            if (sender.hasPermission("mcmodels.reload")) opts.add("reload");
            if (sender.hasPermission("mcmodels.admin")) opts.addAll(List.of("reset", "import", "set", "share", "unshare", "delete"));
            String prefix = args[0].toLowerCase();
            List<String> out = new ArrayList<>();
            for (String o : opts) if (o.startsWith(prefix)) out.add(o);
            return out;
        }
        String sub0 = args[0].toLowerCase();
        if (args.length == 2 && (sub0.equals("use") || sub0.equals("wybierz") || sub0.equals("zaloz")) && sender instanceof Player p) {
            List<String> ids = new ArrayList<>();
            for (CatalogModel m : catalog.modelsFor(p.getUniqueId())) ids.add(m.id);
            for (Skin s : catalog.skinsFor(p.getUniqueId())) ids.add(s.id);
            return filter(ids, args[1]);
        }
        if (args.length == 2 && (sub0.equals("emote") || sub0.equals("emotka")) && sender instanceof Player p) {
            List<String> names = new ArrayList<>(displays.emotes(p));
            if (!names.isEmpty()) names.add("stop");
            return filter(names, args[1]);
        }
        if (args.length == 2 && sub0.equals("list")) return filter(sender.hasPermission("mcmodels.admin") ? List.of("all") : List.of(), args[1]);
        if (args.length == 2 && sub0.equals("import") && sender.hasPermission("mcmodels.admin")) return filter(List.of("scan"), args[1]);
        if (sender.hasPermission("mcmodels.admin")) {
            if (args.length == 2 && (sub0.equals("share") || sub0.equals("unshare") || sub0.equals("delete"))) {
                List<String> ids = new ArrayList<>();
                for (CatalogModel m : catalog.allModels()) if (m.isUploaded()) ids.add(m.id);
                for (Skin s : catalog.allSkins()) if (s.isUploaded()) ids.add(s.id);
                return filter(ids, args[1]);
            }
            if (args.length == 2 && sub0.equals("set")) {
                List<String> names = new ArrayList<>();
                for (Player pl : Bukkit.getOnlinePlayers()) names.add(pl.getName());
                return filter(names, args[1]);
            }
            if (args.length == 3 && sub0.equals("set")) {
                List<String> ids = new ArrayList<>();
                ids.add("none");
                for (CatalogModel m : catalog.allModels()) if (m.isPublic()) ids.add(m.id);
                for (Skin s : catalog.allSkins()) if (s.isPublic()) ids.add(s.id);
                return filter(ids, args[2]);
            }
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset") && sender.hasPermission("mcmodels.admin")) {
            String prefix = args[1].toLowerCase();
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(prefix)) out.add(p.getName());
            }
            return out;
        }
        return List.of();
    }

    private static List<String> filter(List<String> opts, String prefix) {
        String pre = prefix.toLowerCase();
        List<String> out = new ArrayList<>();
        for (String o : opts) if (o.toLowerCase().startsWith(pre)) out.add(o);
        return out;
    }
}
