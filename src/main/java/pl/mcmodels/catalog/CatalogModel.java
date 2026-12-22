package pl.mcmodels.catalog;

import org.bukkit.Material;
import org.bukkit.permissions.Permissible;

import java.util.UUID;

/**
 * Model 3D w katalogu. Zrodla:
 * <ul>
 *     <li>wbudowany w plugin ({@link #builtin}),</li>
 *     <li>serwerowy - plik .bbmodel wrzucony przez administratora do folderu {@code import/} ({@link #importFile}),</li>
 *     <li>wgrany przez gracza - prywatny ({@link #owner} = gracz) albo udostepniony wszystkim ({@link #owner} = null).</li>
 * </ul>
 */
public final class CatalogModel {
    public final String id;
    public String name;
    public String description;
    public ModelSpec spec;
    public final boolean builtin;
    /** Wlasciciel prywatnego modelu; null = model publiczny (dostepny dla wszystkich). */
    public UUID owner;
    /** Gracz, ktory wgral model (zostaje po udostepnieniu); null dla modeli wbudowanych i serwerowych. */
    public UUID author;
    /** Nazwa pliku w folderze import/, z ktorego pochodzi model serwerowy; null dla pozostalych. */
    public String importFile;
    /** Tworca modelu z zewnatrz i licencja (np. "@polyjo, CC BY 4.0"); null dla wlasnych modeli pluginu. */
    public String credit;
    /** Opcjonalne uprawnienie wymagane do uzycia modelu (tylko modele serwerowe). */
    public String permission;

    public CatalogModel(String id, String name, String description, ModelSpec spec, boolean builtin, UUID owner) {
        this.id = id;
        this.name = name;
        this.description = description == null ? "" : description;
        this.spec = spec;
        this.builtin = builtin;
        this.owner = owner;
        this.author = owner;
    }

    /** Model dostepny dla wszystkich graczy (wbudowany, serwerowy lub udostepniony). */
    public boolean isPublic() {
        return builtin || owner == null;
    }

    /** Model wgrany przez gracza (prywatny lub udostepniony) - mozna go usunac lub udostepnic. */
    public boolean isUploaded() {
        return !builtin && importFile == null;
    }

    /** Czy gracz moze wybrac ten model. */
    public boolean usableBy(UUID player, Permissible perms) {
        if (!isPublic() && !owner.equals(player)) return false;
        if (permission != null && !permission.isEmpty()) return perms != null && perms.hasPermission(permission);
        return true;
    }

    /** Ikona w menu, gdy gracz nie ma jeszcze wczytanej paczki zasobow. */
    public Material fallbackIcon() {
        Material[] pool = {Material.ARMOR_STAND, Material.NETHERITE_INGOT, Material.PRISMARINE_SHARD, Material.ECHO_SHARD,
                Material.AMETHYST_SHARD, Material.FIREWORK_STAR, Material.HEART_OF_THE_SEA, Material.NETHER_STAR};
        int h = Math.floorMod(id.hashCode(), pool.length);
        return pool[h];
    }
}
