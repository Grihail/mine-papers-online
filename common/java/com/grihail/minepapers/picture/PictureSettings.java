package com.grihail.minepapers.picture;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.grihail.minepapers.network.SharedImage;

/** Место и настройки картины — всё, кроме материалов (в них лежат предметы, а они у каждой версии свои). Версия наследует отсюда PictureFrame и добавляет материалы; NBT читается и пишется через адаптер Tag. Место: (x, y, z) — клетка "рамки", от левого нижнего угла которой отсчитывается холст; facing — сторона (0..5), куда смотрит картина. */
public class PictureSettings {

    public static final int SOURCE_LOCAL = 0;
    public static final int SOURCE_YANDEX = 1;
    public static final int SOURCE_FOLDER = 2;
    /** Одна картинка по прямой ссылке (http/https). */
    public static final int SOURCE_URL = 3;
    public static final int SOURCE_COUNT = 4;

    /** Режимы вписывания картинки в холст — как CSS object-fit. */
    public static final int FIT_FILL = 0;
    public static final int FIT_CONTAIN = 1;
    public static final int FIT_COVER = 2;
    public static final int FIT_NONE = 3;
    public static final int FIT_SCALE_DOWN = 4;
    public static final int FIT_COUNT = 5;

    /** Что светится у светящейся картины (материал в слоте свечения): только картинка с холстом (по умолчанию и у картин прежних версий), только рамка или всё. */
    public static final int GLOW_PICTURE = 0, GLOW_FRAME = 1, GLOW_ALL = 2, GLOW_PART_COUNT = 3;

    /** Стилизация цветов прежних версий (до 1.5.0): исходные цвета или палитра карт без дизеринга, с полным и с мягким. Теперь вместо неё палитра карт или число цветов и сила дизеринга (mapPalette, colors, dither); старые картины и конфиги переводятся в них (legacyDither), а в конфиг рядом пишется ближайший старый стиль (legacyStyle). */
    public static final int STYLE_ORIGINAL = 0;
    public static final int STYLE_MAP = 1;
    public static final int STYLE_MAP_DITHER = 2;
    public static final int STYLE_MAP_SOFT_DITHER = 3;

    /** Число цветов — ступеней яркости у каждого канала (постеризация): MAX_COLORS почти не отличается от исходника. Дизеринг — в процентах. */
    public static final int MIN_COLORS = 2, MAX_COLORS = 25, MAX_DITHER = 100;
    /** Сила мягкого дизеринга старого стиля. */
    private static final int LEGACY_SOFT_DITHER = 45;
    /** Дизеринг: диффузия ошибки (Флойд - Стейнберг: плавно, точки вразброс) или упорядоченный (матрица Байера 4x4: точки ровной сеткой). */
    public static final int DITHER_DIFFUSION = 0, DITHER_ORDERED = 1, DITHER_MODE_COUNT = 2;

    /** Вид картины — сочетание рамки (FRAME_*) и холста (CANVAS_*), см. getFrameShape и getCanvasKind. Первые четыре — виды прежних версий, дальше — новые сочетания. */
    public static final int MODE_PANEL = 0;     // холст-панель, торцы обшиты рамкой
    public static final int MODE_REALISTIC = 1; // настоящая рамка: заходит на картину и выступает над ней
    public static final int MODE_DECAL = 2;     // граффити: без рамки, вплотную к стене
    public static final int MODE_PLATE = 3;     // пластина: сама картинка толщиной в пиксель, торцы — её крайние пиксели
    public static final int LOOK_COUNT = 9;

    /** Рамка: нет, обшивка торцов холста, багет (заходит на картину и выступает над ней). */
    public static final int FRAME_NONE = 0, FRAME_EDGES = 1, FRAME_MOLDING = 2;
    /** Холст: нет (картинка прямо на стене), из блока материала, сама картинка толщиной в пиксель. */
    public static final int CANVAS_NONE = 0, CANVAS_BLOCK = 1, CANVAS_PICTURE = 2, CANVAS_COUNT = 3;
    /** Рамка и холст каждого вида (по номеру вида). */
    private static final int[] LOOK_FRAME = { FRAME_EDGES, FRAME_MOLDING, FRAME_NONE, FRAME_NONE,
        FRAME_NONE, FRAME_MOLDING, FRAME_EDGES, FRAME_MOLDING, FRAME_EDGES };
    private static final int[] LOOK_CANVAS = { CANVAS_BLOCK, CANVAS_BLOCK, CANVAS_NONE, CANVAS_PICTURE,
        CANVAS_BLOCK, CANVAS_NONE, CANVAS_PICTURE, CANVAS_PICTURE, CANVAS_NONE };
    /** Ближайший вид прежних версий (для конфига, который вставят в версию без новых видов). */
    private static final int[] LOOK_CLASSIC = { MODE_PANEL, MODE_REALISTIC, MODE_DECAL, MODE_PLATE,
        MODE_PANEL, MODE_REALISTIC, MODE_PANEL, MODE_REALISTIC, MODE_DECAL };

    public static final float PIXEL = 1f / 16f;
    public static final float MIN_SIZE_BLOCKS = PIXEL;
    public static final float MAX_SIZE_BLOCKS = 64f;
    public static final int MIN_PPB = 1;
    public static final int MAX_PPB = 256;
    public static final int MAX_TITLE = 64;
    /** Ширина багета в пикселях: по умолчанию (и в картинах прежних версий) 2, больше половины холста не бывает. */
    public static final int DEFAULT_MOLDING = 2, MAX_MOLDING = (int) (MAX_SIZE_BLOCKS * 16 / 2);
    /** Сколько картинок из локальной папки можно выложить на сервер для одной рамки. */
    public static final int MAX_FILES = 256;
    public static final byte[] NO_FILES = new byte[0];
    /** Насколько далеко от холста можно открыть настройки картины (см. editReach). */
    public static final double EDIT_DISTANCE = 10.0;

    // ---------- Место ----------

    public int x, y, z;
    /** Сторона (0..5, как у граней блока), куда смотрит картина: 0 — с потолка вниз, 1 — с пола вверх, 2..5 — со стен. */
    public int facing = 3;
    /** На полу и потолке: куда смотрел игрок при установке (0 — юг, 1 — запад, 2 — север, 3 — восток), там верх картинки. */
    public int rotation;
    /** Где задняя сторона картины относительно границы клетки рамки, в блоках вдоль нормали (0 или меньше): картина лежит ровно на грани, по которой кликнули, — на полублоке, ковре, боковине забора. */
    public float surface;

    // ---------- Настройки ----------

    public int source = SOURCE_LOCAL;
    /** Картинки локального источника, выложенные на сервер: подряд идущие SHA-1 (по 20 байт). Их видят все игроки; пусто — файлы ещё не отправлены, и картинку видит только тот, у кого они есть. */
    public byte[] files = NO_FILES;
    private byte[] keyFiles;
    /** Рисунок кистью поверх картины (редактор рисунка): SHA-1 документа (.mpd, его правит редактор) и SHA-1 запечённой картинки (её видят все), по 20 байт; пусто — рисунка нет. Файлы лежат на сервере, как выложенные картинки. Меняет только сервер (PacketSaveDrawing), в конфиг JSON и общие настройки пазла не попадает. */
    public byte[] drawing = NO_FILES;
    private String filesKey;
    /** Имя файла или подпапки внутри config/minepapers */
    public String localPath = "";
    /** Ссылка на публичную папку Яндекс Диска */
    public String yandexUrl = "";
    /** Абсолютный путь к папке (или файлу) на компьютере игрока */
    public String folderPath = "";
    /** Прямая ссылка на картинку */
    public String imageUrl = "";
    /** Интервал слайдшоу в секундах */
    public int interval = 10;
    /** Слайды меняются не по интервалу, а сигналом редстоуна: каждый новый сигнал — следующая картинка (сигналы ловит сущность картины версии). */
    public boolean redstone;
    /** Сколько сигналов редстоуна получила картина — номер слайда в режиме redstone. Считает сервер, хранит сущность картины (не в настройках: предмет и копии его не уносят), клиентам приходит отдельно от настроек. */
    public int redstoneStep;
    /** Картинки папки показываются по очереди, в порядке списка (по именам файлов), а не в случайном порядке. */
    public boolean sequential;

    /** Ширина и высота холста (и хитбокса): в блоках или в пикселях (1/16 блока). */
    public float width = 1f;
    public float height = 1f;
    public boolean sizeInPixels = false;

    /** Смещение левого нижнего угла холста от левого нижнего угла клетки рамки: вправо и вверх */
    public float offsetX = 0f;
    public float offsetY = 0f;
    public boolean offsetInPixels = false;

    /** Внутренний отступ картинки от краёв холста (со всех сторон): в блоках или в пикселях. */
    public float padding = 0f;
    public boolean paddingInPixels = true;

    /** Масштаб картинки: больше нуля — крупнее, меньше — мельче (область вписывания раздвигается или сжимается на столько с каждой стороны). Всё, что выходит за отступ, обрезается. В блоках или в пикселях. */
    public float zoom = 0f;
    public boolean zoomInPixels = true;

    /** Сдвиг картинки внутри области вписывания (её задают размер, смещение и отступ — за неё картинка не выходит): вправо и вверх. В блоках или в пикселях. */
    public float imageX = 0f;
    public float imageY = 0f;
    public boolean imageInPixels = true;

    /** Заголовок и описание картины (вкладка "Описание"), видны в подсказке предмета. */
    public String title = "";
    public String description = "";

    /** Владелец заприваченной картины (null — картину может менять любой) и его ник — для подсказок. Меняет только сервер (PacketSaveFrame), в конфиг JSON не попадает. */
    public UUID owner;
    public String ownerName = "";

    /** Кто подписал картину (null — никто) и его ник. Подпись ставится один раз и навсегда, только на картину без привата. Меняет только сервер (PacketSaveFrame), в конфиг JSON не попадает. */
    public UUID signer;
    public String signerName = "";

    /** Пометка NSFW (18+): игроки, у которых в конфиге hideNsfw, вместо картинки видят пустой холст. Ставит и снимает любой, кто может менять картину. */
    public boolean nsfw;

    public boolean isLocked() {
        return owner != null;
    }

    public boolean isSigned() {
        return signer != null;
    }

    /** Может ли игрок менять настройки и материалы картины. */
    public boolean mayEdit(UUID player) {
        return owner == null || owner.equals(player);
    }

    /** Размер рисунка в байтах: два SHA-1. */
    public static final int DRAWING_BYTES = 2 * SharedImage.HASH_BYTES;

    public boolean hasDrawing() {
        return drawing.length == DRAWING_BYTES;
    }

    /** SHA-1 документа рисунка в hex (null — рисунка нет). */
    public String getDrawingDocHex() {
        return hasDrawing() ? SharedImage.hex(drawing, 0, SharedImage.HASH_BYTES) : null;
    }

    /** SHA-1 запечённой картинки рисунка в hex (null — рисунка нет). */
    public String getDrawingBakedHex() {
        return hasDrawing() ? SharedImage.hex(drawing, SharedImage.HASH_BYTES, SharedImage.HASH_BYTES) : null;
    }

    /** Сервер только что прочитал настройки от клиента игрока player (PacketSaveFrame) — возвращает то, что клиент сам менять не может: список картинок на сервере (его меняет только сервер, PacketOfferFiles), рисунок (PacketSaveDrawing) и владельца. Владельца клиент только просит: замок закрыт — картина становится его (если ничья), открыт — снова ничья; чужое имя подставить нельзя. Подпись тоже только просит: её ставит сервер, если картину ещё никто не подписал и привата на ней не было. Параметры — значения до чтения. */
    public void keepServerFields(String origin, byte[] files, byte[] drawing, UUID owner, String ownerName, UUID signer,
                                 String signerName, UUID player, String playerName) {
        this.files = origin != null && origin.equals(getOriginKey()) ? files : NO_FILES;
        this.drawing = drawing;
        boolean sign = this.signer != null;
        this.signer = signer;
        this.signerName = signerName;
        if (sign && signer == null && owner == null) {
            this.signer = player;
            this.signerName = playerName;
        }
        boolean lock = this.owner != null;
        this.owner = owner;
        this.ownerName = ownerName;
        if (lock && owner == null) {
            this.owner = player;
            this.ownerName = playerName;
        } else if (!lock) {
            this.owner = null; // сюда доходит только владелец или когда картина ничья
            this.ownerName = "";
        }
    }

    /** Как картинка вписывается в холст (масштабирование всегда от центра) */
    public int fitMode = FIT_COVER;
    /** Что светится (GLOW_*). */
    public int glowPart = GLOW_PICTURE;
    /** Разрешение стилизации: пикселей картинки на один блок (128 = как карта, 16 = как ванильная картина) */
    public int pixelsPerBlock = 128;
    /** Резкие пиксели: без полупрозрачности — пиксель либо виден целиком, либо прозрачен (как на картах), поэтому края картинки с прозрачным фоном не размываются по стене. */
    public boolean sharpPixels = true;
    /** Палитра карт: только цвета, которые бывают на картах этой версии игры (вместо числа цветов colors); дизеринг действует и на неё. */
    public boolean mapPalette;
    /** Число цветов (MIN_COLORS..MAX_COLORS) и сила дизеринга в процентах. */
    public int colors = MAX_COLORS;
    public int dither = MAX_DITHER;
    /** Вид дизеринга (DITHER_*). */
    public int ditherMode = DITHER_DIFFUSION;
    /** Вид (сочетание рамки и холста); новая картина — с багетом шириной DEFAULT_MOLDING на холсте из блока. */
    public int mode = MODE_REALISTIC;
    /** Ширина багета в пикселях (у видов с багетом). */
    public int moldingWidth = DEFAULT_MOLDING;
    /** Стеклянная панель поверх картины (вкладка "Рамка", строка стекла): по умолчанию — ванильное стекло, в слот стекла можно положить любой блок. */
    public boolean glass;

    /** Номер группы пазла (PuzzleGroup): 0 — нет. Номер общий — к группе может подключиться любой, вписав его; у заприваченной картины — только среди картин её владельца. Картины одной группы на одной стене показывают одну общую картинку, вписанную в их общий прямоугольник, — каждая свой кусок; настройки картинки у них общие (copyPuzzleSettings). */
    public int puzzle;

    /** Клиентский кэш последнего нарисованного варианта картинки (см. client.RenderPicture). На сервере не используется. */
    public Object clientRenderState;
    /** Клиентский кэш последней показанной текстуры рисунка (см. client.PictureMesh.drawingVariant): пока готовится новый рисунок, виден прежний. На сервере не используется. */
    public Object clientDrawingState;
    /** Группа пазла, в которую на клиенте собралась эта картина (PuzzleGroup), или null — картина сама по себе. На сервере не используется. */
    public PuzzleGroup clientPuzzle;

    /** Сторона (0..5), в которую смотрит картина. */
    public int getFacing() {
        return facing;
    }

    public int getRotation() {
        return rotation & 3;
    }

    /** Настройки, общие у всей группы пазла, — из картины from: источник и слайдшоу, отступ, масштаб, сдвиг и вписывание картинки, стиль, вид рамки и холста, стекло, свечение, пометка 18+. Размер и смещение холста (место куска), заголовок, описание, замок, подпись и материалы у каждой картины свои. */
    public void copyPuzzleSettings(PictureSettings from) {
        source = from.source;
        files = from.files;
        localPath = from.localPath;
        yandexUrl = from.yandexUrl;
        folderPath = from.folderPath;
        imageUrl = from.imageUrl;
        interval = from.interval;
        redstone = from.redstone;
        sequential = from.sequential;
        padding = from.padding;
        paddingInPixels = from.paddingInPixels;
        zoom = from.zoom;
        zoomInPixels = from.zoomInPixels;
        imageX = from.imageX;
        imageY = from.imageY;
        imageInPixels = from.imageInPixels;
        fitMode = from.fitMode;
        glowPart = from.glowPart;
        pixelsPerBlock = from.pixelsPerBlock;
        sharpPixels = from.sharpPixels;
        mapPalette = from.mapPalette;
        colors = from.colors;
        dither = from.dither;
        ditherMode = from.ditherMode;
        mode = from.mode;
        moldingWidth = from.moldingWidth;
        glass = from.glass;
        nsfw = from.nsfw;
    }

    /** Номер текущего слайда: по таймеру — от времени мира в тиках и интервала, в режиме редстоуна — сколько сигналов получила картина. */
    public long slideSlot(long worldTime) {
        return redstone ? redstoneStep : worldTime / (Math.max(1, interval) * 20L);
    }

    /** Своё зерно случайного порядка слайдшоу у каждой рамки (одинаковое у всех игроков). */
    public long getSlideSeed() {
        return x * 73856093L ^ y * 19349663L ^ z * 83492791L;
    }

    /** Ключ источника картинок, по которому клиент кэширует загруженные изображения. */
    public String getSourceKey() {
        if (hasSharedFiles()) {
            if (keyFiles != files) {
                filesKey = "shared:" + SharedImage.hex(files);
                keyFiles = files;
            }
            return filesKey;
        }
        return getOriginKey();
    }

    /** Источник, как его задал игрок (путь на его компьютере или ссылка) — без учёта копий на сервере. */
    public String getOriginKey() {
        return makeSourceKey(source, localPath, yandexUrl, folderPath, imageUrl);
    }

    public boolean hasSharedFiles() {
        return !isNetworkSource() && files.length > 0;
    }

    /** Картинки из интернета (Яндекс Диск, прямая ссылка): каждый игрок скачивает их сам, выкладывать на сервер не нужно. */
    public boolean isNetworkSource() {
        return source == SOURCE_YANDEX || source == SOURCE_URL;
    }

    public static String makeSourceKey(int source, String localPath, String yandexUrl, String folderPath, String imageUrl) {
        switch (source) {
            case SOURCE_YANDEX:
                return yandexUrl.trim().isEmpty() ? null : "yandex:" + yandexUrl.trim();
            case SOURCE_FOLDER:
                return folderPath.trim().isEmpty() ? null : "folder:" + folderPath.trim();
            case SOURCE_URL:
                return imageUrl.trim().isEmpty() ? null : "url:" + imageUrl.trim();
            default:
                return localPath.trim().isEmpty() ? null : "local:" + localPath.trim();
        }
    }

    /** Путь или ссылка текущего источника (для подсказки предмета). */
    public String getSourcePath() {
        switch (source) {
            case SOURCE_YANDEX: return yandexUrl;
            case SOURCE_FOLDER: return folderPath;
            case SOURCE_URL: return imageUrl;
            default: return localPath;
        }
    }

    public float getWidthBlocks() {
        return sizeInPixels ? width / 16f : width;
    }

    public float getHeightBlocks() {
        return sizeInPixels ? height / 16f : height;
    }

    public float getOffsetXBlocks() {
        return offsetInPixels ? offsetX / 16f : offsetX;
    }

    public float getOffsetYBlocks() {
        return offsetInPixels ? offsetY / 16f : offsetY;
    }

    /** Отступ в блоках; картинке остаётся хотя бы пиксель холста. */
    public float getPaddingBlocks() {
        return getPaddingBlocks(getWidthBlocks(), getHeightBlocks());
    }

    /** Отступ для холста w x h блоков (у пазла — общего прямоугольника группы). */
    public float getPaddingBlocks(double w, double h) {
        float p = paddingInPixels ? padding / 16f : padding;
        float max = (float) (Math.min(w, h) - PIXEL) / 2;
        return Math.max(0, Math.min(p, max));
    }

    /** Сдвиг картинки в блоках (см. imageX). */
    public float getImageXBlocks() {
        return imageInPixels ? imageX / 16f : imageX;
    }

    public float getImageYBlocks() {
        return imageInPixels ? imageY / 16f : imageY;
    }

    /** Масштаб в блоках (см. zoom); уменьшить картинку можно только так, чтобы от неё остался хотя бы пиксель — как и с отступом. */
    public float getZoomBlocks() {
        return getZoomBlocks(getWidthBlocks(), getHeightBlocks());
    }

    /** Масштаб для холста w x h блоков (у пазла — общего прямоугольника группы). */
    public float getZoomBlocks(double w, double h) {
        float z = zoomInPixels ? zoom / 16f : zoom;
        float inner = (float) Math.min(w, h) - 2 * getPaddingBlocks(w, h);
        return Math.max(z, (PIXEL - inner) / 2);
    }

    /** С какого расстояния (в блоках) от центра картины игрок может открыть её настройки или сломать её: EDIT_DISTANCE от любой точки холста, поэтому к нему добавляется полудиагональ холста. Расстояние до центра версия считает ванильным расстоянием до сущности — его поправляют моды, которые переносят картину в свои координаты (движущиеся конструкции). */
    public double editReach() {
        double w = getWidthBlocks(), h = getHeightBlocks(), d = getDepth();
        return EDIT_DISTANCE + Math.sqrt(w * w + h * h + d * d) / 2;
    }

    /** Толщина картины от стены (и её хитбокса). */
    public float getDepth() {
        if (getFrameShape() == FRAME_MOLDING) return 2 * PIXEL;
        return getCanvasKind() == CANVAS_NONE && getFrameShape() == FRAME_NONE ? PIXEL / 2 : PIXEL;
    }

    /** Ширина брусьев багета в блоках. */
    public float getMoldingBlocks() {
        return moldingWidth / 16f;
    }

    public int getFrameShape() {
        return LOOK_FRAME[mode];
    }

    public int getCanvasKind() {
        return LOOK_CANVAS[mode];
    }

    /** Вид из рамки и холста. */
    public static int look(int frameShape, int canvasKind) {
        for (int i = 0; i < LOOK_COUNT; i++) {
            if (LOOK_FRAME[i] == frameShape && LOOK_CANVAS[i] == canvasKind) return i;
        }
        return MODE_PANEL;
    }

    public static int frameShapeOf(int look) {
        return LOOK_FRAME[look];
    }

    public static int canvasKindOf(int look) {
        return LOOK_CANVAS[look];
    }

    public static int classicLook(int look) {
        return LOOK_CLASSIC[look];
    }

    /** Колёсико над ползунком пикселей на блок: к соседней степени двойки (со 100 вверх — 128, вниз — 64); перетаскивание мышью идёт с шагом 1. */
    public static int ppbWheel(int ppb, int dir) {
        int p = dir > 0 ? Integer.highestOneBit(ppb) << 1 : Integer.highestOneBit(Math.max(1, ppb - 1));
        return Math.max(MIN_PPB, Math.min(MAX_PPB, p));
    }

    /** Сила дизеринга вместо старого стиля (палитра карт — все стили, кроме исходных цветов). */
    public static int legacyDither(int style) {
        if (style == STYLE_MAP) return 0;
        return style == STYLE_MAP_SOFT_DITHER ? LEGACY_SOFT_DITHER : MAX_DITHER;
    }

    /** Ближайший старый стиль — для конфига, который вставят в прежнюю версию мода. */
    public static int legacyStyle(boolean mapPalette, int dither) {
        if (!mapPalette) return STYLE_ORIGINAL;
        if (dither == 0) return STYLE_MAP;
        return dither * 4 >= MAX_DITHER * 3 ? STYLE_MAP_DITHER : STYLE_MAP_SOFT_DITHER;
    }

    /** Светится ли рамка (если картина вообще светится). */
    public boolean glowsFrame() {
        return glowPart != GLOW_PICTURE;
    }

    /** Светятся ли картинка и холст (если картина вообще светится). */
    public boolean glowsPicture() {
        return glowPart != GLOW_FRAME;
    }

    /** Нужен ли этому виду блок рамки. */
    public boolean usesBorder() {
        return getFrameShape() != FRAME_NONE;
    }

    /** Нужен ли этому виду блок холста. */
    public boolean usesCanvas() {
        return getCanvasKind() == CANVAS_BLOCK;
    }

    /** Нужен ли блок стекла: стекло включено. */
    public boolean usesGlass() {
        return glass;
    }

    // ---------- NBT ----------

    /** NBT-тег глазами общего кода: у каждой версии свой класс тега, версия оборачивает его в этот адаптер. Отсутствующий ключ читается как 0, "" или пустой массив — как в ванильных тегах. */
    public interface Tag {
        boolean contains(String key);
        /** Любое число тега (byte, short, int) — как int. */
        int getInt(String key);
        float getFloat(String key);
        String getString(String key);
        byte[] getByteArray(String key);
        /** null — ключа нет или он испорчен. Формат записи у версий разный: до 1.13 — строка, после — массив чисел. */
        UUID getUuid(String key);

        void putInt(String key, int value);
        void putFloat(String key, float value);
        void putString(String key, String value);
        void putByteArray(String key, byte[] value);
        void putUuid(String key, UUID value);
    }

    public void writePlacement(Tag tag) {
        tag.putInt("FX", x);
        tag.putInt("FY", y);
        tag.putInt("FZ", z);
        tag.putInt("Facing", getFacing());
        tag.putInt("Rot", getRotation());
        tag.putFloat("Surface", surface);
    }

    public void readPlacement(Tag tag) {
        x = tag.getInt("FX");
        y = tag.getInt("FY");
        z = tag.getInt("FZ");
        facing = tag.getInt("Facing");
        rotation = tag.getInt("Rot");
        surface = tag.getFloat("Surface");
    }

    /** Настройки без материалов (их пишет версия). */
    public void writeSettings(Tag tag) {
        tag.putInt("Src", source);
        tag.putString("Local", localPath);
        tag.putString("Url", yandexUrl);
        tag.putString("Folder", folderPath);
        tag.putString("ImageUrl", imageUrl);
        tag.putInt("Interval", interval);
        if (redstone) tag.putInt("Redstone", 1);
        if (sequential) tag.putInt("Sequential", 1);
        tag.putFloat("W", width);
        tag.putFloat("H", height);
        tag.putInt("SizePx", sizeInPixels ? 1 : 0);
        tag.putFloat("OX", offsetX);
        tag.putFloat("OY", offsetY);
        tag.putInt("PosPx", offsetInPixels ? 1 : 0);
        tag.putFloat("Pad", padding);
        tag.putInt("PadPx", paddingInPixels ? 1 : 0);
        tag.putFloat("Zoom", zoom);
        tag.putInt("ZoomPx", zoomInPixels ? 1 : 0);
        tag.putFloat("IX", imageX);
        tag.putFloat("IY", imageY);
        tag.putInt("ImagePx", imageInPixels ? 1 : 0);
        if (!title.isEmpty()) tag.putString("Title", title);
        if (!description.isEmpty()) tag.putString("Desc", description);
        if (owner != null) {
            tag.putUuid("Owner", owner);
            tag.putString("OwnerName", ownerName);
        }
        if (signer != null) {
            tag.putUuid("Signer", signer);
            tag.putString("SignerName", signerName);
        }
        if (nsfw) tag.putInt("Nsfw", 1);
        if (puzzle != 0) tag.putInt("Puzzle", puzzle);
        if (glass) tag.putInt("Glazed", 1);
        tag.putInt("Fit", fitMode);
        if (glowPart != GLOW_PICTURE) tag.putInt("GlowPart", glowPart);
        tag.putInt("PPB", pixelsPerBlock);
        tag.putInt("Sharp", sharpPixels ? 1 : 0);
        tag.putInt("MapPalette", mapPalette ? 1 : 0);
        tag.putInt("Colors", colors);
        tag.putInt("Dither", dither);
        tag.putInt("DitherMode", ditherMode);
        tag.putInt("Mode", mode);
        tag.putInt("Molding", moldingWidth);
        if (files.length > 0) tag.putByteArray("Files", files);
        if (hasDrawing()) tag.putByteArray("Drawing", drawing);
    }

    /** Читает настройки без материалов. Размер и место холста приводятся к допустимым: от них зависит хитбокс. */
    public void readSettings(Tag tag) {
        source = tag.getInt("Src");
        localPath = tag.getString("Local");
        yandexUrl = tag.getString("Url");
        folderPath = tag.getString("Folder");
        imageUrl = tag.getString("ImageUrl");
        interval = Math.max(1, tag.getInt("Interval"));
        redstone = tag.getInt("Redstone") != 0;
        sequential = tag.getInt("Sequential") != 0;

        // Размер всегда явный: от него зависит хитбокс. Старое "0 = авто" превращаем в квадрат.
        sizeInPixels = tag.getInt("SizePx") != 0;
        float sizeScale = sizeInPixels ? 16f : 1f;
        float w = tag.contains("W") ? tag.getFloat("W") : 1f;
        float h = tag.contains("H") ? tag.getFloat("H") : 1f;
        if (!(w > 0)) w = h > 0 ? h : sizeScale;
        if (!(h > 0)) h = w;
        width = clamp(w, MIN_SIZE_BLOCKS * sizeScale, MAX_SIZE_BLOCKS * sizeScale);
        height = clamp(h, MIN_SIZE_BLOCKS * sizeScale, MAX_SIZE_BLOCKS * sizeScale);

        // Холст должен перекрывать клетку рамки (где кликнули при установке) хотя бы на пиксель.
        offsetInPixels = tag.getInt("PosPx") != 0;
        float offsetScale = offsetInPixels ? 16f : 1f;
        float minX = (PIXEL - getWidthBlocks()) * offsetScale, maxX = (1 - PIXEL) * offsetScale;
        float minY = (PIXEL - getHeightBlocks()) * offsetScale, maxY = (1 - PIXEL) * offsetScale;
        offsetX = clamp(tag.getFloat("OX"), minX, maxX);
        offsetY = clamp(tag.getFloat("OY"), minY, maxY);

        paddingInPixels = !tag.contains("PadPx") || tag.getInt("PadPx") != 0;
        float pad = tag.getFloat("Pad");
        if (tag.contains("Zoom")) {
            zoomInPixels = tag.getInt("ZoomPx") != 0;
            zoom = tag.getFloat("Zoom");
        } else {
            // Сборки 1.5.0 до масштаба: отрицательный отступ увеличивал картинку — теперь это масштаб.
            zoomInPixels = paddingInPixels;
            zoom = Math.max(0, -pad);
        }
        float padLimit = MAX_SIZE_BLOCKS / 2 * (paddingInPixels ? 16f : 1f);
        padding = clamp(pad, 0, padLimit);
        float zoomLimit = MAX_SIZE_BLOCKS / 2 * (zoomInPixels ? 16f : 1f);
        zoom = clamp(zoom, -zoomLimit, zoomLimit);
        imageInPixels = !tag.contains("ImagePx") || tag.getInt("ImagePx") != 0;
        float imageLimit = MAX_SIZE_BLOCKS * (imageInPixels ? 16f : 1f);
        imageX = clamp(tag.getFloat("IX"), -imageLimit, imageLimit);
        imageY = clamp(tag.getFloat("IY"), -imageLimit, imageLimit);

        title = tag.getString("Title").replace("\r", "").replace("\n", " ");
        description = tag.getString("Desc").replace("\r", "");
        owner = tag.getUuid("Owner");
        ownerName = tag.getString("OwnerName");
        signer = tag.getUuid("Signer");
        signerName = tag.getString("SignerName");

        nsfw = tag.getInt("Nsfw") != 0;
        puzzle = Math.max(0, tag.getInt("Puzzle"));
        glass = tag.getInt("Glazed") != 0;
        fitMode = tag.contains("Fit") ? tag.getInt("Fit") : FIT_COVER;
        glowPart = range(tag.getInt("GlowPart"), 0, GLOW_PART_COUNT - 1);
        pixelsPerBlock = tag.contains("PPB") ? range(tag.getInt("PPB"), MIN_PPB, MAX_PPB) : 128;
        if (tag.contains("Colors")) {
            sharpPixels = !tag.contains("Sharp") || tag.getInt("Sharp") != 0;
            mapPalette = tag.getInt("MapPalette") != 0;
            colors = range(tag.getInt("Colors"), MIN_COLORS, MAX_COLORS);
            dither = range(tag.getInt("Dither"), 0, MAX_DITHER);
        } else {
            // Картина прежних версий: стиль вместо числа цветов (совсем старые — без стиля, с мягким дизерингом).
            int style = tag.contains("Style") ? tag.getInt("Style") : STYLE_MAP_SOFT_DITHER;
            mapPalette = sharpPixels = style != STYLE_ORIGINAL; // палитра карт не знала полупрозрачности
            colors = MAX_COLORS;
            dither = legacyDither(style);
        }
        ditherMode = range(tag.getInt("DitherMode"), 0, DITHER_MODE_COUNT - 1);
        mode = range(tag.getInt("Mode"), 0, LOOK_COUNT - 1);
        moldingWidth = tag.contains("Molding") ? range(tag.getInt("Molding"), 1, MAX_MOLDING) : DEFAULT_MOLDING;
        files = tag.getByteArray("Files");
        drawing = tag.getByteArray("Drawing");
        if (drawing.length != DRAWING_BYTES) drawing = NO_FILES;
    }

    /** Текст, разбитый на строки не длиннее width символов (по словам; переводы строк сохраняются) — для подсказки предмета. */
    public static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<String>();
        for (String paragraph : text.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.trim().split(" +")) {
                while (word.length() > width) {
                    if (line.length() > 0) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    lines.add(word.substring(0, width));
                    word = word.substring(width);
                }
                if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            if (line.length() > 0) lines.add(line.toString());
        }
        return lines;
    }

    /** UUID из строки (пустая или испорченная — null). */
    public static UUID parseUuid(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int range(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
