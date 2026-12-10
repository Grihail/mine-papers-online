package com.grihail.minepapers.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.grihail.minepapers.picture.CanvasGeometry;
import com.grihail.minepapers.picture.PictureSettings;
import com.grihail.minepapers.picture.PuzzleGroup;

/** Сетка картины для всех видов рамки и холста, размеров и сторон: только четырёхугольники, всё внутри хитбокса, координаты текстуры внутри спрайта. */
class PictureMeshTest {

    /** Спрайт в атласе: пиксели 0..16 -> [0.25, 0.5]. */
    private static final PictureMesh.Skin SKIN = new PictureMesh.Skin(0x80FF40) {
        @Override
        public Object atlas() {
            return "atlas";
        }

        @Override
        public double u(double px) {
            return 0.25 + px / 64;
        }

        @Override
        public double v(double px) {
            return 0.25 + px / 64;
        }
    };

    private static final class Recorder extends PictureMesh {
        final List<double[]> vertices = new ArrayList<double[]>();
        final List<Integer> lights = new ArrayList<Integer>();
        final List<Integer> kinds = new ArrayList<Integer>();
        /** Номер смены текстуры у каждой вершины: у панели 1 — холст, 2 — рамка. */
        final List<Integer> parts = new ArrayList<Integer>();
        int finished;

        @Override
        protected void emit(double x, double y, double z, double tu, double tv) {
            vertices.add(new double[] { x, y, z, tu, tv, r, g, b });
            lights.add(light);
            parts.add(kinds.size());
        }

        @Override
        protected int lightAt(int x, int y, int z) {
            return 7 << 20 | 3 << 4;
        }

        @Override
        protected boolean opaqueAt(int x, int y, int z) {
            return false;
        }

        @Override
        protected void texture(int kind, Object texture) {
            kinds.add(kind);
        }

        @Override
        protected void finish() {
            finished++;
        }
    }

    @Test
    void everyLookStaysInsideItsHitbox() {
        float[][] sizes = { { 1, 1 }, { 0.25f, 3 }, { 5.5f, 2 }, { 64, 64 } };
        for (int look = 0; look < PictureSettings.LOOK_COUNT; look++) {
            for (int facing = 0; facing < 6; facing++) {
                for (float[] size : sizes) {
                    PictureSettings s = new PictureSettings();
                    s.mode = look;
                    s.facing = facing;
                    s.rotation = facing % 4;
                    s.width = size[0];
                    s.height = size[1];
                    s.moldingWidth = 3;
                    Recorder r = new Recorder();
                    r.draw(s, null, 0, SKIN, SKIN, SKIN);
                    String what = "look " + look + " facing " + facing + " size " + size[0] + "x" + size[1];
                    // Граффити без картинки (холст выключен, рамки нет) не рисует ничего.
                    boolean empty = s.getCanvasKind() == PictureSettings.CANVAS_NONE && s.getFrameShape() == PictureSettings.FRAME_NONE;
                    assertEquals(empty, r.vertices.isEmpty(), what);
                    assertEquals(0, r.vertices.size() % 4, what + ": quads only");
                    assertEquals(1, r.finished, what);
                    double[] box = CanvasGeometry.canvasBounds(s);
                    double[] o = CanvasGeometry.origin(s);
                    for (double[] v : r.vertices) {
                        for (int i = 0; i < 3; i++) {
                            assertTrue(o[i] + v[i] >= box[i] - 1e-6 && o[i] + v[i] <= box[i + 3] + 1e-6, what + ": vertex outside the hitbox");
                        }
                        assertTrue(v[3] >= 0.25 - 1e-9 && v[3] <= 0.5 + 1e-9 && v[4] >= 0.25 - 1e-9 && v[4] <= 0.5 + 1e-9,
                            what + ": texture outside the sprite");
                    }
                }
            }
        }
    }

    @Test
    void canvasIsTintedAndGlowLightsIt() {
        PictureSettings s = new PictureSettings();
        s.mode = PictureSettings.MODE_PANEL;
        s.glowPart = PictureSettings.GLOW_ALL;
        Recorder r = new Recorder();
        r.draw(s, null, 12, SKIN, SKIN, SKIN);
        assertEquals(PictureMesh.ATLAS, (int) r.kinds.get(0));
        double[] first = r.vertices.get(0);
        assertEquals(0.8f * 0x80 / 255f, first[5], 1e-6, "tint of the material, shaded like a south block face");
        for (int light : r.lights) {
            assertEquals(7 << 20, light & 0xFFFF0000, "sky light is kept");
            assertEquals(12 << 4, light & 0xFFFF, "block light is raised to the glow");
        }
    }

    /** Светится только выбранная часть: картинка с холстом, рамка или всё. */
    @Test
    void glowLightsOnlyChosenPart() {
        int[][] expected = { { 12, 3 }, { 3, 12 }, { 12, 12 } }; // по GLOW_*: свет холста и рамки
        for (int part = 0; part < PictureSettings.GLOW_PART_COUNT; part++) {
            PictureSettings s = new PictureSettings();
            s.mode = PictureSettings.MODE_PANEL;
            s.glowPart = part;
            Recorder r = new Recorder();
            r.draw(s, null, 12, SKIN, SKIN, SKIN);
            for (int i = 0; i < r.lights.size(); i++) {
                int canvasOrFrame = r.parts.get(i) == 1 ? 0 : 1;
                assertEquals(expected[part][canvasOrFrame] << 4, r.lights.get(i) & 0xFFFF, "glow part " + part + ", vertex " + i);
            }
        }
    }

    /** Лицевая сторона затеняется как грань ванильного блока, смотрящая туда же: картина не ярче стены рядом. */
    @Test
    void frontIsShadedByWorldDirection() {
        float[] expected = { 0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f }; // вниз, вверх, север, юг, запад, восток
        for (int facing = 0; facing < 6; facing++) {
            PictureSettings s = new PictureSettings();
            s.mode = PictureSettings.MODE_PLATE; // пластина без картинки: первой идёт лицевая сторона заглушки
            s.facing = facing;
            Recorder r = new Recorder();
            r.draw(s, null, 0, SKIN, SKIN, SKIN);
            assertEquals(expected[facing] * 0x80 / 255f, r.vertices.get(0)[5], 1e-6, "facing " + facing);
        }
    }

    @Test
    void graffitiWithoutPictureDrawsNothing() {
        PictureSettings s = new PictureSettings();
        s.mode = PictureSettings.MODE_DECAL;
        Recorder r = new Recorder();
        r.draw(s, null, 0, SKIN, SKIN, SKIN);
        assertEquals(0, r.vertices.size(), "the canvas is off: no placeholder");
    }

    /** Рисунок кистью — на своём месте раскладки (здесь во весь холст 2x3), чуть над картинкой; у граффити — как граффити (со смещением полигонов). */
    @Test
    void drawingCoversCanvasAboveThePicture() {
        ClientHost.install(new FakeHost());
        ImageStylizer.Result frame = new ImageStylizer.Result();
        frame.pixels = new int[4];
        frame.width = frame.height = 2;
        frame.x1 = 2;
        frame.y1 = 3;
        PictureManager.Variant drawing = PictureManager.Variant.fromCover(frame, 0, 0);
        drawing.upload();
        assertTrue(drawing.hasTexture());

        for (int look = 0; look < PictureSettings.LOOK_COUNT; look++) {
            PictureSettings s = new PictureSettings();
            s.mode = look;
            s.width = 2;
            s.height = 3;
            Recorder plain = new Recorder();
            plain.draw(s, null, 0, SKIN, SKIN, SKIN);
            Recorder r = new Recorder();
            r.draw(s, null, 0, SKIN, SKIN, SKIN, drawing);
            boolean decal = s.getCanvasKind() == PictureSettings.CANVAS_NONE && s.getFrameShape() == PictureSettings.FRAME_NONE;
            int kind = decal ? PictureMesh.DECAL : PictureMesh.DRAWING;
            assertEquals(kind, (int) r.kinds.get(r.kinds.size() - 1), "look " + look);
            // Рисунок — последний, шесть клеток холста 2x3 по четыре вершины. Всё до него — как без рисунка; только у пластины рисунок заменяет заглушку-холст.
            if (s.getCanvasKind() != PictureSettings.CANVAS_PICTURE) {
                assertEquals(plain.vertices.size() + 6 * 4, r.vertices.size(), "look " + look);
            } else {
                assertTrue(r.vertices.size() < plain.vertices.size() + 6 * 4, "look " + look + ": placeholder canvas under the drawing");
            }
            double[] box = CanvasGeometry.canvasBounds(s);
            double[] o = CanvasGeometry.origin(s);
            for (int i = r.vertices.size() - 6 * 4; i < r.vertices.size(); i++) {
                double[] v = r.vertices.get(i);
                // Как и картинка, рисунок может быть на доли пикселя над хитбоксом (над холстом-блоком).
                for (int a = 0; a < 3; a++) {
                    assertTrue(o[a] + v[a] >= box[a] - 0.005 && o[a] + v[a] <= box[a + 3] + 0.005, "look " + look + ": outside the hitbox");
                }
            }
        }

        PictureSettings hidden = new PictureSettings();
        hidden.nsfw = true;
        com.grihail.minepapers.ModConfig.hideNsfw = true;
        try {
            Recorder r = new Recorder();
            r.draw(hidden, null, 0, SKIN, SKIN, SKIN, drawing);
            assertFalse(r.kinds.contains(PictureMesh.DRAWING), "hidden NSFW picture shows no drawing");
        } finally {
            com.grihail.minepapers.ModConfig.hideNsfw = false;
        }
    }

    /**
     * Рисунок кистью совпадает с видимой частью картинки — теми же путями, что редактор и мир: картинка — Layout.of + process (её кадр показан, в т.ч. кадр с диска),
     * документ нового рисунка — размером с PictureMesh.drawingRect, его место в редакторе — drawingPlacement (по нему же фон), в мире — Layout.drawing + process (drawingVariant).
     * Раньше документ брал всю вписанную картинку (вместе с частью, обрезанной масштабом, отступом и сдвигом), а фон рисовался по видимой части: в редакторе вокруг картинки была пустая рамка, и нарисованное в ней в мире пропадало.
     */
    @Test
    void drawingAreaIsExactlyTheVisibleImage() throws Exception {
        java.lang.reflect.Constructor<PuzzleGroup> ctor = PuzzleGroup.class.getDeclaredConstructor(double.class, double.class, double.class, double.class, long.class, int.class);
        ctor.setAccessible(true);
        int origW = 300, origH = 200;
        int[] src = new int[origW * origH];
        java.util.Arrays.fill(src, 0xFF336699);
        int[] fits = { PictureSettings.FIT_COVER, PictureSettings.FIT_CONTAIN, PictureSettings.FIT_FILL };
        float[] paddings = { 0, 0.25f }, zooms = { 0, 0.5f, -0.25f };
        float[][] shifts = { { 0, 0 }, { 0.3f, -0.2f } };
        int cases = 0, cropped = 0;
        for (int fit : fits) for (float pad : paddings) for (float zoom : zooms) for (float[] shift : shifts) for (int puzzle = 0; puzzle < 2; puzzle++) {
            String name = "fit " + fit + " pad " + pad + " zoom " + zoom + " shift " + shift[0] + " puzzle " + puzzle;
            PictureSettings s = new PictureSettings();
            s.width = 4;
            s.height = 3;
            s.pixelsPerBlock = 32;
            s.fitMode = fit;
            s.padding = pad;
            s.paddingInPixels = false;
            s.zoom = zoom;
            s.zoomInPixels = false;
            s.imageX = shift[0];
            s.imageY = shift[1];
            s.imageInPixels = false;
            if (puzzle == 1) s.clientPuzzle = ctor.newInstance(-2.0, 0.0, 4.0, 3.0, 0L, 2);

            // картинка, как её показывает картина
            ImageStylizer.Layout pictureLayout = ImageStylizer.Layout.of(s, origW, origH);
            ImageStylizer.Result image = ImageStylizer.process(src, origW, origH, origW, origH, pictureLayout);
            assertFalse(image.empty, name);
            s.clientRenderState = PictureManager.Variant.fromCover(image, origW, origH);

            // новый документ и его место в редакторе
            double[] rect = PictureMesh.drawingRect(s);
            assertArrayEquals(new double[] { image.x0, image.y0, image.x1, image.y1 }, rect, 1e-5, name + ": rect = visible image");
            double rw = rect[2] - rect[0], rh = rect[3] - rect[1];
            int[] doc = com.grihail.minepapers.drawing.Drawing.docSize(rw, rh, com.grihail.minepapers.drawing.Drawing.docPpb(rw, rh, s.pixelsPerBlock));
            assertEquals(rw / rh, doc[0] / (double) doc[1], 0.05, name + ": document aspect");
            double[] place = PictureMesh.drawingPlacement(s, doc[0], doc[1]);
            for (int i = 0; i < 4; i++) {
                assertEquals(rect[i], place[i], 1e-9, name + ": editor document area");
                assertEquals(rect[i], place[i + 4], 1e-9, name + ": no part of the document is cut off");
            }

            // рисунок в мире
            ImageStylizer.Result world = ImageStylizer.process(new int[doc[0] * doc[1]], doc[0], doc[1], doc[0], doc[1], ImageStylizer.Layout.drawing(s, rect));
            assertFalse(world.empty, name);
            assertArrayEquals(new float[] { image.x0, image.y0, image.x1, image.y1 }, new float[] { world.x0, world.y0, world.x1, world.y1 }, 1e-4f,
                name + ": world drawing lies on the image");

            // так считал прежний код: вся вписанная картинка — где-то больше видимой части
            double[] full = ImageStylizer.placement(pictureLayout, origW, origH);
            if (Math.abs((full[2] - full[0]) - rw) > 1e-6 || Math.abs((full[3] - full[1]) - rh) > 1e-6) cropped++;
            cases++;
        }
        assertEquals(72, cases);
        assertTrue(cropped > 0, "some layouts crop the image");

        // без источника — весь холст (у пазла — группа)
        PictureSettings blank = new PictureSettings();
        blank.width = 2;
        blank.height = 1;
        assertArrayEquals(new double[] { 0, 0, 2, 1 }, PictureMesh.drawingRect(blank), 1e-9);
        // кадр без размера — место неизвестно
        ImageStylizer.Result frame = new ImageStylizer.Result();
        frame.pixels = new int[4];
        frame.width = frame.height = 2;
        blank.clientRenderState = PictureManager.Variant.fromCover(frame, 0, 0);
        assertArrayEquals(new double[] { 0, 0, 2, 1 }, PictureMesh.drawingRect(blank), 1e-9, "no source: canvas");
    }

    private static final class FakeHost extends ClientHost {
        @Override public java.io.File gameDir() { return new java.io.File("."); }
        @Override public java.io.File picturesDir() { return new java.io.File("."); }
        @Override public String userAgent() { return "test"; }
        @Override public int[] mapColors() { return new int[] { 0xFFFFFF }; }
        @Override public boolean isConnected() { return false; }
        @Override public boolean isSingleplayerHost() { return false; }
        @Override public String worldId() { return "test"; }
        @Override public boolean isPaused() { return false; }
        @Override public Object uploadTexture(int[] argb, int width, int height) { return "texture"; }
        @Override public void releaseTexture(Object texture) {}
        @Override public void sendOffer(int target, String origin, byte[] hashes) {}
        @Override public void sendRequest(byte[] hashes) {}
        @Override public void sendUpload(byte[] hash, int total, int offset, byte[] data) {}
    }
}
