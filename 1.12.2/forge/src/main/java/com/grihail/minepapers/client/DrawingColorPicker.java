package com.grihail.minepapers.client;

import java.util.function.IntConsumer;

import org.lwjgl.input.Keyboard;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

/** Пипетка цвета редактора рисунка: общая DrawingPicker плюс виджеты 1.12.2 — поле hex и кнопка "Нет" у заливки. */
final class DrawingColorPicker {

    static final int WIDTH = DrawingPicker.WIDTH;

    final DrawingPicker model;
    /** Пипетка заливки: есть "Нет". */
    final boolean fill;
    private final GuiTextField hex;
    private final GuiWidgets.Small none;

    DrawingColorPicker(int x, int y, boolean fill, int initial, IntConsumer apply) {
        this.model = new DrawingPicker(x, y, fill, initial, apply);
        this.fill = fill;
        Minecraft mc = Minecraft.getMinecraft();
        hex = new GuiTextField(0, mc.fontRenderer, x + DrawingPicker.HEX_X, y + DrawingPicker.HEX_Y, DrawingPicker.HEX_W, DrawingPicker.HEX_H);
        hex.setMaxStringLength(DrawingPicker.HEX_MAX);
        hex.setText(model.hex());
        none = new GuiWidgets.Small(0, x + DrawingPicker.NONE_X, y + DrawingPicker.NONE_Y, DrawingPicker.NONE_W, DrawingPicker.NONE_H,
            I18n.format("minepapers.drawing.none"), -1);
    }

    /** Цвет поменялся снаружи: показать его. */
    void sync(int current) {
        model.sync(current);
        if (!hex.isFocused() && !hex.getText().equals(model.hex())) hex.setText(model.hex());
    }

    boolean contains(int mx, int my) {
        return model.contains(mx, my);
    }

    /** true — щелчок внутри (обработан). */
    boolean mouseClicked(int mx, int my, int button) {
        if (!contains(mx, my)) return false;
        hex.mouseClicked(mx, my, button);
        if (button != 0) return true;
        Minecraft mc = Minecraft.getMinecraft();
        if (fill && none.mousePressed(mc, mx, my)) {
            none.playPressSound(mc.getSoundHandler());
            model.pressNone();
            hex.setText(model.hex());
            return true;
        }
        model.press(mx, my);
        if (!hex.isFocused()) hex.setText(model.hex());
        return true;
    }

    void mouseDragged(double mx, double my) {
        model.drag(mx, my);
        if (!hex.isFocused()) hex.setText(model.hex());
    }

    void mouseReleased() {
        model.release();
    }

    boolean isTyping() {
        return hex.isFocused();
    }

    /** Ввод в поле hex. Enter и Esc снимают фокус. */
    void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER || key == Keyboard.KEY_ESCAPE) {
            hex.setFocused(false);
            hex.setText(model.hex());
            return;
        }
        hex.textboxKeyTyped(c, key);
        model.typed(hex.getText());
    }

    void updateCursor() {
        hex.updateCursorCounter();
    }

    void draw(Minecraft mc, int mx, int my) {
        model.paint(DrawingWidgets.PAINT);
        hex.drawTextBox();
        if (fill) none.drawButton(mc, mx, my, 0);
    }
}
