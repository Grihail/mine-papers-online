package com.grihail.minepapers.drawing;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

/** Отмена и повтор. Шаг — глубокие копии объектов до и после и/или снимки растровых слоёв до и после (порядок слоёв и пиксели изменённого прямоугольника, при смене разрешения — весь документ), плюс выделенные объекты и выделение растра до и после. Шаг, где менялось только выделение, документ не меняет (state() тот же). Хранится не больше 100 шагов и 64 МБ. */
public final class History {

    public static final int MAX_STEPS = 100;
    public static final long MAX_BYTES = 64L << 20;
    /** Примерный вес одного объекта в памяти. */
    private static final int SHAPE_BYTES = 160;

    /** Шаг истории. Поля null — эта часть не менялась. */
    public static final class Entry {
        List<Shape> shapesBefore, shapesAfter;
        Drawing.LayerState layersBefore, layersAfter;
        int[] selBefore, selAfter;
        Selection rasterBefore, rasterAfter;
        boolean rasterSet;
        String mergeKey;
        long serial;
        /** Менялись объекты или пиксели (не только выделение). */
        boolean content;

        /** Объекты до и после (копии делает вызывающий). */
        public Entry shapes(List<Shape> before, List<Shape> after) {
            shapesBefore = before;
            shapesAfter = after;
            return this;
        }

        /** Растровые слои до и после (Drawing.captureLayers / widen). */
        public Entry layers(Drawing.LayerState before, Drawing.LayerState after) {
            layersBefore = before;
            layersAfter = after;
            return this;
        }

        /** Номера выделенных объектов до и после. */
        public Entry selection(int[] before, int[] after) {
            selBefore = before;
            selAfter = after;
            return this;
        }

        /** Выделение растра до и после (null — не было). */
        public Entry raster(Selection before, Selection after) {
            rasterBefore = before;
            rasterAfter = after;
            rasterSet = true;
            return this;
        }

        /** Шаги с одинаковым ключом подряд (ползунок цвета, стрелки) сливаются в один. */
        public Entry merge(String key) {
            mergeKey = key;
            return this;
        }

        /** Ничего не изменилось. */
        public boolean isEmpty() {
            return !changesContent() && (!rasterSet || rasterBefore == rasterAfter);
        }

        private boolean changesContent() {
            boolean shapesSame = shapesBefore == null || sameShapes(shapesBefore, shapesAfter);
            boolean layersSame = layersBefore == null || layersBefore.sameAs(layersAfter);
            return !shapesSame || !layersSame;
        }

        /** Затронутый прямоугольник документа (для пересборки превью) или null; при смене размера — весь документ. */
        public Rectangle rasterRect(boolean undo) {
            if (layersBefore == null) return null;
            Drawing.LayerState st = undo ? layersBefore : layersAfter;
            if (st.whole) return new Rectangle(0, 0, st.width, st.height);
            Rectangle r = RasterOps.union(layersBefore.rect, layersAfter.rect);
            return r;
        }

        /** Размер документа изменился. */
        public boolean resized() {
            return layersBefore != null && layersBefore.whole
                && (layersBefore.width != layersAfter.width || layersBefore.height != layersAfter.height);
        }

        public int[] selection(boolean undo) {
            return undo ? selBefore : selAfter;
        }

        /** Шаг помнит выделение растра. */
        public boolean hasRaster() {
            return rasterSet;
        }

        public Selection raster(boolean undo) {
            return undo ? rasterBefore : rasterAfter;
        }

        long bytes() {
            long b = 64;
            if (layersBefore != null) b += layersBefore.bytes() + layersAfter.bytes();
            if (shapesBefore != null) b += (long) SHAPE_BYTES * (shapesBefore.size() + shapesAfter.size());
            if (rasterBefore != null) b += rasterBefore.bytes();
            if (rasterAfter != null && rasterAfter != rasterBefore) b += rasterAfter.bytes();
            return b;
        }

        void apply(Drawing d, boolean undo) {
            List<Shape> list = undo ? shapesBefore : shapesAfter;
            if (list != null) {
                d.shapes.clear();
                for (Shape s : list) d.shapes.add(s.copy());
            }
            Drawing.LayerState st = undo ? layersBefore : layersAfter;
            if (st != null) d.restoreLayers(st);
        }
    }

    static boolean sameShapes(List<Shape> a, List<Shape> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).sameAs(b.get(i))) return false;
        return true;
    }

    private final List<Entry> entries = new ArrayList<>();
    /** entries[0..cursor) сделаны, остальные можно повторить. */
    private int cursor;
    private long serials, baseSerial;
    private long bytes;
    /** Последний шаг можно слить со следующим с тем же ключом. */
    private boolean mergeOpen;

    public boolean canUndo() {
        return cursor > 0;
    }

    public boolean canRedo() {
        return cursor < entries.size();
    }

    public int size() {
        return entries.size();
    }

    /** Состояние документа: меняется с каждым шагом, отменой и повтором (кроме шагов только выделения); совпадает — документ тот же. */
    public long state() {
        for (int i = cursor - 1; i >= 0; i--) if (entries.get(i).content) return entries.get(i).serial;
        return baseSerial;
    }

    /** Следующий шаг не сливается с последним (сменилось выделение и т. п.). */
    public void seal() {
        mergeOpen = false;
    }

    /** Записать сделанный шаг. Пустой шаг не пишется; false — ничего не записано. */
    public boolean push(Entry e) {
        if (e.isEmpty()) return false;
        e.content = e.changesContent();
        if (e.mergeKey != null && mergeOpen && cursor == entries.size() && cursor > 0) {
            Entry last = entries.get(cursor - 1);
            if (e.mergeKey.equals(last.mergeKey) && compatible(last, e)) {
                bytes -= last.bytes();
                if (e.shapesAfter != null) last.shapesAfter = e.shapesAfter;
                if (e.layersAfter != null) last.layersAfter = e.layersAfter;
                if (e.rasterSet) last.rasterAfter = e.rasterAfter;
                last.selAfter = e.selAfter;
                last.content |= e.content;
                bytes += last.bytes();
                return true;
            }
        }
        while (entries.size() > cursor) bytes -= entries.remove(entries.size() - 1).bytes();
        e.serial = ++serials;
        entries.add(e);
        cursor++;
        bytes += e.bytes();
        mergeOpen = e.mergeKey != null;
        while (entries.size() > 1 && (entries.size() > MAX_STEPS || bytes > MAX_BYTES)) {
            Entry old = entries.remove(0);
            bytes -= old.bytes();
            if (old.content) baseSerial = old.serial;
            cursor--;
        }
        return true;
    }

    private static boolean compatible(Entry a, Entry b) {
        if ((a.shapesBefore == null) != (b.shapesBefore == null)) return false;
        if ((a.layersBefore == null) != (b.layersBefore == null)) return false;
        // выделение не менялось между шагами и внутри шага
        if (!java.util.Arrays.equals(a.selAfter, b.selBefore) || !java.util.Arrays.equals(b.selBefore, b.selAfter)) return false;
        if (a.rasterSet != b.rasterSet || b.rasterSet && (a.rasterAfter != b.rasterBefore || b.rasterBefore != b.rasterAfter)) return false;
        return a.layersBefore == null || !a.layersBefore.whole && !b.layersBefore.whole && a.layersBefore.rect.equals(b.layersBefore.rect)
            && a.layersAfter.rect.equals(b.layersAfter.rect) && java.util.Arrays.equals(a.layersAfter.ids, b.layersBefore.ids);
    }

    /** Отменить последний шаг; возвращает его (null — нечего). */
    public Entry undo(Drawing d) {
        if (!canUndo()) return null;
        Entry e = entries.get(--cursor);
        e.apply(d, true);
        mergeOpen = false;
        return e;
    }

    /** Повторить отменённый шаг; возвращает его (null — нечего). */
    public Entry redo(Drawing d) {
        if (!canRedo()) return null;
        Entry e = entries.get(cursor++);
        e.apply(d, false);
        mergeOpen = false;
        return e;
    }

    public void clear() {
        entries.clear();
        cursor = 0;
        bytes = 0;
        baseSerial = ++serials;
        mergeOpen = false;
    }
}
