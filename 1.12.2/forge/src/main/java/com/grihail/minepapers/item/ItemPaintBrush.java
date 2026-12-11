package com.grihail.minepapers.item;

import com.grihail.minepapers.MinePapers;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

/** Кисть с палитрой: ПКМ по картине открывает редактор рисунка поверх неё (см. EntityPicture.processInitialInteract и network.PacketOpenDrawing). */
public class ItemPaintBrush extends Item {

    public ItemPaintBrush() {
        setTranslationKey(MinePapers.MODID + ".paint_brush");
        setCreativeTab(CreativeTabs.TOOLS);
        setMaxStackSize(1);
    }

    /** Название по ключу из общих словарей (как в 1.13+), а не по старому item.*.name. */
    @Override
    @SuppressWarnings("deprecation")
    public String getItemStackDisplayName(ItemStack stack) {
        return net.minecraft.util.text.translation.I18n.translateToLocal("item." + MinePapers.MODID + ".paint_brush").trim();
    }

    /** Кисть в руке игрока (в любой). */
    public static boolean isHeld(EntityPlayer player) {
        return player.getHeldItemMainhand().getItem() == MinePapers.paintBrush
            || player.getHeldItemOffhand().getItem() == MinePapers.paintBrush;
    }

    /** Рецепт без формы: палка, перо, любые доски и три красителя (красный, зелёный, синий). */
    public static IRecipe recipe() {
        return new ShapelessOreRecipe(null, new ItemStack(MinePapers.paintBrush), Items.STICK, Items.FEATHER, "plankWood",
            "dyeRed", "dyeGreen", "dyeBlue");
    }
}
