package pl.mcmodels.config;

import org.bukkit.configuration.file.FileConfiguration;
import pl.mcmodels.McModelsPlugin;

public final class Settings {
    private final McModelsPlugin plugin;

    public String webHost;
    public int webPort;
    public String publicUrl; // bez koncowego slasha, nigdy pusty
    public int maxUploadMb;

    public int maxModelsPerPlayer;
    public int maxSkinsPerPlayer;
    public int tokenMinutes;

    public double modelScale;
    public double viewRange;
    public boolean sendPackOnJoin;
    public boolean forceResourcePack;
    /** Odleglosc (bloki), z jakiej inni gracze widza i otrzymuja aktualizacje modelu. */
    public double updateRange;
    public boolean nametags;
    public boolean heldItems;
    public boolean armor;
    public boolean idleSway;
    /** Bezwladnosc luznych czesci (ogony, wlosy, peleryny). */
    public boolean looseParts;
    /** Trafienia bronia i pociskami w widoczny model, a nie tylko w prostopadloscian zwyklej postaci. */
    public boolean preciseHitboxes;
    /** Kamera F5 odsuwa sie od duzych modeli. */
    public boolean cameraDistance;

    /** Wlasne GUI menu /models z paczki zasobow (dla graczy, ktorzy ja wczytali). */
    public boolean customGui;

    public String prefix;

    public Settings(McModelsPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();
        addMissingDefaults(c);
        webHost = c.getString("web.host", "0.0.0.0");
        webPort = c.getInt("web.port", 8123);
        publicUrl = c.getString("web.public-url", "").trim();
        while (publicUrl.endsWith("/")) publicUrl = publicUrl.substring(0, publicUrl.length() - 1);
        maxUploadMb = Math.max(1, Math.min(64, c.getInt("web.max-upload-mb", 12)));
        maxModelsPerPlayer = Math.max(0, c.getInt("uploads.max-models-per-player", 8));
        maxSkinsPerPlayer = Math.max(0, c.getInt("uploads.max-skins-per-player", 12));
        tokenMinutes = Math.max(1, c.getInt("uploads.token-minutes", 30));
        modelScale = Math.max(0.25, Math.min(4.0, c.getDouble("player-model.scale", 1.0)));
        viewRange = Math.max(0.5, Math.min(8.0, c.getDouble("player-model.view-range", 2.0)));
        sendPackOnJoin = c.getBoolean("player-model.send-pack-on-join", true);
        forceResourcePack = c.getBoolean("player-model.force-resource-pack", false);
        updateRange = Math.max(16.0, Math.min(256.0, c.getDouble("player-model.update-range", 64.0)));
        nametags = c.getBoolean("player-model.nametags", true);
        heldItems = c.getBoolean("player-model.held-items", true);
        armor = c.getBoolean("player-model.armor", true);
        idleSway = c.getBoolean("player-model.idle-sway", false);
        looseParts = c.getBoolean("player-model.loose-parts", true);
        preciseHitboxes = c.getBoolean("player-model.precise-hitboxes", true);
        cameraDistance = c.getBoolean("player-model.camera-distance", true);
        customGui = c.getBoolean("menu.custom-gui", true);
        prefix = c.getString("messages.prefix", "<gradient:#7c5cff:#2ad4ff><bold>McModels</bold></gradient> <dark_gray>•</dark_gray> ");
    }

    /** Dopisuje do config.yml opcje dodane w nowszej wersji pluginu (z komentarzami), nie ruszajac reszty. */
    private void addMissingDefaults(FileConfiguration c) {
        org.bukkit.configuration.Configuration defs = c.getDefaults();
        if (defs == null) return;
        boolean changed = false;
        for (String key : defs.getKeys(true)) {
            if (defs.isConfigurationSection(key) || c.isSet(key)) continue;
            c.set(key, defs.get(key));
            java.util.List<String> comments = defs.getComments(key);
            if (!comments.isEmpty()) c.setComments(key, comments);
            changed = true;
        }
        if (changed) plugin.saveConfig();
    }
}
