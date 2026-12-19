package pl.mcmodels.catalog;

import org.bukkit.permissions.Permissible;
import org.bukkit.profile.PlayerTextures;

import java.util.UUID;

/** Skorka postaci (64x64 PNG). Zrodla jak w {@link CatalogModel}. */
public final class Skin {
    public final String id;
    public String name;
    public String description;
    public final boolean builtin;
    /** Wlasciciel prywatnej skorki; null = skorka publiczna. */
    public UUID owner;
    /** Gracz, ktory wgral skorke (zostaje po udostepnieniu). */
    public UUID author;
    /** Nazwa pliku w folderze import/ (skorki serwerowe). */
    public String importFile;
    /** Opcjonalne uprawnienie wymagane do uzycia skorki (tylko skorki serwerowe). */
    public String permission;
    public byte[] png;
    public PlayerTextures.SkinModel model;
    /** Wizualizacja skorki w paczce zasobow (generowana z PNG, jak model 3D). */
    public CatalogModel visual;

    public Skin(String id, String name, String description, boolean builtin, UUID owner, byte[] png, PlayerTextures.SkinModel model) {
        this.id = id;
        this.name = name;
        this.description = description == null ? "" : description;
        this.builtin = builtin;
        this.owner = owner;
        this.author = owner;
        this.png = png;
        this.model = model == null ? PlayerTextures.SkinModel.CLASSIC : model;
    }

    public boolean isPublic() {
        return builtin || owner == null;
    }

    public boolean isUploaded() {
        return !builtin && importFile == null;
    }

    public boolean usableBy(UUID player, Permissible perms) {
        if (!isPublic() && !owner.equals(player)) return false;
        if (permission != null && !permission.isEmpty()) return perms != null && perms.hasPermission(permission);
        return true;
    }

    public String path() {
        return "/skins/" + id + ".png";
    }
}
