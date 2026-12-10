package com.grihail.minepapers.client;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;

import com.grihail.minepapers.drawing.DrawingEditor;
import com.grihail.minepapers.drawing.Selection;
import com.grihail.minepapers.drawing.Shape;
import com.grihail.minepapers.picture.PictureSettings;

/** Холст редактора рисунка без классов игры: вид (зум и сдвиг), картина под рисунком, сведённая редактором стопка, плавающие пиксели и оверлеи выделения. Координаты экрана — единицы GUI (дробные), документа — его пиксели. Версия даёт текстуры (Texture), картинку картины и обрезку; примитивы — через DrawingPaint. */
public abstract class DrawingView {

    public static final double MIN_ZOOM = 0.05, MAX_ZOOM = 64;
    /** Полуразмер ручки выделения в единицах GUI. */
    private static final double HANDLE = 2.5;

    /** Своя текстура версии с чёткими пикселями: создаётся нужного размера, обновляется кусками. */
    public interface Texture {
        /** Есть текстура размера w x h; true — она новая (залить целиком). */
        boolean ensure(int w, int h);

        /** Залить прямоугольник r из img (img того же размера, что текстура). */
        void upload(BufferedImage img, Rectangle r);

        /** Нарисовать целиком в прямоугольник экрана. */
        void draw(double x0, double y0, double x1, double y1);

        void delete();
    }

    /** Чем рисовать. */
    protected final DrawingPaint paint;

    /** Область холста на экране. */
    public int x0, y0, x1, y1;
    /** Единиц GUI на пиксель документа; (ox, oy) — где на экране угол документа (0, 0). */
    public double zoom = 1, ox, oy;

    /** raster — вся стопка рисунка, сведённая редактором (слои и объекты по порядку); floating — плавающие пиксели поверх. */
    private final Texture raster, floating;
    /** Размер текстуры raster (0 — её ещё нет). */
    private int rasterW, rasterH;
    private BufferedImage shownFloating;

    // кэш пикселей картины под рисунком для пипетки
    private Object bgTexture;
    private int[] bgPixels;
    /** Место документа на холсте за этот кадр (PictureMesh.drawingPlacement). */
    private double[] place;

    protected DrawingView(DrawingPaint paint) {
        this.paint = paint;
        this.raster = newTexture();
        this.floating = newTexture();
    }

    /** Новая пустая текстура версии. */
    protected abstract Texture newTexture();

    /** Картинка картины (текстура варианта, ClientHost.uploadTexture) в прямоугольник экрана, кусок (u0, v0)-(u1, v1), с прозрачностью opacity. */
    protected abstract void drawPicture(Object texture, double x0, double y0, double x1, double y1, double u0, double v0, double u1, double v1,
                                        float opacity);

    /** Пиксели текстуры варианта (ARGB, строки сверху вниз) для пипетки. */
    protected abstract int[] readPixels(Object texture, int w, int h);

    public void setArea(int x0, int y0, int x1, int y1) {
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
    }

    public boolean contains(double x, double y) {
        return x >= x0 && x < x1 && y >= y0 && y < y1;
    }

    /** Вписать документ w x h в область с полями. */
    public void fit(int w, int h) {
        double aw = Math.max(1, x1 - x0 - 16), ah = Math.max(1, y1 - y0 - 16);
        zoom = clampZoom(Math.min(aw / w, ah / h));
        ox = (x0 + x1) / 2.0 - w * zoom / 2;
        oy = (y0 + y1) / 2.0 - h * zoom / 2;
    }

    private static double clampZoom(double z) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, z));
    }

    /** Зум к точке экрана (sx, sy): она остаётся над тем же пикселем документа. */
    public void zoomAt(double sx, double sy, double factor) {
        double dx = docX(sx), dy = docY(sy);
        zoom = clampZoom(zoom * factor);
        ox = sx - dx * zoom;
        oy = sy - dy * zoom;
    }

    /** Ctrl+0 — вписать (fit), Ctrl+плюс и Ctrl+минус — зум к центру холста (in: true — ближе). */
    public void zoomCenter(boolean in) {
        zoomAt((x0 + x1) / 2.0, (y0 + y1) / 2.0, in ? 1.25 : 0.8);
    }

    public void pan(double dx, double dy) {
        ox += dx;
        oy += dy;
    }

    public double docX(double sx) {
        return (sx - ox) / zoom;
    }

    public double docY(double sy) {
        return (sy - oy) / zoom;
    }

    public double sx(double docX) {
        return ox + docX * zoom;
    }

    public double sy(double docY) {
        return oy + docY * zoom;
    }

    // ---- рисование ----

    /** Холст целиком. (mx, my) — мышь на экране; mouseIn — она над холстом (контур кисти, подсветка ручки). */
    public void draw(DrawingEditor ed, PictureSettings tile, float opacity, double mx, double my, boolean mouseIn) {
        BufferedImage canvas = ed.canvas();
        int w = canvas.getWidth(), h = canvas.getHeight();
        // сменилось разрешение документа: на экране он остаётся того же размера
        if (rasterW > 0 && (rasterW != w || rasterH != h)) zoom = clampZoom(zoom * rasterW / w);
        Rectangle dirty = ed.takeDirty();
        if (raster.ensure(w, h)) raster.upload(canvas, new Rectangle(0, 0, w, h));
        else if (dirty != null) raster.upload(canvas, dirty.intersection(new Rectangle(0, 0, w, h)));
        rasterW = w;
        rasterH = h;
        updateFloating(ed);

        paint.scissor(x0, y0, x1, y1);
        double dx0 = sx(0), dy0 = sy(0), dx1 = sx(w), dy1 = sy(h);
        paint.checker(Math.max(dx0, x0), Math.max(dy0, y0), Math.min(dx1, x1), Math.min(dy1, y1), dx0, dy0, 6);
        place = placement(tile, w, h);
        if (opacity > 0) background(tile, w, h, opacity);
        raster.draw(dx0, dy0, dx1, dy1);
        BufferedImage fl = ed.floating();
        if (fl != null) floating.draw(sx(ed.floatingX()), sy(ed.floatingY()), sx(ed.floatingX() + fl.getWidth()), sy(ed.floatingY() + fl.getHeight()));
        outsideShade(w, h);
        paint.frame(dx0 - 0.5, dy0 - 0.5, dx1 + 0.5, dy1 + 0.5, 0x80000000, 0);
        overlays(ed, mx, my, mouseIn);
        paint.endScissor();
    }

    private void updateFloating(DrawingEditor ed) {
        BufferedImage fl = ed.floating();
        if (fl == shownFloating) return;
        shownFloating = fl;
        if (fl == null) return;
        floating.ensure(fl.getWidth(), fl.getHeight());
        floating.upload(fl, new Rectangle(0, 0, fl.getWidth(), fl.getHeight()));
    }

    /** Показанная сейчас картинка картины, если у неё есть текстура. */
    public static PictureManager.Variant shownVariant(PictureSettings tile) {
        Object state = tile.clientRenderState;
        if (!(state instanceof PictureManager.Variant)) return null;
        PictureManager.Variant v = (PictureManager.Variant) state;
        return v.hasTexture() ? v : null;
    }

    /** Где рисунок w x h встанет на холсте (PictureMesh.drawingPlacement: видимая часть картинки, как в мире); место неизвестно — весь холст. */
    private static double[] placement(PictureSettings tile, int w, int h) {
        double[] p = PictureMesh.drawingPlacement(tile, w, h);
        if (p != null) return p;
        double[] r = PictureMesh.canvasRect(tile);
        return new double[] { r[0], r[1], r[2], r[3], r[0], r[1], r[2], r[3] };
    }

    /** Блоки холста (от левого нижнего угла) в пиксели документа и обратно — по месту документа place. */
    private double docXOfBlock(double bx, int w) {
        return (bx - place[0]) / (place[2] - place[0]) * w;
    }

    private double docYOfBlock(double by, int h) {
        return (place[3] - by) / (place[3] - place[1]) * h;
    }

    /** Части документа, которые раскладка картины обрежет (за отступом, за краем при "Заполнить"), — затемнены: их в мире не видно. */
    private void outsideShade(int w, int h) {
        double l = Math.max(0, docXOfBlock(place[4], w)), r = Math.min(w, docXOfBlock(place[6], w));
        double t = Math.max(0, docYOfBlock(place[7], h)), b = Math.min(h, docYOfBlock(place[5], h));
        int shade = 0xA0000000;
        if (t > 0) paint.fill(sx(0), sy(0), sx(w), sy(t), shade);
        if (b < h) paint.fill(sx(0), sy(b), sx(w), sy(h), shade);
        if (l > 0) paint.fill(sx(0), sy(t), sx(l), sy(b), shade);
        if (r < w) paint.fill(sx(r), sy(t), sx(w), sy(b), shade);
    }

    /** Картина под рисунком: её видимая часть (x0..y1 варианта в блоках) переводится в пиксели документа по месту рисунка, обрезанная по документу. */
    private void background(PictureSettings tile, int w, int h, float opacity) {
        PictureManager.Variant v = shownVariant(tile);
        if (v == null || v.x1 <= v.x0 || v.y1 <= v.y0) return;
        double l = docXOfBlock(v.x0, w), r = docXOfBlock(v.x1, w), t = docYOfBlock(v.y1, h), b = docYOfBlock(v.y0, h);
        double cl = Math.max(l, 0), cr = Math.min(r, w), ct = Math.max(t, 0), cb = Math.min(b, h);
        if (cr <= cl || cb <= ct) return;
        double u0 = (cl - l) / (r - l), u1 = (cr - l) / (r - l), v0 = (ct - t) / (b - t), v1 = (cb - t) / (b - t);
        drawPicture(v.getCurrentTexture(), sx(cl), sy(ct), sx(cr), sy(cb), u0, v0, u1, v1, opacity);
    }

    /** Цвет картины под пикселем документа (px, py) для пипетки; 0 — картины там нет. Пиксели текстуры читаются один раз на текстуру. */
    public int sampleBackground(PictureSettings tile, int w, int h, int px, int py) {
        PictureManager.Variant v = shownVariant(tile);
        if (v == null || v.width <= 0 || v.height <= 0 || v.x1 <= v.x0 || v.y1 <= v.y0) return 0;
        double[] p = placement(tile, w, h);
        double bx = p[0] + (px + 0.5) / w * (p[2] - p[0]), by = p[3] - (py + 0.5) / h * (p[3] - p[1]);
        if (bx < v.x0 || bx >= v.x1 || by < v.y0 || by >= v.y1) return 0;
        int tx = (int) ((bx - v.x0) / (v.x1 - v.x0) * v.width), ty = (int) ((v.y1 - by) / (v.y1 - v.y0) * v.height);
        tx = Math.max(0, Math.min(v.width - 1, tx));
        ty = Math.max(0, Math.min(v.height - 1, ty));
        int[] pixels = v.pixels;
        if (pixels == null) {
            Object tex = v.getCurrentTexture();
            if (tex != bgTexture || bgPixels == null || bgPixels.length != v.width * v.height) {
                bgPixels = readPixels(tex, v.width, v.height);
                bgTexture = tex;
            }
            pixels = bgPixels;
        }
        return pixels[ty * v.width + tx];
    }

    // ---- оверлеи ----

    private void overlays(DrawingEditor ed, double mx, double my, boolean mouseIn) {
        long now = System.currentTimeMillis();
        // "муравьи": белая линия и бегущий чёрный штрих вдоль контуров выделения, тянущейся рамки или овала и лассо
        int phase = (int) (now / 80 % 8);
        int pattern = (0x0F0F << phase | 0x0F0F >>> (16 - phase)) & 0xFFFF;
        Selection rs = ed.rasterSelection();
        if (rs != null) for (double[] o : rs.outlines()) ants(o, true, pattern);
        Selection ps = ed.pendingSelection();
        if (ps != null) for (double[] o : ps.outlines()) ants(o, true, pattern);
        double[] lasso = ed.lassoPath();
        if (lasso != null && lasso.length >= 4) ants(lasso, false, pattern);

        Rectangle2D.Double mq = ed.marquee();
        if (mq != null) {
            paint.fill(sx(mq.x), sy(mq.y), sx(mq.getMaxX()), sy(mq.getMaxY()), 0x203A8EFF);
            paint.frame(sx(mq.x), sy(mq.y), sx(mq.getMaxX()), sy(mq.getMaxY()), DrawingPaint.SELECT, 0);
        }

        Shape editing = ed.editingText();
        List<Shape> sel = ed.selection();
        if (editing != null) {
            polygon(editing.corners(), DrawingPaint.SELECT, 0x3333);
            // выделенные буквы — полупрозрачной подсветкой по строкам (в системе текста, с поворотом)
            for (double[] r : ed.textSelectionRects()) {
                double[] q = new double[8];
                for (int i = 0; i < 4; i++) {
                    double[] p = editing.toWorld(i == 0 || i == 3 ? r[0] : r[2], i < 2 ? r[1] : r[3]);
                    q[i * 2] = sx(p[0]);
                    q[i * 2 + 1] = sy(p[1]);
                }
                paint.quad(q, 0x603A8EFF);
            }
            double[] caret = ed.caret();
            if (caret != null && now / 500 % 2 == 0) {
                double[] top = editing.toWorld(caret[0], caret[1]), bottom = editing.toWorld(caret[0], caret[1] + caret[2]);
                double[] line = { sx(top[0]), sy(top[1]), sx(bottom[0]), sy(bottom[1]) };
                paint.lines(new double[] { line[0] + 0.5, line[1], line[2] + 0.5, line[3] }, false, 0xFFFFFFFF, 0);
                paint.lines(line, false, 0xFF000000, 0);
            }
        } else if (!sel.isEmpty()) {
            if (sel.size() == 1 && sel.get(0).type.isSegment()) {
                Shape s = sel.get(0);
                paint.lines(new double[] { sx(s.x0), sy(s.y0), sx(s.x1), sy(s.y1) }, false, DrawingPaint.SELECT, 0);
            } else {
                if (sel.size() > 1) {
                    for (Shape s : sel) {
                        if (s.type.isSegment()) paint.lines(new double[] { sx(s.x0), sy(s.y0), sx(s.x1), sy(s.y1) }, false, 0x803A8EFF, 0);
                        else polygon(s.corners(), 0x803A8EFF, 0);
                    }
                }
                DrawingEditor.Frame f = ed.selectionFrame();
                if (f != null) polygon(f.corners(), DrawingPaint.SELECT, 0);
            }
        }
        for (DrawingEditor.Handle hd : ed.handles()) {
            double hx = sx(hd.x), hy = sy(hd.y);
            boolean over = mouseIn && Math.abs(mx - hx) <= HANDLE + 1.5 && Math.abs(my - hy) <= HANDLE + 1.5;
            paint.fill(hx - HANDLE, hy - HANDLE, hx + HANDLE, hy + HANDLE, over ? DrawingPaint.SELECT : 0xFFFFFFFF);
            paint.frame(hx - HANDLE, hy - HANDLE, hx + HANDLE, hy + HANDLE, DrawingPaint.SELECT, 0);
        }

        if (mouseIn) cursor(ed, mx, my);
    }

    private void ants(double[] doc, boolean closed, int pattern) {
        double[] xy = toScreen(doc);
        paint.lines(xy, closed, 0xFFFFFFFF, 0);
        paint.lines(xy, closed, 0xFF000000, pattern);
    }

    /** Замкнутая линия по точкам документа (x, y подряд). */
    private void polygon(double[] doc, int argb, int stipple) {
        paint.lines(toScreen(doc), true, argb, stipple);
    }

    private double[] toScreen(double[] doc) {
        double[] xy = new double[doc.length];
        for (int i = 0; i < doc.length; i += 2) {
            xy[i] = sx(doc[i]);
            xy[i + 1] = sy(doc[i + 1]);
        }
        return xy;
    }

    /** Подсказка курсора: контур кисти, квадрат карандаша, перекрестие, дуга поворота. */
    private void cursor(DrawingEditor ed, double mx, double my) {
        DrawingEditor.Tool tool = ed.tool();
        if (ed.isDragging() && tool != DrawingEditor.Tool.PENCIL && tool != DrawingEditor.Tool.BRUSH && tool != DrawingEditor.Tool.ERASER) return;
        if (tool == DrawingEditor.Tool.PENCIL) {
            int n = Math.max(1, Math.round(ed.size()));
            int cx = (int) Math.floor(docX(mx)) - (n - 1) / 2, cy = (int) Math.floor(docY(my)) - (n - 1) / 2;
            paint.frame(sx(cx), sy(cy), sx(cx + n), sy(cy + n), 0xFF000000, 0);
            paint.frame(sx(cx) - 1, sy(cy) - 1, sx(cx + n) + 1, sy(cy + n) + 1, 0xA0FFFFFF, 0);
            return;
        }
        if (tool == DrawingEditor.Tool.BRUSH || tool == DrawingEditor.Tool.ERASER) {
            double r = ed.size() / 2 * zoom;
            if (r >= 2) {
                paint.ellipse(mx, my, r, r, 0xFF000000);
                paint.ellipse(mx, my, r + 1, r + 1, 0xA0FFFFFF);
                return;
            }
        }
        DrawingEditor.Cursor c = ed.cursor();
        if (c == DrawingEditor.Cursor.ROTATE) {
            // дуга со стрелкой: здесь угол рамки поворачивает объекты
            double[] arc = new double[18];
            for (int i = 0; i < 9; i++) {
                double a = Math.PI * (0.15 + i * 0.1);
                arc[i * 2] = mx + 7 + Math.cos(a) * 6;
                arc[i * 2 + 1] = my + Math.sin(a) * 6 - 2;
            }
            paint.lines(arc, false, 0xFF000000, 0);
            double ex = arc[16], ey = arc[17];
            paint.lines(new double[] { ex - 2, ey - 2, ex, ey, ex + 2, ey - 1 }, false, 0xFF000000, 0);
            return;
        }
        if (c == DrawingEditor.Cursor.CROSSHAIR || c == DrawingEditor.Cursor.FILL || c == DrawingEditor.Cursor.EYEDROPPER
            || tool == DrawingEditor.Tool.BRUSH || tool == DrawingEditor.Tool.ERASER) {
            double s = 4;
            paint.lines(new double[] { mx - s, my, mx + s, my }, false, 0xFFFFFFFF, 0);
            paint.lines(new double[] { mx, my - s, mx, my + s }, false, 0xFFFFFFFF, 0);
            paint.lines(new double[] { mx - s + 0.5, my + 0.5, mx + s + 0.5, my + 0.5 }, false, 0xFF000000, 0);
            paint.lines(new double[] { mx + 0.5, my - s + 0.5, mx + 0.5, my + s + 0.5 }, false, 0xFF000000, 0);
        }
    }

    public void dispose() {
        raster.delete();
        floating.delete();
        rasterW = rasterH = 0;
        shownFloating = null;
        bgPixels = null;
        bgTexture = null;
    }
}
