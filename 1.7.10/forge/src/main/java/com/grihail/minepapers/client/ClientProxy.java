package com.grihail.minepapers.client;

import com.grihail.minepapers.CommonProxy;
import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.picture.ContainerPictureFrame;
import com.grihail.minepapers.picture.EntityPicture;
import com.grihail.minepapers.picture.FrameHolder;

import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.world.World;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.MinecraftForge;

public class ClientProxy extends CommonProxy {

    private int tickCounter;

    @Override
    public void preInit() {
        ClientHost.install(new MinePapersClientHost());
        RenderingRegistry.registerEntityRenderingHandler(EntityPicture.class, new RenderPicture());
        MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(MinePapers.frame), new RenderPictureItem());
        FMLCommonHandler.instance().bus().register(this);
        PictureControls controls = new PictureControls();
        FMLCommonHandler.instance().bus().register(controls);
        MinecraftForge.EVENT_BUS.register(controls);
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        FrameHolder holder = id == GUI_FRAME ? FrameHolder.of(player, x) : null;
        if (holder != null) ImageSync.setServerImageMb(z);
        return holder != null ? new GuiPictureFrame(new ContainerPictureFrame(player.inventory, holder, y != 0)) : null;
    }

    @Override
    public void onFilesNeeded(byte[] hashes) {
        ImageSync.onFilesNeeded(hashes);
    }

    @Override
    public void onReload(final String key, final int entity) {
        Minecraft.getMinecraft().func_152344_a(() -> {
            PictureManager.reload(key);
            if (entity >= 0) ImageSync.reofferRequested(entity, key);
        });
    }

    @Override
    public void onDrawingOpened(final int entityId, final int maxImageMb) {
        Minecraft.getMinecraft().func_152344_a(() -> {
            ImageSync.setServerImageMb(maxImageMb);
            GuiDrawing.open(entityId);
        });
    }

    @Override
    public void onFileChunk(byte[] hash, int total, int offset, byte[] data) {
        ImageSync.onFileChunk(hash, total, offset, data);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ImageSync.tick();
        if (++tickCounter % 40 == 0) {
            PictureManager.tick();
        }
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        ImageSync.onDisconnect();
    }
}
