package com.grihail.minepapers.drawing;

import static com.grihail.minepapers.drawing.DrawingEditor.*;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

/** Поворот объектов (модель и редактор) и смена разрешения без накопления потерь. */
class RotationTest {

    private static final double EPS = 1e-3;

    private static DrawingEditor editor(Shape... shapes) {
        Drawing d = new Drawing(200, 200);
        d.shapes.addAll(Arrays.asList(shapes));
        DrawingEditor ed = new DrawingEditor(d);
        ed.setPickTolerance(2);
        ed.setTool(Tool.MOVE);
        return ed;
    }

    private static void drag(DrawingEditor ed, double x0, double y0, double x1, double y1, int mods) {
        ed.press(x0, y0, mods);
        ed.drag((x0 + x1) / 2, (y0 + y1) / 2, mods);
        ed.drag(x1, y1, mods);
        ed.release(x1, y1, mods);
    }

    @Test
    void rotatedRectHitAndBounds() {
        Shape r = new Shape(Shape.Type.RECT, 40, 45, 60, 55);
        r.fill = 0xFF0000FF;
        r.rotation = 90;
        // 20x10 вокруг (50, 50) повёрнут в 10x20
        assertTrue(r.hit(50, 58, 0));
        assertFalse(r.hit(58, 50, 0));
        Rectangle2D.Double a = r.aabb();
        assertEquals(45, a.x, EPS);
        assertEquals(40, a.y, EPS);
        assertEquals(10, a.width, EPS);
        assertEquals(20, a.height, EPS);
        assertEquals(new Rectangle2D.Double(40, 45, 20, 10), r.bounds(), "bounds stay unrotated");
        assertTrue(r.intersects(new Rectangle2D.Double(48, 57, 2, 2)));
        assertFalse(r.intersects(new Rectangle2D.Double(57, 47, 2, 2)));
        assertTrue(r.contains(50, 58));
    }

    @Test
    void rotationInJsonCopyAndRender() {
        Shape t = new Shape(Shape.Type.TEXT, 10, 10, 10, 10);
        t.text = "Hi";
        t.rotation = 30;
        Shape back = Shape.fromJson(t.toJson());
        assertEquals(30, back.rotation, EPS);
        assertTrue(back.sameAs(t));
        assertEquals(30, t.copy().rotation, EPS);
        Shape plain = new Shape(Shape.Type.RECT, 0, 0, 5, 5);
        assertFalse(plain.toJson().has("rot"), "no rotation - no field");
        JsonObject line = new Shape(Shape.Type.LINE, 0, 0, 5, 5).toJson();
        line.addProperty("rot", 45);
        assertEquals(0, Shape.fromJson(line).rotation, EPS, "segments rotate by their ends");

        Drawing d = new Drawing(60, 60);
        Shape bar = new Shape(Shape.Type.RECT, 10, 28, 50, 32);
        bar.fill = 0xFFFF0000;
        bar.width = 0;
        bar.rotation = 90;
        d.shapes.add(bar);
        BufferedImage img = d.render();
        assertEquals(0xFFFF0000, img.getRGB(30, 15), "vertical after rotation");
        assertEquals(0, img.getRGB(15, 30) >>> 24);
    }

    @Test
    void rotateAroundMovesCenterAndAngle() {
        Shape r = new Shape(Shape.Type.RECT, 10, 0, 20, 10);
        r.rotateAround(0, 0, 90);
        assertEquals(-5, r.centerX(), EPS);
        assertEquals(15, r.centerY(), EPS);
        assertEquals(90, r.rotation, EPS);
        r.rotateAround(r.centerX(), r.centerY(), 270);
        assertEquals(0, r.rotation, EPS);
        Shape l = new Shape(Shape.Type.LINE, 0, 0, 10, 0);
        l.rotateAround(5, 0, 90);
        assertEquals(5, l.x0, EPS);
        assertEquals(-5, l.y0, EPS);
        assertEquals(0, l.rotation, EPS);
        assertEquals(-180 + 10, Shape.normalizeAngle(190), EPS);
    }

    @Test
    void dragOutsideCornerRotatesWithSnapAndUndo() {
        Shape r = new Shape(Shape.Type.RECT, 80, 90, 120, 110);
        DrawingEditor ed = editor(r);
        ed.selectAllShapes();
        assertEquals(1, ed.selection().size());
        // чуть снаружи правого нижнего угла (120, 110)
        ed.move(124, 114, 0);
        assertEquals(Cursor.ROTATE, ed.cursor());
        ed.press(124, 114, 0);
        // поворот на ~ +40 градусов вокруг центра, со Shift - ровно 45
        double a = Math.atan2(14, 24) + Math.toRadians(40), len = Math.hypot(24, 14);
        ed.drag(100 + Math.cos(a) * len, 100 + Math.sin(a) * len, SHIFT);
        ed.release(100 + Math.cos(a) * len, 100 + Math.sin(a) * len, SHIFT);
        assertEquals(45, r.rotation, EPS);
        assertEquals(100, r.centerX(), EPS);
        assertEquals(45, ed.angle(), EPS);
        assertTrue(ed.props().contains(Prop.ANGLE));
        assertEquals(45, ed.selectionFrame().angle, EPS);
        assertTrue(ed.undo());
        assertEquals(0, ed.drawing().shapes.get(0).rotation, EPS);
    }

    @Test
    void multiSelectionRotatesAroundCommonCenter() {
        Shape a = new Shape(Shape.Type.RECT, 0, 0, 10, 10), b = new Shape(Shape.Type.RECT, 30, 0, 40, 10);
        DrawingEditor ed = editor(a, b);
        ed.selectAllShapes();
        // общая рамка 0..40 x 0..10, центр (20, 5); тянем от правого нижнего угла по кругу на 180
        ed.press(43, 13, 0);
        ed.drag(20, 5 + Math.hypot(23, 8), 0);
        ed.drag(-3, -3, 0);
        ed.release(-3, -3, 0);
        assertEquals(35, a.centerX(), EPS);
        assertEquals(5, a.centerY(), EPS);
        assertEquals(5, b.centerX(), EPS);
        assertEquals(180, Math.abs(a.rotation), EPS);
    }

    @Test
    void resizeRotatedShapeAlongItsSides() {
        Shape r = new Shape(Shape.Type.RECT, 90, 95, 110, 105);
        r.rotation = 90;
        DrawingEditor ed = editor(r);
        ed.selectAllShapes();
        // ручка "восток" рамки объекта после поворота смотрит вниз: (100, 110)
        Handle east = ed.handles().get(H_E);
        assertEquals(100, east.x, EPS);
        assertEquals(110, east.y, EPS);
        drag(ed, 100, 110, 100, 120, 0);
        Rectangle2D.Double b = r.bounds();
        assertEquals(30, b.width, EPS, "longer along its own x");
        assertEquals(10, b.height, EPS);
        assertEquals(90, r.rotation, EPS);
        double[] west = r.toWorld(b.x, b.getCenterY());
        assertEquals(100, west[0], EPS, "opposite side stays");
        assertEquals(90, west[1], EPS);
    }

    @Test
    void angleFieldRotatesEachAroundItsCenter() {
        Shape r = new Shape(Shape.Type.RECT, 0, 0, 10, 10), l = new Shape(Shape.Type.LINE, 20, 20, 30, 20);
        DrawingEditor ed = editor(r, l);
        ed.selectAllShapes();
        ed.setAngle(90);
        assertEquals(90, r.rotation, EPS);
        assertEquals(5, r.centerX(), EPS);
        assertEquals(25, l.x0, EPS);
        assertEquals(15, l.y0, EPS);
        assertEquals(90, angleOf(l), EPS);
        assertTrue(ed.undo());
        assertEquals(0, ed.drawing().shapes.get(0).rotation, EPS);
    }

    @Test
    void resolutionChangesDoNotCompound() {
        Drawing d = new Drawing(64, 64);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) d.paintLayer().image().setRGB(x, y, 0xFF000000 | x * 4 << 16 | y * 4);
        int[] original = RasterOps.region(d.raster(), new java.awt.Rectangle(0, 0, 64, 64));
        DrawingEditor ed = new DrawingEditor(d);
        ed.setResolution(16, 16);
        ed.setResolution(32, 32);
        ed.setResolution(64, 64);
        assertArrayEquals(original, RasterOps.region(ed.drawing().raster(), new java.awt.Rectangle(0, 0, 64, 64)), "high -> low -> high restores");
        assertEquals(64, ed.canvas().getWidth());

        // после правки растра источник — уже новый растр
        ed.setResolution(16, 16);
        ed.setTool(Tool.PENCIL);
        ed.press(1, 1, 0);
        ed.release(1, 1, 0);
        ed.setResolution(64, 64);
        assertEquals(ed.drawing().raster().getRGB(0, 0), ed.drawing().raster().getRGB(3, 3), "edited low raster is the source now");
    }

    /** "Очистить": пустой документ нового размера одним шагом, Ctrl+Z возвращает растр, фигуры и размер. */
    @Test
    void clearStartsOverAndUndoes() {
        Drawing d = new Drawing(40, 20);
        d.paintLayer().image().setRGB(3, 4, 0xFFFF0000);
        d.shapes.add(new Shape(Shape.Type.RECT, 2, 2, 10, 8));
        DrawingEditor ed = new DrawingEditor(d);
        ed.selectAllShapes();
        ed.clear(32, 32);
        assertEquals(32, ed.drawing().width());
        assertEquals(32, ed.drawing().height());
        assertTrue(ed.drawing().isEmpty());
        assertTrue(ed.selectionFrame() == null);
        assertEquals(32, ed.canvas().getWidth());
        assertTrue(ed.isChanged());
        assertTrue(ed.undo());
        assertEquals(40, ed.drawing().width());
        assertEquals(0xFFFF0000, ed.drawing().raster().getRGB(3, 4));
        assertEquals(1, ed.drawing().shapes.size());
        assertFalse(ed.isChanged());
        assertTrue(ed.redo());
        assertTrue(ed.drawing().isEmpty());
    }
}
