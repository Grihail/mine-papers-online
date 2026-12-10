/**
 * Рисунок поверх картины (кисть с палитрой): модель, файл, растровые операции, история и редактор без GUI.
 *
 * <h2>Модель</h2>
 * <ul>
 * <li>{@link com.grihail.minepapers.drawing.Drawing} — документ: стопка в порядке создания из объектов {@code shapes} и растровых слоёв
 * {@code layers()} (TYPE_INT_ARGB, {@code below} — сколько объектов под слоем); {@code stack()}, {@code paintLayer()} (куда рисует кисть),
 * {@code normalize()} (слить соседние слои, убрать пустые), {@code raster()} — все слои сведённые (без объектов).
 * {@code toBytes()/fromBytes()} — файл .mpd (MPD2, старый MPD1 читается), {@code bake()} — запечённый PNG в упаковке SharedImage, {@code render()},
 * {@code composite(out, r, preview)}, {@code resize(w, h)}, {@code isEmpty()} (пусто — рисунок снять).
 * Разрешение: {@code docPpb(wBlocks, hBlocks, picturePpb)}, {@code docSize(wBlocks, hBlocks, ppb)}, {@code ppbChoices(wBlocks, hBlocks)}
 * (варианты для нижней панели).</li>
 * <li>{@link com.grihail.minepapers.drawing.Shape} — объект (LINE, ARROW, RECT, ELLIPSE, TEXT): поля, {@code bounds()}, {@code hit()},
 * {@code draw(g)} (g подготовить через {@code Drawing.prepare(g)}). У текста куски стиля {@code spans()} ({@code styleOf(i)}, {@code applyStyle},
 * {@code insertText/deleteText}); раскладка — TextLayout по строкам. Шрифты: {@code Shape.fontFamilies()}, {@code fontExists()}.</li>
 * <li>{@link com.grihail.minepapers.drawing.RasterOps}, {@link com.grihail.minepapers.drawing.History} — внутренние кирпичи редактора.</li>
 * </ul>
 *
 * <h2>DrawingEditor: как GUI с ним работает</h2>
 * Создать {@code new DrawingEditor(drawing)} (новый — {@code new Drawing(docSize...)}, старый — {@code Drawing.fromBytes}).
 * Все координаты — пиксели документа (double): GUI сам переводит экран в документ с учётом зума и сдвига.
 * Модификаторы — маска {@code SHIFT | CTRL | ALT | DOUBLE} (DOUBLE — второе нажатие двойного щелчка).
 * <ul>
 * <li><b>Мышь (левая кнопка):</b> {@code press(x, y, mods)}, {@code drag(x, y, mods)}, {@code release(x, y, mods)};
 * наведение без кнопки — {@code move(x, y, mods)} (для курсора). Панорама (инструмент HAND, пробел, средняя кнопка) и зум — дело GUI,
 * редактору их не передавать. {@code setPickTolerance(px / zoom)} — допуск попадания по объектам и ручкам; звать при смене зума.</li>
 * <li><b>Клавиатура:</b> {@code key(Key, mods)} — true, если обработана. Если false и это печатный символ — {@code charTyped(c)}.
 * Если false на ESCAPE — сохранить и закрыть окно. Буквы передавать по физической клавише (Key.A..Z), а не по символу:
 * горячие клавиши групп инструментов ({@code Group.hotkey}; Shift — следующий инструмент группы) работают в любой раскладке. Ctrl+Z/Y/Shift+Z, C/X/V/A/D, [ и ] — внутри.
 * При вводе текста системный буфер — у GUI: Ctrl+V — {@code pasteText(s)} (своя копия вставляется с форматированием), Ctrl+C/X —
 * {@code copyText()/cutText()} (строка для буфера или null). Выделение букв — {@code textSelection()}, подсветка — {@code textSelectionRects()}
 * (в системе текста).</li>
 * <li><b>Инструменты:</b> {@code tool()}, {@code setTool(Tool)}; кнопки колонки — {@code Group.values()} с текущим инструментом {@code groupTool(Group)}, иконка — {@code Tool.ordinal()}, подсказка — {@code Tool.hotkey()}.</li>
 * <li><b>Верхняя панель:</b> какие поля показать — {@code props()} (COLOR, FILL, SIZE, TOLERANCE, FONT). Значения: {@code color()},
 * {@code fill()} (0 — без заливки), {@code size()}, {@code tolerance()}, {@code font()}, {@code fontSize()}, {@code bold()}, {@code italic()};
 * изменения — {@code setColor/setFill/setSize/setTolerance/setFont/setFontSize/setBold/setItalic}: применяются к выделенным объектам
 * (тексту — целиком) или при вводе текста к выделенным буквам, а без выделения — к набираемым у курсора (подряд идущие изменения одного
 * поля — один шаг отмены, ползунок можно звать каждый кадр).
 * {@code missingFont()} — не null: показать "font X not found". Список шрифтов — {@code Shape.fontFamilies()}.</li>
 * <li><b>Нижняя панель:</b> {@code setResolution(w, h)} (размер из {@code Drawing.docSize(..., ppb)}), {@code undo()}, {@code redo()},
 * {@code canUndo()}, {@code canRedo()}.</li>
 * <li><b>Превью:</b> {@code canvas()} — вся стопка (слои и объекты по порядку плюс идущий мазок) одной картинкой для текстуры;
 * {@code takeDirty()} — что обновить glTexSubImage2D (null — ничего). Если размер {@code canvas()} не равен размеру текстуры —
 * пересоздать текстуру целиком. {@code revision()} растёт при любом вводе и изменении.</li>
 * <li><b>Поворот:</b> у Shape {@code rotation} (градусы вокруг центра {@code bounds()}, которые остаются рамкой до поворота);
 * {@code corners()}, {@code toWorld()/toLocal()}. В редакторе — тянуть чуть снаружи угла рамки (курсор ROTATE, Shift — шаг 15),
 * поле угла — {@code Prop.ANGLE}, {@code angle()/setAngle()}.</li>
 * <li><b>Оверлеи:</b> {@code selectionFrame()} — рамка выделения с углом (рисовать её углы {@code corners()}), {@code selectionBounds()} — она же по осям;
 * {@code handles()} — ручки (id, x, y, cursor);
 * {@code marquee()} — рамка выделения объектов во время протяжки; {@code rasterSelection()} — выделение растра ({@link com.grihail.minepapers.drawing.Selection}: маска и контуры {@code outlines()} для "муравьёв"; Shift добавляет, Alt вычитает, Shift+Alt пересекает; выделение — шаг отмены), {@code pendingSelection()} — рамка или овал во время протяжки, {@code lassoPath()} — путь лассо во время протяжки или углы многоугольного лассо с точкой под мышью; группы инструментов — {@link com.grihail.minepapers.drawing.DrawingEditor.Group}, текущий инструмент группы — {@code groupTool()};
 * {@code floating()} в {@code floatingX(), floatingY()} — плавающие пиксели поверх растра; {@code caret()} — {x, y, высота} в системе текста (перевести {@code editingText().toWorld})
 * курсора текста; {@code editingText()} — редактируемый текст; {@code cursor()} — вид курсора мыши.</li>
 * <li><b>Пипетка над прозрачным:</b> {@code setBackgroundSampler((x, y) -> argb картины)} — необязательно.</li>
 * <li><b>Сохранение:</b> {@code finish()} (заканчивает ввод текста, опускает плавающие пиксели) возвращает документ; если
 * {@code isEmpty()} — отправить пустое (снять рисунок), иначе {@code toBytes()} и {@code bake()} в фоновом потоке.
 * {@code isChanged()} — есть ли что сохранять (отмена до исходного — снова false).</li>
 * </ul>
 */
package com.grihail.minepapers.drawing;
