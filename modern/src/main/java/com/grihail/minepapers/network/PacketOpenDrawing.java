package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.server.DrawingLocks;
import com.grihail.minepapers.server.ServerImages;

import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Клиент -> сервер: игрок кликнул по картине кистью — открыть редактор рисунка. Права те же, что у окна настроек (ServerImages.canChange); в ответ — PacketDrawingOpened или сообщение в чат, почему нельзя. */
public record PacketOpenDrawing(int entityId) implements ModPacket {

    public static final ResourceLocation ID = MinePapers.id("open_drawing");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
    }

    public static PacketOpenDrawing read(FriendlyByteBuf buf) {
        return new PacketOpenDrawing(buf.readVarInt());
    }

    /** Применить пакет от игрока player (в серверном потоке). */
    public static void apply(ServerPlayer player, PacketOpenDrawing msg) {
        EntityPicture picture = ServerImages.pictureById(player.level(), msg.entityId);
        if (picture == null || !ServerImages.canEdit(player, picture)) return;
        if (!picture.frame.mayEdit(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("minepapers.chat.drawingPrivate", picture.frame.ownerName).withStyle(ChatFormatting.YELLOW));
            return;
        }
        String other = DrawingLocks.lock(picture.getUUID(), player.getUUID(), ServerImages::onlineName);
        if (other != null) {
            player.sendSystemMessage(Component.translatable("minepapers.chat.drawingBusy", other).withStyle(ChatFormatting.YELLOW));
            return;
        }
        MinePapers.platform.sendToPlayer(player, new PacketDrawingOpened(msg.entityId, ModConfig.maxImageMb));
    }
}
