package com.grihail.minepapers.item;

import com.grihail.minepapers.MinePapers;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.StatCollector;
import net.minecraftforge.oredict.ShapelessOreRecipe;

/** Кисть с палитрой: ПКМ по картине открывает редактор рисунка поверх неё (см. EntityPicture.interactFirst и network.PacketOpenDrawing). Второй руки в 1.7.10 нет — кисть должна быть в руке. */
public class ItemPaintBrush extends Item {

    public ItemPaintBrush() {
        setUnlocalizedName(MinePapers.MODID + ".paint_brush");
        setTextureName(MinePapers.MODID + ":paint_brush");
        setCreativeTab(CreativeTabs.tabTools);
        setMaxStackSize(1);
    }

    /** Название по ключу из общих словарей (как в 1.13+), а не по старому item.*.name. */
    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        return StatCollector.translateToLocal("item." + MinePapers.MODID + ".paint_brush").trim();
    }

    /** Кисть в руке игрока. */
    public static boolean isHeld(EntityPlayer player) {
        ItemStack held = player.getCurrentEquippedItem();
        return held != null && held.getItem() == MinePapers.paintBrush;
    }

    /** Рецепт без формы: палка, перо, любые доски и три красителя (красный, зелёный, синий). */
    public static IRecipe recipe() {
        return new ShapelessOreRecipe(new ItemStack(MinePapers.paintBrush), Items.stick, Items.feather, "plankWood",
            "dyeRed", "dyeGreen", "dyeBlue");
    }
}
