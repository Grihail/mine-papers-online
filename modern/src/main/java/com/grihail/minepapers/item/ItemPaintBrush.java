package com.grihail.minepapers.item;

import com.grihail.minepapers.MinePapers;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;

/** Кисть с палитрой: ПКМ по картине открывает редактор рисунка поверх неё (см. EntityPicture.interact и network.PacketOpenDrawing). Рецепт — data/minepapers/recipe/paint_brush.json. */
public class ItemPaintBrush extends Item {

    public ItemPaintBrush(Properties properties) {
        super(properties);
    }

    /** Кисть в руке игрока (в любой). */
    public static boolean isHeld(Player player) {
        return player.getMainHandItem().is(MinePapers.PAINT_BRUSH.get()) || player.getOffhandItem().is(MinePapers.PAINT_BRUSH.get());
    }
}
