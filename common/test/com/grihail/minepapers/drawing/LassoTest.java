package com.grihail.minepapers.drawing;

import static com.grihail.minepapers.drawing.DrawingEditor.ALT;
import static com.grihail.minepapers.drawing.DrawingEditor.CTRL;
import static com.grihail.minepapers.drawing.DrawingEditor.DOUBLE;
import static com.grihail.minepapers.drawing.DrawingEditor.SHIFT;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import com.grihail.minepapers.drawing.DrawingEditor.Key;
import com.grihail.minepapers.drawing.DrawingEditor.Group;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;

/** Выделение-маска: лассо, клип мазков и заливки, подъём, копирование и удаление только выбранных пикселей. */
class LassoTest {

    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    /** Треугольник (0, 0) - (20, 0) - (0, 20): выбраны пиксели, чей центр внутри (x + y + 1 < 20). */
    private static void lassoTriangle(DrawingEditor ed) {
        ed.setTool(Tool.LASSO);
        ed.press(0, 0, 0);
        ed.drag(20, 0, 0);
        ed.drag(0, 20, 0);
        ed.release(0, 20, 0);
    }

    /** Весь растр красный. */
    private static DrawingEditor redEditor() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        ed.setTool(Tool.FILL);
        ed.setColor(RED);
        ed.press(30, 30, 0);
        ed.release(30, 30, 0);
        return ed;
    }

    @Test
    void lassoBuildsAPixelMask() {
        Selection s = Selection.lasso(new double[] { 0, 0, 20, 0, 0, 20 });
        assertNotNull(s);
        assertFalse(s.isRect());
        assertTrue(s.contains(1, 1));
        assertTrue(s.contains(9, 9), "centre 9.5 + 9.5 < 20");
        assertFalse(s.contains(10, 10));
        assertFalse(s.contains(15, 15));
        assertFalse(s.contains(-1, 0));
        Rectangle b = s.bounds();
        assertEquals(0, b.x);
        assertEquals(0, b.y);
        assertTrue(b.width >= 19 && b.width <= 20, "bounds trimmed to the selected pixels");
        Selection moved = s.translate(5, 7);
        assertTrue(moved.contains(6, 8));
        assertFalse(moved.contains(1, 1));
        assertNull(Selection.lasso(new double[] { 0, 0, 5, 5 }), "two points select nothing");
        assertNull(Selection.lasso(new double[] { 0, 0, 10, 0, 20, 0 }), "a flat path selects nothing");
    }

    @Test
    void strokesAndFillStayInsideTheMask() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        lassoTriangle(ed);
        assertNotNull(ed.rasterSelection());
        assertFalse(ed.rasterSelection().isRect());

        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        ed.press(0, 15, 0);
        ed.drag(39, 15, 0);
        ed.release(39, 15, 0);
        BufferedImage r = ed.drawing().raster();
        assertEquals(RED, r.getRGB(1, 15), "inside the triangle");
        assertEquals(0, r.getRGB(10, 15), "inside the bounds but outside the triangle");
        assertEquals(0, r.getRGB(30, 15));

        ed.setTool(Tool.FILL);
        ed.setColor(BLUE);
        ed.press(2, 2, 0);
        ed.release(2, 2, 0);
        r = ed.drawing().raster();
        assertEquals(BLUE, r.getRGB(2, 2));
        assertEquals(0, r.getRGB(15, 15), "fill does not leak out of the mask");
        assertEquals(0, r.getRGB(35, 35));
    }

    @Test
    void liftMovesOnlyMaskedPixels() {
        DrawingEditor ed = redEditor();
        lassoTriangle(ed);
        // перенос треугольника на 20 вправо
        ed.press(3, 3, 0);
        ed.drag(23, 3, 0);
        ed.release(23, 3, 0);
        assertNotNull(ed.floating());
        assertEquals(0, ed.drawing().raster().getRGB(2, 2), "the hole has the triangle's shape");
        assertEquals(RED, ed.drawing().raster().getRGB(15, 15), "the rest of the bounds stays");
        assertTrue(ed.rasterSelection().contains(22, 2), "the mask travels with the pixels");
        assertFalse(ed.rasterSelection().contains(2, 2));
        assertTrue(ed.key(Key.ENTER, 0));
        assertEquals(0, ed.drawing().raster().getRGB(2, 2));
        assertEquals(RED, ed.drawing().raster().getRGB(22, 2));
        ed.undo();
        assertEquals(RED, ed.drawing().raster().getRGB(2, 2), "one undo step");
        assertTrue(ed.rasterSelection().contains(2, 2), "undo puts the selection back too");

        // Ctrl+Alt: копия, место не пустеет
        ed.key(Key.D, CTRL);
        lassoTriangle(ed);
        ed.press(3, 3, CTRL | ALT);
        ed.drag(13, 23, CTRL | ALT);
        ed.release(13, 23, CTRL | ALT);
        assertEquals(RED, ed.drawing().raster().getRGB(2, 2));
    }

    @Test
    void deleteCopyAndPasteUseTheMask() {
        DrawingEditor ed = redEditor();
        lassoTriangle(ed);
        assertTrue(ed.key(Key.C, CTRL));
        assertTrue(ed.key(Key.DELETE, 0));
        assertEquals(0, ed.drawing().raster().getRGB(2, 2));
        assertEquals(RED, ed.drawing().raster().getRGB(15, 15));
        ed.undo();
        assertEquals(RED, ed.drawing().raster().getRGB(2, 2));

        assertTrue(ed.key(Key.V, CTRL));
        BufferedImage fl = ed.floating();
        assertNotNull(fl);
        assertEquals(RED, fl.getRGB(2, 2));
        assertEquals(0, fl.getRGB(15, 15), "copied pixels outside the mask are transparent");
        assertFalse(ed.rasterSelection().isRect(), "the pasted pixels keep the lasso outline");
        ed.key(Key.ESCAPE, 0);

        // Ctrl+A — прямоугольная маска, Ctrl+D — снять
        assertTrue(ed.key(Key.A, CTRL));
        assertTrue(ed.rasterSelection().isRect());
        assertEquals(new Rectangle(0, 0, 40, 40), ed.rasterSelection().bounds());
        assertTrue(ed.key(Key.D, CTRL));
        assertNull(ed.rasterSelection());
    }

    @Test
    void groupHotkeysPickAndCycleLikePhotoshop() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        assertTrue(ed.key(Key.M, 0));
        assertEquals(Tool.MARQUEE, ed.tool());
        assertTrue(ed.key(Key.M, SHIFT));
        assertEquals(Tool.ELLIPSE_MARQUEE, ed.tool(), "Shift+M: next tool of the group");
        assertTrue(ed.key(Key.M, SHIFT));
        assertEquals(Tool.LASSO, ed.tool(), "the lasso is in the selection group");
        assertTrue(ed.key(Key.M, SHIFT));
        assertEquals(Tool.POLY_LASSO, ed.tool(), "and the polygonal lasso");
        assertTrue(ed.key(Key.M, SHIFT));
        assertEquals(Tool.MARQUEE, ed.tool(), "and round again");
        assertTrue(ed.key(Key.M, SHIFT));

        // группа помнит свой инструмент; кисть и карандаш — отдельные кнопки
        assertTrue(ed.key(Key.B, 0));
        assertEquals(Tool.BRUSH, ed.tool());
        assertTrue(ed.key(Key.B, SHIFT));
        assertEquals(Tool.BRUSH, ed.tool(), "the brush is alone in its group");
        assertTrue(ed.key(Key.N, 0));
        assertEquals(Tool.PENCIL, ed.tool());
        assertTrue(ed.key(Key.M, 0));
        assertEquals(Tool.ELLIPSE_MARQUEE, ed.tool());
        assertEquals(Tool.ELLIPSE_MARQUEE, ed.groupTool(Group.MARQUEE));
        assertNull(Group.forKey(Key.L), "no separate lasso group");

        // выбор из меню группы (setTool) тоже запоминается
        ed.setTool(Tool.ARROW);
        assertTrue(ed.key(Key.T, 0));
        assertTrue(ed.key(Key.U, 0));
        assertEquals(Tool.ARROW, ed.tool());
        assertTrue(ed.key(Key.U, SHIFT));
        assertEquals(Tool.RECT, ed.tool(), "after the last tool comes the first");

        // восстановление выбора прошлого открытия
        DrawingEditor next = new DrawingEditor(new Drawing(40, 40));
        next.setTool(Tool.MOVE);
        next.setGroupTool(Tool.ELLIPSE_MARQUEE);
        next.setGroupTool(Tool.ELLIPSE);
        assertEquals(Tool.MOVE, next.tool(), "restoring does not pick a tool");
        assertTrue(next.key(Key.M, 0));
        assertEquals(Tool.ELLIPSE_MARQUEE, next.tool());
        next.setGroupTool(Tool.LASSO);
        assertEquals(Tool.LASSO, next.tool(), "the active group follows the restored choice");
    }

    @Test
    void ellipseMarqueeSelectsAnEllipse() {
        Selection s = Selection.ellipse(new Rectangle(0, 0, 20, 10));
        assertNotNull(s);
        assertTrue(s.contains(10, 5));
        assertTrue(s.contains(1, 5));
        assertFalse(s.contains(0, 0), "the corner is outside");
        assertFalse(s.contains(19, 9));

        DrawingEditor ed = redEditor();
        ed.setTool(Tool.ELLIPSE_MARQUEE);
        ed.press(0, 0, SHIFT);
        ed.drag(30, 20, SHIFT);
        ed.release(30, 20, SHIFT);
        Selection c = ed.rasterSelection();
        assertNotNull(c);
        assertEquals(new Rectangle(0, 0, 30, 30), c.bounds(), "Shift makes a circle");
        assertTrue(ed.key(Key.DELETE, 0));
        assertEquals(0, ed.drawing().raster().getRGB(15, 15));
        assertEquals(RED, ed.drawing().raster().getRGB(1, 1), "the corner of the circle's box stays");
    }

    @Test
    void polygonalLassoByClicks() {
        DrawingEditor ed = redEditor();
        ed.setTool(Tool.POLY_LASSO);
        click(ed, 0, 0, 0);
        click(ed, 20, 0, 0);
        ed.move(10, 10, 0);
        assertEquals(6, ed.lassoPath().length, "the path follows the mouse to the next corner");
        click(ed, 0, 20, 0);
        assertNull(ed.rasterSelection(), "not closed yet");
        click(ed, 0.3, 0.2, 0);
        Selection s = ed.rasterSelection();
        assertNotNull(s, "a click on the first corner closes the outline");
        assertNull(ed.lassoPath());
        assertTrue(s.contains(2, 2));
        assertFalse(s.contains(15, 15));

        // двойной щелчок замыкает, Backspace убирает угол, Esc отменяет
        ed.key(Key.D, CTRL);
        click(ed, 0, 0, 0);
        click(ed, 30, 0, 0);
        click(ed, 30, 30, 0);
        click(ed, 30, 30, DOUBLE);
        assertNotNull(ed.rasterSelection());
        assertTrue(ed.rasterSelection().contains(25, 5));
        ed.key(Key.D, CTRL);
        click(ed, 0, 0, 0);
        click(ed, 30, 0, 0);
        assertTrue(ed.key(Key.BACKSPACE, 0));
        assertTrue(ed.key(Key.ESCAPE, 0));
        assertNull(ed.lassoPath());
        assertNull(ed.rasterSelection());
    }

    private static void marquee(DrawingEditor ed, int x0, int y0, int x1, int y1, int mods) {
        ed.press(x0, y0, mods);
        ed.drag(x1, y1, mods);
        ed.release(x1, y1, mods);
    }

    @Test
    void selectionsAreUndoSteps() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        ed.setTool(Tool.MARQUEE);
        marquee(ed, 0, 0, 10, 10, 0);
        marquee(ed, 20, 20, 30, 30, 0);
        assertFalse(ed.isChanged(), "a selection does not change the drawing");
        assertTrue(ed.canUndo());
        assertTrue(ed.undo());
        assertEquals(new Rectangle(0, 0, 10, 10), ed.rasterSelection().bounds(), "undo brings the previous selection back");
        assertTrue(ed.undo());
        assertNull(ed.rasterSelection());
        assertTrue(ed.redo());
        assertTrue(ed.redo());
        assertEquals(new Rectangle(20, 20, 10, 10), ed.rasterSelection().bounds());

        // снятие выделения и "выделить всё" — тоже шаги
        ed.key(Key.D, CTRL);
        assertNull(ed.rasterSelection());
        ed.undo();
        assertEquals(new Rectangle(20, 20, 10, 10), ed.rasterSelection().bounds());
        ed.key(Key.A, CTRL);
        ed.undo();
        assertEquals(new Rectangle(20, 20, 10, 10), ed.rasterSelection().bounds());
    }

    @Test
    void shiftAddsAltSubtractsBothIntersect() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        ed.setTool(Tool.MARQUEE);
        marquee(ed, 0, 0, 10, 10, 0);
        marquee(ed, 20, 0, 30, 10, SHIFT);
        Selection s = ed.rasterSelection();
        assertTrue(s.contains(5, 5) && s.contains(25, 5), "Shift adds");
        assertFalse(s.contains(15, 5));
        assertEquals(2, s.outlines().length, "two separate outlines");

        // Shift с нажатия не делает квадрат: рамка идёт за мышью
        marquee(ed, 0, 20, 30, 25, SHIFT);
        assertTrue(ed.rasterSelection().contains(29, 24));
        assertFalse(ed.rasterSelection().contains(5, 28));

        marquee(ed, 2, 2, 8, 8, ALT);
        s = ed.rasterSelection();
        assertFalse(s.contains(5, 5), "Alt subtracts");
        assertTrue(s.contains(1, 1));
        assertEquals(4, s.outlines().length, "the hole has its own outline");

        // Alt внутри выделения — тоже вычитание, а не перенос пикселей
        ed.setTool(Tool.ELLIPSE_MARQUEE);
        marquee(ed, 20, 0, 30, 10, ALT);
        assertTrue(ed.rasterSelection().contains(20, 0), "the corner outside the ellipse stays");
        assertFalse(ed.rasterSelection().contains(25, 5));

        ed.setTool(Tool.MARQUEE);
        marquee(ed, 0, 0, 40, 22, SHIFT | ALT);
        s = ed.rasterSelection();
        assertTrue(s.contains(1, 1));
        assertTrue(s.contains(10, 21), "intersection keeps the strip");
        assertFalse(s.contains(10, 23), "Shift+Alt intersects");

        // каждое сочетание — шаг отмены
        ed.undo();
        assertTrue(ed.rasterSelection().contains(10, 24));
        ed.setTool(Tool.LASSO);
        ed.press(0, 18, ALT);
        ed.drag(40, 18, ALT);
        ed.drag(40, 40, ALT);
        ed.release(0, 40, ALT);
        assertFalse(ed.rasterSelection().contains(10, 24), "the lasso subtracts too");
        assertTrue(ed.rasterSelection().contains(1, 1));
    }

    @Test
    void polygonalLassoAddsWithShift() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        ed.setTool(Tool.MARQUEE);
        marquee(ed, 0, 0, 10, 10, 0);
        ed.setTool(Tool.POLY_LASSO);
        click(ed, 20, 20, SHIFT);
        click(ed, 30, 20, 0);
        click(ed, 30, 30, 0);
        assertTrue(ed.key(Key.ESCAPE, 0));
        assertEquals(new Rectangle(0, 0, 10, 10), ed.rasterSelection().bounds(), "Esc keeps the old selection");
        click(ed, 20, 20, SHIFT);
        click(ed, 30, 20, 0);
        click(ed, 30, 30, DOUBLE);
        assertTrue(ed.rasterSelection().contains(5, 5));
        assertTrue(ed.rasterSelection().contains(28, 22));
    }

    private static void click(DrawingEditor ed, double x, double y, int mods) {
        ed.press(x, y, mods);
        ed.release(x, y, mods);
    }

    /** Красный растр и синий прямоугольник 25..35 поверх. */
    private static DrawingEditor withShape() {
        DrawingEditor ed = new DrawingEditor(new Drawing(60, 60));
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        ed.press(2, 2, 0);
        ed.drag(8, 2, 0);
        ed.release(8, 2, 0);
        ed.setTool(Tool.RECT);
        ed.setColor(BLUE);
        ed.press(25, 25, 0);
        ed.drag(35, 35, 0);
        ed.release(35, 35, 0);
        ed.setTool(Tool.MARQUEE);
        return ed;
    }

    @Test
    void selectionCapturesShapesAndMovesThemWithPixels() {
        DrawingEditor ed = withShape();
        Shape rect = ed.drawing().shapes.get(0);
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        assertEquals(1, ed.selection().size(), "the selection touches the rectangle");
        assertTrue(ed.handles().isEmpty(), "no resize handles in selection tools");

        ed.press(3, 2.5, 0);
        ed.drag(13, 12.5, 0);
        ed.release(13, 12.5, 0);
        assertEquals(35, rect.bounds().x, 0.01, "the shape moved with the floating pixels");
        ed.commitFloating();
        assertEquals(RED, ed.drawing().raster().getRGB(15, 12), "pixels moved");
        assertEquals(0, ed.drawing().raster().getRGB(5, 2));
        ed.undo();
        assertEquals(RED, ed.drawing().raster().getRGB(5, 2), "one undo step for both");
        assertEquals(25, ed.drawing().shapes.get(0).bounds().x, 0.01);

        // стрелки двигают оба
        ed.key(Key.D, CTRL);
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        assertTrue(ed.key(Key.RIGHT, 0));
        assertEquals(26, ed.drawing().shapes.get(0).bounds().x, 0.01);
        assertNotNull(ed.floating());
        assertTrue(ed.key(Key.D, CTRL), "deselect drops both");
        assertTrue(ed.selection().isEmpty());
        assertNull(ed.rasterSelection());
        ed.undo();
        assertNotNull(ed.rasterSelection(), "undo of the deselect");
        ed.undo();
        assertEquals(25, ed.drawing().shapes.get(0).bounds().x, 0.01);

        // Ctrl+Alt: копии пикселей и объектов
        ed.key(Key.D, CTRL);
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        ed.press(3, 2.5, CTRL | ALT);
        ed.drag(3, 22.5, CTRL | ALT);
        ed.release(3, 22.5, CTRL | ALT);
        ed.commitFloating();
        assertEquals(2, ed.drawing().shapes.size(), "a copy of the rectangle on top");
        assertEquals(25, ed.drawing().shapes.get(0).bounds().y, 0.01);
        assertEquals(45, ed.drawing().shapes.get(1).bounds().y, 0.01);
        assertEquals(RED, ed.drawing().raster().getRGB(5, 2));
        assertEquals(RED, ed.drawing().raster().getRGB(5, 22));
        ed.undo();
        assertEquals(1, ed.drawing().shapes.size());
        assertEquals(0, ed.drawing().raster().getRGB(5, 22));
    }

    @Test
    void lassoCapturesRotatedShapesByTheirOutline() {
        DrawingEditor ed = withShape();
        Shape rect = ed.drawing().shapes.get(0);
        rect.rotation = 45;
        // угол рамки по осям (25, 25) повёрнутым квадратом не занят
        ed.press(23, 23, 0);
        ed.drag(26, 26, 0);
        ed.release(26, 26, 0);
        assertTrue(ed.selection().isEmpty(), "the empty corner of the rotated square does not capture it");
        ed.press(28, 28, 0);
        ed.drag(32, 32, 0);
        ed.release(32, 32, 0);
        assertEquals(1, ed.selection().size());
    }

    @Test
    void deleteAndCopyPasteTakeShapesWithPixels() {
        DrawingEditor ed = withShape();
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        assertTrue(ed.key(Key.C, CTRL));
        assertTrue(ed.key(Key.V, CTRL));
        assertNotNull(ed.floating());
        assertEquals(2, ed.drawing().shapes.size(), "pasted shape is on top");
        assertEquals(1, ed.selection().size());
        assertSame(ed.drawing().shapes.get(1), ed.selection().get(0));
        assertTrue(ed.key(Key.ESCAPE, 0));
        assertEquals(2, ed.drawing().shapes.size());
        ed.undo();
        assertEquals(2, ed.drawing().shapes.size(), "deselect is its own step");
        ed.undo();
        assertEquals(1, ed.drawing().shapes.size(), "paste is one step");

        ed.key(Key.D, CTRL);
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        assertTrue(ed.key(Key.DELETE, 0));
        assertTrue(ed.drawing().shapes.isEmpty());
        assertEquals(0, ed.drawing().raster().getRGB(5, 2));
        ed.undo();
        assertEquals(1, ed.drawing().shapes.size(), "delete is one step");
        assertEquals(RED, ed.drawing().raster().getRGB(5, 2));

        // кисть по-прежнему режется маской, объекты не трогает
        ed.press(0, 0, 0);
        ed.drag(27, 27, 0);
        ed.release(27, 27, 0);
        ed.setTool(Tool.BRUSH);
        assertTrue(ed.selection().isEmpty());
    }

    @Test
    void maskClipsTheStrokeMask() {
        Selection s = Selection.lasso(new double[] { 0, 0, 10, 0, 0, 10 });
        RasterOps.Mask m = new RasterOps.Mask(20, 20, s);
        m.pencil(0, 2, 19, 2, 1);
        BufferedImage img = RasterOps.newImage(20, 20);
        m.apply(img, RED, false);
        assertEquals(RED, img.getRGB(1, 2));
        assertEquals(RED, img.getRGB(6, 2));
        assertEquals(0, img.getRGB(8, 2), "8.5 + 2.5 > 10: outside");
        assertEquals(0, img.getRGB(15, 2));
    }
}
