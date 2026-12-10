package com.grihail.minepapers.drawing;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Отмена и повтор: объекты, растр, смена размера, слияние шагов, пределы. */
class HistoryTest {

    @Test
    void shapesAndRasterUndoRedo() {
        Drawing d = new Drawing(10, 10);
        History h = new History();
        long start = h.state();

        List<Shape> before = d.copyShapes();
        d.shapes.add(new Shape(Shape.Type.LINE, 0, 0, 5, 5));
        assertTrue(h.push(new History.Entry().shapes(before, d.copyShapes())));

        Rectangle r = new Rectangle(0, 0, 4, 4);
        Drawing.LayerState px = d.captureLayers(r);
        RasterOps.pencil(d.paintLayer().image(), 1, 1, 2, 2, 2, 0xFF00FF00, null);
        h.push(new History.Entry().layers(px, d.captureLayers(r)));
        assertNotEquals(start, h.state());

        h.undo(d);
        assertTrue(RasterOps.isClear(d.raster()));
        assertEquals(1, d.shapes.size());
        h.undo(d);
        assertEquals(0, d.shapes.size());
        assertEquals(start, h.state(), "back to the start state");
        assertFalse(h.canUndo());

        h.redo(d);
        h.redo(d);
        assertEquals(1, d.shapes.size());
        assertEquals(0xFF00FF00, d.raster().getRGB(2, 2));
        assertFalse(h.canRedo());

        // история хранит копии: изменение объекта в документе не портит шаг
        d.shapes.get(0).x0 = 99;
        h.undo(d);
        h.undo(d);
        h.redo(d);
        assertEquals(0, d.shapes.get(0).x0);
        h.redo(d);
        d.shapes.get(0).x0 = 50;
        h.undo(d);
        h.undo(d);
        h.redo(d);
        assertEquals(0, d.shapes.get(0).x0, "the stored step is not changed through the document");
    }

    @Test
    void emptyStepIsSkipped() {
        Drawing d = new Drawing(4, 4);
        History h = new History();
        assertFalse(h.push(new History.Entry().shapes(d.copyShapes(), d.copyShapes())));
        assertFalse(h.canUndo());
    }

    @Test
    void newStepDropsRedo() {
        Drawing d = new Drawing(4, 4);
        History h = new History();
        List<Shape> b = d.copyShapes();
        d.shapes.add(new Shape(Shape.Type.RECT, 0, 0, 1, 1));
        h.push(new History.Entry().shapes(b, d.copyShapes()));
        h.undo(d);
        b = d.copyShapes();
        d.shapes.add(new Shape(Shape.Type.ELLIPSE, 0, 0, 1, 1));
        h.push(new History.Entry().shapes(b, d.copyShapes()));
        assertFalse(h.canRedo());
        assertEquals(1, h.size());
    }

    @Test
    void wholeRasterResize() {
        Drawing d = new Drawing(4, 4);
        d.paintLayer().image().setRGB(3, 3, 0xFF0000FF);
        History h = new History();
        Drawing.LayerState before = d.captureWhole();
        d.resize(8, 8);
        h.push(new History.Entry().layers(before, d.captureWhole()));
        h.undo(d);
        assertEquals(4, d.width());
        assertEquals(0xFF0000FF, d.raster().getRGB(3, 3));
        h.redo(d);
        assertEquals(8, d.width());
        assertEquals(0xFF0000FF, d.raster().getRGB(7, 7));
    }

    @Test
    void mergeSameKeyAndSelection() {
        Drawing d = new Drawing(4, 4);
        Shape s = new Shape(Shape.Type.RECT, 0, 0, 2, 2);
        d.shapes.add(s);
        History h = new History();
        int[] sel = { 0 };
        for (int c = 1; c <= 5; c++) {
            List<Shape> b = d.copyShapes();
            s.stroke = c;
            h.push(new History.Entry().shapes(b, d.copyShapes()).selection(sel, sel).merge("prop:color"));
        }
        assertEquals(1, h.size(), "slider drag is one step");
        h.seal();
        List<Shape> b = d.copyShapes();
        s.stroke = 9;
        h.push(new History.Entry().shapes(b, d.copyShapes()).selection(sel, sel).merge("prop:color"));
        assertEquals(2, h.size(), "sealed");
        h.undo(d);
        h.undo(d);
        assertEquals(0xFF000000, d.shapes.get(0).stroke);
    }

    @Test
    void limits() {
        Drawing d = new Drawing(4, 4);
        History h = new History();
        for (int i = 0; i < History.MAX_STEPS + 20; i++) {
            List<Shape> b = d.copyShapes();
            d.shapes.add(new Shape(Shape.Type.LINE, i, 0, i, 1));
            h.push(new History.Entry().shapes(b, d.copyShapes()));
        }
        assertEquals(History.MAX_STEPS, h.size());
        int undone = 0;
        while (h.undo(d) != null) undone++;
        assertEquals(History.MAX_STEPS, undone);
        assertEquals(20, d.shapes.size(), "oldest steps were dropped");

        // память: шаг "до и после" 1024 x 1024 — 8 МБ, в 64 МБ помещается семь (с накладными расходами)
        Drawing big = new Drawing(1024, 1024);
        History hb = new History();
        Rectangle all = new Rectangle(0, 0, 1024, 1024);
        BufferedImage layer = big.paintLayer().image();
        for (int i = 0; i < 10; i++) {
            Drawing.LayerState before = big.captureLayers(all);
            java.util.Arrays.fill(RasterOps.pixels(layer), 0xFF000000 | i + 1);
            hb.push(new History.Entry().layers(before, big.captureLayers(all)));
        }
        assertEquals(7, hb.size());
    }
}
