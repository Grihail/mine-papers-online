package com.grihail.minepapers.drawing;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

/** Растровые операции: точные пиксели карандаша, заливка с допуском, обрезка по выделению, ластик, области. */
class RasterOpsTest {

    private static final int BLACK = 0xFF000000, RED = 0xFFFF0000;

    private static int count(BufferedImage img) {
        int n = 0;
        for (int v : RasterOps.pixels(img)) if (v != 0) n++;
        return n;
    }

    @Test
    void pencilExactPixels() {
        BufferedImage img = RasterOps.newImage(10, 10);
        Rectangle r = RasterOps.pencil(img, 1, 1, 4, 1, 1, BLACK, null);
        assertEquals(new Rectangle(1, 1, 4, 1), r);
        for (int x = 1; x <= 4; x++) assertEquals(BLACK, img.getRGB(x, 1));
        assertEquals(4, count(img));

        img = RasterOps.newImage(10, 10);
        RasterOps.pencil(img, 0, 0, 3, 3, 1, BLACK, null);
        for (int i = 0; i <= 3; i++) assertEquals(BLACK, img.getRGB(i, i), "diagonal " + i);
        assertEquals(4, count(img));

        img = RasterOps.newImage(10, 10);
        RasterOps.pencil(img, 5, 5, 5, 5, 3, BLACK, null);
        assertEquals(9, count(img));
        assertEquals(BLACK, img.getRGB(4, 4));
        assertEquals(BLACK, img.getRGB(6, 6));

        img = RasterOps.newImage(10, 10);
        RasterOps.pencil(img, 5, 5, 5, 5, 2, BLACK, null);
        assertEquals(new Rectangle(5, 5, 2, 2), boundsOf(img));
    }

    @Test
    void strokeDoesNotDarkenOverlaps() {
        BufferedImage img = RasterOps.newImage(10, 10);
        RasterOps.Mask m = new RasterOps.Mask(10, 10, (Rectangle) null);
        m.pencil(0, 5, 9, 5, 1);
        m.pencil(5, 0, 5, 9, 1);
        m.apply(img, 0x80FF0000, false);
        assertEquals(0x80FF0000, img.getRGB(5, 5), "crossing pixel painted once");
        assertEquals(0x80FF0000, img.getRGB(2, 5));
        // второй мазок поверх — уже темнее
        RasterOps.pencil(img, 5, 5, 5, 5, 1, 0x80FF0000, null);
        assertTrue((img.getRGB(5, 5) >>> 24) > 0x80);
    }

    @Test
    void brushIsRoundAndSoft() {
        BufferedImage img = RasterOps.newImage(30, 30);
        RasterOps.brush(img, 15, 15, 15, 15, 10, BLACK, null);
        assertEquals(0xFF, img.getRGB(15, 15) >>> 24);
        assertEquals(0, img.getRGB(10, 10), "corner of the box is outside the circle");
        assertEquals(0, img.getRGB(15, 22));
        int edge = img.getRGB(19, 15) >>> 24;
        assertTrue(edge > 0, "edge covered");
    }

    @Test
    void clippedToSelection() {
        BufferedImage img = RasterOps.newImage(10, 10);
        Rectangle clip = new Rectangle(2, 0, 3, 10);
        Rectangle r = RasterOps.pencil(img, 0, 4, 9, 4, 1, BLACK, clip);
        assertEquals(new Rectangle(2, 4, 3, 1), r);
        assertEquals(3, count(img));
        assertEquals(0, img.getRGB(1, 4));
        assertEquals(0, img.getRGB(5, 4));

        img = RasterOps.newImage(10, 10);
        RasterOps.brush(img, 0, 0, 9, 9, 6, BLACK, clip);
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 10; x++) if (x < 2 || x > 4) assertEquals(0, img.getRGB(x, y));
        }

        img = RasterOps.newImage(10, 10);
        assertNotNull(RasterOps.floodFill(img, 3, 3, RED, 0, clip));
        assertEquals(30, count(img));
        assertNull(RasterOps.floodFill(img, 8, 3, RED, 0, clip), "seed outside selection");
    }

    @Test
    void floodFillTolerance() {
        BufferedImage img = RasterOps.newImage(6, 1);
        int[] row = { 0xFF000000, 0xFF101010, 0xFF202020, 0xFFFFFFFF, 0xFF000000, 0xFF000000 };
        img.setRGB(0, 0, 6, 1, row, 0, 6);

        BufferedImage a = RasterOps.toArgb(img);
        RasterOps.floodFill(a, 0, 0, RED, 0, null);
        assertEquals(RED, a.getRGB(0, 0));
        assertEquals(0xFF101010, a.getRGB(1, 0), "0% - exact color only");

        BufferedImage b = RasterOps.toArgb(img);
        RasterOps.floodFill(b, 0, 0, RED, 10, null);
        assertEquals(RED, b.getRGB(1, 0), "16 <= 25");
        assertEquals(0xFF202020, b.getRGB(2, 0), "32 > 25");

        BufferedImage c = RasterOps.toArgb(img);
        RasterOps.floodFill(c, 0, 0, RED, 20, null);
        assertEquals(RED, c.getRGB(2, 0));
        assertEquals(0xFFFFFFFF, c.getRGB(3, 0));
        assertEquals(0xFF000000, c.getRGB(4, 0), "not connected past the white wall");

        BufferedImage d = RasterOps.toArgb(img);
        RasterOps.floodFill(d, 0, 0, RED, 100, null);
        for (int x = 0; x < 6; x++) assertEquals(RED, d.getRGB(x, 0));
    }

    @Test
    void floodFillIsFourConnected() {
        BufferedImage img = RasterOps.newImage(3, 3);
        img.setRGB(1, 0, BLACK);
        img.setRGB(0, 1, BLACK);
        RasterOps.floodFill(img, 0, 0, RED, 0, null);
        assertEquals(RED, img.getRGB(0, 0));
        assertEquals(0, img.getRGB(1, 1), "diagonal neighbour is not filled");
    }

    @Test
    void eraserRemovesAlpha() {
        BufferedImage img = RasterOps.newImage(20, 20);
        RasterOps.floodFill(img, 0, 0, RED, 0, null);
        RasterOps.eraser(img, 10, 10, 10, 10, 6, null);
        assertEquals(0, img.getRGB(10, 10));
        assertEquals(RED, img.getRGB(0, 0));
        int edge = img.getRGB(12, 11);
        assertTrue((edge >>> 24) < 0xFF);
        assertEquals(0xFF0000, edge & 0xFFFFFF, "color kept, only alpha changes");
        assertEquals(0, RasterOps.erase(0xFF123456, 255));
        assertEquals(0x80123456, RasterOps.erase(0xFF123456, 127));
    }

    @Test
    void regionsCopyClearPaste() {
        BufferedImage img = RasterOps.newImage(8, 8);
        RasterOps.pencil(img, 2, 2, 3, 3, 2, RED, null);
        Rectangle r = new Rectangle(2, 2, 3, 3);
        int[] before = RasterOps.region(img, r);
        BufferedImage copy = RasterOps.copy(img, r);
        assertEquals(RED, copy.getRGB(0, 0));
        assertEquals(new Rectangle(2, 2, 3, 3), RasterOps.clear(img, r));
        assertEquals(0, count(img));
        RasterOps.putRegion(img, r, before);
        assertEquals(RED, img.getRGB(3, 3));
        RasterOps.clear(img, r);
        assertEquals(new Rectangle(6, 6, 2, 2), RasterOps.paste(img, copy, 6, 6, null), "cut by the image edge");
        assertEquals(RED, img.getRGB(6, 6));
        assertNull(RasterOps.paste(img, copy, 20, 20, null));
        assertTrue(RasterOps.isClear(RasterOps.newImage(3, 3)));
    }

    @Test
    void blendOver() {
        assertEquals(RED, RasterOps.blend(BLACK, RED, 255));
        assertEquals(BLACK, RasterOps.blend(BLACK, RED, 0));
        int half = RasterOps.blend(0xFF000000, 0xFFFFFFFF, 128);
        assertEquals(0xFF, half >>> 24);
        assertEquals(128, half & 0xFF, 1);
        assertEquals(0x80FF0000, RasterOps.blend(0, 0x80FF0000, 255));
    }

    private static Rectangle boundsOf(BufferedImage img) {
        Rectangle b = null;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (img.getRGB(x, y) == 0) continue;
                Rectangle p = new Rectangle(x, y, 1, 1);
                b = b == null ? p : b.union(p);
            }
        }
        return b;
    }
}
