package com.grihail.minepapers.network;

import com.grihail.minepapers.server.DrawingLocks;
import com.grihail.minepapers.server.ServerImages;

import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;

/** Клиент -> сервер: редактор рисунка закрыт без сохранения — снять замок рисования (DrawingLocks). */
public class PacketCloseDrawing implements IMessage {

    private int entityId;

    public PacketCloseDrawing() {}

    public PacketCloseDrawing(int entityId) {
        this.entityId = entityId;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
    }

    public static class Handler implements IMessageHandler<PacketCloseDrawing, IMessage> {
        @Override
        public IMessage onMessage(final PacketCloseDrawing msg, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().player;
            ServerImages.schedule(() -> DrawingLocks.release(player.getUniqueID()));
            return null;
        }
    }
}
