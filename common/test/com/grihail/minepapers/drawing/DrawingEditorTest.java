package com.grihail.minepapers.drawing;

import static com.grihail.minepapers.drawing.DrawingEditor.*;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Редактор без GUI: инструменты, выделение и перемещение объектов, ручки, растровое выделение, текст, отмена. */
class DrawingEditorTest {

    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    private static DrawingEditor editor() {
        DrawingEditor ed = new DrawingEditor(new Drawing(100, 100));
        ed.setPickTolerance(2);
        return ed;
    }

    private static void click(DrawingEditor ed, double x, double y, int mods) {
        ed.press(x, y, mods);
        ed.release(x, y, mods);
    }

    private static void dragLine(DrawingEditor ed, double x0, double y0, double x1, double y1, int mods) {
        ed.press(x0, y0, mods);
        ed.drag((x0 + x1) / 2, (y0 + y1) / 2, mods);
        ed.drag(x1, y1, mods);
        ed.release(x1, y1, mods);
    }

    private static Shape rect(DrawingEditor ed, double x0, double y0, double x1, double y1) {
        ed.setTool(Tool.RECT);
        dragLine(ed, x0, y0, x1, y1, 0);
        List<Shape> s = ed.drawing().shapes;
        return s.get(s.size() - 1);
    }

    @Test
    void hotkeysSwitchTools() {
        DrawingEditor ed = editor();
        for (DrawingEditor.Group g : DrawingEditor.Group.values()) {
            assertTrue(ed.key(g.hotkey, 0));
            assertEquals(g.tools.get(0), ed.tool(), "the hotkey picks the group's first tool at start");
            for (Tool t : g.tools) assertEquals(g, t.group());
        }
        // каждый инструмент — ровно в одной группе
        for (Tool t : Tool.values()) assertNotNull(t.group());
        assertNull(DrawingEditor.Group.forKey(Key.A), "Arrow has no own hotkey any more");
        assertNull(DrawingEditor.Group.forKey(Key.Q));
        assertFalse(ed.key(Key.Q, 0));
        assertFalse(ed.key(Key.ESCAPE, 0), "nothing to cancel: GUI saves and closes");
    }

    @Test
    void createShapesAndUndo() {
        DrawingEditor ed = editor();
        assertFalse(ed.isChanged());
        ed.setColor(RED);
        ed.setFill(BLUE);
        Shape r = rect(ed, 10, 10, 30, 20);
        assertEquals(Shape.Type.RECT, r.type);
        assertEquals(RED, r.stroke);
        assertEquals(BLUE, r.fill);
        assertEquals(new Rectangle2D.Double(10, 10, 20, 10), r.bounds());
        assertEquals(1, ed.selection().size(), "new shape is selected");
        assertTrue(ed.isChanged());

        ed.setTool(Tool.LINE);
        click(ed, 50, 50, 0);
        assertEquals(1, ed.drawing().shapes.size(), "click without drag makes nothing");

        dragLine(ed, 40, 40, 70, 45, SHIFT);
        Shape l = ed.drawing().shapes.get(1);
        assertEquals(l.y0, l.y1, 1e-4, "shift snaps to 45 degrees");
        assertEquals(0, l.fill);

        assertTrue(ed.key(Key.Z, CTRL));
        assertEquals(1, ed.drawing().shapes.size());
        assertTrue(ed.key(Key.Z, CTRL));
        assertEquals(0, ed.drawing().shapes.size());
        assertFalse(ed.isChanged(), "undone to the loaded state");
        assertTrue(ed.key(Key.Y, CTRL));
        assertTrue(ed.key(Key.Z, CTRL | SHIFT));
        assertEquals(2, ed.drawing().shapes.size());
        assertFalse(ed.canRedo());
    }

    @Test
    void figmaSelection() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 20, 20);
        Shape b = rect(ed, 50, 50, 60, 60);
        ed.setTool(Tool.MOVE);
        assertEquals(Collections.singletonList(b), ed.selection(), "a new shape stays selected for Move");

        click(ed, 10, 15, 0);
        assertEquals(Collections.singletonList(a), ed.selection());
        click(ed, 50, 55, SHIFT);
        assertEquals(2, ed.selection().size(), "shift adds");
        click(ed, 50, 55, SHIFT);
        assertEquals(1, ed.selection().size(), "shift toggles off");
        click(ed, 90, 90, 0);
        assertTrue(ed.selection().isEmpty(), "click on empty clears");

        // рамка выделения по пересечению
        ed.press(5, 5, 0);
        ed.drag(15, 15, 0);
        assertNotNull(ed.marquee());
        assertEquals(1, ed.selection().size());
        ed.drag(55, 55, 0);
        assertEquals(2, ed.selection().size());
        ed.release(55, 55, 0);
        assertNull(ed.marquee());

        assertEquals(new Rectangle2D.Double(10, 10, 50, 50), ed.selectionBounds());
        assertEquals(8, ed.handles().size());
        assertTrue(ed.key(Key.DELETE, 0));
        assertEquals(0, ed.drawing().shapes.size());
        ed.undo();
        assertEquals(2, ed.drawing().shapes.size());
        assertEquals(2, ed.selection().size(), "undo restores the selection");
        assertTrue(ed.key(Key.ESCAPE, 0));
        assertTrue(ed.selection().isEmpty());
    }

    @Test
    void moveAndNudge() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 20, 20);
        ed.setTool(Tool.MOVE);
        // нажатия на рамку мимо ручек (ручка важнее объекта)
        dragLine(ed, 10, 12.5, 25, 17.5, 0);
        assertEquals(25, a.x0, 1e-6);
        assertEquals(15, a.y0, 1e-6);
        dragLine(ed, 25, 17.5, 35, 19.5, SHIFT);
        assertEquals(35, a.x0, 1e-6);
        assertEquals(15, a.y0, 1e-6, "shift keeps one axis");

        ed.key(Key.RIGHT, 0);
        ed.key(Key.RIGHT, 0);
        ed.key(Key.DOWN, SHIFT);
        assertEquals(37, a.x0, 1e-6);
        assertEquals(25, a.y0, 1e-6);
        ed.undo();
        assertEquals(35, ed.drawing().shapes.get(0).x0, 1e-6, "nudges are one step");
        assertEquals(15, ed.drawing().shapes.get(0).y0, 1e-6);
        ed.undo();
        assertEquals(25, ed.drawing().shapes.get(0).x0, 1e-6);
    }

    @Test
    void resizeHandles() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 20, 20);
        ed.setTool(Tool.MOVE);
        click(ed, 10, 15, 0);
        ed.move(20, 20, 0);
        assertEquals(Cursor.RESIZE_NWSE, ed.cursor());
        ed.move(15, 10, 0);
        assertEquals(Cursor.RESIZE_NS, ed.cursor());
        ed.move(15, 15, 0);
        assertEquals(Cursor.MOVE, ed.cursor(), "inside the selection bounds drags it");
        ed.move(80, 80, 0);
        assertEquals(Cursor.DEFAULT, ed.cursor());

        dragLine(ed, 20, 20, 40, 30, 0); // SE
        assertRect(10, 10, 30, 20, a.bounds());
        dragLine(ed, 40, 20, 50, 25, 0); // E: only width
        assertRect(10, 10, 40, 20, a.bounds());
        dragLine(ed, 10, 10, 0, 30, SHIFT); // NW, keeps proportions
        Rectangle2D.Double b = a.bounds();
        assertEquals(50, b.getMaxX(), 1e-4);
        assertEquals(30, b.getMaxY(), 1e-4);
        assertEquals(2, b.width / b.height, 1e-4);

        // отражение через противоположную сторону нормализует
        dragLine(ed, b.getMaxX(), b.getCenterY(), b.x - 10, b.getCenterY(), 0);
        assertTrue(a.x0 <= a.x1);
    }

    private static void assertRect(double x, double y, double w, double h, Rectangle2D r) {
        assertEquals(x, r.getX(), 1e-3);
        assertEquals(y, r.getY(), 1e-3);
        assertEquals(w, r.getWidth(), 1e-3);
        assertEquals(h, r.getHeight(), 1e-3);
    }

    @Test
    void lineEndpoints() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.ARROW);
        dragLine(ed, 10, 10, 30, 10, 0);
        Shape l = ed.drawing().shapes.get(0);
        ed.setTool(Tool.MOVE);
        click(ed, 20, 10, 0);
        List<Handle> hs = ed.handles();
        assertEquals(2, hs.size());
        assertEquals(H_START, hs.get(0).id);
        assertEquals(Cursor.ENDPOINT, hs.get(1).cursor);
        dragLine(ed, 30, 10, 30, 40, 0);
        assertEquals(30, l.x1, 1e-6);
        assertEquals(40, l.y1, 1e-6);
        assertEquals(10, l.x0, 1e-6);
    }

    @Test
    void propertiesApplyToSelection() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 20, 20);
        ed.setTool(Tool.MOVE);
        click(ed, 10, 15, 0);
        assertTrue(ed.props().contains(Prop.FILL));
        assertFalse(ed.props().contains(Prop.FONT));
        for (int c = 0; c < 10; c++) ed.setColor(0xFF000000 | c);
        assertEquals(0xFF000009, a.stroke);
        assertEquals(0xFF000009, ed.color());
        ed.setSize(7);
        assertEquals(7, a.width, 1e-6);
        assertEquals(7, ed.size(), 1e-6);
        ed.undo();
        assertEquals(2, ed.drawing().shapes.get(0).width, 1e-6);
        ed.undo();
        assertEquals(0xFF000000, ed.drawing().shapes.get(0).stroke, "color slider is one step");
    }

    @Test
    void copyPasteDuplicateOrder() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 20, 20);
        Shape b = rect(ed, 30, 30, 40, 40);
        ed.setTool(Tool.MOVE);
        click(ed, 10, 15, 0);
        assertTrue(ed.key(Key.C, CTRL));
        assertTrue(ed.key(Key.V, CTRL));
        List<Shape> s = ed.drawing().shapes;
        assertEquals(3, s.size());
        assertEquals(20, s.get(2).x0, 1e-6, "pasted with an offset");
        assertSame(s.get(2), ed.selection().get(0));
        assertTrue(ed.key(Key.D, CTRL));
        assertEquals(4, s.size());
        assertEquals(30, s.get(3).x0, 1e-6);

        click(ed, 10, 15, 0);
        assertSame(a, ed.selection().get(0));
        assertTrue(ed.key(Key.RBRACKET, CTRL));
        assertSame(b, s.get(0));
        assertSame(a, s.get(1));
        assertTrue(ed.key(Key.RBRACKET, CTRL | SHIFT));
        assertSame(a, s.get(3));
        assertTrue(ed.key(Key.LBRACKET, CTRL | SHIFT));
        assertSame(a, s.get(0));
    }

    @Test
    void pencilStrokeAndClip() {
        DrawingEditor ed = editor();
        ed.takeDirty();
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        ed.press(10, 10, 0);
        ed.drag(14.7, 10.2, 0);
        assertEquals(RED, ed.canvas().getRGB(12, 10), "live stroke shown on canvas");
        assertEquals(0, ed.drawing().raster().getRGB(12, 10), "raster changes on release");
        ed.release(14.7, 10.2, 0);
        for (int x = 10; x <= 14; x++) assertEquals(RED, ed.drawing().raster().getRGB(x, 10));
        assertEquals(new Rectangle(10, 10, 5, 1), ed.takeDirty());
        assertNull(ed.takeDirty());

        ed.setTool(Tool.MARQUEE);
        dragLine(ed, 20, 20, 30, 30, 0);
        assertEquals(new Rectangle(20, 20, 10, 10), ed.rasterSelection().bounds());
        ed.setTool(Tool.PENCIL);
        dragLine(ed, 0, 25, 99, 25, 0);
        assertEquals(0, ed.drawing().raster().getRGB(19, 25));
        assertEquals(RED, ed.drawing().raster().getRGB(20, 25));
        assertEquals(RED, ed.drawing().raster().getRGB(29, 25));
        assertEquals(0, ed.drawing().raster().getRGB(30, 25));

        ed.undo();
        assertEquals(0, ed.drawing().raster().getRGB(20, 25));
        assertEquals(0, ed.canvas().getRGB(20, 25), "canvas follows undo");
        assertEquals(RED, ed.drawing().raster().getRGB(10, 10));
    }

    @Test
    void eraserDeletesTouchedShapes() {
        DrawingEditor ed = editor();
        rect(ed, 10, 10, 20, 20);
        rect(ed, 60, 60, 70, 70);
        ed.setTool(Tool.BRUSH);
        dragLine(ed, 0, 5, 99, 5, 0);
        ed.setTool(Tool.ERASER);
        dragLine(ed, 15, 0, 15, 12, 0);
        assertEquals(1, ed.drawing().shapes.size(), "touched rect deleted");
        assertEquals(0, ed.drawing().raster().getRGB(15, 5));
        assertNotEquals(0, ed.drawing().raster().getRGB(50, 5));
        ed.undo();
        assertEquals(2, ed.drawing().shapes.size(), "one step restores pixels and shapes");
        assertNotEquals(0, ed.drawing().raster().getRGB(15, 5));
    }

    @Test
    void fillToolFillsShapeOrRaster() {
        DrawingEditor ed = editor();
        Shape a = rect(ed, 10, 10, 30, 30);
        ed.setTool(Tool.FILL);
        ed.setColor(BLUE);
        click(ed, 20, 20, 0);
        assertEquals(BLUE, a.fill);
        assertTrue(RasterOps.isClear(ed.drawing().raster()));
        click(ed, 50, 50, 0);
        assertEquals(BLUE, ed.drawing().raster().getRGB(0, 0));
        assertEquals(BLUE, ed.drawing().raster().getRGB(99, 99));
    }

    @Test
    void eyedropper() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        click(ed, 5, 5, 0);
        ed.setColor(BLUE);
        ed.setTool(Tool.EYEDROPPER);
        click(ed, 5.5, 5.5, 0);
        assertEquals(RED, ed.color());
        click(ed, 50, 50, 0);
        assertEquals(RED, ed.color(), "transparent pixel does not pick");
        ed.setBackgroundSampler((x, y) -> 0xFF00FF00);
        click(ed, 50, 50, SHIFT);
        assertEquals(0xFF00FF00, ed.fill(), "shift picks the fill from the picture background");
    }

    @Test
    void marqueeMoveFloating() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        dragLine(ed, 10, 10, 12, 10, 0);
        ed.setTool(Tool.MARQUEE);
        dragLine(ed, 10, 10, 13, 11, 0);
        assertEquals(new Rectangle(10, 10, 3, 1), ed.rasterSelection().bounds());
        ed.move(11, 10.5, 0);
        assertEquals(Cursor.MOVE, ed.cursor());

        dragLine(ed, 11, 10.5, 31, 20.5, 0);
        assertNotNull(ed.floating());
        assertEquals(30, ed.floatingX());
        assertEquals(20, ed.floatingY());
        assertEquals(0, ed.drawing().raster().getRGB(10, 10), "lifted");
        assertTrue(ed.key(Key.ENTER, 0));
        assertNull(ed.floating());
        assertEquals(RED, ed.drawing().raster().getRGB(30, 20));
        assertEquals(RED, ed.drawing().raster().getRGB(32, 20));
        assertEquals(new Rectangle(30, 20, 3, 1), ed.rasterSelection().bounds());

        ed.undo();
        assertEquals(RED, ed.drawing().raster().getRGB(10, 10), "move is one step");
        assertEquals(0, ed.drawing().raster().getRGB(30, 20));

        // плавающие пиксели отменяются без шага истории
        ed.redo();
        ed.setTool(Tool.MARQUEE);
        dragLine(ed, 31, 20.5, 51, 20.5, 0);
        assertNotNull(ed.floating());
        ed.undo();
        assertNull(ed.floating());
        assertEquals(RED, ed.drawing().raster().getRGB(30, 20));
    }

    @Test
    void marqueeClearCopyCutPaste() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        dragLine(ed, 0, 0, 9, 0, 0);
        ed.setTool(Tool.MARQUEE);
        assertTrue(ed.key(Key.A, CTRL));
        assertEquals(new Rectangle(0, 0, 100, 100), ed.rasterSelection().bounds());
        assertTrue(ed.key(Key.D, CTRL));
        assertNull(ed.rasterSelection());

        dragLine(ed, 0, 0, 5, 1, 0);
        assertTrue(ed.key(Key.C, CTRL));
        assertTrue(ed.key(Key.V, CTRL));
        assertNotNull(ed.floating(), "paste floats at the copied place");
        assertEquals(0, ed.floatingX());
        ed.key(Key.RIGHT, SHIFT);
        assertEquals(10, ed.floatingX());
        click(ed, 90, 90, 0);
        assertNull(ed.floating(), "click outside commits");
        assertNull(ed.rasterSelection());
        assertEquals(RED, ed.drawing().raster().getRGB(14, 0));

        dragLine(ed, 0, 0, 3, 1, 0);
        assertTrue(ed.key(Key.X, CTRL));
        assertEquals(0, ed.drawing().raster().getRGB(0, 0));
        assertEquals(RED, ed.drawing().raster().getRGB(3, 0));
        dragLine(ed, 5, 0, 7, 1, 0);
        assertTrue(ed.key(Key.DELETE, 0));
        assertEquals(0, ed.drawing().raster().getRGB(5, 0));
        ed.undo();
        assertEquals(RED, ed.drawing().raster().getRGB(5, 0));
        assertTrue(ed.key(Key.ESCAPE, 0), "esc drops the raster selection");
        assertNull(ed.rasterSelection());
    }

    @Test
    void textEditing() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.TEXT);
        ed.setFontSize(16);
        click(ed, 10, 10, 0);
        Shape t = ed.editingText();
        assertNotNull(t);
        assertTrue(ed.props().contains(Prop.FONT));
        for (char c : "abc".toCharArray()) {
            assertFalse(ed.key(Key.valueOf(String.valueOf(c).toUpperCase()), 0), "letters go to charTyped while typing");
            assertTrue(ed.charTyped(c));
        }
        assertEquals("abc", t.text);
        assertEquals(3, ed.caretIndex());
        ed.key(Key.LEFT, 0);
        ed.key(Key.BACKSPACE, 0);
        assertEquals("ac", t.text);
        ed.key(Key.HOME, 0);
        ed.key(Key.DELETE, 0);
        assertEquals("c", t.text);
        ed.key(Key.END, 0);
        ed.key(Key.ENTER, 0);
        ed.charTyped('d');
        assertEquals("c\nd", t.text);
        ed.key(Key.UP, 0);
        assertEquals(1, ed.caretIndex());
        double[] caret = ed.caret();
        assertEquals(10, caret[1], 1e-6);
        ed.key(Key.RIGHT, 0);
        assertEquals(2, ed.caretIndex());
        assertTrue(ed.caret()[1] > 10, "caret on the second line");
        assertFalse(ed.charTyped('\u0007'));

        ed.key(Key.A, CTRL);
        ed.setBold(true);
        assertTrue(t.styleOf(0).bold && t.styleOf(2).bold, "top bar applies to the selected letters");
        assertTrue(ed.key(Key.ESCAPE, 0));
        assertNull(ed.editingText());
        assertEquals(1, ed.drawing().shapes.size());
        assertTrue(t.x1 > t.x0, "bounds measured");

        ed.undo();
        assertEquals(0, ed.drawing().shapes.size(), "typing is one step");
        ed.redo();
        t = ed.drawing().shapes.get(0);
        assertEquals("c\nd", t.text);

        // пустой текст исчезает
        click(ed, 50, 50, 0);
        assertNotNull(ed.editingText());
        click(ed, 80, 80, 0);
        assertNull(ed.editingText());
        assertEquals(1, ed.drawing().shapes.size());

        // двойной щелчок в "Перемещении" — редактирование
        ed.setTool(Tool.MOVE);
        double[] c1 = t.caretPosition(1);
        click(ed, c1[0], c1[1] + c1[2] / 2, 0);
        click(ed, c1[0], c1[1] + c1[2] / 2, DOUBLE);
        assertSame(t, ed.editingText());
        assertEquals(1, ed.caretIndex());
        ed.key(Key.ESCAPE, 0);
        assertTrue(ed.key(Key.ENTER, 0), "enter edits the selected text");
        assertSame(t, ed.editingText());
        assertEquals(t.text.length(), ed.caretIndex());
    }

    @Test
    void missingFontNote() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.TEXT);
        assertNull(ed.missingFont());
        ed.setFont("Surely Missing Font 98765");
        assertEquals("Surely Missing Font 98765", ed.missingFont());
        ed.setTool(Tool.BRUSH);
        assertNull(ed.missingFont(), "no font field for the brush");
    }

    @Test
    void resolutionChange() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        click(ed, 99, 99, 0);
        Shape a = rect(ed, 10, 10, 20, 20);
        ed.takeDirty();
        ed.setResolution(200, 200);
        assertEquals(200, ed.drawing().width());
        assertEquals(200, ed.canvas().getWidth());
        assertEquals(new Rectangle(0, 0, 200, 200), ed.takeDirty());
        assertEquals(RED, ed.drawing().raster().getRGB(199, 199));
        assertEquals(40, ed.drawing().shapes.get(0).x1, 1e-4);
        ed.undo();
        assertEquals(100, ed.drawing().width());
        assertEquals(100, ed.canvas().getWidth());
        assertEquals(20, ed.drawing().shapes.get(0).x1, 1e-4);
        assertNotNull(a);
    }

    @Test
    void finishCommitsPendingWork() {
        DrawingEditor ed = editor();
        ed.setTool(Tool.TEXT);
        click(ed, 10, 10, 0);
        ed.charTyped('x');
        assertTrue(ed.isChanged());
        Drawing d = ed.finish();
        assertNull(ed.editingText());
        assertEquals("x", d.shapes.get(0).text);
        assertFalse(d.isEmpty());
    }
}
