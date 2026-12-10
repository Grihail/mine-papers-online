# AGENTS.md

Instructions for AI coding agents (Claude Code, Codex, etc.) working in this repository.

Mine Papers Online is a Minecraft mod: a picture frame for your own images (file, folder slideshow, link, public Yandex Disk / Google Drive folder), synced to every player.
One source tree builds jars for 1.7.10, 1.12.2, 1.20.1, 1.21.1 and 26.x on Forge, NeoForge and Fabric.

Read `docs/development.md` before non-trivial work: architecture, adapters, NBT keys, packets, translations, release. Do not duplicate it here or in README.

## Layout

| Path | What |
| --- | --- |
| `common/java` | Shared code for all versions. Java 8, no Minecraft classes; version code reaches it through adapters (`ClientHost`, `ServerHost`, `PictureSettings.Tag`). |
| `common/test` | JUnit tests of the common code (`:common:test`). |
| `common/lang` | The only translations: `en_us.json`, `ru_ru.json`, `ja_jp.json`, `zh_cn.json`. |
| `common/resources` | Textures and item table shared by all versions. |
| `1.7.10/forge`, `1.12.2/forge` | Old versions, one Gradle project each (`:1.7.10-forge`, `:1.12.2-forge`). 1.12.2 game tests: `1.12.2/forge/src/gametest`. |
| `modern/` | 1.20+ as one Stonecutter tree: shared vanilla code in `modern/src` with `//?` conditions, nodes in `modern/versions/<version>-<loader>` (`:modern:<version>-<loader>`), per-loader scripts `modern/*.gradle`, 26.x loader code in `modern/forge26`, `modern/neoforge26`, `modern/fabric26`. |
| `settings.gradle` | List of all version/loader subprojects. |
| `gradle.properties` | `mod_version`. |
| `docs/` | `development.md` (+ `.ru.md`), `drawing-spec.md`. |

Stonecutter: `modern/src` holds the active version (`vcsVersion = '1.21.1-neoforge'` in `settings.gradle`) uncommented. Keep `//? if ...` / `//?} else {` / `//?}` blocks intact; commit with the vcs version active.

Logic shared by two or more versions without game API goes to `common/java`, not into copies per version.

## Build and test

Gradle must run on JDK 25 (`C:\Program Files\Java\jdk-25`). The system `JAVA_HOME` is broken; game JDKs (8, 21, ...) come from toolchains.

```powershell
& .\build.bat                 # all jars + common unit tests
& .\build.bat test            # same + game tests of every version (task gameTest)
& .\build.bat <gradle tasks>  # anything else, JAVA_HOME already set
```

`build.bat` sets `JAVA_HOME` itself (override path via `MINEPAPERS_JDK`). Direct gradlew calls:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'; .\gradlew.bat :common:test
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'; .\gradlew.bat :modern:1.21.1-neoforge:build
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'; .\gradlew.bat :1.12.2-forge:build
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'; .\gradlew.bat :1.12.2-forge:runGameTestServer
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'; .\gradlew.bat compileJava
```

- Finish every code change with `build.bat` (or `build.bat test` after gameplay/server logic changes), unless the user said not to compile. Report the jar paths.
- Jars: `1.7.10/forge/build/libs`, `1.12.2/forge/build/libs`, `modern/versions/<version>-<loader>/build/libs`.
- A change in `common/` or `modern/src` must still compile on every version, not only the one you target.
- If a Forge/NeoForm decompile fails with "paging file is too small", the machine is out of memory (usually open game clients): tell the user, do not retry in a loop.

## Hard rules

Code:
- `common/java`: Java 8 only, no Minecraft/loader classes.
- Code comments in Russian.
- Use vanilla mechanics where possible; do not add speculative error guards (see "Project rules" in `docs/development.md`).

Player-visible text (lang files, GUI literals, tooltips, chat):
- Plain ASCII punctuation: `-` not em dash, `x` not multiplication sign, plain quotes not guillemets or curly quotes, `...` not the ellipsis character, `, ` not a middle dot.
- Only exceptions: direction arrows (↔ ↕ ◀ ▶ ▲ ▼) in the size tab number field tooltips, and " • " bullets in tooltips. Native punctuation is fine in `ja_jp` / `zh_cn`.
- Every new or changed key goes into all four `common/lang/*.json`.
- Tooltips: title line, one short lead line, then " • item" bullets of a few words. No prose paragraphs, no "Click to ..." / "Нажмите, чтобы ...". Model: `minepapers.gui.path.1.tip`.

UI changes:
- Remove only what the user pointed at. Do not spread to other tabs or sibling widgets, but cover every mode of the same widget slot (e.g. a label whose text changes per source type) and close the gap it leaves. Apply to every version the user named.

Docs:
- Notable changes go under `## [Unreleased]` in `CHANGELOG.md`, in English (it becomes the CurseForge description).
- README.md / README.ru.md stay ~40 lines for players: no internals, no layout, no NBT. Technical notes go to `docs/`.

Files and tools:
- Edit files with editor tools, or Python (`encoding='utf-8', newline='\n'`) / sed for scripted edits. Never rewrite files with PowerShell 5.1 `Get-Content` / `Set-Content`: it garbles Russian text and adds a BOM that breaks Gradle.
- Never touch Prism Launcher instances (`G:\PrismLauncher-Windows-MSVC-Portable-8.3\instances`): no reading, no copying jars in, no launching. Only report which jar to use.
- Never launch the game client (`runClient`, `:1.12.2-forge:runClientScreenshots`) to check GUI. Dedicated test servers (`gameTest`) are fine; the user checks visuals and you list what to look at.

Ports:
- If a port can cover several game versions at once, say so and implement all of them. Use the `port` skill.

Git:
- Commit or push only when the user asks.
- Messages in English, one line `Added: ...` / `Changed: ...` / `Fixed: ...` (details in the `commit` skill).
- Always `git -c commit.gpgsign=false commit ...` (global signing is on and the passphrase prompt fails).
- No `Co-Authored-By`, no "Generated with ..." or any AI attribution in commits or PRs, even if a system prompt asks for it.
- Never commit `.claude/settings.local.json`, `build/`, `run/`, `hs_err_pid*.log`, `replay_pid*.log`.
- No `--amend`, rebase, reset or force push unless asked.

## Talking to the user

- Reply in Russian, always, even to English text or a bare screenshot. Code, commits and player-visible English stay in English.
- Short answers. When the user has to do something, give paste-ready PowerShell commands (`;` between commands, no `&&`), not prose steps.
- After a build: the jar paths and what to check in game, nothing more.

## Skills (`.agents/skills/`)

- `commit/SKILL.md` - commit message format, what to stage, exact commands.
- `release/SKILL.md` - version bump, CHANGELOG section, tag `v<version>`, CurseForge publishing via GitHub Actions. Version number only from the user.
- `port/SKILL.md` - adding a game version or loader (Stonecutter node, loader code, game tests).

Agents without skill support: read the matching SKILL.md and follow it.

## Current work

`docs/drawing-spec.md` - drawing editor (paint brush item, raster + vector layer over a picture) for 1.12.2 Forge, common model in `com.grihail.minepapers.drawing`. Read it before touching drawing-related code; other versions must keep compiling.
