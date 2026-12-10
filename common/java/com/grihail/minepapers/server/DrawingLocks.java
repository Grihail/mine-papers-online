package com.grihail.minepapers.server;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.grihail.minepapers.ModConfig;

/** Кто сейчас рисует на картине (ModConfig.exclusiveDrawing): UUID картины -> UUID игрока. Игрок держит одну картину за раз; замок снимается при закрытии редактора, выходе игрока и выгрузке мира. Версия передаёт online: ник игрока в игре по UUID или null, если его нет. Только серверный поток. */
public final class DrawingLocks {

    private static final Map<UUID, UUID> LOCKS = new HashMap<UUID, UUID>();

    private DrawingLocks() {}

    /** Занять картину для игрока. null — получилось (или рисовать можно вместе); иначе — ник того, кто рисует на ней сейчас. */
    public static String lock(UUID picture, UUID player, Function<UUID, String> online) {
        if (!ModConfig.exclusiveDrawing) return null;
        UUID other = drawer(picture, online);
        if (other != null && !other.equals(player)) return online.apply(other);
        release(player);
        LOCKS.put(picture, player);
        return null;
    }

    /** Может ли игрок сохранить рисунок: картину не занял другой игрок. */
    public static boolean mayDraw(UUID picture, UUID player, Function<UUID, String> online) {
        UUID other = ModConfig.exclusiveDrawing ? drawer(picture, online) : null;
        return other == null || other.equals(player);
    }

    /** Тот, кто рисует на картине (null — никто или он уже не в игре). */
    private static UUID drawer(UUID picture, Function<UUID, String> online) {
        UUID id = LOCKS.get(picture);
        if (id == null) return null;
        if (online.apply(id) == null) {
            LOCKS.remove(picture);
            return null;
        }
        return id;
    }

    /** Игрок закрыл редактор или вышел. */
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
