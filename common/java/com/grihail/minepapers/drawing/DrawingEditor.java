package com.grihail.minepapers.drawing;

import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;

/** Редактор рисунка без GUI (как client/FrameEditor): инструменты, текущие цвета и размеры, выделение объектов (как в Figma), выделение растра с плавающими пикселями (как в Photoshop), редактирование текста, отмена. Версия только рисует (canvas, объекты, оверлеи из запросов ниже) и передаёт ввод: координаты — пиксели документа (double), модификаторы — SHIFT/CTRL/ALT/DOUBLE, клавиши — Key. */
public final class DrawingEditor {

    /** Модификаторы ввода (битовая маска). DOUBLE — двойной щелчок (второе нажатие). */
    public static final int SHIFT = 1, CTRL = 2, ALT = 4, DOUBLE = 8;

    /** Клавиши, которые понимает редактор; GUI переводит в них коды своей версии (буквы — по физической клавише). */
    public enum Key {
        A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, Z,
        DELETE, BACKSPACE, ENTER, ESCAPE, LEFT, RIGHT, UP, DOWN, HOME, END, LBRACKET, RBRACKET
    }

    /** Инструменты (порядок = столбцы иконок ряда 0 в drawing.png; новые — в конец). Горячая клавиша — у группы. */
    public enum Tool {
        MOVE, MARQUEE, HAND, PENCIL, BRUSH, ERASER, FILL, EYEDROPPER, LINE, ARROW, RECT, ELLIPSE, TEXT,
        ELLIPSE_MARQUEE, LASSO, POLY_LASSO;

        /** Группа на кнопке левой колонки (как в Photoshop). */
        public Group group() {
            for (Group g : Group.values()) if (g.tools.contains(this)) return g;
            throw new IllegalStateException(name());
        }

        public Key hotkey() {
            return group().hotkey;
        }

        /** Работает с растром: снимает выделение объектов. */
        public boolean raster() {
            return selects() || this == PENCIL || this == BRUSH || this == ERASER || this == FILL;
        }

        /** Выделяет область (рамка, эллипс, лассо, многоугольное лассо): пиксели и задетые объекты. */
        public boolean selects() {
            return this == MARQUEE || this == ELLIPSE_MARQUEE || this == LASSO || this == POLY_LASSO;
        }

        /** Рисует векторный объект. */
        public Shape.Type shape() {
            switch (this) {
                case LINE: return Shape.Type.LINE;
                case ARROW: return Shape.Type.ARROW;
                case RECT: return Shape.Type.RECT;
                case ELLIPSE: return Shape.Type.ELLIPSE;
                default: return null;
            }
        }
    }

    /** Группы инструментов левой колонки, как в Photoshop: клавиша — текущий инструмент группы, Shift+клавиша — следующий в группе. Выделения (рамка, эллипс, лассо, многоугольное лассо) — одна группа, фигуры — другая; кисть и карандаш — отдельные кнопки. */
    public enum Group {
        MOVE(Key.V, Tool.MOVE), BRUSH(Key.B, Tool.BRUSH), PENCIL(Key.N, Tool.PENCIL), MARQUEE(Key.M, Tool.MARQUEE, Tool.ELLIPSE_MARQUEE, Tool.LASSO, Tool.POLY_LASSO),
        HAND(Key.H, Tool.HAND), ERASER(Key.E, Tool.ERASER), FILL(Key.G, Tool.FILL),
        EYEDROPPER(Key.I, Tool.EYEDROPPER), SHAPES(Key.U, Tool.RECT, Tool.ELLIPSE, Tool.LINE, Tool.ARROW), TEXT(Key.T, Tool.TEXT);

        public final Key hotkey;
        public final List<Tool> tools;

        Group(Key hotkey, Tool... tools) {
            this.hotkey = hotkey;
            this.tools = Collections.unmodifiableList(Arrays.asList(tools));
        }

        public static Group forKey(Key k) {
            for (Group g : values()) if (g.hotkey == k) return g;
            return null;
        }
    }

    /** Вид курсора над холстом; GUI рисует или выбирает свой. */
    public enum Cursor { DEFAULT, MOVE, CROSSHAIR, HAND, TEXT, FILL, EYEDROPPER, RESIZE_NS, RESIZE_EW, RESIZE_NWSE, RESIZE_NESW, ENDPOINT, ROTATE }

    /** Что показывает верхняя панель для текущего инструмента или выделенных объектов. */
    public enum Prop { COLOR, FILL, SIZE, TOLERANCE, FONT, ANGLE }

    /** Ручки выделения: 0..7 — углы и стороны по часовой от левого верхнего, 8 и 9 — начало и конец одиночной линии или стрелки. */
    public static final int H_NW = 0, H_N = 1, H_NE = 2, H_E = 3, H_SE = 4, H_S = 5, H_SW = 6, H_W = 7, H_START = 8, H_END = 9;

    /** Ручка выделения: номер (H_*), точка в документе и курсор над ней. */
    public static final class Handle {
        public final int id;
        public final double x, y;
        public final Cursor cursor;

        Handle(int id, double x, double y) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.cursor = handleCursor(id);
        }
    }

    /** Рамка выделения: центр, размер до поворота и угол (у одного повёрнутого объекта — его угол, у нескольких — 0). */
    public static final class Frame {
        public final double cx, cy, w, h, angle;

        Frame(double cx, double cy, double w, double h, double angle) {
            this.cx = cx;
            this.cy = cy;
            this.w = w;
            this.h = h;
            this.angle = angle;
        }

        /** Рамка до поворота. */
        public Rectangle2D.Double local() {
            return new Rectangle2D.Double(cx - w / 2, cy - h / 2, w, h);
        }

        /** Точка рамки (в её системе) в документ. */
        public double[] toWorld(double x, double y) {
            return angle == 0 ? new double[] { x, y } : Shape.rotatePoint(x, y, cx, cy, angle);
        }

        /** Точка документа в систему рамки. */
        public double[] toLocal(double x, double y) {
            return angle == 0 ? new double[] { x, y } : Shape.rotatePoint(x, y, cx, cy, -angle);
        }

        /** Углы x, y по часовой от левого верхнего. */
        public double[] corners() {
            Rectangle2D.Double b = local();
            double[] out = new double[8];
            for (int i = 0; i < 4; i++) {
                double[] p = toWorld(i == 0 || i == 3 ? b.x : b.getMaxX(), i < 2 ? b.y : b.getMaxY());
                out[i * 2] = p[0];
                out[i * 2 + 1] = p[1];
            }
            return out;
        }

        public boolean contains(double x, double y) {
            double[] l = toLocal(x, y);
            return local().contains(l[0], l[1]);
        }

        Frame rotated(double degrees) {
            return new Frame(cx, cy, w, h, Shape.normalizeAngle(angle + degrees));
        }
    }

    private enum Drag { NONE, STROKE, CREATE, MOVE_SHAPES, RESIZE, ENDPOINT, ROTATE, VECTOR_MARQUEE, RASTER_MARQUEE, MOVE_FLOATING, TEXT_SELECT }

    /** Шаг поворота с Shift, градусы. */
    public static final double ROTATE_SNAP = 15;

    /** Сдвиг вставки и дубликата объектов. */
    public static final int PASTE_OFFSET = 10;
    /** Шаг стрелок (с Shift — 10). */
    public static final int NUDGE = 1, NUDGE_SHIFT = 10;

    // буферы обмена общие для всех окон редактора
    private static List<Shape> shapeClipboard;
    private static BufferedImage rasterClipboard;
    private static int rasterClipX, rasterClipY;
    /** Объекты, скопированные вместе с пикселями выделения (null — без объектов). */
    private static List<Shape> rasterClipShapes;
    /** Форма скопированных пикселей (в их координатах); null — прямоугольник. */
    private static Selection rasterClipSel;
    private static boolean rasterClipLast;
    /** Буфер текста с форматированием: строка и её куски стиля (вставка той же строки из системного буфера берёт стиль отсюда). */
    private static String textClipText;
    private static List<Shape.Span> textClipSpans;

    private final Drawing drawing;
    private final History history = new History();
    /** Сведённая стопка (слои, объекты, идущий мазок): эту картинку GUI грузит в текстуру. */
    private BufferedImage canvas;
    /** stale — что пересвести в canvas; dirty — что изменилось в canvas с прошлого takeDirty. */
    private Rectangle stale, dirty;
    /** Что сведено в canvas: копии объектов и порядок слоёв (по ним видно, что пересводить). */
    private List<Shape> shownShapes;
    private String shownLayers;
    private long loadState;
    /** Слои до первой смены разрешения (по id): следующие смены пересэмплируют их, а не уже пересчитанные (высокое -> низкое -> высокое возвращает исходное). Годны, пока растр не правили (rasterEdits == resSourceEdits). */
    private Map<Long, BufferedImage> resSources;
    private long rasterEdits, resSourceEdits = -1;
    private int revision;

    private Tool tool = Tool.BRUSH;
    private int color = 0xFF000000, fillColor;
    private int tolerance = 32;
    private final EnumMap<Tool, Float> sizes = new EnumMap<>(Tool.class);
    private String font = Shape.FALLBACK_FONT;
    private float fontSize = 24;
    private boolean bold, italic;
    private double pickTolerance = 4;
    private IntBinaryOperator background;

    /** Выделенные объекты (ссылки на объекты drawing.shapes, в порядке слоёв). */
    private final List<Shape> selection = new ArrayList<>();
    /** Выделение растра (маска; может выходить за документ, пока пиксели плавают). */
    private Selection rasterSel;
    /** Выделение растра, записанное в историю последним шагом: от него считается "до" следующего шага. */
    private Selection committedSel;
    /** Выделение, которое сейчас тянут (рамка, овал), сочетание с прежним (Shift — добавить, Alt — вычесть, оба — пересечь), прежнее выделение и выделенные объекты до начала. */
    private Selection pendingSel, selBase;
    private Selection.Op selOp = Selection.Op.REPLACE;
    private int[] selShapesBefore;
    /** Shift зажат с нажатия (он значит "добавить"): квадрат или круг — только после того, как его отпустят и зажмут снова. */
    private boolean shiftLock;
    /** Модификаторы последнего движения мыши (для курсора). */
    private int hoverMods;
    /** Текущий инструмент каждой группы левой колонки. */
    private final EnumMap<Group, Tool> groupTools = new EnumMap<>(Group.class);
    /** Точки лассо, пока его тянут (x, y подряд), и сколько чисел занято. */
    private double[] lassoPts;
    private int lassoLen;
    /** Многоугольное лассо строится щелчками (между щелчками кнопка отпущена). */
    private boolean polygon;
    private BufferedImage floating;
    private int floatX, floatY;
    /** Форма плавающих пикселей в их собственных координатах (угол картинки — 0, 0). */
    private Selection floatSel;
    /** Выделение до подъёма пикселей (вернуть при отмене). */
    private Selection liftSel;
    /** Объекты, захваченные выделением, едут с плавающими пикселями: какими были объекты и их выделение до подъёма (null — объектов нет). */
    private List<Shape> floatShapesBefore;
    private int[] floatSelBefore;
    /** До какой точки плавающих пикселей объекты уже сдвинуты. */
    private int shapeAnchorX, shapeAnchorY;
    /** Откуда подняты плавающие пиксели и что там было во всех слоях (null — вставлены, а не подняты). */
    private Rectangle liftRect;
    private Drawing.LayerState liftState;

    private Shape editing;
    /** Курсор и второй конец выделения букв (anchor == caret — выделения нет). */
    private int caret, anchor;
    /** Стиль букв, которые наберут у курсора (верхняя панель без выделения); null — как у буквы перед курсором. */
    private Shape.Span typing;
    private List<Shape> editBefore;
    private int[] editSelBefore;
    private Drawing.LayerState editLayersBefore;

    private Drag drag = Drag.NONE;
    private double pressX, pressY, lastX, lastY;
    private int handle = -1;
    private List<Shape> dragOriginals;
    private Frame dragFrame;
    /** Поворот: начальный угол мыши вокруг центра и текущий поворот (для рамки во время перетаскивания). */
    private double rotateStart, rotateDelta;
    private List<Shape> marqueeBase;
    private Rectangle2D.Double marquee;
    private List<Shape> beforeShapes;
    private int[] beforeSel;
    private RasterOps.Mask mask;
    /** Мазок: порядок слоёв до него и слой, на который он ляжет (-1 — ластик, все слои). */
    private Drawing.LayerState strokeLayers;
    private long strokeTarget;
    private int maskColor;
    private boolean maskErase, strokeRemoved;
    private double lastStrokeX = Double.NaN, lastStrokeY;
    private Shape creating;
    private int floatStartX, floatStartY;
    private double hoverX = Double.NaN, hoverY = Double.NaN;
    /** Shift+нажатие на выделенный объект: снять с него выделение, если мышь не сдвинулась. */
    private Shape toggleOff;
    private boolean moved;

    public DrawingEditor(Drawing drawing) {
        this.drawing = drawing;
        sizes.put(Tool.PENCIL, 1f);
        sizes.put(Tool.BRUSH, 8f);
        sizes.put(Tool.ERASER, 16f);
        sizes.put(Tool.LINE, 2f);
        sizes.put(Tool.ARROW, 2f);
        sizes.put(Tool.RECT, 2f);
        sizes.put(Tool.ELLIPSE, 2f);
        drawing.normalize();
        canvas = RasterOps.newImage(drawing.width(), drawing.height());
        stale = full();
        loadState = history.state();
    }

    // ---- состояние для GUI ----

    public Drawing drawing() {
        return drawing;
    }

    public Tool tool() {
        return tool;
    }

    /** Вся стопка сведённой картинкой с идущим мазком: грузить в текстуру. Размер меняется вместе с разрешением документа — тогда пересоздать текстуру. */
    public BufferedImage canvas() {
        refresh();
        return canvas;
    }

    /** Изменённая часть canvas с прошлого вызова (для glTexSubImage2D) или null. */
    public Rectangle takeDirty() {
        refresh();
        Rectangle r = dirty;
        dirty = null;
        return r;
    }

    /** Пересвести изменившееся: отмеченное (stale), места изменившихся объектов, при смене порядка слоёв или размера — всё. */
    private void refresh() {
        if (canvas.getWidth() != drawing.width() || canvas.getHeight() != drawing.height()) {
            canvas = RasterOps.newImage(drawing.width(), drawing.height());
            stale = full();
        }
        StringBuilder sig = new StringBuilder();
        for (Drawing.Layer l : drawing.layers()) sig.append(l.id).append(':').append(l.below()).append(',');
        if (!sig.toString().equals(shownLayers)) {
            // порядок слоёв среди объектов сменился: вид меняется только там, где объекты (новый пустой слой, слияние и удаление пустых вида не меняют, пиксели помечены отдельно)
            if (shownLayers == null) stale = full();
            else for (Shape sh : drawing.shapes) stale = RasterOps.union(stale, pixelBounds(sh));
            shownLayers = sig.toString();
        }
        Rectangle changed = shownShapes == null ? full() : shapeChanges(shownShapes, drawing.shapes);
        if (changed != null) {
            stale = RasterOps.union(stale, changed);
            shownShapes = drawing.copyShapes();
        }
        if (stale == null) return;
        Rectangle r = stale.intersection(full());
        stale = null;
        if (r.isEmpty()) return;
        drawing.composite(canvas, r, drag == Drag.STROKE && mask != null ? new Drawing.Preview(mask, maskColor, maskErase, strokeTarget) : null);
        dirty = RasterOps.union(dirty, r);
    }

    /** Где объекты b отличаются от a: рамки изменившихся (до и после); null — ничего. */
    private static Rectangle shapeChanges(List<Shape> a, List<Shape> b) {
        Rectangle out = null;
        int n = Math.min(a.size(), b.size()), i = 0;
        for (; i < n; i++) {
            if (a.get(i).sameAs(b.get(i))) continue;
            if (a.size() != b.size()) break;
            out = RasterOps.union(out, pixelBounds(a.get(i)));
            out = RasterOps.union(out, pixelBounds(b.get(i)));
        }
        if (a.size() != b.size()) {
            for (int j = i; j < a.size(); j++) out = RasterOps.union(out, pixelBounds(a.get(j)));
            for (int j = i; j < b.size(); j++) out = RasterOps.union(out, pixelBounds(b.get(j)));
        }
        return out;
    }

    private static Rectangle pixelBounds(Shape s) {
        Rectangle2D.Double v = s.visualBounds();
        int x0 = (int) Math.floor(v.x) - 2, y0 = (int) Math.floor(v.y) - 2;
        return new Rectangle(x0, y0, (int) Math.ceil(v.getMaxX()) + 2 - x0, (int) Math.ceil(v.getMaxY()) + 2 - y0);
    }

    /** Растёт при любом вводе и изменении: GUI пересобирает превью объектов, когда число поменялось. */
    public int revision() {
        return revision;
    }

    /** Документ изменён с открытия (отмена до исходного состояния — снова не изменён). */
    public boolean isChanged() {
        return history.state() != loadState || floating != null || editing != null && !History.sameShapes(editBefore, drawing.shapes);
    }

    /** Документ сохранён (после finish): isChanged снова false, пока его не изменят. */
    public void markSaved() {
        loadState = history.state();
    }

    public boolean canUndo() {
        return history.canUndo() || floating != null;
    }

    public boolean canRedo() {
        return history.canRedo();
    }

    public boolean isDragging() {
        return drag != Drag.NONE;
    }

    public List<Shape> selection() {
        return Collections.unmodifiableList(selection);
    }

    /** Редактируемый текст или null. */
    public Shape editingText() {
        return editing;
    }

    /** Позиция курсора в редактируемом тексте. */
    public int caretIndex() {
        return caret;
    }

    /** Курсор текста {x, y верха, высота} в системе текста (до поворота, см. Shape.toWorld) или null. */
    public double[] caret() {
        return editing == null ? null : editing.caretPosition(caret);
    }

    /** Выделенные буквы редактируемого текста {начало, конец} или null (нет ввода текста или выделения). */
    public int[] textSelection() {
        return hasTextSel() ? new int[] { Math.min(anchor, caret), Math.max(anchor, caret) } : null;
    }

    /** Подсветка выделенных букв: прямоугольники {x0, y0, x1, y1} в системе текста (пусто — нет выделения). */
    public List<double[]> textSelectionRects() {
        int[] r = textSelection();
        return r == null ? new ArrayList<>() : editing.selectionRects(r[0], r[1]);
    }

    private boolean hasTextSel() {
        return editing != null && anchor != caret;
    }

    /** Рамка выделенных объектов по осям документа (с учётом поворота) или null. */
    public Rectangle2D.Double selectionBounds() {
        Rectangle2D.Double b = null;
        for (Shape s : selection) {
            Rectangle2D.Double r = s.aabb();
            if (b == null) b = r;
            else b.add(r);
        }
        return b;
    }

    /** Рамка выделения для показа и ручек: у одного объекта — его рамка с поворотом, у нескольких — общая по осям (во время поворота — повёрнутая). null — ничего не выделено. */
    public Frame selectionFrame() {
        if (selection.isEmpty()) return null;
        if (drag == Drag.ROTATE && dragFrame != null && selection.size() > 1) return dragFrame.rotated(rotateDelta);
        if (selection.size() == 1) {
            Shape s = selection.get(0);
            Rectangle2D.Double b = s.bounds();
            return new Frame(b.getCenterX(), b.getCenterY(), b.width, b.height, s.rotated() ? s.rotation : 0);
        }
        Rectangle2D.Double b = selectionBounds();
        return new Frame(b.getCenterX(), b.getCenterY(), b.width, b.height, 0);
    }

    /** Рамка выделения объектов, которую тянут мышью, или null. */
    public Rectangle2D.Double marquee() {
        return marquee == null ? null : (Rectangle2D.Double) marquee.clone();
    }

    /** Выделение растра (контур "муравьёв" и маска) или null. */
    public Selection rasterSelection() {
        return rasterSel;
    }

    /** Рамка или овал выделения, пока их тянут (прежнее выделение при этом — rasterSelection()), или null. */
    public Selection pendingSelection() {
        return pendingSel;
    }

    /** Путь лассо, пока его тянут или ставят вершины (точки документа x, y подряд, не замкнут; у многоугольного — с точкой под мышью), или null. */
    public double[] lassoPath() {
        if (lassoPts == null) return null;
        if (!polygon || Double.isNaN(hoverX)) return Arrays.copyOf(lassoPts, lassoLen);
        double[] out = Arrays.copyOf(lassoPts, lassoLen + 2);
        out[lassoLen] = hoverX;
        out[lassoLen + 1] = hoverY;
        return out;
    }

    /** Текущий инструмент группы (его показывает кнопка группы и выбирает её клавиша). */
    public Tool groupTool(Group g) {
        Tool t = groupTools.get(g);
        return t != null ? t : g.tools.get(0);
    }

    /** Запомнить текущий инструмент группы (GUI восстанавливает выбор прошлого открытия); если выбрана эта группа — выбрать и его. */
    public void setGroupTool(Tool t) {
        if (t == null) return;
        if (tool.group() == t.group()) setTool(t);
        groupTools.put(t.group(), t);
    }

    /** Плавающие пиксели (вставлены или подняты для переноса) или null; рисуются поверх растра в floatingX/Y. */
    public BufferedImage floating() {
        return floating;
    }

    public int floatingX() {
        return floatX;
    }

    public int floatingY() {
        return floatY;
    }

    /** Ручки выделенных объектов (только у инструмента "Перемещение" и не при вводе текста). */
    public List<Handle> handles() {
        List<Handle> out = new ArrayList<>();
        if (tool != Tool.MOVE || editing != null || selection.isEmpty()) return out;
        if (selection.size() == 1 && selection.get(0).type.isSegment()) {
            Shape s = selection.get(0);
            out.add(new Handle(H_START, s.x0, s.y0));
            out.add(new Handle(H_END, s.x1, s.y1));
            return out;
        }
        Frame f = selectionFrame();
        for (int i = 0; i < 8; i++) {
            double[] p = handlePoint(f.local(), i);
            p = f.toWorld(p[0], p[1]);
            out.add(new Handle(i, p[0], p[1]));
        }
        return out;
    }

    /** Курсор для последней точки move/drag. */
    public Cursor cursor() {
        double x = hoverX, y = hoverY;
        switch (drag) {
            case MOVE_SHAPES:
            case MOVE_FLOATING:
                return Cursor.MOVE;
            case RESIZE:
            case ENDPOINT:
                return handleCursor(handle);
            case ROTATE:
                return Cursor.ROTATE;
            default:
                break;
        }
        switch (tool) {
            case MOVE: {
                if (Double.isNaN(x)) return Cursor.DEFAULT;
                if (editing != null && editing.hit(x, y, pickTolerance)) return Cursor.TEXT;
                int h = handleAt(x, y);
                if (h >= 0) return handleCursor(h);
                if (rotateZone(x, y)) return Cursor.ROTATE;
                Frame f = selectionFrame();
                if (shapeAt(x, y) != null || f != null && f.contains(x, y)) return Cursor.MOVE;
                return Cursor.DEFAULT;
            }
            case MARQUEE:
            case ELLIPSE_MARQUEE:
            case LASSO:
            case POLY_LASSO:
                if (!polygon && !combining(hoverMods) && !Double.isNaN(x) && insideSelection(x, y)) return Cursor.MOVE;
                return Cursor.CROSSHAIR;
            case HAND:
                return Cursor.HAND;
            case FILL:
                return Cursor.FILL;
            case EYEDROPPER:
                return Cursor.EYEDROPPER;
            case TEXT:
                return Cursor.TEXT;
            default:
                return Cursor.CROSSHAIR;
        }
    }

    static Cursor handleCursor(int id) {
        switch (id) {
            case H_NW:
            case H_SE:
                return Cursor.RESIZE_NWSE;
            case H_NE:
            case H_SW:
                return Cursor.RESIZE_NESW;
            case H_N:
            case H_S:
                return Cursor.RESIZE_NS;
            case H_E:
            case H_W:
                return Cursor.RESIZE_EW;
            default:
                return Cursor.ENDPOINT;
        }
    }

    // ---- настройки ----

    /** Допуск попадания по объектам и ручкам в пикселях документа (GUI: несколько пикселей экрана / зум). */
    public void setPickTolerance(double docPixels) {
        pickTolerance = Math.max(0.1, docPixels);
    }

    /** Цвет картины под рисунком в точке документа (для пипетки над прозрачным); null — без фона. */
    public void setBackgroundSampler(IntBinaryOperator sampler) {
        background = sampler;
    }

    public void setTool(Tool t) {
        if (t == null || t == tool) return;
        revision++;
        if (drag != Drag.NONE) release(lastX, lastY, 0);
        endTextEdit();
        cancelPolygon();
        if (!t.selects()) commitFloating();
        // захваченные выделением объекты остаются выделенными при смене инструмента выделения и в "Перемещении"
        if ((t.raster() || t.shape() != null || t == Tool.TEXT) && !(t.selects() && tool.selects())) selection.clear();
        tool = t;
        groupTools.put(t.group(), t);
    }

    /** Поля верхней панели для текущего состояния. */
    public EnumSet<Prop> props() {
        EnumSet<Prop> p = EnumSet.noneOf(Prop.class);
        if (editing != null) {
            p.add(Prop.COLOR);
            p.add(Prop.FONT);
            return p;
        }
        if (!selection.isEmpty()) {
            p.add(Prop.COLOR);
            p.add(Prop.ANGLE);
            for (Shape s : selection) {
                if (s.type.isClosed()) p.add(Prop.FILL);
                if (s.type == Shape.Type.TEXT) p.add(Prop.FONT);
                else p.add(Prop.SIZE);
            }
            return p;
        }
        switch (tool) {
            case PENCIL:
            case BRUSH:
            case LINE:
            case ARROW:
                p.add(Prop.COLOR);
                p.add(Prop.SIZE);
                break;
            case ERASER:
                p.add(Prop.SIZE);
                break;
            case FILL:
                p.add(Prop.COLOR);
                p.add(Prop.TOLERANCE);
                break;
            case EYEDROPPER:
                p.add(Prop.COLOR);
                break;
            case RECT:
            case ELLIPSE:
                p.add(Prop.COLOR);
                p.add(Prop.FILL);
                p.add(Prop.SIZE);
                break;
            case TEXT:
                p.add(Prop.COLOR);
                p.add(Prop.FONT);
                break;
            default:
                break;
        }
        return p;
    }

    /** Объект, чьи свойства показывает панель: редактируемый текст или первый выделенный. */
    private Shape focus(Predicate<Shape> which) {
        if (editing != null) return which.test(editing) ? editing : null;
        for (Shape s : selection) if (which.test(s)) return s;
        return null;
    }

    /** Стиль, который показывает панель при вводе текста: первой выделенной буквы или набираемых у курсора. */
    private Shape.Style editStyle() {
        if (hasTextSel()) return editing.styleOf(Math.min(anchor, caret));
        Shape.Style st = editing.styleAtCaret(caret);
        return typing != null ? st.with(typing) : st;
    }

    /** Стиль текста, который показывает панель вне ввода: его первой буквы. */
    private static Shape.Style textStyle(Shape t) {
        return t.styleOf(0);
    }

    /** Основной цвет (обводка, текст, кисть) ARGB. */
    public int color() {
        if (editing != null) return editStyle().color;
        Shape f = focus(s -> true);
        if (f != null) return f.type == Shape.Type.TEXT ? textStyle(f).color : f.stroke;
        return color;
    }

    /** Цвет заливки прямоугольника и эллипса, 0 — без заливки. */
    public int fill() {
        Shape f = focus(s -> s.type.isClosed());
        return f != null ? f.fill : fillColor;
    }

    /** Размер: толщина объекта или кисти текущего инструмента. */
    public float size() {
        Shape f = focus(s -> s.type != Shape.Type.TEXT);
        if (f != null) return f.width;
        Float v = sizes.get(tool);
        return v == null ? 0 : v;
    }

    public int tolerance() {
        return tolerance;
    }

    /** Стиль текста для панели: вводимого, первого выделенного текста или null (тогда — настройки инструмента). */
    private Shape.Style panelTextStyle() {
        if (editing != null) return editStyle();
        Shape f = focus(s -> s.type == Shape.Type.TEXT);
        return f != null ? textStyle(f) : null;
    }

    public String font() {
        Shape.Style st = panelTextStyle();
        return st != null ? st.font : font;
    }

    public float fontSize() {
        Shape.Style st = panelTextStyle();
        return st != null ? st.size : fontSize;
    }

    public boolean bold() {
        Shape.Style st = panelTextStyle();
        return st != null ? st.bold : bold;
    }

    public boolean italic() {
        Shape.Style st = panelTextStyle();
        return st != null ? st.italic : italic;
    }

    /** Шрифт, которого нет в системе (рисуется SansSerif), для подписи "шрифт X не найден": у курсора или выделенных букв, иначе любого куска редактируемого или выделенного текста; null — все есть. */
    public String missingFont() {
        if (!props().contains(Prop.FONT)) return null;
        String f = font();
        if (!Shape.fontExists(f)) return f;
        if (editing != null) {
            List<String> m = editing.missingFonts();
            return m.isEmpty() ? null : m.get(0);
        }
        for (Shape s : selection) {
            List<String> m = s.missingFonts();
            if (!m.isEmpty()) return m.get(0);
        }
        return null;
    }

    /** Угол первого выделенного объекта в градусах (-180..180]: у линии и стрелки — направление от начала к концу. */
    public float angle() {
        Shape f = focus(s -> true);
        return f == null ? 0 : angleOf(f);
    }

    static float angleOf(Shape s) {
        if (s.type.isSegment()) return Shape.normalizeAngle(Math.toDegrees(Math.atan2(s.y1 - s.y0, s.x1 - s.x0)));
        return s.rotation;
    }

    /** Повернуть выделенные объекты каждый вокруг своего центра до угла degrees (поле угла верхней панели). */
    public void setAngle(double degrees) {
        float a = Shape.normalizeAngle(degrees);
        apply("angle", s -> {
            Rectangle2D.Double b = s.bounds();
            s.rotateAround(b.getCenterX(), b.getCenterY(), a - angleOf(s));
        }, s -> true);
    }

    public void setColor(int argb) {
        color = argb;
        if (editText(sp -> sp.color = argb)) return;
        apply("color", s -> {
            s.stroke = argb;
            for (Shape.Span sp : s.spans()) sp.color = null;
        }, s -> true);
    }

    public void setFill(int argb) {
        fillColor = argb;
        apply("fill", s -> s.fill = argb, s -> s.type.isClosed());
    }

    public void setSize(float value) {
        if (sizes.containsKey(tool)) sizes.put(tool, clampSize(tool, value));
        float w = Shape.clampWidth(value);
        apply("size", s -> s.width = w, s -> s.type != Shape.Type.TEXT);
    }

    static float clampSize(Tool t, float v) {
        if (t == Tool.PENCIL) return Math.max(1, Math.min(64, Math.round(v)));
        if (t.shape() != null) return Shape.clampWidth(v);
        return Math.max(1, Math.min(256, v));
    }

    /** Допуск заливки 0..100 %. */
    public void setTolerance(int percent) {
        revision++;
        tolerance = Math.max(0, Math.min(100, percent));
    }

    /** Шрифт, кегль, жирность и курсив: при вводе текста — выделенным буквам (или набираемым у курсора), выделенным текстам — целиком (все куски), иначе — для новых текстов. */
    public void setFont(String family) {
        if (family == null) return;
        font = family;
        if (editText(sp -> sp.font = family)) return;
        apply("font", s -> {
            s.font = family;
            for (Shape.Span sp : s.spans()) sp.font = null;
        }, s -> s.type == Shape.Type.TEXT);
    }

    public void setFontSize(float size) {
        float v = Shape.clampFontSize(size);
        fontSize = v;
        if (editText(sp -> sp.size = v)) return;
        apply("fontSize", s -> {
            s.fontSize = v;
            for (Shape.Span sp : s.spans()) sp.size = null;
        }, s -> s.type == Shape.Type.TEXT);
    }

    public void setBold(boolean on) {
        bold = on;
        if (editText(sp -> sp.bold = on)) return;
        apply("bold", s -> {
            s.bold = on;
            for (Shape.Span sp : s.spans()) sp.bold = null;
        }, s -> s.type == Shape.Type.TEXT);
    }

    public void setItalic(boolean on) {
        italic = on;
        if (editText(sp -> sp.italic = on)) return;
        apply("italic", s -> {
            s.italic = on;
            for (Shape.Span sp : s.spans()) sp.italic = null;
        }, s -> s.type == Shape.Type.TEXT);
    }

    /** Свойство при вводе текста: выделенным буквам — в их куски, без выделения — набираемым у курсора. false — текст не вводится. */
    private boolean editText(Consumer<Shape.Span> change) {
        if (editing == null) return false;
        revision++;
        if (hasTextSel()) {
            editing.applyStyle(Math.min(anchor, caret), Math.max(anchor, caret), change);
        } else {
            if (typing == null) typing = new Shape.Span(0);
            change.accept(typing);
        }
        return true;
    }

    /** Применить свойство к выделенным объектам; подряд идущие изменения одного свойства — один шаг отмены. При вводе текста не применяется (там editText). */
    private void apply(String key, Consumer<Shape> change, Predicate<Shape> which) {
        revision++;
        if (editing != null) return;
        List<Shape> before = drawing.copyShapes();
        int[] sel = selIndices();
        boolean any = false;
        for (Shape s : selection) {
            if (!which.test(s)) continue;
            change.accept(s);
            s.fitText();
            any = true;
        }
        if (any) pushShapes(before, sel, "prop:" + key);
    }

    /** Сменить разрешение документа (пиксели на блок в нижней панели): растр пересэмплируется, объекты масштабируются. Шаг отмены. */
    public void setResolution(int newW, int newH) {
        finish();
        if (newW == drawing.width() && newH == drawing.height()) return;
        revision++;
        Drawing.LayerState before = drawing.captureWhole();
        if (resSources == null || rasterEdits != resSourceEdits) resSources = drawing.layerImages();
        List<Shape> beforeList = drawing.copyShapes();
        int[] sel = selIndices();
        drawing.resize(newW, newH, resSources);
        rasterSel = null;
        history.push(recordRaster(new History.Entry().layers(before, drawing.captureWhole()).shapes(beforeList, drawing.copyShapes()).selection(sel, selIndices())));
        syncCanvas(full());
        resSourceEdits = rasterEdits;
    }

    /** Начать заново: пустой документ newW x newH — растр, фигуры, выделения и плавающие пиксели долой. Отменяется одним шагом. Сохранённый пустой рисунок снимается с картины. */
    public void clear(int newW, int newH) {
        finish();
        revision++;
        Drawing.LayerState before = drawing.captureWhole();
        List<Shape> beforeList = drawing.copyShapes();
        int[] sel = selIndices();
        selection.clear();
        drawing.clearAll(newW, newH);
        rasterSel = null;
        history.push(recordRaster(new History.Entry().layers(before, drawing.captureWhole()).shapes(beforeList, drawing.copyShapes()).selection(sel, new int[0])));
        resSources = null;
        syncCanvas(full());
        resSourceEdits = rasterEdits;
    }

    /** Перед сохранением: закончить ввод текста, опустить плавающие пиксели, бросить перетаскивание. Возвращает документ. */
    public Drawing finish() {
        if (drag != Drag.NONE) release(lastX, lastY, 0);
        cancelPolygon();
        endTextEdit();
        commitFloating();
        return drawing;
    }

    // ---- мышь ----

    /** Наведение без кнопки: для курсора. */
    public void move(double x, double y, int mods) {
        hoverX = x;
        hoverY = y;
        hoverMods = mods;
    }

    /** Нажатие левой кнопки в точке документа. */
    public void press(double x, double y, int mods) {
        revision++;
        if (drag != Drag.NONE) release(lastX, lastY, mods);
        pressX = lastX = hoverX = x;
        pressY = lastY = hoverY = y;
        hoverMods = mods;
        toggleOff = null;
        moved = false;
        if (editing != null && tool != Tool.TEXT && tool != Tool.MOVE) endTextEdit();
        switch (tool) {
            case MOVE:
                pressMove(x, y, mods);
                break;
            case MARQUEE:
            case ELLIPSE_MARQUEE:
            case LASSO:
                pressMarquee(x, y, mods);
                break;
            case POLY_LASSO:
                if (polygon) polygonClick(x, y, mods);
                else pressMarquee(x, y, mods);
                break;
            case PENCIL:
            case BRUSH:
            case ERASER:
                startStroke(x, y, mods);
                break;
            case FILL:
                fillAt(x, y);
                break;
            case EYEDROPPER:
                pick(x, y, mods);
                break;
            case TEXT:
                pressText(x, y, mods);
                break;
            case HAND:
                break;
            default:
                startShape(x, y);
        }
    }

    /** Перетаскивание с нажатой левой кнопкой. */
    public void drag(double x, double y, int mods) {
        hoverX = x;
        hoverY = y;
        if (drag == Drag.NONE) return;
        revision++;
        if (x != pressX || y != pressY) moved = true;
        boolean shift = (mods & SHIFT) != 0;
        switch (drag) {
            case STROKE:
                strokeSegment(lastX, lastY, x, y);
                break;
            case CREATE:
                dragCreate(x, y, shift);
                break;
            case MOVE_SHAPES: {
                double[] d = constrain(x - pressX, y - pressY, shift);
                for (int i = 0; i < selection.size(); i++) {
                    Shape s = selection.get(i);
                    s.copyFrom(dragOriginals.get(i));
                    s.translate(Math.round(d[0]), Math.round(d[1]));
                }
                break;
            }
            case RESIZE:
                dragResize(x, y, shift);
                break;
            case ENDPOINT:
                dragEndpoint(x, y, shift);
                break;
            case ROTATE:
                dragRotate(x, y, shift);
                break;
            case VECTOR_MARQUEE:
                dragVectorMarquee(x, y);
                break;
            case RASTER_MARQUEE:
                if (!shift) shiftLock = false;
                if (lassoPts != null) {
                    addLassoPoint(x, y);
                } else {
                    Rectangle r = marqueeRect(pressX, pressY, x, y, shift && !shiftLock);
                    pendingSel = tool == Tool.ELLIPSE_MARQUEE ? Selection.ellipse(r) : Selection.rect(r);
                }
                break;
            case MOVE_FLOATING: {
                double[] d = constrain(x - pressX, y - pressY, shift);
                floatX = floatStartX + (int) Math.round(d[0]);
                floatY = floatStartY + (int) Math.round(d[1]);
                followFloat();
                rasterSel = floatingSelection();
                break;
            }
            case TEXT_SELECT:
                if (editing != null) {
                    caret = editing.caretAt(x, y);
                    typing = null;
                }
                break;
            default:
                break;
        }
        lastX = x;
        lastY = y;
    }

    /** Отпускание левой кнопки. */
    public void release(double x, double y, int mods) {
        if (drag == Drag.NONE) return;
        if (x != lastX || y != lastY) drag(x, y, mods);
        revision++;
        Drag d = drag;
        drag = Drag.NONE;
        switch (d) {
            case STROKE:
                endStroke();
                break;
            case CREATE:
                endCreate();
                break;
            case MOVE_SHAPES:
            case RESIZE:
            case ENDPOINT:
            case ROTATE:
                for (Shape s : selection) if (s.type.isClosed()) s.normalize();
                pushShapes(beforeShapes, beforeSel, null);
                if (toggleOff != null && !moved) selection.remove(toggleOff);
                break;
            case VECTOR_MARQUEE:
                marquee = null;
                break;
            case RASTER_MARQUEE: {
                Selection made = lassoPts != null ? Selection.lasso(lassoPath()) : pendingSel;
                lassoPts = null;
                endMarquee(made);
                break;
            }
            default:
                break;
        }
        dragOriginals = null;
        beforeShapes = null;
    }

    private static double[] constrain(double dx, double dy, boolean axis) {
        if (axis) {
            if (Math.abs(dx) >= Math.abs(dy)) dy = 0;
            else dx = 0;
        }
        return new double[] { dx, dy };
    }

    // ---- перемещение (Figma) ----

    private void pressMove(double x, double y, int mods) {
        boolean shift = (mods & SHIFT) != 0;
        if (editing != null) {
            if (editing.hit(x, y, pickTolerance)) {
                pressInText(x, y, mods);
                return;
            }
            endTextEdit();
        }
        int h = handleAt(x, y);
        if (h >= 0) {
            startDragShapes(h >= H_START ? Drag.ENDPOINT : Drag.RESIZE);
            handle = h;
            return;
        }
        if (rotateZone(x, y)) {
            startDragShapes(Drag.ROTATE);
            rotateStart = Math.atan2(y - dragFrame.cy, x - dragFrame.cx);
            rotateDelta = 0;
            return;
        }
        Shape s = shapeAt(x, y);
        if (s != null && (mods & DOUBLE) != 0 && s.type == Shape.Type.TEXT) {
            startTextEdit(s, s.caretAt(x, y), drawing.copyShapes());
            return;
        }
        if (s != null) {
            if (shift) {
                // Shift+щелчок по выделенному снимает его, но Shift+перетаскивание двигает всё выделение
                if (selection.contains(s)) toggleOff = s;
                else {
                    selection.add(s);
                    sortSelection();
                }
            } else if (!selection.contains(s)) {
                selection.clear();
                selection.add(s);
            }
            startDragShapes(Drag.MOVE_SHAPES);
            return;
        }
        Frame f = selectionFrame();
        if (f != null && !shift && f.contains(x, y)) {
            startDragShapes(Drag.MOVE_SHAPES);
            return;
        }
        if (!shift) selection.clear();
        marqueeBase = new ArrayList<>(selection);
        marquee = new Rectangle2D.Double(x, y, 0, 0);
        drag = Drag.VECTOR_MARQUEE;
    }

    private void startDragShapes(Drag mode) {
        beforeShapes = drawing.copyShapes();
        beforeSel = selIndices();
        dragOriginals = new ArrayList<>();
        for (Shape s : selection) dragOriginals.add(s.copy());
        dragFrame = selectionFrame();
        drag = mode;
    }

    private void dragVectorMarquee(double x, double y) {
        marquee = new Rectangle2D.Double(Math.min(pressX, x), Math.min(pressY, y), Math.abs(x - pressX), Math.abs(y - pressY));
        selection.clear();
        for (Shape s : drawing.shapes) if (marqueeBase.contains(s) || s.intersects(marquee)) selection.add(s);
    }

    static double[] handlePoint(Rectangle2D b, int id) {
        double x0 = b.getX(), y0 = b.getY(), x1 = b.getMaxX(), y1 = b.getMaxY(), cx = b.getCenterX(), cy = b.getCenterY();
        switch (id) {
            case H_NW: return new double[] { x0, y0 };
            case H_N: return new double[] { cx, y0 };
            case H_NE: return new double[] { x1, y0 };
            case H_E: return new double[] { x1, cy };
            case H_SE: return new double[] { x1, y1 };
            case H_S: return new double[] { cx, y1 };
            case H_SW: return new double[] { x0, y1 };
            default: return new double[] { x0, cy };
        }
    }

    private int handleAt(double x, double y) {
        List<Handle> hs = handles();
        int best = -1;
        double bestDist = Double.MAX_VALUE;
        for (Handle h : hs) {
            double dx = Math.abs(h.x - x), dy = Math.abs(h.y - y);
            if (dx <= pickTolerance && dy <= pickTolerance && dx + dy < bestDist) {
                bestDist = dx + dy;
                best = h.id;
            }
        }
        return best;
    }

    /** Растяжение за ручку в системе рамки: у повёрнутого объекта — вдоль его сторон. */
    private void dragResize(double x, double y, boolean shift) {
        Frame f = dragFrame;
        Rectangle2D.Double b = f.local();
        double[] m = f.toLocal(x, y);
        x = m[0];
        y = m[1];
        double[] hp = handlePoint(b, handle), ap = handlePoint(b, (handle + 4) % 8);
        boolean hx = handle != H_N && handle != H_S, hy = handle != H_E && handle != H_W;
        double sx = hx && hp[0] != ap[0] ? (x - ap[0]) / (hp[0] - ap[0]) : 1;
        double sy = hy && hp[1] != ap[1] ? (y - ap[1]) / (hp[1] - ap[1]) : 1;
        if (shift && hx && hy) {
            double s = Math.max(Math.abs(sx), Math.abs(sy));
            sx = sx < 0 ? -s : s;
            sy = sy < 0 ? -s : s;
        }
        sx = minScale(sx, b.width);
        sy = minScale(sy, b.height);
        Point2D.Double anchor = new Point2D.Double(ap[0], ap[1]);
        for (int i = 0; i < selection.size(); i++) {
            Shape s = selection.get(i);
            s.copyFrom(dragOriginals.get(i));
            s.rotateAround(f.cx, f.cy, -f.angle);
            s.scale(anchor, sx, sy);
            s.rotateAround(f.cx, f.cy, f.angle);
        }
    }

    /** Поворот за угол: вокруг центра рамки; Shift — шаг ROTATE_SNAP (у одного объекта — сам угол, у нескольких — поворот). */
    private void dragRotate(double x, double y, boolean shift) {
        Frame f = dragFrame;
        double delta = Math.toDegrees(Math.atan2(y - f.cy, x - f.cx) - rotateStart);
        if (shift) {
            double base = f.angle;
            delta = Math.round((base + delta) / ROTATE_SNAP) * ROTATE_SNAP - base;
        }
        rotateDelta = delta;
        for (int i = 0; i < selection.size(); i++) {
            Shape s = selection.get(i);
            s.copyFrom(dragOriginals.get(i));
            s.rotateAround(f.cx, f.cy, delta);
        }
    }

    /** Мышь чуть снаружи угловой ручки рамки (как в Figma): там поворот. У одиночной линии и стрелки поворота нет — их концы тянутся ручками. */
    private boolean rotateZone(double x, double y) {
        if (tool != Tool.MOVE || editing != null || selection.isEmpty()) return false;
        if (selection.size() == 1 && selection.get(0).type.isSegment()) return false;
        Frame f = selectionFrame();
        if (f.contains(x, y)) return false;
        double[] c = f.corners();
        for (int i = 0; i < 4; i++) {
            double d = Math.hypot(x - c[i * 2], y - c[i * 2 + 1]);
            if (d > pickTolerance && d <= pickTolerance * 4) return true;
        }
        return false;
    }

    /** Не схлопывать выделение в ноль: не меньше пикселя. */
    private static double minScale(double s, double size) {
        if (size <= 0) return s;
        double min = 1 / size;
        return Math.abs(s) < min ? Math.copySign(min, s == 0 ? 1 : s) : s;
    }

    private void dragEndpoint(double x, double y, boolean shift) {
        Shape s = selection.get(0), o = dragOriginals.get(0);
        if (handle == H_START) {
            double[] p = shift ? snap45(o.x1, o.y1, x, y) : new double[] { x, y };
            s.x0 = (float) p[0];
            s.y0 = (float) p[1];
        } else {
            double[] p = shift ? snap45(o.x0, o.y0, x, y) : new double[] { x, y };
            s.x1 = (float) p[0];
            s.y1 = (float) p[1];
        }
    }

    /** Точка (x, y), повёрнутая вокруг (ox, oy) к ближайшему углу, кратному 45 градусам. */
    static double[] snap45(double ox, double oy, double x, double y) {
        double len = Math.hypot(x - ox, y - oy);
        double a = Math.round(Math.atan2(y - oy, x - ox) / (Math.PI / 4)) * (Math.PI / 4);
        double dx = Math.cos(a) * len, dy = Math.sin(a) * len;
        if (Math.abs(dx) < 1e-9) dx = 0;
        if (Math.abs(dy) < 1e-9) dy = 0;
        return new double[] { ox + dx, oy + dy };
    }

    private Shape shapeAt(double x, double y) {
        for (int i = drawing.shapes.size() - 1; i >= 0; i--) {
            Shape s = drawing.shapes.get(i);
            if (s.hit(x, y, pickTolerance)) return s;
        }
        return null;
    }

    private void sortSelection() {
        List<Shape> sorted = new ArrayList<>();
        for (Shape s : drawing.shapes) if (selection.contains(s)) sorted.add(s);
        selection.clear();
        selection.addAll(sorted);
    }

    /** Номера выделенных объектов в drawing.shapes. */
    private int[] selIndices() {
        int[] out = new int[selection.size()];
        int n = 0;
        for (int i = 0; i < drawing.shapes.size() && n < out.length; i++) {
            if (selection.contains(drawing.shapes.get(i))) out[n++] = i;
        }
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    private void restoreSelection(int[] idx) {
        selection.clear();
        if (idx == null) return;
        for (int i : idx) if (i >= 0 && i < drawing.shapes.size()) selection.add(drawing.shapes.get(i));
    }

    /** Записать шаг, в котором объекты менялись, но не удалялись и не переставлялись (слои те же). */
    private void pushShapes(List<Shape> before, int[] sel, String mergeKey) {
        if (before == null) return;
        push(before, sel, drawing.captureLayers(null), null, mergeKey);
    }

    /**
     * Записать шаг: объекты shapesBefore (null — не менялись) и слои layersBefore (снимок до изменения, пиксели — в прямоугольнике rect) против того, что сейчас.
     * Перед записью соседние слои сливаются и пустые убираются (Drawing.normalize); снимок до расширяется на сливаемые пиксели.
     */
    private void push(List<Shape> shapesBefore, int[] sel, Drawing.LayerState layersBefore, Rectangle rect, String mergeKey) {
        Rectangle merged = drawing.mergeBounds();
        Drawing.LayerState lb = drawing.widen(layersBefore, RasterOps.union(rect, merged));
        drawing.normalize();
        Drawing.LayerState la = lb.whole() ? drawing.captureWhole() : drawing.captureLayers(lb.rect());
        History.Entry e = new History.Entry().layers(lb, la).selection(sel, selIndices()).merge(mergeKey);
        if (shapesBefore != null) e.shapes(shapesBefore, drawing.copyShapes());
        history.push(recordRaster(e));
        if (merged != null) syncCanvas(merged);
    }

    // ---- новые объекты ----

    private void startShape(double x, double y) {
        Shape.Type type = tool.shape();
        if (type == null) return;
        commitFloating();
        beforeShapes = drawing.copyShapes();
        beforeSel = selIndices();
        creating = new Shape(type, (float) x, (float) y, (float) x, (float) y);
        creating.stroke = color;
        creating.fill = type.isClosed() ? fillColor : 0;
        creating.width = sizes.get(tool);
        drawing.shapes.add(creating);
        selection.clear();
        selection.add(creating);
        drag = Drag.CREATE;
    }

    private void dragCreate(double x, double y, boolean shift) {
        Shape s = creating;
        if (shift) {
            if (s.type.isSegment()) {
                double[] p = snap45(s.x0, s.y0, x, y);
                x = p[0];
                y = p[1];
            } else {
                double dx = x - s.x0, dy = y - s.y0, d = Math.max(Math.abs(dx), Math.abs(dy));
                x = s.x0 + Math.copySign(d, dx);
                y = s.y0 + Math.copySign(d, dy);
            }
        }
        s.x1 = (float) x;
        s.y1 = (float) y;
    }

    private void endCreate() {
        Shape s = creating;
        creating = null;
        Rectangle2D.Double b = s.bounds();
        if (b.width < 1 && b.height < 1) {
            drawing.removeShape(s);
            selection.remove(s);
            return;
        }
        if (s.type.isClosed()) s.normalize();
        pushShapes(beforeShapes, beforeSel, null);
    }

    // ---- текст ----

    private void pressText(double x, double y, int mods) {
        if (editing != null) {
            if (editing.hit(x, y, pickTolerance)) {
                pressInText(x, y, mods);
                return;
            }
            endTextEdit();
            return;
        }
        for (int i = drawing.shapes.size() - 1; i >= 0; i--) {
            Shape s = drawing.shapes.get(i);
            if (s.type == Shape.Type.TEXT && s.hit(x, y, pickTolerance)) {
                startTextEdit(s, s.caretAt(x, y), drawing.copyShapes());
                return;
            }
        }
        List<Shape> before = drawing.copyShapes();
        Drawing.LayerState layers = drawing.captureLayers(null);
        Shape t = new Shape(Shape.Type.TEXT, (float) x, (float) y, (float) x, (float) y);
        t.stroke = color;
        t.font = font;
        t.fontSize = fontSize;
        t.bold = bold;
        t.italic = italic;
        t.fitText();
        drawing.shapes.add(t);
        startTextEdit(t, 0, before);
        editLayersBefore = layers;
    }

    /** Щелчок по вводимому тексту: курсор (с Shift — выделение до него), двойной — слово; дальше мышь тянет выделение. */
    private void pressInText(double x, double y, int mods) {
        int at = editing.caretAt(x, y);
        typing = null;
        if ((mods & DOUBLE) != 0) {
            int[] w = editing.wordAt(at);
            anchor = w[0];
            caret = w[1];
            return;
        }
        if ((mods & SHIFT) == 0) anchor = at;
        caret = at;
        drag = Drag.TEXT_SELECT;
    }

    private void startTextEdit(Shape s, int at, List<Shape> before) {
        commitFloating();
        editBefore = before;
        editLayersBefore = drawing.captureLayers(null);
        int[] sel = selIndices();
        selection.clear();
        selection.add(s);
        // новый текст добавлен в конец, поэтому номера прежнего выделения верны и для "до"
        editSelBefore = sel;
        editing = s;
        caret = anchor = Math.max(0, Math.min(s.text.length(), at));
        typing = null;
    }

    /** Начать ввод в выделенный текст (Enter или двойной щелчок в GUI); false — выделен не один текст. */
    public boolean editSelectedText() {
        if (editing != null || selection.size() != 1 || selection.get(0).type != Shape.Type.TEXT) return false;
        revision++;
        Shape s = selection.get(0);
        startTextEdit(s, s.text.length(), drawing.copyShapes());
        return true;
    }

    /** Закончить ввод текста: пустой текст удаляется; весь ввод — один шаг отмены. */
    public void endTextEdit() {
        if (editing == null) return;
        revision++;
        Shape t = editing;
        editing = null;
        typing = null;
        if (t.text.isEmpty()) {
            drawing.removeShape(t);
            selection.remove(t);
        } else {
            t.fitText();
        }
        push(editBefore, editSelBefore, editLayersBefore, null, null);
        editBefore = null;
        editLayersBefore = null;
    }

    private static String clean(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '\r') continue;
            if (c == '\n' || c >= 32 && c != 127) sb.append(c);
        }
        return sb.toString();
    }

    /** Вставить строку вместо выделенных букв или в позицию курсора (ввод с клавиатуры, вставка из буфера системы) стилем набора. */
    public void insertText(String s) {
        if (editing == null || s == null) return;
        String add = clean(s);
        if (add.isEmpty()) return;
        revision++;
        Shape.Span style = typing;
        if (hasTextSel()) {
            // набранное заменяет выделенное и берёт стиль его первой буквы
            if (style == null) style = editing.resolvedSpans(Math.min(anchor, caret), Math.min(anchor, caret) + 1).get(0);
            deleteTextSel();
        }
        editing.insertText(caret, add, style);
        caret += add.length();
        anchor = caret;
    }

    /** Вставка из системного буфера: если это скопированный здесь текст — с его форматированием. */
    public void pasteText(String s) {
        if (editing == null || s == null) return;
        if (textClipSpans != null && s.equals(textClipText)) {
            revision++;
            if (hasTextSel()) deleteTextSel();
            editing.insertRich(caret, s, textClipSpans);
            caret += s.length();
            anchor = caret;
            typing = null;
            return;
        }
        insertText(s);
    }

    /** Ctrl+C при вводе текста: выделенные буквы (с форматированием — для вставки здесь же); null — ничего не выделено. */
    public String copyText() {
        if (!hasTextSel()) return null;
        int a = Math.min(anchor, caret), b = Math.max(anchor, caret);
        textClipText = editing.text.substring(a, b);
        List<Shape.Span> spans = new ArrayList<>();
        for (Shape.Span sp : editing.resolvedSpans(a, b)) spans.add(sp.copy());
        textClipSpans = spans;
        return textClipText;
    }

    /** Ctrl+X при вводе текста: скопировать выделенные буквы и удалить их. */
    public String cutText() {
        String s = copyText();
        if (s != null) {
            revision++;
            deleteTextSel();
        }
        return s;
    }

    private void deleteTextSel() {
        int a = Math.min(anchor, caret), b = Math.max(anchor, caret);
        editing.deleteText(a, b);
        caret = anchor = a;
    }

    /** Введённый символ (после key, который вернул false). true — символ принят. */
    public boolean charTyped(char c) {
        if (editing == null || c < 32 || c == 127) return false;
        insertText(String.valueOf(c));
        return true;
    }

    /** Курсор в позицию at; с Shift выделение тянется, без — снимается. */
    private void moveCaret(int at, boolean shift) {
        caret = Math.max(0, Math.min(editing.text.length(), at));
        if (!shift) anchor = caret;
        typing = null;
    }

    private boolean textKey(Key k, int mods) {
        boolean ctrl = (mods & CTRL) != 0, shift = (mods & SHIFT) != 0;
        Shape t = editing;
        int[] lc = t.lineColumn(caret);
        boolean sel = hasTextSel();
        int lo = Math.min(anchor, caret), hi = Math.max(anchor, caret);
        switch (k) {
            case ESCAPE:
                endTextEdit();
                return true;
            case BACKSPACE:
                if (sel) {
                    deleteTextSel();
                } else if (caret > 0) {
                    t.deleteText(caret - 1, caret);
                    caret = anchor = caret - 1;
                }
                return true;
            case DELETE:
                if (sel) deleteTextSel();
                else if (caret < t.text.length()) t.deleteText(caret, caret + 1);
                return true;
            case ENTER:
                insertText("\n");
                return true;
            case LEFT:
                moveCaret(sel && !shift ? lo : caret - 1, shift);
                return true;
            case RIGHT:
                moveCaret(sel && !shift ? hi : caret + 1, shift);
                return true;
            case HOME:
                moveCaret(t.indexOf(lc[0], 0), shift);
                return true;
            case END:
                moveCaret(t.indexOf(lc[0], Integer.MAX_VALUE), shift);
                return true;
            case UP:
                if (lc[0] > 0) moveCaret(t.indexOf(lc[0] - 1, lc[1]), shift);
                else moveCaret(0, shift);
                return true;
            case DOWN:
                if (lc[0] < t.lines().length - 1) moveCaret(t.indexOf(lc[0] + 1, lc[1]), shift);
                else moveCaret(t.text.length(), shift);
                return true;
            default:
                break;
        }
        if (ctrl) {
            switch (k) {
                case A:
                    anchor = 0;
                    caret = t.text.length();
                    typing = null;
                    return true;
                case C:
                    copyText();
                    return true;
                case X:
                    cutText();
                    return true;
                case V:
                    if (textClipText != null) pasteText(textClipText);
                    return true;
                case Z:
                    return shift ? redo() : undo();
                case Y:
                    return redo();
                default:
                    return true;
            }
        }
        return false;
    }

    // ---- растр: мазки, заливка, пипетка ----

    private Selection clip() {
        return rasterSel;
    }

    private void startStroke(double x, double y, int mods) {
        commitFloating();
        maskErase = tool == Tool.ERASER;
        maskColor = color;
        mask = new RasterOps.Mask(drawing.width(), drawing.height(), clip());
        beforeShapes = drawing.copyShapes();
        beforeSel = selIndices();
        // порядок слоёв до мазка: новый слой кисти (если начнётся) отмена уберёт
        strokeLayers = drawing.captureLayers(null);
        strokeTarget = maskErase ? -1 : drawing.paintLayer().id;
        strokeRemoved = false;
        drag = Drag.STROKE;
        boolean fromLast = (mods & SHIFT) != 0 && !Double.isNaN(lastStrokeX);
        strokeSegment(fromLast ? lastStrokeX : x, fromLast ? lastStrokeY : y, x, y);
    }

    private void strokeSegment(double ax, double ay, double bx, double by) {
        float size = sizes.get(tool);
        Rectangle r;
        if (tool == Tool.PENCIL) r = mask.pencil((int) Math.floor(ax), (int) Math.floor(ay), (int) Math.floor(bx), (int) Math.floor(by), Math.round(size));
        else r = mask.round(ax, ay, bx, by, size, true);
        if (r != null) stale = RasterOps.union(stale, r);
        if (maskErase) eraseShapes(ax, ay, bx, by, size / 2.0);
        lastStrokeX = bx;
        lastStrokeY = by;
    }

    /** Ластик удаляет векторные объекты, которых коснулся, целиком. */
    private void eraseShapes(double ax, double ay, double bx, double by, double radius) {
        double len = Math.hypot(bx - ax, by - ay);
        int steps = Math.max(1, (int) Math.ceil(len / Math.max(0.5, radius / 2)));
        Selection c = clip();
        for (int i = 0; i <= steps; i++) {
            double px = ax + (bx - ax) * i / steps, py = ay + (by - ay) * i / steps;
            if (c != null && !c.contains(px, py)) continue;
            for (int j = drawing.shapes.size() - 1; j >= 0; j--) {
                Shape s = drawing.shapes.get(j);
                if (s.hit(px, py, radius)) {
                    drawing.removeShape(s);
                    selection.remove(s);
                    strokeRemoved = true;
                }
            }
        }
    }

    /** Мазок ложится на свой слой (ластик — на все); один шаг отмены вместе с удалёнными ластиком объектами. */
    private void endStroke() {
        Rectangle b = mask.bounds();
        // пиксели слоёв в b до мазка: маска ещё не наложена
        Drawing.LayerState before = drawing.widen(strokeLayers, b);
        if (b != null) {
            for (Drawing.Layer l : drawing.layers()) if (strokeTarget < 0 || l.id == strokeTarget) mask.apply(l.image(), maskColor, maskErase);
            syncCanvas(b);
        }
        mask = null;
        push(strokeRemoved ? beforeShapes : null, beforeSel, before, b, null);
        strokeLayers = null;
    }

    private void fillAt(double x, double y) {
        commitFloating();
        for (int i = drawing.shapes.size() - 1; i >= 0; i--) {
            Shape s = drawing.shapes.get(i);
            boolean inside = s.contains(x, y);
            if (!inside && !s.hit(x, y, 0)) continue;
            if (inside) {
                List<Shape> before = drawing.copyShapes();
                int[] sel = selIndices();
                s.fill = color;
                pushShapes(before, sel, null);
                return;
            }
            break;
        }
        // область — по тому, что видно (все слои и объекты), краска — в слой для рисования
        RasterOps.Region region = RasterOps.floodRegion(drawing.render(), (int) Math.floor(x), (int) Math.floor(y), tolerance, clip());
        if (region == null) return;
        Rectangle b = region.bounds;
        Drawing.LayerState before = drawing.captureLayers(b);
        RasterOps.fillRegion(drawing.paintLayer().image(), region, color);
        syncCanvas(b);
        push(null, selIndices(), before, b, null);
    }

    /** Цвет рисунка (слои и объекты) в пикселе; над прозрачным — с фоном картины, если он задан. */
    public int sample(int px, int py) {
        refresh();
        int c = canvas.getRGB(px, py);
        if (c >>> 24 < 255 && background != null) c = RasterOps.blend(background.applyAsInt(px, py), c, 255);
        return c;
    }

    private void pick(double x, double y, int mods) {
        int px = (int) Math.floor(x), py = (int) Math.floor(y);
        if (px < 0 || py < 0 || px >= drawing.width() || py >= drawing.height()) return;
        int c = sample(px, py);
        if (c >>> 24 == 0) return;
        if ((mods & SHIFT) != 0) setFill(c);
        else setColor(c);
    }

    // ---- выделение растра (Photoshop) ----

    private Rectangle full() {
        return new Rectangle(0, 0, drawing.width(), drawing.height());
    }

    private Rectangle floatingRect() {
        return new Rectangle(floatX, floatY, floating.getWidth(), floating.getHeight());
    }

    /** Форма плавающих пикселей там, где они сейчас. */
    private Selection floatingSelection() {
        return floatSel.translate(floatX, floatY);
    }

    private void addLassoPoint(double x, double y) {
        // соседние точки ближе четверти пикселя не нужны
        if (lassoLen >= 2 && Math.abs(lassoPts[lassoLen - 2] - x) < 0.25 && Math.abs(lassoPts[lassoLen - 1] - y) < 0.25) return;
        if (lassoLen + 2 > lassoPts.length) lassoPts = Arrays.copyOf(lassoPts, lassoPts.length * 2);
        lassoPts[lassoLen++] = x;
        lassoPts[lassoLen++] = y;
    }

    private static Rectangle marqueeRect(double ax, double ay, double bx, double by, boolean square) {
        if (square) {
            double dx = bx - ax, dy = by - ay, d = Math.max(Math.abs(dx), Math.abs(dy));
            bx = ax + Math.copySign(d, dx);
            by = ay + Math.copySign(d, dy);
        }
        int x0 = (int) Math.round(Math.min(ax, bx)), y0 = (int) Math.round(Math.min(ay, by));
        int x1 = (int) Math.round(Math.max(ax, bx)), y1 = (int) Math.round(Math.max(ay, by));
        return new Rectangle(x0, y0, x1 - x0, y1 - y0);
    }

    /** Точка внутри выделения: в маске пикселей или на захваченном объекте (там нажатие тянет выделенное). */
    private boolean insideSelection(double x, double y) {
        if (floating != null ? floatingSelection().contains(x, y) : rasterSel != null && rasterSel.contains(x, y)) return true;
        if (rasterSel == null) return false;
        for (Shape s : selection) if (s.contains(x, y) || s.hit(x, y, pickTolerance)) return true;
        return false;
    }

    /** Модификаторы сочетают новое выделение с прежним (Shift, Alt; Ctrl+Alt — копия выделенного). */
    private static boolean combining(int mods) {
        return (mods & (SHIFT | ALT)) != 0 && (mods & CTRL) == 0;
    }

    private void pressMarquee(double x, double y, int mods) {
        boolean shift = (mods & SHIFT) != 0, alt = (mods & ALT) != 0;
        boolean combine = combining(mods) && (rasterSel != null || floating != null);
        if (combine) {
            commitFloating();
        } else if (floating != null) {
            if (insideSelection(x, y)) {
                startFloatDrag();
                return;
            }
            commitFloating();
        } else if (insideSelection(x, y)) {
            // тянуть выделенное; Ctrl+Alt — его копию
            if (lift(alt)) startFloatDrag();
            return;
        }
        // Photoshop: Shift — добавить, Alt — вычесть, Shift+Alt — пересечь с прежним
        selOp = !combine ? Selection.Op.REPLACE : shift && alt ? Selection.Op.INTERSECT : shift ? Selection.Op.ADD : Selection.Op.SUBTRACT;
        selBase = combine ? rasterSel : null;
        selShapesBefore = selIndices();
        shiftLock = combine && shift;
        pendingSel = null;
        if (!combine) {
            rasterSel = null;
            selection.clear();
        }
        if (tool == Tool.LASSO || tool == Tool.POLY_LASSO) {
            lassoPts = new double[64];
            lassoLen = 0;
            addLassoPoint(x, y);
        }
        // многоугольное лассо: вершины ставятся щелчками, без перетаскивания
        if (tool == Tool.POLY_LASSO) polygon = true;
        else drag = Drag.RASTER_MARQUEE;
    }

    /** Щелчок многоугольного лассо: вершина; по первой вершине или двойным щелчком контур замыкается. */
    private void polygonClick(double x, double y, int mods) {
        if (lassoLen >= 6 && Math.hypot(x - lassoPts[0], y - lassoPts[1]) <= Math.max(1, pickTolerance * 1.5)) {
            closePolygon();
            return;
        }
        addLassoPoint(x, y);
        if ((mods & DOUBLE) != 0) closePolygon();
    }

    private void closePolygon() {
        if (!polygon) return;
        Selection made = Selection.lasso(Arrays.copyOf(lassoPts, lassoLen));
        lassoPts = null;
        polygon = false;
        endMarquee(made);
    }

    /** Бросить незамкнутый многоугольник: выделение — как было до первого щелчка. */
    private void cancelPolygon() {
        if (!polygon) return;
        lassoPts = null;
        polygon = false;
        selBase = null;
        rasterSel = committedSel;
        restoreSelection(selShapesBefore);
    }

    /** Новое выделение готово: сочетается с прежним, захватывает объекты и пишется шагом отмены. */
    private void endMarquee(Selection made) {
        rasterSel = Selection.combine(selBase, made, selOp);
        pendingSel = null;
        selBase = null;
        capture();
        pushSelection(selShapesBefore);
    }

    /** Записать шаг, где менялось только выделение (растра и захваченных объектов). */
    private void pushSelection(int[] shapesBefore) {
        history.push(recordRaster(new History.Entry().selection(shapesBefore, selIndices())));
    }

    /** Шаг помнит выделение растра до (записанное прошлым шагом) и после (текущее). */
    private History.Entry recordRaster(History.Entry e) {
        e.raster(committedSel, rasterSel);
        committedSel = rasterSel;
        return e;
    }

    /** Захватить объекты, которые задевает выделение (как рамка "Перемещения"; повёрнутые — по настоящему контуру). */
    private void capture() {
        selection.clear();
        if (rasterSel == null) return;
        java.awt.geom.Area area = rasterSel.area();
        for (Shape s : drawing.shapes) if (s.intersects(area)) selection.add(s);
    }

    /** Плавающие пиксели сдвинулись: захваченные объекты едут за ними. */
    private void followFloat() {
        int dx = floatX - shapeAnchorX, dy = floatY - shapeAnchorY;
        if (dx != 0 || dy != 0) for (Shape s : selection) s.translate(dx, dy);
        shapeAnchorX = floatX;
        shapeAnchorY = floatY;
    }

    /** Захваченные объекты поедут с плавающими пикселями; copy — вместо них их копии поверх всех (Alt, вставка). */
    private void attachShapes(List<Shape> copies) {
        shapeAnchorX = floatX;
        shapeAnchorY = floatY;
        if (copies == null && selection.isEmpty()) return;
        floatShapesBefore = drawing.copyShapes();
        floatSelBefore = selIndices();
        if (copies != null) {
            drawing.shapes.addAll(copies);
            selection.clear();
            selection.addAll(copies);
        }
    }

    /** Копии выделенных объектов в порядке стопки. */
    private List<Shape> selectedCopies() {
        List<Shape> out = new ArrayList<>();
        for (Shape s : drawing.shapes) if (selection.contains(s)) out.add(s.copy());
        return out;
    }

    /** Поднять пиксели выделения в плавающие; copyOnly (Alt) — не очищать место. */
    private boolean lift(boolean copyOnly) {
        Rectangle src = rasterSel.within(drawing.width(), drawing.height());
        if (src.isEmpty()) return false;
        // пиксели всех слоёв сведены в один кусок (вне маски прозрачны); опускаются потом в слой для рисования
        if (rasterSel.isRect()) rasterSel = Selection.rect(src);
        liftSel = rasterSel;
        floating = drawing.flattenRaster(src);
        RasterOps.keepInside(floating, rasterSel, src.x, src.y);
        floatX = src.x;
        floatY = src.y;
        floatSel = rasterSel.translate(-src.x, -src.y);
        attachShapes(copyOnly && !selection.isEmpty() ? selectedCopies() : null);
        if (copyOnly) {
            liftRect = null;
            liftState = null;
        } else {
            liftRect = src;
            liftState = drawing.captureLayers(src);
            for (Drawing.Layer l : drawing.layers()) RasterOps.clear(l.image(), rasterSel);
            syncCanvas(src);
        }
        return true;
    }

    private void startFloatDrag() {
        floatStartX = floatX;
        floatStartY = floatY;
        drag = Drag.MOVE_FLOATING;
    }

    /** Опустить плавающие пиксели на растр (Enter, щелчок вне выделения, смена инструмента). Перенос целиком — один шаг отмены. */
    public void commitFloating() {
        if (floating == null) return;
        revision++;
        Rectangle dest = floatingRect().intersection(full());
        // выделение — там, где опустились пиксели (до записи шага: шаг его помнит)
        Selection at = floatingSelection();
        rasterSel = dest.isEmpty() ? null : at.isRect() ? Selection.rect(dest) : at;
        Rectangle u = RasterOps.union(liftRect, dest.isEmpty() ? null : dest);
        if (u != null) {
            u = u.intersection(full());
            Drawing.LayerState before = drawing.widen(liftState != null ? liftState : drawing.captureLayers(null), u);
            RasterOps.paste(drawing.paintLayer().image(), floating, floatX, floatY, null);
            syncCanvas(u);
            push(floatShapesBefore, floatShapesBefore != null ? floatSelBefore : selIndices(), before, u, null);
        } else if (floatShapesBefore != null) {
            push(floatShapesBefore, floatSelBefore, drawing.captureLayers(null), null, null);
        }
        dropFloating();
    }

    private void dropFloating() {
        floating = null;
        floatSel = null;
        liftSel = null;
        floatShapesBefore = null;
        floatSelBefore = null;
        liftRect = null;
        liftState = null;
    }

    /** Отменить перенос: поднятые пиксели вернуть на место, вставленные выбросить. */
    private void cancelFloating() {
        if (floating == null) return;
        if (floatShapesBefore != null) {
            // объекты — как до подъёма (вставленные и Alt-копии исчезают)
            drawing.shapes.clear();
            for (Shape s : floatShapesBefore) drawing.shapes.add(s.copy());
            restoreSelection(floatSelBefore);
        }
        if (liftRect != null) {
            drawing.restoreLayers(liftState);
            syncCanvas(liftRect);
            rasterSel = liftSel;
        } else {
            rasterSel = committedSel;
        }
        dropFloating();
    }

    /** Плавающие пиксели удалить (Delete): поднятое место остаётся пустым. */
    private void deleteFloating() {
        List<Shape> before = floatShapesBefore != null ? floatShapesBefore : selection.isEmpty() ? null : drawing.copyShapes();
        int[] sel = floatShapesBefore != null ? floatSelBefore : selIndices();
        Drawing.LayerState layers = liftRect != null ? liftState : drawing.captureLayers(null);
        if (!selection.isEmpty()) {
            drawing.removeShapes(new ArrayList<>(selection));
            selection.clear();
        }
        if (before != null || liftRect != null) push(before, sel, layers, liftRect, null);
        dropFloating();
    }

    /** Выделить весь растр (Ctrl+A в растровых инструментах). */
    public void selectAllRaster() {
        revision++;
        commitFloating();
        int[] before = selIndices();
        rasterSel = Selection.rect(full());
        if (tool.selects()) capture();
        pushSelection(before);
    }

    /** Снять выделение растра, опустив плавающие пиксели. */
    public void deselectRaster() {
        revision++;
        cancelPolygon();
        commitFloating();
        int[] before = selIndices();
        rasterSel = null;
        if (tool.selects()) selection.clear();
        pushSelection(before);
    }

    // ---- клавиатура ----

    /** Клавиша (с модификаторами). true — обработана; false — GUI решает сам (символ для charTyped, Esc — сохранить и закрыть). */
    public boolean key(Key k, int mods) {
        if (k == null || drag != Drag.NONE) return false;
        revision++;
        boolean ctrl = (mods & CTRL) != 0, shift = (mods & SHIFT) != 0;
        if (editing != null) return textKey(k, mods);
        if (polygon) {
            switch (k) {
                case ENTER:
                    closePolygon();
                    return true;
                case ESCAPE:
                    cancelPolygon();
                    return true;
                case BACKSPACE:
                case DELETE:
                    // убрать последнюю вершину; последняя — отмена
                    if (lassoLen > 2) lassoLen -= 2;
                    else cancelPolygon();
                    return true;
                default:
                    break;
            }
        }
        if (ctrl) {
            switch (k) {
                case Z: return shift ? redo() : undo();
                case Y: return redo();
                case C: return copy();
                case X: return cut();
                case V: return paste();
                case A:
                    if (tool == Tool.MOVE) selectAllShapes();
                    else selectAllRaster();
                    return true;
                case D:
                    if (tool == Tool.MOVE) return duplicate();
                    deselectRaster();
                    return true;
                case RBRACKET: return order(true, shift);
                case LBRACKET: return order(false, shift);
                default: return false;
            }
        }
        switch (k) {
            case DELETE:
            case BACKSPACE:
                return deleteSelection();
            case ENTER:
                if (floating != null) {
                    commitFloating();
                    return true;
                }
                return tool == Tool.MOVE && editSelectedText();
            case ESCAPE:
                if (floating != null || rasterSel != null) {
                    deselectRaster();
                    return true;
                }
                if (!selection.isEmpty()) {
                    selection.clear();
                    return true;
                }
                return false;
            case LEFT: return nudge(-1, 0, shift);
            case RIGHT: return nudge(1, 0, shift);
            case UP: return nudge(0, -1, shift);
            case DOWN: return nudge(0, 1, shift);
            default:
                break;
        }
        Group g = Group.forKey(k);
        if (g != null && (mods & ALT) == 0) {
            // клавиша — текущий инструмент группы, Shift+клавиша — следующий по кругу (Photoshop)
            Tool t = groupTool(g);
            if (shift) t = g.tools.get((g.tools.indexOf(t) + 1) % g.tools.size());
            setTool(t);
            groupTools.put(g, t);
            return true;
        }
        return false;
    }

    private boolean nudge(int dx, int dy, boolean big) {
        int step = big ? NUDGE_SHIFT : NUDGE;
        // инструменты выделения: стрелки двигают выделенное (пиксели и захваченные объекты) вместе
        if (tool.selects() && floating == null && rasterSel != null) lift(false);
        if (floating != null) {
            floatX += dx * step;
            floatY += dy * step;
            followFloat();
            rasterSel = floatingSelection();
            return true;
        }
        if (!selection.isEmpty()) {
            List<Shape> before = drawing.copyShapes();
            int[] sel = selIndices();
            for (Shape s : selection) s.translate(dx * step, dy * step);
            pushShapes(before, sel, "nudge");
            return true;
        }
        return false;
    }

    /** Delete: выделенные объекты, плавающие пиксели или пиксели выделения растра. */
    public boolean deleteSelection() {
        revision++;
        if (floating != null) {
            deleteFloating();
            return true;
        }
        if (rasterSel != null && tool.selects()) {
            // пиксели маски и захваченные объекты — одним шагом
            Rectangle r = rasterSel.within(drawing.width(), drawing.height());
            List<Shape> before = selection.isEmpty() ? null : drawing.copyShapes();
            int[] sel = selIndices();
            Drawing.LayerState layers = drawing.captureLayers(r.isEmpty() ? null : r);
            if (!r.isEmpty()) {
                for (Drawing.Layer l : drawing.layers()) RasterOps.clear(l.image(), rasterSel);
                syncCanvas(r);
            }
            if (before != null) {
                drawing.removeShapes(new ArrayList<>(selection));
                selection.clear();
            }
            if (before != null || !r.isEmpty()) push(before, sel, layers, r.isEmpty() ? null : r, null);
            return true;
        }
        if (!selection.isEmpty()) {
            List<Shape> before = drawing.copyShapes();
            int[] sel = selIndices();
            Drawing.LayerState layers = drawing.captureLayers(null);
            drawing.removeShapes(new ArrayList<>(selection));
            selection.clear();
            push(before, sel, layers, null, null);
            return true;
        }
        if (rasterSel != null && tool.raster()) {
            Rectangle r = rasterSel.within(drawing.width(), drawing.height());
            if (r.isEmpty()) return true;
            Drawing.LayerState before = drawing.captureLayers(r);
            for (Drawing.Layer l : drawing.layers()) RasterOps.clear(l.image(), rasterSel);
            syncCanvas(r);
            push(null, selIndices(), before, r, null);
            return true;
        }
        return false;
    }

    /** Ctrl+C: объекты в "Перемещении" или при выделенных объектах, иначе пиксели выделения. */
    public boolean copy() {
        if (tool.selects() && (floating != null || rasterSel != null)) {
            // инструменты выделения: пиксели маски вместе с захваченными объектами
            List<Shape> shapes = selection.isEmpty() ? null : selectedCopies();
            if (!copyPixels()) return false;
            rasterClipShapes = shapes;
            return true;
        }
        if (!selection.isEmpty()) {
            List<Shape> list = new ArrayList<>();
            for (Shape s : selection) list.add(s.copy());
            shapeClipboard = list;
            rasterClipLast = false;
            return true;
        }
        if (tool.raster() && copyPixels()) {
            rasterClipShapes = null;
            return true;
        }
        return false;
    }

    /** Скопировать плавающие пиксели или пиксели маски. */
    private boolean copyPixels() {
        if (floating != null) {
            rasterClipboard = RasterOps.copy(floating, new Rectangle(0, 0, floating.getWidth(), floating.getHeight()));
            rasterClipX = floatX;
            rasterClipY = floatY;
            rasterClipSel = floatSel;
            rasterClipLast = true;
            return true;
        }
        if (rasterSel != null && tool.raster()) {
            Rectangle r = rasterSel.within(drawing.width(), drawing.height());
            if (r.isEmpty()) return false;
            rasterClipboard = drawing.flattenRaster(r);
            RasterOps.keepInside(rasterClipboard, rasterSel, r.x, r.y);
            rasterClipSel = rasterSel.isRect() ? null : rasterSel.translate(-r.x, -r.y);
            rasterClipX = r.x;
            rasterClipY = r.y;
            rasterClipLast = true;
            return true;
        }
        return false;
    }

    /** Ctrl+X: скопировать и удалить. */
    public boolean cut() {
        return copy() && deleteSelection();
    }

    /** Ctrl+V: в "Перемещении" — объекты, в "Выделении" — пиксели, в остальных — что копировали последним. */
    public boolean paste() {
        revision++;
        boolean raster = tool.selects() || tool != Tool.MOVE && rasterClipLast;
        if (raster && rasterClipboard == null) raster = false;
        if (!raster && shapeClipboard == null) raster = rasterClipboard != null;
        if (raster) return pasteRaster();
        if (shapeClipboard == null) return false;
        List<Shape> copies = new ArrayList<>();
        for (Shape s : shapeClipboard) {
            s.translate(PASTE_OFFSET, PASTE_OFFSET);
            copies.add(s.copy());
        }
        insertShapes(copies);
        return true;
    }

    private boolean pasteRaster() {
        endTextEdit();
        if (!tool.selects()) setTool(Tool.MARQUEE);
        commitFloating();
        selection.clear();
        floating = RasterOps.copy(rasterClipboard, new Rectangle(0, 0, rasterClipboard.getWidth(), rasterClipboard.getHeight()));
        floatX = rasterClipX;
        floatY = rasterClipY;
        // скопированные с пикселями объекты — копиями поверх всех, в своём порядке, и едут вместе с пикселями
        List<Shape> copies = null;
        if (rasterClipShapes != null) {
            copies = new ArrayList<>();
            for (Shape s : rasterClipShapes) copies.add(s.copy());
        }
        attachShapes(copies);
        if (!floatingRect().intersects(full())) {
            floatX = (drawing.width() - floating.getWidth()) / 2;
            floatY = (drawing.height() - floating.getHeight()) / 2;
            followFloat();
        }
        liftRect = null;
        liftState = null;
        liftSel = null;
        floatSel = rasterClipSel != null ? rasterClipSel : Selection.rect(new Rectangle(0, 0, floating.getWidth(), floating.getHeight()));
        rasterSel = floatingSelection();
        return true;
    }

    /** Добавить объекты поверх остальных, выделить их и перейти в "Перемещение". */
    private void insertShapes(List<Shape> list) {
        endTextEdit();
        commitFloating();
        setTool(Tool.MOVE);
        List<Shape> before = drawing.copyShapes();
        int[] sel = selIndices();
        drawing.shapes.addAll(list);
        selection.clear();
        selection.addAll(list);
        pushShapes(before, sel, null);
    }

    /** Ctrl+D в "Перемещении": копии выделенных со сдвигом. */
    public boolean duplicate() {
        if (selection.isEmpty()) return false;
        revision++;
        List<Shape> copies = new ArrayList<>();
        for (Shape s : selection) {
            Shape c = s.copy();
            c.translate(PASTE_OFFSET, PASTE_OFFSET);
            copies.add(c);
        }
        insertShapes(copies);
        return true;
    }

    /** Выделить все объекты (Ctrl+A в "Перемещении"). */
    public void selectAllShapes() {
        revision++;
        selection.clear();
        selection.addAll(drawing.shapes);
    }

    /** Порядок в стопке: Ctrl+] выше, Ctrl+[ ниже на один (объект или растровый слой); с Shift — на самый верх или в самый низ. */
    public boolean order(boolean up, boolean toEnd) {
        if (selection.isEmpty()) return false;
        revision++;
        List<Shape> before = drawing.copyShapes();
        int[] sel = selIndices();
        Drawing.LayerState layers = drawing.captureLayers(null);
        List<Object> list = drawing.stack();
        if (toEnd) {
            List<Object> picked = new ArrayList<>(), rest = new ArrayList<>();
            for (Object o : list) (isSelected(o) ? picked : rest).add(o);
            list.clear();
            if (up) {
                list.addAll(rest);
                list.addAll(picked);
            } else {
                list.addAll(picked);
                list.addAll(rest);
            }
        } else if (up) {
            for (int i = list.size() - 2; i >= 0; i--) {
                if (isSelected(list.get(i)) && !isSelected(list.get(i + 1))) Collections.swap(list, i, i + 1);
            }
        } else {
            for (int i = 1; i < list.size(); i++) {
                if (isSelected(list.get(i)) && !isSelected(list.get(i - 1))) Collections.swap(list, i, i - 1);
            }
        }
        drawing.setStack(list);
        sortSelection();
        push(before, sel, layers, null, null);
        return true;
    }

    private boolean isSelected(Object o) {
        if (!(o instanceof Shape)) return false;
        for (Shape s : selection) if (s == o) return true;
        return false;
    }

    // ---- отмена ----

    /** Ctrl+Z. Сначала заканчивает ввод текста; плавающие пиксели просто отменяются (поднятые возвращаются на место). */
    public boolean undo() {
        if (drag != Drag.NONE) return false;
        revision++;
        endTextEdit();
        if (polygon) {
            cancelPolygon();
            return true;
        }
        if (floating != null) {
            cancelFloating();
            return true;
        }
        History.Entry e = history.undo(drawing);
        if (e == null) return false;
        afterHistory(e, true);
        return true;
    }

    /** Ctrl+Y или Ctrl+Shift+Z. */
    public boolean redo() {
        if (drag != Drag.NONE) return false;
        revision++;
        endTextEdit();
        commitFloating();
        History.Entry e = history.redo(drawing);
        if (e == null) return false;
        afterHistory(e, false);
        return true;
    }

    private void afterHistory(History.Entry e, boolean undo) {
        restoreSelection(e.selection(undo));
        if (e.hasRaster()) {
            rasterSel = e.raster(undo);
            committedSel = rasterSel;
        }
        Rectangle r = e.rasterRect(undo);
        if (r != null) syncCanvas(r);
    }

    /** Пиксели слоёв изменились в r: пересвести это место (и растр уже не тот, что был до смены разрешения). */
    private void syncCanvas(Rectangle r) {
        rasterEdits++;
        stale = RasterOps.union(stale, r);
    }
}
