package pl.mcmodels.model;

import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Ukrywa graczowi jego wlasne cialo (tylko po stronie klienta gracza) na czas, gdy widzi swoj model 3D.
 * Paper nie pozwala uzyc hideEntity gracza na nim samym, wiec wysylamy pakiet danych encji
 * z ustawiona flaga niewidocznosci wylacznie do klienta tego gracza. Stan na serwerze sie nie zmienia.
 */
final class NmsSelfHider {
    private static boolean failed;
    private static Field flagsAccessorField;
    private static Method idMethod;
    private static Method dataValueIdMethod;
    private static Method valueMethod;
    private static Method createValue;
    private static Constructor<?> packetCtor;
    private static Method getEntityData;
    private static Field connectionField;
    private static Method sendMethod;

    private NmsSelfHider() {}

    static void setInvisible(Player player, boolean invisible) {
        if (failed) return;
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            ClassLoader cl = handle.getClass().getClassLoader();
            init(cl);
            Object accessor = flagsAccessorField.get(null);
            int accessorId = (Integer) idMethod.invoke(accessor);
            Object entityData = getEntityData.invoke(handle);
            List<?> current = (List<?>) entityData.getClass().getMethod("getNonDefaultValues").invoke(entityData);
            byte flags = 0;
            List<Object> out = new ArrayList<>();
            for (Object dv : current) {
                int id = (Integer) dataValueIdMethod.invoke(dv);
                if (id == accessorId) {
                    flags = (Byte) valueMethod.invoke(dv);
                } else {
                    out.add(dv);
                }
            }
            if (invisible) flags = (byte) (flags | 0x20);
            else flags = (byte) (flags & ~0x20);
            out.add(createValue.invoke(null, accessor, flags));
            Object packet = packetCtor.newInstance(player.getEntityId(), out);
            Object connection = connectionField.get(handle);
            sendMethod.invoke(connection, packet);
        } catch (Throwable t) {
            failed = true;
            org.bukkit.Bukkit.getLogger().warning("[McModels] Nie mozna ukryc wlasnego ciala gracza (refleksja NMS): " + t);
        }
    }

    /**
     * Aktualne flagi encji gracza na serwerze (bajt DATA_SHARED_FLAGS_ID) albo -1.
     * Serwer rozsyla je przy kazdej zmianie (kucanie, sprint, plywanie, ogien, szybowanie),
     * co nadpisuje u klienta wyslana wczesniej flage niewidocznosci.
     */
    static int sharedFlags(Player player) {
        if (failed) return -1;
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            init(handle.getClass().getClassLoader());
            Object entityData = getEntityData.invoke(handle);
            if (getValue == null) getValue = entityData.getClass().getMethod("get", flagsAccessorField.getType());
            return ((Byte) getValue.invoke(entityData, flagsAccessorField.get(null))) & 0xFF;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static Method getValue;

    private static boolean mountFailed;
    private static Object passengersCodec;
    private static Method decode;
    private static Constructor<?> bufCtor;
    private static Method writeVarInt, writeVarIntArray;

    /**
     * Mowi klientowi gracza, ze encja jedzie na jego postaci (na serwerze nic sie nie zmienia). Klient przesuwa ja wtedy
     * razem z postacia, bez opoznienia sieci. Prawdziwi pasazerowie gracza zostaja na liscie.
     */
    static void mount(Player player, org.bukkit.entity.Entity rider) {
        if (mountFailed || failed) return;
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            ClassLoader cl = handle.getClass().getClassLoader();
            init(cl);
            if (passengersCodec == null) {
                Class<?> buf = cl.loadClass("net.minecraft.network.FriendlyByteBuf");
                bufCtor = buf.getConstructor(cl.loadClass("io.netty.buffer.ByteBuf"));
                writeVarInt = buf.getMethod("writeVarInt", int.class);
                writeVarIntArray = buf.getMethod("writeVarIntArray", int[].class);
                decode = cl.loadClass("net.minecraft.network.codec.StreamDecoder").getMethod("decode", Object.class);
                passengersCodec = cl.loadClass("net.minecraft.network.protocol.game.ClientboundSetPassengersPacket").getField("STREAM_CODEC").get(null);
            }
            List<org.bukkit.entity.Entity> real = player.getPassengers();
            int[] ids = new int[real.size() + 1];
            for (int i = 0; i < real.size(); i++) ids[i] = real.get(i).getEntityId();
            ids[real.size()] = rider.getEntityId();
            Object raw = cl.loadClass("io.netty.buffer.Unpooled").getMethod("buffer").invoke(null);
            Object buf = bufCtor.newInstance(raw);
            writeVarInt.invoke(buf, player.getEntityId());
            writeVarIntArray.invoke(buf, (Object) ids);
            sendMethod.invoke(connectionField.get(handle), decode.invoke(passengersCodec, buf));
        } catch (Throwable t) {
            mountFailed = true;
            org.bukkit.Bukkit.getLogger().warning("[McModels] Nie mozna zwiazac modelu z postacia u wlasciciela (refleksja NMS): " + t);
        }
    }

    private static void init(ClassLoader cl) throws Exception {
        if (flagsAccessorField != null) return;
        Class<?> entityCls = cl.loadClass("net.minecraft.world.entity.Entity");
        Field f = null;
        Class<?> c = entityCls;
        while (c != null && f == null) {
            try {
                Field cand = c.getDeclaredField("DATA_SHARED_FLAGS_ID");
                cand.setAccessible(true);
                f = cand;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        if (f == null) throw new NoSuchFieldException("DATA_SHARED_FLAGS_ID");
        flagsAccessorField = f;
        Class<?> accessorCls = cl.loadClass("net.minecraft.network.syncher.EntityDataAccessor");
        idMethod = accessorCls.getMethod("id");
        Class<?> dataValueCls = cl.loadClass("net.minecraft.network.syncher.SynchedEntityData$DataValue");
        dataValueIdMethod = dataValueCls.getMethod("id");
        valueMethod = dataValueCls.getMethod("value");
        createValue = dataValueCls.getMethod("create", accessorCls, Object.class);
        Class<?> packetCls = cl.loadClass("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket");
        packetCtor = packetCls.getConstructor(int.class, List.class);
        getEntityData = entityCls.getMethod("getEntityData");
        connectionField = cl.loadClass("net.minecraft.server.level.ServerPlayer").getField("connection");
        Class<?> packetBase = cl.loadClass("net.minecraft.network.protocol.Packet");
        sendMethod = connectionField.getType().getMethod("send", packetBase);
        createValue.setAccessible(true);
        sendMethod.setAccessible(true);
        connectionField.setAccessible(true);
    }
}
