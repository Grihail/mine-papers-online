package com.grihail.minepapers.client;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.client.DrawingSession.Stage;
import com.grihail.minepapers.drawing.DrawingEditor;
import com.grihail.minepapers.drawing.DrawingEditor.Group;
import com.grihail.minepapers.drawing.DrawingEditor.Key;
import com.grihail.minepapers.drawing.DrawingEditor.Prop;
import com.grihail.minepapers.drawing.DrawingEditor.Tool;
import com.grihail.minepapers.drawing.Shape;
import com.grihail.minepapers.network.PacketCloseDrawing;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.picture.PictureFrame;
import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
//? if >=26.1 {
/*import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
*///?}

/** Редактор рисунка поверх картины (кисть с палитрой), во весь экран. Слева — инструменты, сверху — свойства инструмента или выделенных объектов и "Сохранить" / "Отмена", снизу — прозрачность картины под рисунком, зум, разрешение, отмена и повтор. Вся логика — в общих DrawingEditor (правка) и DrawingSession (загрузка, сохранение), окно рисует (DrawingCanvas, общие DrawingPicker и DrawingMenus) и переводит ввод в координаты документа. Открывает его сервер (PacketDrawingOpened -> open); закрытие без сохранения снимает замок (PacketCloseDrawing), сохранение снимает его само (PacketSaveDrawing). */
public class GuiDrawing extends Screen {

    /** Высота верхней и нижней панелей, шаг кнопок инструментов. */
    private static final int TOP = 24, BOTTOM = 24, STEP = 22;
    /** Сколько держать левую кнопку на кнопке группы, чтобы открылось её меню, мс. */
    private static final long HOLD_MS = 300;

    private static final ResourceLocation LOGO = MinePapers.id("textures/item/paint_brush.png");

    private final int entityId;
    private final PictureFrame tile;
    private final DrawingSession session;
    /** Редактор документа (session.editor), когда он загружен. */
    private DrawingEditor editor;
    private final DrawingCanvas view = new DrawingCanvas();
    private boolean fitted;

    private final DrawingWidgets.GroupButton[] groups = new DrawingWidgets.GroupButton[Group.values().length];
    /** Меню группы инструментов; держат кнопку группы (номер, -1 — нет) с момента holdStart; меню открыто удержанием (тогда отпускание над пунктом выбирает его). */
    private DrawingMenus.ToolFlyout flyout;
    private int holdGroup = -1;
    private long holdStart;
    private boolean flyoutByHold;
    private GuiWidgets.Small save, cancel, clear;
    private GuiWidgets.Slider opacity;
    private GuiWidgets.Small ppb;
    private DrawingWidgets.IconToggle fit, undo, redo;
    private int zoomX, left;

    /** Верхняя панель пересобирается, когда меняется её набор полей (ключ topKey). */
    private final List<AbstractWidget> topWidgets = new ArrayList<AbstractWidget>();
    private String topKey;
    private DrawingWidgets.Swatch color, fill;
    private GuiWidgets.Slider size, tolerance, fontSize;
    private GuiWidgets.Small fontBox;
    private DrawingWidgets.IconToggle bold, italic;
    /** Угол выделенных объектов, градусы; null — поля нет. */
    private EditBox angle;
    private int angleLabelX;
    private int noteX;

    private DrawingColorPicker picker;
    /** Окно "Выйти без сохранения?" по центру экрана (null — закрыто): сохранить, не сохранять, остаться; рамка окна. */
    private GuiWidgets.Small[] confirm;
    private int confirmX0, confirmY0, confirmX1, confirmY1;
    private DrawingMenus.ListPopup list;
    /** Поле поиска списка шрифтов (null — у списка его нет). */
    private EditBox listSearch;
    /** Кнопка, открывшая всплывающее окно: повторный щелчок по ней его только закрывает. */
    private AbstractWidget popupOwner;

    /** Панорама: какой кнопкой мыши (-1 — нет) и где была мышь. */
    private int panButton = -1;
    private double panX, panY;
    /** Левая кнопка нажата на холсте и передана редактору. */
    private boolean canvasDown;
    /** Ползунок, который тянут мышью: его значение окно не трогает. */
    private GuiWidgets.Slider dragged;
    private long lastClick;
    private double lastClickX, lastClickY;

    /** Последнее событие мыши и клавиатуры — его же получают поля ввода (они не дети окна, ввод им раздаёт окно). */
    //? if >=26.1 {
    /*private MouseButtonEvent mouseEvent;
    private boolean mouseDouble;
    private KeyEvent keyEvent;
    private CharacterEvent charEvent;
    *///?} else {
    private int mouseButton, keyCode, keyScan, keyMods, charMods;
    private char charTyped;
    //?}

    private GuiDrawing(int entityId, PictureFrame tile) {
        super(Component.translatable("item.minepapers.paint_brush"));
        this.entityId = entityId;
        this.tile = tile;
        this.session = new DrawingSession(entityId, tile);
    }

    /** Сервер разрешил рисовать на картине entityId. Клиентский поток. Картины на клиенте уже нет — сразу снимаем замок. */
    public static void open(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        Entity entity = mc.level != null ? mc.level.getEntity(entityId) : null;
        if (!(entity instanceof EntityPicture picture)) {
            MinePapers.platform.sendToServer(new PacketCloseDrawing(entityId));
            return;
        }
        ModClient.setScreen(new GuiDrawing(entityId, picture.frame));
    }

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    // ===================================================================== Загрузка и сохранение

    /** Документ загрузился (DrawingSession.tryLoad). */
    private void loaded() {
        editor = session.editor;
        rebuildWidgets();
    }

    /** "Сохранить" (DrawingSession.save): окно остаётся открытым. */
    private void save() {
        closePopups();
        session.save(minecraft, () -> {});
    }

    /** "Сохранить" в окне выхода: окно закрывается, когда файлы ушли. */
    private void saveAndClose() {
        closePopups();
        session.save(minecraft, this::close);
    }

    private void close() {
        if (ModClient.screen() == this) ModClient.setScreen(null);
    }

    @Override
    public void removed() {
        view.dispose();
        if (minecraft.getConnection() != null) MinePapers.platform.sendToServer(new PacketCloseDrawing(entityId));
    }

    @Override
    public void tick() {
        Entity entity = minecraft.level != null ? minecraft.level.getEntity(entityId) : null;
        if (!(entity instanceof EntityPicture) && session.stage != Stage.SAVING) {
            close();
            return;
        }
        if (session.tryLoad(view)) loaded();
        //? if <1.20.2 {
        /*// до 1.20.2 курсор полей мигает по тикам
        if (picker != null) picker.hex.tick();
        if (listSearch != null) listSearch.tick();
        if (angle != null) angle.tick();
        *///?}
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ===================================================================== Раскладка

    @Override
    protected void init() {
        topWidgets.clear();
        topKey = null;
        closePopups();
        dragged = null;
        cancel = addRenderableWidget(new GuiWidgets.Small(width - 3 - 54, 2, 54, 20, Component.literal(tr("minepapers.drawing.cancel")), -1, () -> {
            if (session.stage != Stage.SAVING) cancel();
        }));
        save = addRenderableWidget(new GuiWidgets.Small(cancel.getX() - 2 - 54, 2, 54, 20, Component.literal(tr("minepapers.drawing.save")), -1,
            ready(this::save)));
        String clearText = tr("minepapers.drawing.clear");
        int clearW = Math.max(54, font.width(clearText) + 10);
        clear = addRenderableWidget(new GuiWidgets.Small(save.getX() - 2 - clearW, 2, clearW, 20, Component.literal(clearText), -1, ready(() -> {
            closePopups();
            int[] s = session.clear();
            view.fit(s[0], s[1]);
        })));
        if (!session.hasEditor()) {
            save.visible = false;
            clear.visible = false;
            view.setArea(0, TOP, width, height - BOTTOM);
            return;
        }

        int rows = Math.max(1, (height - TOP - BOTTOM - 4) / STEP), cols = (groups.length + rows - 1) / rows;
        for (int i = 0; i < groups.length; i++) {
            final int index = i;
            groups[i] = addRenderableWidget(new DrawingWidgets.GroupButton(3 + i / rows * STEP, TOP + 3 + i % rows * STEP, Group.values()[i],
                ready(() -> pressGroup(index))));
        }
        left = 3 + cols * STEP + 2;
        view.setArea(left, TOP, width, height - BOTTOM);

        int by = height - BOTTOM + 2, x = left;
        opacity = addRenderableWidget(new GuiWidgets.Slider(x, by, 110, 0, 100, (v, d) -> v + d * 5, DrawingSession.lastOpacity,
            v -> Component.literal(tr("minepapers.drawing.opacity.label", v)), v -> DrawingSession.lastOpacity = v));
        x += 114;
        fit = addRenderableWidget(new DrawingWidgets.IconToggle(x, by, DrawingPaint.ICON_FIT, 1,
            ready(() -> view.fit(editor.drawing().width(), editor.drawing().height()))));
        zoomX = x + 24;
        x += 24 + 34;
        ppb = addRenderableWidget(new GuiWidgets.Small(x, by, 84, 20, Component.empty(), -1, ready(this::openPpbList)));
        x += 88;
        undo = addRenderableWidget(new DrawingWidgets.IconToggle(x, by, DrawingPaint.ICON_UNDO, 1, ready(() -> editor.undo())));
        redo = addRenderableWidget(new DrawingWidgets.IconToggle(x + 22, by, DrawingPaint.ICON_REDO, 1, ready(() -> editor.redo())));

        if (!fitted) {
            view.fit(editor.drawing().width(), editor.drawing().height());
            fitted = true;
        }
        layoutTop();
        // окно выхода остаётся по центру при смене размера экрана
        if (confirm != null) openConfirm();
    }

    /** Действие кнопки, пока документ открыт и не сохраняется. */
    private Runnable ready(Runnable action) {
        return () -> {
            if (session.stage == Stage.READY) action.run();
        };
    }

    /** Поля верхней панели по props() редактора: цвет, заливка, размер, допуск, шрифт (семейство, кегль, жирный, курсив). */
    private void layoutTop() {
        EnumSet<Prop> props = editor.props();
        Tool tool = editor.tool();
        boolean toolSize = editor.selection().isEmpty() && editor.editingText() == null;
        String key = props + "|" + (toolSize ? tool : "sel");
        if (key.equals(topKey)) return;
        topKey = key;
        topWidgets.forEach(this::removeWidget);
        topWidgets.clear();
        color = fill = null;
        size = tolerance = fontSize = null;
        fontBox = null;
        bold = italic = null;
        angle = null;

        int x = left, y = 2;
        int angleW = props.contains(Prop.ANGLE) ? font.width(tr("minepapers.drawing.angle")) + 4 + 36 + 4 : 0;
        if (props.contains(Prop.COLOR)) {
            color = top(new DrawingWidgets.Swatch(x, y, ready(() -> openPicker(color, false))));
            x += 22;
        }
        if (props.contains(Prop.FILL)) {
            fill = top(new DrawingWidgets.Swatch(x, y, ready(() -> openPicker(fill, true))));
            x += 22;
        }
        if (props.contains(Prop.SIZE)) {
            float min = 1, max = 256;
            if (toolSize && tool == Tool.PENCIL) max = 64;
            else if (!toolSize || tool.shape() != null) {
                min = 0;
                max = Shape.MAX_WIDTH;
            }
            size = top(new CurveSlider(x + 2, y, 92, min, max, "minepapers.drawing.size.label", () -> editor.size(), v -> editor.setSize((float) v)));
            x += 98;
        }
        if (props.contains(Prop.TOLERANCE)) {
            tolerance = top(new GuiWidgets.Slider(x + 2, y, 100, 0, 100, (v, d) -> v + d, editor.tolerance(),
                v -> Component.literal(tr("minepapers.drawing.tolerance.label", v)), v -> editor.setTolerance(v)));
            x += 106;
        }
        if (props.contains(Prop.FONT)) {
            int room = clear.getX() - 4 - (x + 2) - 84 - 44 - angleW;
            int fw = Math.max(50, Math.min(110, room));
            fontBox = top(new GuiWidgets.Small(x + 2, y, fw, 20, Component.empty(), -1, ready(this::openFontList)));
            x += fw + 4;
            fontSize = top(new CurveSlider(x, y, 82, Shape.MIN_FONT_SIZE, Shape.MAX_FONT_SIZE, "minepapers.drawing.fontSize.label",
                () -> editor.fontSize(), v -> editor.setFontSize((float) v)));
            x += 84;
            bold = top(new DrawingWidgets.IconToggle(x, y, DrawingPaint.ICON_BOLD, 1, ready(() -> editor.setBold(!editor.bold()))));
            italic = top(new DrawingWidgets.IconToggle(x + 22, y, DrawingPaint.ICON_ITALIC, 1, ready(() -> editor.setItalic(!editor.italic()))));
            x += 44;
        }
        if (props.contains(Prop.ANGLE)) {
            angleLabelX = x + 4;
            angle = new EditBox(font, angleLabelX + angleW - 36 - 4, y + 4, 34, 12, Component.empty());
            angle.setMaxLength(7);
            x += angleW;
        }
        noteX = x + 4;
    }

    private <T extends AbstractWidget> T top(T w) {
        topWidgets.add(w);
        return addRenderableWidget(w);
    }

    /** Ползунок со значением min + (max - min) * t^2 по позиции 0..CURVE: мелкие значения точнее. Подпись — текущее значение редактора, если ползунок стоит на нём. */
    private static final class CurveSlider extends GuiWidgets.Slider {
        final float min, max;
        final DoubleSupplier get;

        CurveSlider(int x, int y, int w, float min, float max, String labelKey, DoubleSupplier get, DoubleConsumer set) {
            super(x, y, w, 0, DrawingSession.CURVE, (p, d) -> DrawingSession.curveStep(p, d, min, max),
                DrawingSession.curvePos(get.getAsDouble(), min, max),
                p -> Component.literal(tr(labelKey, DrawingSession.number(p == DrawingSession.curvePos(get.getAsDouble(), min, max) ? get.getAsDouble()
                    : DrawingSession.curveValue(p, min, max)))),
                p -> set.accept(DrawingSession.curveValue(p, min, max)));
            this.min = min;
            this.max = max;
            this.get = get;
        }

        /** Показать значение редактора. */
        void sync() {
            setInt(DrawingSession.curvePos(get.getAsDouble(), min, max));
        }
    }

    /** Кнопки и подписи — по состоянию редактора (каждый кадр). */
    private void syncWidgets() {
        layoutTop();
        Tool tool = editor.tool();
        for (DrawingWidgets.GroupButton g : groups) {
            g.shown = editor.groupTool(g.group);
            g.checked = tool.group() == g.group;
        }
        session.rememberTools();
        if (color != null) color.color = editor.color();
        if (fill != null) {
            fill.color = editor.fill();
            fill.none = fill.color == 0;
        }
        if (size != null && size != dragged) ((CurveSlider) size).sync();
        if (fontSize != null && fontSize != dragged) ((CurveSlider) fontSize).sync();
        if (tolerance != null && tolerance != dragged) tolerance.setInt(editor.tolerance());
        if (fontBox != null) fontBox.setMessage(Component.literal(font.plainSubstrByWidth(editor.font(), fontBox.getWidth() - 8)));
        if (angle != null && !angle.isFocused()) {
            String a = DrawingSession.number(editor.angle());
            if (!a.equals(angle.getValue())) angle.setValue(a);
        }
        if (bold != null) bold.checked = editor.bold();
        if (italic != null) italic.checked = editor.italic();
        opacity.visible = DrawingView.shownVariant(tile) != null;
        ppb.setMessage(Component.literal(tr("minepapers.drawing.ppb.label", session.currentPpb())));
        undo.active = editor.canUndo();
        redo.active = editor.canRedo();
        if (picker != null) picker.sync(picker.fill ? editor.fill() : editor.color());
        editor.setPickTolerance(4 / view.zoom);
    }

    // ===================================================================== Кнопки и всплывающие окна

    /** Щелчок по кнопке группы i: её текущий инструмент; удержание откроет меню группы (drawBack). */
    private void pressGroup(int i) {
        editor.setTool(editor.groupTool(groups[i].group));
        holdGroup = groups[i].group.tools.size() > 1 ? i : -1;
        holdStart = System.currentTimeMillis();
    }

    private void openPicker(AbstractWidget owner, boolean isFill) {
        picker = new DrawingColorPicker(Math.min(owner.getX(), width - DrawingColorPicker.WIDTH - 2), TOP, isFill, isFill ? editor.fill() : editor.color(),
            c -> {
                if (isFill) editor.setFill(c);
                else editor.setColor(c);
            });
        popupOwner = owner;
    }

    private void openFontList() {
        List<String> families = Shape.fontFamilies();
        int rows = (height - TOP - 8) / DrawingMenus.ListPopup.ROW;
        openList(new DrawingMenus.ListPopup(fontBox.getX(), TOP, Math.max(fontBox.getWidth(), 150), rows - 1, families,
            DrawingSession.indexOfFont(families, editor.font()), true, i -> editor.setFont(families.get(i))));
        popupOwner = fontBox;
    }

    private void openPpbList() {
        final int[] choices = session.ppbChoices();
        List<String> names = new ArrayList<String>();
        int current = -1;
        for (int i = 0; i < choices.length; i++) {
            int[] s = session.docSizeAt(choices[i]);
            names.add(tr("minepapers.drawing.ppb.label", choices[i]) + "  " + tr("minepapers.drawing.docSize", s[0], s[1]));
            if (choices[i] == session.currentPpb()) current = i;
        }
        int w = 180, top = ppb.getY() - 2 - (choices.length * DrawingMenus.ListPopup.ROW + 4);
        openList(new DrawingMenus.ListPopup(ppb.getX(), top, w, choices.length, names, current, false, i -> session.setPpb(choices[i])));
        popupOwner = ppb;
    }

    /** Список (шрифты, пиксели на блок); у списка с поиском — поле поиска в фокусе. */
    private void openList(DrawingMenus.ListPopup popup) {
        list = popup;
        listSearch = null;
        if (popup.search) {
            listSearch = new EditBox(font, popup.x + DrawingMenus.ListPopup.SEARCH_X, popup.y + DrawingMenus.ListPopup.SEARCH_Y, popup.width - 6,
                DrawingMenus.ListPopup.SEARCH_H, Component.empty());
            listSearch.setFocused(true);
            listSearch.setMaxLength(64);
        }
    }

    /** "Отмена" и Esc: выйти без сохранения; есть несохранённые изменения — сначала спросить. */
    private void cancel() {
        if (session.hasChanges()) openConfirm();
        else close();
    }

    /** Есть несохранённые изменения: спросить, выйти ли без сохранения. */
    private void openConfirm() {
        closePopups();
        String[] keys = { "minepapers.drawing.exit.save", "minepapers.drawing.exit.discard", "minepapers.drawing.exit.stay" };
        confirm = new GuiWidgets.Small[keys.length];
        int[] w = new int[keys.length];
        int sum = 0;
        for (int i = 0; i < keys.length; i++) {
            w[i] = Math.max(44, font.width(tr(keys[i])) + 10);
            sum += w[i] + (i > 0 ? 2 : 0);
        }
        int boxW = Math.max(sum, font.width(tr("minepapers.drawing.exit.title"))) + 12, boxH = 48;
        confirmX0 = (width - boxW) / 2;
        confirmX1 = confirmX0 + boxW;
        confirmY0 = (height - boxH) / 2;
        confirmY1 = confirmY0 + boxH;
        int x = (width - sum) / 2;
        for (int i = 0; i < keys.length; i++) {
            confirm[i] = new GuiWidgets.Small(x, confirmY0 + 22, w[i], 20, Component.literal(tr(keys[i])), -1, () -> {});
            x += w[i] + 2;
        }
    }

    /** Ответ в окне выхода: 0 — сохранить, 1 — выйти без сохранения, 2 — остаться. */
    private void answerConfirm(int i) {
        confirm = null;
        if (i == 0) saveAndClose();
        else if (i == 1) close();
    }

    private boolean overConfirm(double mx, double my) {
        return confirm != null && mx >= confirmX0 && my >= confirmY0 && mx < confirmX1 && my < confirmY1;
    }

    private void closePopups() {
        picker = null;
        list = null;
        listSearch = null;
        flyout = null;
        popupOwner = null;
    }

    /** Меню группы i справа от её кнопки. */
    private void openFlyout(int i, boolean byHold) {
        closePopups();
        DrawingWidgets.GroupButton g = groups[i];
        flyout = new DrawingMenus.ToolFlyout(g.group, g.getX() + g.getWidth() + 2, g.getY(), height, DrawingWidgets.PAINT, t -> tr(DrawingMenus.toolKey(t)));
        flyoutByHold = byHold;
        popupOwner = g;
        holdGroup = -1;
    }

    private int groupAt(double mx, double my) {
        AbstractWidget w = widgetAt(mx, my);
        for (int i = 0; i < groups.length; i++) {
            if (w != null && w == groups[i]) return i;
        }
        return -1;
    }

    // ===================================================================== Мышь

    /** Мышь в единицах GUI с дробной частью (int из render огрубляет точку при крупном масштабе интерфейса). */
    private double mouseX() {
        return minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
    }

    private double mouseY() {
        return minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
    }

    private static int mods() {
        int m = 0;
        if (ModClient.shiftDown()) m |= DrawingEditor.SHIFT;
        if (ModClient.keyDown(InputConstants.KEY_LCONTROL) || ModClient.keyDown(InputConstants.KEY_RCONTROL)) m |= DrawingEditor.CTRL;
        if (ModClient.keyDown(InputConstants.KEY_LALT) || ModClient.keyDown(InputConstants.KEY_RALT)) m |= DrawingEditor.ALT;
        return m;
    }

    /** Кнопка окна под мышью, в том числе выключенная (по ней холст не рисуется). */
    private AbstractWidget widgetAt(double mx, double my) {
        for (var child : children()) {
            if (child instanceof AbstractWidget w && w.visible && mx >= w.getX() && my >= w.getY() && mx < w.getX() + w.getWidth()
                && my < w.getY() + w.getHeight()) return w;
        }
        return null;
    }

    private static boolean over(AbstractWidget w, double mx, double my) {
        return mx >= w.getX() && my >= w.getY() && mx < w.getX() + w.getWidth() && my < w.getY() + w.getHeight();
    }

    /** Кнопка мыши: 0 — левая, 1 — правая, 2 — средняя (с 26.3 номера у игры другие). */
    private static int button(int raw) {
        return raw == InputConstants.MOUSE_BUTTON_LEFT ? 0 : raw == InputConstants.MOUSE_BUTTON_RIGHT ? 1 : raw == InputConstants.MOUSE_BUTTON_MIDDLE ? 2 : raw + 10;
    }

    /** Щелчок по полю ввода: фокус — у поля под мышью, курсор — к месту щелчка. */
    private void clickField(EditBox f, double mx, double my) {
        boolean in = over(f, mx, my);
        f.setFocused(in);
        if (!in) return;
        //? if >=26.1 {
        /*f.mouseClicked(mouseEvent, mouseDouble);
        *///?} else {
        f.mouseClicked(mx, my, mouseButton);
        //?}
    }

    /** Нажатие клавиши (keyEvent) — полю f. */
    private void keyField(EditBox f) {
        //? if >=26.1 {
        /*f.keyPressed(keyEvent);
        *///?} else {
        f.keyPressed(keyCode, keyScan, keyMods);
        //?}
    }

    /** Набранный символ (charEvent) — полю f. */
    private void charField(EditBox f) {
        //? if >=26.1 {
        /*f.charTyped(charEvent);
        *///?} else {
        f.charTyped(charTyped, charMods);
        //?}
    }

    //? if >=26.1 {
    /*@Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        mouseEvent = event;
        mouseDouble = doubleClick;
        return onClick(event.x(), event.y(), button(event.button()), () -> super.mouseClicked(event, doubleClick));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return onDrag(event.x(), event.y(), () -> super.mouseDragged(event, dragX, dragY));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return onRelease(event.x(), event.y(), button(event.button()), () -> super.mouseReleased(event));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        keyEvent = event;
        return onKey(event.key());
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        charEvent = event;
        return onChar(Character.toChars(event.codepoint()));
    }
    *///?} else {
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mouseButton = button;
        return onClick(mouseX, mouseY, button(button), () -> super.mouseClicked(mouseX, mouseY, button));
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return onDrag(mouseX, mouseY, () -> super.mouseDragged(mouseX, mouseY, button, dragX, dragY));
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return onRelease(mouseX, mouseY, button(button), () -> super.mouseReleased(mouseX, mouseY, button));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        this.keyCode = keyCode;
        this.keyScan = scanCode;
        this.keyMods = modifiers;
        return onKey(keyCode);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        charTyped = c;
        charMods = modifiers;
        return onChar(new char[] { c });
    }
    //?}

    @Override
    //? if >=1.20.2 {
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
    //?} else {
    /*public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
    *///?}
        onScroll(mouseX, mouseY, scrollY);
        return true;
    }

    /** Нажатие кнопки мыши button (0 — левая, 1 — правая, 2 — средняя); vanilla — обычная обработка окна (его кнопки). */
    private boolean onClick(double mx, double my, int button, BooleanSupplier vanilla) {
        if (session.stage != Stage.READY) return vanilla.getAsBoolean();
        if (confirm != null) {
            // окно выхода модальное: щелчок мимо — остаться
            if (button == 0) {
                for (int i = 0; i < confirm.length; i++) {
                    if (over(confirm[i], mx, my)) {
                        confirm[i].playDownSound(minecraft.getSoundManager());
                        answerConfirm(i);
                        return true;
                    }
                }
            }
            if (!overConfirm(mx, my)) confirm = null;
            return true;
        }
        if (flyout != null && flyout.contains(mx, my)) {
            Tool t = flyout.toolAt(mx, my);
            if (t != null) editor.setTool(t);
            closePopups();
            return true;
        }
        // правая кнопка по кнопке группы — её меню
        int group = groupAt(mx, my);
        if (button == 1 && group >= 0 && groups[group].group.tools.size() > 1) {
            openFlyout(group, false);
            return true;
        }
        if (picker != null || list != null || flyout != null) {
            if (picker != null && picker.contains(mx, my)) {
                clickField(picker.hex, mx, my);
                if (button == 0) picker.press(mx, my);
                return true;
            }
            if (list != null && list.contains(mx, my)) {
                if (listSearch != null) clickField(listSearch, mx, my);
                if (button == 0 && list.click(mx, my)) closePopups();
                return true;
            }
            AbstractWidget owner = popupOwner;
            closePopups();
            // щелчок мимо окна только закрывает его; по другой кнопке — ещё и нажимает её
            AbstractWidget other = widgetAt(mx, my);
            if (other == null || other == owner) return true;
        }
        if (angle != null) {
            clickField(angle, mx, my);
            if (angle.isFocused()) return true;
        }
        AbstractWidget w = widgetAt(mx, my);
        if (w != null || !view.contains(mx, my)) {
            boolean handled = vanilla.getAsBoolean();
            if (button == 0 && w instanceof GuiWidgets.Slider s && s.active) dragged = s;
            return handled;
        }
        boolean space = ModClient.keyDown(InputConstants.KEY_SPACE) && editor.editingText() == null;
        if (button == 2 || button == 0 && (editor.tool() == Tool.HAND || space)) {
            panButton = button;
            panX = mx;
            panY = my;
            return true;
        }
        if (button != 0) return true;
        int mods = mods();
        long now = System.currentTimeMillis();
        if (now - lastClick < 350 && Math.abs(mx - lastClickX) < 3 && Math.abs(my - lastClickY) < 3) {
            mods |= DrawingEditor.DOUBLE;
            lastClick = 0;
        } else {
            lastClick = now;
        }
        lastClickX = mx;
        lastClickY = my;
        canvasDown = true;
        editor.press(view.docX(mx), view.docY(my), mods);
        return true;
    }

    private boolean onDrag(double mx, double my, BooleanSupplier vanilla) {
        // ползунки тянет обычная обработка окна
        vanilla.getAsBoolean();
        if (picker != null) picker.drag(mx, my);
        if (list != null) list.drag(my);
        if (panButton >= 0) {
            view.pan(mx - panX, my - panY);
            panX = mx;
            panY = my;
        } else if (canvasDown) {
            editor.drag(view.docX(mx), view.docY(my), mods());
        }
        return true;
    }

    private boolean onRelease(double mx, double my, int button, BooleanSupplier vanilla) {
        vanilla.getAsBoolean();
        if (button == 0) {
            dragged = null;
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
        if (picker != null) picker.release();
        if (list != null) list.release();
        if (button == panButton) panButton = -1;
        if (canvasDown && button == 0) {
            canvasDown = false;
            editor.release(view.docX(mx), view.docY(my), mods());
        }
        return true;
    }

    private void onScroll(double mx, double my, double scroll) {
        if (scroll == 0 || session.stage != Stage.READY || confirm != null) return;
        int dir = scroll > 0 ? 1 : -1;
        if (list != null && list.contains(mx, my)) {
            list.scroll(dir);
            return;
        }
        if (picker != null && picker.contains(mx, my)) return;
        AbstractWidget w = widgetAt(mx, my);
        if (w instanceof GuiWidgets.Slider s) {
            s.scroll(dir);
        } else if (w != null && w == fontBox) {
            List<String> families = Shape.fontFamilies();
            int i = DrawingSession.indexOfFont(families, editor.font());
            editor.setFont(families.get(Math.floorMod(i - dir, families.size())));
        } else if (angle != null && mx >= angle.getX() && mx < angle.getX() + angle.getWidth() && my >= angle.getY() - 4 && my < angle.getY() + 16) {
            editor.setAngle(Math.round(editor.angle()) + dir * (ModClient.shiftDown() ? DrawingEditor.ROTATE_SNAP : 1));
        } else if (w == null && view.contains(mx, my)) {
            view.zoomAt(mx, my, dir > 0 ? 1.25 : 0.8);
        }
    }

    // ===================================================================== Клавиатура

    private static boolean enter(int code) {
        return code == InputConstants.KEY_RETURN || code == InputConstants.KEY_NUMPADENTER;
    }

    /** Нажатие клавиши code (InputConstants.KEY_*); символы приходят отдельно (onChar). */
    private boolean onKey(int code) {
        if (session.stage != Stage.READY) {
            if (code == InputConstants.KEY_ESCAPE && session.stage != Stage.SAVING) close();
            return true;
        }
        if (confirm != null) {
            // Enter — сохранить и выйти, Esc — остаться
            if (enter(code)) answerConfirm(0);
            else if (code == InputConstants.KEY_ESCAPE) answerConfirm(2);
            return true;
        }
        if (picker != null && picker.hex.isFocused()) {
            if (enter(code) || code == InputConstants.KEY_ESCAPE) {
                picker.unfocus();
            } else {
                keyField(picker.hex);
                picker.typed();
            }
            return true;
        }
        if (code == InputConstants.KEY_ESCAPE && (picker != null || list != null || flyout != null)) {
            closePopups();
            return true;
        }
        // список шрифтов с поиском: ввод — в поле поиска, Enter — первый найденный
        if (list != null && listSearch != null) {
            if (enter(code)) {
                list.pickFirst();
                closePopups();
                return true;
            }
            keyField(listSearch);
            list.filter(listSearch.getValue());
            return true;
        }
        if (angle != null && angle.isFocused()) {
            if (code == InputConstants.KEY_ESCAPE || enter(code)) {
                angle.setFocused(false);
                return true;
            }
            keyField(angle);
            angleTyped();
            return true;
        }
        int mods = mods();
        boolean typing = editor.editingText() != null;
        // буфер обмена системы при вводе текста: копия и вырезание выделенных букв, вставка (своя копия — с форматированием)
        if (typing && (mods & DrawingEditor.CTRL) != 0) {
            Key ck = key(code);
            if (ck == Key.V) {
                editor.pasteText(minecraft.keyboardHandler.getClipboard());
                return true;
            }
            if (ck == Key.C || ck == Key.X) {
                String sel = ck == Key.C ? editor.copyText() : editor.cutText();
                if (sel != null) minecraft.keyboardHandler.setClipboard(sel);
                return true;
            }
        }
        if (!typing && (mods & DrawingEditor.CTRL) != 0 && zoomKey(code)) return true;
        Key k = key(code);
        if (k != null && editor.key(k, mods)) return true;
        if (k == Key.ESCAPE) cancel();
        return true;
    }

    /** Набранный символ (из одной или двух половинок UTF-16): полю в фокусе или тексту, который редактируют. */
    private boolean onChar(char[] chars) {
        if (session.stage != Stage.READY || confirm != null) return true;
        if (picker != null && picker.hex.isFocused()) {
            charField(picker.hex);
            picker.typed();
            return true;
        }
        if (list != null && listSearch != null) {
            charField(listSearch);
            list.filter(listSearch.getValue());
            return true;
        }
        if (angle != null && angle.isFocused()) {
            charField(angle);
            angleTyped();
            return true;
        }
        if (editor.editingText() != null) {
            for (char c : chars) editor.charTyped(c);
        }
        return true;
    }

    /** Текст поля угла поменялся. */
    private void angleTyped() {
        try {
            editor.setAngle(Double.parseDouble(angle.getValue().trim().replace(',', '.')));
        } catch (NumberFormatException e) {
            // недописанное число ("-", пусто) — ждём следующих символов
        }
    }

    /** Ctrl+0 — вписать, Ctrl+плюс и Ctrl+минус — зум к центру холста. Минус на цифровой клавиатуре — перед плюсом (и у GLFW, и с 26.3). */
    private boolean zoomKey(int code) {
        if (code == InputConstants.KEY_0 || code == InputConstants.KEY_NUMPAD0) {
            view.fit(editor.drawing().width(), editor.drawing().height());
        } else if (code == InputConstants.KEY_EQUALS || code == InputConstants.KEY_ADD) {
            view.zoomCenter(true);
        } else if (code == InputConstants.KEY_MINUS || code == InputConstants.KEY_ADD - 1) {
            view.zoomCenter(false);
        } else {
            return false;
        }
        return true;
    }

    /** Клавиша для редактора: буквы — по физической клавише (работает в любой раскладке). */
    private static Key key(int code) {
        switch (code) {
            case InputConstants.KEY_DELETE: return Key.DELETE;
            case InputConstants.KEY_BACKSPACE: return Key.BACKSPACE;
            case InputConstants.KEY_RETURN:
            case InputConstants.KEY_NUMPADENTER: return Key.ENTER;
            case InputConstants.KEY_ESCAPE: return Key.ESCAPE;
            case InputConstants.KEY_LEFT: return Key.LEFT;
            case InputConstants.KEY_RIGHT: return Key.RIGHT;
            case InputConstants.KEY_UP: return Key.UP;
            case InputConstants.KEY_DOWN: return Key.DOWN;
            case InputConstants.KEY_HOME: return Key.HOME;
            case InputConstants.KEY_END: return Key.END;
            case InputConstants.KEY_LBRACKET: return Key.LBRACKET;
            case InputConstants.KEY_RBRACKET: return Key.RBRACKET;
            default: break;
        }
        // буквы A..Z идут подряд и у GLFW, и с 26.3
        if (code >= InputConstants.KEY_A && code <= InputConstants.KEY_Z) return Key.values()[Key.A.ordinal() + code - InputConstants.KEY_A];
        return null;
    }

    // ===================================================================== Рисование

    //? if >=26.1 {
    /*@Override
    public void extractBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        drawBack(g, mouseX, mouseY);
    }

    @Override
    public void extractRenderState(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        drawFront(g, mouseX, mouseY, partialTick);
    }
    *///?} else {
    //? if >=1.20.2 {
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        drawBack(g, mouseX, mouseY);
    }
    //?}

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        //? if <1.20.2 {
        /*// с 1.20.2 фон рисует сам super.render (renderBackground)
        renderBackground(g);
        drawBack(g, mouseX, mouseY);
        *///?}
        super.render(g, mouseX, mouseY, partialTick);
        drawFront(g, mouseX, mouseY, partialTick);
    }
    //?}

    /** Под кнопками: холст и панели. Здесь же кнопки подстраиваются под редактор — до того, как нарисуются. */
    private void drawBack(GuiGraphics g, int mouseX, int mouseY) {
        DrawingWidgets.PAINT.begin(g);
        double mx = mouseX(), my = mouseY();
        boolean overPopup = picker != null && picker.contains(mouseX, mouseY) || list != null && list.contains(mouseX, mouseY)
            || flyout != null && flyout.contains(mouseX, mouseY) || confirm != null;
        if (holdGroup >= 0) {
            if (!minecraft.mouseHandler.isLeftPressed()) holdGroup = -1;
            else if (System.currentTimeMillis() - holdStart >= HOLD_MS && session.stage == Stage.READY) openFlyout(holdGroup, true);
        }
        if (session.hasEditor()) {
            if (session.stage == Stage.READY) syncWidgets();
            boolean in = view.contains(mx, my) && !overPopup && widgetAt(mouseX, mouseY) == null;
            if (!canvasDown) editor.move(in ? view.docX(mx) : Double.NaN, in ? view.docY(my) : Double.NaN, mods());
            view.draw(editor, tile, DrawingSession.lastOpacity / 100f, mx, my, in && panButton < 0 && session.stage == Stage.READY);
        }
        // панели
        g.fill(0, 0, width, TOP, DrawingPaint.BAR);
        g.fill(0, TOP - 1, width, TOP, DrawingPaint.BAR_EDGE);
        g.fill(0, height - BOTTOM, width, height, DrawingPaint.BAR);
        g.fill(0, height - BOTTOM, width, height - BOTTOM + 1, DrawingPaint.BAR_EDGE);
        if (session.hasEditor()) {
            g.fill(0, TOP, left - 1, height - BOTTOM, DrawingPaint.BAR);
            g.fill(left - 1, TOP, left, height - BOTTOM, DrawingPaint.BAR_EDGE);
        }
    }

    /** Над кнопками: подписи, всплывающие окна и подсказки. */
    private void drawFront(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        DrawingWidgets.PAINT.begin(g);
        if (session.hasEditor()) {
            // кисть с палитрой — значок в углу над колонкой инструментов
            DrawingWidgets.PAINT.image(LOGO, (left - 16) / 2, 4, (left - 16) / 2 + 16, 20, 0, 0, 1, 1, 1f);
            if (angle != null) {
                g.drawString(font, tr("minepapers.drawing.angle"), angleLabelX, 8, DrawingPaint.TEXT, true);
                DrawingWidgets.render(angle, g, mouseX, mouseY, partialTick);
            }
            g.drawString(font, Math.round(view.zoom * 100 * minecraft.getWindow().getGuiScale()) + "%", zoomX, height - BOTTOM + 8, DrawingPaint.TEXT, true);
            String doc = tr("minepapers.drawing.docSize", editor.drawing().width(), editor.drawing().height());
            int dx = width - 4 - font.width(doc);
            if (dx > redo.getX() + 24) g.drawString(font, doc, dx, height - BOTTOM + 8, DrawingPaint.HINT, true);
            String missing = session.stage == Stage.READY ? editor.missingFont() : null;
            if (missing != null) {
                String note = font.plainSubstrByWidth(tr("minepapers.drawing.fontMissing", missing), clear.getX() - 4 - noteX);
                g.drawString(font, note, noteX, 8, DrawingPaint.ERROR, true);
            }
        }
        String status = session.stage == Stage.LOADING ? "minepapers.drawing.loading" : session.stage == Stage.FAILED ? "minepapers.drawing.loadFailed"
            : session.stage == Stage.SAVING ? "minepapers.drawing.saving" : null;
        if (status != null) {
            int cx = (view.x0 + view.x1) / 2, cy = (view.y0 + view.y1) / 2;
            String text = tr(status);
            int tw = font.width(text);
            g.fill(cx - tw / 2 - 6, cy - 10, cx + tw / 2 + 6, cy + 10, 0xC0000000);
            g.drawCenteredString(font, text, cx, cy - 4, session.stage == Stage.FAILED ? DrawingPaint.ERROR : DrawingPaint.TEXT);
        }

        if (picker != null || list != null || flyout != null || confirm != null) {
            //? if >=26.1 {
            /*g.nextStratum(); // поверх кнопок и их надписей
            *///?}
            DrawingWidgets.PAINT.begin(g);
        }
        if (picker != null) picker.render(g, mouseX, mouseY, partialTick);
        if (list != null) {
            list.paint(DrawingWidgets.PAINT, mouseX, mouseY);
            if (listSearch != null) DrawingWidgets.render(listSearch, g, mouseX, mouseY, partialTick);
        }
        if (flyout != null && editor != null) flyout.paint(DrawingWidgets.PAINT, mouseX, mouseY, editor.tool());
        if (confirm != null) {
            // холст притемнён, плашка непрозрачная: под ней ничего не мешает читать
            g.fill(view.x0, view.y0, view.x1, view.y1, 0x8A000000);
            g.fill(confirmX0 - 1, confirmY0 - 1, confirmX1 + 1, confirmY1 + 1, 0xFF000000);
            g.fill(confirmX0, confirmY0, confirmX1, confirmY1, 0xF0202020);
            g.drawCenteredString(font, tr("minepapers.drawing.exit.title"), width / 2, confirmY0 + 7, DrawingPaint.TEXT);
            for (GuiWidgets.Small b : confirm) DrawingWidgets.render(b, g, mouseX, mouseY, partialTick);
        }
        if (session.stage == Stage.READY && picker == null && list == null && flyout == null && confirm == null && !canvasDown && panButton < 0) {
            drawTooltips(g, mouseX, mouseY);
        }
    }

    /** Подсказки только там, где без них непонятно: инструменты (название, клавиша и строка пояснения), кнопки-иконки и два неочевидных поля. */
    private void drawTooltips(GuiGraphics g, int mx, int my) {
        AbstractWidget w = widgetAt(mx, my);
        if (w == null || w == dragged) return;
        String key = "minepapers.drawing.";
        int group = groupAt(mx, my);
        if (group >= 0) {
            Tool t = groups[group].shown;
            String name = DrawingMenus.toolKey(t);
            tooltip(g, mx, my, tr(name) + " (" + t.hotkey().name() + ")", tr(name + ".tip"));
        } else if (w == color) {
            tooltip(g, mx, my, tr(key + "color"));
        } else if (w == fill) {
            tooltip(g, mx, my, tr(key + "fill"));
        } else if (w == bold) {
            tooltip(g, mx, my, tr(key + "bold"));
        } else if (w == italic) {
            tooltip(g, mx, my, tr(key + "italic"));
        } else if (w == opacity) {
            tooltip(g, mx, my, tr(key + "opacity.tip"));
        } else if (w == fit) {
            tooltip(g, mx, my, tr(key + "fit") + " (Ctrl+0)");
        } else if (w == ppb) {
            tooltip(g, mx, my, tr(key + "ppb.tip"));
        } else if (w == undo) {
            tooltip(g, mx, my, tr(key + "undo"));
        } else if (w == redo) {
            tooltip(g, mx, my, tr(key + "redo"));
        }
    }

    private void tooltip(GuiGraphics g, int x, int y, String... lines) {
        List<Component> text = new ArrayList<Component>();
        for (String line : lines) text.add(Component.literal(line));
        g.renderComponentTooltip(font, text, x, y);
    }
}
