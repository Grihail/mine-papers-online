package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.picture.PictureSettings;
import com.grihail.minepapers.server.DrawingLocks;
import com.grihail.minepapers.server.ImageStore;
import com.grihail.minepapers.server.ServerImages;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Клиент -> сервер: рисунок картины entityId сохранён — SHA-1 документа и запечённой картинки (PictureSettings.drawing, 40 байт) или пусто — убрать рисунок; null — пакет испорчен. Сервер просит недостающие файлы (ImageStore.offerDrawing) (замок рисования снимает закрытие редактора, PacketCloseDrawing). */
public record PacketSaveDrawing(int entityId, byte[] drawing) implements ModPacket {

    public static final ResourceLocation ID = MinePapers.id("save_drawing");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeByte(drawing.length);
        buf.writeBytes(drawing);
    }

    public static PacketSaveDrawing read(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int n = buf.readUnsignedByte();
        if ((n != 0 && n != PictureSettings.DRAWING_BYTES) || n > buf.readableBytes()) {
            buf.skipBytes(buf.readableBytes());
            return new PacketSaveDrawing(entityId, null);
        }
        byte[] drawing = new byte[n];
        buf.readBytes(drawing);
        return new PacketSaveDrawing(entityId, drawing);
    }

    /** Применить пакет от игрока player (в серверном потоке). */
    public static void apply(ServerPlayer player, PacketSaveDrawing msg) {
        EntityPicture picture = ServerImages.pictureById(player.level(), msg.entityId);
        if (msg.drawing != null && picture != null && ServerImages.canChange(player, picture)
            && DrawingLocks.mayDraw(picture.getUUID(), player.getUUID(), ServerImages::onlineName)) {
            ImageStore.offerDrawing(player.getUUID(), player, player.level().dimension(), msg.entityId, msg.drawing);
        }
    }
}
