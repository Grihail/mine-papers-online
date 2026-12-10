package com.grihail.minepapers.drawing;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/** Операции над растровым слоем (BufferedImage TYPE_INT_ARGB, цвета не премультиплицированы). Всё режется по необязательному прямоугольнику clip (выделение); null — весь слой. Методы возвращают изменённый прямоугольник или null, если ничего не изменилось. */
public final class RasterOps {

    private RasterOps() {}

    /** Пиксели слоя напрямую (только для картинок TYPE_INT_ARGB, созданных нами). */
    public static int[] pixels(BufferedImage img) {
        return ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
    }

    public static BufferedImage newImage(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    }

    /** Копия любой картинки в TYPE_INT_ARGB. */
    public static BufferedImage toArgb(BufferedImage src) {
        BufferedImage out = newImage(src.getWidth(), src.getHeight());
        int[] dst = pixels(out);
        src.getRGB(0, 0, src.getWidth(), src.getHeight(), dst, 0, src.getWidth());
        return out;
    }

    /** Область, куда можно рисовать: clip внутри слоя. Пустая — рисовать некуда. */
    public static Rectangle area(BufferedImage img, Rectangle clip) {
        Rectangle all = new Rectangle(0, 0, img.getWidth(), img.getHeight());
        return clip == null ? all : all.intersection(clip);
    }

    public static Rectangle union(Rectangle a, Rectangle b) {
        if (a == null || a.isEmpty()) return b == null || b.isEmpty() ? null : new Rectangle(b);
        if (b == null || b.isEmpty()) return new Rectangle(a);
        return a.union(b);
    }

    // ---- смешивание ----

    /** Цвет color с покрытием cov (0..255) поверх dst (SRC_OVER, без премультипликации). */
    public static int blend(int dst, int color, int cov) {
        int ca = (color >>> 24) * cov;
        if (ca == 0) return dst;
        if (ca == 255 * 255) return color;
        double sa = ca / (255.0 * 255.0);
        double da = (dst >>> 24) / 255.0;
        double oa = sa + da * (1 - sa);
        if (oa <= 0) return 0;
        double k = da * (1 - sa);
        int r = (int) Math.round((((color >> 16) & 0xFF) * sa + ((dst >> 16) & 0xFF) * k) / oa);
        int g = (int) Math.round((((color >> 8) & 0xFF) * sa + ((dst >> 8) & 0xFF) * k) / oa);
        int b = (int) Math.round(((color & 0xFF) * sa + (dst & 0xFF) * k) / oa);
        int a = (int) Math.round(oa * 255);
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** Ластик: убирает альфу пикселя на долю cov (0..255). */
    public static int erase(int dst, int cov) {
        if (cov <= 0) return dst;
        if (cov >= 255) return 0;
        int a = (int) Math.round((dst >>> 24) * (255 - cov) / 255.0);
        return a == 0 ? 0 : a << 24 | (dst & 0xFFFFFF);
    }

    /** Маска одного мазка: покрытие копится максимумом, поэтому самопересечения не темнеют. На отпускании мазок накладывается на слой цветом (с его альфой) или стирает. */
    public static final class Mask {
        public final int width, height;
        private final byte[] cov;
        private final Rectangle area;
        /** Выделение произвольной формы: мазок только внутри него; null — только прямоугольник area. */
        private Selection sel;
        private Rectangle bounds;

        public Mask(int width, int height, Rectangle clip) {
            this.width = width;
            this.height = height;
            this.cov = new byte[width * height];
            Rectangle all = new Rectangle(0, 0, width, height);
            this.area = clip == null ? all : all.intersection(clip);
        }

        /** Мазок только внутри выделения sel (null — весь слой). */
        public Mask(int width, int height, Selection sel) {
            this(width, height, sel == null ? null : sel.bounds());
            this.sel = sel;
        }

        /** Всё, что мазок закрыл; null — ничего. */
        public Rectangle bounds() {
            return bounds == null ? null : new Rectangle(bounds);
        }

        public int coverage(int x, int y) {
            return cov[y * width + x] & 0xFF;
        }

        private void put(int x, int y, int c) {
            if (sel != null && !sel.contains(x, y)) return;
            int i = y * width + x;
            if ((cov[i] & 0xFF) < c) cov[i] = (byte) c;
        }

        private Rectangle grow(Rectangle r) {
            if (r == null || r.isEmpty()) return null;
            bounds = union(bounds, r);
            return r;
        }

        /** Карандаш: отрезок Брезенхема между пикселями, в каждой точке квадрат size x size (размер 1 — один пиксель). */
        public Rectangle pencil(int x0, int y0, int x1, int y1, int size) {
            size = Math.max(1, size);
            int off = (size - 1) / 2;
            Rectangle changed = null;
            int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
            int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
            int err = dx + dy, x = x0, y = y0;
            while (true) {
                Rectangle sq = new Rectangle(x - off, y - off, size, size).intersection(area);
                if (!sq.isEmpty()) {
                    for (int yy = sq.y; yy < sq.y + sq.height; yy++) {
                        for (int xx = sq.x; xx < sq.x + sq.width; xx++) put(xx, yy, 255);
                    }
                    changed = union(changed, sq);
                }
                if (x == x1 && y == y1) break;
                int e2 = 2 * err;
                if (e2 >= dy) {
                    err += dy;
                    x += sx;
                }
                if (e2 <= dx) {
                    err += dx;
                    y += sy;
                }
            }
            return grow(changed);
        }

        /** Круглый мазок толщиной width от (x0, y0) до (x1, y1); antialias — мягкий край в один пиксель, иначе жёсткий круг. */
        public Rectangle round(double x0, double y0, double x1, double y1, double width, boolean antialias) {
            double r = Math.max(0.5, width / 2);
            int minX = (int) Math.floor(Math.min(x0, x1) - r - 1), minY = (int) Math.floor(Math.min(y0, y1) - r - 1);
            int maxX = (int) Math.ceil(Math.max(x0, x1) + r + 1), maxY = (int) Math.ceil(Math.max(y0, y1) + r + 1);
            Rectangle box = new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1).intersection(area);
            if (box.isEmpty()) return null;
            double vx = x1 - x0, vy = y1 - y0, len2 = vx * vx + vy * vy;
            int cMinX = Integer.MAX_VALUE, cMinY = Integer.MAX_VALUE, cMaxX = Integer.MIN_VALUE, cMaxY = Integer.MIN_VALUE;
            for (int y = box.y; y < box.y + box.height; y++) {
                double py = y + 0.5;
                for (int x = box.x; x < box.x + box.width; x++) {
                    double px = x + 0.5;
                    double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - x0) * vx + (py - y0) * vy) / len2));
                    double d = Math.hypot(px - (x0 + vx * t), py - (y0 + vy * t));
                    int c;
                    if (antialias) c = (int) Math.round(Math.max(0, Math.min(1, r + 0.5 - d)) * 255);
                    else c = d <= r ? 255 : 0;
                    if (c > 0) {
                        put(x, y, c);
                        if (x < cMinX) cMinX = x;
                        if (y < cMinY) cMinY = y;
                        if (x > cMaxX) cMaxX = x;
                        if (y > cMaxY) cMaxY = y;
                    }
                }
            }
            if (cMaxX < cMinX) return null;
            return grow(new Rectangle(cMinX, cMinY, cMaxX - cMinX + 1, cMaxY - cMinY + 1));
        }

        /** out = слой src плюс мазок в прямоугольнике r: краской color или ластиком (erase). src и out могут быть одной картинкой. */
        public void composite(BufferedImage src, BufferedImage out, Rectangle r, int color, boolean erase) {
            if (r == null) return;
            r = r.intersection(new Rectangle(0, 0, width, height));
            int[] s = pixels(src), o = pixels(out);
            for (int y = r.y; y < r.y + r.height; y++) {
                for (int x = r.x; x < r.x + r.width; x++) {
                    int i = y * width + x;
                    int c = cov[i] & 0xFF;
                    o[i] = c == 0 ? s[i] : erase ? RasterOps.erase(s[i], c) : blend(s[i], color, c);
                }
            }
        }

        /** Наложить весь мазок на слой. */
        public Rectangle apply(BufferedImage img, int color, boolean erase) {
            Rectangle b = bounds();
            composite(img, img, b, color, erase);
            return b;
        }
    }

    // ---- готовые операции одним вызовом ----

    /** Карандаш: жёсткие пиксели, квадрат size. */
    public static Rectangle pencil(BufferedImage img, int x0, int y0, int x1, int y1, int size, int color, Rectangle clip) {
        Mask m = new Mask(img.getWidth(), img.getHeight(), clip);
        m.pencil(x0, y0, x1, y1, size);
        return m.apply(img, color, false);
    }

    /** Кисть: круглый сглаженный мазок. */
    public static Rectangle brush(BufferedImage img, double x0, double y0, double x1, double y1, double width, int color, Rectangle clip) {
        Mask m = new Mask(img.getWidth(), img.getHeight(), clip);
        m.round(x0, y0, x1, y1, width, true);
        return m.apply(img, color, false);
    }

    /** Ластик: круглый, убирает альфу. */
    public static Rectangle eraser(BufferedImage img, double x0, double y0, double x1, double y1, double width, Rectangle clip) {
        Mask m = new Mask(img.getWidth(), img.getHeight(), clip);
        m.round(x0, y0, x1, y1, width, true);
        return m.apply(img, 0, true);
    }

    // ---- заливка ----

    /** Область заливки: маска пикселей и её рамка. */
    public static final class Region {
        public final boolean[] mask;
        public final Rectangle bounds;

        Region(boolean[] mask, Rectangle bounds) {
            this.mask = mask;
            this.bounds = bounds;
        }
    }

    /** Разница двух цветов 0..255: наибольшая по каналам; два прозрачных пикселя равны. */
    static int difference(int a, int b) {
        if (a >>> 24 == 0 && b >>> 24 == 0) return 0;
        int d = Math.abs((a >>> 24) - (b >>> 24));
        d = Math.max(d, Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)));
        d = Math.max(d, Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF)));
        return Math.max(d, Math.abs((a & 0xFF) - (b & 0xFF)));
    }

    /** Связная (4 соседа) область вокруг (x, y) с цветом, близким к цвету точки: tolerance 0..100 %. null — точка вне слоя или clip. */
    public static Region floodRegion(BufferedImage img, int x, int y, int tolerance, Rectangle clip) {
        return floodRegion(img, x, y, tolerance, clip, null);
    }

    /** То же внутри выделения произвольной формы (null — весь слой). */
    public static Region floodRegion(BufferedImage img, int x, int y, int tolerance, Selection sel) {
        return floodRegion(img, x, y, tolerance, sel == null ? null : sel.bounds(), sel);
    }

    private static Region floodRegion(BufferedImage img, int x, int y, int tolerance, Rectangle clip, Selection sel) {
        Rectangle area = area(img, clip);
        if (!area.contains(x, y) || sel != null && !sel.contains(x, y)) return null;
        int w = img.getWidth();
        int[] p = pixels(img);
        int seed = p[y * w + x];
        int limit = (int) Math.round(Math.max(0, Math.min(100, tolerance)) * 255 / 100.0);
        boolean[] mask = new boolean[w * img.getHeight()];
        int[] stack = new int[64];
        int top = 0;
        stack[top++] = y * w + x;
        mask[y * w + x] = true;
        int minX = x, minY = y, maxX = x, maxY = y;
        int ax0 = area.x, ay0 = area.y, ax1 = area.x + area.width, ay1 = area.y + area.height;
        while (top > 0) {
            int i = stack[--top];
            int cx = i % w, cy = i / w;
            if (cx < minX) minX = cx;
            if (cx > maxX) maxX = cx;
            if (cy < minY) minY = cy;
            if (cy > maxY) maxY = cy;
            for (int k = 0; k < 4; k++) {
                int nx = cx + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = cy + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < ax0 || ny < ay0 || nx >= ax1 || ny >= ay1) continue;
                int j = ny * w + nx;
                if (mask[j] || difference(p[j], seed) > limit || sel != null && !sel.contains(nx, ny)) continue;
                mask[j] = true;
                if (top == stack.length) stack = java.util.Arrays.copyOf(stack, stack.length * 2);
                stack[top++] = j;
            }
        }
        return new Region(mask, new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1));
    }

    /** Закрасить область цветом (поверх, с его альфой). */
    public static Rectangle fillRegion(BufferedImage img, Region region, int color) {
        int w = img.getWidth();
        int[] p = pixels(img);
        Rectangle b = region.bounds;
        for (int y = b.y; y < b.y + b.height; y++) {
            for (int x = b.x; x < b.x + b.width; x++) {
                int i = y * w + x;
                if (region.mask[i]) p[i] = blend(p[i], color, 255);
            }
        }
        return new Rectangle(b);
    }

    /** Заливка одним вызовом. */
    public static Rectangle floodFill(BufferedImage img, int x, int y, int color, int tolerance, Rectangle clip) {
        Region r = floodRegion(img, x, y, tolerance, clip);
        return r == null ? null : fillRegion(img, r, color);
    }

    // ---- области ----

    /** Пиксели прямоугольника (построчно); r должен лежать внутри слоя. */
    public static int[] region(BufferedImage img, Rectangle r) {
        int[] out = new int[r.width * r.height];
        int w = img.getWidth();
        int[] p = pixels(img);
        for (int y = 0; y < r.height; y++) System.arraycopy(p, (r.y + y) * w + r.x, out, y * r.width, r.width);
        return out;
    }

    /** Вернуть пиксели прямоугольника. */
    public static void putRegion(BufferedImage img, Rectangle r, int[] data) {
        int w = img.getWidth();
        int[] p = pixels(img);
        for (int y = 0; y < r.height; y++) System.arraycopy(data, y * r.width, p, (r.y + y) * w + r.x, r.width);
    }

    /** Копия прямоугольника отдельной картинкой (часть вне слоя прозрачна). */
    public static BufferedImage copy(BufferedImage img, Rectangle r) {
        BufferedImage out = newImage(Math.max(1, r.width), Math.max(1, r.height));
        Rectangle in = r.intersection(new Rectangle(0, 0, img.getWidth(), img.getHeight()));
        if (in.isEmpty()) return out;
        int[] src = pixels(img), dst = pixels(out);
        int w = img.getWidth();
        for (int y = in.y; y < in.y + in.height; y++) {
            System.arraycopy(src, y * w + in.x, dst, (y - r.y) * out.getWidth() + (in.x - r.x), in.width);
        }
        return out;
    }

    /** Очистить прямоугольник (прозрачные пиксели). */
    public static Rectangle clear(BufferedImage img, Rectangle r) {
        Rectangle in = r.intersection(new Rectangle(0, 0, img.getWidth(), img.getHeight()));
        if (in.isEmpty()) return null;
        int[] p = pixels(img);
        int w = img.getWidth();
        for (int y = in.y; y < in.y + in.height; y++) java.util.Arrays.fill(p, y * w + in.x, y * w + in.x + in.width, 0);
        return in;
    }

    /** Очистить выбранные пиксели выделения. Возвращает изменённую рамку или null. */
    public static Rectangle clear(BufferedImage img, Selection sel) {
        if (sel.isRect()) return clear(img, sel.bounds());
        Rectangle in = sel.within(img.getWidth(), img.getHeight());
        if (in.isEmpty()) return null;
        int[] p = pixels(img);
        int w = img.getWidth();
        for (int y = in.y; y < in.y + in.height; y++) {
            for (int x = in.x; x < in.x + in.width; x++) if (sel.contains(x, y)) p[y * w + x] = 0;
        }
        return in;
    }

    /** Оставить в картинке (её угол лежит в (ox, oy) документа) только пиксели выделения, остальные сделать прозрачными. */
    public static void keepInside(BufferedImage img, Selection sel, int ox, int oy) {
        if (sel == null) return;
        int[] p = pixels(img);
        int w = img.getWidth(), h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) if (!sel.contains(ox + x, oy + y)) p[y * w + x] = 0;
        }
    }

    /** Наложить картинку src левым верхним углом в (x, y) поверх слоя. */
    public static Rectangle paste(BufferedImage img, BufferedImage src, int x, int y, Rectangle clip) {
        Rectangle in = area(img, clip).intersection(new Rectangle(x, y, src.getWidth(), src.getHeight()));
        if (in.isEmpty()) return null;
        int[] p = pixels(img);
        int w = img.getWidth(), sw = src.getWidth();
        int[] s = src.getType() == BufferedImage.TYPE_INT_ARGB ? pixels(src) : pixels(toArgb(src));
        for (int yy = in.y; yy < in.y + in.height; yy++) {
            for (int xx = in.x; xx < in.x + in.width; xx++) {
                int i = yy * w + xx;
                p[i] = blend(p[i], s[(yy - y) * sw + (xx - x)], 255);
            }
        }
        return in;
    }

    /** Новый размер слоя без сглаживания (ближайший пиксель). */
    public static BufferedImage resample(BufferedImage img, int newW, int newH) {
        BufferedImage out = newImage(newW, newH);
        int w = img.getWidth(), h = img.getHeight();
        int[] s = pixels(img), d = pixels(out);
        for (int y = 0; y < newH; y++) {
            int sy = Math.min(h - 1, (int) ((y + 0.5) * h / newH));
            for (int x = 0; x < newW; x++) {
                int sx = Math.min(w - 1, (int) ((x + 0.5) * w / newW));
                d[y * newW + x] = s[sy * w + sx];
            }
        }
        return out;
    }

    /** Рамка непрозрачных пикселей в прямоугольнике r (null — весь слой); null — там всё прозрачно. */
    public static Rectangle contentBounds(BufferedImage img, Rectangle r) {
        int w = img.getWidth();
        Rectangle in = r == null ? new Rectangle(0, 0, w, img.getHeight()) : r.intersection(new Rectangle(0, 0, w, img.getHeight()));
        int[] p = pixels(img);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        for (int y = in.y; y < in.y + in.height; y++) {
            int row = y * w;
            for (int x = in.x; x < in.x + in.width; x++) {
                if (p[row + x] >>> 24 == 0) continue;
                if (x < minX) minX = x;
                if (x > maxX) maxX = x;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
            }
        }
        return maxX < 0 ? null : new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    /** Слой целиком прозрачный. */
    public static boolean isClear(BufferedImage img) {
        for (int v : pixels(img)) if (v >>> 24 != 0) return false;
        return true;
    }
}
