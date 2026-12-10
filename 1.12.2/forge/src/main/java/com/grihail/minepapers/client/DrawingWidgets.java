package com.grihail.minepapers.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.drawing.DrawingEditor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

/** Кнопки, списки и рисование для редактора рисунка (GuiDrawing). Иконки — textures/gui/drawing.png (256x64): ряд 0 — инструменты по порядку DrawingEditor.Tool, ряд 1 — мелкие кнопки (ICON_*). */
final class DrawingWidgets {

    static final ResourceLocation ICONS = new ResourceLocation(MinePapers.MODID, "textures/gui/drawing.png");
    static final ResourceLocation ALPHA_GRID = new ResourceLocation(MinePapers.MODID, "textures/misc/alpha_grid.png");
    private static final int TEX_W = 256, TEX_H = 64;

    /** Иконки ряда 1 (номер по горизонтали). */
    static final int ICON_UNDO = 0, ICON_REDO = 1, ICON_FIT = 2, ICON_BOLD = 3, ICON_ITALIC = 4, ICON_NONE = 5;

    /** Цвета панелей и рамок выделения. */
    static final int BAR = 0xA0000000, BAR_EDGE = 0x60000000, SELECT = 0xFF3A8EFF, TEXT = 0xE0E0E0, HINT = 0xA0A0A0,
        ERROR = 0xFF6060;

    private DrawingWidgets() {}

    /** Иконка 16x16 (col, row) из drawing.png в (x, y). */
    static void icon(double x, double y, int col, int row) {
        icon(x, y, col, row, 1f);
    }

    /** Иконка с прозрачностью alpha (тусклая у недоступной кнопки). */
    static void icon(double x, double y, int col, int row, float alpha) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(ICONS);
        GlStateManager.color(1f, 1f, 1f, alpha);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        texRect(x, y, x + 16, y + 16, col * 16.0 / TEX_W, row * 16.0 / TEX_H, (col + 1) * 16.0 / TEX_W, (row + 1) * 16.0 / TEX_H);
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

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

    /** Заливка с дробными координатами (Gui.drawRect — только целые). */
    static void fill(double x0, double y0, double x1, double y1, int argb) {
        // альфа-тест (GL_GREATER 0.1) выбрасывал бы почти прозрачные пиксели — выключаем
        GlStateManager.disableAlpha();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        int r = argb >> 16 & 255, g = argb >> 8 & 255, bl = argb & 255, a = argb >>> 24;
        b.pos(x0, y1, 0).color(r, g, bl, a).endVertex();
        b.pos(x1, y1, 0).color(r, g, bl, a).endVertex();
        b.pos(x1, y0, 0).color(r, g, bl, a).endVertex();
        b.pos(x0, y0, 0).color(r, g, bl, a).endVertex();
        t.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
    }

    /** Залитый четырёхугольник по углам xy (x, y по кругу) — подсветка выделенных букв повёрнутого текста. */
    static void quad(double[] xy, int argb) {
        GlStateManager.disableAlpha();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 3; i >= 0; i--) vertex(b, xy[i * 2], xy[i * 2 + 1], argb);
        t.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
    }

    /** Четырёхугольник с цветами углов (левый верхний, правый верхний, правый нижний, левый нижний) — градиенты пипетки. */
    static void gradient(double x0, double y0, double x1, double y1, int tl, int tr, int br, int bl) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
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

    private static void vertex(BufferBuilder b, double x, double y, int argb) {
        b.pos(x, y, 0).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
    }

    /** Ломаная или замкнутая линия толщиной в пиксель экрана; stipple — штрих (glLineStipple), 0 — сплошная. */
    static void lines(double[] xy, boolean closed, int argb, int stipple) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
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

    /** Рамка прямоугольника линией в пиксель экрана. */
    static void frame(double x0, double y0, double x1, double y1, int argb, int stipple) {
        lines(new double[] { x0, y0, x1, y0, x1, y1, x0, y1 }, true, argb, stipple);
    }

    /** Окружность (эллипс) линией в пиксель экрана. */
    static void ellipse(double cx, double cy, double rx, double ry, int argb) {
        int n = 40;
        double[] xy = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            xy[i * 2] = cx + Math.cos(a) * rx;
            xy[i * 2 + 1] = cy + Math.sin(a) * ry;
        }
        lines(xy, true, argb, 0);
    }

    /** Шахматка прозрачности в прямоугольнике; клетки по cell экранных единиц, привязаны к точке (ox, oy). */
    static void checker(double x0, double y0, double x1, double y1, double ox, double oy, double cell) {
        fill(x0, y0, x1, y1, 0xFFFFFFFF);
        Minecraft.getMinecraft().getTextureManager().bindTexture(ALPHA_GRID);
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableBlend();
        double k = 1 / (cell * 16);
        texRect(x0, y0, x1, y1, (x0 - ox) * k, (y0 - oy) * k, (x1 - ox) * k, (y1 - oy) * k);
    }

    /** Образец цвета: шахматка под прозрачным, 0 при allowNone — "нет" (белый с красной чертой). */
    static void swatch(int x, int y, int w, int h, int argb, boolean none) {
        if (none) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(ICONS);
            GlStateManager.color(1f, 1f, 1f, 1f);
            texRect(x, y, x + w, y + h, ICON_NONE * 16.0 / TEX_W, 16.0 / TEX_H, (ICON_NONE + 1) * 16.0 / TEX_W, 32.0 / TEX_H);
            return;
        }
        if (argb >>> 24 < 255) checker(x, y, x + w, y + h, x, y, 3);
        fill(x, y, x + w, y + h, argb);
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
            icon(x, y, col, row, faded ? 0.35f : 1f);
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
            icon(x, y, shown.ordinal(), 0);
            if (group.tools.size() > 1) {
                for (int i = 0; i < 3; i++) Gui.drawRect(this.x + 17 - i, this.y + 15 + i, this.x + 18, this.y + 16 + i, 0xFF373737);
            }
        }
    }

    /** Меню группы инструментов справа от её кнопки: иконка, название и клавиша; текущий инструмент отмечен. Светлое, как ванильные окна. */
    static class ToolFlyout {

        static final int ROW = 18;
        final DrawingEditor.Group group;
        final int x, y, width;
        private final String key;

        ToolFlyout(DrawingEditor.Group group, int x, int y, int screenH, FontRenderer fr) {
            this.group = group;
            this.key = group.hotkey.name();
            int w = 0;
            for (DrawingEditor.Tool t : group.tools) w = Math.max(w, fr.getStringWidth(name(t)));
            this.width = 8 + 16 + 4 + w + 12 + fr.getStringWidth(key) + 6;
            this.x = x;
            this.y = Math.max(2, Math.min(y, screenH - 2 - group.tools.size() * ROW - 4));
        }

        static String name(DrawingEditor.Tool t) {
            return I18n.format("minepapers.drawing.tool." + t.name().toLowerCase(Locale.ROOT));
        }

        int height() {
            return group.tools.size() * ROW + 4;
        }

        boolean contains(int mx, int my) {
            return mx >= x && my >= y && mx < x + width && my < y + height();
        }

        /** Инструмент под мышью или null. */
        DrawingEditor.Tool toolAt(int mx, int my) {
            if (!contains(mx, my)) return null;
            int r = (my - y - 2) / ROW;
            return r >= 0 && r < group.tools.size() ? group.tools.get(r) : null;
        }

        void draw(Minecraft mc, int mx, int my, DrawingEditor.Tool current) {
            int h = height();
            Gui.drawRect(x, y, x + width, y + h, 0xFF555555);
            Gui.drawRect(x + 1, y + 1, x + width - 1, y + h - 1, 0xFFC6C6C6);
            DrawingEditor.Tool hover = toolAt(mx, my);
            FontRenderer fr = mc.fontRenderer;
            for (int i = 0; i < group.tools.size(); i++) {
                DrawingEditor.Tool t = group.tools.get(i);
                int ry = y + 2 + i * ROW;
                if (t == hover) Gui.drawRect(x + 1, ry, x + width - 1, ry + ROW, 0xFFA8A8A8);
                if (t == current) Gui.drawRect(x + 3, ry + 7, x + 6, ry + 10, 0xFF373737);
                icon(x + 8, ry + 1, t.ordinal(), 0);
                fr.drawString(name(t), x + 8 + 16 + 4, ry + 5, 0x404040);
                fr.drawString(key, x + width - 6 - fr.getStringWidth(key), ry + 5, 0x707070);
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
            swatch(x + 4, y + 4, 12, 12, color, none);
        }
    }

    /** Всплывающий список строк поверх окна (шрифты, пиксели на блок): прокрутка колёсиком, ползунком полосы или щелчком по ней; щелчок по пункту — pick (номер в items). С поиском (search) сверху поле: список оставляет пункты, где есть набранное (без учёта регистра). Фон — тёмный, как у ванильной подсказки. */
    static class ListPopup {

        static final int ROW = 11, SEARCH = 15, BAR = 4;
        final int x, y, width, rows;
        final List<String> items;
        final IntConsumer pick;
        final GuiTextField search;
        /** Номера видимых по поиску пунктов. */
        private final List<Integer> shown = new ArrayList<Integer>();
        int selected, scroll;
        /** Тянут ползунок полосы: на сколько ниже его верха взялись мышью; -1 — не тянут. */
        private int barGrab = -1;

        /** (x, y) — левый верхний угол; видно не больше rows строк. */
        ListPopup(int x, int y, int width, int rows, List<String> items, int selected, boolean search, IntConsumer pick) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.rows = Math.max(1, Math.min(rows, items.size()));
            this.items = items;
            this.selected = selected;
            this.pick = pick;
            if (search) {
                this.search = new GuiTextField(0, Minecraft.getMinecraft().fontRenderer, x + 3, y + 2, width - 6, 11);
                this.search.setFocused(true);
                this.search.setMaxStringLength(64);
            } else {
                this.search = null;
            }
            filter();
            int at = shown.indexOf(selected);
            scroll = clampScroll(at - this.rows / 2);
        }

        private void filter() {
            shown.clear();
            String q = search != null ? search.getText().trim().toLowerCase(Locale.ROOT) : "";
            for (int i = 0; i < items.size(); i++) if (q.isEmpty() || items.get(i).toLowerCase(Locale.ROOT).contains(q)) shown.add(i);
            scroll = clampScroll(scroll);
        }

        private int top() {
            return y + 2 + (search != null ? SEARCH : 0);
        }

        int height() {
            return rows * ROW + 4 + (search != null ? SEARCH : 0);
        }

        boolean contains(int mx, int my) {
            return mx >= x && mx < x + width && my >= y && my < y + height();
        }

        private int clampScroll(int s) {
            return Math.max(0, Math.min(shown.size() - rows, s));
        }

        void scroll(int dir) {
            scroll = clampScroll(scroll - dir * 3);
        }

        private boolean hasBar() {
            return shown.size() > rows;
        }

        private int knobHeight() {
            return Math.max(6, rows * ROW * rows / Math.max(1, shown.size()));
        }

        private int knobY() {
            int track = rows * ROW;
            return top() + (track - knobHeight()) * scroll / Math.max(1, shown.size() - rows);
        }

        /** Пункт (номер в items) под мышью или -1. */
        int itemAt(int mx, int my) {
            if (!contains(mx, my) || my < top() || hasBar() && mx >= x + width - BAR - 2) return -1;
            int r = (my - top()) / ROW, i = scroll + r;
            return r < rows && i < shown.size() ? shown.get(i) : -1;
        }

        /** Щелчок внутри списка. true — пункт выбран (окно закроет список). */
        boolean click(int mx, int my, int button) {
            if (search != null) search.mouseClicked(mx, my, button);
            if (button != 0) return false;
            if (hasBar() && mx >= x + width - BAR - 2 && my >= top() && my < top() + rows * ROW) {
                int ky = knobY(), kh = knobHeight();
                // по ползунку — тянуть его; по полосе — перескочить туда и тянуть
                barGrab = my >= ky && my < ky + kh ? my - ky : kh / 2;
                mouseDragged(my);
                return false;
            }
            int i = itemAt(mx, my);
            if (i < 0) return false;
            selected = i;
            pick.accept(i);
            return true;
        }

        void mouseDragged(int my) {
            if (barGrab < 0) return;
            int free = rows * ROW - knobHeight();
            double t = free <= 0 ? 0 : (my - barGrab - top()) / (double) free;
            scroll = clampScroll((int) Math.round(t * (shown.size() - rows)));
        }

        void mouseReleased() {
            barGrab = -1;
        }

        /** Ввод в поле поиска (если оно есть). Enter выбирает первый найденный пункт. true — клавиша съедена. */
        boolean keyTyped(char c, int key) {
            if (search == null) return false;
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                if (!shown.isEmpty()) {
                    selected = shown.get(0);
                    pick.accept(selected);
                }
                return true;
            }
            search.textboxKeyTyped(c, key);
            filter();
            return true;
        }

        void updateCursor() {
            if (search != null) search.updateCursorCounter();
        }

        void draw(Minecraft mc, int mx, int my) {
            int h = height(), bg = 0xF0100010;
            Gui.drawRect(x, y, x + width, y + h, bg);
            Gui.drawRect(x, y, x + width, y + 1, 0xFF505050);
            Gui.drawRect(x, y + h - 1, x + width, y + h, 0xFF505050);
            Gui.drawRect(x, y, x + 1, y + h, 0xFF505050);
            Gui.drawRect(x + width - 1, y, x + width, y + h, 0xFF505050);
            if (search != null) search.drawTextBox();
            int hover = itemAt(mx, my);
            boolean bar = hasBar();
            int textW = width - 6 - (bar ? BAR + 2 : 0);
            for (int r = 0; r < rows && scroll + r < shown.size(); r++) {
                int i = shown.get(scroll + r), ry = top() + r * ROW;
                if (i == hover) Gui.drawRect(x + 1, ry, x + width - 1, ry + ROW, 0x40FFFFFF);
                int color = i == hover ? 0xFFFFA0 : i == selected ? 0xFFFFFF : 0xA0A0A0;
                mc.fontRenderer.drawStringWithShadow(mc.fontRenderer.trimStringToWidth(items.get(i), textW), x + 3, ry + 2, color);
            }
            if (bar) {
                int bx = x + width - BAR - 2, ky = knobY();
                Gui.drawRect(bx, top(), bx + BAR, top() + rows * ROW, 0x40FFFFFF);
                Gui.drawRect(bx, ky, bx + BAR, ky + knobHeight(), barGrab >= 0 ? 0xFFFFFFFF : 0xC0FFFFFF);
            }
        }
    }
}
