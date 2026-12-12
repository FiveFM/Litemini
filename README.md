# Litemini

Litemini is a client-side Fabric mod for building from `.litematic` files. Press **M** to load a schematic, move it by coordinates, rotate it in place or lock its position. You can follow the whole hologram or build one layer at a time.

## Supported versions

There’s a separate [build](#build-from-source) for each of these 18 Minecraft releases.

| Minecraft Java Edition | Java |
| --- | --- |
| 26.4, 26.3, 26.2 | 25 |
| 26.1.2, 26.1.1, 26.1 | 25 |
| 1.21.11, 1.21.10, 1.21.9, 1.21.8, 1.21.7, 1.21.6 | 21 |
| 1.21.5, 1.21.4, 1.21.3, 1.21.2, 1.21.1, 1.21 | 21 |

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.0 or newer.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and the Litemini jar for your **exact Minecraft version** in `mods/`.
3. Put your `.litematic` files in `schematics/`. Open a world, press **M** and select a file under **Place**.

Schematics made in newer versions may contain blocks or data your game can't load.

## In game

- **Easy place** lets you right-click a hologram block to place the matching item. On servers, some blocks still depend on which way you face.
- **Create** saves the area between two corners as a schematic. In creative singleplayer you can also paste a schematic and undo the last paste.
- **Materials** tracks what you've placed, what you carry and what you still need. For a second screen, enable **Settings → Material list in browser**, then select **Materials → Open in browser**. It's off by default and only available on the same computer.

## Controls

| Key | Action |
| --- | --- |
| `M` | Open the menu |
| `N` | Toggle Easy place |
| `H` | Toggle holograms |
| `Page Up` / `Page Down` | Move up or down a layer |
| `Ctrl` + scroll | Switch between Place and Create |
| Right-click in Place | Move the schematic |
| `Alt` + scroll | Nudge the schematic |
| `R` / `Shift + R` | Rotate clockwise or counterclockwise |
| Left-click / right-click in Create | Set the first or second corner |

Hold the schematic tool to move, rotate, switch modes or set corners. The default is a stick. You can change it under [Settings](docs/config.md).

## Build from source

Use [mise](https://mise.jdx.dev) to install Java 25 and Task. Linux game tests also use Docker.

```sh
mise install
task build MC=1.21.1   # jar in build/libs/
task build             # defaults to 26.3
task build-all         # build and unit-test all 18 versions
task ci MC=26.4        # include in-game tests
```

## Credits

Litemini was inspired by [Litematica](https://modrinth.com/mod/litematica), originally created by [masa](https://github.com/maruohon). Special thanks to [Sakura Ryoko](https://github.com/sakura-ryoko) and everyone who continues to develop and maintain Litematica.

[LGPL-3.0-only](LICENSE)
