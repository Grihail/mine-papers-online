package com.grihail.minepapers.client;

/** Примитивы рисования редактора рисунка (холст DrawingView, пипетка DrawingPicker, меню DrawingMenus) — без классов игры. Координаты — единицы GUI, дробные. Версия рисует их своими средствами: старые — OpenGL напрямую, новые — через GuiGraphics. Иконки — textures/gui/drawing.png (256x64): ряд 0 — инструменты по порядку DrawingEditor.Tool, ряд 1 — мелкие кнопки (ICON_*). */
public abstract class DrawingPaint {

    /** Размер drawing.png. */
    public static final int ICONS_W = 256, ICONS_H = 64;
    /** Иконки ряда 1 (номер по горизонтали). */
    public static final int ICON_UNDO = 0, ICON_REDO = 1, ICON_FIT = 2, ICON_BOLD = 3, ICON_ITALIC = 4, ICON_NONE = 5;

    /** Цвета панелей, рамок выделения и текста. С непрозрачностью: новые версии без неё текст не рисуют. */
    public static final int BAR = 0xA0000000, BAR_EDGE = 0x60000000, SELECT = 0xFF3A8EFF, TEXT = 0xFFE0E0E0, HINT = 0xFFA0A0A0,
        ERROR = 0xFFFF6060;

    /** Единиц GUI в пикселе экрана: толщина линий и обводок. */
    public double pixel = 1;

    /** Заливка прямоугольника. */
    public abstract void fill(double x0, double y0, double x1, double y1, int argb);

    /** Залитый параллелограмм по углам xy (x, y по кругу; четвёртый угол — p0 + p2 - p1): подсветка букв повёрнутого текста, отрезки линий. */
    public abstract void quad(double[] xy, int argb);

    /** Градиент по углам (левый верхний, правый верхний, правый нижний, левый нижний). Нужны только вертикальный (tl == tr, bl == br) и горизонтальный (tl == bl, tr == br). */
    public abstract void gradient(double x0, double y0, double x1, double y1, int tl, int tr, int br, int bl);

    /** Шахматка прозрачности в прямоугольнике: клетки по cell единиц, привязаны к точке (ox, oy); белые и светло-серые, как под прозрачной картинкой. */
    public abstract void checker(double x0, double y0, double x1, double y1, double ox, double oy, double cell);

    /** Иконка 16x16 (col, row) из drawing.png в (x, y) с прозрачностью alpha. */
    public abstract void icon(double x, double y, int col, int row, float alpha);

    /** Иконка (col, row), растянутая на прямоугольник. */
    public abstract void icon(double x0, double y0, double x1, double y1, int col, int row);

    /** Строка шрифтом игры; color — ARGB. */
    public abstract void text(String s, int x, int y, int color, boolean shadow);

    public abstract int textWidth(String s);

    /** Начало строки не шире width. */
    public abstract String trim(String s, int width);

    /** Рисовать только внутри прямоугольника (до endScissor). */
    public abstract void scissor(int x0, int y0, int x1, int y1);

    public abstract void endScissor();

    /** Ломаная (closed — замкнутая) в пиксель экрана толщиной; stipple — 16-битный штрих (бит на пиксель экрана, как glLineStipple), 0 — сплошная. Версия может нарисовать её линиями OpenGL; по умолчанию — отрезками-параллелограммами. */
    public void lines(double[] xy, boolean closed, int argb, int stipple) {
        int n = xy.length / 2;
        if (n < 2) return;
        double w = pixel, run = 0;
        int segments = closed ? n : n - 1;
        for (int i = 0; i < segments; i++) {
            double x0 = xy[i * 2], y0 = xy[i * 2 + 1];
            int j = (i + 1) % n;
            double x1 = xy[j * 2], y1 = xy[j * 2 + 1];
            double len = Math.hypot(x1 - x0, y1 - y0);
            if (len <= 0) continue;
            if (stipple == 0) {
                segment(x0, y0, x1, y1, len, w, argb);
                continue;
            }
            // штрих — по пикселям экрана вдоль всей ломаной, как у glLineStipple; подряд идущие пиксели штриха — одним отрезком
            double ux = (x1 - x0) / len, uy = (y1 - y0) / len;
            double t = 0, dash = -1;
            while (t < len) {
                long px = (long) Math.floor((run + t) / w);
                double next = Math.min(len, (px + 1) * w - run);
                if (next <= t) next = Math.min(len, t + w);
                boolean on = (stipple >> (int) (px & 15) & 1) != 0;
                if (on && dash < 0) dash = t;
                if (!on && dash >= 0) {
                    segment(x0 + ux * dash, y0 + uy * dash, x0 + ux * t, y0 + uy * t, t - dash, w, argb);
                    dash = -1;
                }
                t = next;
            }
            if (dash >= 0 && len - dash > 0) segment(x0 + ux * dash, y0 + uy * dash, x1, y1, len - dash, w, argb);
            run += len;
        }
    }

    /** Отрезок толщиной width — прямоугольник вдоль него (по половине толщины в стороны, полпикселя продления на концах). */
    private void segment(double x0, double y0, double x1, double y1, double len, double width, int argb) {
        double ux = (x1 - x0) / len, uy = (y1 - y0) / len, h = width / 2;
        double nx = -uy * h, ny = ux * h;
        double ax = x0 - ux * h, ay = y0 - uy * h, bx = x1 + ux * h, by = y1 + uy * h;
        quad(new double[] { ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny }, argb);
    }

    /** Рамка прямоугольника линией в пиксель экрана. */
    public void frame(double x0, double y0, double x1, double y1, int argb, int stipple) {
        lines(new double[] { x0, y0, x1, y0, x1, y1, x0, y1 }, true, argb, stipple);
    }

    /** Окружность (эллипс) линией в пиксель экрана. */
    public void ellipse(double cx, double cy, double rx, double ry, int argb) {
        int n = 40;
        double[] xy = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            xy[i * 2] = cx + Math.cos(a) * rx;
            xy[i * 2 + 1] = cy + Math.sin(a) * ry;
        }
        lines(xy, true, argb, 0);
    }

    /** Образец цвета: шахматка под прозрачным; none — "нет" (белый с красной чертой из drawing.png). */
    public void swatch(int x, int y, int w, int h, int argb, boolean none) {
        if (none) {
            icon(x, y, x + w, y + h, ICON_NONE, 1);
            return;
        }
        if (argb >>> 24 < 255) checker(x, y, x + w, y + h, x, y, 3);
        fill(x, y, x + w, y + h, argb);
    }
}
