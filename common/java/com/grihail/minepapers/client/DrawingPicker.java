package com.grihail.minepapers.client;

import java.awt.Color;
import java.util.Locale;
import java.util.function.IntConsumer;

/** Всплывающая пипетка цвета под образцом верхней панели редактора рисунка: квадрат насыщенность/яркость, полоса тона, полоса прозрачности, поле hex (RRGGBB или RRGGBBAA) и ряд готовых цветов. У заливки — кнопка "Нет" (цвет 0). Каждое изменение сразу уходит в apply. Поле hex и кнопку "Нет" (виджеты игры) держит версия: они стоят в HEX_* и NONE_*, текст поля — hex(), ввод в него — typed(), нажатие "Нет" — pressNone(). */
public final class DrawingPicker {

    public static final int WIDTH = 136, HEIGHT = 150;
    /** Поле hex и кнопка "Нет" — от левого верхнего угла пипетки. */
    public static final int HEX_X = 13, HEX_Y = 110, HEX_W = 58, HEX_H = 12, HEX_MAX = 9;
    public static final int NONE_X = WIDTH - 4 - 44, NONE_Y = 108, NONE_W = 44, NONE_H = 16;
    private static final int SV = 100, BAR = 10, CELL = 11;
    private static final int[] PRESETS = {
        0xFF000000, 0xFF404040, 0xFF808080, 0xFFC0C0C0, 0xFFFFFFFF, 0xFF7F3F00, 0xFFFF0000, 0xFFFF8000, 0xFFFFFF00, 0xFF80FF00, 0xFF00C000, 0xFF00FFFF,
        0xFF0080FF, 0xFF0000FF, 0xFF8000FF, 0xFFFF00FF, 0xFFFF80C0, 0xFFFFC080, 0xFFFFE0A0, 0xFF80C0FF, 0xFFC0FFC0, 0xFF004000, 0xFF000080, 0xFF800000
    };
    private static final int DRAG_NONE = 0, DRAG_SV = 1, DRAG_HUE = 2, DRAG_ALPHA = 3;

    public final int x, y;
    /** Пипетка заливки: есть "Нет". */
    public final boolean fill;
    private final IntConsumer apply;
    private float hue, sat, val, alpha;
    /** Последний цвет, отданный в apply или принятый из sync (0 у заливки — "нет"). */
    private int argb;
    private int drag = DRAG_NONE;

    public DrawingPicker(int x, int y, boolean fill, int initial, IntConsumer apply) {
        this.x = x;
        this.y = y;
        this.fill = fill;
        this.apply = apply;
        setFrom(initial);
    }

    /** Цвет поменялся снаружи (отмена, пипетка, другой выделенный объект): показать его, если пользователь сейчас не тянет ползунок. */
    public void sync(int current) {
        if (drag == DRAG_NONE && current != argb) setFrom(current);
    }

    private void setFrom(int c) {
        argb = c;
        if (fill && c == 0) {
            alpha = 0;
            return;
        }
        float[] hsb = Color.RGBtoHSB(c >> 16 & 255, c >> 8 & 255, c & 255, null);
        // у серых тон и насыщенность не определены — оставляем прежние, чтобы ползунок тона не прыгал
        if (hsb[1] > 0 && hsb[2] > 0) hue = hsb[0];
        if (hsb[2] > 0) sat = hsb[1];
        val = hsb[2];
        alpha = (c >>> 24) / 255f;
    }

    /** Текст поля hex для текущего цвета (пусто — заливки нет). Версия ставит его в поле, пока поле не в фокусе. */
    public String hex() {
        return hexText(argb, fill);
    }

    /** RRGGBB, а с прозрачностью — RRGGBBAA; у заливки "нет" — пусто. */
    public static String hexText(int c, boolean fill) {
        if (fill && c == 0) return "";
        String rgb = String.format(Locale.ROOT, "%06X", c & 0xFFFFFF);
        return c >>> 24 == 255 ? rgb : rgb + String.format(Locale.ROOT, "%02X", c >>> 24);
    }

    /** Цвет из текста поля: RRGGBB или RRGGBBAA, можно с "#"; null — не цвет (ещё не дописан). */
    public static Integer parseHex(String text) {
        String s = text.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (!s.matches("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) return null;
        long v = Long.parseLong(s, 16);
        return s.length() == 6 ? 0xFF000000 | (int) v : (int) (v >>> 8) & 0xFFFFFF | (int) (v & 0xFF) << 24;
    }

    private int current() {
        int rgb = Color.HSBtoRGB(hue, sat, val) & 0xFFFFFF;
        return Math.round(alpha * 255) << 24 | rgb;
    }

    private void push() {
        int c = current();
        if (fill && c == 0) c = 0x01000000; // прозрачный чёрный — не "нет", а настоящая заливка
        argb = c;
        apply.accept(c);
    }

    public boolean contains(double mx, double my) {
        return mx >= x && mx < x + WIDTH && my >= y && my < y + HEIGHT;
    }

    /** Над полем hex. */
    public boolean overHex(double mx, double my) {
        return mx >= x + HEX_X && mx < x + HEX_X + HEX_W && my >= y + HEX_Y && my < y + HEX_Y + HEX_H;
    }

    /** Над кнопкой "Нет" (только у заливки). */
    public boolean overNone(double mx, double my) {
        return fill && mx >= x + NONE_X && mx < x + NONE_X + NONE_W && my >= y + NONE_Y && my < y + NONE_Y + NONE_H;
    }

    /** Нажатие левой кнопкой внутри пипетки (квадрат, полосы, готовые цвета; поле и "Нет" — у версии). */
    public void press(double mx, double my) {
        int sx = x + 4, sy = y + 4;
        if (my >= sy && my < sy + SV) {
            if (mx >= sx && mx < sx + SV) drag = DRAG_SV;
            else if (mx >= sx + SV + 4 && mx < sx + SV + 4 + BAR) drag = DRAG_HUE;
            else if (mx >= sx + SV + 18 && mx < sx + SV + 18 + BAR) drag = DRAG_ALPHA;
            if (drag != DRAG_NONE) {
                // заливка "нет" -> первый выбор цвета делает её непрозрачной
                if (drag != DRAG_ALPHA && alpha == 0) alpha = 1;
                drag(mx, my);
            }
            return;
        }
        int py = y + 127;
        int col = (int) Math.floor((mx - x - 4) / CELL), row = (int) Math.floor((my - py) / CELL);
        if (my >= py && row < 2 && mx >= x + 4 && col < 12) {
            int i = row * 12 + col;
            if (i >= 0 && i < PRESETS.length) {
                setFrom(PRESETS[i]);
                push();
            }
        }
    }

    /** Кнопка "Нет" у заливки: заливки нет. */
    public void pressNone() {
        argb = 0;
        alpha = 0;
        apply.accept(0);
    }

    public void drag(double mx, double my) {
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

    public void release() {
        drag = DRAG_NONE;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** Текст поля hex изменился: если это цвет — применить. */
    public void typed(String text) {
        Integer c = parseHex(text);
        if (c == null) return;
        setFrom(c);
        push();
    }

    /** Всё, кроме поля hex и кнопки "Нет" (их версия рисует поверх). */
    public void paint(DrawingPaint p) {
        int bg = 0xF0101010, edge = 0xFF505050;
        p.fill(x, y, x + WIDTH, y + HEIGHT, bg);
        p.fill(x, y, x + WIDTH, y + 1, edge);
        p.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, edge);
        p.fill(x, y, x + 1, y + HEIGHT, edge);
        p.fill(x + WIDTH - 1, y, x + WIDTH, y + HEIGHT, edge);

        int sx = x + 4, sy = y + 4;
        int pure = 0xFF000000 | Color.HSBtoRGB(hue, 1, 1);
        // квадрат: слева направо белый -> чистый тон, сверху вниз — затемнение до чёрного; без рамки
        p.gradient(sx, sy, sx + SV, sy + SV, 0xFFFFFFFF, pure, pure, 0xFFFFFFFF);
        p.gradient(sx, sy, sx + SV, sy + SV, 0, 0, 0xFF000000, 0xFF000000);
        // метка — белое кольцо, внутри квадрата целиком (обрезка по краям квадрата)
        double cx = sx + sat * SV, cy = sy + (1 - val) * SV;
        p.scissor(sx, sy, sx + SV, sy + SV);
        p.frame(cx - 2.5, cy - 2.5, cx + 2.5, cy + 2.5, 0xFFFFFFFF, 0);
        p.frame(cx - 3.5, cy - 3.5, cx + 3.5, cy + 3.5, 0x60000000, 0);
        p.endScissor();

        // тон: шесть отрезков радуги сверху вниз
        int hx = sx + SV + 4;
        for (int i = 0; i < 6; i++) {
            int top = 0xFF000000 | Color.HSBtoRGB(i / 6f, 1, 1), bottom = 0xFF000000 | Color.HSBtoRGB((i + 1) / 6f, 1, 1);
            double y0 = sy + SV * i / 6.0, y1 = sy + SV * (i + 1) / 6.0;
            p.gradient(hx, y0, hx + BAR, y1, top, top, bottom, bottom);
        }
        marker(p, hx, sy + hue * SV);

        // прозрачность: сверху непрозрачный цвет, снизу прозрачный
        int ax = hx + BAR + 4, rgb = Color.HSBtoRGB(hue, sat, val) & 0xFFFFFF;
        p.checker(ax, sy, ax + BAR, sy + SV, ax, sy, 2.5);
        p.gradient(ax, sy, ax + BAR, sy + SV, 0xFF000000 | rgb, 0xFF000000 | rgb, rgb, rgb);
        marker(p, ax, sy + (1 - alpha) * SV);

        p.text("#", x + 5, y + 112, DrawingPaint.HINT, true);
        if (!fill) {
            p.fill(x + 77, y + 109, x + 91, y + 123, 0xFF000000);
            p.swatch(x + 78, y + 110, 12, 12, argb, false);
        }

        int py = y + 127;
        for (int i = 0; i < PRESETS.length; i++) {
            int px = x + 4 + i % 12 * CELL, cy2 = py + i / 12 * CELL;
            p.fill(px, cy2, px + CELL - 2, cy2 + CELL - 2, 0xFF000000);
            p.fill(px + 1, cy2 + 1, px + CELL - 3, cy2 + CELL - 3, PRESETS[i]);
        }
    }

    private static void marker(DrawingPaint p, int bx, double my) {
        p.fill(bx - 1, my - 1.5, bx + BAR + 1, my + 1.5, 0xFF000000);
        p.fill(bx - 1, my - 0.5, bx + BAR + 1, my + 0.5, 0xFFFFFFFF);
    }
}
