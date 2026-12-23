package pl.mcmodels.model;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import pl.mcmodels.catalog.ModelSpec.ArmorPiece;
import pl.mcmodels.pack.ArmorPack;

/** Odczyt wygladu zbroi z przedmiotow gracza i przedmioty do jej rysowania na modelu. */
@SuppressWarnings("UnstableApiUsage")
final class ArmorItems {
    static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** Wyglad zbroi w jednym slocie. */
    /** @param trim wzor ozdoby albo null */
    record Look(String material, int color, boolean glint, String trim, int trimColor) {}

    private ArmorItems() {}

    static ItemStack worn(Player p, int slot) {
        return p.getInventory().getItem(SLOTS[slot]);
    }

    /** Wyglad zbroi rysowanej na modelu albo null (pusty slot, glowa, nieznana zbroja z innej paczki). */
    static Look look(ItemStack stack, int slot) {
        if (stack == null || stack.getType().isAir()) return null;
        Equippable eq = stack.getData(DataComponentTypes.EQUIPPABLE);
        if (eq == null || eq.slot() != SLOTS[slot] || eq.assetId() == null) return null;
        Key asset = eq.assetId();
        if (!asset.namespace().equals(Key.MINECRAFT_NAMESPACE)) return null;
        if (!ArmorPack.MATERIALS.contains(asset.value()) && !(slot == 1 && asset.value().equals(ArmorPack.ELYTRA))) return null;
        int color = 0;
        if (asset.value().equals("leather")) {
            DyedItemColor dye = stack.getData(DataComponentTypes.DYED_COLOR);
            color = dye == null ? ArmorPack.DEFAULT_LEATHER : dye.color().asRGB();
        }
        String trim = null;
        int trimColor = 0;
        io.papermc.paper.datacomponent.item.ItemArmorTrim worn = stack.getData(DataComponentTypes.TRIM);
        if (worn != null && !asset.value().equals(ArmorPack.ELYTRA)) {
            var access = io.papermc.paper.registry.RegistryAccess.registryAccess();
            var pattern = access.getRegistry(io.papermc.paper.registry.RegistryKey.TRIM_PATTERN).getKey(worn.armorTrim().getPattern());
            var material = access.getRegistry(io.papermc.paper.registry.RegistryKey.TRIM_MATERIAL).getKey(worn.armorTrim().getMaterial());
            if (pattern != null && pattern.getNamespace().equals("minecraft") && ArmorPack.TRIMS.contains(pattern.getKey())) {
                trim = pattern.getKey();
                trimColor = ArmorPack.trimColor(material == null ? "" : material.getKey(), asset.value());
            }
        }
        return new Look(asset.value(), color, stack.getItemMeta() != null && glint(stack), trim, trimColor);
    }

    /** Przedmiot, ktory gra kladzie na glowie zamiast rysowac jako helm. */
    static boolean isHat(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return false;
        Equippable eq = stack.getData(DataComponentTypes.EQUIPPABLE);
        return eq == null || eq.slot() != EquipmentSlot.HEAD || eq.assetId() == null;
    }

    static boolean isSkull(ItemStack stack) {
        return stack != null && (stack.getType().name().endsWith("_HEAD") || stack.getType().name().endsWith("_SKULL"));
    }

    private static boolean glint(ItemStack stack) {
        Boolean override = stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE);
        return override != null ? override : !stack.getEnchantments().isEmpty();
    }

    /** @param trim true = sama ozdoba, false = zbroja bez ozdoby */
    static ItemStack displayItem(NamespacedKey anyKey, Look look, ArmorPiece piece, boolean own, boolean trim) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.setData(DataComponentTypes.ITEM_MODEL, Key.key(anyKey.getNamespace(), ArmorPack.itemModel(trim ? "trim_" + look.trim() : look.material(), piece, own)));
        if (trim || look.material().equals("leather")) {
            int color = trim ? look.trimColor() : look.color();
            int rgb = own ? ArmorPack.ownLeatherColor(color) : color;
            stack.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(Color.fromRGB(rgb)));
        }
        if (look.glint()) stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    // --- zwykla zbroja u wlasciciela modelu: jego gra dostaje ten sam przedmiot, ale bez wygladu na postaci

    /**
     * Kopia zbroi, ktorej klient nie rysuje na postaci; w ekwipunku wyglada i dziala jak oryginal.
     * Wyglad musi istniec (pusty, z paczki): helm bez wygladu gra rysuje jako przedmiot na glowie.
     */
    static ItemStack hidden(NamespacedKey mark, ItemStack stack) {
        Equippable eq = stack.getData(DataComponentTypes.EQUIPPABLE);
        if (eq == null || eq.assetId() == null) return stack;
        ItemStack copy = stack.clone();
        String asset = eq.assetId().asString();
        copy.setData(DataComponentTypes.EQUIPPABLE, eq.toBuilder().assetId(ArmorPack.HIDDEN_ASSET).build());
        copy.editPersistentDataContainer(c -> c.set(mark, PersistentDataType.STRING, asset));
        return copy;
    }

    /** Przywraca oryginal z kopii {@link #hidden} (tryb kreatywny odsyla serwerowi cale przedmioty); null = to nie kopia. */
    static ItemStack restored(NamespacedKey mark, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return null;
        String asset = stack.getPersistentDataContainer().get(mark, PersistentDataType.STRING);
        if (asset == null) return null;
        ItemStack out = stack.clone();
        out.editPersistentDataContainer(c -> c.remove(mark));
        Equippable eq = out.getData(DataComponentTypes.EQUIPPABLE);
        if (eq != null) out.setData(DataComponentTypes.EQUIPPABLE, eq.toBuilder().assetId(Key.key(asset)).build());
        return out;
    }
}
