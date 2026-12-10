package com.grihail.minepapers.network;

import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.picture.PictureSettings;
import com.grihail.minepapers.server.DrawingLocks;
import com.grihail.minepapers.server.ImageStore;
import com.grihail.minepapers.server.ServerImages;

import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;

/** Клиент -> сервер: рисунок картины entityId сохранён — SHA-1 документа и запечённой картинки (PictureSettings.drawing, 40 байт) или пусто — убрать рисунок. Сервер просит недостающие файлы (ImageStore.offerDrawing) (замок рисования снимает закрытие редактора, PacketCloseDrawing). */
public class PacketSaveDrawing implements IMessage {

    private int entityId;
    /** null — пакет испорчен. */
    private byte[] drawing;

    public PacketSaveDrawing() {}

    public PacketSaveDrawing(int entityId, byte[] drawing) {
        this.entityId = entityId;
        this.drawing = drawing;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        int n = buf.readUnsignedByte();
        if ((n != 0 && n != PictureSettings.DRAWING_BYTES) || n > buf.readableBytes()) {
            buf.skipBytes(buf.readableBytes());
            return;
        }
        drawing = new byte[n];
        buf.readBytes(drawing);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeByte(drawing.length);
        buf.writeBytes(drawing);
    }

    public static void apply(EntityPlayerMP player, PacketSaveDrawing msg) {
        EntityPicture picture = ServerImages.pictureById(player.world, msg.entityId);
        if (msg.drawing != null && picture != null && ServerImages.canChange(player, picture) && DrawingLocks.mayDraw(picture.getUniqueID(), player.getUniqueID(), ServerImages::onlineName)) {
            ImageStore.offerDrawing(player.getUniqueID(), player, player.dimension, msg.entityId, msg.drawing);
        }
    }

    public static class Handler implements IMessageHandler<PacketSaveDrawing, IMessage> {
        @Override
        public IMessage onMessage(final PacketSaveDrawing msg, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().player;
            ServerImages.schedule(() -> apply(player, msg));
            return null;
        }
    }
}
