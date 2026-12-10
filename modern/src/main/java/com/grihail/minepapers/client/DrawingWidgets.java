package com.grihail.minepapers.client;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.drawing.DrawingEditor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
//? if >=26.1 {
/*import org.joml.Matrix3x2f;

import net.minecraft.client.renderer.RenderPipelines;
*///?} else {
import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.GameRenderer;
//?}

/** Кнопки редактора рисунка (GuiDrawing) и рисование его примитивов (PAINT для общих DrawingView, DrawingPicker, DrawingMenus). Иконки — textures/gui/drawing.png (см. DrawingPaint). */
final class DrawingWidgets {

    static final ResourceLocation ICONS = MinePapers.id("textures/gui/drawing.png");
    /** Шахматка 16x16 клеток, по текселю на клетку: чёрный с непрозрачностью 64 через клетку (поверх белого — светло-серый). */
    static final ResourceLocation ALPHA_GRID = MinePapers.id("textures/misc/alpha_grid.png");

    /** Примитивы редактора — через GuiGraphics кадра (Paint.begin). */
    static final Paint PAINT = new Paint();

    private DrawingWidgets() {}

    /** Виджет, которого нет среди детей окна (поля ввода и кнопки всплывающих окон): окно рисует его само. */
    static void render(AbstractWidget w, GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        //? if >=26.1 {
        /*w.extractRenderState(g, mouseX, mouseY, partialTick);
        *///?} else {
        w.render(g, mouseX, mouseY, partialTick);
        //?}
    }

    /** DrawingPaint на GuiGraphics. До 26.1 цветные и текстурные четырёхугольники идут своими вершинами (GuiGraphics рисует только целые прямоугольники); с 26.1 кадр собирается заранее, и дробные прямоугольники, параллелограммы и куски текстур — это целые прямоугольники GuiGraphics под своим преобразованием. */
    static final class Paint extends DrawingPaint {

        /** Кадр, в который рисуем. */
        private GuiGraphics g;

        /** Рисовать в кадр g; толщина линий — пиксель экрана при текущем масштабе интерфейса. */
        void begin(GuiGraphics g) {
            this.g = g;
            pixel = 1.0 / Minecraft.getInstance().getWindow().getGuiScale();
        }

        private static Font font() {
            return Minecraft.getInstance().font;
        }

        @Override
        public void fill(double x0, double y0, double x1, double y1, int argb) {
            if (x1 <= x0 || y1 <= y0) return;
            //? if >=26.1 {
            /*if (x0 == (int) x0 && y0 == (int) y0 && x1 == (int) x1 && y1 == (int) y1) {
                g.fill((int) x0, (int) y0, (int) x1, (int) y1, argb);
                return;
            }
            g.pose().pushMatrix();
            g.pose().translate((float) x0, (float) y0);
            g.pose().scale((float) (x1 - x0), (float) (y1 - y0));
            g.fill(0, 0, 1, 1, argb);
            g.pose().popMatrix();
            *///?} else {
            quad(new double[] { x0, y0, x1, y0, x1, y1, x0, y1 }, argb);
            //?}
        }

        @Override
        public void quad(double[] xy, int argb) {
            //? if >=26.1 {
            /*// единичный квадрат -> параллелограмм p0, p1, p2, p3; конвейер окна отсекает вывернутые грани — стороны берём в порядке с положительным определителем
            double ax = xy[2] - xy[0], ay = xy[3] - xy[1], bx = xy[6] - xy[0], by = xy[7] - xy[1];
            double det = ax * by - ay * bx;
            if (det == 0) return;
            if (det < 0) {
                double tx = ax, ty = ay;
                ax = bx;
                ay = by;
                bx = tx;
                by = ty;
            }
            g.pose().pushMatrix();
            g.pose().mul(new Matrix3x2f((float) ax, (float) ay, (float) bx, (float) by, (float) xy[0], (float) xy[1]));
            g.fill(0, 0, 1, 1, argb);
            g.pose().popMatrix();
            *///?} else {
            add(xy, argb, argb, argb, argb);
            if (!batching) flushQuads();
            //?}
        }

        @Override
        public void gradient(double x0, double y0, double x1, double y1, int tl, int tr, int br, int bl) {
            if (x1 <= x0 || y1 <= y0) return;
            //? if >=26.1 {
            /*g.pose().pushMatrix();
            if (tl == tr && bl == br) {
                g.pose().translate((float) x0, (float) y0);
                g.pose().scale((float) (x1 - x0), (float) (y1 - y0));
                g.fillGradient(0, 0, 1, 1, tl, bl);
            } else {
                // горизонтальный: вертикальный градиент, повёрнутый на четверть оборота (верх -> левый край)
                g.pose().mul(new Matrix3x2f(0, (float) -(y1 - y0), (float) (x1 - x0), 0, (float) x0, (float) y1));
                g.fillGradient(0, 0, 1, 1, tl, tr);
            }
            g.pose().popMatrix();
            *///?} else {
            add(new double[] { x0, y0, x1, y0, x1, y1, x0, y1 }, tl, tr, br, bl);
            flushQuads();
            //?}
        }

        @Override
        public void checker(double x0, double y0, double x1, double y1, double ox, double oy, double cell) {
            if (x1 <= x0 || y1 <= y0) return;
            fill(x0, y0, x1, y1, 0xFFFFFFFF);
            // текстура — 16 клеток; кладём её кусками от точки привязки, обрезая по прямоугольнику
            double tile = cell * 16;
            int i0 = (int) Math.floor((x0 - ox) / tile), i1 = (int) Math.ceil((x1 - ox) / tile);
            int j0 = (int) Math.floor((y0 - oy) / tile), j1 = (int) Math.ceil((y1 - oy) / tile);
            for (int j = j0; j < j1; j++) {
                for (int i = i0; i < i1; i++) {
                    double tx = ox + i * tile, ty = oy + j * tile;
                    double cx0 = Math.max(x0, tx), cy0 = Math.max(y0, ty), cx1 = Math.min(x1, tx + tile), cy1 = Math.min(y1, ty + tile);
                    if (cx1 <= cx0 || cy1 <= cy0) continue;
                    image(ALPHA_GRID, cx0, cy0, cx1, cy1, (cx0 - tx) / tile, (cy0 - ty) / tile, (cx1 - tx) / tile, (cy1 - ty) / tile, 1f);
                }
            }
        }

        @Override
        public void icon(double x, double y, int col, int row, float alpha) {
            image(ICONS, x, y, x + 16, y + 16, col * 16.0 / ICONS_W, row * 16.0 / ICONS_H, (col + 1) * 16.0 / ICONS_W, (row + 1) * 16.0 / ICONS_H, alpha);
        }

        @Override
        public void icon(double x0, double y0, double x1, double y1, int col, int row) {
            image(ICONS, x0, y0, x1, y1, col * 16.0 / ICONS_W, row * 16.0 / ICONS_H, (col + 1) * 16.0 / ICONS_W, (row + 1) * 16.0 / ICONS_H, 1f);
        }

        @Override
        public void text(String s, int x, int y, int color, boolean shadow) {
            g.drawString(font(), s, x, y, color, shadow);
        }

        @Override
        public int textWidth(String s) {
            return font().width(s);
        }

        @Override
        public String trim(String s, int width) {
            return font().plainSubstrByWidth(s, width);
        }

        @Override
        public void scissor(int x0, int y0, int x1, int y1) {
            g.enableScissor(x0, y0, x1, y1);
        }

        @Override
        public void endScissor() {
            g.disableScissor();
        }

        /** Кусок (u0, v0)-(u1, v1) текстуры id в прямоугольник экрана, с прозрачностью alpha. */
        void image(ResourceLocation id, double x0, double y0, double x1, double y1, double u0, double v0, double u1, double v1, float alpha) {
            if (x1 <= x0 || y1 <= y0) return;
            //? if >=26.1 {
            /*// blit берёт целые размеры: рисуем квадрат S x S под масштабом, а текстуру считаем размером K x K (дробные u, v — с точностью 1/K)
            int s = 1 << 10, k = 1 << 20;
            int color = Math.round(alpha * 255) << 24 | 0xFFFFFF;
            g.pose().pushMatrix();
            g.pose().translate((float) x0, (float) y0);
            g.pose().scale((float) ((x1 - x0) / s), (float) ((y1 - y0) / s));
            g.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, (float) (u0 * k), (float) (v0 * k), s, s, (int) Math.round((u1 - u0) * k),
                (int) Math.round((v1 - v0) * k), k, k, color);
            g.pose().popMatrix();
            *///?} else {
            g.flush();
            RenderSystem.setShaderTexture(0, id);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            state(true);
            Matrix4f m = g.pose().last().pose();
            //? if >=1.21 {
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            b.addVertex(m, (float) x0, (float) y0, 0).setUv((float) u0, (float) v0).setColor(1f, 1f, 1f, alpha);
            b.addVertex(m, (float) x0, (float) y1, 0).setUv((float) u0, (float) v1).setColor(1f, 1f, 1f, alpha);
            b.addVertex(m, (float) x1, (float) y1, 0).setUv((float) u1, (float) v1).setColor(1f, 1f, 1f, alpha);
            b.addVertex(m, (float) x1, (float) y0, 0).setUv((float) u1, (float) v0).setColor(1f, 1f, 1f, alpha);
            BufferUploader.drawWithShader(b.buildOrThrow());
            //?} else {
            /*BufferBuilder b = Tesselator.getInstance().getBuilder();
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            b.vertex(m, (float) x0, (float) y0, 0).uv((float) u0, (float) v0).color(1f, 1f, 1f, alpha).endVertex();
            b.vertex(m, (float) x0, (float) y1, 0).uv((float) u0, (float) v1).color(1f, 1f, 1f, alpha).endVertex();
            b.vertex(m, (float) x1, (float) y1, 0).uv((float) u1, (float) v1).color(1f, 1f, 1f, alpha).endVertex();
            b.vertex(m, (float) x1, (float) y0, 0).uv((float) u1, (float) v0).color(1f, 1f, 1f, alpha).endVertex();
            BufferUploader.drawWithShader(b.end());
            *///?}
            state(false);
            //?}
        }

        //? if <26.1 {
        /** Четырёхугольники, которые ещё не нарисованы: углы (x, y) и их цвета по кругу. Ломаная (lines) копит все свои отрезки и рисует их разом. */
        private double[] quadXy = new double[64];
        private int[] quadColors = new int[32];
        private int quadCount;
        private boolean batching;

        @Override
        public void lines(double[] xy, boolean closed, int argb, int stipple) {
            batching = true;
            super.lines(xy, closed, argb, stipple);
            batching = false;
            flushQuads();
        }

        private void add(double[] xy, int c0, int c1, int c2, int c3) {
            if (quadColors.length < (quadCount + 1) * 4) {
                quadXy = java.util.Arrays.copyOf(quadXy, quadXy.length * 2);
                quadColors = java.util.Arrays.copyOf(quadColors, quadColors.length * 2);
            }
            System.arraycopy(xy, 0, quadXy, quadCount * 8, 8);
            int c = quadCount * 4;
            quadColors[c] = c0;
            quadColors[c + 1] = c1;
            quadColors[c + 2] = c2;
            quadColors[c + 3] = c3;
            quadCount++;
        }

        private void flushQuads() {
            if (quadCount == 0) return;
            g.flush();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            state(true);
            Matrix4f m = g.pose().last().pose();
            //? if >=1.21 {
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i < quadCount * 4; i++) b.addVertex(m, (float) quadXy[i * 2], (float) quadXy[i * 2 + 1], 0).setColor(quadColors[i]);
            BufferUploader.drawWithShader(b.buildOrThrow());
            //?} else {
            /*BufferBuilder b = Tesselator.getInstance().getBuilder();
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i < quadCount * 4; i++) {
                int c = quadColors[i];
                b.vertex(m, (float) quadXy[i * 2], (float) quadXy[i * 2 + 1], 0).color(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24).endVertex();
            }
            BufferUploader.drawWithShader(b.end());
            *///?}
            state(false);
            quadCount = 0;
        }

        /** Свои вершины: полупрозрачность и обе стороны (у параллелограммов любой обход); после — как было у окна. */
        private static void state(boolean on) {
            if (on) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
            } else {
                RenderSystem.enableCull();
                RenderSystem.disableBlend();
            }
        }
        //?}
    }

    /** Кнопка-переключатель 20x20 (кнопка маяка, как у окна картины) с иконкой (col, row) из drawing.png. Недоступная (нечего отменить или вернуть) не пропадает: обычная рамка, иконка тускнеет. */
    static class IconToggle extends GuiWidgets.Widget {

        final int col, row;
        boolean checked;

        IconToggle(int x, int y, int col, int row, Runnable action) {
            super(x, y, 20, 20, Component.empty(), action);
            this.col = col;
            this.row = row;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GuiWidgets.beaconButton20(g, getX(), getY(), true, checked, active && isHovered());
            PAINT.begin(g);
            drawIcon(getX() + 2, getY() + 2, active ? 1f : 0.35f);
        }

        void drawIcon(int x, int y, float alpha) {
            PAINT.icon(x, y, col, row, alpha);
        }
    }

    /** Кнопка группы инструментов левой колонки: иконка текущего инструмента группы; у группы из нескольких — уголок справа внизу (как в Photoshop). */
    static class GroupButton extends IconToggle {

        final DrawingEditor.Group group;
        DrawingEditor.Tool shown;

        GroupButton(int x, int y, DrawingEditor.Group group, Runnable action) {
            super(x, y, 0, 0, action);
            this.group = group;
            this.shown = group.tools.get(0);
        }

        @Override
        void drawIcon(int x, int y, float alpha) {
            PAINT.icon(x, y, shown.ordinal(), 0, alpha);
            if (group.tools.size() > 1) {
                for (int i = 0; i < 3; i++) PAINT.fill(getX() + 17 - i, getY() + 15 + i, getX() + 18, getY() + 16 + i, 0xFF373737);
            }
        }
    }

    /** Образец цвета на ванильной кнопке 20x20: основной цвет или заливка (none — без заливки). */
    static class Swatch extends GuiWidgets.Small {

        int color;
        boolean none;

        Swatch(int x, int y, Runnable action) {
            super(x, y, 20, 20, Component.empty(), -1, action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GuiWidgets.button(g, getX(), getY(), width, height, active, isHovered());
            g.fill(getX() + 3, getY() + 3, getX() + 17, getY() + 17, 0xFF000000);
            PAINT.begin(g);
            PAINT.swatch(getX() + 4, getY() + 4, 12, 12, color, none);
        }
    }
}
