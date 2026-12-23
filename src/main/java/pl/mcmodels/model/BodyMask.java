package pl.mcmodels.model;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ukrywa zwykle ciala graczy z modelem tylko u wybranych widzow, poprawiajac pakiety w drodze do nich.
 *
 * <p>Postac zostaje w grze widza jako niewidzialna: mozna ja uderzyc, popchnac i kliknac, slychac jej obrazenia
 * i widac na niej ogien, a zamiast niej rysowany jest model. Poprawiany jest kazdy pakiet z danymi postaci, wiec
 * jej cialo nie miga nawet na chwile przy kucaniu, sprincie, teleportacji czy odrodzeniu.</p>
 */
final class BodyMask {
    private static final String NAME = "mcmodels_body_mask";
    private static final byte INVISIBLE = 0x20, GLOWING = 0x40;

    private static boolean ready, failed;
    private static Class<?> dataPacket, equipmentPacket, bundlePacket, teamPacket;
    private static Constructor<?> newData, newEquipment, newBundle, newTeam, newTeamParams;
    private static Method dataId, dataItems, valueId, valueGet, newValue, bundleParts, equipmentId, equipmentSlots, pairFirst, pairOf, teamName, teamPlayers, teamParams;
    private static Method getHandle, getEntityData, dataGet, send;
    private static Method[] teamFields;
    private static Field connection, netConnection, channelField, teamMethod;
    private static Object flagsKey, arrowsKey, stingersKey, emptyStack;
    private static int flagsId, arrowsId, stingersId;

    private final Map<UUID, Filter> filters = new ConcurrentHashMap<>();

    /** Filtr jednego widza. */
    private static final class Filter extends ChannelDuplexHandler {
        final int self;
        final Channel channel;
        final Set<Integer> bodies = ConcurrentHashMap.newKeySet();
        /** Ostatnie prawdziwe flagi ukrytych postaci (pakiet bez flag tez musi je zawierac). */
        final Map<Integer, Byte> flags = new ConcurrentHashMap<>();
        volatile boolean noGhosts;

        Filter(int self, Channel channel) {
            this.self = self;
            this.channel = channel;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            Object out = msg;
            if (!bodies.isEmpty() || noGhosts) {
                try {
                    out = filter(msg);
                } catch (Throwable t) {
                    if (!failed) {
                        failed = true;
                        org.bukkit.Bukkit.getLogger().warning("[McModels] Nie mozna poprawic pakietu postaci: " + t);
                    }
                }
            }
            super.write(ctx, out, promise);
        }

        private Object filter(Object msg) throws Exception {
            Class<?> c = msg.getClass();
            if (c == dataPacket) return data(msg);
            if (c == equipmentPacket) return equipment(msg);
            if (c == teamPacket) return noGhosts ? team(msg) : msg;
            if (c != bundlePacket) return msg;
            List<Object> parts = new ArrayList<>();
            boolean changed = false;
            for (Object p : (Iterable<?>) bundleParts.invoke(msg)) {
                Object q = filter(p);
                changed |= q != p;
                parts.add(q);
            }
            return changed ? newBundle.newInstance(parts) : msg;
        }

        private Object data(Object msg) throws Exception {
            int id = (Integer) dataId.invoke(msg);
            if (!bodies.contains(id)) return msg;
            List<Object> out = new ArrayList<>();
            byte now = flags.getOrDefault(id, (byte) 0);
            for (Object v : (List<?>) dataItems.invoke(msg)) {
                int key = (Integer) valueId.invoke(v);
                if (key == flagsId) now = (Byte) valueGet.invoke(v);
                else if (key != arrowsId && key != stingersId) out.add(v);
            }
            flags.put(id, now);
            out.add(newValue.invoke(null, flagsKey, (byte) ((now | INVISIBLE) & ~GLOWING)));
            // strzaly wbite w niewidzialne cialo wisialyby w powietrzu
            out.add(newValue.invoke(null, arrowsKey, 0));
            out.add(newValue.invoke(null, stingersKey, 0));
            return newData.newInstance(id, out);
        }

        private Object equipment(Object msg) throws Exception {
            int id = (Integer) equipmentId.invoke(msg);
            // wlasny ekwipunek gracza podmienia osobno PlayerDisplayManager.syncOwnArmor
            if (id == self || !bodies.contains(id)) return msg;
            List<Object> out = new ArrayList<>();
            for (Object p : (List<?>) equipmentSlots.invoke(msg)) out.add(pairOf.invoke(null, pairFirst.invoke(p), emptyStack));
            return newEquipment.newInstance(id, out);
        }

        /** Bez tego gra rysuje niewidzialnych z tej samej druzyny (i samego gracza) jako polprzezroczyste ciala. */
        private Object team(Object msg) throws Exception {
            Optional<?> params = (Optional<?>) teamParams.invoke(msg);
            if (params.isEmpty()) return msg;
            Object[] v = new Object[teamFields.length];
            for (int i = 0; i < v.length; i++) v[i] = teamFields[i].invoke(params.get());
            byte options = (Byte) v[v.length - 1];
            if ((options & 2) == 0) return msg;
            v[v.length - 1] = (byte) (options & ~2);
            return newTeam.newInstance(teamName.invoke(msg), teamMethod.getInt(msg), Optional.of(newTeamParams.newInstance(v)), teamPlayers.invoke(msg));
        }
    }

    /** Czy filtr dziala u tego widza (jesli nie, trzeba uzyc ukrywania z Bukkita). */
    boolean works(Player viewer) {
        return filter(viewer) != null && !failed;
    }

    private Filter filter(Player viewer) {
        Filter f = filters.get(viewer.getUniqueId());
        if (f != null && f.channel.isOpen()) return f;
        if (failed) return null;
        try {
            Object handle = init(viewer);
            Object listener = connection.get(handle);
            if (listener == null) return null;
            Channel ch = (Channel) channelField.get(netConnection.get(listener));
            Filter made = new Filter(viewer.getEntityId(), ch);
            if (ch.pipeline().get(NAME) != null) ch.pipeline().remove(NAME);
            ch.pipeline().addBefore("packet_handler", NAME, made);
            filters.put(viewer.getUniqueId(), made);
            return made;
        } catch (Throwable t) {
            failed = true;
            org.bukkit.Bukkit.getLogger().warning("[McModels] Nie mozna podpiac sie pod polaczenie gracza (" + t + ") - uzywam prostszego ukrywania postaci.");
            return null;
        }
    }

    boolean isHidden(Player viewer, int entityId) {
        Filter f = filters.get(viewer.getUniqueId());
        return f != null && f.bodies.contains(entityId);
    }

    /** Ukrywa albo pokazuje widzowi zwykle cialo gracza. */
    void hide(Player viewer, Player target, boolean hide) {
        Filter f = hide ? filter(viewer) : filters.get(viewer.getUniqueId());
        if (f == null) return;
        int id = target.getEntityId();
        if (hide ? !f.bodies.add(id) : !f.bodies.remove(id)) return;
        f.flags.remove(id);
        boolean ghosts = !f.bodies.isEmpty();
        if (ghosts != f.noGhosts) {
            f.noGhosts = ghosts;
            resendTeam(viewer);
        }
        try {
            Object handle = init(target);
            Object entityData = getEntityData.invoke(handle);
            List<Object> out = new ArrayList<>();
            out.add(newValue.invoke(null, flagsKey, dataGet.invoke(entityData, flagsKey)));
            out.add(newValue.invoke(null, arrowsKey, dataGet.invoke(entityData, arrowsKey)));
            out.add(newValue.invoke(null, stingersKey, dataGet.invoke(entityData, stingersKey)));
            send.invoke(connection.get(getHandle.invoke(viewer)), newData.newInstance(id, out));
        } catch (Throwable t) {
            failed = true;
        }
        if (!viewer.equals(target)) {
            Map<org.bukkit.inventory.EquipmentSlot, org.bukkit.inventory.ItemStack> worn = new java.util.EnumMap<>(org.bukkit.inventory.EquipmentSlot.class);
            for (org.bukkit.inventory.EquipmentSlot s : new org.bukkit.inventory.EquipmentSlot[]{org.bukkit.inventory.EquipmentSlot.HAND,
                    org.bukkit.inventory.EquipmentSlot.OFF_HAND, org.bukkit.inventory.EquipmentSlot.HEAD, org.bukkit.inventory.EquipmentSlot.CHEST,
                    org.bukkit.inventory.EquipmentSlot.LEGS, org.bukkit.inventory.EquipmentSlot.FEET}) {
                worn.put(s, target.getInventory().getItem(s));
            }
            viewer.sendEquipmentChange(target, worn);
        }
    }

    private static void resendTeam(Player viewer) {
        Team t = viewer.getScoreboard().getEntryTeam(viewer.getName());
        // ponowne ustawienie tej samej wartosci wysyla druzyne jeszcze raz
        if (t != null && t.canSeeFriendlyInvisibles()) t.setCanSeeFriendlyInvisibles(true);
    }

    /** Gracz wyszedl: jego postac znika ze wszystkich filtrow. */
    void forget(Player player) {
        filters.remove(player.getUniqueId());
        for (Filter f : filters.values()) {
            f.bodies.remove(player.getEntityId());
            f.flags.remove(player.getEntityId());
        }
    }

    /** Odpina filtry (wylaczenie pluginu); wczesniej trzeba pokazac ukryte postacie. */
    void close() {
        for (Filter f : filters.values()) {
            try {
                f.channel.eventLoop().execute(() -> {
                    if (f.channel.pipeline().get(NAME) == f) f.channel.pipeline().remove(NAME);
                });
            } catch (Throwable ignored) {
            }
        }
        filters.clear();
    }

    private static Object init(Player p) throws Exception {
        if (getHandle == null) getHandle = p.getClass().getMethod("getHandle");
        Object handle = getHandle.invoke(p);
        if (ready) return handle;
        ClassLoader cl = handle.getClass().getClassLoader();
        String net = "net.minecraft.network.protocol.game.";
        dataPacket = cl.loadClass(net + "ClientboundSetEntityDataPacket");
        newData = dataPacket.getConstructor(int.class, List.class);
        dataId = dataPacket.getMethod("id");
        dataItems = dataPacket.getMethod("packedItems");
        Class<?> value = cl.loadClass("net.minecraft.network.syncher.SynchedEntityData$DataValue");
        Class<?> accessor = cl.loadClass("net.minecraft.network.syncher.EntityDataAccessor");
        valueId = value.getMethod("id");
        valueGet = value.getMethod("value");
        newValue = value.getMethod("create", accessor, Object.class);
        Method accessorId = accessor.getMethod("id");
        Class<?> entity = cl.loadClass("net.minecraft.world.entity.Entity"), living = cl.loadClass("net.minecraft.world.entity.LivingEntity");
        flagsKey = constant(entity, "DATA_SHARED_FLAGS_ID");
        arrowsKey = constant(living, "DATA_ARROW_COUNT_ID");
        stingersKey = constant(living, "DATA_STINGER_COUNT_ID");
        flagsId = (Integer) accessorId.invoke(flagsKey);
        arrowsId = (Integer) accessorId.invoke(arrowsKey);
        stingersId = (Integer) accessorId.invoke(stingersKey);
        getEntityData = entity.getMethod("getEntityData");
        dataGet = getEntityData.getReturnType().getMethod("get", accessor);
        equipmentPacket = cl.loadClass(net + "ClientboundSetEquipmentPacket");
        newEquipment = equipmentPacket.getConstructor(int.class, List.class);
        equipmentId = equipmentPacket.getMethod("getEntity");
        equipmentSlots = equipmentPacket.getMethod("getSlots");
        Class<?> pair = cl.loadClass("com.mojang.datafixers.util.Pair");
        pairFirst = pair.getMethod("getFirst");
        pairOf = pair.getMethod("of", Object.class, Object.class);
        emptyStack = constant(cl.loadClass("net.minecraft.world.item.ItemStack"), "EMPTY");
        bundlePacket = cl.loadClass(net + "ClientboundBundlePacket");
        newBundle = bundlePacket.getConstructor(Iterable.class);
        bundleParts = bundlePacket.getMethod("subPackets");
        teamPacket = cl.loadClass(net + "ClientboundSetPlayerTeamPacket");
        newTeam = teamPacket.getDeclaredConstructor(String.class, int.class, Optional.class, java.util.Collection.class);
        newTeam.setAccessible(true);
        teamName = teamPacket.getMethod("getName");
        teamPlayers = teamPacket.getMethod("getPlayers");
        teamParams = teamPacket.getMethod("getParameters");
        teamMethod = teamPacket.getDeclaredField("method");
        teamMethod.setAccessible(true);
        Class<?> params = cl.loadClass(net + "ClientboundSetPlayerTeamPacket$Parameters");
        java.lang.reflect.RecordComponent[] rc = params.getRecordComponents();
        Class<?>[] types = new Class<?>[rc.length];
        teamFields = new Method[rc.length];
        for (int i = 0; i < rc.length; i++) {
            types[i] = rc[i].getType();
            teamFields[i] = rc[i].getAccessor();
        }
        newTeamParams = params.getConstructor(types);
        connection = cl.loadClass("net.minecraft.server.level.ServerPlayer").getField("connection");
        netConnection = connection.getType().getField("connection");
        channelField = netConnection.getType().getField("channel");
        send = connection.getType().getMethod("send", cl.loadClass("net.minecraft.network.protocol.Packet"));
        ready = true;
        return handle;
    }

    private static Object constant(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }
}
