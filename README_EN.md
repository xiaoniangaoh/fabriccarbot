# FabricCarbot
<img width="720" height="480" alt="icon" src="https://github.com/user-attachments/assets/380c9c15-ffd6-4d62-8d5c-e530438b2a6d" />

Fabric-side Carpet bot management mod for Minecraft 26.3, inspired by MCDReforged's BotKikai:
Supports **Chinese aliases**, **registering coordinates/dimensions/yaw**, **one-click spawn by alias**, **collapsible list management**, **post-spawn scripts**, **double-confirm deletion**, plus **Carpet rules and localization**.

Current version: **1.2.1** (download: [GitHub Release 26.3-1.2.1](https://github.com/xiaoniangaoh/fabriccarbot/releases/tag/26.3-1.2.1))

> 1.2.0 changes: fixed the Carpet rule translation keys (`carbot.rule.*`), so rule names/descriptions now follow `/carpet language`; `/carbot help` is resolved server-side and follows the same language; new 128×128 icon; corrected help text (rules live under `/carbot`, not `/carpet`). 1.2.1: the `[▶ run script]` button after `/carbot spawn` is now a real clickable button that runs scripts for the whole group.

## Dependencies

| Component | Version |
|-----------|---------|
| Minecraft | 26.3 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.167.0+26.3 |
| Carpet | 26.3+v261008 (or any same-version build) |
| Java | 25+ (tested on 26) |

## Installation

1. Install [Fabric Loader 0.20.1](https://fabricmc.net/use/) with Minecraft 26.3.
2. Add `fabric-carpet-26.3+v261008.jar` ([Modrinth](https://modrinth.com/mod/carpet)).
3. Add `fabric-api-0.167.0+26.3.jar`.
4. Add this mod's jar ([download fabriccarbot-1.2.1.jar](https://github.com/xiaoniangaoh/fabriccarbot/releases/download/26.3-1.2.1/fabriccarbot-1.2.1.jar)).
5. Start your server or singleplayer.

## Command Overview

| Command | Description |
|---------|-------------|
| `/carbot add <botName> <alias>` | Register a bot at current position, dimension, and yaw (alias can be Chinese) |
| `/carbot spawn <alias>` | Spawn the whole group of Carpet bots at registered position by alias |
| `/carbot kill <alias>` | Recall (kill) that group of bots |
| `/carbot list` | List all registrations grouped by alias with buttons (collapsed) |
| `/carbot list expand <alias>` | Expand bot details for an alias (includes run-script button) |
| `/carbot remove <alias>` | Delete all registrations under an alias (requires double-confirm) |
| `/carbot remove-bot <name>` | Delete a specific bot by name (requires double-confirm) |
| `/carbot confirm` | **Confirm deletion** (used with above delete commands) |
| `/carbot cancel` | **Cancel** pending deletion operation |
| `/carbot script add <alias> <command>[;<command>...]` | Add post-spawn script; `{name}` will be replaced with bot name |
| `/carbot script list <alias>` | View scripts (with run/delete buttons) |
| `/carbot script remove <alias> <index>` | Remove a specific script (0-based index) |
| `/carbot script clear <alias>` | Clear all scripts under an alias |
| `/carbot script run <botName>` | Immediately run a single bot's script |
| `/carbot script run-all <alias>` | Run scripts for all online bots in the group (single feedback) |
| `/carbot perm <command> <level>` | Dynamically set permission level for a subcommand |
| `/carbot rule <rule> <value>` | Change a FabricCarbot Carpet rule (see below) |
| `/carbot defaults` | List rules changed from their defaults |
| `/carbot help` | Show help (follows `/carpet language`) |

## Carpet Rules

FabricCarbot registers 3 rules through the Carpet extension API. **They belong to the `/carbot` command** (Carpet extensions never appear under `/carpet`, by design):

| Rule | Default | Description |
|------|---------|-------------|
| `carbotEnabled` | `true` | Enable or disable FabricCarbot |
| `carbotDebug` | `false` | Debug logging |
| `carbotDefaultPermission` | `2` | Default permission level for subcommands (0–4) |

```
/carbot rule carbotEnabled false      # disable mod features
/carbot rule carbotDebug true         # enable debug logging
/carbot rule carbotDefaultPermission 3
/carbot defaults                      # show changed rules
```

> Rule names support Tab completion. `/carbot list` still lists bot groups; use `/carbot defaults` to see changed rules.

## Language Switching

```
/carpet language en_us     # English
/carpet language zh_cn     # Chinese
```

After switching, rule names/descriptions and `/carbot help` follow the new language (language files live in `assets/fabriccarbot/lang/`).

## Features

### 1. Collapsible List with Interactive Buttons

`/carbot list` displays groups by alias, each with clickable buttons:

```
1. XiaoMing (3 bots, 2 online)   [Spawn][Kill]   [Expand]      [Remove]
```

- `[Spawn]`: Spawn the group
- `[Kill]`: Kill the group
- `[Expand]`: View bot details and scripts
- `[Remove]`: Delete the group (requires double-confirm)

### 2. Post-Spawn Scripts (Manual Execution)

Register a set of commands for bots, execute manually via button or command after spawn (avoids timing issues with auto-execution):

```
/carbot script add XiaoMing /player {name} use once;/player {name} use interval 1
/carbot spawn XiaoMing
/carbot list expand XiaoMing      # click [▶ Run Script]
```

- `{name}` is auto-replaced with the actual bot name.
- For multiple bots under same alias, **the whole group shows only one** `[▶ Run Script]` button; clicking runs scripts sequentially for all online bots, skips offline ones, and gives only one feedback message.

### 3. Double-Confirm Deletion

```
/carbot remove XiaoMing       # First time: prompts for confirmation, does not delete
/carbot confirm               # Confirm deletion
/carbot cancel                # Cancel
```

- Pending confirmations **auto-expire after 120 seconds**.
- The prompt also includes clickable `[Confirm Delete]` and `[Cancel]` buttons.

### 4. Dynamic Permissions

```
/carbot perm spawn ADMINS
```

Available levels: `ALL` / `MODERATORS` / `GAMEMASTERS` / `ADMINS` / `OWNERS`. Default: most subcommands are `GAMEMASTERS` (OP level 2), `perm` is `ADMINS`.

## Example

```
/carbot add Steve XiaoMing
/carbot script add XiaoMing /player {name} use once
/carbot spawn XiaoMing
/carbot list
/carbot list expand XiaoMing
/carbot script run-all XiaoMing
/carbot rule carbotEnabled false
/carbot defaults
/carbot kill XiaoMing
/carbot remove XiaoMing
/carbot confirm
```

## Data Persistence

Registrations are stored in `config/fabriccarbot/bots.json`, auto-loaded on server restart.

## Building

```bash
gradle build
```

Output: `build/libs/fabriccarbot-1.2.1.jar`.

## Implementation Notes

- Registered as a Carpet extension (`CarpetExtension`); commands mounted via `CarpetServer.manageExtension`.
- Rules are managed by `carpet.api.settings.SettingsManager` with identifier `carbot`, so rule commands are `/carbot rule ...` rather than `/carpet ...`.
- Bot entities created using Carpet's native `/player <name> spawn at x y z yaw pitch in <dim>`. This mod only handles alias mapping, coordinate memory, and script management.
- Aliases are case-insensitive (English part); Chinese aliases match as-is.
- Language keys use the form `carbot.rule.<ruleName>.name/.desc`, merged through `canHasTranslations`.
