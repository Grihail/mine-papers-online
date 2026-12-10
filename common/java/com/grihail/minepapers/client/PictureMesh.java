package com.grihail.minepapers.client;

import java.util.HashMap;
import java.util.Map;

import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.picture.CanvasGeometry;
import com.grihail.minepapers.picture.PictureSettings;
import com.grihail.minepapers.picture.PuzzleGroup;

/** Картина в мире целиком: холст, рамка (по выбранному виду), сама картинка и значок NSFW. Всё строится в координатах стены (u — вправо, v — вверх, d — от стены), см. CanvasGeometry; вершины — относительно угла клетки рамки у поверхности (CanvasGeometry.origin). Версия наследует класс и даёт только вывод вершин (emit), свет мира (lightAt, opaqueAt) и смену текстуры (texture). Рендер однопоточный: состояние отрисовки — в полях. */
public abstract class PictureMesh {

    /** Что рисуется текстурой (см. texture): кусок атласа (холст, рамка), картинка, картинка-граффити (прижата к стене смещением полигонов), значок NSFW, кусок атласа с полупрозрачностью (стекло), рисунок кистью поверх картинки (у граффити он рисуется как DECAL). */
    public static final int ATLAS = 0, PICTURE = 1, DECAL = 2, MARK = 3, GLASS = 4, DRAWING = 5;
    /** Рисунок — чуть над плоскостью картинки. */
    private static final double DRAWING_LIFT = 0.001;

    private static final double PX = PictureSettings.PIXEL;
    /** Плоскость граффити — почти вплотную к стене. */
    private static final double DECAL_DEPTH = 0.003;
    /** Длина одного повтора текстуры рамки вдоль ребра: 12 пикселей текстуры = 12/16 блока. */
    private static final double TILE = 12 * PX;
    /** Кайма багета — два крайних пикселя текстуры рамки (тёмный край и светлая фаска). */
    private static final double RIM = 2 * PX;

    /** Текстура рамки или холста: спрайт в атласе и цвет блока (листва и трава в атласе серые — их красит цвет). */
    public abstract static class Skin {
        public final float r, g, b;
        /** Обычное стекло мода (textures/block/frame_glass.png): растягивается по проёму — углы и кайма по краю, без повторов. У текстур блоков false: они лежат как соединённые блоки (см. connected). */
        public boolean stretched;

        protected Skin(int color) {
            this.r = (color >> 16 & 0xFF) / 255f;
            this.g = (color >> 8 & 0xFF) / 255f;
            this.b = (color & 0xFF) / 255f;
        }

        /** Атлас, в котором лежит спрайт; его понимает только версия. */
        public abstract Object atlas();

        /** Пиксель спрайта (0..16) -> координата в атласе. */
        public abstract double u(double px);

        public abstract double v(double px);
    }

    private int facing, rotation;
    /** Затенение граней картины, как у граней ванильных блоков по стороне света (см. shade): лицевой и торцов вверх, вниз, влево, вправо в координатах стены. */
    private float shadeFront, shadeUp, shadeDown, shadeLeft, shadeRight;
    /** Угол клетки рамки у поверхности и сама клетка рамки (запасной свет: угол может оказаться внутри блока — полублок, ковёр). */
    private double ox, oy, oz;
    private int fx, fy, fz;
    private float tintR = 1f, tintG = 1f, tintB = 1f;
    /** Свечение рисуемой картины (0..15). */
    private int glow;
    private final Map<Long, Integer> lightCache = new HashMap<Long, Integer>();

    /** Свет (упакован как в ванили: небо << 20 | блоки << 4, светящаяся картина уже учтена) и цвет следующих вершин. */
    protected int light;
    protected float r = 1f, g = 1f, b = 1f;

    /** Вершина в координатах относительно угла клетки рамки у поверхности; свет и цвет — в light, r, g, b. */
    protected abstract void emit(double x, double y, double z, double tu, double tv);

    /** Свет клетки мира, упакованный как в ванили (0 — темно или внутри блока). */
    protected abstract int lightAt(int x, int y, int z);

    /** Непрозрачный блок: сквозь него свет к картине не идёт. */
    protected abstract boolean opaqueAt(int x, int y, int z);

    /** Дальше рисовать этой текстурой (kind — ATLAS, PICTURE, DECAL, MARK, GLASS; у MARK текстура null — значок версии). Версия может пропустить смену, если текстура та же. */
    protected abstract void texture(int kind, Object texture);

    /** Отрисовка кончилась: дорисовать начатое. */
    protected abstract void finish();

    /** Нарисовать картину. shown — что показывать (см. shown), glow — как ярко светится сама картина (PictureFrame.selfGlow), canvasSkin, borderSkin и glassSkin — текстуры холста, рамки и стекла по их материалам (glassSkin нужен, только если стекло включено). */
    public void draw(PictureSettings tile, PictureManager.Variant shown, int glow, Skin canvasSkin, Skin borderSkin, Skin glassSkin) {
        draw(tile, shown, glow, canvasSkin, borderSkin, glassSkin, null);
    }

    /** То же и рисунок кистью drawing (см. drawingVariant; null — нет): на видимой части картинки (drawingRect), чуть над картинкой, под стеклом. */
    public void draw(PictureSettings tile, PictureManager.Variant shown, int glow, Skin canvasSkin, Skin borderSkin, Skin glassSkin,
                     PictureManager.Variant drawing) {
        boolean hasPicture = shown != null && shown.hasTexture();
        facing = tile.getFacing();
        rotation = tile.getRotation();
        double[] origin = CanvasGeometry.origin(tile);
        ox = origin[0];
        oy = origin[1];
        oz = origin[2];
        fx = tile.x;
        fy = tile.y;
        fz = tile.z;
        // Свечение — у тех частей, что выбраны (PictureSettings.glowPart): картинка с холстом и рамка — по отдельности.
        int pictureGlow = tile.glowsPicture() ? glow : 0, frameGlow = tile.glowsFrame() ? glow : 0;
        this.glow = pictureGlow;
        shadeFront = shade(0, 0, 1);
        shadeUp = shade(0, 1, 0);
        shadeDown = shade(0, -1, 0);
        shadeLeft = shade(-1, 0, 0);
        shadeRight = shade(1, 0, 0);

        double u0 = tile.getOffsetXBlocks(), v0 = tile.getOffsetYBlocks();
        double u1 = u0 + tile.getWidthBlocks(), v1 = v0 + tile.getHeightBlocks();
        int frame = tile.getFrameShape(), canvasKind = tile.getCanvasKind();
        // Граффити (прижата к стене) - только без холста и без рамки; в рамке без холста картинка висит на месте холста, за прозрачным фоном видна стена.
        boolean decal = canvasKind == PictureSettings.CANVAS_NONE && frame == PictureSettings.FRAME_NONE,
            plate = canvasKind == PictureSettings.CANVAS_PICTURE;

        // 1. Холст и рамка. У пластины холст только вместо картинки, пока её нет (не загружена, нет источника), — обычный: блок холста ей не нужен. Загруженной картинке, от которой на холсте ничего не видно (отступ и масштаб не оставили места), заглушка не нужна.
        // Выключенный холст не рисуется никогда, даже у пустой картины. У пластины заглушка — пока нет ни картинки, ни рисунка кистью.
        boolean drawCanvas = canvasKind == PictureSettings.CANVAS_BLOCK
            || canvasKind == PictureSettings.CANVAS_PICTURE && shown == null && (drawing == null || !drawing.hasTexture());
        double base = decal ? DECAL_DEPTH : PX; // лицевая плоскость холста
        if (drawCanvas) {
            texture(ATLAS, canvasSkin.atlas());
            setTint(canvasSkin.r, canvasSkin.g, canvasSkin.b);
            canvas(canvasSkin, u0, v0, u1, v1, base);
            // Торцы без рамки — из самого холста.
            if (!decal && frame == PictureSettings.FRAME_NONE) edges(canvasSkin, u0, v0, u1, v1, 0, PX);
        }
        if (frame != PictureSettings.FRAME_NONE) {
            this.glow = frameGlow;
            texture(ATLAS, borderSkin.atlas());
            setTint(borderSkin.r, borderSkin.g, borderSkin.b);
            if (frame == PictureSettings.FRAME_EDGES) {
                edges(borderSkin, u0, v0, u1, v1, 0, PX);
            } else {
                molding(borderSkin, u0, v0, u1, v1, base, tile.getMoldingBlocks());
            }
        }
        // Цвет материала (трава, листва) красит только холст и рамку — не картинку и не следующую картину.
        setTint(1f, 1f, 1f);
        this.glow = pictureGlow;

        // 2. Картинка (граффити — прижата к стене, пластина — объёмная, сама по себе; торцы в рамке закрывает рамка)
        if (hasPicture) {
            double d = decal ? DECAL_DEPTH : canvasKind == PictureSettings.CANVAS_BLOCK ? PX + 0.002 : PX;
            // Кадр анимации — по реальным часам (см. getCurrentTexture): при просадках TPS анимация не тормозит и не дёргается.
            texture(decal ? DECAL : PICTURE, shown.getCurrentTexture());
            // Место картинки отсчитывается от угла холста, а у пазла — от угла общего прямоугольника группы; видно только то, что на своём холсте.
            PuzzleGroup group = tile.clientPuzzle;
            double gu = group != null ? group.u0 : u0, gv = group != null ? group.v0 : v0;
            double pu0 = gu + shown.x0, pv0 = gv + shown.y0, pu1 = gu + shown.x1, pv1 = gv + shown.y1;
            clipU0 = u0;
            clipV0 = v0;
            clipU1 = u1;
            clipV1 = v1;
            picture(pu0, pv0, pu1, pv1, d);
            if (plate) {
                picture(pu0, pv0, pu1, pv1, 0);
                if (frame == PictureSettings.FRAME_NONE) plateEdges(shown, pu0, pv0, pu1, pv1);
            }
        }

        // 2a. Рисунок кистью — на своём месте по раскладке картинки (как она, от угла холста или общего прямоугольника пазла), чуть над плоскостью картинки (у граффити — тоже прижат к стене смещением полигонов).
        if (drawing != null && drawing.hasTexture() && !ModConfig.hides(tile.nsfw)) {
            double d = (decal ? DECAL_DEPTH : canvasKind == PictureSettings.CANVAS_BLOCK ? PX + 0.002 : PX) + DRAWING_LIFT;
            texture(decal ? DECAL : DRAWING, drawing.getTexture());
            PuzzleGroup group = tile.clientPuzzle;
            double gu = group != null ? group.u0 : u0, gv = group != null ? group.v0 : v0;
            clipU0 = u0;
            clipV0 = v0;
            clipU1 = u1;
            clipV1 = v1;
            picture(gu + drawing.x0, gv + drawing.y0, gu + drawing.x1, gv + drawing.y1, d);
        }

        // 3. Картина NSFW, скрытая настройкой hideNsfw: по центру холста красный значок "18+" (1x1 блок, не больше холста) -
        // чтобы её не путали с картиной, которая ещё не загрузилась.
        if (ModConfig.hides(tile.nsfw)) nsfwMark(u0, v0, u1, v1, base);

        // 4. Стекло — в проёме рамки (у багета — внутри него, по его ширине; иначе — во весь холст), над картинкой, под лицом багета.
        if (tile.glass && glassSkin != null) {
            double in = frame == PictureSettings.FRAME_MOLDING ? Math.min(tile.getMoldingBlocks(), Math.min((u1 - u0) / 2, (v1 - v0) / 2)) : 0;
            if (u1 - u0 - 2 * in > 1e-6 && v1 - v0 - 2 * in > 1e-6) {
                texture(GLASS, glassSkin.atlas());
                setTint(glassSkin.r, glassSkin.g, glassSkin.b);
                // Стекло — на полпикселя над картинкой (у багета это всё ещё ниже его лица: оно на 2 пикселя от стены).
                double gd = (decal ? DECAL_DEPTH : canvasKind == PictureSettings.CANVAS_BLOCK ? PX + 0.002 : PX) + PX / 2;
                if (glassSkin.stretched) {
                    glass(glassSkin, u0 + in, v0 + in, u1 - in, v1 - in, gd);
                } else {
                    connected(glassSkin, u0 + in, v0 + in, u1 - in, v1 - in, gd); // блок в слоте стекла — как соединённые блоки
                }
                setTint(1f, 1f, 1f);
            }
        }
        finish();
    }

    // --------------------------------------------------------------------- Что показывать

    /** Что показывает картина: текущий слайд, если он уже стилизован, иначе — то, что было на экране раньше (чтобы при смене слайда или настроек картинка не пропадала на время обработки), а если ничего не было — последний кадр картины с диска (Covers). Заодно готовит следующий слайд, выкладывает на сервер картинки с этого компьютера (world — измерение для ImageSync.autoOffer), запоминает показанное в tile.clientRenderState и новый кадр — на диске. time — время мира в тиках. */
    public static PictureManager.Variant shown(PictureSettings tile, Object world, int entityId, long time) {
        PictureManager.Variant shown = choose(tile, world, entityId, time);
        Object previous = tile.clientRenderState;
        if (shown != previous) {
            if (previous instanceof PictureManager.Variant && ((PictureManager.Variant) previous).isCover()) {
                Covers.release((PictureManager.Variant) previous);
            }
            if (shown != null && shown.hasTexture()) Covers.remember(tile, world, shown);
        }
        tile.clientRenderState = shown;
        if (shown != null && shown.hasTexture()) shown.touch();
        return shown;
    }

    /** Где лежит рисунок кистью: прямоугольник {x0, y0, x1, y1} в блоках от левого нижнего угла холста (у пазла — общего прямоугольника группы) — ровно видимая в мире часть картинки, которую картина показывает сейчас (по её исходному размеру и раскладке Layout.of: вписывание, отступ, масштаб, сдвиг). Рисунок растягивается на него целиком, поэтому то, что нарисовано в редакторе, видно в мире на том же месте и ничего не обрезается. Картины без источника — весь холст. null — картинка ещё не показана (размер неизвестен) или от неё ничего не видно. */
    public static double[] drawingRect(PictureSettings tile) {
        Object state = tile.clientRenderState;
        if (state instanceof PictureManager.Variant) {
            PictureManager.Variant v = (PictureManager.Variant) state;
            int w = v.origWidth(), h = v.origHeight();
            if (w > 0 && h > 0) {
                double[] p = ImageStylizer.placement(ImageStylizer.Layout.of(tile, w, h), w, h);
                return p != null ? new double[] { p[4], p[5], p[6], p[7] } : null;
            }
        }
        return tile.getSourceKey() == null ? canvasRect(tile) : null;
    }

    /** Весь холст (у пазла — прямоугольник группы) в формате drawingRect. */
    public static double[] canvasRect(PictureSettings tile) {
        PuzzleGroup g = tile.clientPuzzle;
        if (g != null) return new double[] { 0, 0, g.width(), g.height() };
        return new double[] { 0, 0, Math.max(PictureSettings.PIXEL, tile.getWidthBlocks()), Math.max(PictureSettings.PIXEL, tile.getHeightBlocks()) };
    }

    /** Где рисунок docW x docH встанет на холсте — в формате ImageStylizer.placement (вся и видимая часть совпадают: это drawingRect); null — место ещё неизвестно. */
    public static double[] drawingPlacement(PictureSettings tile, int docW, int docH) {
        double[] r = drawingRect(tile);
        return r != null ? ImageStylizer.placement(ImageStylizer.Layout.drawing(tile, r), docW, docH) : null;
    }

    /** Рисунок кистью картины (PictureSettings.drawing) для draw: запечённая картинка с сервера, растянутая на drawingRect и стилизованная как картинка (пиксели на блок, резкость, цвета, дизеринг). Пока она скачивается и готовится или место неизвестно, — прежний рисунок (tile.clientDrawingState), а если его не было — null. null и у картины без рисунка и у скрытой NSFW. */
    public static PictureManager.Variant drawingVariant(PictureSettings tile) {
        String hex = tile.getDrawingBakedHex();
        if (hex == null || ModConfig.hides(tile.nsfw)) {
            tile.clientDrawingState = null;
            return null;
        }
        double[] rect = drawingRect(tile);
        PictureManager.Picture pic = rect != null ? PictureManager.get("shared:" + hex).first() : null;
        if (pic != null && pic.request()) {
            PictureManager.Variant v = pic.variant(ImageStylizer.Layout.drawing(tile, rect));
            if (v.isReady()) tile.clientDrawingState = v;
        }
        Object state = tile.clientDrawingState;
        if (!(state instanceof PictureManager.Variant)) return null;
        PictureManager.Variant shown = (PictureManager.Variant) state;
        if (!shown.hasTexture()) return null;
        shown.touch();
        return shown;
    }

    private static PictureManager.Variant choose(PictureSettings tile, Object world, int entityId, long time) {
        String key = tile.getSourceKey();
        if (key == null) return null;
        if (!tile.hasSharedFiles() && !tile.isNetworkSource()) ImageSync.autoOffer(world, entityId, tile);
        // Картина с пометкой NSFW, а у игрока в конфиге hideNsfw: вместо картинки пустой холст, картинки не скачиваются.
        if (ModConfig.hides(tile.nsfw)) return null;

        PictureManager.Source source = PictureManager.get(key);
        // У пазла слайдшоу общее на всю группу.
        long seed = tile.clientPuzzle != null ? tile.clientPuzzle.seed : tile.getSlideSeed();
        PictureManager.Picture pic = source.slideAt(tile.slideSlot(time), 0, seed, tile.sequential);
        if (pic == null && !source.isLoading()) return null; // ошибка или пустой источник

        PictureManager.Variant current = null;
        if (pic != null && pic.request()) {
            current = pic.variant(ImageStylizer.Layout.of(tile, pic.getOrigWidth(), pic.getOrigHeight()));
        }
        // Заранее готовим следующий слайд
        PictureManager.Picture next = source.slideAt(tile.slideSlot(time), 1, seed, tile.sequential);
        if (next != null && next.request()) {
            next.variant(ImageStylizer.Layout.of(tile, next.getOrigWidth(), next.getOrigHeight()));
        }

        if (current != null && current.isReady()) return current;
        if (tile.clientRenderState instanceof PictureManager.Variant) {
            PictureManager.Variant previous = (PictureManager.Variant) tile.clientRenderState;
            if (previous.isReady()) return previous;
        }
        // Показывать ещё нечего — любая уже загруженная картинка источника (например, следующий слайд докачался раньше текущего), не дожидаясь своей.
        PictureManager.Picture any = source.anyLoaded();
        if (any != null) {
            PictureManager.Variant v = any.variant(ImageStylizer.Layout.of(tile, any.getOrigWidth(), any.getOrigHeight()));
            if (v.isReady()) return v;
        }
        // Чанк картины только что загрузился, а источник ещё читается — последний кадр картины с диска.
        return Covers.get(tile, world);
    }

    // --------------------------------------------------------------------- Части картины

    /** Холст рисуемой картины: картинка за его краями обрезается (у пазла она больше холста куска). */
    private double clipU0, clipV0, clipU1, clipV1;

    /** Картинка с плавным освещением, как у ванильных блоков: свет считается в каждой вершине сетки (среднее по соседним клеткам) и плавно перетекает по поверхности — без "ступенек" по блокам. Видна только часть внутри холста (clip*). */
    private void picture(double u0, double v0, double u1, double v1, double d) {
        lightCache.clear();
        r = g = b = shadeFront;
        double su0 = Math.max(u0, clipU0), sv0 = Math.max(v0, clipV0), su1 = Math.min(u1, clipU1), sv1 = Math.min(v1, clipV1);
        for (int cu = (int) Math.floor(su0); cu < su1; cu++) {
            for (int cv = (int) Math.floor(sv0); cv < sv1; cv++) {
                double a = Math.max(su0, cu), bu = Math.min(su1, cu + 1);
                double c = Math.max(sv0, cv), e = Math.min(sv1, cv + 1);
                if (bu - a < 1e-6 || e - c < 1e-6) continue;
                double ta = (a - u0) / (u1 - u0), tb = (bu - u0) / (u1 - u0);
                double tc = 1 - (c - v0) / (v1 - v0), te = 1 - (e - v0) / (v1 - v0);
                light = glowing(smoothLight(a, c, d));
                vertex(a, c, d, ta, tc);
                light = glowing(smoothLight(bu, c, d));
                vertex(bu, c, d, tb, tc);
                light = glowing(smoothLight(bu, e, d));
                vertex(bu, e, d, tb, te);
                light = glowing(smoothLight(a, e, d));
                vertex(a, e, d, ta, te);
            }
        }
    }

    /** Свет в точке стены: среднее (отдельно небо и источники) по четырём клеткам вокруг, непрозрачные пропускаем. */
    private int smoothLight(double u, double v, double d) {
        long key = Double.doubleToLongBits(u) * 31 + Double.doubleToLongBits(v);
        Integer cached = lightCache.get(key);
        if (cached != null) return cached;

        int sky = 0, block = 0, n = 0;
        for (int i = 0; i < 4; i++) {
            double[] p = CanvasGeometry.toBlock(facing, rotation, u + ((i & 1) == 0 ? -0.5 : 0.5),
                v + ((i & 2) == 0 ? -0.5 : 0.5), d + 0.05);
            int x = floor(ox + p[0]), y = floor(oy + p[1]), z = floor(oz + p[2]);
            if (opaqueAt(x, y, z)) continue;
            int br = lightAt(x, y, z);
            sky += (br >> 16) & 0xFFFF;
            block += br & 0xFFFF;
            n++;
        }
        int result = n == 0 ? lightAt(fx, fy, fz) : (sky / n) << 16 | (block / n);
        lightCache.put(key, result);
        return result;
    }

    /** Значок "18+" по центру холста: квадрат в блок (у холста меньше блока — по его меньшей стороне), чуть над лицевой плоскостью base. */
    private void nsfwMark(double u0, double v0, double u1, double v1, double base) {
        double half = Math.min(1, Math.min(u1 - u0, v1 - v0)) / 2;
        double cu = (u0 + u1) / 2, cv = (v0 + v1) / 2, d = base + 0.002;
        texture(MARK, null);
        light(cu, cv, d + 0.05, shadeFront);
        vertex(cu - half, cv - half, d, 0, 1);
        vertex(cu + half, cv - half, d, 1, 1);
        vertex(cu + half, cv + half, d, 1, 0);
        vertex(cu - half, cv + half, d, 0, 0);
    }

    /** Торцы пластины: крайние пиксели видимой части картинки (у пазла — у края холста куска), растянутые на всю толщину. */
    private void plateEdges(PictureManager.Variant shown, double u0, double v0, double u1, double v1) {
        double su0 = Math.max(u0, clipU0), sv0 = Math.max(v0, clipV0), su1 = Math.min(u1, clipU1), sv1 = Math.min(v1, clipV1);
        if (su1 <= su0 || sv1 <= sv0) return;
        // Середина крайнего пикселя текстуры, чтобы не захватить соседний.
        double hu = 0.5 / shown.width, hv = 0.5 / shown.height;
        double ta = (su0 - u0) / (u1 - u0), tb = (su1 - u0) / (u1 - u0);
        double tc = 1 - (sv1 - v0) / (v1 - v0), te = 1 - (sv0 - v0) / (v1 - v0);
        plateU(su0, su1, sv1, ta, tb, Math.max(hv, tc + hv), 0.05);
        plateU(su0, su1, sv0, ta, tb, Math.min(1 - hv, te - hv), -0.05);
        plateV(sv0, sv1, su0, te, tc, Math.max(hu, ta + hu), -0.05);
        plateV(sv0, sv1, su1, te, tc, Math.min(1 - hu, tb - hu), 0.05);
    }

    /** Горизонтальный торец пластины (плоскость v = const), по блокам — свет у каждого свой. */
    private void plateU(double u0, double u1, double v, double t0, double t1, double tv, double dv) {
        for (double s = u0; s < u1 - 1e-6; s = Math.floor(s) + 1) {
            double e = Math.min(Math.floor(s) + 1, u1);
            light((s + e) / 2, v + dv, PX / 2, dv > 0 ? shadeUp : shadeDown);
            double ta = t0 + (t1 - t0) * (s - u0) / (u1 - u0), tb = t0 + (t1 - t0) * (e - u0) / (u1 - u0);
            vertex(s, v, 0, ta, tv);
            vertex(e, v, 0, tb, tv);
            vertex(e, v, PX, tb, tv);
            vertex(s, v, PX, ta, tv);
        }
    }

    /** Вертикальный торец пластины (плоскость u = const). */
    private void plateV(double v0, double v1, double u, double t0, double t1, double tu, double du) {
        for (double s = v0; s < v1 - 1e-6; s = Math.floor(s) + 1) {
            double e = Math.min(Math.floor(s) + 1, v1);
            light(u + du, (s + e) / 2, PX / 2, du > 0 ? shadeRight : shadeLeft);
            // t0 — текстура у нижнего края (v0), t1 — у верхнего (v1)
            double ta = t1 + (t0 - t1) * (v1 - s) / (v1 - v0), tb = t1 + (t0 - t1) * (v1 - e) / (v1 - v0);
            vertex(u, s, 0, tu, ta);
            vertex(u, e, 0, tu, tb);
            vertex(u, e, PX, tu, tb);
            vertex(u, s, PX, tu, ta);
        }
    }

    /** Холст, текстура повторяется по сетке блоков. */
    private void canvas(Skin icon, double u0, double v0, double u1, double v1, double d) {
        for (int cu = (int) Math.floor(u0); cu < u1; cu++) {
            for (int cv = (int) Math.floor(v0); cv < v1; cv++) {
                double a = Math.max(u0, cu), bu = Math.min(u1, cu + 1);
                double c = Math.max(v0, cv), e = Math.min(v1, cv + 1);
                if (bu - a < 1e-6 || e - c < 1e-6) continue;
                light((a + bu) / 2, (c + e) / 2, d + 0.05, shadeFront);
                double ia = icon.u((a - cu) * 16), ib = icon.u((bu - cu) * 16);
                double ic = icon.v((cv + 1 - c) * 16), ie = icon.v((cv + 1 - e) * 16);
                vertex(a, c, d, ia, ic);
                vertex(bu, c, d, ib, ic);
                vertex(bu, e, d, ib, ie);
                vertex(a, e, d, ia, ie);
            }
        }
    }

    /** Торцы холста от d0 до d1, обшитые деревом рамки (вид "Панель" и внешние торцы багета). Берём древесину из середины текстуры рамки: полоса шириной в толщину торца. */
    private void edges(Skin icon, double u0, double v0, double u1, double v1, double d0, double d1) {
        double rows = (d1 - d0) * 16;
        // верх и низ
        alongU(icon, u0, u1, v1, d0, d1, 6, rows, 0.05);
        alongU(icon, u0, u1, v0, d0, d1, 6, rows, -0.05);
        // лево и право
        alongV(icon, v0, v1, u0, d0, d1, rows, true, true, -0.05);
        alongV(icon, v0, v1, u1, d0, d1, rows, false, true, 0.05);
    }

    /** Багет: брусья шириной width заходят на холст и выступают над картинкой (base — лицевая плоскость холста). Лицевая сторона: по внешнему краю — кайма из краёв и углов текстуры рамки (не шире RIM), внутри неё — середина текстуры без шва (у боковых брусьев повёрнута, чтобы волокна шли вдоль бруса). */
    private void molding(Skin icon, double u0, double v0, double u1, double v1, double base, double width) {
        double bw = Math.min(width, Math.min((u1 - u0) / 2, (v1 - v0) / 2));
        double top = 2 * PX; // лицевая плоскость рамки
        double rim = Math.min(bw, RIM);
        double px = rim * 16;  // ширина каймы в пикселях текстуры
        double far = 16 - px;  // справа и снизу кайма кончается у края текстуры

        // Внешние торцы — на всю толщину
        edges(icon, u0, v0, u1, v1, 0, top);

        // Кайма: углы — углы текстуры, стороны — её края, вдоль повторяется середина (12 пикселей)
        front(icon, u0, v1 - rim, u0 + rim, v1, top, 0, 0, px, px);
        front(icon, u1 - rim, v1 - rim, u1, v1, top, far, 0, 16, px);
        front(icon, u0, v0, u0 + rim, v0 + rim, top, 0, far, px, 16);
        front(icon, u1 - rim, v0, u1, v0 + rim, top, far, far, 16, 16);
        tiledFront(icon, u0 + rim, v1 - rim, u1 - rim, v1, top, 2, 2, 12, 0, 0, 16);
        tiledFront(icon, u0 + rim, v0, u1 - rim, v0 + rim, top, 2, 2, 12, far, 0, 16);
        tiledFront(icon, u0, v0 + rim, u0 + rim, v1 - rim, top, 0, 0, 16, 2, 2, 12);
        tiledFront(icon, u1 - rim, v0 + rim, u1, v1 - rim, top, far, 0, 16, 2, 2, 12);

        // Внутри каймы: верхний и нижний брусья — во всю ширину, боковые — между ними
        tiledFront(icon, u0 + rim, v1 - bw, u1 - rim, v1 - rim, top, 2, 2, 12, 2, 2, 12);
        tiledFront(icon, u0 + rim, v0 + rim, u1 - rim, v0 + bw, top, 2, 2, 12, 2, 2, 12);
        sideBar(icon, u0 + rim, v0 + bw, u0 + bw, v1 - bw, top);
        sideBar(icon, u1 - bw, v0 + bw, u1 - rim, v1 - bw, top);

        // Внутренние торцы брусьев — ступенька от картинки до лицевой стороны рамки
        double ib0 = u0 + bw, ib1 = u1 - bw, jb0 = v0 + bw, jb1 = v1 - bw;
        if (ib1 > ib0 && jb1 > jb0) {
            double rows = (top - base) * 16;
            alongU(icon, ib0, ib1, jb1, base, top, 6, rows, -0.05);
            alongU(icon, ib0, ib1, jb0, base, top, 6, rows, 0.05);
            alongV(icon, jb0, jb1, ib0, base, top, rows, false, false, 0.05);
            alongV(icon, jb0, jb1, ib1, base, top, rows, true, false, -0.05);
        }
    }

    /** Обычное стекло мода (ванильная текстура стекла) в прямоугольнике, без повторов: по углам — углы текстуры 5x5 пикселей (с бликами), между ними — кайма в пиксель из пикселя посередине края текстуры, растянутого вдоль; середина залита центральным пикселем (прозрачным). Пиксель текстуры — 1/16 блока. */
    private void glass(Skin icon, double u0, double v0, double u1, double v1, double d) {
        double c = Math.min(5 * PX, Math.min((u1 - u0) / 2, (v1 - v0) / 2)), cp = c * 16, far = 16 - cp;
        double rim = Math.min(PX, c), rp = rim * 16;
        // Углы
        front(icon, u0, v1 - c, u0 + c, v1, d, 0, 0, cp, cp);
        front(icon, u1 - c, v1 - c, u1, v1, d, far, 0, 16, cp);
        front(icon, u0, v0, u0 + c, v0 + c, d, 0, far, cp, 16);
        front(icon, u1 - c, v0, u1, v0 + c, d, far, far, 16, 16);
        // Кайма между углами: один столбец (строка) пикселей края текстуры, растянутый вдоль
        front(icon, u0 + c, v1 - rim, u1 - c, v1, d, 8.25, 0, 8.75, rp);
        front(icon, u0 + c, v0, u1 - c, v0 + rim, d, 8.25, 16 - rp, 8.75, 16);
        front(icon, u0, v0 + c, u0 + rim, v1 - c, d, 0, 8.25, rp, 8.75);
        front(icon, u1 - rim, v0 + c, u1, v1 - c, d, 16 - rp, 8.25, 16, 8.75);
        // Середина — центральный пиксель текстуры: полосы у каймы между углами и прямоугольник внутри
        front(icon, u0 + c, v1 - c, u1 - c, v1 - rim, d, 8.25, 8.25, 8.75, 8.75);
        front(icon, u0 + c, v0 + rim, u1 - c, v0 + c, d, 8.25, 8.25, 8.75, 8.75);
        front(icon, u0 + rim, v0 + c, u0 + c, v1 - c, d, 8.25, 8.25, 8.75, 8.75);
        front(icon, u1 - c, v0 + c, u1 - rim, v1 - c, d, 8.25, 8.25, 8.75, 8.75);
        front(icon, u0 + c, v0 + c, u1 - c, v1 - c, d, 8.25, 8.25, 8.75, 8.75);
    }

    /** Блок в прямоугольнике, как соединённые блоки (стекло с соединяющейся текстурой): кайма — крайние пиксели текстуры, только по краю прямоугольника; внутри повторяется середина текстуры без каймы (пиксели 1..15). Отсчёт — от левого верхнего угла прямоугольника, поэтому швов и сдвигов нет при любом размере, в том числе не кратном блоку. */
    private void connected(Skin icon, double u0, double v0, double u1, double v1, double d) {
        double rim = Math.min(PX, Math.min((u1 - u0) / 2, (v1 - v0) / 2));
        double px = rim * 16, far = 16 - px;
        // Углы
        front(icon, u0, v1 - rim, u0 + rim, v1, d, 0, 0, px, px);
        front(icon, u1 - rim, v1 - rim, u1, v1, d, far, 0, 16, px);
        front(icon, u0, v0, u0 + rim, v0 + rim, d, 0, far, px, 16);
        front(icon, u1 - rim, v0, u1, v0 + rim, d, far, far, 16, 16);
        // Края
        tiledFront(icon, u0 + rim, v1 - rim, u1 - rim, v1, d, 1, 1, 14, 0, 0, 16);
        tiledFront(icon, u0 + rim, v0, u1 - rim, v0 + rim, d, 1, 1, 14, far, 0, 16);
        tiledFront(icon, u0, v0 + rim, u0 + rim, v1 - rim, d, 0, 0, 16, 1, 1, 14);
        tiledFront(icon, u1 - rim, v0 + rim, u1, v1 - rim, d, far, 0, 16, 1, 1, 14);
        // Середина
        tiledFront(icon, u0 + rim, v0 + rim, u1 - rim, v1 - rim, d, 1, 1, 14, 1, 1, 14);
    }

    /** Лицевой прямоугольник (плоскость d), текстура — пиксели (pu0, pv0)-(pu1, pv1) спрайта. */
    private void front(Skin icon, double u0, double v0, double u1, double v1, double d,
                       double pu0, double pv0, double pu1, double pv1) {
        light((u0 + u1) / 2, (v0 + v1) / 2, d + 0.05, shadeFront);
        double ia = icon.u(pu0), ib = icon.u(pu1);
        double ic = icon.v(pv1), ie = icon.v(pv0);
        vertex(u0, v0, d, ia, ic);
        vertex(u1, v0, d, ib, ic);
        vertex(u1, v1, d, ib, ie);
        vertex(u0, v1, d, ia, ie);
    }

    /** Лицевой прямоугольник с повторяющейся текстурой: вправо от u0 — пиксели спрайта с tu, повтор [su, su + nu); вниз от v1 — с tv, повтор [sv, sv + nv). На границах повторов прямоугольник режется, чтобы не выйти за спрайт. */
    private void tiledFront(Skin icon, double u0, double v0, double u1, double v1, double d,
                            double tu, double su, double nu, double tv, double sv, double nv) {
        double a = u0;
        for (double ta = wrap(tu, su, nu); a < u1 - 1e-6; ta = su) {
            double bu = Math.min(u1, a + (su + nu - ta) / 16);
            double e = v1;
            for (double te = wrap(tv, sv, nv); e > v0 + 1e-6; te = sv) {
                double c = Math.max(v0, e - (sv + nv - te) / 16);
                front(icon, a, c, bu, e, d, ta, te, ta + (bu - a) * 16, te + (e - c) * 16);
                e = c;
            }
            a = bu;
        }
    }

    /** Боковой брус багета внутри каймы: середина текстуры (пиксели 2..14) с повтором, повёрнутая на четверть оборота — её строки (волокна) идут вдоль бруса, сверху вниз. */
    private void sideBar(Skin icon, double u0, double v0, double u1, double v1, double d) {
        for (double e = v1; e > v0 + 1e-6; ) {
            double c = Math.max(v0, e - TILE);
            for (double a = u0; a < u1 - 1e-6; ) {
                double bu = Math.min(u1, a + TILE);
                light((a + bu) / 2, (c + e) / 2, d + 0.05, shadeFront);
                double x0 = icon.u(2), x1 = icon.u(2 + (e - c) * 16);
                double y0 = icon.v(2), y1 = icon.v(2 + (bu - a) * 16);
                vertex(a, c, d, x1, y0);
                vertex(bu, c, d, x1, y1);
                vertex(bu, e, d, x0, y1);
                vertex(a, e, d, x0, y0);
                a = bu;
            }
            e = c;
        }
    }

    /** Пиксель t, приведённый в повтор [start, start + size). */
    private static double wrap(double t, double start, double size) {
        double rest = ((t - start) % size + size) % size;
        return start + (size - rest < 1e-6 ? 0 : rest);
    }

    /** Горизонтальный торец (плоскость v = const) вдоль u, повтор текстуры по 12 пикселей. */
    private void alongU(Skin icon, double u0, double u1, double v, double d0, double d1,
                        double row, double rows, double dv) {
        for (double s = u0; s < u1 - 1e-6; s += TILE) {
            double e = Math.min(s + TILE, u1);
            light((s + e) / 2, v + dv, (d0 + d1) / 2, dv > 0 ? shadeUp : shadeDown);
            double ia = icon.u(2), ib = icon.u(2 + (e - s) * 16);
            double ic = icon.v(row), ie = icon.v(row + rows);
            vertex(s, v, d0, ia, ic);
            vertex(e, v, d0, ib, ic);
            vertex(e, v, d1, ib, ie);
            vertex(s, v, d1, ia, ie);
        }
    }

    /** Вертикальный торец (плоскость u = const) вдоль v. Текстура стоит как на лицевой стороне — верхом вверх: у наружного торца (fromTop) верхний блок берёт её верх (у травы — зелёная кайма), ниже — и у внутренних целиком — повторяется середина, как у лицевых брусьев. Поперёк — cols столбцов у края текстуры (left — левого), чтобы угол продолжал лицевую сторону без шва. */
    private void alongV(Skin icon, double v0, double v1, double u, double d0, double d1,
                        double cols, boolean left, boolean fromTop, double du) {
        double outer = left ? 0 : 16, inner = left ? cols : 16 - cols; // у лица (d1) — крайний столбец
        boolean first = fromTop;
        for (double s = v1; s > v0 + 1e-6; first = false) {
            double e = Math.max(s - (first ? 1 : TILE), v0);
            double t0 = first ? 0 : 2, t1 = t0 + (s - e) * 16;
            light(u + du, (s + e) / 2, (d0 + d1) / 2, du > 0 ? shadeRight : shadeLeft);
            double ia = icon.u(inner), ib = icon.u(outer);
            double ic = icon.v(t0), ie = icon.v(t1);
            vertex(u, s, d0, ia, ic);
            vertex(u, e, d0, ia, ie);
            vertex(u, e, d1, ib, ie);
            vertex(u, s, d1, ib, ic);
            s = e;
        }
    }

    // --------------------------------------------------------------------- Вершины и свет

    private void vertex(double u, double v, double d, double tu, double tv) {
        double[] p = CanvasGeometry.toBlock(facing, rotation, u, v, d);
        emit(p[0], p[1], p[2], tu, tv);
    }

    /** Затенение грани, которая смотрит по оси (nu, nv, nd) координат стены, — как у грани ванильного блока, смотрящей в ту же сторону света: вверх 1, север и юг 0.8, запад и восток 0.6, вниз 0.5. Иначе картина на стене была бы ярче соседних блоков. */
    private float shade(int nu, int nv, int nd) {
        double[] a = CanvasGeometry.toBlock(facing, rotation, 0, 0, 0), b = CanvasGeometry.toBlock(facing, rotation, nu, nv, nd);
        double x = b[0] - a[0], y = b[1] - a[1];
        return y > 0.5 ? 1f : y < -0.5 ? 0.5f : Math.abs(x) > 0.5 ? 0.6f : 0.8f;
    }

    /** Освещение клетки, в которой лежит точка (u, v, d), и затенение грани shade (см. shade). */
    private void light(double u, double v, double d, float shade) {
        double[] p = CanvasGeometry.toBlock(facing, rotation, u, v, d);
        int brightness = lightAt(floor(ox + p[0]), floor(oy + p[1]), floor(oz + p[2]));
        if (brightness == 0) brightness = lightAt(fx, fy, fz);
        light = glowing(brightness);
        r = shade * tintR;
        g = shade * tintG;
        b = shade * tintB;
    }

    /** Светящаяся картина не темнее своего свечения: блочный свет не ниже него, как у светящихся блоков (небесный — как есть). */
    private int glowing(int packed) {
        return (packed & 0xFFFF) < glow << 4 ? (packed & 0xFFFF0000) | glow << 4 : packed;
    }

    private void setTint(float r, float g, float b) {
        tintR = r;
        tintG = g;
        tintB = b;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
