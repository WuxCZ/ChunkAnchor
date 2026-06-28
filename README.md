# ChunkAnchor

A craftable **chunk loader** for Paper/Spigot Minecraft servers. Place the block, power it with redstone, and it keeps an area of chunks loaded — even when no players are nearby. Perfect for farms, redstone contraptions and AFK machines.

![Minecraft](https://img.shields.io/badge/Minecraft-Paper%201.21%2B-brightgreen) ![License](https://img.shields.io/badge/license-MIT-blue)

## Features

- 🛠️ **Craftable** — shapeless recipe: `3× Redstone Block + 2× Lightning Rod + 1× Compass`
- 🔴 **Redstone-gated** — only loads chunks while it receives a redstone signal
- 💡 **Visual state** — the block (a Respawn Anchor) **glows when active**, dark when off
- 📐 **Adjustable area** — `1×1`, `3×3` or `5×5` chunks
- 🧭 **Movable anchor** — right-click to move the area (center / corners) relative to the block
- 🟦 **Particle border** — a dense blue outline shows exactly which chunks are loaded
- 🔊 **Note-block sound** on activation
- 💾 **Persists** across server restarts

## Usage

| Action | Effect |
|---|---|
| Place block | Drops a dark (inactive) Chunk Loader |
| Power with redstone | Activates: glows, plays a sound, loads the area, shows the blue border |
| Remove redstone | Deactivates and unloads |
| **Right-click** | Cycle anchor (center → corners) |
| **Shift + right-click** | Cycle size (1×1 → 3×3 → 5×5) |
| Break | Returns the item and stops loading |

## Install

1. Download `ChunkAnchor.jar` from [Releases](../../releases).
2. Drop it into your server's `plugins/` folder.
3. Restart the server.

Requires **Paper/Spigot 1.21+** (built and tested on Paper 26.x).

## Build from source

```bash
mvn package
# -> target/ChunkAnchor.jar
```

Or compile directly against the Paper API jar:

```bash
javac -cp "$(find /path/to/server/libraries -name '*.jar' | tr '\n' ':')" \
      -d out src/main/java/cz/bob/chunkanchor/ChunkAnchor.java
cp src/main/resources/plugin.yml out/
( cd out && jar cf ChunkAnchor.jar cz plugin.yml )
```

## License

[MIT](LICENSE) © Wux
