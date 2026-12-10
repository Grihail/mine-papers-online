package com.grihail.minepapers.drawing;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.grihail.minepapers.network.SharedImage;

/**
 * Рисунок поверх картины: стопка снизу вверх из векторных объектов и растровых слоёв в порядке создания. Слои невидимы пользователю: карандаш, кисть, заливка и вставка
 * рисуют в верхний растровый слой, если он верхний в стопке, иначе поверх начинается новый (см. paintLayer). Слой хранит, сколько объектов под ним (below); соседние слои
 * без объектов между ними сливаются, пустые убираются (normalize).
 * Файл документа (.mpd): "MPD2", int длина JSON, JSON { "w", "h", "shapes", "layers": [{ "below", "x", "y", "w", "h" }] } в UTF-8, затем у каждого слоя int длина и PNG
 * его непрозрачной части. Старый "MPD1" (один растр под всеми объектами) читается. Все видят запечённую картинку (bake): стопка, нарисованная в разрешении документа.
 */
public final class Drawing {

    public static final int MAGIC = 0x4D504432, MAGIC_V1 = 0x4D504431;
    /** Наибольшая сторона документа нового рисунка и при смене разрешения. */
    public static final int MAX_SIDE = 1024;
    /** Предел стороны при чтении чужого файла. */
    public static final int READ_LIMIT = 4096;
    /** Предел числа слоёв при чтении чужого файла. */
    public static final int MAX_LAYERS = 256;
    public static final int MIN_PPB = 16, MAX_PPB = 256;

    private static final AtomicLong IDS = new AtomicLong();

    /** Растровый слой: картинка TYPE_INT_ARGB размера документа и сколько объектов (drawing.shapes) под ним. id не меняется, пока слой жив (по нему история находит слой). */
    public static final class Layer {
        public final long id;
        int below;
        BufferedImage image;

        Layer(long id, int below, BufferedImage image) {
            this.id = id;
            this.below = below;
            this.image = image;
        }

        public int below() {
            return below;
        }

        /** Пиксели слоя: менять можно, размер — только через документ. */
        public BufferedImage image() {
            return image;
        }
    }

    /** Снимок слоёв для истории: порядок (id и below) и пиксели прямоугольника rect у каждого слоя; whole — весь документ своего размера (смена разрешения, "Очистить"). */
    public static final class LayerState {
        final int width, height;
        final Rectangle rect;
        final long[] ids;
        final int[] belows;
        final int[][] pixels;
        final boolean whole;

        LayerState(int width, int height, Rectangle rect, long[] ids, int[] belows, int[][] pixels, boolean whole) {
            this.width = width;
            this.height = height;
            this.rect = rect;
            this.ids = ids;
            this.belows = belows;
            this.pixels = pixels;
            this.whole = whole;
        }

        public Rectangle rect() {
            return new Rectangle(rect);
        }

        public boolean whole() {
            return whole;
        }

        public int size() {
            return ids.length;
        }

        boolean sameAs(LayerState o) {
            if (whole != o.whole || width != o.width || height != o.height || !rect.equals(o.rect)) return false;
            if (!Arrays.equals(ids, o.ids) || !Arrays.equals(belows, o.belows)) return false;
            for (int i = 0; i < pixels.length; i++) if (!Arrays.equals(pixels[i], o.pixels[i])) return false;
            return true;
        }

        long bytes() {
            long b = 32L + 12L * ids.length;
            for (int[] p : pixels) b += 4L * p.length;
            return b;
        }
    }

    /** Идущий мазок для превью (composite): маска, цвет, стирание и слой, на который он ляжет (-1 — на все слои, ластик). */
    public static final class Preview {
        final RasterOps.Mask mask;
        final int color;
        final boolean erase;
        final long layer;

        public Preview(RasterOps.Mask mask, int color, boolean erase, long layer) {
            this.mask = mask;
            this.color = color;
            this.erase = erase;
            this.layer = layer;
        }
    }

    private int width, height;
    public final List<Shape> shapes = new ArrayList<>();
    /** Слои по возрастанию below. */
    private List<Layer> layers = new ArrayList<>();

    public Drawing(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Rectangle full() {
        return new Rectangle(0, 0, width, height);
    }

    /** Копия документа (объекты и пиксели слоёв): её сохраняют в фоне, пока редактор меняет оригинал. */
    public Drawing copy() {
        Drawing d = new Drawing(width, height);
        d.shapes.addAll(copyShapes());
        for (Layer l : layers) d.layers.add(new Layer(l.id, l.below, RasterOps.copy(l.image, full())));
        return d;
    }

    public List<Shape> copyShapes() {
        List<Shape> out = new ArrayList<>(shapes.size());
        for (Shape s : shapes) out.add(s.copy());
        return out;
    }

    /** Растровые слои снизу вверх (только чтение списка). */
    public List<Layer> layers() {
        return Collections.unmodifiableList(layers);
    }

    public Layer layer(long id) {
        for (Layer l : layers) if (l.id == id) return l;
        return null;
    }

    /** Все растровые слои, сведённые в одну картинку (без объектов). */
    public BufferedImage raster() {
        return flattenRaster(full());
    }

    /** Растровые слои в прямоугольнике r, сведённые в картинку размера r (часть вне документа прозрачна). */
    public BufferedImage flattenRaster(Rectangle r) {
        BufferedImage out = RasterOps.newImage(Math.max(1, r.width), Math.max(1, r.height));
        Rectangle in = r.intersection(full());
        if (in.isEmpty()) return out;
        int[] o = RasterOps.pixels(out);
        int ow = out.getWidth();
        for (Layer l : layers) {
            int[] p = RasterOps.pixels(l.image);
            for (int y = in.y; y < in.y + in.height; y++) {
                for (int x = in.x; x < in.x + in.width; x++) {
                    int c = p[y * width + x];
                    if (c >>> 24 == 0) continue;
                    int i = (y - r.y) * ow + (x - r.x);
                    o[i] = RasterOps.blend(o[i], c, 255);
                }
            }
        }
        return out;
    }

    /** Слой, в который рисуют карандаш, кисть, заливка и вставка: верхний растровый, если над ним нет объектов, иначе новый поверх всего. */
    public Layer paintLayer() {
        int n = shapes.size();
        Layer top = layers.isEmpty() ? null : layers.get(layers.size() - 1);
        if (top != null && top.below >= n) return top;
        Layer l = new Layer(IDS.incrementAndGet(), n, RasterOps.newImage(width, height));
        layers.add(l);
        return l;
    }

    /** Пусто: нет объектов и все слои прозрачные — сохранять нечего (рисунок снимается). */
    public boolean isEmpty() {
        if (!shapes.isEmpty()) return false;
        for (Layer l : layers) if (!RasterOps.isClear(l.image)) return false;
        return true;
    }

    // ---- стопка ----

    /** Стопка снизу вверх: Shape и Layer вперемешку. */
    public List<Object> stack() {
        List<Object> out = new ArrayList<>(shapes.size() + layers.size());
        int n = shapes.size(), li = 0;
        for (int i = 0; i <= n; i++) {
            while (li < layers.size() && Math.min(layers.get(li).below, n) <= i) out.add(layers.get(li++));
            if (i < n) out.add(shapes.get(i));
        }
        return out;
    }

    /** Задать стопку (те же объекты и слои в новом порядке). */
    public void setStack(List<Object> items) {
        shapes.clear();
        List<Layer> out = new ArrayList<>();
        for (Object o : items) {
            if (o instanceof Shape) {
                shapes.add((Shape) o);
            } else if (o instanceof Layer) {
                Layer l = (Layer) o;
                l.below = shapes.size();
                out.add(l);
            }
        }
        layers = out;
    }

    /** Убрать объекты из стопки (слои над ними опускаются). */
    public void removeShapes(Collection<Shape> remove) {
        if (remove.isEmpty()) return;
        List<Object> st = stack();
        st.removeIf(o -> o instanceof Shape && containsSame(remove, o));
        setStack(st);
    }

    public void removeShape(Shape s) {
        removeShapes(Collections.singletonList(s));
    }

    private static boolean containsSame(Collection<Shape> list, Object o) {
        for (Shape s : list) if (s == o) return true;
        return false;
    }

    /** Что изменит normalize: рамка пикселей, которые сольются в нижний слой; null — ничего. */
    public Rectangle mergeBounds() {
        Rectangle out = null;
        int n = shapes.size();
        for (int i = 1; i < layers.size(); i++) {
            if (Math.min(layers.get(i).below, n) == Math.min(layers.get(i - 1).below, n)) {
                out = RasterOps.union(out, RasterOps.contentBounds(layers.get(i).image, null));
            }
        }
        return out;
    }

    /** Слить соседние слои без объектов между ними (верхний ложится на нижний), убрать пустые. */
    public void normalize() {
        int n = shapes.size();
        List<Layer> out = new ArrayList<>();
        for (Layer l : layers) {
            l.below = Math.min(l.below, n);
            Layer prev = out.isEmpty() ? null : out.get(out.size() - 1);
            if (prev != null && prev.below == l.below) {
                Rectangle b = RasterOps.contentBounds(l.image, null);
                if (b != null) {
                    int[] d = RasterOps.pixels(prev.image), s = RasterOps.pixels(l.image);
                    for (int y = b.y; y < b.y + b.height; y++) {
                        for (int x = b.x; x < b.x + b.width; x++) {
                            int i = y * width + x;
                            if (s[i] >>> 24 != 0) d[i] = RasterOps.blend(d[i], s[i], 255);
                        }
                    }
                }
                continue;
            }
            out.add(l);
        }
        out.removeIf(l -> RasterOps.isClear(l.image));
        layers = out;
    }

    // ---- снимки для истории ----

    /** Порядок слоёв и их пиксели в прямоугольнике r (null — только порядок). */
    public LayerState captureLayers(Rectangle r) {
        Rectangle in = r == null ? new Rectangle() : r.intersection(full());
        if (in.isEmpty()) in = new Rectangle();
        return capture(in, false);
    }

    /** Весь документ: размер, порядок и все пиксели. */
    public LayerState captureWhole() {
        return capture(full(), true);
    }

    private LayerState capture(Rectangle in, boolean whole) {
        int k = layers.size();
        long[] ids = new long[k];
        int[] belows = new int[k];
        int[][] pixels = new int[k][];
        for (int i = 0; i < k; i++) {
            Layer l = layers.get(i);
            ids[i] = l.id;
            belows[i] = Math.min(l.below, shapes.size());
            pixels[i] = in.isEmpty() ? new int[0] : RasterOps.region(l.image, in);
        }
        return new LayerState(width, height, new Rectangle(in), ids, belows, pixels, whole);
    }

    /** Снимок st на прямоугольнике побольше: снаружи прежнего прямоугольника пиксели берутся у слоёв сейчас (там они не менялись). */
    public LayerState widen(LayerState st, Rectangle r) {
        if (st.whole) return st;
        Rectangle in = RasterOps.union(st.rect, r);
        in = in == null ? new Rectangle() : in.intersection(full());
        if (in.isEmpty() || in.equals(st.rect)) return st;
        int[][] pixels = new int[st.ids.length][];
        for (int i = 0; i < st.ids.length; i++) {
            Layer cur = layer(st.ids[i]);
            int[] p = cur != null ? RasterOps.region(cur.image, in) : new int[in.width * in.height];
            if (!st.rect.isEmpty()) {
                Rectangle pr = st.rect;
                for (int y = 0; y < pr.height; y++) System.arraycopy(st.pixels[i], y * pr.width, p, (pr.y - in.y + y) * in.width + (pr.x - in.x), pr.width);
            }
            pixels[i] = p;
        }
        return new LayerState(st.width, st.height, in, st.ids, st.belows, pixels, false);
    }

    /** Вернуть слои к снимку: порядок, below и пиксели прямоугольника (у whole — весь документ и его размер). Слоёв, которых нет в снимке, не станет. */
    public void restoreLayers(LayerState st) {
        if (st.whole) {
            width = st.width;
            height = st.height;
        }
        List<Layer> out = new ArrayList<>();
        for (int i = 0; i < st.ids.length; i++) {
            Layer l = st.whole ? null : layer(st.ids[i]);
            if (l == null) l = new Layer(st.ids[i], st.belows[i], RasterOps.newImage(width, height));
            l.below = st.belows[i];
            if (!st.rect.isEmpty()) RasterOps.putRegion(l.image, st.rect, st.pixels[i]);
            out.add(l);
        }
        layers = out;
    }

    /** Начать заново: пустой документ newW x newH. */
    public void clearAll(int newW, int newH) {
        shapes.clear();
        layers = new ArrayList<>();
        width = Math.max(1, newW);
        height = Math.max(1, newH);
    }

    // ---- разрешение ----

    /** Пикселей на блок для нового рисунка: ppb картины в пределах 16..256, затем меньше, чтобы большая сторона была не больше 1024. */
    public static int docPpb(double widthBlocks, double heightBlocks, int picturePpb) {
        int ppb = Math.max(MIN_PPB, Math.min(MAX_PPB, picturePpb));
        double side = Math.max(widthBlocks, heightBlocks);
        if (side * ppb > MAX_SIDE) ppb = Math.max(1, (int) Math.floor(MAX_SIDE / side));
        return ppb;
    }

    /** Размер документа {ширина, высота} в пикселях для холста в блоках. */
    public static int[] docSize(double widthBlocks, double heightBlocks, int ppb) {
        return new int[] { Math.max(1, (int) Math.round(widthBlocks * ppb)), Math.max(1, (int) Math.round(heightBlocks * ppb)) };
    }

    /** Варианты пикселей на блок для нижней панели: степени двойки 16..256, при которых сторона не больше 1024. Если ни одна не влезает — один вариант docPpb. */
    public static int[] ppbChoices(double widthBlocks, double heightBlocks) {
        List<Integer> list = new ArrayList<>();
        double side = Math.max(widthBlocks, heightBlocks);
        for (int p = MIN_PPB; p <= MAX_PPB; p *= 2) if (Math.round(side * p) <= MAX_SIDE) list.add(p);
        if (list.isEmpty()) list.add(docPpb(widthBlocks, heightBlocks, MIN_PPB));
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    /** Новый размер документа: слои пересэмплируются без сглаживания, объекты масштабируются (с толщиной и кеглем). */
    public void resize(int newW, int newH) {
        resize(newW, newH, null);
    }

    /** То же, но слой берётся пересэмплированным из sources (по id слоя, любого размера; нет — из самого слоя): так смены разрешения не накапливают потери. */
    public void resize(int newW, int newH, Map<Long, BufferedImage> sources) {
        newW = Math.max(1, newW);
        newH = Math.max(1, newH);
        if (newW == width && newH == height) return;
        double sx = newW / (double) width, sy = newH / (double) height;
        for (Layer l : layers) {
            BufferedImage src = sources != null ? sources.get(l.id) : null;
            l.image = RasterOps.resample(src != null ? src : l.image, newW, newH);
        }
        Point2D.Double origin = new Point2D.Double(0, 0);
        for (Shape s : shapes) {
            if (s.type != Shape.Type.TEXT) s.width = Shape.clampWidth((float) (s.width * (sx + sy) / 2));
            s.scale(origin, sx, sy);
        }
        width = newW;
        height = newH;
    }

    /** Картинки слоёв по id (источник для resize). */
    public Map<Long, BufferedImage> layerImages() {
        Map<Long, BufferedImage> out = new HashMap<>();
        for (Layer l : layers) out.put(l.id, l.image);
        return out;
    }

    // ---- отрисовка ----

    /** Подготовить Graphics2D для объектов: сглаживание и дробные метрики, как при замере текста. */
    public static void prepare(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    /** Свести стопку в out (размер документа) в прямоугольнике r: слои и объекты по порядку; preview — идущий мазок поверх своего слоя. */
    public void composite(BufferedImage out, Rectangle r, Preview preview) {
        Rectangle in = r.intersection(full());
        if (in.isEmpty()) return;
        RasterOps.clear(out, in);
        int[] o = RasterOps.pixels(out);
        Graphics2D g = null;
        for (Object item : stack()) {
            if (item instanceof Layer) {
                Layer l = (Layer) item;
                int[] p = RasterOps.pixels(l.image);
                boolean masked = preview != null && (preview.layer < 0 || preview.layer == l.id);
                for (int y = in.y; y < in.y + in.height; y++) {
                    for (int x = in.x; x < in.x + in.width; x++) {
                        int i = y * width + x, c = p[i];
                        if (masked) {
                            int cov = preview.mask.coverage(x, y);
                            if (cov > 0) c = preview.erase ? RasterOps.erase(c, cov) : RasterOps.blend(c, preview.color, cov);
                        }
                        if (c >>> 24 != 0) o[i] = RasterOps.blend(o[i], c, 255);
                    }
                }
            } else {
                if (g == null) {
                    g = out.createGraphics();
                    g.setClip(in);
                    prepare(g);
                }
                ((Shape) item).draw(g);
            }
        }
        if (g != null) g.dispose();
    }

    /** Вся стопка картинкой. */
    public BufferedImage render() {
        BufferedImage out = RasterOps.newImage(width, height);
        composite(out, full(), null);
        return out;
    }

    /** Запечённая картинка для всех: PNG в упаковке SharedImage. */
    public byte[] bake() {
        return SharedImage.pack(width, height, png(render()));
    }

    static byte[] png(BufferedImage img) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- файл ----

    public byte[] toBytes() {
        JsonObject root = new JsonObject();
        root.addProperty("w", width);
        root.addProperty("h", height);
        JsonArray list = new JsonArray();
        for (Shape s : shapes) list.add(s.toJson());
        root.add("shapes", list);
        JsonArray layerList = new JsonArray();
        List<byte[]> images = new ArrayList<>();
        for (Layer l : layers) {
            Rectangle b = RasterOps.contentBounds(l.image, null);
            if (b == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("below", Math.min(l.below, shapes.size()));
            o.addProperty("x", b.x);
            o.addProperty("y", b.y);
            o.addProperty("w", b.width);
            o.addProperty("h", b.height);
            layerList.add(o);
            images.add(png(RasterOps.copy(l.image, b)));
        }
        root.add("layers", layerList);
        byte[] json = root.toString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(json.length + 1024);
        writeInt(out, MAGIC);
        writeInt(out, json.length);
        out.write(json, 0, json.length);
        for (byte[] img : images) {
            writeInt(out, img.length);
            out.write(img, 0, img.length);
        }
        return out.toByteArray();
    }

    /** Документ из файла (MPD2 или старый MPD1); IOException — не наш формат или файл испорчен. */
    public static Drawing fromBytes(byte[] data) throws IOException {
        int magic = data != null && data.length >= 8 ? getInt(data, 0) : 0;
        if (magic != MAGIC && magic != MAGIC_V1) throw new IOException("Not a drawing");
        int len = getInt(data, 4);
        if (len < 0 || len > data.length - 8) throw new IOException("Bad drawing header");
        JsonObject root;
        try {
            root = new JsonParser().parse(new String(data, 8, len, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Bad drawing JSON", e);
        }
        int w = root.has("w") ? root.get("w").getAsInt() : 0, h = root.has("h") ? root.get("h").getAsInt() : 0;
        if (w < 1 || h < 1 || w > READ_LIMIT || h > READ_LIMIT) throw new IOException("Bad drawing size " + w + "x" + h);
        Drawing d = new Drawing(w, h);
        if (root.has("shapes") && root.get("shapes").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("shapes")) {
                if (!e.isJsonObject()) continue;
                Shape s = Shape.fromJson(e.getAsJsonObject());
                if (s != null) d.shapes.add(s);
            }
        }
        int at = 8 + len;
        if (magic == MAGIC_V1) {
            // MPD1: один растр (может не быть) под всеми объектами
            if (at < data.length) {
                Layer l = new Layer(IDS.incrementAndGet(), 0, RasterOps.newImage(w, h));
                readPng(data, at, data.length - at, l.image, 0, 0, w, h);
                d.layers.add(l);
            }
        } else if (root.has("layers") && root.get("layers").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("layers")) {
                if (!e.isJsonObject() || d.layers.size() >= MAX_LAYERS) break;
                JsonObject o = e.getAsJsonObject();
                if (at + 4 > data.length) throw new IOException("Bad drawing layer");
                int size = getInt(data, at);
                at += 4;
                if (size < 0 || size > data.length - at) throw new IOException("Bad drawing layer size");
                int below = Math.max(0, Math.min(d.shapes.size(), o.has("below") ? o.get("below").getAsInt() : 0));
                Layer l = new Layer(IDS.incrementAndGet(), below, RasterOps.newImage(w, h));
                readPng(data, at, size, l.image, o.has("x") ? o.get("x").getAsInt() : 0, o.has("y") ? o.get("y").getAsInt() : 0,
                    o.has("w") ? o.get("w").getAsInt() : w, o.has("h") ? o.get("h").getAsInt() : h);
                at += size;
                d.layers.add(l);
            }
            d.layers.sort((a, b) -> Integer.compare(a.below, b.below));
        }
        d.normalize();
        return d;
    }

    /** PNG из data[at, at + size) в слой img прямоугольником (x, y, w, h); точные пиксели, без смешивания Java2D (у полупрозрачных оно округляет цвет). */
    private static void readPng(byte[] data, int at, int size, BufferedImage img, int x, int y, int w, int h) throws IOException {
        if (x < 0 || y < 0 || w < 0 || h < 0) throw new IOException("Bad drawing layer rect");
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(data, at, size));
        if (src == null) throw new IOException("Bad drawing raster");
        Rectangle in = new Rectangle(x, y, Math.min(w, src.getWidth()), Math.min(h, src.getHeight())).intersection(new Rectangle(0, 0, img.getWidth(), img.getHeight()));
        if (in.isEmpty()) return;
        int[] row = new int[in.width];
        int[] p = RasterOps.pixels(img);
        for (int yy = 0; yy < in.height; yy++) {
            src.getRGB(in.x - x, in.y - y + yy, in.width, 1, row, 0, in.width);
            System.arraycopy(row, 0, p, (in.y + yy) * img.getWidth() + in.x, in.width);
        }
    }

    private static void writeInt(ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private static int getInt(byte[] b, int at) {
        return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | (b[at + 3] & 0xFF);
    }
}
