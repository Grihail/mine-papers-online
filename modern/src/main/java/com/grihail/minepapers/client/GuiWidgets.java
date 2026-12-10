package com.grihail.minepapers.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import com.grihail.minepapers.MinePapers;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
//? if >=1.20.2 {
import java.util.Optional;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
//?}
//? if >=26.1 {
/*import org.joml.Matrix3x2f;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.properties.PropertyMap;

import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.data.AtlasIds;
import net.minecraft.world.entity.player.PlayerSkin;
*///?} else {
import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
//?}
//? if >=1.20.2 && <26.1 {
import net.minecraft.client.resources.PlayerSkin;
//?}

/** Элементы окна настройки картины. Панель, слоты, вкладки и кнопки — ванильные текстуры и спрайты (сундук, вкладки творческого режима, кнопки, кнопки маяка), поэтому окно выглядит как родное и меняется вместе с ресурспаком. До 1.20.2 спрайтов интерфейса нет — то же берётся из прежних текстур (widgets.png, tabs.png, beacon.png). Из своей текстуры textures/gui/picture_frame.png — только иконки. */
final class GuiWidgets {

    /** Свои иконки: вкладки 16x16 в ряд с (0, 0) (см. TAB_ICON_U), обновление 10x10 в (64, 0), галочки 10x10 с (20, 16), вписывание 16x16 с (0, 32), источники 16x16 с (0, 48), с (0, 64) — обшивка рамки, за ней холсты (из блока, сама картинка). "Нет" у обоих — крест (NONE_ICON_U, NONE_ICON_V). Глаз 10x10 в (196, 0) и (206, 0) в текстуре остался, но не используется. */
    static final ResourceLocation ICONS = MinePapers.id("textures/gui/picture_frame.png");
    /** Копировать, вставить и открытый замок 10x10 — в ряду иконок (v = 0). */
    static final int ICON_COPY_U = 134, ICON_PASTE_U = 144, ICON_UNLOCKED_U = 176, ICON_LOCKED_U = 186;
    /** Крест 16x16 — кнопка "нет" у рамки и холста. */
    static final int NONE_ICON_U = 144, NONE_ICON_V = 64;
    /** Что светится 16x16 — в ряду LOOK_ICON_V с GLOW_ICON_U: всё, только рамка, только картинка. */
    static final int GLOW_ICON_U = 160;
    /** Перо 16x16 (контур ванильного пера) — на кнопке подписи. */
    static final int PEN_U = 64, PEN_V = 64;
    /** "18+" 16x16 — на кнопке пометки NSFW: серая и красная (картина помечена). */
    static final int NSFW_U = 80, NSFW_ON_U = 96, NSFW_V = 64;
    /** Виды дизеринга 16x16 — градиент, продизеренный каждым видом, по порядку PictureFrame.DITHER_*. */
    static final int DITHER_ICON_U = 112, DITHER_ICON_V = 64;
    static final int ICON_RELOAD_U = 64, CHECK_V = 16, FIT_ICON_V = 32, SOURCE_ICON_V = 48, LOOK_ICON_V = 64;
    /** Пазл 16x16 — триптих с общей картинкой, в ряду вписывания (FIT_ICON_V) сразу за ними. */
    static final int PUZZLE_ICON_U = 80;
    /** Стекло 16x16 — картинка с бликами стекла, в ряду вписывания (FIT_ICON_V) за пазлом. */
    static final int GLASS_ICON_U = 96;
    /** Иконки вкладок по порядку (v = 0): первые четыре подряд, "Описание" — после копировать/вставить. */
    static final int[] TAB_ICON_U = { 0, 16, 32, 48, 160 };

    private static final ResourceLocation CHEST = MinePapers.vanilla("textures/gui/container/generic_54.png");
    //? if >=1.20.2 {
    private static final ResourceLocation TAB_SELECTED = MinePapers.vanilla("container/creative_inventory/tab_top_selected_2");
    private static final ResourceLocation TAB_UNSELECTED = MinePapers.vanilla("container/creative_inventory/tab_top_unselected_2");
    private static final ResourceLocation BEACON_BUTTON = MinePapers.vanilla("container/beacon/button");
    private static final ResourceLocation BEACON_SELECTED = MinePapers.vanilla("container/beacon/button_selected");
    private static final ResourceLocation BEACON_HIGHLIGHTED = MinePapers.vanilla("container/beacon/button_highlighted");
    private static final ResourceLocation BEACON_DISABLED = MinePapers.vanilla("container/beacon/button_disabled");
    private static final WidgetSprites BUTTON = new WidgetSprites(MinePapers.vanilla("widget/button"),
        MinePapers.vanilla("widget/button_disabled"), MinePapers.vanilla("widget/button_highlighted"));
    //?} else {
    /*// Прежние текстуры: вкладки творческого режима (26x32, вторая слева, сверху), кнопки (200x20) и кнопки маяка (22x22).
    private static final ResourceLocation TABS = MinePapers.vanilla("textures/gui/container/creative_inventory/tabs.png");
    private static final ResourceLocation WIDGETS = MinePapers.vanilla("textures/gui/widgets.png");
    private static final ResourceLocation BEACON = MinePapers.vanilla("textures/gui/container/beacon.png");
    *///?}

    /** Цвета текста на панели (TEXT — как у подписи "Инвентарь" в ванили). С непрозрачностью: с 1.21.6 текст без неё невидим. */
    static final int TEXT = 0xFF404040, HINT = 0xFF707070, HOVER = 0xFF1E50A0, ERROR = 0xFFA00000;

    /** Нижняя часть текстуры сундука: подпись "Инвентарь" и слоты игрока, 176x96. Слоты в ней начинаются с y = 14. */
    static final int INVENTORY_PART_HEIGHT = 96, INVENTORY_PART_SLOTS_Y = 14;

    private GuiWidgets() {}

    /** Окно высотой height: верх и боковины из текстуры сундука, снизу — его же часть с инвентарём игрока. */
    static void panel(GuiGraphics g, int x, int y, int width, int height) {
        int top = height - INVENTORY_PART_HEIGHT;
        blit(g, CHEST, x, y, 0, 0, width, 4);
        // Строка 5 текстуры — боковины и заливка без слотов (полоса заголовка); тянем её вниз.
        //? if >=26.1 {
        /*g.blit(RenderPipelines.GUI_TEXTURED, CHEST, x, y + 4, 0, 5, width, top - 4, width, 1, 256, 256);
        *///?} else {
        g.blit(CHEST, x, y + 4, width, top - 4, 0, 5, width, 1, 256, 256);
        //?}
        blit(g, CHEST, x, y + top, 0, 126, width, INVENTORY_PART_HEIGHT);
    }

    /** Кусок текстуры 256x256 один к одному (с 1.21.6 полупрозрачность включена всегда). */
    private static void blit(GuiGraphics g, ResourceLocation texture, int x, int y, int u, int v, int w, int h) {
        //? if >=26.1 {
        /*g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h, 256, 256);
        *///?} else {
        g.blit(texture, x, y, u, v, w, h);
        //?}
    }

    /** Отдельный слот 18x18 из текстуры сундука; (x, y) — левый верхний угол ячейки. */
    static void slot(GuiGraphics g, int x, int y) {
        blit(g, CHEST, x, y, 7, 17, 18, 18);
    }

    /** Своя иконка из ICONS. */
    static void icon(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        //? if >=26.1 {
        /*blit(g, ICONS, x, y, u, v, w, h);
        *///?} else {
        RenderSystem.enableBlend();
        g.blit(ICONS, x, y, u, v, w, h);
        RenderSystem.disableBlend();
        //?}
    }

    /** Ванильная кнопка (тянется по девяти частям). */
    static void button(GuiGraphics g, int x, int y, int w, int h, boolean active, boolean hovered) {
        //? if >=26.1 {
        /*g.blitSprite(RenderPipelines.GUI_TEXTURED, BUTTON.get(active, hovered), x, y, w, h);
        *///?} else if >=1.20.2 {
        g.blitSprite(BUTTON.get(active, hovered), x, y, w, h);
        //?} else {
        /*g.blitNineSliced(WIDGETS, x, y, w, h, 20, 4, 200, 20, 0, 46 + (!active ? 0 : hovered ? 2 : 1) * 20);
        *///?}
    }

    /** Кнопка маяка 22x22: выбранная выглядит нажатой, выключенная — тёмной. */
    static void beaconButton(GuiGraphics g, int x, int y, boolean active, boolean checked, boolean hovered) {
        //? if >=26.1 {
        /*g.blitSprite(RenderPipelines.GUI_TEXTURED, !active ? BEACON_DISABLED : checked ? BEACON_SELECTED : hovered ? BEACON_HIGHLIGHTED : BEACON_BUTTON,
            x, y, 22, 22);
        *///?} else if >=1.20.2 {
        g.blitSprite(!active ? BEACON_DISABLED : checked ? BEACON_SELECTED : hovered ? BEACON_HIGHLIGHTED : BEACON_BUTTON, x, y, 22, 22);
        //?} else {
        /*g.blit(BEACON, x, y, !active ? 44 : checked ? 22 : hovered ? 66 : 0, 219, 22, 22);
        *///?}
    }

    /** Кнопка маяка 20x20 (кнопки окна рисунка): четыре угла 10x10 кнопки 22x22 без средних полос. */
    static void beaconButton20(GuiGraphics g, int x, int y, boolean active, boolean checked, boolean hovered) {
        //? if >=1.20.2 {
        ResourceLocation sprite = !active ? BEACON_DISABLED : checked ? BEACON_SELECTED : hovered ? BEACON_HIGHLIGHTED : BEACON_BUTTON;
        for (int i = 0; i < 4; i++) {
            int dx = i % 2 * 10, dy = i / 2 * 10;
            //? if >=26.1 {
            /*g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, 22, 22, dx + dx / 10 * 2, dy + dy / 10 * 2, x + dx, y + dy, 10, 10);
            *///?} else {
            g.blitSprite(sprite, 22, 22, dx + dx / 10 * 2, dy + dy / 10 * 2, x + dx, y + dy, 10, 10);
            //?}
        }
        //?} else {
        /*int u = !active ? 44 : checked ? 22 : hovered ? 66 : 0;
        for (int i = 0; i < 4; i++) {
            int dx = i % 2 * 10, dy = i / 2 * 10;
            g.blit(BEACON, x + dx, y + dy, u + dx + dx / 10 * 2, 219 + dy + dy / 10 * 2, 10, 10);
        }
        *///?}
    }

    /** Вкладка творческого режима (вторая слева, сверху), отражённая по диагонали: верх уходит влево, левый край — вверх (вкладка сверху становится вкладкой слева, свет по-прежнему сверху-слева). */
    static void tab(GuiGraphics g, boolean selected, int x, int y, int w, int h) {
        //? if >=26.1 {
        /*// Отражение по диагонали = поворот на 90 градусов и зеркальная текстура по одной оси: поворот не выворачивает
        // грани (их отсекает пайплайн), а зеркалят только координаты текстуры. Вкладка лежит на боку: её ширина - высота экрана.
        TextureAtlasSprite s = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.GUI)
            .getSprite(selected ? TAB_SELECTED : TAB_UNSELECTED);
        g.pose().pushMatrix();
        g.pose().mul(new Matrix3x2f(0, -1, 1, 0, x, y + h));
        g.blit(s.atlasLocation(), 0, 0, h, w, s.getU1(), s.getU0(), s.getV0(), s.getV1());
        g.pose().popMatrix();
        *///?} else {
        tabByQuad(g, selected, x, y, w, h);
        //?}
    }

    //? if <26.1 {
    private static void tabByQuad(GuiGraphics g, boolean selected, int x, int y, int w, int h) {
        //? if >=1.20.2 {
        TextureAtlasSprite s = Minecraft.getInstance().getGuiSprites().getSprite(selected ? TAB_SELECTED : TAB_UNSELECTED);
        ResourceLocation texture = s.atlasLocation();
        float u0 = s.getU0(), v0 = s.getV0(), u1 = s.getU1(), v1 = s.getV1();
        //?} else {
        /*ResourceLocation texture = TABS;
        float u0 = 26 / 256f, u1 = 52 / 256f, v0 = (selected ? 32 : 0) / 256f, v1 = v0 + 32 / 256f;
        *///?}
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.enableBlend();
        Matrix4f m = g.pose().last().pose();
        //? if >=1.21 {
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(m, x, y, 0).setUv(u0, v0);
        b.addVertex(m, x, y + h, 0).setUv(u1, v0);
        b.addVertex(m, x + w, y + h, 0).setUv(u1, v1);
        b.addVertex(m, x + w, y, 0).setUv(u0, v1);
        BufferUploader.drawWithShader(b.buildOrThrow());
        //?} else {
        /*BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.vertex(m, x, y, 0).uv(u0, v0).endVertex();
        b.vertex(m, x, y + h, 0).uv(u1, v0).endVertex();
        b.vertex(m, x + w, y + h, 0).uv(u1, v1).endVertex();
        b.vertex(m, x + w, y, 0).uv(u0, v1).endVertex();
        BufferUploader.drawWithShader(b.end());
        *///?}
        RenderSystem.disableBlend();
    }
    //?}

    /** Основа своих кнопок: действие при нажатии, озвучка — как у обычной кнопки. */
    abstract static class Widget extends AbstractButton {

        private final Runnable action;

        Widget(int x, int y, int w, int h, Component text, Runnable action) {
            super(x, y, w, h, text);
            this.action = action;
        }

        @Override
        //? if >=26.1 {
        /*public void onPress(InputWithModifiers input) {
        *///?} else {
        public void onPress() {
        //?}
            action.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        static Font font() {
            return Minecraft.getInstance().font;
        }
    }

    /** Вкладка слева от окна — ванильная вкладка творческого режима, повёрнутая набок. Рисуется окном (drawBody, drawIcon), а сама кнопка — только область клика. */
    static class Tab extends Widget {

        /** Вкладка 32x26 заходит на окно на 4 пикселя, как вкладки творческого режима. */
        static final int WIDTH = 32, HEIGHT = 26, OVERLAP = 4;

        final int index;
        boolean selected;

        Tab(int x, int y, int index, Component name, Runnable action) {
            super(x, y, WIDTH - OVERLAP, HEIGHT, name, action);
            this.index = index;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

        /** Невыбранные рисуются до окна (окно закрывает их край), выбранная — после, сливаясь с ним. */
        void drawBody(GuiGraphics g) {
            tab(g, selected, getX(), getY(), WIDTH, HEIGHT);
        }

        void drawIcon(GuiGraphics g) {
            icon(g, getX() + 8, getY() + 5, TAB_ICON_U[index], 0, 16, 16);
        }
    }

    /** Кнопка-переключатель 22x22 с иконкой 16x16 — ванильная кнопка маяка. Выбранная выглядит нажатой, выключенная — тёмной, с бледной иконкой. */
    static class Toggle extends Widget {

        final int value, iconU, iconV;
        boolean checked;

        Toggle(int x, int y, int value, int iconU, int iconV, Component name, Runnable action) {
            this(x, y, 22, 22, value, iconU, iconV, name, action);
        }

        Toggle(int x, int y, int w, int h, int value, int iconU, int iconV, Component name, Runnable action) {
            super(x, y, w, h, name, action);
            this.value = value;
            this.iconU = iconU;
            this.iconV = iconV;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            beaconButton(g, getX(), getY(), active, checked, isHovered());
            drawIcon(g, getX() + 3, getY() + 3);
            if (!active) g.fill(getX() + 3, getY() + 3, getX() + 19, getY() + 19, 0xA0303030);
        }

        /** Иконка 16x16 в (x, y). */
        void drawIcon(GuiGraphics g, int x, int y) {
            icon(g, x, y, iconU, iconV, 16, 16);
        }
    }

    /** Переключатель с иконкой ванильного предмета (так он меняется вместе с ресурспаком). */
    static class ItemToggle extends Toggle {

        private final ItemStack stack;

        ItemToggle(int x, int y, ItemStack stack, Component name, Runnable action) {
            super(x, y, 0, 0, 0, name, action);
            this.stack = stack;
        }

        @Override
        void drawIcon(GuiGraphics g, int x, int y) {
            //? if >=26.1 {
            /*g.item(stack, x, y);
            *///?} else {
            g.renderItem(stack, x, y);
            //?}
        }
    }

    /** Выпадающий список с иконками 16x16 (из ряда iconV, по порядку значений): закрытый — ванильная кнопка с иконкой, коротким названием выбранного значения (label до " - ") и стрелкой, нажатие открывает и закрывает его (action); открытый — пункты той же ширины над кнопкой. Открытый список окно рисует последним (drawList), поверх подписей и предметов, и отдаёт ему клики (click) до всего остального. Полное название и пояснение пункта — в подсказке. */
    static class Dropdown extends Widget {

        static final int ROW = 18;
        final int count, iconV;
        final IntFunction<String> label;
        int value;
        boolean open;

        Dropdown(int x, int y, int w, int count, int iconV, IntFunction<String> label, Runnable action) {
            super(x, y, w, 22, Component.empty(), action);
            this.count = count;
            this.iconV = iconV;
            this.label = label;
        }

        /** Короткое название пункта: до " - " ("Cover - заполнить с обрезкой" -> "Cover"). */
        String shortLabel(int i) {
            String full = label.apply(i);
            int cut = full.indexOf(" - ");
            return cut > 0 ? full.substring(0, cut) : full;
        }

        /** Пункт открытого списка под мышью или -1. */
        int itemAt(double mouseX, double mouseY) {
            if (!open || mouseX < getX() || mouseX >= getX() + width) return -1;
            int top = getY() - count * ROW;
            if (mouseY < top || mouseY >= getY()) return -1;
            return (int) (mouseY - top) / ROW;
        }

        /** Клик, пока список открыт: выбирает пункт (true — значение сменилось) и закрывает список. */
        boolean click(double mouseX, double mouseY) {
            int item = itemAt(mouseX, mouseY);
            open = false;
            if (item < 0 || item == value) return false;
            value = item;
            return true;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY();
            button(g, x, y, width, height, active, isHovered() && !open);
            icon(g, x + 3, y + 3, value * 16, iconV, 16, 16);
            g.drawString(font(), shortLabel(value), x + 22, y + 7, isHovered() && !open ? 0xFFFFFFA0 : 0xFFE0E0E0);
            // Стрелка: вниз — закрыт, вверх — открыт (список раскрывается вверх).
            int ax = x + width - 10, ay = y + 9;
            for (int i = 0; i < 3; i++) {
                int row = open ? ay + i : ay + 2 - i;
                g.fill(ax + i, row, ax + 5 - i, row + 1, 0xFFE0E0E0);
            }
        }

        /** Открытый список; фон и рамка как у ванильной подсказки. Окно рисует его поверх всего (выше предметов в слотах). */
        void drawList(GuiGraphics g, int mouseX, int mouseY) {
            if (!open || !visible) return;
            int x = getX(), w = width, bottom = getY() - 1, top = bottom - count * ROW;
            int bg = 0xF0100010, light = 0x505000FF, dark = 0x5028007F;
            g.fill(x + 1, top - 1, x + w - 1, bottom + 1, bg);
            g.fill(x, top, x + w, bottom, bg);
            g.fillGradient(x + 1, top, x + 2, bottom, light, dark);
            g.fillGradient(x + w - 2, top, x + w - 1, bottom, light, dark);
            g.fill(x + 1, top, x + w - 1, top + 1, light);
            g.fill(x + 1, bottom - 1, x + w - 1, bottom, dark);
            int hover = itemAt(mouseX, mouseY);
            for (int i = 0; i < count; i++) {
                int ry = top + i * ROW;
                if (i == hover) g.fill(x + 2, ry + 1, x + w - 2, ry + ROW - 1, 0x60FFFFFF);
                icon(g, x + 3, ry + 1, i * 16, iconV, 16, 16);
                int color = i == hover ? 0xFFFFFFA0 : i == value ? 0xFFFFFFFF : 0xFFA0A0A0;
                g.drawString(font(), shortLabel(i), x + 22, ry + 5, color);
            }
        }
    }

    /** Ванильный ползунок с целым значением от min до max, подпись — label от значения; change — новое значение (перетаскиванием или колёсиком). Колёсико над ползунком меняет значение функцией wheel (значение, направление: 1 — на себя, вправо; -1 — от себя, влево). */
    static class Slider extends AbstractSliderButton {

        private final int min, max;
        private final IntBinaryOperator wheel;
        private final IntFunction<Component> label;
        private final IntConsumer change;

        Slider(int x, int y, int w, int min, int max, IntBinaryOperator wheel, int value, IntFunction<Component> label, IntConsumer change) {
            super(x, y, w, 20, Component.empty(), 0);
            this.min = min;
            this.max = max;
            this.wheel = wheel;
            this.label = label;
            this.change = change;
            setInt(value);
        }

        int getInt() {
            return min + (int) Math.round(value * (max - min));
        }

        /** Поставить значение без change (окно и так его знает). */
        void setInt(int v) {
            value = (Math.max(min, Math.min(max, v)) - min) / (double) (max - min);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(label.apply(getInt()));
        }

        /** Ползунок встаёт на целое значение. */
        @Override
        protected void applyValue() {
            int v = getInt();
            setInt(v);
            change.accept(v);
        }

        /** Шаг колёсиком (dir: 1 — вправо, -1 — влево) для окна, которое раздаёт колёсико само. Выключенный ползунок не двигается. */
        void scroll(int dir) {
            if (!active) return;
            int v = getInt();
            setInt(wheel.applyAsInt(v, dir));
            if (getInt() != v) change.accept(getInt());
        }

        @Override
        //? if >=1.20.2 {
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        //?} else {
        /*public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        *///?}
            if (scrollY == 0 || !isMouseOver(mouseX, mouseY)) return false;
            int v = getInt();
            setInt(wheel.applyAsInt(v, scrollY < 0 ? 1 : -1));
            if (getInt() != v) change.accept(getInt());
            return true;
        }
    }

    /** Галочка с подписью. */
    static class Check extends Widget {

        boolean checked;

        Check(int x, int y, Component text, boolean checked, Runnable action) {
            super(x, y, 13 + font().width(text), 10, text, action);
            this.checked = checked;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            icon(g, getX(), getY(), checked ? 30 : 20, CHECK_V, 10, 10);
            g.drawString(font(), getMessage(), getX() + 13, getY() + 1, isHovered() ? HOVER : TEXT, false);
        }
    }

    /** Замок привата 20x20: открыт — открытый замок; закрыт — у владельца закрытый замок (его картина), у остальных — голова владельца (лицо с его скина). */
    static class Lock extends Widget {

        /** Владелец закрытого замка; null — открыт. */
        UUID owner;
        String ownerName = "";
        /** Смотрит сам владелец. */
        boolean mine;

        Lock(int x, int y, Runnable action) {
            super(x, y, 20, 20, Component.empty(), action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            button(g, getX(), getY(), width, height, active, isHovered());
            if (owner == null || mine) {
                icon(g, getX() + 5, getY() + 5, owner == null ? ICON_UNLOCKED_U : ICON_LOCKED_U, 0, 10, 10);
            } else {
                face(g, owner, ownerName, getX() + 2, getY() + 2, 16);
            }
        }
    }

    /** Подпись 20x20: не подписана — перо; подписана (или подпишется при закрытии окна) — голова подписавшего. */
    static class Sign extends Widget {

        /** Кто подписал; null — никто. */
        UUID signer;
        String signerName = "";

        Sign(int x, int y, Runnable action) {
            super(x, y, 20, 20, Component.translatable("minepapers.gui.sign"), action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            button(g, getX(), getY(), width, height, active, isHovered());
            if (signer == null) {
                icon(g, getX() + 2, getY() + 2, PEN_U, PEN_V, 16, 16);
            } else {
                face(g, signer, signerName, getX() + 2, getY() + 2, 16);
            }
        }
    }

    /** Пометка NSFW 20x20: "18+" — серая, у помеченной картины — красная. */
    static class Nsfw extends Widget {

        boolean marked;

        Nsfw(int x, int y, Runnable action) {
            super(x, y, 20, 20, Component.translatable("minepapers.gui.nsfw"), action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            button(g, getX(), getY(), width, height, active, isHovered());
            icon(g, getX() + 2, getY() + 2, marked ? NSFW_ON_U : NSFW_U, NSFW_V, 16, 16);
        }
    }

    /** Лицо игрока с его скина (см. skin). */
    static void face(GuiGraphics g, UUID id, String name, int x, int y, int size) {
        //? if >=26.1 {
        /*PlayerFaceExtractor.extractRenderState(g, skin(id, name), x, y, size);
        *///?} else {
        PlayerFaceRenderer.draw(g, skin(id, name), x, y, size);
        //?}
    }

    /** Профиль игрока со скином: если у игровых серверов его нет (офлайн-сервер, лаунчер с прокси) — прямо у Mojang, см. MojangProfiles. null — не нашлось. Только в фоновом потоке. */
    private static GameProfile withTextures(GameProfile profile, UUID id, String name) {
        //? if >=26.1 {
        /*if (profile != null && profile.properties().containsKey("textures")) return profile;
        String[] textures = MojangProfiles.textures(id, name);
        if (textures == null) return null;
        return new GameProfile(id, name, new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", textures[0], textures[1]))));
        *///?} else {
        if (profile != null && profile.getProperties().containsKey("textures")) return profile;
        String[] textures = MojangProfiles.textures(id, name);
        if (textures == null) return null;
        GameProfile found = new GameProfile(id, name);
        found.getProperties().put("textures", new Property("textures", textures[0], textures[1]));
        return found;
        //?}
    }

    //? if >=26.1 {
    /*/^* Скины владельцев: пока настоящий не загружен — стандартный (Стив, Алекс...). *^/
    private static final Map<UUID, PlayerSkin> SKINS = new HashMap<UUID, PlayerSkin>();

    /^* Скин игрока: если он на сервере — из списка игроков, иначе его профиль запрашивается (как у голов игроков) и скин подгружается. *^/
    static PlayerSkin skin(UUID id, String name) {
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(id) : null;
        if (info != null) return info.getSkin();
        PlayerSkin known = SKINS.get(id);
        if (known != null) return known;
        PlayerSkin fallback = DefaultPlayerSkin.get(id);
        SKINS.put(id, fallback);
        CompletableFuture.supplyAsync(() -> Optional.ofNullable(withTextures(mc.services().profileResolver().fetchById(id).orElse(null), id, name)),
                Util.backgroundExecutor())
            .thenCompose(p -> p.map(mc.getSkinManager()::get).orElseGet(() -> CompletableFuture.completedFuture(Optional.empty())))
            .thenAccept(s -> s.ifPresent(skin -> mc.execute(() -> SKINS.put(id, skin))));
        return fallback;
    }
    *///?} else if >=1.20.2 {
    /** Скины владельцев: пока настоящий не загружен — стандартный (Стив, Алекс...). */
    private static final Map<UUID, PlayerSkin> SKINS = new HashMap<UUID, PlayerSkin>();

    /** Скин игрока: если он на сервере — из списка игроков, иначе его профиль запрашивается (как у голов игроков) и скин подгружается. */
    static PlayerSkin skin(UUID id, String name) {
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(id) : null;
        if (info != null) return info.getSkin();
        PlayerSkin known = SKINS.get(id);
        if (known != null) return known;
        PlayerSkin fallback = DefaultPlayerSkin.get(id);
        SKINS.put(id, fallback);
        SkullBlockEntity.fetchGameProfile(id)
            .thenApplyAsync(p -> Optional.ofNullable(withTextures(p.orElse(null), id, name)), Util.backgroundExecutor())
            .thenCompose(p -> p.map(mc.getSkinManager()::getOrLoad).orElseGet(() -> CompletableFuture.completedFuture(null)))
            .thenAccept(s -> {
                if (s != null) mc.execute(() -> SKINS.put(id, s));
            });
        return fallback;
    }
    //?} else {
    /*// Текстуры скинов владельцев: пока настоящая не загружена — стандартная (Стив, Алекс...).
    private static final Map<UUID, ResourceLocation> SKINS = new HashMap<UUID, ResourceLocation>();

    // Скин игрока: если он на сервере — из списка игроков, иначе его профиль запрашивается (как у голов игроков) и скин подгружается.
    static ResourceLocation skin(UUID id, String name) {
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() != null ? mc.getConnection().getPlayerInfo(id) : null;
        if (info != null) return info.getSkinLocation();
        ResourceLocation known = SKINS.get(id);
        if (known != null) return known;
        ResourceLocation fallback = DefaultPlayerSkin.getDefaultSkin(id);
        SKINS.put(id, fallback);
        SkullBlockEntity.updateGameprofile(new GameProfile(id, name), p -> CompletableFuture
            .supplyAsync(() -> withTextures(p, id, name), Util.backgroundExecutor())
            .thenAccept(found -> {
                if (found != null) mc.execute(() -> SKINS.put(id, mc.getSkinManager().getInsecureSkinLocation(found)));
            }));
        return fallback;
    }
    *///?}

    /** Маленькая ванильная кнопка (спрайт тянется по девяти частям): с текстом или с иконкой 10x10 (iconU >= 0). */
    static class Small extends Widget {

        final int iconU;

        Small(int x, int y, int w, int h, Component text, int iconU, Runnable action) {
            super(x, y, w, h, text, action);
            this.iconU = iconU;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            button(g, getX(), getY(), width, height, active, isHovered());
            if (iconU >= 0) {
                icon(g, getX() + (width - 10) / 2, getY() + (height - 10) / 2, iconU, 0, 10, 10);
            } else {
                g.drawCenteredString(font(), getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                    isHovered() ? 0xFFFFFFA0 : 0xFFE0E0E0);
            }
        }
    }

    /** Кнопка без фона — только иконка 10x10 по центру своей области. */
    static class Bare extends Small {

        Bare(int x, int y, int w, int h, Component text, int iconU, Runnable action) {
            super(x, y, w, h, text, iconU, action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            icon(g, getX() + (width - 10) / 2, getY() + (height - 10) / 2, iconU, 0, 10, 10);
        }
    }
}
