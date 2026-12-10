package com.grihail.minepapers.client;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.network.PacketFileChunk;
import com.grihail.minepapers.network.PacketHashes;
import com.grihail.minepapers.network.PacketOfferFiles;
import com.grihail.minepapers.network.PacketSaveDrawing;

import net.minecraft.block.material.MapColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureUtil;

/** Клиент 1.12.2 для общего кода. Текстуры — номера текстур OpenGL (Integer). */
final class MinePapersClientHost extends ClientHost {

    @Override
    public File gameDir() {
        return Minecraft.getMinecraft().gameDir;
    }

    @Override
    public File picturesDir() {
        return MinePapers.picturesDir;
    }

    @Override
    public String userAgent() {
        return MinePapers.NAME + "/" + MinePapers.VERSION;
    }

    @Override
    public int[] mapColors() {
        int[] colors = new int[MapColor.COLORS.length];
        int n = 0;
        for (MapColor mc : MapColor.COLORS) {
            if (mc != null && mc.colorIndex != 0) colors[n++] = mc.colorValue; // 0 — "прозрачный" цвет воздуха
        }
        return Arrays.copyOf(colors, n);
    }

    @Override
    public boolean isConnected() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc.player != null && mc.getConnection() != null;
    }

    @Override
    public boolean isSingleplayerHost() {
        return Minecraft.getMinecraft().isIntegratedServerRunning();
    }

    @Override
    public String worldId() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getIntegratedServer() != null) return "local:" + mc.getIntegratedServer().getFolderName();
        return mc.getCurrentServerData() != null ? "server:" + mc.getCurrentServerData().serverIP : "unknown";
    }

    @Override
    public boolean isPaused() {
        return Minecraft.getMinecraft().isGamePaused();
    }

    @Override
    public Object uploadTexture(int[] argb, int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, width, height, argb, 0, width);
        int id = TextureUtil.glGenTextures();
        // blur = false: чёткие пиксели, как у карт и картин
        TextureUtil.uploadTextureImageAllocate(id, img, false, true);
        return id;
    }

    @Override
    public void releaseTexture(Object texture) {
        TextureUtil.deleteTexture((Integer) texture);
    }

    @Override
    public void sendOffer(int entityId, String origin, byte[] hashes) {
        MinePapers.network.sendToServer(new PacketOfferFiles(entityId, origin, hashes));
    }

    @Override
    public void sendRequest(byte[] hashes) {
        MinePapers.network.sendToServer(new PacketHashes.Request(hashes));
    }

    @Override
    public void sendUpload(byte[] hash, int total, int offset, byte[] data) {
        MinePapers.network.sendToServer(new PacketFileChunk.Upload(hash, total, offset, data, 0, data.length));
    }

    @Override
    public void sendDrawing(int entityId, byte[] drawing) {
        MinePapers.network.sendToServer(new PacketSaveDrawing(entityId, drawing));
    }
}
