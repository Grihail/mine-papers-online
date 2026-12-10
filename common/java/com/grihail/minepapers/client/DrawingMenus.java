package com.grihail.minepapers.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntConsumer;

import com.grihail.minepapers.drawing.DrawingEditor;

/** Всплывающие меню редактора рисунка без классов игры: меню группы инструментов и список строк (шрифты, пиксели на блок). Рисуются через DrawingPaint; поле поиска списка (виджет игры) держит версия. */
public final class DrawingMenus {

    private DrawingMenus() {}

    /** Ключ названия инструмента в словарях. */
    public static String toolKey(DrawingEditor.Tool t) {
        return "minepapers.drawing.tool." + t.name().toLowerCase(Locale.ROOT);
    }

    /** Меню группы инструментов справа от её кнопки: иконка, название и клавиша; текущий инструмент отмечен. Светлое, как ванильные окна. */
    public static final class ToolFlyout {

        public static final int ROW = 18;
        public final DrawingEditor.Group group;
        public final int x, y, width;
        private final String key;
        private final List<String> names = new ArrayList<String>();

        /** (x, y) — левый верхний угол у кнопки группы; меню не вылезает за низ экрана высотой screenH. name — название инструмента на языке игры. */
        public ToolFlyout(DrawingEditor.Group group, int x, int y, int screenH, DrawingPaint p, Function<DrawingEditor.Tool, String> name) {
            this.group = group;
            this.key = group.hotkey.name();
            int w = 0;
            for (DrawingEditor.Tool t : group.tools) {
                String n = name.apply(t);
                names.add(n);
                w = Math.max(w, p.textWidth(n));
            }
            this.width = 8 + 16 + 4 + w + 12 + p.textWidth(key) + 6;
            this.x = x;
            this.y = Math.max(2, Math.min(y, screenH - 2 - group.tools.size() * ROW - 4));
        }

        public int height() {
            return group.tools.size() * ROW + 4;
        }

        public boolean contains(double mx, double my) {
            return mx >= x && my >= y && mx < x + width && my < y + height();
        }

        /** Инструмент под мышью или null. */
        public DrawingEditor.Tool toolAt(double mx, double my) {
            if (!contains(mx, my)) return null;
            int r = (int) Math.floor((my - y - 2) / ROW);
            return r >= 0 && r < group.tools.size() ? group.tools.get(r) : null;
        }

        public void paint(DrawingPaint p, double mx, double my, DrawingEditor.Tool current) {
            int h = height();
            p.fill(x, y, x + width, y + h, 0xFF555555);
            p.fill(x + 1, y + 1, x + width - 1, y + h - 1, 0xFFC6C6C6);
            DrawingEditor.Tool hover = toolAt(mx, my);
            for (int i = 0; i < group.tools.size(); i++) {
                DrawingEditor.Tool t = group.tools.get(i);
                int ry = y + 2 + i * ROW;
                if (t == hover) p.fill(x + 1, ry, x + width - 1, ry + ROW, 0xFFA8A8A8);
                if (t == current) p.fill(x + 3, ry + 7, x + 6, ry + 10, 0xFF373737);
                p.icon(x + 8, ry + 1, t.ordinal(), 0, 1f);
                p.text(names.get(i), x + 8 + 16 + 4, ry + 5, 0xFF404040, false);
                p.text(key, x + width - 6 - p.textWidth(key), ry + 5, 0xFF707070, false);
            }
        }
    }

    /** Всплывающий список строк поверх окна: прокрутка колёсиком, ползунком полосы или щелчком по ней; щелчок по пункту — pick (номер в items). С поиском (search) сверху поле версии (SEARCH_* от угла списка): список оставляет пункты, где есть набранное (без учёта регистра, filter). Фон — тёмный, как у ванильной подсказки. */
    public static final class ListPopup {

        public static final int ROW = 11, SEARCH = 15, BAR = 4;
        /** Поле поиска — от левого верхнего угла списка; ширина — width - 6. */
        public static final int SEARCH_X = 3, SEARCH_Y = 2, SEARCH_H = 11;
        public final int x, y, width, rows;
        public final boolean search;
        final List<String> items;
        final IntConsumer pick;
        /** Номера видимых по поиску пунктов. */
        private final List<Integer> shown = new ArrayList<Integer>();
        int selected, scroll;
        /** Тянут ползунок полосы: на сколько ниже его верха взялись мышью; -1 — не тянут. */
        private double barGrab = -1;

        /** (x, y) — левый верхний угол; видно не больше rows строк. */
        public ListPopup(int x, int y, int width, int rows, List<String> items, int selected, boolean search, IntConsumer pick) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.rows = Math.max(1, Math.min(rows, items.size()));
            this.items = items;
            this.selected = selected;
            this.pick = pick;
            this.search = search;
            filter("");
            int at = shown.indexOf(selected);
            scroll = clampScroll(at - this.rows / 2);
        }

        /** Текст поиска изменился. */
        public void filter(String query) {
            shown.clear();
            String q = query.trim().toLowerCase(Locale.ROOT);
            for (int i = 0; i < items.size(); i++) if (q.isEmpty() || items.get(i).toLowerCase(Locale.ROOT).contains(q)) shown.add(i);
            scroll = clampScroll(scroll);
        }

        private int top() {
            return y + 2 + (search ? SEARCH : 0);
        }

        public int height() {
            return rows * ROW + 4 + (search ? SEARCH : 0);
        }

        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + height();
        }

        private int clampScroll(int s) {
            return Math.max(0, Math.min(shown.size() - rows, s));
        }

        /** Колёсико: dir 1 — вверх. */
        public void scroll(int dir) {
            scroll = clampScroll(scroll - dir * 3);
        }

        private boolean hasBar() {
            return shown.size() > rows;
        }

        private int knobHeight() {
            return Math.max(6, rows * ROW * rows / Math.max(1, shown.size()));
        }

        private int knobY() {
            int track = rows * ROW;
            return top() + (track - knobHeight()) * scroll / Math.max(1, shown.size() - rows);
        }

        /** Пункт (номер в items) под мышью или -1. */
        public int itemAt(double mx, double my) {
            if (!contains(mx, my) || my < top() || hasBar() && mx >= x + width - BAR - 2) return -1;
            int r = (int) Math.floor((my - top()) / ROW), i = scroll + r;
            return r < rows && i < shown.size() ? shown.get(i) : -1;
        }

        /** Щелчок левой кнопкой внутри списка. true — пункт выбран (окно закроет список). */
        public boolean click(double mx, double my) {
            if (hasBar() && mx >= x + width - BAR - 2 && my >= top() && my < top() + rows * ROW) {
                int ky = knobY(), kh = knobHeight();
                // по ползунку — тянуть его; по полосе — перескочить туда и тянуть
                barGrab = my >= ky && my < ky + kh ? my - ky : kh / 2.0;
                drag(my);
                return false;
            }
            int i = itemAt(mx, my);
            if (i < 0) return false;
            selected = i;
            pick.accept(i);
            return true;
        }

        public void drag(double my) {
            if (barGrab < 0) return;
            int free = rows * ROW - knobHeight();
            double t = free <= 0 ? 0 : (my - barGrab - top()) / free;
            scroll = clampScroll((int) Math.round(t * (shown.size() - rows)));
        }

        public void release() {
            barGrab = -1;
        }

        /** Enter в поле поиска: выбрать первый найденный пункт. */
        public void pickFirst() {
            if (shown.isEmpty()) return;
            selected = shown.get(0);
            pick.accept(selected);
        }

        /** Всё, кроме поля поиска (его версия рисует поверх). */
        public void paint(DrawingPaint p, double mx, double my) {
            int h = height(), bg = 0xF0100010;
            p.fill(x, y, x + width, y + h, bg);
            p.fill(x, y, x + width, y + 1, 0xFF505050);
            p.fill(x, y + h - 1, x + width, y + h, 0xFF505050);
            p.fill(x, y, x + 1, y + h, 0xFF505050);
            p.fill(x + width - 1, y, x + width, y + h, 0xFF505050);
            int hover = itemAt(mx, my);
            boolean bar = hasBar();
            int textW = width - 6 - (bar ? BAR + 2 : 0);
            for (int r = 0; r < rows && scroll + r < shown.size(); r++) {
                int i = shown.get(scroll + r), ry = top() + r * ROW;
                if (i == hover) p.fill(x + 1, ry, x + width - 1, ry + ROW, 0x40FFFFFF);
                int color = i == hover ? 0xFFFFFFA0 : i == selected ? 0xFFFFFFFF : 0xFFA0A0A0;
                p.text(p.trim(items.get(i), textW), x + 3, ry + 2, color, true);
            }
            if (bar) {
                int bx = x + width - BAR - 2, ky = knobY();
                p.fill(bx, top(), bx + BAR, top() + rows * ROW, 0x40FFFFFF);
                p.fill(bx, ky, bx + BAR, ky + knobHeight(), barGrab >= 0 ? 0xFFFFFFFF : 0xC0FFFFFF);
            }
        }
    }
}
