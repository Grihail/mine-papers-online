package com.grihail.minepapers.drawing;

import static com.grihail.minepapers.drawing.DrawingEditor.CTRL;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.grihail.minepapers.drawing.DrawingEditor.Key;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;

/** Стопка: растровые слои и объекты в порядке создания, ластик по всем слоям, слияние, порядок Ctrl+[ ], файл MPD2 и чтение MPD1. */
class LayersTest {

    private static final int RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF;

    private static void stroke(DrawingEditor ed, double x0, double y0, double x1, double y1) {
        ed.press(x0, y0, 0);
        ed.drag(x1, y1, 0);
        ed.release(x1, y1, 0);
    }

    /** Красная линия (y = 5), над ней синий прямоугольник 0..20, над ним зелёная линия (y = 10). */
    private static DrawingEditor layered() {
        DrawingEditor ed = new DrawingEditor(new Drawing(40, 40));
        ed.setTool(Tool.PENCIL);
        ed.setColor(RED);
        stroke(ed, 2, 5, 30, 5);
        ed.setTool(Tool.RECT);
        ed.setFill(BLUE);
        stroke(ed, 0, 0, 20, 20);
        ed.setTool(Tool.PENCIL);
        ed.setColor(GREEN);
        stroke(ed, 2, 10, 30, 10);
        return ed;
    }

    @Test
    void paintingAfterAShapeStartsALayerAboveIt() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        assertEquals(2, d.layers().size());
        assertEquals(0, d.layers().get(0).below());
        assertEquals(1, d.layers().get(1).below());
        BufferedImage img = d.render();
        assertEquals(BLUE, img.getRGB(10, 5), "the first line is under the rectangle");
        assertEquals(GREEN, img.getRGB(10, 10), "the line drawn later is above it");
        assertEquals(img.getRGB(10, 10), ed.canvas().getRGB(10, 10), "editor preview is the same stack");
        assertEquals(BLUE, ed.canvas().getRGB(10, 5));

        // ещё мазок — в тот же верхний слой
        stroke(ed, 2, 12, 30, 12);
        assertEquals(2, d.layers().size());
        ed.undo();
        ed.undo();
        assertEquals(1, d.layers().size(), "undo removes the layer started by the stroke");
        assertEquals(BLUE, d.render().getRGB(10, 10));
        ed.redo();
        assertEquals(2, d.layers().size());
        assertEquals(GREEN, ed.canvas().getRGB(10, 10));
    }

    @Test
    void eraserWorksOnAllLayers() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        ed.setTool(Tool.ERASER);
        ed.setSize(6);
        stroke(ed, 25.5, 0, 25.5, 15);
        assertEquals(0, d.layers().get(0).image().getRGB(25, 5));
        assertEquals(0, d.layers().get(1).image().getRGB(25, 10));
        assertEquals(RED, d.layers().get(0).image().getRGB(8, 5), "elsewhere untouched");
        assertEquals(1, d.shapes.size(), "the rectangle was not touched");
        ed.undo();
        assertEquals(RED, d.layers().get(0).image().getRGB(25, 5));
        assertEquals(GREEN, d.layers().get(1).image().getRGB(25, 10));
    }

    @Test
    void deletingTheShapeBetweenLayersMergesThem() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        ed.setTool(Tool.MOVE);
        ed.selectAllShapes();
        assertTrue(ed.key(Key.DELETE, 0));
        assertEquals(1, d.layers().size(), "nothing separates the layers any more");
        assertEquals(RED, d.render().getRGB(10, 5));
        assertEquals(GREEN, d.render().getRGB(10, 10));
        ed.undo();
        assertEquals(2, d.layers().size());
        assertEquals(1, d.shapes.size());
        assertEquals(BLUE, d.render().getRGB(10, 5));
        assertEquals(GREEN, d.render().getRGB(10, 10));
        ed.redo();
        assertEquals(1, d.layers().size());
    }

    @Test
    void orderMovesShapesAcrossLayers() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        ed.setTool(Tool.MOVE);
        ed.selectAllShapes();
        assertTrue(ed.key(Key.RBRACKET, CTRL));
        // прямоугольник поднялся над зелёным слоем: слои рядом и слились
        assertEquals(1, d.layers().size());
        assertEquals(0, d.layers().get(0).below());
        assertEquals(BLUE, d.render().getRGB(10, 10));
        // одна ступень вниз — под весь слитый слой
        assertTrue(ed.key(Key.LBRACKET, CTRL));
        assertEquals(1, d.layers().get(0).below());
        assertEquals(GREEN, d.render().getRGB(10, 10));
        assertEquals(RED, d.render().getRGB(10, 5), "under the merged layer");
        ed.undo();
        ed.undo();
        assertEquals(2, d.layers().size());
        assertEquals(BLUE, d.render().getRGB(10, 5));
        assertEquals(GREEN, d.render().getRGB(10, 10));
    }

    @Test
    void marqueeLiftsAllLayersAndDropsIntoTheTop() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        ed.setTool(Tool.MARQUEE);
        stroke(ed, 22, 3, 32, 13);
        ed.press(25, 8, 0);
        ed.drag(25, 28, 0);
        ed.release(25, 28, 0);
        ed.commitFloating();
        assertEquals(0, d.render().getRGB(25, 5), "lifted from the lower layer");
        assertEquals(0, d.render().getRGB(25, 10), "lifted from the upper layer");
        assertEquals(RED, d.render().getRGB(25, 25));
        assertEquals(GREEN, d.render().getRGB(25, 30));
        assertEquals(RED, d.layers().get(d.layers().size() - 1).image().getRGB(25, 25), "dropped into the top layer");
        ed.undo();
        assertEquals(RED, d.layers().get(0).image().getRGB(25, 5));
        assertEquals(GREEN, d.layers().get(1).image().getRGB(25, 10));
        assertEquals(0, d.render().getRGB(25, 25));
    }

    @Test
    void fillSeesTheStackAndPaintsTheTopLayer() {
        DrawingEditor ed = layered();
        Drawing d = ed.drawing();
        ed.setTool(Tool.FILL);
        ed.setColor(GREEN);
        ed.press(35, 35, 0);
        ed.release(35, 35, 0);
        assertEquals(GREEN, d.render().getRGB(35, 35));
        assertEquals(BLUE, d.render().getRGB(10, 15), "the rectangle bounds the fill");
        assertEquals(2, d.layers().size(), "painted into the top layer");
    }

    @Test
    void fileKeepsTheStack() throws IOException {
        DrawingEditor ed = layered();
        Drawing d = ed.finish();
        byte[] bytes = d.toBytes();
        assertEquals('2', bytes[3]);
        Drawing back = Drawing.fromBytes(bytes);
        assertEquals(2, back.layers().size());
        assertEquals(0, back.layers().get(0).below());
        assertEquals(1, back.layers().get(1).below());
        BufferedImage a = d.render(), b = back.render();
        for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++) assertEquals(a.getRGB(x, y), b.getRGB(x, y), x + "," + y);
        assertArrayEquals(bytes, back.toBytes(), "stable bytes");
    }

    @Test
    void readsOldSingleRasterFiles() throws IOException {
        BufferedImage raster = RasterOps.newImage(10, 10);
        raster.setRGB(2, 2, RED);
        raster.setRGB(5, 5, RED);
        String json = "{\"w\":10,\"h\":10,\"shapes\":[{\"type\":\"rect\",\"x0\":4,\"y0\":4,\"x1\":7,\"y1\":7,\"stroke\":0,\"fill\":" + BLUE
            + ",\"width\":0}]}";
        byte[] js = json.getBytes(StandardCharsets.UTF_8), png = Drawing.png(raster);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { 'M', 'P', 'D', '1' });
        out.write(new byte[] { 0, 0, (byte) (js.length >> 8), (byte) js.length });
        out.write(js);
        out.write(png);
        Drawing d = Drawing.fromBytes(out.toByteArray());
        assertEquals(1, d.layers().size());
        assertEquals(0, d.layers().get(0).below(), "the old raster is under all shapes");
        assertEquals(RED, d.render().getRGB(2, 2));
        assertEquals(BLUE, d.render().getRGB(5, 5));
    }
}
