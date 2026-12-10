package com.grihail.minepapers.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.grihail.minepapers.picture.PictureSettings;

/** Ресемплинг картинки в текстуру: пиксель-арт не размывается. */
class ImageStylizerTest {

    private static final int B = 0xFF000000, W = 0xFFFFFFFF;

    /** Та же сетка со сдвигом на полпикселя (вписывание обрезало край): с резкими пикселями — пиксели как есть, без них — сглажены. */
    @Test
    void shiftedSameSizeGridIsSharpOnlyWithSharpPixels() {
        int[] src = { B, W, B, W, B };
        assertArrayEquals(new int[] { W, B, W, B }, ImageStylizer.resample(src, 5, 1, 0.5, 0, 4.5, 1, 4, 1, true));
        assertEquals(0xFF7F7F7F, ImageStylizer.resample(src, 5, 1, 0.5, 0, 4.5, 1, 4, 1, false)[0]);
    }

    /** Настоящее уменьшение усредняет, а с резкими пикселями — берёт ближайший. */
    @Test
    void downscaleAveragesUnlessSharp() {
        int[] src = { B, W, B, W };
        int[] soft = ImageStylizer.resample(src, 4, 1, 0, 0, 4, 1, 2, 1, false);
        assertEquals(0xFF7F7F7F, soft[0]);
        int[] sharp = ImageStylizer.resample(src, 4, 1, 0, 0, 4, 1, 2, 1, true);
        for (int c : sharp) assertTrue(c == B || c == W, "no mixed colors: " + Integer.toHexString(c));
    }

    /** Сдвиг картинки внутри области вписывания: сдвинутая вправо и вниз картинка обрезается по её краю. */
    @Test
    void imageShiftMovesPictureInsideItsArea() {
        PictureSettings s = new PictureSettings();
        s.fitMode = PictureSettings.FIT_CONTAIN;
        s.pixelsPerBlock = 16;
        s.imageX = 4; // пикселей вправо
        s.imageY = -2; // вниз
        int[] src = new int[16 * 16];
        java.util.Arrays.fill(src, W);
        ImageStylizer.Result r = ImageStylizer.process(src, 16, 16, 16, 16, ImageStylizer.Layout.of(s, 16, 16));
        assertEquals(0.25f, r.x0, 1e-6);
        assertEquals(1f, r.x1, 1e-6);
        assertEquals(0f, r.y0, 1e-6);
        assertEquals(0.875f, r.y1, 1e-6);
        assertEquals(12, r.width);
        assertEquals(14, r.height);
    }

    /** Рисунок кистью идёт раскладкой картинки: документ с её пропорциями встаёт ровно на её место (с отступом, сдвигом и обрезкой). */
    @Test
    void drawingLayoutStretchesOntoTheGivenRect() {
        PictureSettings s = new PictureSettings();
        s.fitMode = PictureSettings.FIT_COVER;
        s.pixelsPerBlock = 16;
        s.imageX = 3;
        s.zoom = 8;
        s.padding = 4;
        double[] rect = { 0.5, 0.25, 2.5, 1.75 };
        ImageStylizer.Layout l = ImageStylizer.Layout.drawing(s, rect);
        // рисунок любых пропорций растянут ровно на rect: отступ, масштаб и сдвиг картины его не трогают
        double[] p = ImageStylizer.placement(l, 100, 30);
        assertArrayEquals(new double[] { 0.5, 0.25, 2.5, 1.75, 0.5, 0.25, 2.5, 1.75 }, p, 1e-9);
        int[] src = new int[96 * 64];
        java.util.Arrays.fill(src, W);
        ImageStylizer.Result r = ImageStylizer.process(src, 96, 64, 96, 64, l);
        assertArrayEquals(new float[] { 0.5f, 0.25f, 2.5f, 1.75f }, new float[] { r.x0, r.y0, r.x1, r.y1 }, 1e-6f);
        assertEquals(32, r.width);
        assertEquals(24, r.height);
        // другое место — другой вариант
        assertNotEquals(l.key, ImageStylizer.Layout.drawing(s, new double[] { 0, 0.25, 2, 1.75 }).key);
    }
}
