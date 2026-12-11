# Mine Papers Online

**Mine Papers Online** adds a picture frame that shows your own images in the world: a single picture, a slideshow or an animated GIF. In multiplayer, images from your computer are uploaded to the server automatically, so every player sees them.

## Crafting

![Picture frame recipe](https://raw.githubusercontent.com/Grihail/mine-papers-online/main/docs/images/crafting-picture-frame.png)

Item frame + painting + book and quill + glass pane (shapeless). Server owners can change the recipe in `config/minepapers.json`: any items, including modded ones, shapeless or shaped up to 3x3.

Right-click a hanging picture to open its settings.

## Image sources

Formats: **PNG, JPG, GIF, BMP, WEBP**

| Source | Notes |
| --- | --- |
| `config/minepapers` folder | Pick a file or subfolder with the arrow buttons |
| Any folder on your computer | Paste the full path |
| Online folder | Public **Yandex Disk** or **Google Drive** folder, no login needed |
| Image link | A direct `http`/`https` link to an image |

A folder becomes a **slideshow**, in random order or alphabetically, and every player sees the same slide at the same time. Slides change on your own interval or on a **redstone** signal: right of the picture center shows the next one, left of center the previous one. Paste a link or path into the wrong field and it moves to the right source by itself. `/minepapers reload` reloads pictures for everyone, also from command blocks.

## Customization

- **Size and position:** up to 64x64 blocks, in blocks or pixels; offset, padding, zoom and image shift.
- **Fit:** fill, contain, cover, none, scale-down.
- **Frame:** none, edges or a molding of any width, made from any block.
- **Canvas:** none (graffiti), any block, or the picture itself as a 1-pixel plate.
- **Glass:** an optional pane over the picture, plain glass or any block.
- **Glow:** put a light-emitting block in the glow slot and the picture lights up the area.
- **Style:** sharp pixels, color count, dithering, pixels per block, and a vanilla map palette for a map-art look.
- **Puzzle:** pictures with the same group number on one wall become one big picture, like a triptych. Each shows its own part, and the settings stay in sync.

## Drawing

![Paint brush recipe](https://raw.githubusercontent.com/Grihail/mine-papers-online/main/docs/images/crafting-paint-brush.png)

Craft a **paint brush and palette** (stick, feather, any planks, red, green and blue dye) and right-click a picture to draw over it. Pencil, brush, eraser, fill, eyedropper, lines, arrows, rectangles, ellipses and text. Shapes and text stay editable and can be rotated. Selections work like in Photoshop. Every player sees the drawing.

## Feels like vanilla

Pictures hang on walls, floors and ceilings, including slabs, carpets and fences. While placing, an outline shows where the picture will go. Pictures sound like an item frame, break like wood and drop with all their settings. Copy a configured picture at a crafting table, or copy its settings as JSON and paste them into another picture, even in another game version.

## Sharing

Add a title and description, **lock** a picture so only you can change it, **sign** it once and forever, or mark it as **18+** (players can hide such pictures in their config).

## Versions

| Minecraft | Loader |
| --- | --- |
| 1.7.10, 1.12.2 | Forge |
| 1.20.1 | Forge, Fabric |
| 1.21.1 | NeoForge, Fabric |
| 26.1.2, 26.2, 26.3 | Forge, NeoForge, Fabric |

Fabric needs Fabric API. Languages: English, Russian, Japanese, Chinese.

## Config

`config/minepapers.json`:

| Key | Default | What it does |
| --- | --- | --- |
| `recipe` | item frame, painting, book and quill, glass pane | The frame recipe: `ingredients` for shapeless, or `pattern` and `key` for shaped up to 3x3. Applies after a restart. |
| `stackMaterials` | `true` | A stack of pictures in hand changes materials all at once. |
| `hideNsfw` | `false` | Hide pictures marked 18+. |
| `titleNeedsSneak` | `true` | Show the title only while holding Shift. |
| `disassembleSigned` | `false` | Allow taking signed pictures apart in crafting. |
| `disassembleLocked` | `false` | Allow taking locked pictures apart in crafting. |
| `maxImageMb` | `16` | The heaviest picture that can be uploaded to the server, in MB (1 to 256). A heavier GIF loses its animation. |
| `exclusiveDrawing` | `false` | Only one player at a time can draw on a picture with the paint brush. |

## Building

Needs JDK 25. Run `build.bat` (or `build.bat test` to also run game tests). Jars end up in `build/libs` of each version.

## License

[PolyForm Shield 1.0.0](LICENSE.md). Author: Grihail. Changes: [CHANGELOG.md](CHANGELOG.md).
