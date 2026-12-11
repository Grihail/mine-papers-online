package com.grihail.minepapers.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.opengl.GL11;

import com.grihail.minepapers.MinePapers;
import com.grihail.minepapers.block.BlockPictureFrame;
import com.grihail.minepapers.picture.PictureFrame;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.IItemRenderer;

/** Иконка настроенной рамки: рамка из выбранной текстуры по пропорциям холста и уменьшенная картинка внутри (на сетке 16x16, как у обычных предметов). В руке и на земле — пластинка толщиной в пиксель. Ненастроенные рамки рисуются обычной иконкой, без этого класса. */
public class RenderPictureItem implements IItemRenderer {

    private static final int ICON = IconLayout.ICON, RING = IconLayout.RING;
    private static final float THICKNESS = 1f / 16f;
    private static final ResourceLocation GLINT = new ResourceLocation("textures/misc/enchanted_item_glint.png");
    /** Шахматка под картинкой без холста в инвентаре: прозрачный фон картинки виден как сетка, и картина не теряется в слоте. Клетка — пиксель иконки. */
    private static final ResourceLocation ALPHA_GRID = new ResourceLocation(MinePapers.MODID, "textures/misc/alpha_grid.png");
    /** Значок "18+" на скрытой картине NSFW (как на холсте в мире). */
    private static final ResourceLocation NSFW_MARK = new ResourceLocation(MinePapers.MODID, "textures/misc/nsfw.png");
    /** Метки светящегося материала (см. IconLayout.glowMark). */
    private static final ResourceLocation GLOW_MARKS = new ResourceLocation(MinePapers.MODID, "textures/misc/glow_marks.png");

    private boolean flat;
    private Tessellator t;

    @Override
    public boolean handleRenderType(ItemStack stack, ItemRenderType type) {
        if (type != ItemRenderType.INVENTORY && type != ItemRenderType.ENTITY
            && type != ItemRenderType.EQUIPPED && type != ItemRenderType.EQUIPPED_FIRST_PERSON) return false;
        return stack.hasTagCompound() && stack.getTagCompound().hasKey(BlockPictureFrame.ITEM_TAG);
    }

    @Override
    public boolean shouldUseRenderHelper(ItemRenderType type, ItemStack stack, ItemRendererHelper helper) {
        return type == ItemRenderType.ENTITY
            && (helper == ItemRendererHelper.ENTITY_ROTATION || helper == ItemRendererHelper.ENTITY_BOBBING);
    }

    @Override
    public void renderItem(ItemRenderType type, ItemStack stack, Object... data) {
        PictureFrame s = new PictureFrame();
        s.readSettings(stack.getTagCompound().getCompoundTag(BlockPictureFrame.ITEM_TAG));
        IconLayout l = new IconLayout(s);
        boolean canvasBlock = l.canvasBlock;
        int ring = l.ring, iw = l.iw, ih = l.ih, x0 = l.x0, y0 = l.y0, x1 = l.x1, y1 = l.y1;
        int cx0 = l.cx0, cy0 = l.cy0, cx1 = l.cx1, cy1 = l.cy1;
        PictureManager.Variant thumb = l.thumbnail(), drawing = l.drawing(thumb);

        flat = type == ItemRenderType.INVENTORY;
        t = Tessellator.instance;
        Minecraft mc = Minecraft.getMinecraft();
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_CULL_FACE);
        if (type == ItemRenderType.ENTITY) GL11.glTranslatef(-0.5f, -0.25f, THICKNESS / 2);

        surfaces.clear();

        // 1. Рамка (и торцы пластинки)
        if (ring > 0) {
            FrameSkin skin = FrameSkin.border(s.border);
            mc.getTextureManager().bindTexture(skin.atlas);
            t.startDrawingQuads();
            t.setColorOpaque_F(skin.r, skin.g, skin.b);
            for (int face = 0; face < faces(); face++) ring(skin.icon, face, x0, y0, x1, y1, iw, ih);
            if (!flat) sides(skin.icon, x0, y0, x1, y1);
            t.draw();
        } else if (canvasBlock && !flat) {
            // Холст без рамки: торцы — из самого холста.
            FrameSkin canvas = FrameSkin.canvas(s.canvas);
            mc.getTextureManager().bindTexture(canvas.atlas);
            t.startDrawingQuads();
            t.setColorOpaque_F(canvas.r, canvas.g, canvas.b);
            sides(canvas.icon, x0, y0, x1, y1);
            t.draw();
        }

        // 2. Картинка и рисунок кистью над ней. На холсте из блока — на его фоне, как в мире. Без холста и у пластины прозрачный фон картинки остаётся прозрачным (в инвентаре под ним шахматка), а в руке и на земле она выдавливается по пикселям, как обычные предметы.
        if (thumb != null || drawing != null) {
            if (canvasBlock) {
                FrameSkin canvas = FrameSkin.canvas(s.canvas);
                mc.getTextureManager().bindTexture(canvas.atlas);
                t.startDrawingQuads();
                t.setColorOpaque_F(canvas.r, canvas.g, canvas.b);
                for (int face = 0; face < faces(); face++) atlasRect(canvas.icon, face, cx0, cy0, cx1, cy1);
                t.draw();
            }

            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (!canvasBlock && flat) {
                mc.getTextureManager().bindTexture(ALPHA_GRID);
                t.startDrawingQuads();
                t.setColorRGBA_F(1f, 1f, 1f, 1f);
                rect(0, cx0, cy0, cx1, cy1, cx0 / (double) ICON, cy0 / (double) ICON, cx1 / (double) ICON, cy1 / (double) ICON, 0);
                t.draw();
            }
            double[] p = thumb != null ? l.picture(thumb) : null;
            if (p != null) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, (Integer) thumb.getTexture());
                if (ring == 0 && !canvasBlock && !flat) {
                    extruded(p[0], p[1], p[2], p[3], 0, 0, 1, 1, thumb.width, thumb.height);
                    surface(p[0], p[1], p[2], p[3], 0);
                } else {
                    t.startDrawingQuads();
                    t.setColorOpaque_F(1f, 1f, 1f);
                    for (int face = 0; face < faces(); face++) rect(face, p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], 1);
                    t.draw();
                }
            }
            double[] d = drawing != null ? l.picture(drawing) : null;
            if (d != null) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, (Integer) drawing.getTexture());
                t.startDrawingQuads();
                t.setColorOpaque_F(1f, 1f, 1f);
                for (int face = 0; face < faces(); face++) rect(face, d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7], 2);
                t.draw();
            }
            if (!blend) GL11.glDisable(GL11.GL_BLEND);
        } else if (canvasBlock) {
            // Пока картинки нет — на холсте пейзаж с обычной иконки
            mc.getTextureManager().bindTexture(TextureMap.locationItemsTexture);
            IIcon placeholder = Item.getItemFromBlock(MinePapers.frame).getIconFromDamage(0);
            t.startDrawingQuads();
            t.setColorOpaque_F(1f, 1f, 1f);
            for (int face = 0; face < faces(); face++) atlasRect(placeholder, face, cx0, cy0, cx1, cy1);
            t.draw();
        } else if (flat) {
            // Без холста заглушки нет, как в мире: в инвентаре — только шахматка.
            mc.getTextureManager().bindTexture(ALPHA_GRID);
            t.startDrawingQuads();
            t.setColorRGBA_F(1f, 1f, 1f, 1f);
            rect(0, cx0, cy0, cx1, cy1, cx0 / (double) ICON, cy0 / (double) ICON, cx1 / (double) ICON, cy1 / (double) ICON, 0);
            t.draw();
        }

        // 2б. Стекло поверх картинки, как в мире: обычное стекло мода или текстура блока из слота стекла — на весь холст.
        if (s.glass) {
            FrameSkin glass = FrameSkin.glass(s.pane);
            mc.getTextureManager().bindTexture(glass.atlas);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            t.startDrawingQuads();
            t.setColorOpaque_F(glass.r, glass.g, glass.b);
            for (int face = 0; face < faces(); face++) {
                rect(face, cx0, cy0, cx1, cy1, glass.icon.getInterpolatedU(0), glass.icon.getInterpolatedV(0),
                    glass.icon.getInterpolatedU(16), glass.icon.getInterpolatedV(16), 3);
            }
            t.draw();
            if (!blend) GL11.glDisable(GL11.GL_BLEND);
        }

        // 3. Скрытая картина NSFW: поверх заглушки — значок "18+" по центру холста, квадратом по меньшей стороне.
        if (l.hidden) {
            double[] m = l.nsfwMark();
            mc.getTextureManager().bindTexture(NSFW_MARK);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            t.startDrawingQuads();
            t.setColorRGBA_F(1f, 1f, 1f, 1f);
            for (int face = 0; face < faces(); face++) rect(face, m[0], m[1], m[2], m[3], 0, 0, 1, 1, 3);
            t.draw();
            if (!blend) GL11.glDisable(GL11.GL_BLEND);
        }
        // 4. В инвентаре — метка светящегося материала в правом верхнем углу.
        int glow = IconLayout.glowMarkKind(PictureFrame.isGlowDust(s.glow.stack), s.glowLevel());
        if (flat && glow != IconLayout.GLOW_MARK_NONE) {
            double[] m = IconLayout.glowMark(), uv = IconLayout.glowMarkUv(glow);
            mc.getTextureManager().bindTexture(GLOW_MARKS);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            t.startDrawingQuads();
            t.setColorRGBA_F(1f, 1f, 1f, 1f);
            rect(0, m[0], m[1], m[2], m[3], uv[0], uv[1], uv[2], uv[3], 4);
            t.draw();
            if (!blend) GL11.glDisable(GL11.GL_BLEND);
        }
        if (stack.hasEffect(0)) glint(mc);

        GL11.glPopMatrix();
        GL11.glColor4f(1f, 1f, 1f, 1f);
        if (cull) GL11.glEnable(GL11.GL_CULL_FACE);
        mc.getTextureManager().bindTexture(TextureMap.locationItemsTexture);
    }

    /** Все нарисованные лицевые прямоугольники {сторона, x0, y0, x1, y1, слой}: блеск повторяет их один в один. Проверка глубины у блеска — "равно", и одинаковая глубина гарантирована только у тех же самых вершин; один большой прямоугольник поверх рамки из девяти частей мерцал бы. */
    private final List<double[]> surfaces = new ArrayList<double[]>();
    /** Записывать прямоугольники (выключено, пока рисуется сам блеск). */
    private boolean recording = true;

    /** Плоскость, нарисованная не через rect() (объёмная пластинка ванильным ItemRenderer), — обе её стороны. */
    private void surface(double x0, double y0, double x1, double y1, int layer) {
        for (int face = 0; face < faces(); face++) surfaces.add(new double[] { face, x0, y0, x1, y1, layer });
    }

    /** Блеск зачарования (заприваченная картина). Свой рендерер предмета ванильного блеска не получает, поэтому рисуем его как ванильный (ItemRenderer.renderItem): два бегущих слоя текстуры блеска поверх уже нарисованных плоскостей (глубина "равно"), с одними координатами по всей иконке. */
    private void glint(Minecraft mc) {
        mc.getTextureManager().bindTexture(GLINT);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        GL11.glDepthFunc(GL11.GL_EQUAL);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(GL11.GL_SRC_COLOR, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ZERO);
        float k = 0.76f;
        GL11.glColor4f(0.5f * k, 0.25f * k, 0.8f * k, 1f);
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        for (int pass = 0; pass < 2; pass++) {
            long period = pass == 0 ? 3000L : 4873L;
            float shift = (Minecraft.getSystemTime() % period) / (float) period * 8f;
            GL11.glPushMatrix();
            GL11.glScalef(0.125f, 0.125f, 0.125f);
            GL11.glTranslatef(pass == 0 ? shift : -shift, 0f, 0f);
            GL11.glRotatef(pass == 0 ? -50f : 10f, 0f, 0f, 1f);
            t.startDrawingQuads();
            recording = false;
            for (double[] r : surfaces) {
                rect((int) r[0], r[1], r[2], r[3], r[4], r[1] / ICON, r[2] / ICON, r[3] / ICON, r[4] / ICON, (int) r[5]);
            }
            recording = true;
            t.draw();
            GL11.glPopMatrix();
        }
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        OpenGlHelper.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        if (!blend) GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    /** Объёмная пластинка по пикселям текстуры (прозрачные пиксели — дыры, торцы повторяют форму), как у ванильных предметов. Прямоугольник (x0, y0)–(x1, y1) — в пикселях иконки, (u0, v0)–(u1, v1) — его часть текстуры. */
    private void extruded(double x0, double y0, double x1, double y1,
                          double u0, double v0, double u1, double v1, int texW, int texH) {
        GL11.glPushMatrix();
        GL11.glTranslated(1 - x1 / ICON, 1 - y1 / ICON, 0);
        GL11.glScaled((x1 - x0) / ICON, (y1 - y0) / ICON, 1);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        ItemRenderer.renderItemIn2D(t, (float) u1, (float) v0, (float) u0, (float) v1, texW, texH, THICKNESS);
        GL11.glPopMatrix();
    }

    /** В инвентаре — одна лицевая сторона, в мире — лицевая и задняя. */
    private int faces() {
        return flat ? 1 : 2;
    }

    /** Рамка из 9 частей: углы 2x2 из углов текстуры, стороны — из её краёв. */
    private void ring(IIcon icon, int face, int x0, int y0, int x1, int y1, int iw, int ih) {
        int r = RING;
        texRect(icon, face, x0, y0, x0 + r, y0 + r, 0, 0);
        texRect(icon, face, x1 - r, y0, x1, y0 + r, ICON - r, 0);
        texRect(icon, face, x0, y1 - r, x0 + r, y1, 0, ICON - r);
        texRect(icon, face, x1 - r, y1 - r, x1, y1, ICON - r, ICON - r);
        texRect(icon, face, x0 + r, y0, x1 - r, y0 + r, r, 0);
        texRect(icon, face, x0 + r, y1 - r, x1 - r, y1, r, ICON - r);
        texRect(icon, face, x0, y0 + r, x0 + r, y1 - r, 0, r);
        texRect(icon, face, x1 - r, y0 + r, x1, y1 - r, ICON - r, r);
    }

    /** Торцы пластинки: крайний ряд пикселей текстуры по всей толщине. */
    private void sides(IIcon icon, int x0, int y0, int x1, int y1) {
        double u0 = icon.getInterpolatedU(x0), u1 = icon.getInterpolatedU(x1);
        double v0 = icon.getInterpolatedV(y0), v1 = icon.getInterpolatedV(y1);
        double top0 = icon.getInterpolatedV(0), top1 = icon.getInterpolatedV(1);
        double bot0 = icon.getInterpolatedV(ICON - 1), bot1 = icon.getInterpolatedV(ICON);
        double left0 = icon.getInterpolatedU(0), left1 = icon.getInterpolatedU(1);
        double right0 = icon.getInterpolatedU(ICON - 1), right1 = icon.getInterpolatedU(ICON);
        // y иконки идёт вниз, а в мире — вверх; x зеркальный (см. vertex)
        t.setNormal(0f, 1f, 0f);
        sideH(x0, x1, y0, u0, u1, top0, top1);
        t.setNormal(0f, -1f, 0f);
        sideH(x0, x1, y1, u0, u1, bot0, bot1);
        t.setNormal(1f, 0f, 0f);
        sideV(x0, y0, y1, v0, v1, left0, left1);
        t.setNormal(-1f, 0f, 0f);
        sideV(x1, y0, y1, v0, v1, right0, right1);
    }

    /** Горизонтальный торец на высоте y: u вдоль ребра, v — поперёк (по толщине). */
    private void sideH(int x0, int x1, int y, double u0, double u1, double va, double vb) {
        vertex(x0, y, 0, u0, va);
        vertex(x1, y, 0, u1, va);
        vertex(x1, y, -THICKNESS, u1, vb);
        vertex(x0, y, -THICKNESS, u0, vb);
    }

    /** Вертикальный торец на x: v вдоль ребра, u — поперёк. */
    private void sideV(int x, int y0, int y1, double v0, double v1, double ua, double ub) {
        vertex(x, y0, 0, ua, v0);
        vertex(x, y1, 0, ua, v1);
        vertex(x, y1, -THICKNESS, ub, v1);
        vertex(x, y0, -THICKNESS, ub, v0);
    }

    /** Кусок текстуры того же размера, что и на иконке, начиная с пикселя (tu, tv). */
    private void texRect(IIcon icon, int face, int x0, int y0, int x1, int y1, int tu, int tv) {
        if (x1 <= x0 || y1 <= y0) return;
        rect(face, x0, y0, x1, y1, icon.getInterpolatedU(tu), icon.getInterpolatedV(tv),
            icon.getInterpolatedU(tu + x1 - x0), icon.getInterpolatedV(tv + y1 - y0), 0);
    }

    /** Кусок текстуры с тех же пикселей, что и на иконке. */
    private void atlasRect(IIcon icon, int face, int x0, int y0, int x1, int y1) {
        rect(face, x0, y0, x1, y1, icon.getInterpolatedU(x0), icon.getInterpolatedV(y0),
            icon.getInterpolatedU(x1), icon.getInterpolatedV(y1), 0);
    }

    /** Прямоугольник в пикселях иконки (x вправо, y вниз). layer > 0 — чуть ближе к зрителю, чтобы не мерцать. face 0 — лицевая сторона, 1 — задняя (в инвентаре только лицевая). */
    private void rect(int face, double x0, double y0, double x1, double y1,
                      double u0, double v0, double u1, double v1, int layer) {
        if (recording) surfaces.add(new double[] { face, x0, y0, x1, y1, layer });
        float z;
        if (flat) {
            z = layer * 0.01f;
        } else if (face == 0) {
            t.setNormal(0f, 0f, 1f);
            z = layer * 0.001f;
        } else {
            t.setNormal(0f, 0f, -1f);
            z = -THICKNESS - layer * 0.001f;
        }
        vertex(x0, y0, z, u0, v0);
        vertex(x1, y0, z, u1, v0);
        vertex(x1, y1, z, u1, v1);
        vertex(x0, y1, z, u0, v1);
    }

    /** В инвентаре — экранные пиксели; в мире — как у ванильных предметов: 0..1, зеркально по x, y вверх. */
    private void vertex(double x, double y, float z, double u, double v) {
        if (flat) {
            t.addVertexWithUV(x, y, z, u, v);
        } else {
            t.addVertexWithUV(1 - x / ICON, 1 - y / ICON, z, u, v);
        }
    }
}
