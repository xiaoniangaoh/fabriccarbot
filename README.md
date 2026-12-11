
# FabricCarbot
![Downloads](https://img.shields.io/github/downloads/xiaoniangaoh/fabriccarbot/total)

<img width="720" height="480" alt="icon" src="https://github.com/user-attachments/assets/380c9c15-ffd6-4d62-8d5c-e530438b2a6d" />

Fabric 端 Carpet 假人管理模组，面向 Minecraft 26.3，功能参照 MCDReforged 的 BotKikai：
支持**中文别名**、**登记坐标/维度/朝向**、**按别名一键召唤**、**折叠列表管理**、**生成后脚本**、**删除二次确认**与**Carpet 规则/多语言**。

当前版本：**1.2.1**（下载：[GitHub Release 26.3-1.2.1](https://github.com/xiaoniangaoh/fabriccarbot/releases/tag/26.3-1.2.1)）

> 1.2.0 更新：修复 Carpet 规则翻译键（`carbot.rule.*`），规则名/描述现在会随 `/carpet language` 切换中英文；`/carbot help` 改为服务端解析，同样跟随语言；新增 128×128 图标；帮助文案修正（规则在 `/carbot` 下，不在 `/carpet`）。1.2.1 更新：`/carbot spawn` 召唤成功后的 `[▶运行脚本]` 由纯文本改为真正的可点击按钮，点击即整组运行脚本。

## 依赖

| 组件 | 版本 |
|------|------|
| Minecraft | 26.3 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.167.0+26.3 |
| Carpet | 26.3+v261008（或同版本任意构建） |
| Java | 25+（测试机器 26） |

## 安装

1. 安装 [Fabric Loader 0.20.1](https://fabricmc.net/use/) 与 Minecraft 26.3。
2. 放入 `fabric-carpet-26.3+v261008.jar`（[Modrinth](https://modrinth.com/mod/carpet)）。
3. 放入 `fabric-api-0.167.0+26.3.jar`。
4. 放入本模组 jar（[下载 fabriccarbot-1.2.1.jar](https://github.com/xiaoniangaoh/fabriccarbot/releases/download/26.3-1.2.1/fabriccarbot-1.2.1.jar)）。
5. 启动服务端/单人游戏即可。

## 命令一览

| 命令 | 作用 |
|------|------|
| `/carbot add <botName> <别名>` | 在当前位置、维度、朝向登记假人（别名可中文） |
| `/carbot spawn <别名>` | 按别名在登记位置召唤整组 Carpet 假人 |
| `/carbot kill <别名>` | 召回（杀死）该组假人 |
| `/carbot list` | 折叠列出所有登记，按别名分组并带按钮 |
| `/carbot list expand <别名>` | 展开该别名下的假人详情（含运行脚本按钮） |
| `/carbot remove <别名>` | 删除该别名下的登记（需二次确认） |
| `/carbot remove-bot <name>` | 按假人名删除登记（需二次确认） |
| `/carbot confirm` | **确认删除**（配合上面的删除命令） |
| `/carbot cancel` | **取消**待确认的删除操作 |
| `/carbot script add <别名> <命令>[;<命令>...]` | 添加生成后脚本，`{name}` 会替换为假人名 |
| `/carbot script list <别名>` | 查看脚本（带运行/删除按钮） |
| `/carbot script remove <别名> <索引>` | 删除指定脚本（索引从 0 开始） |
| `/carbot script clear <别名>` | 清空该别名下所有脚本 |
| `/carbot script run <假人名>` | 立即运行单个假人的脚本 |
| `/carbot script run-all <别名>` | 依次运行整组所有在线假人的脚本（只反馈一次） |
| `/carbot perm <命令> <等级>` | 动态设置子命令权限等级 |
| `/carbot rule <规则名> <值>` | 修改 FabricCarbot 的 Carpet 规则（见下节） |
| `/carbot defaults` | 查看已修改过的规则 |
| `/carbot help` | 显示帮助（跟随 `/carpet language` 切换中英文） |

## Carpet 规则

FabricCarbot 通过 Carpet 扩展机制注册了 3 条规则，**它们挂在 `/carbot` 命令下**（Carpet 扩展的规则不会出现在 `/carpet` 里，这是 Carpet 的设计）：

| 规则 | 默认值 | 说明 |
|------|--------|------|
| `carbotEnabled` | `true` | 是否启用 FabricCarbot |
| `carbotDebug` | `false` | 调试日志输出 |
| `carbotDefaultPermission` | `2` | 子命令默认权限等级（0–4） |

```
/carbot rule carbotEnabled false      # 关闭模组功能
/carbot rule carbotDebug true         # 打开调试日志
/carbot rule carbotDefaultPermission 3
/carbot defaults                      # 查看已改动的规则
```

> 规则名支持 Tab 补全；`/carbot list` 仍用于列出假人组，查看规则变动请用 `/carbot defaults`。

## 语言切换

```
/carpet language en_us     # 英文
/carpet language zh_cn     # 中文
```

切换后规则名/描述、`/carbot help` 与命令提示都会跟随变化（语言文件位于 `assets/fabriccarbot/lang/`）。

## 功能说明

### 1. 折叠列表与交互按钮

`/carbot list` 按别名分组显示，每组带可点击按钮：

```
1. 小明 (3 个, 2 在线)   [召唤][召回]   [展开]      [移除]
```

- `[召唤]`：召唤该组假人
- `[召回]`：杀死该组假人
- `[展开]`：查看组内假人详情与脚本
- `[移除]`：删除该组登记（需二次确认）

### 2. 生成后脚本（手动运行）

为假人登记一组命令，召唤后用按钮或命令手动执行（避免自动执行受召唤时机影响）：

```
/carbot script add 小明 /player {name} use once;/player {name} use interval 1
/carbot spawn 小明
/carbot list expand 小明      # 点其中的 [▶运行脚本]
```

- `{name}` 自动替换为实际假人名。
- 同别名多个假人时，**整组只显示一个** `[▶运行脚本]` 按钮，点击后依次对所有在线假人执行脚本，离线假人跳过，最后只反馈一次。

### 3. 删除二次确认

```
/carbot remove 小明       # 第一次：提示确认，不实际删除
/carbot confirm           # 确认删除
/carbot cancel            # 取消
```

- 待确认操作 **120 秒后自动取消**。
- 提示信息中也会给出 `[确认删除]` 与 `[取消]` 可点击按钮。

### 4. 动态权限

```
/carbot perm spawn ADMINS
```

可用等级：`ALL` / `MODERATORS` / `GAMEMASTERS` / `ADMINS` / `OWNERS`，默认大部分子命令为 `GAMEMASTERS`（OP 2 级），`perm` 为 `ADMINS`。

## 示例

```
/carbot add Steve 小明
/carbot script add 小明 /player {name} use once
/carbot spawn 小明
/carbot list
/carbot list expand 小明
/carbot script run-all 小明
/carbot rule carbotEnabled false
/carbot defaults
/carbot kill 小明
/carbot remove 小明
/carbot confirm
```

## 数据持久化

登记记录保存在 `config/fabriccarbot/bots.json`，服务端重启后自动加载。

## 构建

```bash
gradle build
```

产物位于 `build/libs/fabriccarbot-1.2.1.jar`。

## 实现说明

- 作为 Carpet 扩展（`CarpetExtension`）注册，命令通过 `CarpetServer.manageExtension` 挂载。
- 规则由 `carpet.api.settings.SettingsManager` 管理，identifier 为 `carbot`，因此规则命令是 `/carbot rule ...` 而不是 `/carpet ...`。
- 假人实体由 Carpet 的 `/player <name> spawn at x y z yaw pitch in <dim>` 原生能力创建，本模组只负责别名映射、坐标记忆与脚本管理。
- 别名不区分大小写（英文部分），中文别名原样匹配。
- 语言文件键格式为 `carbot.rule.<规则名>.name/.desc`，`canHasTranslations` 提供给 Carpet 合并。
