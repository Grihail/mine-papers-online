package com.grihail.minepapers.client;

import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

import org.apache.logging.log4j.LogManager;

import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.drawing.Drawing;
import com.grihail.minepapers.drawing.DrawingEditor;
import com.grihail.minepapers.drawing.DrawingEditor.Group;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;
import com.grihail.minepapers.picture.PictureSettings;

/** Открытый редактор рисунка картины без окна игры: загрузка документа (новый — по месту картинки, или скачанный с сервера), сохранение в фоне и общие для всех открытий настройки (инструменты групп, прозрачность картины). Плюс расчёты окна: место документа в блоках, пиксели на блок, ползунки по квадрату. Окно версии (GuiDrawing) держит сессию и рисует её редактор. */
public final class DrawingSession {

    public enum Stage { LOADING, FAILED, READY, SAVING }

    /** Текущий инструмент каждой группы — общий для всех открытий редактора за игру. */
    public static final EnumMap<Group, Tool> lastGroupTools = new EnumMap<Group, Tool>(Group.class);
    /** Прозрачность картины под рисунком, % — общая для всех открытий редактора. */
    public static int lastOpacity = 100;
    /** Сколько тиков новый рисунок ждёт показанную картинку, чтобы взять её место. */
    private static final int IMAGE_WAIT = 100;
    /** Ползунки размера и кегля — по квадрату: мелкие значения точнее. Позиции 0..CURVE. */
    public static final int CURVE = 200;

    /** Картина (PictureTarget — номер сущности) и её настройки на клиенте. */
    public final int target;
    public final PictureSettings tile;
    public Stage stage = Stage.LOADING;
    public DrawingEditor editor;
    private int waitTicks;

    public DrawingSession(int target, PictureSettings tile) {
        this.target = target;
        this.tile = tile;
    }

    /** Есть документ (готов или сохраняется). */
    public boolean hasEditor() {
        return stage == Stage.READY || stage == Stage.SAVING;
    }

    /** Тик окна, пока документ грузится: новый — размером и пропорциями видимой части показанной картинки (PictureMesh.drawingRect: там он и ляжет в мире; картинка ещё грузится — ждём её до IMAGE_WAIT тиков), иначе — скачанный с сервера (пока качается — ждём следующего тика). view даёт пипетке цвет картины под рисунком. true — документ только что загружен. */
    public boolean tryLoad(final DrawingView view) {
        if (stage != Stage.LOADING) return false;
        Drawing drawing;
        if (!tile.hasDrawing()) {
            double[] r = PictureMesh.drawingRect(tile);
            if (r == null && tile.getSourceKey() != null && !ModConfig.hides(tile.nsfw) && ++waitTicks < IMAGE_WAIT) return false;
            int[] s = newDocSize(r);
            drawing = new Drawing(s[0], s[1]);
        } else {
            try {
                byte[] data = ImageSync.loadDrawing(tile.getDrawingDocHex());
                if (data == null) return false;
                drawing = Drawing.fromBytes(data);
            } catch (IOException e) {
                LogManager.getLogger("minepapers").warn("Не удалось открыть рисунок картины", e);
                stage = Stage.FAILED;
                return false;
            }
        }
        final DrawingEditor ed = new DrawingEditor(drawing);
        for (Tool t : lastGroupTools.values()) ed.setGroupTool(t);
        ed.setBackgroundSampler((x, y) -> lastOpacity > 0 ? view.sampleBackground(tile, ed.drawing().width(), ed.drawing().height(), x, y) : 0);
        editor = ed;
        stage = Stage.READY;
        return true;
    }

    /** "Сохранить" (окно остаётся открытым): без изменений — ничего; пустой рисунок — снять его; иначе файл и запечённая картинка копии документа готовятся в фоне (stage SAVING). done вызывается в потоке клиента (mainThread), когда всё ушло. */
    public void save(final Executor mainThread, final Runnable done) {
        if (stage != Stage.READY || !editor.isChanged()) {
            done.run();
            return;
        }
        final Drawing drawing = editor.finish();
        editor.markSaved();
        if (drawing.isEmpty()) {
            if (tile.hasDrawing()) ImageSync.saveDrawing(target, null, null);
            done.run();
            return;
        }
        final Drawing copy = drawing.copy();
        stage = Stage.SAVING;
        Thread thread = new Thread(() -> {
            try {
                ImageSync.saveDrawing(target, copy.toBytes(), copy.bake());
            } finally {
                mainThread.execute(() -> {
                    stage = Stage.READY;
                    done.run();
                });
            }
        }, "MinePapers drawing save");
        thread.setDaemon(true);
        thread.start();
    }

    /** Есть несохранённые изменения (Отмена и Esc сначала спрашивают). */
    public boolean hasChanges() {
        return stage == Stage.READY && editor.isChanged();
    }

    /** Запомнить текущие инструменты групп редактора на следующие открытия. */
    public void rememberTools() {
        for (Group g : Group.values()) lastGroupTools.put(g, editor.groupTool(g));
    }

    /** "Очистить": пустой документ по текущему месту картинки (шаг отмены). Размер документа {w, h}. */
    public int[] clear() {
        int[] s = newDocSize(PictureMesh.drawingRect(tile));
        editor.clear(s[0], s[1]);
        return s;
    }

    // ---- место и разрешение ----

    /** Размер нового рисунка по его месту r {x0, y0, x1, y1} (null — место неизвестно: весь холст). */
    private int[] newDocSize(double[] r) {
        if (r == null) r = PictureMesh.canvasRect(tile);
        double rw = r[2] - r[0], rh = r[3] - r[1];
        return Drawing.docSize(rw, rh, Drawing.docPpb(rw, rh, tile.pixelsPerBlock));
    }

    /** Место документа на холсте в блоках {ширина, высота} (видимая часть картинки); неизвестно — весь холст. */
    public double[] docBlocks() {
        double[] r = PictureMesh.drawingRect(tile);
        if (r == null) r = PictureMesh.canvasRect(tile);
        return new double[] { r[2] - r[0], r[3] - r[1] };
    }

    /** Пикселей документа на блок сейчас. */
    public int currentPpb() {
        return Math.max(1, (int) Math.round(editor.drawing().width() / docBlocks()[0]));
    }

    /** Выбор "пиксели на блок": варианты (степени двойки) и размер документа при каждом {w, h}. */
    public int[] ppbChoices() {
        double[] b = docBlocks();
        return Drawing.ppbChoices(b[0], b[1]);
    }

    public int[] docSizeAt(int ppb) {
        double[] b = docBlocks();
        return Drawing.docSize(b[0], b[1], ppb);
    }

    /** Перейти на ppb пикселей на блок (документ пересэмплируется). */
    public void setPpb(int ppb) {
        int[] s = docSizeAt(ppb);
        editor.setResolution(s[0], s[1]);
    }

    // ---- ползунки по квадрату ----

    /** Значение позиции p (0..CURVE) ползунка min..max: min + (max - min) * t^2; целое, меньше единицы — с шагом 0.5 (толщина 0 — объект без контура). */
    public static double curveValue(int p, float min, float max) {
        double t = p / (double) CURVE, v = min + (max - min) * t * t;
        return v < 1 ? Math.round(v * 2) / 2.0 : Math.round(v);
    }

    /** Колёсико: на единицу (у больших значений — на десятую часть), но не меньше одной позиции. */
    public static int curveStep(int p, int dir, float min, float max) {
        double v = curveValue(p, min, max);
        int next = curvePos(v + dir * Math.max(1, v * 0.1), min, max);
        return next == p ? p + dir : next;
    }

    public static int curvePos(double v, float min, float max) {
        double t = Math.sqrt(Math.max(0, Math.min(1, (v - min) / (max - min))));
        return (int) Math.round(t * CURVE);
    }

    /** Число для подписи: целое без дробной части, иначе с одним знаком. */
    public static String number(double v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** Номер шрифта в списке (без учёта регистра) или -1. */
    public static int indexOfFont(List<String> families, String name) {
        for (int i = 0; i < families.size(); i++) if (families.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }
}
