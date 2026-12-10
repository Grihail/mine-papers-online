package com.grihail.minepapers.drawing;

import static com.grihail.minepapers.drawing.DrawingEditor.CTRL;
import static com.grihail.minepapers.drawing.DrawingEditor.DOUBLE;
import static com.grihail.minepapers.drawing.DrawingEditor.SHIFT;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.grihail.minepapers.drawing.DrawingEditor.Key;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;

/** Текст с кусками разного стиля: JSON (новый и старый), раскладка, выделение букв, стиль кусков из панели, буфер обмена. */
class RichTextTest {

    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    private static Shape text(String s) {
        Shape t = new Shape(Shape.Type.TEXT, 10, 10, 0, 0);
        t.text = s;
        t.fontSize = 20;
        t.fitText();
        return t;
    }

    @Test
    void runsRoundTripThroughJson() {
        Shape t = text("Hello world");
        t.applyStyle(0, 5, sp -> {
            sp.color = RED;
            sp.bold = true;
        });
        t.applyStyle(6, 11, sp -> sp.size = 40f);
        assertEquals(3, t.spans().size());
        JsonObject o = t.toJson();
        assertEquals(3, o.getAsJsonArray("runs").size());
        assertEquals("Hello world", o.get("text").getAsString(), "plain text is kept for old readers");
        Shape back = Shape.fromJson(o);
        assertTrue(t.sameAs(back));
        assertEquals(RED, back.styleOf(1).color);
        assertTrue(back.styleOf(4).bold);
        assertFalse(back.styleOf(5).bold);
        assertEquals(40f, back.styleOf(7).size);
        assertEquals(20f, back.styleOf(5).size);
    }

    @Test
    void readsOldSingleStyleText() {
        JsonObject o = new JsonParser().parse("{\"type\":\"text\",\"x0\":1,\"y0\":2,\"stroke\":" + BLUE
            + ",\"text\":\"Hi\\nyou\",\"font\":\"Serif\",\"size\":12,\"bold\":true}").getAsJsonObject();
        Shape t = Shape.fromJson(o);
        assertEquals("Hi\nyou", t.text);
        assertEquals(1, t.spans().size());
        assertTrue(t.styleOf(4).bold);
        assertEquals(BLUE, t.styleOf(0).color);
        assertEquals("Serif", t.styleOf(3).font);
    }

    @Test
    void mixedRunsMeasureAndDraw() {
        Shape plain = text("abc abc"), mixed = text("abc abc");
        mixed.applyStyle(4, 7, sp -> sp.size = 60f);
        assertTrue(mixed.bounds().width > plain.bounds().width * 1.5);
        assertTrue(mixed.bounds().height > plain.bounds().height * 2);
        // курсор и подсветка — из той же раскладки
        double[] c4 = mixed.caretPosition(4), c7 = mixed.caretPosition(7);
        assertEquals(mixed.x1, c7[0], 0.5);
        assertTrue(c7[0] - c4[0] > (c4[0] - mixed.x0) * 2);
        assertEquals(1, mixed.selectionRects(2, 6).size());
        assertEquals(4, mixed.caretAt(c4[0] + 0.3, c4[1] + 5));
        // повёрнутый текст рисуется без ошибок
        mixed.rotation = 30;
        Drawing d = new Drawing(200, 120);
        d.shapes.add(mixed);
        assertNotNull(d.render());
    }

    @Test
    void editingSelectsAndReplacesLetters() {
        DrawingEditor ed = new DrawingEditor(new Drawing(300, 100));
        ed.setTool(Tool.TEXT);
        ed.press(10, 10, 0);
        ed.release(10, 10, 0);
        ed.insertText("hello world");
        Shape t = ed.editingText();
        for (int i = 0; i < 5; i++) ed.key(Key.LEFT, SHIFT);
        assertArrayEquals(new int[] { 6, 11 }, ed.textSelection());
        assertEquals(1, ed.textSelectionRects().size());
        ed.charTyped('t');
        assertEquals("hello t", t.text, "typing replaces the selection");
        ed.insertText("here");
        ed.key(Key.A, CTRL);
        assertArrayEquals(new int[] { 0, 11 }, ed.textSelection());
        ed.key(Key.HOME, 0);
        assertNull(ed.textSelection());
        ed.key(Key.END, SHIFT);
        assertArrayEquals(new int[] { 0, 11 }, ed.textSelection());
        ed.key(Key.RIGHT, 0);
        assertEquals(11, ed.caretIndex(), "right collapses to the end");

        // двойной щелчок — слово, перетаскивание — выделение
        double[] c2 = t.caretPosition(2);
        ed.press(c2[0], c2[1] + c2[2] / 2, DOUBLE);
        ed.release(c2[0], c2[1] + c2[2] / 2, 0);
        assertArrayEquals(new int[] { 0, 5 }, ed.textSelection());
        double[] c1 = t.caretPosition(1), c9 = t.caretPosition(9);
        ed.press(c1[0], c1[1] + 3, 0);
        ed.drag(c9[0], c9[1] + 3, 0);
        ed.release(c9[0], c9[1] + 3, 0);
        assertArrayEquals(new int[] { 1, 9 }, ed.textSelection());

        // буфер: вырезать и вставить обратно
        assertEquals("ello the", ed.cutText());
        assertEquals("hre", t.text);
        ed.pasteText("ello the");
        assertEquals("hello there", t.text);
        assertNull(ed.copyText(), "nothing selected");

        ed.endTextEdit();
        assertEquals(1, ed.drawing().shapes.size());
        ed.undo();
        assertEquals(0, ed.drawing().shapes.size(), "the whole typing is one step");
    }

    @Test
    void topBarStylesSelectedLettersOrTypedOnes() {
        DrawingEditor ed = new DrawingEditor(new Drawing(300, 100));
        ed.setTool(Tool.TEXT);
        ed.press(10, 10, 0);
        ed.release(10, 10, 0);
        ed.insertText("one two");
        Shape t = ed.editingText();
        ed.key(Key.HOME, 0);
        ed.key(Key.RIGHT, SHIFT);
        ed.key(Key.RIGHT, SHIFT);
        ed.key(Key.RIGHT, SHIFT);
        ed.setColor(RED);
        ed.setFontSize(40);
        assertEquals(RED, t.styleOf(0).color);
        assertEquals(40f, t.styleOf(2).size);
        assertNotEquals(RED, t.styleOf(4).color, "only the selected letters");
        assertEquals(RED, ed.color(), "the top bar shows the selection");

        // без выделения — стиль набираемых букв
        ed.key(Key.END, 0);
        ed.setBold(true);
        assertTrue(ed.bold());
        assertFalse(t.styleOf(6).bold, "existing letters keep their style");
        ed.charTyped('!');
        assertTrue(t.styleOf(7).bold);
        assertFalse(t.styleOf(6).bold);

        // копия с форматированием вставляется со стилем
        ed.key(Key.HOME, 0);
        ed.key(Key.RIGHT, SHIFT);
        ed.key(Key.RIGHT, SHIFT);
        assertEquals("on", ed.copyText());
        ed.key(Key.END, 0);
        ed.pasteText("on");
        assertEquals("one two!on", t.text);
        assertEquals(RED, t.styleOf(8).color);
        assertEquals(40f, t.styleOf(9).size);
        // другая строка из системного буфера — стилем у курсора
        ed.pasteText("x");
        assertEquals(RED, t.styleOf(10).color);

        // в "Перемещении" выделенный текст меняется целиком
        ed.endTextEdit();
        ed.setTool(Tool.MOVE);
        ed.selectAllShapes();
        ed.setColor(BLUE);
        ed.setFontSize(12);
        for (int i = 0; i < t.text.length(); i++) {
            assertEquals(BLUE, ed.drawing().shapes.get(0).styleOf(i).color);
            assertEquals(12f, ed.drawing().shapes.get(0).styleOf(i).size);
        }
        for (Shape.Span sp : ed.drawing().shapes.get(0).spans()) assertTrue(sp.color == null && sp.size == null, "overrides cleared");
    }

    @Test
    void missingFontOfARunIsReported() {
        DrawingEditor ed = new DrawingEditor(new Drawing(300, 100));
        ed.setTool(Tool.TEXT);
        ed.press(10, 10, 0);
        ed.release(10, 10, 0);
        ed.insertText("ab");
        ed.key(Key.LEFT, SHIFT);
        ed.setFont("No Such Font 12345");
        assertEquals("No Such Font 12345", ed.missingFont());
        ed.key(Key.HOME, 0);
        assertEquals("No Such Font 12345", ed.missingFont(), "still reported for the text");
        assertTrue(ed.editingText().fontMissing());
    }
}
