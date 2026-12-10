package com.grihail.minepapers.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import org.apache.logging.log4j.LogManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.ModConfig;
import com.grihail.minepapers.drawing.Drawing;
import com.grihail.minepapers.drawing.DrawingEditor;
import com.grihail.minepapers.drawing.DrawingEditor.Group;
import com.grihail.minepapers.drawing.DrawingEditor.Key;
import com.grihail.minepapers.drawing.DrawingEditor.Prop;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;
import com.grihail.minepapers.drawing.Shape;
import com.grihail.minepapers.network.PacketCloseDrawing;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.picture.PictureFrame;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

/** Редактор рисунка поверх картины (кисть с палитрой), во весь экран. Слева — инструменты, сверху — свойства инструмента или выделенных объектов и "Сохранить" / "Отмена", снизу — прозрачность картины под рисунком, зум, разрешение, отмена и повтор. Вся логика — в общем DrawingEditor, окно рисует (DrawingCanvas) и переводит ввод в координаты документа. Открывает его сервер (PacketDrawingOpened -> open); закрытие без сохранения снимает замок (PacketCloseDrawing), сохранение снимает его само (PacketSaveDrawing). */
public class GuiDrawing extends GuiScreen {

    /** Высота верхней и нижней панелей, шаг кнопок инструментов. */
    private static final int TOP = 24, BOTTOM = 24, STEP = 22;
    private static final int ID_TOOL = 100, ID_COLOR = 1, ID_FILL = 2, ID_SIZE = 3, ID_TOLERANCE = 4, ID_FONT = 5, ID_FONT_SIZE = 6, ID_BOLD = 7,
        ID_ITALIC = 8, ID_SAVE = 9, ID_CANCEL = 10, ID_OPACITY = 11, ID_FIT = 12, ID_PPB = 13, ID_UNDO = 14, ID_REDO = 15, ID_CLEAR = 16;
    /** Сколько держать левую кнопку на кнопке группы, чтобы открылось её меню, мс. */
    private static final long HOLD_MS = 300;
    /** Текущий инструмент каждой группы — общий для всех открытий редактора за игру. */
    private static final EnumMap<Group, Tool> lastGroupTools = new EnumMap<Group, Tool>(Group.class);
    /** Ползунки размера и кегля — по квадрату: мелкие значения точнее. Позиции 0..CURVE. */
    private static final int CURVE = 200;
    /** Прозрачность картины под рисунком, % — общая для всех открытий редактора. */
    private static int lastOpacity = 100;

    private enum Stage { LOADING, FAILED, READY, SAVING }

    private static final ResourceLocation LOGO = new ResourceLocation(MinePapers.MODID, "textures/items/paint_brush.png");

    private final int entityId;
    private final PictureFrame tile;
    private Stage stage = Stage.LOADING;
    private DrawingEditor editor;
    private final DrawingCanvas view = new DrawingCanvas();
    private boolean fitted;
    /** Рисунок ушёл на сервер (он сам снимет замок) — при закрытии PacketCloseDrawing не нужен. Пишет и фоновый поток сохранения. */
    private volatile boolean saved;

    private final DrawingWidgets.GroupButton[] groups = new DrawingWidgets.GroupButton[Group.values().length];
    /** Меню группы инструментов; держат кнопку группы (номер, -1 — нет) с момента holdStart; меню открыто удержанием (тогда отпускание над пунктом выбирает его). */
    private DrawingWidgets.ToolFlyout flyout;
    private int holdGroup = -1;
    private long holdStart;
    private boolean flyoutByHold;
    private GuiButton save, cancel, clear;
    private GuiWidgets.Slider opacity;
    private GuiWidgets.Small ppb;
    private GuiWidgets.Toggle fit, undo, redo;
    private int zoomX, left;

    /** Верхняя панель пересобирается, когда меняется её набор полей (ключ topKey). */
    private final List<GuiButton> topWidgets = new ArrayList<GuiButton>();
    private String topKey;
    private DrawingWidgets.Swatch color, fill;
    private GuiWidgets.Slider size, tolerance, fontSize;
    private GuiWidgets.Small font;
    private GuiWidgets.Toggle bold, italic;
    /** Угол выделенных объектов, градусы; null — поля нет. */
    private GuiTextField angle;
    private int angleLabelX;
    private int noteX;

    private DrawingColorPicker picker;
    /** Окно "Выйти без сохранения?" по центру экрана (null — закрыто): сохранить, не сохранять, остаться; рамка окна. */
    private GuiButton[] confirm;
    private int confirmX0, confirmY0, confirmX1, confirmY1;
    private DrawingWidgets.ListPopup list;
    /** Кнопка, открывшая всплывающее окно: повторный щелчок по ней его только закрывает. */
    private GuiButton popupOwner;

    /** Панорама: какой кнопкой мыши (-1 — нет) и где была мышь. */
    private int panButton = -1;
    private double panX, panY;
    /** Левая кнопка нажата на холсте и передана редактору. */
    private boolean canvasDown;
    private long lastClick;
    private double lastClickX, lastClickY;

    private GuiDrawing(int entityId, PictureFrame tile) {
        this.entityId = entityId;
        this.tile = tile;
    }

    /** Сервер разрешил рисовать на картине entityId. Клиентский поток. Картины на клиенте уже нет — сразу снимаем замок. */
    public static void open(int entityId) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity entity = mc.world != null ? mc.world.getEntityByID(entityId) : null;
        if (!(entity instanceof EntityPicture)) {
            MinePapers.network.sendToServer(new PacketCloseDrawing(entityId));
            return;
        }
        mc.displayGuiScreen(new GuiDrawing(entityId, ((EntityPicture) entity).frame));
    }

    // ===================================================================== Загрузка и сохранение

    /** Документ: новый (размер по картине) или скачанный с сервера; пока качается — ждём следующего тика. */
    /** Сколько тиков новый рисунок ждёт показанную картинку, чтобы взять её место. */
    private static final int IMAGE_WAIT = 100;
    private int waitTicks;

    private void tryLoad() {
        Drawing drawing;
        if (!tile.hasDrawing()) {
            // новый рисунок — размером и пропорциями видимой части показанной картинки (PictureMesh.drawingRect): там он и ляжет в мире. Картинка ещё грузится — ждём её (до IMAGE_WAIT тиков)
            double[] r = PictureMesh.drawingRect(tile);
            if (r == null && tile.getSourceKey() != null && !ModConfig.hides(tile.nsfw) && ++waitTicks < IMAGE_WAIT) return;
            int[] s = newDocSize(r);
            drawing = new Drawing(s[0], s[1]);
        } else {
            try {
                byte[] data = ImageSync.loadDrawing(tile.getDrawingDocHex());
                if (data == null) return;
                drawing = Drawing.fromBytes(data);
            } catch (IOException e) {
                LogManager.getLogger(MinePapers.MODID).warn("Не удалось открыть рисунок картины", e);
                stage = Stage.FAILED;
                return;
            }
        }
        editor = new DrawingEditor(drawing);
        for (Tool t : lastGroupTools.values()) editor.setGroupTool(t);
        editor.setBackgroundSampler((x, y) -> lastOpacity > 0 ? view.sampleBackground(tile, editor.drawing().width(), editor.drawing().height(), x, y) : 0);
        stage = Stage.READY;
        initGui();
    }

    /** Размер нового рисунка по его месту r {x0, y0, x1, y1} (null — место неизвестно: весь холст). */
    private int[] newDocSize(double[] r) {
        if (r == null) r = PictureMesh.canvasRect(tile);
        double rw = r[2] - r[0], rh = r[3] - r[1];
        return Drawing.docSize(rw, rh, Drawing.docPpb(rw, rh, tile.pixelsPerBlock));
    }

    /** "Сохранить": без изменений — просто закрыть; пустой рисунок — снять его; иначе файл и запечённая картинка готовятся в фоне, окно закрывается, когда они ушли. */
    private void saveAndClose() {
        if (stage != Stage.READY || !editor.isChanged()) {
            close();
            return;
        }
        final Drawing drawing = editor.finish();
        if (drawing.isEmpty()) {
            if (tile.hasDrawing()) {
                ImageSync.saveDrawing(entityId, null, null);
                saved = true;
            }
            close();
            return;
        }
        stage = Stage.SAVING;
        closePopups();
        Thread thread = new Thread(() -> {
            try {
                ImageSync.saveDrawing(entityId, drawing.toBytes(), drawing.bake());
                saved = true;
            } finally {
                mc.addScheduledTask(this::close);
            }
        }, "MinePapers drawing save");
        thread.setDaemon(true);
        thread.start();
    }

    private void close() {
        if (mc.currentScreen == this) mc.displayGuiScreen(null);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        view.dispose();
        if (!saved) MinePapers.network.sendToServer(new PacketCloseDrawing(entityId));
    }

    @Override
    public void updateScreen() {
        Entity entity = mc.world != null ? mc.world.getEntityByID(entityId) : null;
        if (!(entity instanceof EntityPicture) && stage != Stage.SAVING) {
            close();
            return;
        }
        if (stage == Stage.LOADING) tryLoad();
        if (picker != null) picker.updateCursor();
        if (list != null) list.updateCursor();
        if (angle != null) angle.updateCursorCounter();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    // ===================================================================== Раскладка

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        topWidgets.clear();
        topKey = null;
        closePopups();
        cancel = addButton(new GuiButton(ID_CANCEL, width - 3 - 54, 2, 54, 20, I18n.format("minepapers.drawing.cancel")));
        save = addButton(new GuiButton(ID_SAVE, cancel.x - 2 - 54, 2, 54, 20, I18n.format("minepapers.drawing.save")));
        String clearText = I18n.format("minepapers.drawing.clear");
        int clearW = Math.max(54, fontRenderer.getStringWidth(clearText) + 10);
        clear = addButton(new GuiButton(ID_CLEAR, save.x - 2 - clearW, 2, clearW, 20, clearText));
        if (stage != Stage.READY && stage != Stage.SAVING) {
            save.visible = false;
            clear.visible = false;
            view.setArea(0, TOP, width, height - BOTTOM);
            return;
        }

        int rows = Math.max(1, (height - TOP - BOTTOM - 4) / STEP), cols = (groups.length + rows - 1) / rows;
        for (int i = 0; i < groups.length; i++) {
            groups[i] = addButton(new DrawingWidgets.GroupButton(ID_TOOL + i, 3 + i / rows * STEP, TOP + 3 + i % rows * STEP, Group.values()[i]));
        }
        left = 3 + cols * STEP + 2;
        view.setArea(left, TOP, width, height - BOTTOM);

        int by = height - BOTTOM + 2, x = left;
        opacity = addButton(new GuiWidgets.Slider(ID_OPACITY, x, by, 110, 0, 100, (v, d) -> v + d * 5, lastOpacity,
            v -> I18n.format("minepapers.drawing.opacity.label", v), v -> lastOpacity = v));
        x += 114;
        fit = addButton(new DrawingWidgets.IconToggle(ID_FIT, x, by, DrawingWidgets.ICON_FIT, 1));
        zoomX = x + 24;
        x += 24 + 34;
        ppb = addButton(new GuiWidgets.Small(ID_PPB, x, by, 84, 20, "", -1));
        x += 88;
        undo = addButton(new DrawingWidgets.IconToggle(ID_UNDO, x, by, DrawingWidgets.ICON_UNDO, 1));
        redo = addButton(new DrawingWidgets.IconToggle(ID_REDO, x + 22, by, DrawingWidgets.ICON_REDO, 1));

        if (!fitted) {
            view.fit(editor.drawing().width(), editor.drawing().height());
            fitted = true;
        }
        layoutTop();
        // окно выхода остаётся по центру при смене размера экрана
        if (confirm != null) openConfirm();
    }

    /** Поля верхней панели по props() редактора: цвет, заливка, размер, допуск, шрифт (семейство, кегль, жирный, курсив). */
    private void layoutTop() {
        EnumSet<Prop> props = editor.props();
        Tool tool = editor.tool();
        boolean toolSize = editor.selection().isEmpty() && editor.editingText() == null;
        String key = props + "|" + (toolSize ? tool : "sel");
        if (key.equals(topKey)) return;
        topKey = key;
        buttonList.removeAll(topWidgets);
        topWidgets.clear();
        color = fill = null;
        size = tolerance = fontSize = null;
        font = null;
        bold = italic = null;
        angle = null;

        int x = left, y = 2;
        int angleW = props.contains(Prop.ANGLE) ? fontRenderer.getStringWidth(I18n.format("minepapers.drawing.angle")) + 4 + 36 + 4 : 0;
        if (props.contains(Prop.COLOR)) {
            color = top(new DrawingWidgets.Swatch(ID_COLOR, x, y));
            x += 22;
        }
        if (props.contains(Prop.FILL)) {
            fill = top(new DrawingWidgets.Swatch(ID_FILL, x, y));
            x += 22;
        }
        if (props.contains(Prop.SIZE)) {
            float min = 1, max = 256;
            if (toolSize && tool == Tool.PENCIL) max = 64;
            else if (!toolSize || tool.shape() != null) {
                min = 0;
                max = Shape.MAX_WIDTH;
            }
            size = top(curveSlider(ID_SIZE, x + 2, y, 92, min, max, "minepapers.drawing.size.label", () -> editor.size(), v -> editor.setSize((float) v)));
            x += 98;
        }
        if (props.contains(Prop.TOLERANCE)) {
            tolerance = top(new GuiWidgets.Slider(ID_TOLERANCE, x + 2, y, 100, 0, 100, (v, d) -> v + d, editor.tolerance(),
                v -> I18n.format("minepapers.drawing.tolerance.label", v), v -> editor.setTolerance(v)));
            x += 106;
        }
        if (props.contains(Prop.FONT)) {
            int room = clear.x - 4 - (x + 2) - 84 - 44 - angleW;
            int fw = Math.max(50, Math.min(110, room));
            font = top(new GuiWidgets.Small(ID_FONT, x + 2, y, fw, 20, "", -1));
            x += fw + 4;
            fontSize = top(curveSlider(ID_FONT_SIZE, x, y, 82, Shape.MIN_FONT_SIZE, Shape.MAX_FONT_SIZE, "minepapers.drawing.fontSize.label",
                () -> editor.fontSize(), v -> editor.setFontSize((float) v)));
            x += 84;
            bold = top(new DrawingWidgets.IconToggle(ID_BOLD, x, y, DrawingWidgets.ICON_BOLD, 1));
            italic = top(new DrawingWidgets.IconToggle(ID_ITALIC, x + 22, y, DrawingWidgets.ICON_ITALIC, 1));
            x += 44;
        }
        if (props.contains(Prop.ANGLE)) {
            angleLabelX = x + 4;
            angle = new GuiTextField(0, fontRenderer, angleLabelX + angleW - 36 - 4, y + 4, 34, 12);
            angle.setMaxStringLength(7);
            x += angleW;
        }
        noteX = x + 4;
    }

    private <T extends GuiButton> T top(T b) {
        topWidgets.add(b);
        return addButton(b);
    }

    /** Ползунок со значением min + (max - min) * t^2 по позиции 0..CURVE: мелкие значения точнее. Подпись — текущее значение редактора, если ползунок стоит на нём. */
    private GuiWidgets.Slider curveSlider(int id, int x, int y, int w, final float min, final float max, final String labelKey,
                                          final DoubleSupplier get, final DoubleConsumer set) {
        return new CurveSlider(id, x, y, w, min, max, labelKey, get, set);
    }

    private static final class CurveSlider extends GuiWidgets.Slider {
        final float min, max;
        final DoubleSupplier get;

        CurveSlider(int id, int x, int y, int w, float min, float max, String labelKey, DoubleSupplier get, DoubleConsumer set) {
            super(id, x, y, w, 0, CURVE, (p, d) -> step(p, d, min, max), pos(get.getAsDouble(), min, max),
                p -> I18n.format(labelKey, number(p == pos(get.getAsDouble(), min, max) ? get.getAsDouble() : value(p, min, max))),
                p -> set.accept(value(p, min, max)));
            this.min = min;
            this.max = max;
            this.get = get;
        }

        /** Значение позиции: целое, меньше единицы — с шагом 0.5 (толщина 0 — объект без контура). */
        static double value(int p, float min, float max) {
            double t = p / (double) CURVE, v = min + (max - min) * t * t;
            return v < 1 ? Math.round(v * 2) / 2.0 : Math.round(v);
        }

        /** Колёсико: на единицу (у больших значений — на десятую часть), но не меньше одной позиции. */
        static int step(int p, int dir, float min, float max) {
            double v = value(p, min, max);
            int next = pos(v + dir * Math.max(1, v * 0.1), min, max);
            return next == p ? p + dir : next;
        }

        static int pos(double v, float min, float max) {
            double t = Math.sqrt(Math.max(0, Math.min(1, (v - min) / (max - min))));
            return (int) Math.round(t * CURVE);
        }

        /** Показать значение редактора (не во время перетаскивания). */
        void sync() {
            if (!isDragging()) setInt(pos(get.getAsDouble(), min, max));
        }
    }

    private static String number(double v) {
        return Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** Кнопки и подписи — по состоянию редактора (каждый кадр). */
    private void syncWidgets() {
        layoutTop();
        Tool tool = editor.tool();
        for (DrawingWidgets.GroupButton g : groups) {
            g.shown = editor.groupTool(g.group);
            g.checked = tool.group() == g.group;
            lastGroupTools.put(g.group, g.shown);
        }
        if (color != null) color.color = editor.color();
        if (fill != null) {
            fill.color = editor.fill();
            fill.none = fill.color == 0;
        }
        if (size != null) ((CurveSlider) size).sync();
        if (fontSize != null) ((CurveSlider) fontSize).sync();
        if (tolerance != null && !tolerance.isDragging()) tolerance.setInt(editor.tolerance());
        if (font != null) font.displayString = fontRenderer.trimStringToWidth(editor.font(), font.width - 8);
        if (angle != null && !angle.isFocused()) {
            String a = number(editor.angle());
            if (!a.equals(angle.getText())) angle.setText(a);
        }
        if (bold != null) bold.checked = editor.bold();
        if (italic != null) italic.checked = editor.italic();
        opacity.visible = DrawingCanvas.shownVariant(tile) != null;
        ppb.displayString = I18n.format("minepapers.drawing.ppb.label", currentPpb());
        undo.enabled = editor.canUndo();
        redo.enabled = editor.canRedo();
        if (picker != null) picker.sync(picker.fill ? editor.fill() : editor.color());
        editor.setPickTolerance(4 / view.zoom);
    }

    /** Место документа на холсте в блоках {ширина, высота} (видимая часть картинки); неизвестно — весь холст. */
    private double[] docBlocks() {
        double[] r = PictureMesh.drawingRect(tile);
        if (r == null) r = PictureMesh.canvasRect(tile);
        return new double[] { r[2] - r[0], r[3] - r[1] };
    }

    private int currentPpb() {
        return Math.max(1, (int) Math.round(editor.drawing().width() / docBlocks()[0]));
    }

    // ===================================================================== Кнопки и всплывающие окна

    @Override
    protected void actionPerformed(GuiButton b) {
        if (stage == Stage.SAVING) return;
        if (b.id == ID_CANCEL) {
            cancel();
            return;
        }
        if (stage != Stage.READY) return;
        if (b.id >= ID_TOOL && b.id < ID_TOOL + groups.length) {
            // щелчок — текущий инструмент группы; удержание откроет меню группы (drawScreen)
            int i = b.id - ID_TOOL;
            editor.setTool(editor.groupTool(groups[i].group));
            holdGroup = groups[i].group.tools.size() > 1 ? i : -1;
            holdStart = Minecraft.getSystemTime();
        } else if (b.id == ID_SAVE) {
            saveAndClose();
        } else if (b.id == ID_CLEAR) {
            closePopups();
            int[] s = newDocSize(PictureMesh.drawingRect(tile));
            editor.clear(s[0], s[1]);
            view.fit(s[0], s[1]);
        } else if (b.id == ID_COLOR || b.id == ID_FILL) {
            boolean isFill = b.id == ID_FILL;
            picker = new DrawingColorPicker(Math.min(b.x, width - DrawingColorPicker.WIDTH - 2), TOP, isFill, isFill ? editor.fill() : editor.color(),
                c -> {
                    if (isFill) editor.setFill(c);
                    else editor.setColor(c);
                });
            popupOwner = b;
        } else if (b.id == ID_FONT) {
            List<String> families = Shape.fontFamilies();
            int rows = (height - TOP - 8) / DrawingWidgets.ListPopup.ROW;
            list = new DrawingWidgets.ListPopup(b.x, TOP, Math.max(b.width, 150), rows - 1, families, indexOfFont(families, editor.font()), true,
                i -> editor.setFont(families.get(i)));
            popupOwner = b;
        } else if (b.id == ID_BOLD) {
            editor.setBold(!editor.bold());
        } else if (b.id == ID_ITALIC) {
            editor.setItalic(!editor.italic());

        } else if (b.id == ID_FIT) {
            view.fit(editor.drawing().width(), editor.drawing().height());
        } else if (b.id == ID_PPB) {
            final double[] blocks = docBlocks();
            final int[] choices = Drawing.ppbChoices(blocks[0], blocks[1]);
            List<String> names = new ArrayList<String>();
            int current = -1;
            for (int i = 0; i < choices.length; i++) {
                int[] s = Drawing.docSize(blocks[0], blocks[1], choices[i]);
                names.add(I18n.format("minepapers.drawing.ppb.label", choices[i]) + "  " + I18n.format("minepapers.drawing.docSize", s[0], s[1]));
                if (choices[i] == currentPpb()) current = i;
            }
            int w = 180, top = b.y - 2 - (choices.length * DrawingWidgets.ListPopup.ROW + 4);
            list = new DrawingWidgets.ListPopup(b.x, top, w, choices.length, names, current, false, i -> {
                int[] s = Drawing.docSize(blocks[0], blocks[1], choices[i]);
                editor.setResolution(s[0], s[1]);
            });
            popupOwner = b;
        } else if (b.id == ID_UNDO) {
            editor.undo();
        } else if (b.id == ID_REDO) {
            editor.redo();
        }
    }

    /** "Отмена" и Esc: выйти без сохранения; есть несохранённые изменения — сначала спросить. */
    private void cancel() {
        if (stage == Stage.READY && editor.isChanged()) openConfirm();
        else close();
    }

    /** Есть несохранённые изменения: спросить, выйти ли без сохранения. */
    private void openConfirm() {
        closePopups();
        String[] keys = { "minepapers.drawing.exit.save", "minepapers.drawing.exit.discard", "minepapers.drawing.exit.stay" };
        confirm = new GuiButton[keys.length];
        int[] w = new int[keys.length];
        int sum = 0;
        for (int i = 0; i < keys.length; i++) {
            w[i] = Math.max(44, fontRenderer.getStringWidth(I18n.format(keys[i])) + 10);
            sum += w[i] + (i > 0 ? 2 : 0);
        }
        int boxW = Math.max(sum, fontRenderer.getStringWidth(I18n.format("minepapers.drawing.exit.title"))) + 12, boxH = 48;
        confirmX0 = (width - boxW) / 2;
        confirmX1 = confirmX0 + boxW;
        confirmY0 = (height - boxH) / 2;
        confirmY1 = confirmY0 + boxH;
        int x = (width - sum) / 2;
        for (int i = 0; i < keys.length; i++) {
            confirm[i] = new GuiButton(0, x, confirmY0 + 22, w[i], 20, I18n.format(keys[i]));
            x += w[i] + 2;
        }
    }

    /** Ответ в окне выхода: 0 — сохранить, 1 — выйти без сохранения, 2 — остаться. */
    private void answerConfirm(int i) {
        confirm = null;
        if (i == 0) saveAndClose();
        else if (i == 1) close();
    }

    private boolean overConfirm(int mx, int my) {
        return confirm != null && mx >= confirmX0 && my >= confirmY0 && mx < confirmX1 && my < confirmY1;
    }

    private static int indexOfFont(List<String> families, String name) {
        for (int i = 0; i < families.size(); i++) if (families.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    private void closePopups() {
        picker = null;
        list = null;
        flyout = null;
        popupOwner = null;
    }

    /** Меню группы i справа от её кнопки. */
    private void openFlyout(int i, boolean byHold) {
        closePopups();
        DrawingWidgets.GroupButton g = groups[i];
        flyout = new DrawingWidgets.ToolFlyout(g.group, g.x + g.width + 2, g.y, height, fontRenderer);
        flyoutByHold = byHold;
        popupOwner = g;
        holdGroup = -1;
    }

    private int groupAt(int mx, int my) {
        GuiButton b = buttonAt(mx, my);
        return b != null && b.id >= ID_TOOL && b.id < ID_TOOL + groups.length ? b.id - ID_TOOL : -1;
    }

    // ===================================================================== Мышь

    /** Мышь в единицах GUI с дробной частью (int из GuiScreen огрубляет точку при крупном масштабе интерфейса). */
    private double mouseX() {
        return (Mouse.getX() + 0.5) * width / mc.displayWidth;
    }

    private double mouseY() {
        return (mc.displayHeight - Mouse.getY() - 0.5) * height / mc.displayHeight;
    }

    private double eventX() {
        return (Mouse.getEventX() + 0.5) * width / mc.displayWidth;
    }

    private double eventY() {
        return (mc.displayHeight - Mouse.getEventY() - 0.5) * height / mc.displayHeight;
    }

    private static int mods() {
        int m = 0;
        if (isShiftKeyDown()) m |= DrawingEditor.SHIFT;
        if (isCtrlKeyDown()) m |= DrawingEditor.CTRL;
        if (isAltKeyDown()) m |= DrawingEditor.ALT;
        return m;
    }

    private GuiButton buttonAt(int mx, int my) {
        for (GuiButton b : buttonList) {
            if (b.visible && mx >= b.x && my >= b.y && mx < b.x + b.width && my < b.y + b.height) return b;
        }
        return null;
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) throws IOException {
        if (stage != Stage.READY) {
            super.mouseClicked(mx, my, button);
            return;
        }
        if (confirm != null) {
            // окно выхода модальное: щелчок мимо — остаться
            if (button == 0) {
                for (int i = 0; i < confirm.length; i++) {
                    if (confirm[i].mousePressed(mc, mx, my)) {
                        confirm[i].playPressSound(mc.getSoundHandler());
                        answerConfirm(i);
                        return;
                    }
                }
            }
            if (!overConfirm(mx, my)) confirm = null;
            return;
        }
        if (flyout != null && flyout.contains(mx, my)) {
            Tool t = flyout.toolAt(mx, my);
            if (t != null) editor.setTool(t);
            closePopups();
            return;
        }
        // правая кнопка по кнопке группы — её меню
        if (button == 1 && groupAt(mx, my) >= 0 && groups[groupAt(mx, my)].group.tools.size() > 1) {
            openFlyout(groupAt(mx, my), false);
            return;
        }
        if (picker != null || list != null || flyout != null) {
            if (picker != null && picker.mouseClicked(mx, my, button)) return;
            if (list != null && list.contains(mx, my)) {
                if (list.click(mx, my, button)) closePopups();
                return;
            }
            GuiButton owner = popupOwner;
            closePopups();
            // щелчок мимо окна только закрывает его; по другой кнопке — ещё и нажимает её
            GuiButton other = buttonAt(mx, my);
            if (other == null || other == owner) return;
        }
        if (angle != null) {
            angle.mouseClicked(mx, my, button);
            if (angle.isFocused()) return;
        }
        if (buttonAt(mx, my) != null || !view.contains(mx, my)) {
            super.mouseClicked(mx, my, button);
            return;
        }
        double x = eventX(), y = eventY();
        boolean space = Keyboard.isKeyDown(Keyboard.KEY_SPACE) && editor.editingText() == null;
        if (button == 2 || button == 0 && (editor.tool() == Tool.HAND || space)) {
            panButton = button;
            panX = x;
            panY = y;
            return;
        }
        if (button != 0) return;
        int mods = mods();
        long now = Minecraft.getSystemTime();
        if (now - lastClick < 350 && Math.abs(x - lastClickX) < 3 && Math.abs(y - lastClickY) < 3) {
            mods |= DrawingEditor.DOUBLE;
            lastClick = 0;
        } else {
            lastClick = now;
        }
        lastClickX = x;
        lastClickY = y;
        canvasDown = true;
        editor.press(view.docX(x), view.docY(y), mods);
    }

    @Override
    protected void mouseClickMove(int mx, int my, int button, long time) {
        double x = eventX(), y = eventY();
        if (picker != null) picker.mouseDragged(x, y);
        if (list != null) list.mouseDragged(my);
        if (panButton >= 0) {
            view.pan(x - panX, y - panY);
            panX = x;
            panY = y;
        } else if (canvasDown) {
            editor.drag(view.docX(x), view.docY(y), mods());
        }
    }

    @Override
    protected void mouseReleased(int mx, int my, int state) {
        super.mouseReleased(mx, my, state);
        if (state == 0) {
            holdGroup = -1;
            // меню, открытое удержанием: отпускание над пунктом выбирает его
            if (flyout != null && flyoutByHold) {
                Tool t = flyout.toolAt(mx, my);
                if (t != null) {
                    editor.setTool(t);
                    closePopups();
                }
                flyoutByHold = false;
            }
        }
        if (picker != null) picker.mouseReleased();
        if (list != null) list.mouseReleased();
        if (state == panButton) panButton = -1;
        if (canvasDown && state == 0) {
            canvasDown = false;
            editor.release(view.docX(eventX()), view.docY(eventY()), mods());
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || stage != Stage.READY || confirm != null) return;
        int dir = wheel > 0 ? 1 : -1;
        int mx = Mouse.getEventX() * width / mc.displayWidth, my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (list != null && list.contains(mx, my)) {
            list.scroll(dir);
            return;
        }
        if (picker != null && picker.contains(mx, my)) return;
        GuiButton b = buttonAt(mx, my);
        if (b instanceof GuiWidgets.Slider) {
            ((GuiWidgets.Slider) b).scroll(dir);
        } else if (b != null && b == font) {
            List<String> families = Shape.fontFamilies();
            int i = indexOfFont(families, editor.font());
            editor.setFont(families.get(Math.floorMod(i - dir, families.size())));
        } else if (angle != null && mx >= angle.x && mx < angle.x + angle.width && my >= angle.y - 4 && my < angle.y + 16) {
            editor.setAngle(Math.round(editor.angle()) + dir * (isShiftKeyDown() ? DrawingEditor.ROTATE_SNAP : 1));
        } else if (b == null && view.contains(mx, my)) {
            view.zoomAt(eventX(), eventY(), dir > 0 ? 1.25 : 0.8);
        }
    }

    // ===================================================================== Клавиатура

    @Override
    protected void keyTyped(char c, int code) throws IOException {
        if (stage != Stage.READY) {
            if (code == Keyboard.KEY_ESCAPE && stage != Stage.SAVING) close();
            return;
        }
        if (confirm != null) {
            // Enter — сохранить и выйти, Esc — остаться
            if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) answerConfirm(0);
            else if (code == Keyboard.KEY_ESCAPE) answerConfirm(2);
            return;
        }
        if (picker != null && picker.isTyping()) {
            picker.keyTyped(c, code);
            return;
        }
        if (code == Keyboard.KEY_ESCAPE && (picker != null || list != null || flyout != null)) {
            closePopups();
            return;
        }
        // список шрифтов с поиском: ввод — в поле поиска, Enter — первый найденный
        if (list != null && list.keyTyped(c, code)) {
            if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) closePopups();
            return;
        }
        if (angle != null && angle.isFocused()) {
            if (code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                angle.setFocused(false);
                return;
            }
            angle.textboxKeyTyped(c, code);
            try {
                editor.setAngle(Double.parseDouble(angle.getText().trim().replace(',', '.')));
            } catch (NumberFormatException e) {
                // недописанное число ("-", пусто) — ждём следующих символов
            }
            return;
        }
        int mods = mods();
        boolean typing = editor.editingText() != null;
        // буфер обмена системы при вводе текста: копия и вырезание выделенных букв, вставка (своя копия — с форматированием)
        if (typing && (mods & DrawingEditor.CTRL) != 0) {
            Key ck = key(code);
            if (ck == Key.V) {
                editor.pasteText(getClipboardString());
                return;
            }
            if (ck == Key.C || ck == Key.X) {
                String sel = ck == Key.C ? editor.copyText() : editor.cutText();
                if (sel != null) setClipboardString(sel);
                return;
            }
        }
        if (!typing && (mods & DrawingEditor.CTRL) != 0 && zoomKey(code)) return;
        Key k = key(code);
        if (k != null && editor.key(k, mods)) return;
        if (k == Key.ESCAPE) {
            cancel();
            return;
        }
        if (typing) editor.charTyped(c);
    }

    /** Ctrl+0 — вписать, Ctrl+плюс и Ctrl+минус — зум к центру холста. */
    private boolean zoomKey(int code) {
        double cx = (view.x0 + view.x1) / 2.0, cy = (view.y0 + view.y1) / 2.0;
        if (code == Keyboard.KEY_0 || code == Keyboard.KEY_NUMPAD0) {
            view.fit(editor.drawing().width(), editor.drawing().height());
        } else if (code == Keyboard.KEY_EQUALS || code == Keyboard.KEY_ADD) {
            view.zoomAt(cx, cy, 1.25);
        } else if (code == Keyboard.KEY_MINUS || code == Keyboard.KEY_SUBTRACT) {
            view.zoomAt(cx, cy, 0.8);
        } else {
            return false;
        }
        return true;
    }

    /** Клавиша для редактора: буквы — по физической клавише (работает в любой раскладке). */
    private static Key key(int code) {
        switch (code) {
            case Keyboard.KEY_DELETE: return Key.DELETE;
            case Keyboard.KEY_BACK: return Key.BACKSPACE;
            case Keyboard.KEY_RETURN:
            case Keyboard.KEY_NUMPADENTER: return Key.ENTER;
            case Keyboard.KEY_ESCAPE: return Key.ESCAPE;
            case Keyboard.KEY_LEFT: return Key.LEFT;
            case Keyboard.KEY_RIGHT: return Key.RIGHT;
            case Keyboard.KEY_UP: return Key.UP;
            case Keyboard.KEY_DOWN: return Key.DOWN;
            case Keyboard.KEY_HOME: return Key.HOME;
            case Keyboard.KEY_END: return Key.END;
            case Keyboard.KEY_LBRACKET: return Key.LBRACKET;
            case Keyboard.KEY_RBRACKET: return Key.RBRACKET;
            default: break;
        }
        String name = Keyboard.getKeyName(code);
        if (name != null && name.length() == 1 && name.charAt(0) >= 'A' && name.charAt(0) <= 'Z') return Key.valueOf(name);
        return null;
    }

    // ===================================================================== Рисование

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // мир за окном виден, как под ванильными экранами
        drawDefaultBackground();
        double mx = mouseX(), my = mouseY();
        boolean overPopup = picker != null && picker.contains(mouseX, mouseY) || list != null && list.contains(mouseX, mouseY)
            || flyout != null && flyout.contains(mouseX, mouseY) || confirm != null;
        if (holdGroup >= 0) {
            if (!Mouse.isButtonDown(0)) holdGroup = -1;
            else if (Minecraft.getSystemTime() - holdStart >= HOLD_MS && stage == Stage.READY) openFlyout(holdGroup, true);
        }
        if (stage == Stage.READY || stage == Stage.SAVING) {
            if (stage == Stage.READY) syncWidgets();
            boolean in = view.contains(mx, my) && !overPopup && buttonAt(mouseX, mouseY) == null;
            if (!canvasDown) editor.move(in ? view.docX(mx) : Double.NaN, in ? view.docY(my) : Double.NaN, mods());
            view.draw(editor, tile, lastOpacity / 100f, mx, my, in && panButton < 0 && stage == Stage.READY);
        }
        // панели
        drawRect(0, 0, width, TOP, DrawingWidgets.BAR);
        drawRect(0, TOP - 1, width, TOP, DrawingWidgets.BAR_EDGE);
        drawRect(0, height - BOTTOM, width, height, DrawingWidgets.BAR);
        drawRect(0, height - BOTTOM, width, height - BOTTOM + 1, DrawingWidgets.BAR_EDGE);
        if (stage == Stage.READY || stage == Stage.SAVING) {
            drawRect(0, TOP, left - 1, height - BOTTOM, DrawingWidgets.BAR);
            drawRect(left - 1, TOP, left, height - BOTTOM, DrawingWidgets.BAR_EDGE);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);

        if (stage == Stage.READY || stage == Stage.SAVING) {
            // кисть с палитрой — значок в углу над колонкой инструментов
            mc.getTextureManager().bindTexture(LOGO);
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.enableBlend();
            drawModalRectWithCustomSizedTexture((left - 16) / 2, 4, 0, 0, 16, 16, 16, 16);
            if (angle != null) {
                fontRenderer.drawStringWithShadow(I18n.format("minepapers.drawing.angle"), angleLabelX, 8, DrawingWidgets.TEXT);
                angle.drawTextBox();
            }
            fontRenderer.drawStringWithShadow(Math.round(view.zoom * 100 * scaleFactor()) + "%", zoomX, height - BOTTOM + 8, DrawingWidgets.TEXT);
            String doc = I18n.format("minepapers.drawing.docSize", editor.drawing().width(), editor.drawing().height());
            int dx = width - 4 - fontRenderer.getStringWidth(doc);
            if (dx > redo.x + 24) fontRenderer.drawStringWithShadow(doc, dx, height - BOTTOM + 8, DrawingWidgets.HINT);
            String missing = stage == Stage.READY ? editor.missingFont() : null;
            if (missing != null) {
                String note = fontRenderer.trimStringToWidth(I18n.format("minepapers.drawing.fontMissing", missing), clear.x - 4 - noteX);
                fontRenderer.drawStringWithShadow(note, noteX, 8, DrawingWidgets.ERROR);
            }
        }
        String status = stage == Stage.LOADING ? "minepapers.drawing.loading" : stage == Stage.FAILED ? "minepapers.drawing.loadFailed"
            : stage == Stage.SAVING ? "minepapers.drawing.saving" : null;
        if (status != null) {
            int cx = (view.x0 + view.x1) / 2, cy = (view.y0 + view.y1) / 2;
            String text = I18n.format(status);
            int tw = fontRenderer.getStringWidth(text);
            drawRect(cx - tw / 2 - 6, cy - 10, cx + tw / 2 + 6, cy + 10, 0xC0000000);
            drawCenteredString(fontRenderer, text, cx, cy - 4, stage == Stage.FAILED ? DrawingWidgets.ERROR : DrawingWidgets.TEXT);
        }

        if (picker != null) picker.draw(mc, mouseX, mouseY);
        if (list != null) list.draw(mc, mouseX, mouseY);
        if (flyout != null && editor != null) flyout.draw(mc, mouseX, mouseY, editor.tool());
        if (confirm != null) {
            // холст притемнён, плашка непрозрачная: под ней ничего не мешает читать
            drawRect(view.x0, view.y0, view.x1, view.y1, 0x8A000000);
            drawRect(confirmX0 - 1, confirmY0 - 1, confirmX1 + 1, confirmY1 + 1, 0xFF000000);
            drawRect(confirmX0, confirmY0, confirmX1, confirmY1, 0xF0202020);
            drawCenteredString(fontRenderer, I18n.format("minepapers.drawing.exit.title"), width / 2, confirmY0 + 7, DrawingWidgets.TEXT);
            for (GuiButton b : confirm) b.drawButton(mc, mouseX, mouseY, partialTicks);
        }
        if (stage == Stage.READY && picker == null && list == null && flyout == null && confirm == null && !canvasDown && panButton < 0) drawTooltips(mouseX, mouseY);
    }

    /** Масштаб интерфейса: зум в процентах — пиксели экрана на пиксель документа. */
    private int scaleFactor() {
        return new ScaledResolution(mc).getScaleFactor();
    }

    /** Подсказки только там, где без них непонятно: инструменты (название, клавиша и строка пояснения), кнопки-иконки и два неочевидных поля. */
    private void drawTooltips(int mx, int my) {
        GuiButton b = buttonAt(mx, my);
        if (b == null || b instanceof GuiWidgets.Slider && ((GuiWidgets.Slider) b).isDragging()) return;
        String key = "minepapers.drawing.";
        if (b.id >= ID_TOOL && b.id < ID_TOOL + groups.length) {
            Tool t = groups[b.id - ID_TOOL].shown;
            String name = key + "tool." + t.name().toLowerCase(Locale.ROOT);
            tooltip(mx, my, I18n.format(name) + " (" + t.hotkey().name() + ")", I18n.format(name + ".tip"));
            return;
        }
        switch (b.id) {
            case ID_COLOR: tooltip(mx, my, I18n.format(key + "color")); break;
            case ID_FILL: tooltip(mx, my, I18n.format(key + "fill")); break;
            case ID_BOLD: tooltip(mx, my, I18n.format(key + "bold")); break;
            case ID_ITALIC: tooltip(mx, my, I18n.format(key + "italic")); break;
            case ID_OPACITY: tooltip(mx, my, I18n.format(key + "opacity.tip")); break;
            case ID_FIT: tooltip(mx, my, I18n.format(key + "fit") + " (Ctrl+0)"); break;
            case ID_PPB: tooltip(mx, my, I18n.format(key + "ppb.tip")); break;
            case ID_UNDO: tooltip(mx, my, I18n.format(key + "undo")); break;
            case ID_REDO: tooltip(mx, my, I18n.format(key + "redo")); break;
            default: break;
        }
    }

    private void tooltip(int x, int y, String... lines) {
        drawHoveringText(Arrays.asList(lines), x, y, fontRenderer);
    }
}
