# Settings

Settings are saved in `config/litemini/config.json`. Most of them can be changed in the menu. If you edit the file by hand, close Minecraft first.

| Key | Default | Meaning |
| --- | --- | --- |
| `tool` | `"minecraft:stick"` | Item used as the schematic tool |
| `easyPlace` | `false` | Easy place on |
| `holograms` | `true` | Holograms shown |
| `rotateInPlace` | `true` | Rotate around the middle. `false` rotates around the corner. |
| `pasteClearsSpace` | `false` | Pasting also clears blocks where the schematic has air |
| `saveMobs` | `false` | Save mobs along with blocks (singleplayer) |
| `browserPage` | `false` | Material list in the browser. When off, no port is opened. |
| `browserPort` | `0` | Port for the browser page. `0` picks a free one. |

Loaded schematics are remembered per world in `config/litemini/worlds/`.

## Good to know

- Pasting only works in creative singleplayer. You can undo it until you leave the world.
- On servers, easy place follows the server's rules and tells you which way to face when that matters. Saving only includes blocks your game can see, so no chest contents or server-side entities.
