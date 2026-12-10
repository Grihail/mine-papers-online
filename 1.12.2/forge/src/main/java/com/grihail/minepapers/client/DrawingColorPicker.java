package com.grihail.minepapers.client;

import java.awt.Color;
import java.util.Locale;
import java.util.function.IntConsumer;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

/** Всплывающая пипетка цвета под образцом верхней панели: квадрат насыщенность/яркость, полоса тона, полоса прозрачности, поле hex (RRGGBB или RRGGBBAA) и ряд готовых цветов. У заливки — кнопка "Нет" (цвет 0). Каждое изменение сразу уходит в apply. */
final class DrawingColorPicker {

    static final int WIDTH = 136, HEIGHT = 150;
    private static final int SV = 100, BAR = 10, CELL = 11;
    private static final int[] PRESETS = {
        0xFF000000, 0xFF404040, 0xFF808080, 0xFFC0C0C0, 0xFFFFFFFF, 0xFF7F3F00, 0xFFFF0000, 0xFFFF8000, 0xFFFFFF00, 0xFF80FF00, 0xFF00C000, 0xFF00FFFF,
        0xFF0080FF, 0xFF0000FF, 0xFF8000FF, 0xFFFF00FF, 0xFFFF80C0, 0xFFFFC080, 0xFFFFE0A0, 0xFF80C0FF, 0xFFC0FFC0, 0xFF004000, 0xFF000080, 0xFF800000
    };
    private static final int DRAG_NONE = 0, DRAG_SV = 1, DRAG_HUE = 2, DRAG_ALPHA = 3;

    final int x, y;
    /** Пипетка заливки: есть "Нет". */
    final boolean fill;
    private final IntConsumer apply;
    private final GuiTextField hex;
    private final GuiWidgets.Small none;
    private float hue, sat, val, alpha;
    /** Последний цвет, отданный в apply или принятый из sync (0 у заливки — "нет"). */
    private int argb;
    private int drag = DRAG_NONE;

    DrawingColorPicker(int x, int y, boolean fill, int initial, IntConsumer apply) {
        this.x = x;
        this.y = y;
        this.fill = fill;
        this.apply = apply;
        Minecraft mc = Minecraft.getMinecraft();
        hex = new GuiTextField(0, mc.fontRenderer, x + 13, y + 110, 58, 12);
        hex.setMaxStringLength(9);
        none = new GuiWidgets.Small(0, x + WIDTH - 4 - 44, y + 108, 44, 16, I18n.format("minepapers.drawing.none"), -1);
        setFrom(initial);
    }

    /** Цвет поменялся снаружи (отмена, пипетка, другой выделенный объект): показать его, если пользователь сейчас не тянет ползунок. */
    void sync(int current) {
        if (drag == DRAG_NONE && current != argb) setFrom(current);
    }

    private void setFrom(int c) {
        argb = c;
        if (fill && c == 0) {
            alpha = 0;
        } else {
            float[] hsb = Color.RGBtoHSB(c >> 16 & 255, c >> 8 & 255, c & 255, null);
            // у серых тон и насыщенность не определены — оставляем прежние, чтобы ползунок тона не прыгал
            if (hsb[1] > 0 && hsb[2] > 0) hue = hsb[0];
            if (hsb[2] > 0) sat = hsb[1];
            val = hsb[2];
            alpha = (c >>> 24) / 255f;
        }
        if (!hex.isFocused()) hex.setText(hexText(c));
    }

    private String hexText(int c) {
        if (fill && c == 0) return "";
        String rgb = String.format(Locale.ROOT, "%06X", c & 0xFFFFFF);
        return c >>> 24 == 255 ? rgb : rgb + String.format(Locale.ROOT, "%02X", c >>> 24);
    }

    private int current() {
        int rgb = Color.HSBtoRGB(hue, sat, val) & 0xFFFFFF;
        return Math.round(alpha * 255) << 24 | rgb;
    }

    private void push() {
        int c = current();
        if (fill && c == 0) c = 0x01000000; // прозрачный чёрный — не "нет", а настоящая заливка
        argb = c;
        if (!hex.isFocused()) hex.setText(hexText(c));
        apply.accept(c);
    }

    boolean contains(int mx, int my) {
        return mx >= x && mx < x + WIDTH && my >= y && my < y + HEIGHT;
    }

    /** true — щелчок внутри (обработан). */
    boolean mouseClicked(int mx, int my, int button) {
        if (!contains(mx, my)) return false;
        hex.mouseClicked(mx, my, button);
        if (button != 0) return true;
        Minecraft mc = Minecraft.getMinecraft();
        if (fill && none.mousePressed(mc, mx, my)) {
            none.playPressSound(mc.getSoundHandler());
            argb = 0;
            alpha = 0;
            hex.setText("");
            apply.accept(0);
            return true;
        }
        int sx = x + 4, sy = y + 4;
        if (my >= sy && my < sy + SV) {
            if (mx >= sx && mx < sx + SV) drag = DRAG_SV;
            else if (mx >= sx + SV + 4 && mx < sx + SV + 4 + BAR) drag = DRAG_HUE;
            else if (mx >= sx + SV + 18 && mx < sx + SV + 18 + BAR) drag = DRAG_ALPHA;
            if (drag != DRAG_NONE) {
                // заливка "нет" -> первый выбор цвета делает её непрозрачной
                if (drag != DRAG_ALPHA && alpha == 0) alpha = 1;
                mouseDragged(mx, my);
            }
            return true;
        }
        int py = y + 127;
        if (my >= py && my < py + CELL * 2 && mx >= x + 4) {
            int i = (my - py) / CELL * 12 + (mx - x - 4) / CELL;
            if (i >= 0 && i < PRESETS.length && (mx - x - 4) / CELL < 12) {
                setFrom(PRESETS[i]);
                push();
            }
        }
        return true;
    }

    void mouseDragged(double mx, double my) {
        if (drag == DRAG_NONE) return;
        double sx = x + 4, sy = y + 4;
        double fx = clamp((mx - sx) / SV), fy = clamp((my - sy) / SV);
        if (drag == DRAG_SV) {
            sat = (float) fx;
            val = (float) (1 - fy);
        } else if (drag == DRAG_HUE) {
            hue = (float) Math.min(fy, 0.9999);
        } else {
            alpha = (float) (1 - fy);
        }
        push();
    }

    void mouseReleased() {
        drag = DRAG_NONE;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    boolean isTyping() {
        return hex.isFocused();
    }

    /** Ввод в поле hex. Enter и Esc снимают фокус. */
    void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER || key == Keyboard.KEY_ESCAPE) {
            hex.setFocused(false);
            hex.setText(hexText(argb));
            return;
        }
        hex.textboxKeyTyped(c, key);
        String s = hex.getText().trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (!s.matches("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) return;
        long v = Long.parseLong(s, 16);
        int c2 = s.length() == 6 ? 0xFF000000 | (int) v : (int) (v >>> 8) & 0xFFFFFF | (int) (v & 0xFF) << 24;
        setFrom(c2);
        push();
    }

    void updateCursor() {
        hex.updateCursorCounter();
    }

    void draw(Minecraft mc, int mx, int my) {
        int bg = 0xF0101010, edge = 0xFF505050;
        Gui.drawRect(x, y, x + WIDTH, y + HEIGHT, bg);
        Gui.drawRect(x, y, x + WIDTH, y + 1, edge);
        Gui.drawRect(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, edge);
        Gui.drawRect(x, y, x + 1, y + HEIGHT, edge);
        Gui.drawRect(x + WIDTH - 1, y, x + WIDTH, y + HEIGHT, edge);

        int sx = x + 4, sy = y + 4;
        int pure = 0xFF000000 | Color.HSBtoRGB(hue, 1, 1);
        // квадрат: слева направо белый -> чистый тон, сверху вниз — затемнение до чёрного; без рамки
        DrawingWidgets.gradient(sx, sy, sx + SV, sy + SV, 0xFFFFFFFF, pure, pure, 0xFFFFFFFF);
        DrawingWidgets.gradient(sx, sy, sx + SV, sy + SV, 0, 0, 0xFF000000, 0xFF000000);
        // метка — белое кольцо, внутри квадрата целиком (обрезка по краям квадрата)
        double cx = sx + sat * SV, cy = sy + (1 - val) * SV;
        ScaledResolution sr = new ScaledResolution(mc);
        int f = sr.getScaleFactor();
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(sx * f, mc.displayHeight - (sy + SV) * f, SV * f, SV * f);
        DrawingWidgets.frame(cx - 2.5, cy - 2.5, cx + 2.5, cy + 2.5, 0xFFFFFFFF, 0);
        DrawingWidgets.frame(cx - 3.5, cy - 3.5, cx + 3.5, cy + 3.5, 0x60000000, 0);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);

        // тон: шесть отрезков радуги сверху вниз
        int hx = sx + SV + 4;
        for (int i = 0; i < 6; i++) {
            int top = 0xFF000000 | Color.HSBtoRGB(i / 6f, 1, 1), bottom = 0xFF000000 | Color.HSBtoRGB((i + 1) / 6f, 1, 1);
            double y0 = sy + SV * i / 6.0, y1 = sy + SV * (i + 1) / 6.0;
            DrawingWidgets.gradient(hx, y0, hx + BAR, y1, top, top, bottom, bottom);
        }
        marker(hx, sy + hue * SV);

        // прозрачность: сверху непрозрачный цвет, снизу прозрачный
        int ax = hx + BAR + 4, rgb = Color.HSBtoRGB(hue, sat, val) & 0xFFFFFF;
        DrawingWidgets.checker(ax, sy, ax + BAR, sy + SV, ax, sy, 2.5);
        DrawingWidgets.gradient(ax, sy, ax + BAR, sy + SV, 0xFF000000 | rgb, 0xFF000000 | rgb, rgb, rgb);
        marker(ax, sy + (1 - alpha) * SV);

        mc.fontRenderer.drawStringWithShadow("#", x + 5, y + 112, DrawingWidgets.HINT);
        hex.drawTextBox();
        if (fill) {
            none.drawButton(mc, mx, my, 0);
        } else {
            Gui.drawRect(x + 77, y + 109, x + 91, y + 123, 0xFF000000);
            DrawingWidgets.swatch(x + 78, y + 110, 12, 12, argb, false);
        }

        int py = y + 127;
        for (int i = 0; i < PRESETS.length; i++) {
            int px = x + 4 + i % 12 * CELL, cy2 = py + i / 12 * CELL;
            Gui.drawRect(px, cy2, px + CELL - 2, cy2 + CELL - 2, 0xFF000000);
            Gui.drawRect(px + 1, cy2 + 1, px + CELL - 3, cy2 + CELL - 3, PRESETS[i]);
        }
    }

    private static void marker(int bx, double my) {
        DrawingWidgets.fill(bx - 1, my - 1.5, bx + BAR + 1, my + 1.5, 0xFF000000);
        DrawingWidgets.fill(bx - 1, my - 0.5, bx + BAR + 1, my + 0.5, 0xFFFFFFFF);
    }
}
