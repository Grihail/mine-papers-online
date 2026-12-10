package com.grihail.minepapers.drawing;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.font.TextAttribute;
import java.awt.font.TextHitInfo;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Векторный объект рисунка: линия, стрелка, прямоугольник, эллипс или текст. Координаты — пиксели документа. У текста x0, y0 — левый верхний угол, размер меряется раскладкой (TextLayout), x1, y1 обновляются по замеру. Текст может быть разного стиля по кускам (spans, как в Photoshop): у куска свои цвет, шрифт, кегль, жирность и курсив, а чего не задано — берётся у всего объекта (stroke, font, fontSize, bold, italic). Цвета — ARGB, fill = 0 — без заливки. Прямоугольник, эллипс и текст повёрнуты на rotation градусов (по часовой, вокруг центра рамки); x0..y1 и bounds() — рамка до поворота. Линия и стрелка поворачиваются самими концами, rotation у них всегда 0. */
public final class Shape {

    public enum Type {
        LINE("line"), ARROW("arrow"), RECT("rect"), ELLIPSE("ellipse"), TEXT("text");

        public final String id;

        Type(String id) {
            this.id = id;
        }

        public static Type byId(String id) {
            for (Type t : values()) if (t.id.equals(id)) return t;
            return null;
        }

        /** Отрезок (линия или стрелка): у одиночного выделения две ручки-концы вместо восьми. */
        public boolean isSegment() {
            return this == LINE || this == ARROW;
        }

        /** Замкнутая фигура: у неё есть заливка. */
        public boolean isClosed() {
            return this == RECT || this == ELLIPSE;
        }
    }

    /** Логические шрифты Java: есть везде. */
    public static final List<String> LOGICAL_FONTS = Collections.unmodifiableList(Arrays.asList("SansSerif", "Serif", "Monospaced", "Dialog"));
    public static final String FALLBACK_FONT = "SansSerif";
    public static final float MIN_FONT_SIZE = 4, MAX_FONT_SIZE = 512;
    public static final float MAX_WIDTH = 128;
    /** Один контекст замера для всех: сглаживание и дробные метрики, как при отрисовке (render). */
    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private static volatile List<String> families;
    private static volatile Set<String> familiesLower;

    public Type type;
    public float x0, y0, x1, y1;
    public int stroke = 0xFF000000;
    public int fill;
    public float width = 2;
    /** Буквы текста; стиль по кускам — в spans (их длины в сумме равны длине text, см. spans()). */
    public String text = "";
    /** Куски текста подряд со своим стилем (null в поле куска — как у объекта). Меняются вместе с text через insertText, deleteText, applyStyle. */
    public final List<Span> spans = new ArrayList<>();
    public String font = FALLBACK_FONT;
    public float fontSize = 24;
    public boolean bold, italic;
    /** Поворот в градусах (-180..180] вокруг центра bounds(); у линии и стрелки 0. */
    public float rotation;

    /** Кеш замера текста: ключ параметров, строки и размеры. */
    private String measuredKey;
    private float measuredW, measuredH;
    private List<Line> laid = Collections.emptyList();

    /** Кусок текста: длина и свой стиль; null — как у объекта. */
    public static final class Span {
        public int length;
        public Integer color;
        public String font;
        public Float size;
        public Boolean bold, italic;

        public Span(int length) {
            this.length = length;
        }

        public Span copy() {
            Span s = new Span(length);
            s.copyStyle(this);
            return s;
        }

        /** Задать поля, которые заданы у o (остальные не трогать). */
        void overlay(Span o) {
            if (o.color != null) color = o.color;
            if (o.font != null) font = o.font;
            if (o.size != null) size = o.size;
            if (o.bold != null) bold = o.bold;
            if (o.italic != null) italic = o.italic;
        }

        void copyStyle(Span o) {
            color = o.color;
            font = o.font;
            size = o.size;
            bold = o.bold;
            italic = o.italic;
        }

        public boolean sameStyle(Span o) {
            return Objects.equals(color, o.color) && Objects.equals(font, o.font) && Objects.equals(size, o.size) && Objects.equals(bold, o.bold)
                && Objects.equals(italic, o.italic);
        }

        String key() {
            return length + ":" + color + ":" + font + ":" + size + ":" + bold + ":" + italic;
        }
    }

    /** Стиль буквы целиком (с тем, что взято у объекта). */
    public static final class Style {
        public final int color;
        public final String font;
        public final float size;
        public final boolean bold, italic;

        Style(int color, String font, float size, boolean bold, boolean italic) {
            this.color = color;
            this.font = font;
            this.size = size;
            this.bold = bold;
            this.italic = italic;
        }

        /** Этот стиль с заданными полями куска o поверх. */
        public Style with(Span o) {
            return new Style(o.color != null ? o.color : color, o.font != null ? o.font : font, o.size != null ? o.size : size,
                o.bold != null ? o.bold : bold, o.italic != null ? o.italic : italic);
        }

        /** Кусок со всеми полями этого стиля (для буфера обмена). */
        public Span toSpan(int length) {
            Span s = new Span(length);
            s.color = color;
            s.font = font;
            s.size = size;
            s.bold = bold;
            s.italic = italic;
            return s;
        }
    }

    /** Строка текста после раскладки: TextLayout (null у пустой), начало и конец в text, верх и высота от y0. */
    private static final class Line {
        TextLayout layout;
        int start, end;
        float top, ascent, height;
    }

    public Shape(Type type) {
        this.type = type;
    }

    public Shape(Type type, float x0, float y0, float x1, float y1) {
        this.type = type;
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
    }

    public Shape copy() {
        Shape s = new Shape(type);
        s.copyFrom(this);
        return s;
    }

    /** Все поля из другого объекта (тип тоже). */
    public void copyFrom(Shape o) {
        type = o.type;
        x0 = o.x0;
        y0 = o.y0;
        x1 = o.x1;
        y1 = o.y1;
        stroke = o.stroke;
        fill = o.fill;
        width = o.width;
        text = o.text;
        spans.clear();
        for (Span sp : o.spans) spans.add(sp.copy());
        font = o.font;
        fontSize = o.fontSize;
        bold = o.bold;
        italic = o.italic;
        rotation = o.rotation;
    }

    /** Те же поля — для проверки "ничего не изменилось" (история). */
    public boolean sameAs(Shape o) {
        return type == o.type && x0 == o.x0 && y0 == o.y0 && x1 == o.x1 && y1 == o.y1 && stroke == o.stroke && fill == o.fill
            && width == o.width && text.equals(o.text) && font.equals(o.font) && fontSize == o.fontSize && bold == o.bold && italic == o.italic
            && rotation == o.rotation && sameSpans(o);
    }

    private boolean sameSpans(Shape o) {
        if (type != Type.TEXT) return true;
        List<Span> a = spans(), b = o.spans();
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i).length != b.get(i).length || !a.get(i).sameStyle(b.get(i))) return false;
        return true;
    }

    // ---- геометрия ----

    /** Рамка объекта без толщины обводки (у текста — по замеру шрифта). */
    public Rectangle2D.Double bounds() {
        if (type == Type.TEXT) {
            measure();
            return new Rectangle2D.Double(x0, y0, measuredW, measuredH);
        }
        double minX = Math.min(x0, x1), minY = Math.min(y0, y1);
        return new Rectangle2D.Double(minX, minY, Math.abs(x1 - x0), Math.abs(y1 - y0));
    }

    /** Центр рамки: вокруг него объект повёрнут. */
    public double centerX() {
        Rectangle2D.Double b = bounds();
        return b.x + b.width / 2;
    }

    public double centerY() {
        Rectangle2D.Double b = bounds();
        return b.y + b.height / 2;
    }

    /** Есть поворот (у линии и стрелки не бывает: они поворачиваются концами). */
    public boolean rotated() {
        return rotation != 0 && !type.isSegment();
    }

    /** Поворот вокруг центра рамки: из системы объекта (рамка до поворота) в документ. */
    public AffineTransform transform() {
        if (!rotated()) return new AffineTransform();
        return AffineTransform.getRotateInstance(Math.toRadians(rotation), centerX(), centerY());
    }

    /** Точка документа в системе объекта (рамка до поворота): для попадания, курсора текста и ручек. */
    public double[] toLocal(double x, double y) {
        if (!rotated()) return new double[] { x, y };
        return rotatePoint(x, y, centerX(), centerY(), -rotation);
    }

    /** Точка системы объекта в документ. */
    public double[] toWorld(double x, double y) {
        if (!rotated()) return new double[] { x, y };
        return rotatePoint(x, y, centerX(), centerY(), rotation);
    }

    /** Точка (x, y), повёрнутая вокруг (cx, cy) на degrees градусов (по часовой при оси y вниз). */
    public static double[] rotatePoint(double x, double y, double cx, double cy, double degrees) {
        double a = Math.toRadians(degrees), c = Math.cos(a), s = Math.sin(a), dx = x - cx, dy = y - cy;
        return new double[] { cx + dx * c - dy * s, cy + dx * s + dy * c };
    }

    /** Угол к (-180, 180]. */
    public static float normalizeAngle(double degrees) {
        double a = degrees % 360;
        if (a <= -180) a += 360;
        if (a > 180) a -= 360;
        return (float) a;
    }

    /** Углы рамки после поворота: x, y по часовой от левого верхнего. */
    public double[] corners() {
        Rectangle2D.Double b = bounds();
        double[] pts = { b.x, b.y, b.getMaxX(), b.y, b.getMaxX(), b.getMaxY(), b.x, b.getMaxY() };
        if (rotated()) transform().transform(pts, 0, pts, 0, 4);
        return pts;
    }

    /** Рамка по осям документа вокруг повёрнутого объекта (у неповёрнутого — bounds()). */
    public Rectangle2D.Double aabb() {
        if (!rotated()) return bounds();
        double[] p = corners();
        double minX = Math.min(Math.min(p[0], p[2]), Math.min(p[4], p[6])), maxX = Math.max(Math.max(p[0], p[2]), Math.max(p[4], p[6]));
        double minY = Math.min(Math.min(p[1], p[3]), Math.min(p[5], p[7])), maxY = Math.max(Math.max(p[1], p[3]), Math.max(p[5], p[7]));
        return new Rectangle2D.Double(minX, minY, maxX - minX, maxY - minY);
    }

    /** Повернуть объект вокруг точки (px, py) на degrees градусов: линия и стрелка — концами, остальные — центром и углом. */
    public void rotateAround(double px, double py, double degrees) {
        if (degrees == 0) return;
        if (type.isSegment()) {
            double[] a = rotatePoint(x0, y0, px, py, degrees), b = rotatePoint(x1, y1, px, py, degrees);
            x0 = (float) a[0];
            y0 = (float) a[1];
            x1 = (float) b[0];
            y1 = (float) b[1];
            return;
        }
        double cx = centerX(), cy = centerY();
        double[] c = rotatePoint(cx, cy, px, py, degrees);
        translate(c[0] - cx, c[1] - cy);
        rotation = normalizeAngle(rotation + degrees);
    }

    /** Рамка вместе с обводкой и наконечником стрелки: область, которую объект закрашивает. */
    public Rectangle2D.Double visualBounds() {
        Rectangle2D.Double b = aabb();
        double pad = type == Type.TEXT ? 2 + maxFontSize() * 0.25 : type == Type.ARROW ? headLength() + width : width / 2 + 1;
        return new Rectangle2D.Double(b.x - pad, b.y - pad, b.width + pad * 2, b.height + pad * 2);
    }

    /** Попадание точки в объект: по линии и обводке с допуском tolerance, внутрь — если есть заливка; текст — по рамке. */
    public boolean hit(double x, double y, double tolerance) {
        if (rotated()) {
            double[] l = toLocal(x, y);
            x = l[0];
            y = l[1];
        }
        double reach = width / 2 + tolerance;
        switch (type) {
            case LINE:
                return Line2D.ptSegDist(x0, y0, x1, y1, x, y) <= Math.max(reach, tolerance);
            case ARROW:
                if (Line2D.ptSegDist(x0, y0, x1, y1, x, y) <= Math.max(reach, tolerance)) return true;
                return arrowHead().contains(x, y);
            case RECT:
            case ELLIPSE: {
                java.awt.Shape geom = geometry();
                if (fill != 0 && geom.contains(x, y)) return true;
                float w = (float) Math.max(1, 2 * reach);
                return new BasicStroke(w).createStrokedShape(geom).contains(x, y);
            }
            case TEXT:
            default: {
                Rectangle2D.Double b = bounds();
                return x >= b.x - tolerance && x <= b.x + b.width + tolerance && y >= b.y - tolerance && y <= b.y + b.height + tolerance;
            }
        }
    }

    /** Точка внутри замкнутой фигуры (вместе с границей) — для заливки инструментом "Заливка". */
    public boolean contains(double x, double y) {
        if (!type.isClosed()) return false;
        if (rotated()) {
            double[] l = toLocal(x, y);
            x = l[0];
            y = l[1];
        }
        Rectangle2D.Double b = bounds();
        if (type == Type.RECT) return x >= b.x && x <= b.x + b.width && y >= b.y && y <= b.y + b.height;
        if (b.width <= 0 || b.height <= 0) return false;
        double nx = (x - b.getCenterX()) / (b.width / 2), ny = (y - b.getCenterY()) / (b.height / 2);
        return nx * nx + ny * ny <= 1;
    }

    /** Пересечение с прямоугольником рамки выделения (касание тоже считается). */
    public boolean intersects(Rectangle2D r) {
        if (rotated()) {
            if (!touch(aabb(), r)) return false;
            java.awt.Shape outline = transform().createTransformedShape(type == Type.ELLIPSE ? geometry() : bounds());
            if (r.getWidth() <= 0 || r.getHeight() <= 0) return outline.contains(r.getX(), r.getY()) || hit(r.getX(), r.getY(), 0.5);
            return outline.intersects(r);
        }
        Rectangle2D.Double b = bounds();
        if (!touch(b, r)) return false;
        switch (type) {
            case LINE:
            case ARROW:
                if (r.getWidth() <= 0 || r.getHeight() <= 0) return Line2D.ptSegDist(x0, y0, x1, y1, r.getX(), r.getY()) <= 0.5;
                return r.intersectsLine(x0, y0, x1, y1) || r.contains(x0, y0);
            case ELLIPSE:
                if (b.width <= 0 || b.height <= 0 || r.getWidth() <= 0 || r.getHeight() <= 0) return true;
                return new Ellipse2D.Double(b.x, b.y, b.width, b.height).intersects(r);
            default:
                return true;
        }
    }

    /** Задевает ли объект область документа (по настоящему контуру: линия — с толщиной, наконечник, эллипс, поворот). */
    public boolean intersects(java.awt.geom.Area area) {
        java.awt.Shape o = outlineShape();
        if (!o.getBounds2D().intersects(area.getBounds2D())) return false;
        java.awt.geom.Area a = new java.awt.geom.Area(o);
        a.intersect(area);
        return !a.isEmpty();
    }

    /** Контур объекта в координатах документа. */
    private java.awt.Shape outlineShape() {
        java.awt.Shape g;
        if (type.isSegment()) {
            Path2D.Double p = new Path2D.Double(new java.awt.BasicStroke((float) Math.max(1, width), java.awt.BasicStroke.CAP_ROUND,
                java.awt.BasicStroke.JOIN_ROUND).createStrokedShape(new Line2D.Double(x0, y0, x1, y1)));
            if (type == Type.ARROW) p.append(arrowHead(), false);
            g = p;
        } else {
            Rectangle2D.Double b = bounds();
            // вырожденный (нулевой ширины или высоты) объект — тонкой полоской, чтобы его можно было задеть
            if (b.width <= 0 || b.height <= 0) g = new Rectangle2D.Double(b.x - 0.5, b.y - 0.5, b.width + 1, b.height + 1);
            else g = geometry();
        }
        return rotated() ? transform().createTransformedShape(g) : g;
    }

    static boolean touch(Rectangle2D a, Rectangle2D b) {
        return a.getX() <= b.getX() + b.getWidth() && b.getX() <= a.getX() + a.getWidth()
            && a.getY() <= b.getY() + b.getHeight() && b.getY() <= a.getY() + a.getHeight();
    }

    public void translate(double dx, double dy) {
        x0 += dx;
        y0 += dy;
        x1 += dx;
        y1 += dy;
    }

    /** Масштаб относительно точки anchor. Толщина обводки не меняется (как в Figma); у текста масштабируется кегль — по оси, которая изменилась сильнее. Прямоугольник и эллипс после отражения нормализуются (x0 <= x1). */
    public void scale(Point2D anchor, double sx, double sy) {
        double ax = anchor.getX(), ay = anchor.getY();
        if (type == Type.TEXT) {
            double k = Math.abs(Math.abs(sy - 1) >= Math.abs(sx - 1) ? sy : sx);
            Rectangle2D.Double b = bounds();
            double nx0 = ax + (b.x - ax) * sx, ny0 = ay + (b.y - ay) * sy;
            double nx1 = ax + (b.x + b.width - ax) * sx, ny1 = ay + (b.y + b.height - ay) * sy;
            x0 = (float) Math.min(nx0, nx1);
            y0 = (float) Math.min(ny0, ny1);
            fontSize = clampFontSize((float) (fontSize * k));
            for (Span sp : spans()) if (sp.size != null) sp.size = clampFontSize((float) (sp.size * k));
            fitText();
            return;
        }
        x0 = (float) (ax + (x0 - ax) * sx);
        y0 = (float) (ay + (y0 - ay) * sy);
        x1 = (float) (ax + (x1 - ax) * sx);
        y1 = (float) (ay + (y1 - ay) * sy);
        if (type.isClosed()) normalize();
    }

    /** Прямоугольник и эллипс: x0, y0 — левый верхний угол. */
    public void normalize() {
        if (x1 < x0) {
            float t = x0;
            x0 = x1;
            x1 = t;
        }
        if (y1 < y0) {
            float t = y0;
            y0 = y1;
            y1 = t;
        }
    }

    public static float clampFontSize(float size) {
        return Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, size));
    }

    public static float clampWidth(float w) {
        return Math.max(0, Math.min(MAX_WIDTH, w));
    }

    // ---- отрисовка ----

    /** Рисует объект; g должен быть со сглаживанием (Drawing.prepare). Стрелка — линия плюс залитый наконечник, размер которого зависит от толщины. */
    public void draw(Graphics2D g) {
        if (rotated()) {
            AffineTransform saved = g.getTransform();
            g.transform(transform());
            drawLocal(g);
            g.setTransform(saved);
            return;
        }
        drawLocal(g);
    }

    private void drawLocal(Graphics2D g) {
        switch (type) {
            case LINE:
                if (width <= 0 || stroke >>> 24 == 0) return;
                g.setColor(new Color(stroke, true));
                g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Float(x0, y0, x1, y1));
                return;
            case ARROW: {
                if (stroke >>> 24 == 0) return;
                g.setColor(new Color(stroke, true));
                double len = Math.hypot(x1 - x0, y1 - y0);
                double head = Math.min(headLength(), len);
                if (len > 0 && width > 0) {
                    double k = (len - head * 0.9) / len;
                    g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Line2D.Double(x0, y0, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k));
                }
                g.fill(arrowHead());
                return;
            }
            case RECT:
            case ELLIPSE: {
                java.awt.Shape geom = geometry();
                if (fill >>> 24 != 0) {
                    g.setColor(new Color(fill, true));
                    g.fill(geom);
                }
                if (width > 0 && stroke >>> 24 != 0) {
                    g.setColor(new Color(stroke, true));
                    g.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, type == Type.RECT ? BasicStroke.JOIN_MITER : BasicStroke.JOIN_ROUND));
                    g.draw(geom);
                }
                return;
            }
            case TEXT:
            default: {
                if (text.isEmpty()) return;
                measure();
                // цвет каждого куска — в раскладке (TextAttribute.FOREGROUND)
                for (Line l : laid) if (l.layout != null) l.layout.draw(g, x0, y0 + l.top + l.ascent);
            }
        }
    }

    private java.awt.Shape geometry() {
        Rectangle2D.Double b = bounds();
        return type == Type.ELLIPSE ? new Ellipse2D.Double(b.x, b.y, b.width, b.height) : b;
    }

    /** Длина наконечника стрелки. */
    public double headLength() {
        return width * 3 + 6;
    }

    /** Треугольник наконечника: остриё в x1, y1. */
    java.awt.Shape arrowHead() {
        Path2D.Double p = new Path2D.Double();
        double len = Math.hypot(x1 - x0, y1 - y0);
        if (len <= 0) return p;
        double ux = (x1 - x0) / len, uy = (y1 - y0) / len;
        double head = Math.min(headLength(), len), half = head * 0.5;
        double bx = x1 - ux * head, by = y1 - uy * head;
        p.moveTo(x1, y1);
        p.lineTo(bx - uy * half, by + ux * half);
        p.lineTo(bx + uy * half, by - ux * half);
        p.closePath();
        return p;
    }

    // ---- текст ----

    public String[] lines() {
        return text.split("\n", -1);
    }

    /** Куски стиля, подогнанные под text: в сумме ровно его длина, без пустых, соседние с одинаковым стилем слиты. */
    public List<Span> spans() {
        fixLengths();
        for (int i = spans.size() - 1; i >= 0; i--) {
            if (spans.get(i).length <= 0) spans.remove(i);
            else if (i > 0 && spans.get(i - 1).sameStyle(spans.get(i))) spans.get(i - 1).length += spans.remove(i).length;
        }
        return spans;
    }

    /** Длины кусков в сумме — длина text (без слияния кусков). */
    private void fixLengths() {
        int sum = 0;
        for (Span sp : spans) sum += sp.length;
        int len = text.length();
        if (sum != len) {
            if (spans.isEmpty()) {
                spans.add(new Span(len));
            } else {
                // текст поменяли мимо insertText/deleteText: подогнать последние куски
                Span last = spans.get(spans.size() - 1);
                last.length += len - sum;
                while (!spans.isEmpty() && spans.get(spans.size() - 1).length < 0) {
                    int rest = spans.remove(spans.size() - 1).length;
                    if (!spans.isEmpty()) spans.get(spans.size() - 1).length += rest;
                }
            }
        }
    }

    /** Стиль всего объекта (поля stroke, font, fontSize, bold, italic). */
    public Style baseStyle() {
        return new Style(stroke, font, fontSize, bold, italic);
    }

    private Style resolve(Span sp) {
        if (sp == null) return baseStyle();
        return new Style(sp.color != null ? sp.color : stroke, sp.font != null ? sp.font : font, sp.size != null ? sp.size : fontSize,
            sp.bold != null ? sp.bold : bold, sp.italic != null ? sp.italic : italic);
    }

    /** Кусок, в котором буква index (null — текст пуст или index вне его). */
    private Span spanAt(int index) {
        int at = 0;
        for (Span sp : spans()) {
            if (index < at + sp.length) return index >= at ? sp : null;
            at += sp.length;
        }
        return null;
    }

    /** Стиль буквы index; вне текста — ближайшей буквы (у пустого — стиль объекта). */
    public Style styleOf(int index) {
        if (text.isEmpty()) return baseStyle();
        return resolve(spanAt(Math.max(0, Math.min(text.length() - 1, index))));
    }

    /** Стиль у курсора: буквы перед ним (в начале строки или текста — после него), как у новой буквы, набранной здесь. */
    public Style styleAtCaret(int caret) {
        if (caret > 0 && caret <= text.length() && text.charAt(caret - 1) != '\n') return styleOf(caret - 1);
        if (caret < text.length() && text.charAt(caret) != '\n') return styleOf(caret);
        return styleOf(caret - 1);
    }

    /** Разрезать кусок так, чтобы на позиции at начинался новый; возвращает номер этого куска. */
    private int split(int at) {
        fixLengths();
        List<Span> list = spans;
        int pos = 0;
        for (int i = 0; i < list.size(); i++) {
            Span sp = list.get(i);
            if (at == pos) return i;
            if (at < pos + sp.length) {
                Span tail = sp.copy();
                tail.length = pos + sp.length - at;
                sp.length = at - pos;
                list.add(i + 1, tail);
                return i + 1;
            }
            pos += sp.length;
        }
        return list.size();
    }

    /** Вставить строку в позицию at стилем буквы перед ней (как набор с клавиатуры); style — свой стиль вставленного (null — нет). */
    public void insertText(int at, String s, Span style) {
        if (s == null || s.isEmpty()) return;
        at = Math.max(0, Math.min(text.length(), at));
        List<Span> list = spans();
        if (list.isEmpty()) {
            list.add(new Span(s.length()));
        } else {
            int pos = 0;
            Span host = list.get(0);
            for (Span sp : list) {
                if (at <= pos + sp.length && at > pos) {
                    host = sp;
                    break;
                }
                pos += sp.length;
            }
            host.length += s.length();
        }
        text = text.substring(0, at) + s + text.substring(at);
        if (style != null) applyStyle(at, at + s.length(), sp -> sp.overlay(style));
        fitText();
    }

    /** Вставить текст со своими кусками стиля (буфер обмена с форматированием). */
    public void insertRich(int at, String s, List<Span> style) {
        if (s == null || s.isEmpty()) return;
        at = Math.max(0, Math.min(text.length(), at));
        insertText(at, s, null);
        int from = at;
        for (Span sp : style) {
            int to = Math.min(at + s.length(), from + sp.length);
            if (to > from) applyStyle(from, to, x -> x.copyStyle(sp));
            from = to;
        }
    }

    /** Удалить буквы [from, to). */
    public void deleteText(int from, int to) {
        from = Math.max(0, Math.min(text.length(), from));
        to = Math.max(from, Math.min(text.length(), to));
        if (from == to) return;
        int a = split(from), b = split(to);
        List<Span> list = spans;
        for (int i = b - 1; i >= a; i--) list.remove(i);
        text = text.substring(0, from) + text.substring(to);
        spans();
        fitText();
    }

    /** Изменить стиль букв [from, to) (change правит кусок). */
    public void applyStyle(int from, int to, java.util.function.Consumer<Span> change) {
        from = Math.max(0, Math.min(text.length(), from));
        to = Math.max(from, Math.min(text.length(), to));
        if (from == to) return;
        int a = split(from), b = split(to);
        for (int i = a; i < b; i++) change.accept(spans.get(i));
        spans();
        fitText();
    }

    /** Куски [from, to) со всеми полями стиля (для буфера обмена). */
    public List<Span> resolvedSpans(int from, int to) {
        List<Span> out = new ArrayList<>();
        int pos = 0;
        for (Span sp : spans()) {
            int a = Math.max(from, pos), b = Math.min(to, pos + sp.length);
            if (b > a) out.add(resolve(sp).toSpan(b - a));
            pos += sp.length;
        }
        return out;
    }

    /** Наибольший кегль текста (у прочих объектов 0). */
    public float maxFontSize() {
        if (type != Type.TEXT) return 0;
        float m = fontSize;
        for (Span sp : spans()) if (sp.size != null) m = Math.max(m, sp.size);
        return m;
    }

    private static final Map<String, Font> FONTS = new ConcurrentHashMap<>();

    /** Шрифт стиля: семейство или SansSerif, если его нет в системе. */
    public static Font awtFont(Style st) {
        int style = (st.bold ? Font.BOLD : 0) | (st.italic ? Font.ITALIC : 0);
        String family = fontExists(st.font) ? st.font : FALLBACK_FONT;
        String key = family + '\u0000' + style + '\u0000' + st.size;
        Font f = FONTS.get(key);
        if (f == null) {
            if (FONTS.size() > 256) FONTS.clear();
            f = new Font(family, style, 1).deriveFont(st.size);
            FONTS.put(key, f);
        }
        return f;
    }

    /** Шрифт объекта (без кусков). */
    public Font awtFont() {
        return awtFont(baseStyle());
    }

    /** Шрифта объекта или какого-то куска нет в системе — редактор пишет "шрифт X не найден". */
    public boolean fontMissing() {
        return type == Type.TEXT && !missingFonts().isEmpty();
    }

    /** Семейства текста, которых нет в системе (по порядку). */
    public List<String> missingFonts() {
        Set<String> out = new LinkedHashSet<>();
        if (type != Type.TEXT) return new ArrayList<>(out);
        if (!fontExists(font)) out.add(font);
        for (Span sp : spans()) if (sp.font != null && !fontExists(sp.font)) out.add(sp.font);
        return new ArrayList<>(out);
    }

    private void measure() {
        StringBuilder k = new StringBuilder(text).append('\u0000').append(font).append('\u0000').append(fontSize).append(bold ? "b" : "")
            .append(italic ? "i" : "").append(stroke);
        for (Span sp : spans()) k.append('|').append(sp.key());
        String key = k.toString();
        if (key.equals(measuredKey)) return;
        List<Line> out = new ArrayList<>();
        float top = 0, w = 0, lastLeading = 0;
        int start = 0;
        while (true) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            Line l = new Line();
            l.start = start;
            l.end = end;
            float ascent, descent, leading;
            if (end > start) {
                AttributedString as = new AttributedString(text.substring(start, end));
                int pos = 0;
                for (Span sp : spans()) {
                    int a = Math.max(start, pos), b = Math.min(end, pos + sp.length);
                    if (b > a) {
                        Style st = resolve(sp);
                        as.addAttribute(TextAttribute.FONT, awtFont(st), a - start, b - start);
                        as.addAttribute(TextAttribute.FOREGROUND, new Color(st.color, true), a - start, b - start);
                    }
                    pos += sp.length;
                }
                l.layout = new TextLayout(as.getIterator(), FRC);
                ascent = l.layout.getAscent();
                descent = l.layout.getDescent();
                leading = l.layout.getLeading();
                w = Math.max(w, l.layout.getAdvance());
            } else {
                LineMetrics lm = awtFont(styleAtCaret(start)).getLineMetrics("Ag", FRC);
                ascent = lm.getAscent();
                descent = lm.getDescent();
                leading = lm.getLeading();
            }
            l.top = top;
            l.ascent = ascent;
            l.height = ascent + descent + leading;
            top += l.height;
            lastLeading = leading;
            out.add(l);
            if (end >= text.length()) break;
            start = end + 1;
        }
        laid = out;
        measuredW = w;
        measuredH = top - lastLeading;
        measuredKey = key;
    }

    /** Высота первой строки текста. */
    public float lineHeight() {
        measure();
        return laid.get(0).height;
    }

    /** Подогнать x1, y1 текста под замер. */
    public void fitText() {
        if (type != Type.TEXT) return;
        measure();
        x1 = x0 + measuredW;
        y1 = y0 + measuredH;
    }

    /** Строка раскладки, в которой позиция курсора index. */
    private Line lineOf(int index) {
        measure();
        for (Line l : laid) if (index <= l.end) return l;
        return laid.get(laid.size() - 1);
    }

    /** Отступ позиции index от начала её строки. */
    private static double caretX(Line l, int index) {
        int col = index - l.start;
        if (l.layout == null || col <= 0) return 0;
        col = Math.min(col, l.end - l.start);
        return l.layout.getCaretInfo(TextHitInfo.trailing(col - 1))[0];
    }

    /** Строка и столбец позиции курсора index в тексте. */
    public int[] lineColumn(int index) {
        index = Math.max(0, Math.min(text.length(), index));
        int line = 0, start = 0;
        for (int i = 0; i < index; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                start = i + 1;
            }
        }
        return new int[] { line, index - start };
    }

    /** Позиция курсора по строке и столбцу (столбец обрезается по длине строки). */
    public int indexOf(int line, int column) {
        String[] lines = lines();
        line = Math.max(0, Math.min(lines.length - 1, line));
        int index = 0;
        for (int i = 0; i < line; i++) index += lines[i].length() + 1;
        return index + Math.max(0, Math.min(lines[line].length(), column));
    }

    /** Курсор текста в системе объекта (до поворота, см. toWorld): {x, y верха, высота строки}. */
    public double[] caretPosition(int index) {
        index = Math.max(0, Math.min(text.length(), index));
        Line l = lineOf(index);
        return new double[] { x0 + caretX(l, index), y0 + l.top, l.height };
    }

    /** Подсветка букв [from, to) в системе объекта: прямоугольники {x0, y0, x1, y1} по строкам (перевод строки — узкая полоска). */
    public List<double[]> selectionRects(int from, int to) {
        List<double[]> out = new ArrayList<>();
        from = Math.max(0, Math.min(text.length(), from));
        to = Math.max(from, Math.min(text.length(), to));
        if (from == to) return out;
        measure();
        for (Line l : laid) {
            int a = Math.max(from, l.start), b = Math.min(to, l.end);
            boolean newline = to > l.end && from <= l.end && l.end < text.length();
            if (a > b || a == b && !newline) continue;
            double xa = caretX(l, a), xb = caretX(l, b);
            if (newline) xb += Math.max(2, l.height * 0.25);
            out.add(new double[] { x0 + xa, y0 + l.top, x0 + xb, y0 + l.top + l.height });
        }
        return out;
    }

    /** Позиция курсора, ближайшая к точке документа (щелчок по тексту; у повёрнутого текста точка переводится в его систему). */
    public int caretAt(double x, double y) {
        if (rotated()) {
            double[] l = toLocal(x, y);
            x = l[0];
            y = l[1];
        }
        measure();
        Line line = laid.get(laid.size() - 1);
        for (Line l : laid) {
            if (y < y0 + l.top + l.height) {
                line = l;
                break;
            }
        }
        if (line.layout == null) return line.start;
        TextHitInfo hit = line.layout.hitTestChar((float) (x - x0), 0);
        return line.start + Math.max(0, Math.min(line.end - line.start, hit.getInsertionIndex()));
    }

    /** Слово вокруг позиции index: {начало, конец} (буквы и цифры; иначе — один символ). */
    public int[] wordAt(int index) {
        int n = text.length();
        if (n == 0) return new int[] { 0, 0 };
        int i = Math.max(0, Math.min(n - 1, index));
        if (index == n || !Character.isLetterOrDigit(text.charAt(i)) && i > 0 && Character.isLetterOrDigit(text.charAt(i - 1))) i--;
        if (!Character.isLetterOrDigit(text.charAt(i))) return text.charAt(i) == '\n' ? new int[] { i, i } : new int[] { i, i + 1 };
        int a = i, b = i + 1;
        while (a > 0 && Character.isLetterOrDigit(text.charAt(a - 1))) a--;
        while (b < n && Character.isLetterOrDigit(text.charAt(b))) b++;
        return new int[] { a, b };
    }

    // ---- шрифты ----

    /** Семейства шрифтов для выбора: логические Java, затем установленные в системе. */
    public static List<String> fontFamilies() {
        List<String> list = families;
        if (list == null) {
            List<String> out = new ArrayList<>(LOGICAL_FONTS);
            Set<String> lower = new TreeSet<>();
            for (String f : LOGICAL_FONTS) lower.add(f.toLowerCase(Locale.ROOT));
            try {
                for (String f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)) {
                    if (lower.add(f.toLowerCase(Locale.ROOT))) out.add(f);
                }
            } catch (Throwable ignored) {
                // без графической среды остаются логические шрифты
            }
            familiesLower = lower;
            families = list = Collections.unmodifiableList(out);
        }
        return list;
    }

    public static boolean fontExists(String family) {
        if (family == null) return false;
        fontFamilies();
        return familiesLower.contains(family.toLowerCase(Locale.ROOT));
    }

    // ---- JSON ----

    public JsonObject toJson() {
        if (type == Type.TEXT) fitText();
        JsonObject o = new JsonObject();
        o.addProperty("type", type.id);
        o.addProperty("x0", x0);
        o.addProperty("y0", y0);
        o.addProperty("x1", x1);
        o.addProperty("y1", y1);
        o.addProperty("stroke", stroke);
        o.addProperty("fill", fill);
        o.addProperty("width", width);
        if (rotated()) o.addProperty("rot", rotation);
        if (type == Type.TEXT) {
            // поля всего текста пишутся и как раньше (одним стилем): старая версия мода покажет хотя бы буквы
            o.addProperty("text", text);
            o.addProperty("font", font);
            o.addProperty("size", fontSize);
            o.addProperty("bold", bold);
            o.addProperty("italic", italic);
            JsonArray runs = new JsonArray();
            int pos = 0;
            for (Span sp : spans()) {
                JsonObject r = new JsonObject();
                r.addProperty("text", text.substring(pos, pos + sp.length));
                if (sp.color != null) r.addProperty("color", sp.color);
                if (sp.font != null) r.addProperty("font", sp.font);
                if (sp.size != null) r.addProperty("size", sp.size);
                if (sp.bold != null) r.addProperty("b", sp.bold);
                if (sp.italic != null) r.addProperty("i", sp.italic);
                runs.add(r);
                pos += sp.length;
            }
            o.add("runs", runs);
        }
        return o;
    }

    /** Объект из JSON; null, если тип неизвестен. */
    public static Shape fromJson(JsonObject o) {
        Type type = o.has("type") ? Type.byId(o.get("type").getAsString()) : null;
        if (type == null) return null;
        Shape s = new Shape(type);
        s.x0 = getFloat(o, "x0", 0);
        s.y0 = getFloat(o, "y0", 0);
        s.x1 = getFloat(o, "x1", 0);
        s.y1 = getFloat(o, "y1", 0);
        s.stroke = o.has("stroke") ? o.get("stroke").getAsInt() : 0xFF000000;
        s.fill = o.has("fill") ? o.get("fill").getAsInt() : 0;
        s.width = clampWidth(getFloat(o, "width", 2));
        if (!type.isSegment()) s.rotation = normalizeAngle(getFloat(o, "rot", 0));
        if (type == Type.TEXT) {
            s.text = o.has("text") ? o.get("text").getAsString() : "";
            s.font = o.has("font") ? o.get("font").getAsString() : FALLBACK_FONT;
            s.fontSize = clampFontSize(getFloat(o, "size", 24));
            s.bold = o.has("bold") && o.get("bold").getAsBoolean();
            s.italic = o.has("italic") && o.get("italic").getAsBoolean();
            if (o.has("runs") && o.get("runs").isJsonArray()) {
                // куски со своим стилем; без "runs" (старый файл) — весь текст одним стилем
                StringBuilder sb = new StringBuilder();
                for (JsonElement e : o.getAsJsonArray("runs")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject r = e.getAsJsonObject();
                    String t = r.has("text") ? r.get("text").getAsString() : "";
                    if (t.isEmpty()) continue;
                    Span sp = new Span(t.length());
                    if (r.has("color")) sp.color = r.get("color").getAsInt();
                    if (r.has("font")) sp.font = r.get("font").getAsString();
                    if (r.has("size")) sp.size = clampFontSize(getFloat(r, "size", s.fontSize));
                    if (r.has("b")) sp.bold = r.get("b").getAsBoolean();
                    if (r.has("i")) sp.italic = r.get("i").getAsBoolean();
                    sb.append(t);
                    s.spans.add(sp);
                }
                s.text = sb.toString();
            }
            s.spans();
        }
        return s;
    }

    private static float getFloat(JsonObject o, String key, float def) {
        if (!o.has(key)) return def;
        float v = o.get(key).getAsFloat();
        return Float.isNaN(v) || Float.isInfinite(v) ? def : v;
    }
}
