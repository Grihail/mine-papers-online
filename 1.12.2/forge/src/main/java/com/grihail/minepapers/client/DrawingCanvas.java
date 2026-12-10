package com.grihail.minepapers.client;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureUtil;

/** Холст редактора рисунка на OpenGL 1.12.2: свои текстуры (glTexSubImage2D по грязному прямоугольнику), картина под рисунком и чтение её пикселей для пипетки. Вид, оверлеи и всё остальное — в общем DrawingView. */
final class DrawingCanvas extends DrawingView {

    DrawingCanvas() {
        super(DrawingWidgets.PAINT);
    }

    @Override
    protected Texture newTexture() {
        return new Tex();
    }

    @Override
    protected void drawPicture(Object texture, double x0, double y0, double x1, double y1, double u0, double v0, double u1, double v1, float opacity) {
        GlStateManager.bindTexture((Integer) texture);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(1f, 1f, 1f, opacity);
        DrawingWidgets.texRect(x0, y0, x1, y1, u0, v0, u1, v1);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    @Override
    protected int[] readPixels(Object texture, int w, int h) {
        IntBuffer buf = BufferUtils.createIntBuffer(w * h);
        GlStateManager.bindTexture((Integer) texture);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buf);
        int[] pixels = new int[w * h];
        buf.get(pixels);
        return pixels;
    }

    /** Своя текстура OpenGL с чёткими пикселями; обновляется кусками через glTexSubImage2D. */
    private static final class Tex implements Texture {
        int id = -1, w, h;
        private int[] tmp = new int[0];
        private IntBuffer buf;

        @Override
        public boolean ensure(int w, int h) {
            if (id >= 0 && this.w == w && this.h == h) return false;
            if (id < 0) id = TextureUtil.glGenTextures();
            this.w = w;
            this.h = h;
            TextureUtil.allocateTexture(id, w, h);
            GlStateManager.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GlStateManager.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GlStateManager.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            return true;
        }

        @Override
        public void upload(BufferedImage img, Rectangle r) {
            if (r.isEmpty()) return;
            int n = r.width * r.height;
            if (tmp.length < n) {
                tmp = new int[n];
                buf = BufferUtils.createIntBuffer(n);
            }
            img.getRGB(r.x, r.y, r.width, r.height, tmp, 0, r.width);
            buf.clear();
            buf.put(tmp, 0, n);
            buf.flip();
            GlStateManager.bindTexture(id);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, r.x, r.y, r.width, r.height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buf);
        }

        @Override
        public void draw(double x0, double y0, double x1, double y1) {
            if (id < 0) return;
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.bindTexture(id);
            DrawingWidgets.texRect(x0, y0, x1, y1, 0, 0, 1, 1);
        }

        @Override
        public void delete() {
            if (id >= 0) TextureUtil.deleteTexture(id);
            id = -1;
            buf = null;
            tmp = new int[0];
        }
    }
}
