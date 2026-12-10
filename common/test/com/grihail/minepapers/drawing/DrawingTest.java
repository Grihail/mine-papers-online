package com.grihail.minepapers.drawing;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.grihail.minepapers.network.SharedImage;

/** Документ рисунка: файл, запекание, разрешение, объекты. */
class DrawingTest {

    private static Drawing sample() {
        Drawing d = new Drawing(80, 60);
        d.paintLayer().image().setRGB(3, 4, 0xFFFF0000);
        d.paintLayer().image().setRGB(5, 6, 0x80123456);
        Shape r = new Shape(Shape.Type.RECT, 10, 10, 20, 15);
        r.stroke = 0xFF00FF00;
        r.fill = 0x400000FF;
        r.width = 3;
        d.shapes.add(r);
        d.shapes.add(new Shape(Shape.Type.ARROW, 1, 50, 30, 50));
        Shape t = new Shape(Shape.Type.TEXT, 40, 30, 0, 0);
        t.text = "Hi\nthere";
        t.font = "Serif";
        t.fontSize = 12;
        t.bold = true;
        t.italic = true;
        d.shapes.add(t);
        return d;
    }

    @Test
    void roundTrip() throws IOException {
        Drawing d = sample();
        byte[] bytes = d.toBytes();
        assertEquals('M', bytes[0]);
        assertEquals('2', bytes[3]);
        Drawing back = Drawing.fromBytes(bytes);
        assertEquals(80, back.width());
        assertEquals(60, back.height());
        assertEquals(0xFFFF0000, back.raster().getRGB(3, 4));
        assertEquals(0x80123456, back.raster().getRGB(5, 6), "semi-transparent pixel kept exactly");
        assertEquals(0, back.raster().getRGB(0, 0));
        assertEquals(3, back.shapes.size());
        for (int i = 0; i < 3; i++) assertTrue(d.shapes.get(i).sameAs(back.shapes.get(i)), "shape " + i);
        Shape t = back.shapes.get(2);
        assertEquals("Hi\nthere", t.text);
        assertTrue(t.bold && t.italic);
        assertArrayEquals(bytes, back.toBytes(), "stable bytes");
    }

    @Test
    void emptyRasterHasNoPng() throws IOException {
        Drawing d = new Drawing(16, 16);
        assertTrue(d.isEmpty());
        byte[] bytes = d.toBytes();
        int jsonLen = (bytes[4] & 0xFF) << 24 | (bytes[5] & 0xFF) << 16 | (bytes[6] & 0xFF) << 8 | (bytes[7] & 0xFF);
        assertEquals(8 + jsonLen, bytes.length);
        Drawing back = Drawing.fromBytes(bytes);
        assertTrue(back.isEmpty());
        d.shapes.add(new Shape(Shape.Type.LINE, 0, 0, 5, 5));
        assertFalse(d.isEmpty());
    }

    @Test
    void badBytes() {
        assertThrows(IOException.class, () -> Drawing.fromBytes(new byte[] { 1, 2, 3 }));
        assertThrows(IOException.class, () -> Drawing.fromBytes(null));
        byte[] good = new Drawing(4, 4).toBytes();
        byte[] cut = Arrays.copyOf(good, good.length - 2);
        assertThrows(IOException.class, () -> Drawing.fromBytes(cut));
    }

    @Test
    void bakeIsPackedPng() throws IOException {
        Drawing d = sample();
        byte[] baked = d.bake();
        assertArrayEquals(new int[] { 80, 60 }, SharedImage.readHeader(baked));
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(baked, SharedImage.HEADER_BYTES, baked.length - SharedImage.HEADER_BYTES));
        assertEquals(80, img.getWidth());
        assertEquals(0xFFFF0000, img.getRGB(3, 4), "raster pixel under shapes");
        int inside = img.getRGB(15, 12);
        assertEquals(0x40, inside >>> 24, "rect fill alpha");
        assertEquals(0xFF, img.getRGB(10, 12) >>> 24, "rect stroke on border");
    }

    @Test
    void resizeScalesRasterAndShapes() {
        Drawing d = new Drawing(32, 16);
        d.paintLayer().image().setRGB(31, 15, 0xFF00FF00);
        Shape l = new Shape(Shape.Type.LINE, 2, 4, 10, 8);
        d.shapes.add(l);
        d.resize(64, 32);
        assertEquals(64, d.width());
        assertEquals(32, d.raster().getHeight());
        assertEquals(0xFF00FF00, d.raster().getRGB(62, 30));
        assertEquals(0xFF00FF00, d.raster().getRGB(63, 31));
        assertEquals(0, d.raster().getRGB(61, 29));
        assertEquals(4, l.x0);
        assertEquals(16, l.y1);
        assertEquals(4, l.width, 1e-6);
    }

    @Test
    void docResolution() {
        assertEquals(128, Drawing.docPpb(2, 1, 128));
        assertEquals(16, Drawing.docPpb(1, 1, 4), "clamped up to 16");
        assertEquals(256, Drawing.docPpb(1, 1, 1000));
        assertEquals(102, Drawing.docPpb(10, 3, 256), "reduced so the side <= 1024");
        assertEquals(10, Drawing.docPpb(100, 1, 16), "huge canvas goes below 16");
        assertArrayEquals(new int[] { 1020, 306 }, Drawing.docSize(10, 3, 102));
        assertArrayEquals(new int[] { 16, 32, 64, 128, 256 }, Drawing.ppbChoices(4, 1));
        assertArrayEquals(new int[] { 16, 32, 64 }, Drawing.ppbChoices(10, 2));
        assertArrayEquals(new int[] { 10 }, Drawing.ppbChoices(100, 1));
    }

    @Test
    void shapeGeometry() {
        Shape r = new Shape(Shape.Type.RECT, 10, 10, 20, 20);
        r.width = 2;
        assertTrue(r.hit(10, 15, 0), "on border");
        assertFalse(r.hit(15, 15, 1), "inside without fill");
        r.fill = 0xFF000000;
        assertTrue(r.hit(15, 15, 0));
        assertTrue(r.contains(15, 15));
        assertTrue(r.intersects(new Rectangle2D.Double(19, 19, 5, 5)));
        assertFalse(r.intersects(new Rectangle2D.Double(25, 25, 5, 5)));

        Shape line = new Shape(Shape.Type.LINE, 0, 0, 10, 10);
        assertTrue(line.hit(5, 5.5, 1));
        assertFalse(line.hit(0, 10, 1));
        assertTrue(line.intersects(new Rectangle2D.Double(4, 4, 2, 2)));
        assertFalse(line.intersects(new Rectangle2D.Double(0, 8, 2, 2)), "box corner of the line is empty");

        Shape e = new Shape(Shape.Type.ELLIPSE, 0, 0, 20, 10);
        assertTrue(e.contains(10, 5));
        assertFalse(e.contains(1, 1));

        Shape s = new Shape(Shape.Type.RECT, 10, 10, 20, 20);
        s.scale(new Point2D.Double(10, 10), 2, 0.5);
        assertEquals(30, s.x1, 1e-6);
        assertEquals(15, s.y1, 1e-6);
        s.scale(new Point2D.Double(10, 10), -1, 1);
        assertEquals(-10, s.x0, 1e-6, "flipped and normalized");
        assertEquals(10, s.x1, 1e-6);
        s.translate(5, 1);
        assertEquals(-5, s.x0, 1e-6);
        assertEquals(11, s.y0, 1e-6);
    }

    @Test
    void textMeasureAndCaret() {
        Shape t = new Shape(Shape.Type.TEXT, 5, 5, 0, 0);
        t.text = "ab\ncdef";
        t.fontSize = 20;
        Rectangle2D.Double b = t.bounds();
        assertEquals(5, b.x);
        assertTrue(b.width > 20, "measured width");
        assertTrue(b.height > 30, "two lines");
        assertArrayEquals(new int[] { 1, 2 }, t.lineColumn(5));
        assertEquals(3, t.indexOf(1, 0));
        assertEquals(7, t.indexOf(1, 99));
        double[] c0 = t.caretPosition(0), c3 = t.caretPosition(3), c5 = t.caretPosition(5);
        assertEquals(5, c0[0], 1e-6);
        assertEquals(c0[0], c3[0], 1e-6);
        assertTrue(c3[1] > c0[1]);
        assertTrue(c5[0] > c3[0]);
        assertEquals(5, t.caretAt(c5[0] + 0.5, c5[1] + 2));
        assertFalse(t.fontMissing());
        t.font = "No Such Font 12345";
        assertTrue(t.fontMissing());
        assertNotNull(t.awtFont(), "falls back to SansSerif");
        assertTrue(Shape.fontFamilies().containsAll(Shape.LOGICAL_FONTS));
    }
}
