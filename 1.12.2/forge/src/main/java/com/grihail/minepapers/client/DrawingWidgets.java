package com.grihail.minepapers.client;

import org.lwjgl.opengl.GL11;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.drawing.DrawingEditor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;

/** Кнопки редактора рисунка (GuiDrawing) и рисование его примитивов OpenGL (PAINT для общих DrawingView, DrawingPicker, DrawingMenus). Иконки — textures/gui/drawing.png (см. DrawingPaint). */
final class DrawingWidgets {

    static final ResourceLocation ICONS = new ResourceLocation(MinePapers.MODID, "textures/gui/drawing.png");
    static final ResourceLocation ALPHA_GRID = new ResourceLocation(MinePapers.MODID, "textures/misc/alpha_grid.png");

    /** Примитивы редактора — прямо в OpenGL. */
    static final Paint PAINT = new Paint();

    private DrawingWidgets() {}

    /** Прямоугольник с уже привязанной текстурой: экранные (x0, y0)–(x1, y1), uv (u0, v0)–(u1, v1). */
    static void texRect(double x0, double y0, double x1, double y1, double u0, double v0, double u1, double v1) {
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        b.pos(x0, y1, 0).tex(u0, v1).endVertex();
        b.pos(x1, y1, 0).tex(u1, v1).endVertex();
        b.pos(x1, y0, 0).tex(u1, v0).endVertex();
        b.pos(x0, y0, 0).tex(u0, v0).endVertex();
        t.draw();
    }

    private static void vertex(BufferBuilder b, double x, double y, int argb) {
        b.pos(x, y, 0).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
    }

    private static void blendNormal() {
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
    }

    /** DrawingPaint на OpenGL 1.12.2: цветные четырёхугольники через Tessellator, линии — GL_LINE_STRIP со штрихом glLineStipple. */
    static final class Paint extends DrawingPaint {

        @Override
        public void fill(double x0, double y0, double x1, double y1, int argb) {
            quad(new double[] { x0, y0, x1, y0, x1, y1, x0, y1 }, argb);
        }

        @Override
        public void quad(double[] xy, int argb) {
            // альфа-тест (GL_GREATER 0.1) выбрасывал бы почти прозрачные пиксели — выключаем
            GlStateManager.disableAlpha();
            GlStateManager.disableTexture2D();
            blendNormal();
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 3; i >= 0; i--) vertex(b, xy[i * 2], xy[i * 2 + 1], argb);
            t.draw();
            GlStateManager.enableTexture2D();
            GlStateManager.enableAlpha();
        }

        @Override
        public void gradient(double x0, double y0, double x1, double y1, int tl, int tr, int br, int bl) {
            GlStateManager.disableTexture2D();
            blendNormal();
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            // без альфа-теста: иначе почти прозрачный край градиента отрезается полосой
            GlStateManager.disableAlpha();
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            vertex(b, x0, y1, bl);
            vertex(b, x1, y1, br);
            vertex(b, x1, y0, tr);
            vertex(b, x0, y0, tl);
            t.draw();
            GlStateManager.shadeModel(GL11.GL_FLAT);
            GlStateManager.enableAlpha();
            GlStateManager.enableTexture2D();
        }

        @Override
        public void lines(double[] xy, boolean closed, int argb, int stipple) {
            GlStateManager.disableTexture2D();
            blendNormal();
            GlStateManager.glLineWidth(1f);
            if (stipple != 0) {
                GL11.glEnable(GL11.GL_LINE_STIPPLE);
                GL11.glLineStipple(1, (short) stipple);
            }
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            b.begin(closed ? GL11.GL_LINE_LOOP : GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i + 1 < xy.length; i += 2) vertex(b, xy[i], xy[i + 1], argb);
            t.draw();
            if (stipple != 0) GL11.glDisable(GL11.GL_LINE_STIPPLE);
            GlStateManager.enableTexture2D();
        }

        @Override
        public void checker(double x0, double y0, double x1, double y1, double ox, double oy, double cell) {
            if (x1 <= x0 || y1 <= y0) return;
            fill(x0, y0, x1, y1, 0xFFFFFFFF);
            Minecraft.getMinecraft().getTextureManager().bindTexture(ALPHA_GRID);
            GlStateManager.color(1f, 1f, 1f, 1f);
            blendNormal();
            double k = 1 / (cell * 16);
            texRect(x0, y0, x1, y1, (x0 - ox) * k, (y0 - oy) * k, (x1 - ox) * k, (y1 - oy) * k);
        }

        @Override
        public void icon(double x, double y, int col, int row, float alpha) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(ICONS);
            GlStateManager.color(1f, 1f, 1f, alpha);
            blendNormal();
            texRect(x, y, x + 16, y + 16, col * 16.0 / ICONS_W, row * 16.0 / ICONS_H, (col + 1) * 16.0 / ICONS_W, (row + 1) * 16.0 / ICONS_H);
            GlStateManager.color(1f, 1f, 1f, 1f);
        }

        @Override
        public void icon(double x0, double y0, double x1, double y1, int col, int row) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(ICONS);
            GlStateManager.color(1f, 1f, 1f, 1f);
            texRect(x0, y0, x1, y1, col * 16.0 / ICONS_W, row * 16.0 / ICONS_H, (col + 1) * 16.0 / ICONS_W, (row + 1) * 16.0 / ICONS_H);
        }

        @Override
        public void text(String s, int x, int y, int color, boolean shadow) {
            Minecraft.getMinecraft().fontRenderer.drawString(s, x, y, color, shadow);
        }

        @Override
        public int textWidth(String s) {
            return Minecraft.getMinecraft().fontRenderer.getStringWidth(s);
        }

        @Override
        public String trim(String s, int width) {
            return Minecraft.getMinecraft().fontRenderer.trimStringToWidth(s, width);
        }

        @Override
        public void scissor(int x0, int y0, int x1, int y1) {
            Minecraft mc = Minecraft.getMinecraft();
            int sf = new ScaledResolution(mc).getScaleFactor();
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(x0 * sf, mc.displayHeight - y1 * sf, Math.max(0, (x1 - x0) * sf), Math.max(0, (y1 - y0) * sf));
        }

        @Override
        public void endScissor() {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GlStateManager.color(1f, 1f, 1f, 1f);
        }
    }

    /** Кнопка-переключатель 20x20 (кнопка маяка, как у окна картины) с иконкой из drawing.png. */
    static class IconToggle extends GuiWidgets.Toggle {

        final int col, row;

        /** Идёт отрисовка недоступной кнопки: иконка тусклая. */
        private boolean faded;

        IconToggle(int id, int x, int y, int col, int row) {
            super(id, x, y, 0, 0);
            this.col = col;
            this.row = row;
        }

        /** Недоступная кнопка (нечего отменить или вернуть) не пропадает: обычная рамка, иконка тускнеет. Ванильная тёмная рамка с затемнением прятала серую иконку целиком. */
        @Override
        void draw(Minecraft mc, boolean hovered) {
            if (enabled) {
                super.draw(mc, hovered);
                return;
            }
            enabled = true;
            faded = true;
            try {
                super.draw(mc, false);
            } finally {
                enabled = false;
                faded = false;
            }
        }

        @Override
        void drawIcon(Minecraft mc, int x, int y) {
            PAINT.icon(x, y, col, row, faded ? 0.35f : 1f);
        }
    }

    /** Кнопка группы инструментов левой колонки: иконка текущего инструмента группы; у группы из нескольких — уголок справа внизу (как в Photoshop). */
    static class GroupButton extends GuiWidgets.Toggle {

        final DrawingEditor.Group group;
        DrawingEditor.Tool shown;

        GroupButton(int id, int x, int y, DrawingEditor.Group group) {
            super(id, x, y, 0, 0);
            this.group = group;
            this.shown = group.tools.get(0);
        }

        @Override
        void drawIcon(Minecraft mc, int x, int y) {
            PAINT.icon(x, y, shown.ordinal(), 0, 1f);
            if (group.tools.size() > 1) {
                for (int i = 0; i < 3; i++) Gui.drawRect(this.x + 17 - i, this.y + 15 + i, this.x + 18, this.y + 16 + i, 0xFF373737);
            }
        }
    }

    /** Образец цвета на ванильной кнопке 20x20: основной цвет или заливка (none — без заливки). */
    static class Swatch extends GuiWidgets.Small {

        int color;
        boolean none;

        Swatch(int id, int x, int y) {
            super(id, x, y, 20, 20, "", -1);
        }

        @Override
        void draw(Minecraft mc, boolean hovered) {
            super.draw(mc, hovered);
            Gui.drawRect(x + 3, y + 3, x + 17, y + 17, 0xFF000000);
            PAINT.swatch(x + 4, y + 4, 12, 12, color, none);
        }
    }
}
