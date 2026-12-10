package com.grihail.minepapers.network;

import com.grihail.minepapers.MinePapers;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** Сервер -> клиент: рисовать на картине entityId можно — открыть редактор рисунка (CommonProxy.onDrawingOpened). maxImageMb — лимит веса файла на сервере (ModConfig.maxImageMb): документ и запечённая картинка уходят как выложенные картинки. */
public record PacketDrawingOpened(int entityId, int maxImageMb) implements ModPacket {

    public static final ResourceLocation ID = MinePapers.id("drawing_opened");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(maxImageMb);
    }

    public static PacketDrawingOpened read(FriendlyByteBuf buf) {
        return new PacketDrawingOpened(buf.readVarInt(), buf.readVarInt());
    }
}
