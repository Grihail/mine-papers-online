package com.grihail.minepapers.drawing;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Выделение растра: маска пикселей (пиксель выбран, если его центр внутри области) и контуры для "муравьёв".
 * Прямоугольная рамка — частный случай (маски нет, выбран весь прямоугольник). Выделения складываются, вычитаются и пересекаются
 * (Shift, Alt, Shift+Alt, как в Photoshop): тогда контуров несколько, с дырами. Неизменяемо: сдвиг даёт новое выделение
 * с той же маской. Может выходить за документ (пока пиксели плавают); операции сами режут его по слою.
 */
public final class Selection {

    /** Как новое выделение сочетается с прежним. */
    public enum Op {
        REPLACE, ADD, SUBTRACT, INTERSECT
    }

    /** Рамка выбранных пикселей. */
    private final Rectangle bounds;
    /** Выбранные пиксели внутри bounds построчно; null — выбран весь прямоугольник. */
    private final boolean[] bits;
    /** Область в координатах документа (наружу не отдаётся: Area изменяема). */
    private final Area area;
    /** Замкнутые контуры области (x, y подряд). */
    private final double[][] outlines;

    private Selection(Rectangle bounds, boolean[] bits, Area area, double[][] outlines) {
        this.bounds = bounds;
        this.bits = bits;
        this.area = area;
        this.outlines = outlines;
    }

    /** Прямоугольное выделение; null — пустой прямоугольник. */
    public static Selection rect(Rectangle r) {
        if (r == null || r.isEmpty()) return null;
        double[] o = { r.x, r.y, r.x + r.width, r.y, r.x + r.width, r.y + r.height, r.x, r.y + r.height };
        return new Selection(new Rectangle(r), null, new Area(r), new double[][] { o });
    }

    /** Эллипс, вписанный в прямоугольник r; null — пустой прямоугольник или ни одного пикселя. */
    public static Selection ellipse(Rectangle r) {
        if (r == null || r.isEmpty()) return null;
        // контур — многоугольник по эллипсу: им же строится маска, чтобы "муравьи" шли ровно по её краю
        int n = Math.max(24, Math.min(256, (int) Math.ceil(Math.PI * (r.width + r.height) / 3)));
        double cx = r.x + r.width / 2.0, cy = r.y + r.height / 2.0, rx = r.width / 2.0, ry = r.height / 2.0;
        double[] pts = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            pts[i * 2] = cx + Math.cos(a) * rx;
            pts[i * 2 + 1] = cy + Math.sin(a) * ry;
        }
        return lasso(pts);
    }

    /** Свободное выделение (лассо) по точкам пути (x, y подряд), путь замыкается сам. null — меньше трёх точек или ни одного пикселя. */
    public static Selection lasso(double[] pts) {
        if (pts == null || pts.length < 6) return null;
        Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);
        path.moveTo(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) path.lineTo(pts[i], pts[i + 1]);
        path.closePath();
        return of(new Area(path));
    }

    /** Сочетание прежнего выделения base с новым made; null — ничего не выбрано. */
    public static Selection combine(Selection base, Selection made, Op op) {
        if (op == Op.REPLACE || base == null && op == Op.ADD) return made;
        if (base == null) return null;
        if (made == null) return op == Op.INTERSECT ? null : base;
        Area a = new Area(base.area);
        if (op == Op.ADD) a.add(made.area);
        else if (op == Op.SUBTRACT) a.subtract(made.area);
        else a.intersect(made.area);
        return of(a);
    }

    /** Выделение по области: маска из пикселей, чей центр внутри; ровный целочисленный прямоугольник — без маски. */
    private static Selection of(Area a) {
        if (a.isEmpty()) return null;
        Rectangle b = a.getBounds();
        if (a.isRectangular() && a.getBounds2D().equals(new java.awt.geom.Rectangle2D.Double(b.x, b.y, b.width, b.height))) return rect(b);
        int x0 = b.x, y0 = b.y, w = b.width + 1, h = b.height + 1;
        if ((long) w * h > 64L * 1024 * 1024) return null;
        // заливка Java2D без сглаживания закрашивает пиксели, чей центр внутри контура
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(java.awt.Color.WHITE);
        g.translate(-x0, -y0);
        g.fill(a);
        g.dispose();
        byte[] px = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
        int cMinX = Integer.MAX_VALUE, cMinY = Integer.MAX_VALUE, cMaxX = -1, cMaxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (px[y * w + x] == 0) continue;
                if (x < cMinX) cMinX = x;
                if (x > cMaxX) cMaxX = x;
                if (y < cMinY) cMinY = y;
                if (y > cMaxY) cMaxY = y;
            }
        }
        if (cMaxX < 0) return null;
        // маска обрезается до выбранных пикселей
        int bw = cMaxX - cMinX + 1, bh = cMaxY - cMinY + 1;
        boolean[] bits = new boolean[bw * bh];
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) bits[y * bw + x] = px[(y + cMinY) * w + x + cMinX] != 0;
        }
        return new Selection(new Rectangle(x0 + cMinX, y0 + cMinY, bw, bh), bits, a, loops(a));
    }

    /** Замкнутые контуры области. */
    private static double[][] loops(Area a) {
        List<double[]> out = new ArrayList<>();
        double[] cur = new double[16], c = new double[6];
        int n = 0;
        for (PathIterator it = a.getPathIterator(null, 0.05); !it.isDone(); it.next()) {
            int seg = it.currentSegment(c);
            if (seg == PathIterator.SEG_MOVETO) {
                if (n >= 6) out.add(Arrays.copyOf(cur, n));
                n = 0;
            } else if (seg == PathIterator.SEG_CLOSE) {
                if (n >= 6) out.add(Arrays.copyOf(cur, n));
                n = 0;
                continue;
            }
            if (n + 2 > cur.length) cur = Arrays.copyOf(cur, cur.length * 2);
            cur[n++] = c[0];
            cur[n++] = c[1];
        }
        if (n >= 6) out.add(Arrays.copyOf(cur, n));
        return out.toArray(new double[0][]);
    }

    /** Область выделения в координатах документа (копия): ею выделение захватывает объекты. */
    public Area area() {
        return new Area(area);
    }

    /** Рамка выбранных пикселей (копия). */
    public Rectangle bounds() {
        return new Rectangle(bounds);
    }

    /** Прямоугольное (без маски). */
    public boolean isRect() {
        return bits == null;
    }

    /** Контуры для "муравьёв": замкнутые линии, точки документа (x, y подряд). */
    public double[][] outlines() {
        double[][] out = new double[outlines.length][];
        for (int i = 0; i < out.length; i++) out[i] = outlines[i].clone();
        return out;
    }

    /** Выбран ли пиксель (px, py). */
    public boolean contains(int px, int py) {
        if (!bounds.contains(px, py)) return false;
        return bits == null || bits[(py - bounds.y) * bounds.width + (px - bounds.x)];
    }

    /** Точка документа внутри выделения (по пикселю под ней). */
    public boolean contains(double x, double y) {
        return contains((int) Math.floor(x), (int) Math.floor(y));
    }

    /** То же выделение, сдвинутое на (dx, dy). */
    public Selection translate(int dx, int dy) {
        if (dx == 0 && dy == 0) return this;
        double[][] o = outlines();
        for (double[] l : o) {
            for (int i = 0; i < l.length; i += 2) {
                l[i] += dx;
                l[i + 1] += dy;
            }
        }
        Rectangle b = new Rectangle(bounds);
        b.translate(dx, dy);
        return new Selection(b, bits, area.createTransformedArea(AffineTransform.getTranslateInstance(dx, dy)), o);
    }

    /** Часть рамки внутри слоя w x h (может быть пустой). */
    public Rectangle within(int w, int h) {
        return bounds.intersection(new Rectangle(0, 0, w, h));
    }

    /** Примерный вес в памяти (для истории отмены). */
    long bytes() {
        long b = 96 + (bits == null ? 0 : bits.length);
        for (double[] l : outlines) b += 16 + l.length * 8L;
        return b;
    }
}
