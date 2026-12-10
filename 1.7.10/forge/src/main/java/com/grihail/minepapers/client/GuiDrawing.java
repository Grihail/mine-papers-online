package com.grihail.minepapers.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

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

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

/** Редактор рисунка поверх картины (кисть с палитрой), во весь экран. Слева — инструменты, сверху — свойства инструмента или выделенных объектов и "Сохранить" / "Отмена", снизу — прозрачность картины под рисунком, зум, разрешение, отмена и повтор. Вся логика — в общих DrawingEditor (правка) и DrawingSession (загрузка, сохранение), окно рисует (DrawingCanvas, общие DrawingPicker и DrawingMenus) и переводит ввод в координаты документа. Открывает его сервер (PacketDrawingOpened -> open); закрытие без сохранения снимает замок (PacketCloseDrawing), сохранение снимает его само (PacketSaveDrawing). */
public class GuiDrawing extends GuiScreen {

    /** Высота верхней и нижней панелей, шаг кнопок инструментов. */
    private static final int TOP = 24, BOTTOM = 24, STEP = 22;
    private static final int ID_TOOL = 100, ID_COLOR = 1, ID_FILL = 2, ID_SIZE = 3, ID_TOLERANCE = 4, ID_FONT = 5, ID_FONT_SIZE = 6, ID_BOLD = 7,
        ID_ITALIC = 8, ID_SAVE = 9, ID_CANCEL = 10, ID_OPACITY = 11, ID_FIT = 12, ID_PPB = 13, ID_UNDO = 14, ID_REDO = 15, ID_CLEAR = 16;
    /** Сколько держать левую кнопку на кнопке группы, чтобы открылось её меню, мс. */
    private static final long HOLD_MS = 300;

    private static final ResourceLocation LOGO = new ResourceLocation(MinePapers.MODID, "textures/items/paint_brush.png");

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
    private DrawingMenus.ListPopup list;
    /** Поле поиска списка шрифтов (null — у списка его нет). */
    private GuiTextField listSearch;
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
        this.session = new DrawingSession(entityId, tile);
    }

    /** Сервер разрешил рисовать на картине entityId. Клиентский поток. Картины на клиенте уже нет — сразу снимаем замок. */
    public static void open(int entityId) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity entity = mc.theWorld != null ? mc.theWorld.getEntityByID(entityId) : null;
        if (!(entity instanceof EntityPicture)) {
            MinePapers.network.sendToServer(new PacketCloseDrawing(entityId));
            return;
        }
        mc.displayGuiScreen(new GuiDrawing(entityId, ((EntityPicture) entity).frame));
    }

    // ===================================================================== Загрузка и сохранение

    /** Документ загрузился (DrawingSession.tryLoad). */
    private void loaded() {
        editor = session.editor;
        initGui();
    }

    /** "Сохранить" (DrawingSession.save): окно остаётся открытым. */
    private void save() {
        closePopups();
        session.save(mc::func_152344_a, () -> {});
    }

    /** "Сохранить" в окне выхода: окно закрывается, когда файлы ушли. */
    private void saveAndClose() {
        closePopups();
        session.save(mc::func_152344_a, this::close);
    }

    private void close() {
        if (mc.currentScreen == this) mc.displayGuiScreen(null);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        view.dispose();
        MinePapers.network.sendToServer(new PacketCloseDrawing(entityId));
    }

    @Override
    public void updateScreen() {
        Entity entity = mc.theWorld != null ? mc.theWorld.getEntityByID(entityId) : null;
        if (!(entity instanceof EntityPicture) && session.stage != Stage.SAVING) {
            close();
            return;
        }
        if (session.tryLoad(view)) loaded();
        if (picker != null) picker.updateCursor();
        if (listSearch != null) listSearch.updateCursorCounter();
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
        cancel = add(new GuiButton(ID_CANCEL, width - 3 - 54, 2, 54, 20, I18n.format("minepapers.drawing.cancel")));
        save = add(new GuiButton(ID_SAVE, cancel.xPosition - 2 - 54, 2, 54, 20, I18n.format("minepapers.drawing.save")));
        String clearText = I18n.format("minepapers.drawing.clear");
        int clearW = Math.max(54, fontRendererObj.getStringWidth(clearText) + 10);
        clear = add(new GuiButton(ID_CLEAR, save.xPosition - 2 - clearW, 2, clearW, 20, clearText));
        if (session.stage != Stage.READY && session.stage != Stage.SAVING) {
            save.visible = false;
            clear.visible = false;
            view.setArea(0, TOP, width, height - BOTTOM);
            return;
        }

        int rows = Math.max(1, (height - TOP - BOTTOM - 4) / STEP), cols = (groups.length + rows - 1) / rows;
        for (int i = 0; i < groups.length; i++) {
            groups[i] = add(new DrawingWidgets.GroupButton(ID_TOOL + i, 3 + i / rows * STEP, TOP + 3 + i % rows * STEP, Group.values()[i]));
        }
        left = 3 + cols * STEP + 2;
        view.setArea(left, TOP, width, height - BOTTOM);

        int by = height - BOTTOM + 2, x = left;
        opacity = add(new GuiWidgets.Slider(ID_OPACITY, x, by, 110, 0, 100, (v, d) -> v + d * 5, DrawingSession.lastOpacity,
            v -> I18n.format("minepapers.drawing.opacity.label", v), v -> DrawingSession.lastOpacity = v));
        x += 114;
        fit = add(new DrawingWidgets.IconToggle(ID_FIT, x, by, DrawingPaint.ICON_FIT, 1));
        zoomX = x + 24;
        x += 24 + 34;
        ppb = add(new GuiWidgets.Small(ID_PPB, x, by, 84, 20, "", -1));
        x += 88;
        undo = add(new DrawingWidgets.IconToggle(ID_UNDO, x, by, DrawingPaint.ICON_UNDO, 1));
        redo = add(new DrawingWidgets.IconToggle(ID_REDO, x + 22, by, DrawingPaint.ICON_REDO, 1));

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
        int angleW = props.contains(Prop.ANGLE) ? fontRendererObj.getStringWidth(I18n.format("minepapers.drawing.angle")) + 4 + 36 + 4 : 0;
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
            int room = clear.xPosition - 4 - (x + 2) - 84 - 44 - angleW;
            int fw = Math.max(50, Math.min(110, room));
            font = top(new GuiWidgets.Small(ID_FONT, x + 2, y, fw, 20, "", -1));
            x += fw + 4;
            fontSize = top(curveSlider(ID_FONT_SIZE, x, y, 82, Shape.MIN_FONT_SIZE, Shape.MAX_FONT_SIZE, "minepapers.drawing.fontSize.label",
                () -> editor.fontSize(), v -> editor.setFontSize((float) v)));
            x += 84;
            bold = top(new DrawingWidgets.IconToggle(ID_BOLD, x, y, DrawingPaint.ICON_BOLD, 1));
            italic = top(new DrawingWidgets.IconToggle(ID_ITALIC, x + 22, y, DrawingPaint.ICON_ITALIC, 1));
            x += 44;
        }
        if (props.contains(Prop.ANGLE)) {
            angleLabelX = x + 4;
            angle = new GuiTextField(fontRendererObj, angleLabelX + angleW - 36 - 4, y + 4, 34, 12);
            angle.setMaxStringLength(7);
            x += angleW;
        }
        noteX = x + 4;
    }

    private <T extends GuiButton> T top(T b) {
        topWidgets.add(b);
        return add(b);
    }

    /** Кнопка в список окна (в 1.7.10 нет GuiScreen.addButton). */
    @SuppressWarnings("unchecked")
    private <T extends GuiButton> T add(T b) {
        buttonList.add(b);
        return b;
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
            super(id, x, y, w, 0, DrawingSession.CURVE, (p, d) -> DrawingSession.curveStep(p, d, min, max),
                DrawingSession.curvePos(get.getAsDouble(), min, max),
                p -> I18n.format(labelKey, DrawingSession.number(p == DrawingSession.curvePos(get.getAsDouble(), min, max) ? get.getAsDouble()
                    : DrawingSession.curveValue(p, min, max))),
                p -> set.accept(DrawingSession.curveValue(p, min, max)));
            this.min = min;
            this.max = max;
            this.get = get;
        }

        /** Показать значение редактора (не во время перетаскивания). */
        void sync() {
            if (!isDragging()) setInt(DrawingSession.curvePos(get.getAsDouble(), min, max));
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
        if (size != null) ((CurveSlider) size).sync();
        if (fontSize != null) ((CurveSlider) fontSize).sync();
        if (tolerance != null && !tolerance.isDragging()) tolerance.setInt(editor.tolerance());
        if (font != null) font.displayString = fontRendererObj.trimStringToWidth(editor.font(), font.width - 8);
        if (angle != null && !angle.isFocused()) {
            String a = DrawingSession.number(editor.angle());
            if (!a.equals(angle.getText())) angle.setText(a);
        }
        if (bold != null) bold.checked = editor.bold();
        if (italic != null) italic.checked = editor.italic();
        opacity.visible = DrawingView.shownVariant(tile) != null;
        ppb.displayString = I18n.format("minepapers.drawing.ppb.label", session.currentPpb());
        undo.enabled = editor.canUndo();
        redo.enabled = editor.canRedo();
        if (picker != null) picker.sync(picker.fill ? editor.fill() : editor.color());
        editor.setPickTolerance(4 / view.zoom);
    }

    // ===================================================================== Кнопки и всплывающие окна

    @Override
    protected void actionPerformed(GuiButton b) {
        if (session.stage == Stage.SAVING) return;
        if (b.id == ID_CANCEL) {
            cancel();
            return;
        }
        if (session.stage != Stage.READY) return;
        if (b.id >= ID_TOOL && b.id < ID_TOOL + groups.length) {
            // щелчок — текущий инструмент группы; удержание откроет меню группы (drawScreen)
            int i = b.id - ID_TOOL;
            editor.setTool(editor.groupTool(groups[i].group));
            holdGroup = groups[i].group.tools.size() > 1 ? i : -1;
            holdStart = Minecraft.getSystemTime();
        } else if (b.id == ID_SAVE) {
            save();
        } else if (b.id == ID_CLEAR) {
            closePopups();
            int[] s = session.clear();
            view.fit(s[0], s[1]);
        } else if (b.id == ID_COLOR || b.id == ID_FILL) {
            boolean isFill = b.id == ID_FILL;
            picker = new DrawingColorPicker(Math.min(b.xPosition, width - DrawingColorPicker.WIDTH - 2), TOP, isFill, isFill ? editor.fill() : editor.color(),
                c -> {
                    if (isFill) editor.setFill(c);
                    else editor.setColor(c);
                });
            popupOwner = b;
        } else if (b.id == ID_FONT) {
            List<String> families = Shape.fontFamilies();
            int rows = (height - TOP - 8) / DrawingMenus.ListPopup.ROW;
            openList(new DrawingMenus.ListPopup(b.xPosition, TOP, Math.max(b.width, 150), rows - 1, families,
                DrawingSession.indexOfFont(families, editor.font()), true, i -> editor.setFont(families.get(i))));
            popupOwner = b;
        } else if (b.id == ID_BOLD) {
            editor.setBold(!editor.bold());
        } else if (b.id == ID_ITALIC) {
            editor.setItalic(!editor.italic());

        } else if (b.id == ID_FIT) {
            view.fit(editor.drawing().width(), editor.drawing().height());
        } else if (b.id == ID_PPB) {
            final int[] choices = session.ppbChoices();
            List<String> names = new ArrayList<String>();
            int current = -1;
            for (int i = 0; i < choices.length; i++) {
                int[] s = session.docSizeAt(choices[i]);
                names.add(I18n.format("minepapers.drawing.ppb.label", choices[i]) + "  " + I18n.format("minepapers.drawing.docSize", s[0], s[1]));
                if (choices[i] == session.currentPpb()) current = i;
            }
            int w = 180, top = b.yPosition - 2 - (choices.length * DrawingMenus.ListPopup.ROW + 4);
            openList(new DrawingMenus.ListPopup(b.xPosition, top, w, choices.length, names, current, false, i -> session.setPpb(choices[i])));
            popupOwner = b;
        } else if (b.id == ID_UNDO) {
            editor.undo();
        } else if (b.id == ID_REDO) {
            editor.redo();
        }
    }

    /** Список (шрифты, пиксели на блок); у списка с поиском — поле поиска в фокусе. */
    private void openList(DrawingMenus.ListPopup popup) {
        list = popup;
        listSearch = null;
        if (popup.search) {
            listSearch = new GuiTextField(fontRendererObj, popup.x + DrawingMenus.ListPopup.SEARCH_X, popup.y + DrawingMenus.ListPopup.SEARCH_Y,
                popup.width - 6, DrawingMenus.ListPopup.SEARCH_H);
            listSearch.setFocused(true);
            listSearch.setMaxStringLength(64);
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
        confirm = new GuiButton[keys.length];
        int[] w = new int[keys.length];
        int sum = 0;
        for (int i = 0; i < keys.length; i++) {
            w[i] = Math.max(44, fontRendererObj.getStringWidth(I18n.format(keys[i])) + 10);
            sum += w[i] + (i > 0 ? 2 : 0);
        }
        int boxW = Math.max(sum, fontRendererObj.getStringWidth(I18n.format("minepapers.drawing.exit.title"))) + 12, boxH = 48;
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
        flyout = new DrawingMenus.ToolFlyout(g.group, g.xPosition + g.width + 2, g.yPosition, height, DrawingWidgets.PAINT, t -> I18n.format(DrawingMenus.toolKey(t)));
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
        if (altDown()) m |= DrawingEditor.ALT;
        return m;
    }

    /** Alt (в 1.7.10 нет GuiScreen.isAltKeyDown). */
    private static boolean altDown() {
        return Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU);
    }

    private GuiButton buttonAt(int mx, int my) {
        for (Object o : buttonList) {
            GuiButton b = (GuiButton) o;
            if (b.visible && mx >= b.xPosition && my >= b.yPosition && mx < b.xPosition + b.width && my < b.yPosition + b.height) return b;
        }
        return null;
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        if (session.stage != Stage.READY) {
            super.mouseClicked(mx, my, button);
            return;
        }
        if (confirm != null) {
            // окно выхода модальное: щелчок мимо — остаться
            if (button == 0) {
                for (int i = 0; i < confirm.length; i++) {
                    if (confirm[i].mousePressed(mc, mx, my)) {
                        confirm[i].func_146113_a(mc.getSoundHandler());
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
                if (listSearch != null) listSearch.mouseClicked(mx, my, button);
                if (button == 0 && list.click(mx, my)) closePopups();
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
        if (list != null) list.drag(y);
        if (panButton >= 0) {
            view.pan(x - panX, y - panY);
            panX = x;
            panY = y;
        } else if (canvasDown) {
            editor.drag(view.docX(x), view.docY(y), mods());
        }
    }

    @Override
    protected void mouseMovedOrUp(int mx, int my, int state) {
        super.mouseMovedOrUp(mx, my, state);
        if (state < 0) return;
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
        if (list != null) list.release();
        if (state == panButton) panButton = -1;
        if (canvasDown && state == 0) {
            canvasDown = false;
            editor.release(view.docX(eventX()), view.docY(eventY()), mods());
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || session.stage != Stage.READY || confirm != null) return;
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
            int i = DrawingSession.indexOfFont(families, editor.font());
            editor.setFont(families.get(Math.floorMod(i - dir, families.size())));
        } else if (angle != null && mx >= angle.xPosition && mx < angle.xPosition + angle.width && my >= angle.yPosition - 4 && my < angle.yPosition + 16) {
            editor.setAngle(Math.round(editor.angle()) + dir * (isShiftKeyDown() ? DrawingEditor.ROTATE_SNAP : 1));
        } else if (b == null && view.contains(mx, my)) {
            view.zoomAt(eventX(), eventY(), dir > 0 ? 1.25 : 0.8);
        }
    }

    // ===================================================================== Клавиатура

    @Override
    protected void keyTyped(char c, int code) {
        if (session.stage != Stage.READY) {
            if (code == Keyboard.KEY_ESCAPE && session.stage != Stage.SAVING) close();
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
        if (list != null && listSearch != null) {
            if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                list.pickFirst();
                closePopups();
                return;
            }
            listSearch.textboxKeyTyped(c, code);
            list.filter(listSearch.getText());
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
        if (code == Keyboard.KEY_0 || code == Keyboard.KEY_NUMPAD0) {
            view.fit(editor.drawing().width(), editor.drawing().height());
        } else if (code == Keyboard.KEY_EQUALS || code == Keyboard.KEY_ADD) {
            view.zoomCenter(true);
        } else if (code == Keyboard.KEY_MINUS || code == Keyboard.KEY_SUBTRACT) {
            view.zoomCenter(false);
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
        // подсказка Forge (drawHoveringText) в конце прошлого кадра оставляет свет предметов включённым — он затемнил бы цветные прямоугольники
        RenderHelper.disableStandardItemLighting();
        double mx = mouseX(), my = mouseY();
        boolean overPopup = picker != null && picker.contains(mouseX, mouseY) || list != null && list.contains(mouseX, mouseY)
            || flyout != null && flyout.contains(mouseX, mouseY) || confirm != null;
        if (holdGroup >= 0) {
            if (!Mouse.isButtonDown(0)) holdGroup = -1;
            else if (Minecraft.getSystemTime() - holdStart >= HOLD_MS && session.stage == Stage.READY) openFlyout(holdGroup, true);
        }
        if (session.stage == Stage.READY || session.stage == Stage.SAVING) {
            if (session.stage == Stage.READY) syncWidgets();
            boolean in = view.contains(mx, my) && !overPopup && buttonAt(mouseX, mouseY) == null;
            if (!canvasDown) editor.move(in ? view.docX(mx) : Double.NaN, in ? view.docY(my) : Double.NaN, mods());
            view.draw(editor, tile, DrawingSession.lastOpacity / 100f, mx, my, in && panButton < 0 && session.stage == Stage.READY);
        }
        // панели
        drawRect(0, 0, width, TOP, DrawingPaint.BAR);
        drawRect(0, TOP - 1, width, TOP, DrawingPaint.BAR_EDGE);
        drawRect(0, height - BOTTOM, width, height, DrawingPaint.BAR);
        drawRect(0, height - BOTTOM, width, height - BOTTOM + 1, DrawingPaint.BAR_EDGE);
        if (session.stage == Stage.READY || session.stage == Stage.SAVING) {
            drawRect(0, TOP, left - 1, height - BOTTOM, DrawingPaint.BAR);
            drawRect(left - 1, TOP, left, height - BOTTOM, DrawingPaint.BAR_EDGE);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);

        if (session.stage == Stage.READY || session.stage == Stage.SAVING) {
            // кисть с палитрой — значок в углу над колонкой инструментов
            mc.getTextureManager().bindTexture(LOGO);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glEnable(GL11.GL_BLEND);
            func_146110_a((left - 16) / 2, 4, 0, 0, 16, 16, 16, 16);
            if (angle != null) {
                fontRendererObj.drawStringWithShadow(I18n.format("minepapers.drawing.angle"), angleLabelX, 8, DrawingPaint.TEXT);
                angle.drawTextBox();
            }
            fontRendererObj.drawStringWithShadow(Math.round(view.zoom * 100 * scaleFactor()) + "%", zoomX, height - BOTTOM + 8, DrawingPaint.TEXT);
            String doc = I18n.format("minepapers.drawing.docSize", editor.drawing().width(), editor.drawing().height());
            int dx = width - 4 - fontRendererObj.getStringWidth(doc);
            if (dx > redo.xPosition + 24) fontRendererObj.drawStringWithShadow(doc, dx, height - BOTTOM + 8, DrawingPaint.HINT);
            String missing = session.stage == Stage.READY ? editor.missingFont() : null;
            if (missing != null) {
                String note = fontRendererObj.trimStringToWidth(I18n.format("minepapers.drawing.fontMissing", missing), clear.xPosition - 4 - noteX);
                fontRendererObj.drawStringWithShadow(note, noteX, 8, DrawingPaint.ERROR);
            }
        }
        String status = session.stage == Stage.LOADING ? "minepapers.drawing.loading" : session.stage == Stage.FAILED ? "minepapers.drawing.loadFailed"
            : session.stage == Stage.SAVING ? "minepapers.drawing.saving" : null;
        if (status != null) {
            int cx = (view.x0 + view.x1) / 2, cy = (view.y0 + view.y1) / 2;
            String text = I18n.format(status);
            int tw = fontRendererObj.getStringWidth(text);
            drawRect(cx - tw / 2 - 6, cy - 10, cx + tw / 2 + 6, cy + 10, 0xC0000000);
            drawCenteredString(fontRendererObj, text, cx, cy - 4, session.stage == Stage.FAILED ? DrawingPaint.ERROR : DrawingPaint.TEXT);
        }

        if (picker != null) picker.draw(mc, mouseX, mouseY);
        if (list != null) {
            list.paint(DrawingWidgets.PAINT, mouseX, mouseY);
            if (listSearch != null) listSearch.drawTextBox();
        }
        if (flyout != null && editor != null) flyout.paint(DrawingWidgets.PAINT, mouseX, mouseY, editor.tool());
        if (confirm != null) {
            // холст притемнён, плашка непрозрачная: под ней ничего не мешает читать
            drawRect(view.x0, view.y0, view.x1, view.y1, 0x8A000000);
            drawRect(confirmX0 - 1, confirmY0 - 1, confirmX1 + 1, confirmY1 + 1, 0xFF000000);
            drawRect(confirmX0, confirmY0, confirmX1, confirmY1, 0xF0202020);
            drawCenteredString(fontRendererObj, I18n.format("minepapers.drawing.exit.title"), width / 2, confirmY0 + 7, DrawingPaint.TEXT);
            for (GuiButton b : confirm) b.drawButton(mc, mouseX, mouseY);
        }
        if (session.stage == Stage.READY && picker == null && list == null && flyout == null && confirm == null && !canvasDown && panButton < 0) drawTooltips(mouseX, mouseY);
    }

    /** Масштаб интерфейса: зум в процентах — пиксели экрана на пиксель документа. */
    private int scaleFactor() {
        return new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
    }

    /** Подсказки только там, где без них непонятно: инструменты (название, клавиша и строка пояснения), кнопки-иконки и два неочевидных поля. */
    private void drawTooltips(int mx, int my) {
        GuiButton b = buttonAt(mx, my);
        if (b == null || b instanceof GuiWidgets.Slider && ((GuiWidgets.Slider) b).isDragging()) return;
        String key = "minepapers.drawing.";
        if (b.id >= ID_TOOL && b.id < ID_TOOL + groups.length) {
            Tool t = groups[b.id - ID_TOOL].shown;
            String name = DrawingMenus.toolKey(t);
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
        drawHoveringText(Arrays.asList(lines), x, y, fontRendererObj);
    }
}
