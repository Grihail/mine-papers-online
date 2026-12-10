package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.server.DrawingLocks;
import com.grihail.minepapers.server.ServerImages;

import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;

/** Клиент -> сервер: игрок кликнул по картине кистью — открыть редактор рисунка. Права те же, что у окна настроек (ServerImages.canChange); в ответ — PacketDrawingOpened или сообщение в чат, почему нельзя. */
public class PacketOpenDrawing implements IMessage {

    private int entityId;

    public PacketOpenDrawing() {}

    public PacketOpenDrawing(int entityId) {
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

    public static void apply(EntityPlayerMP player, PacketOpenDrawing msg) {
        EntityPicture picture = ServerImages.pictureById(player.world, msg.entityId);
        if (picture == null || !ServerImages.canEdit(player, picture)) return;
        if (!picture.frame.mayEdit(player.getUniqueID())) {
            player.sendMessage(colored(new TextComponentTranslation("minepapers.chat.drawingPrivate", picture.frame.ownerName)));
            return;
        }
        String other = DrawingLocks.lock(picture.getUniqueID(), player.getUniqueID(), ServerImages::onlineName);
        if (other != null) {
            player.sendMessage(colored(new TextComponentTranslation("minepapers.chat.drawingBusy", other)));
            return;
        }
        MinePapers.network.sendTo(new PacketDrawingOpened(msg.entityId, ModConfig.maxImageMb), player);
    }

    private static ITextComponent colored(ITextComponent text) {
        text.getStyle().setColor(TextFormatting.YELLOW);
        return text;
    }

    public static class Handler implements IMessageHandler<PacketOpenDrawing, IMessage> {
        @Override
        public IMessage onMessage(final PacketOpenDrawing msg, MessageContext ctx) {
            final EntityPlayerMP player = ctx.getServerHandler().player;
            ServerImages.schedule(() -> apply(player, msg));
            return null;
        }
    }
}
