package com.grihail.minepapers.server;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.picture.EntityPicture;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.FMLCommonHandler;

/** Кто сейчас рисует на картине (ModConfig.exclusiveDrawing): UUID картины -> UUID игрока. Игрок держит одну картину за раз; замок снимается при сохранении и закрытии редактора, выходе игрока и выгрузке мира. Только серверный поток. */
public final class DrawingLocks {

    private static final Map<UUID, UUID> LOCKS = new HashMap<UUID, UUID>();

    private DrawingLocks() {}

    /** Занять картину для игрока. null — получилось (или рисовать можно вместе); иначе — ник того, кто рисует на ней сейчас. */
    public static String lock(EntityPicture picture, EntityPlayerMP player) {
        if (!ModConfig.exclusiveDrawing) return null;
        EntityPlayerMP other = drawer(picture);
        if (other != null && !other.getUniqueID().equals(player.getUniqueID())) return other.getName();
        release(player.getUniqueID());
        LOCKS.put(picture.getUniqueID(), player.getUniqueID());
        return null;
    }

    /** Может ли игрок сохранить рисунок: картину не занял другой игрок. */
    public static boolean mayDraw(EntityPicture picture, EntityPlayerMP player) {
        EntityPlayerMP other = ModConfig.exclusiveDrawing ? drawer(picture) : null;
        return other == null || other.getUniqueID().equals(player.getUniqueID());
    }

    /** Тот, кто рисует на картине (null — никто или он уже не в игре). */
    private static EntityPlayerMP drawer(EntityPicture picture) {
        UUID id = LOCKS.get(picture.getUniqueID());
        if (id == null) return null;
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        EntityPlayerMP player = server != null ? server.getPlayerList().getPlayerByUUID(id) : null;
        if (player == null) LOCKS.remove(picture.getUniqueID());
        return player;
    }

    /** Игрок закрыл редактор, сохранил рисунок или вышел. */
    public static void release(UUID player) {
        for (Iterator<UUID> it = LOCKS.values().iterator(); it.hasNext();) {
            if (it.next().equals(player)) it.remove();
        }
    }

    /** Мир выгружен. */
    public static void reset() {
        LOCKS.clear();
    }
}
