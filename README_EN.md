# FabricCarbot
![Downloads](https://img.shields.io/github/downloads/xiaoniangaoh/fabriccarbot/total)

<img width="720" height="480" alt="icon" src="https://github.com/user-attachments/assets/380c9c15-ffd6-4d62-8d5c-e530438b2a6d" />

Fabric-side Carpet bot management mod for Minecraft 26.4, inspired by MCDReforged's BotKikai:
Supports **Chinese aliases**, **registering coordinates/dimensions/yaw**, **one-click spawn by alias**, **collapsible list management**, **post-spawn scripts**, **double-confirm deletion**, plus **Carpet rules and localization**.

Current version: **2.0.0** (download: [GitHub Release 26.4-2.0.0](https://github.com/xiaoniangaoh/fabriccarbot/releases/tag/26.4-2.0.0))

> 2.0.0 changes: added GUI client menu (`/carbot gui` / `/cb`) with per-alias group expansion, single/all spawn & kill, post-spawn script execution, double-confirm deletion, and bottom-row prev/next/search/refresh/close navigation; added `/carbot search` (anvil search, with a fix for the extra gray "Live updates" tooltip line), `/carbot spawn-bot`, and `/carbot kill-bot`; fixed the extra gray "Live updates" text in head tooltips and missing arrow-head textures in environments with only Carpet and FabricCarbot installed.

## Dependencies

| Component | Version |
|-----------|---------|
| Minecraft | 26.4 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.169.2+26.4 |
| Carpet | 26.4+v261209 |
| Java | 25+ |

## Installation

1. Install [Fabric Loader 0.20.1](https://fabricmc.net/use/) for Minecraft 26.4.
2. Download `fabric-carpet-26.4+v261209.jar` from [Modrinth](https://modrinth.com/mod/carpet).
3. Download `fabric-api-0.169.2+26.4.jar`.
4. Download [fabriccarbot-2.0.0.jar](https://github.com/xiaoniangaoh/fabriccarbot/releases/download/26.4-2.0.0/fabriccarbot-2.0.0.jar) and place it in your `mods` folder.

## Features

- **Bot management**: spawn/kill bots by alias, one-click operations.
- **Coordinate registration**: register and recall bot positions.
- **Scripts**: post-spawn command scripts per bot.
- **GUI client**: `/carbot gui` / `/cb` menu with per-alias group expansion.
- **Carpet rules**: configurable permission levels per sub-command.
- **Localization**: Chinese/English language support.

## Commands

| Command | Description |
|---------|-------------|
| `/carbot add <alias>` | Register a new bot alias |
| `/carbot spawn <alias>` | Spawn bot by alias |
| `/carbot kill <alias>` | Kill bot by alias |
| `/carbot list` | List all registered bots |
| `/carbot gui` | Open GUI client menu |
| `/carbot perm <cmd> <level>` | Set permission level for a sub-command |

## License

MIT License. See [LICENSE](LICENSE) for details.
