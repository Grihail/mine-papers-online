package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.server.DrawingLocks;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Клиент -> сервер: редактор рисунка закрыт без сохранения — снять замок рисования (DrawingLocks). */
public record PacketCloseDrawing(int entityId) implements ModPacket {

    public static final ResourceLocation ID = MinePapers.id("close_drawing");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
    }

    public static PacketCloseDrawing read(FriendlyByteBuf buf) {
        return new PacketCloseDrawing(buf.readVarInt());
    }

    /** Применить пакет от игрока player (в серверном потоке). */
    public static void apply(ServerPlayer player, PacketCloseDrawing msg) {
        DrawingLocks.release(player.getUUID());
    }
}
