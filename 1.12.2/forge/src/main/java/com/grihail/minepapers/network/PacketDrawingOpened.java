package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;

import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Сервер -> клиент: рисовать на картине entityId можно — открыть редактор рисунка. maxImageMb — лимит веса файла на сервере (ModConfig.maxImageMb): документ и запечённая картинка уходят как выложенные картинки. */
public class PacketDrawingOpened implements IMessage {

    private int entityId;
    private int maxImageMb;

    public PacketDrawingOpened() {}

    public PacketDrawingOpened(int entityId, int maxImageMb) {
        this.entityId = entityId;
        this.maxImageMb = maxImageMb;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        maxImageMb = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeInt(maxImageMb);
    }

    public static class Handler implements IMessageHandler<PacketDrawingOpened, IMessage> {
        @Override
        public IMessage onMessage(PacketDrawingOpened msg, MessageContext ctx) {
            MinePapers.proxy.onDrawingOpened(msg.entityId, msg.maxImageMb);
            return null;
        }
    }
}
