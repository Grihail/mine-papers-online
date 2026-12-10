package com.grihail.minepapers;

import java.io.File;

import com.grihail.minepapers.block.BlockPictureFiller;
import com.grihail.minepapers.block.BlockPictureFrame;
import com.grihail.minepapers.block.BlockPictureLight;
import com.grihail.minepapers.block.ItemPictureFrame;
import com.grihail.minepapers.block.RecipePictureFrame;
import com.grihail.minepapers.block.TileLegacyPicture;
import com.grihail.minepapers.item.ItemPaintBrush;
import com.grihail.minepapers.network.PacketBreakPicture;
import com.grihail.minepapers.network.PacketCloseDrawing;
import com.grihail.minepapers.network.PacketDrawingOpened;
import com.grihail.minepapers.network.PacketFileChunk;
import com.grihail.minepapers.network.PacketHashes;
import com.grihail.minepapers.network.PacketOfferFiles;
import com.grihail.minepapers.network.PacketOpenDrawing;
import com.grihail.minepapers.network.PacketOpenFrame;
import com.grihail.minepapers.network.PacketPasteMaterials;
import com.grihail.minepapers.network.PacketReload;
import com.grihail.minepapers.network.PacketReloadRequest;
import com.grihail.minepapers.network.PacketSaveDrawing;
import com.grihail.minepapers.network.PacketSaveFrame;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.server.CommandMinePapers;
import com.grihail.minepapers.server.ServerImages;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.common.registry.EntityRegistry;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.RecipeSorter;

/** Версию FML берёт из version.properties (minepapers.version), а туда, как и в mcmod.info, её при сборке подставляет mod_version из gradle.properties. */
@Mod(modid = MinePapers.MODID, name = MinePapers.NAME, useMetadata = true)
public class MinePapers {

    public static final String MODID = "minepapers";
    public static final String NAME = "Mine Papers Online";
    /** Версия мода — та, что нашёл FML, ставится в preInit. */
    public static String VERSION = "";

    @Mod.Instance(MODID)
    public static MinePapers instance;

    @SidedProxy(clientSide = "com.grihail.minepapers.client.ClientProxy", serverSide = "com.grihail.minepapers.CommonProxy")
    public static CommonProxy proxy;

    public static SimpleNetworkWrapper network;
    public static BlockPictureFrame frame;
    public static BlockPictureFiller filler;
    /** Кисть с палитрой: ПКМ по картине — редактор рисунка. */
    public static ItemPaintBrush paintBrush;
    /** Свет светящихся картин. */
    public static BlockPictureLight light;

    /** Папка с локальными картинками: config/minepapers */
    public static File picturesDir;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        VERSION = Loader.instance().activeModContainer().getVersion();
        picturesDir = new File(event.getModConfigurationDirectory(), MODID);
        ModConfig.load(event.getModConfigurationDirectory());
        if (!picturesDir.exists()) {
            picturesDir.mkdirs();
        }

        // Картина — сущность. Блок нужен предмету картины и старым сохранениям, где картины были блоками.
        frame = new BlockPictureFrame();
        GameRegistry.registerBlock(frame, ItemPictureFrame.class, "picture_frame");
        GameRegistry.registerTileEntity(TileLegacyPicture.class, MODID + ":picture_frame");
        filler = new BlockPictureFiller();
        GameRegistry.registerBlock(filler, null, "picture_frame_part");
        light = new BlockPictureLight();
        GameRegistry.registerBlock(light, null, "picture_light");
        paintBrush = new ItemPaintBrush();
        GameRegistry.registerItem(paintBrush, "paint_brush");
        EntityRegistry.registerModEntity(EntityPicture.class, "picture", 0, this, 160, Integer.MAX_VALUE, false);

        network = NetworkRegistry.INSTANCE.newSimpleChannel(MODID);
        network.registerMessage(PacketSaveFrame.Handler.class, PacketSaveFrame.class, 0, Side.SERVER);
        network.registerMessage(PacketOfferFiles.Handler.class, PacketOfferFiles.class, 1, Side.SERVER);
        network.registerMessage(PacketHashes.Need.Handler.class, PacketHashes.Need.class, 2, Side.CLIENT);
        network.registerMessage(PacketFileChunk.Upload.Handler.class, PacketFileChunk.Upload.class, 3, Side.SERVER);
        network.registerMessage(PacketHashes.Request.Handler.class, PacketHashes.Request.class, 4, Side.SERVER);
        network.registerMessage(PacketFileChunk.Handler.class, PacketFileChunk.class, 5, Side.CLIENT);
        network.registerMessage(PacketBreakPicture.Handler.class, PacketBreakPicture.class, 6, Side.SERVER);
        network.registerMessage(PacketOpenFrame.Handler.class, PacketOpenFrame.class, 7, Side.SERVER);
        network.registerMessage(PacketPasteMaterials.Handler.class, PacketPasteMaterials.class, 8, Side.SERVER);
        network.registerMessage(PacketReload.Handler.class, PacketReload.class, 9, Side.CLIENT);
        network.registerMessage(PacketReloadRequest.Handler.class, PacketReloadRequest.class, 10, Side.SERVER);
        network.registerMessage(PacketOpenDrawing.Handler.class, PacketOpenDrawing.class, 11, Side.SERVER);
        network.registerMessage(PacketDrawingOpened.Handler.class, PacketDrawingOpened.class, 12, Side.CLIENT);
        network.registerMessage(PacketSaveDrawing.Handler.class, PacketSaveDrawing.class, 13, Side.SERVER);
        network.registerMessage(PacketCloseDrawing.Handler.class, PacketCloseDrawing.class, 14, Side.SERVER);
        NetworkRegistry.INSTANCE.registerGuiHandler(this, proxy);
        ServerImages.install();
        FMLCommonHandler.instance().bus().register(new ServerImages.Events());
        FMLCommonHandler.instance().bus().register(new RecipePictureFrame.Events());

        proxy.preInit();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        // Новая рамка — по рецепту из config/minepapers.json (по умолчанию: рамка, картина, книга с пером, стеклянная панель).
        GameRegistry.addRecipe(RecipePictureFrame.frameRecipe());
        // Копирование настроенной рамки и сброс настроек
        RecipeSorter.register(MODID + ":frame_copy", RecipePictureFrame.class, RecipeSorter.Category.SHAPELESS,
            "after:minecraft:shapeless");
        GameRegistry.addRecipe(new RecipePictureFrame());
        GameRegistry.addRecipe(ItemPaintBrush.recipe());
    }

    /** Команда /minepapers (перезагрузка картинок картин), работает и в командных блоках. */
    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandMinePapers());
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        ServerImages.reset();
    }
}
