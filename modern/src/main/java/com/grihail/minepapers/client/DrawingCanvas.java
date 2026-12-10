package com.grihail.minepapers.client;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;

import com.grihail.minepapers.MinePapers;
import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Холст редактора рисунка: свои текстуры (плитками DynamicTexture), картина под рисунком и чтение её пикселей для пипетки. Вид, оверлеи и всё остальное — в общем DrawingView. */
final class DrawingCanvas extends DrawingView {

    /** Номер для имён текстур холста. */
    private static int textures;

    DrawingCanvas() {
        super(DrawingWidgets.PAINT);
    }

    @Override
    protected Texture newTexture() {
        return new Tiles();
    }

    @Override
    protected void drawPicture(Object texture, double x0, double y0, double x1, double y1, double u0, double v0, double u1, double v1, float opacity) {
        DrawingWidgets.PAINT.image((ResourceLocation) texture, x0, y0, x1, y1, u0, v0, u1, v1, opacity);
    }

    /** Текстура картины — DynamicTexture (ClientHost.uploadTexture), её пиксели остаются в памяти. */
    @Override
    protected int[] readPixels(Object texture, int w, int h) {
        NativeImage img = ((DynamicTexture) Minecraft.getInstance().getTextureManager().getTexture((ResourceLocation) texture)).getPixels();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) pixels[y * w + x] = argb(img, x, y);
        }
        return pixels;
    }

    private static int argb(NativeImage img, int x, int y) {
        //? if >=26.1 {
        /*return img.getPixel(x, y);
        *///?} else {
        // NativeImage хранит ABGR: меняем местами красный и синий.
        int c = img.getPixelRGBA(x, y);
        return (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16;
        //?}
    }

    private static void setArgb(NativeImage img, int x, int y, int c) {
        //? if >=26.1 {
        /*img.setPixel(x, y, c);
        *///?} else {
        img.setPixelRGBA(x, y, (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
        //?}
    }

    /** Текстура документа плитками TILE x TILE: правка заливает заново только задетые плитки (DynamicTexture заливается целиком). Пиксели чёткие — фильтрация DynamicTexture по умолчанию. */
    private static final class Tiles implements Texture {

        private static final int TILE = 256;

        private int w, h, cols, rows;
        private DynamicTexture[] tiles;
        private ResourceLocation[] ids;
        private int[] row = new int[TILE];

        @Override
        public boolean ensure(int w, int h) {
            if (tiles != null && this.w == w && this.h == h) return false;
            delete();
            this.w = w;
            this.h = h;
            cols = (w + TILE - 1) / TILE;
            rows = (h + TILE - 1) / TILE;
            tiles = new DynamicTexture[cols * rows];
            ids = new ResourceLocation[cols * rows];
            for (int i = 0; i < tiles.length; i++) {
                NativeImage img = new NativeImage(Math.min(TILE, w - i % cols * TILE), Math.min(TILE, h - i / cols * TILE), true);
                ResourceLocation id = MinePapers.id("drawing/" + ++textures);
                //? if >=26.1 {
                /*tiles[i] = new DynamicTexture(id::toString, img);
                *///?} else {
                tiles[i] = new DynamicTexture(img);
                //?}
                ids[i] = id;
                Minecraft.getInstance().getTextureManager().register(id, tiles[i]);
            }
            return true;
        }

        @Override
        public void upload(BufferedImage img, Rectangle r) {
            if (r.isEmpty()) return;
            for (int ty = r.y / TILE; ty <= (r.y + r.height - 1) / TILE; ty++) {
                for (int tx = r.x / TILE; tx <= (r.x + r.width - 1) / TILE; tx++) {
                    DynamicTexture tile = tiles[ty * cols + tx];
                    NativeImage px = tile.getPixels();
                    int x0 = Math.max(r.x, tx * TILE), x1 = Math.min(r.x + r.width, (tx + 1) * TILE);
                    int y0 = Math.max(r.y, ty * TILE), y1 = Math.min(r.y + r.height, (ty + 1) * TILE);
                    for (int y = y0; y < y1; y++) {
                        img.getRGB(x0, y, x1 - x0, 1, row, 0, x1 - x0);
                        for (int x = x0; x < x1; x++) setArgb(px, x - tx * TILE, y - ty * TILE, row[x - x0]);
                    }
                    tile.upload();
                }
            }
        }

        @Override
        public void draw(double x0, double y0, double x1, double y1) {
            if (tiles == null) return;
            double kx = (x1 - x0) / w, ky = (y1 - y0) / h;
            for (int i = 0; i < tiles.length; i++) {
                int px = i % cols * TILE, py = i / cols * TILE;
                int pw = Math.min(TILE, w - px), ph = Math.min(TILE, h - py);
                DrawingWidgets.PAINT.image(ids[i], x0 + px * kx, y0 + py * ky, x0 + (px + pw) * kx, y0 + (py + ph) * ky, 0, 0, 1, 1, 1f);
            }
        }

        @Override
        public void delete() {
            if (ids != null) {
                for (ResourceLocation id : ids) Minecraft.getInstance().getTextureManager().release(id);
            }
            tiles = null;
            ids = null;
        }
    }
}
