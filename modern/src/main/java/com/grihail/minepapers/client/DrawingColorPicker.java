package com.grihail.minepapers.client;

import java.util.function.IntConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Пипетка цвета редактора рисунка: общая DrawingPicker плюс ванильные виджеты — поле hex и кнопка "Нет" у заливки. Ввод в поле передаёт окно (GuiDrawing). */
final class DrawingColorPicker {

    static final int WIDTH = DrawingPicker.WIDTH;

    final DrawingPicker model;
    /** Пипетка заливки: есть "Нет". */
    final boolean fill;
    final EditBox hex;
    private final GuiWidgets.Small none;

    DrawingColorPicker(int x, int y, boolean fill, int initial, IntConsumer apply) {
        this.model = new DrawingPicker(x, y, fill, initial, apply);
        this.fill = fill;
        hex = new EditBox(Minecraft.getInstance().font, x + DrawingPicker.HEX_X, y + DrawingPicker.HEX_Y, DrawingPicker.HEX_W, DrawingPicker.HEX_H,
            Component.empty());
        hex.setMaxLength(DrawingPicker.HEX_MAX);
        hex.setValue(model.hex());
        none = new GuiWidgets.Small(x + DrawingPicker.NONE_X, y + DrawingPicker.NONE_Y, DrawingPicker.NONE_W, DrawingPicker.NONE_H,
            Component.translatable("minepapers.drawing.none"), -1, () -> {});
    }

    /** Цвет поменялся снаружи: показать его. */
    void sync(int current) {
        model.sync(current);
        if (!hex.isFocused() && !hex.getValue().equals(model.hex())) hex.setValue(model.hex());
    }

    boolean contains(double mx, double my) {
        return model.contains(mx, my);
    }

    /** Левая кнопка внутри (поле hex окно уже обработало): "Нет" у заливки или выбор цвета. */
    void press(double mx, double my) {
        if (fill && none.isMouseOver(mx, my)) {
            none.playDownSound(Minecraft.getInstance().getSoundManager());
            model.pressNone();
            hex.setValue(model.hex());
            return;
        }
        model.press(mx, my);
        if (!hex.isFocused()) hex.setValue(model.hex());
    }

    void drag(double mx, double my) {
        model.drag(mx, my);
        if (!hex.isFocused()) hex.setValue(model.hex());
    }

    void release() {
        model.release();
    }

    /** Текст поля поменялся. */
    void typed() {
        model.typed(hex.getValue());
    }

    /** Enter и Esc в поле: снять фокус, показать цвет. */
    void unfocus() {
        hex.setFocused(false);
        hex.setValue(model.hex());
    }

    void render(GuiGraphics g, int mx, int my, float partialTick) {
        DrawingWidgets.PAINT.begin(g);
        model.paint(DrawingWidgets.PAINT);
        DrawingWidgets.render(hex, g, mx, my, partialTick);
        if (fill) DrawingWidgets.render(none, g, mx, my, partialTick);
    }
}
