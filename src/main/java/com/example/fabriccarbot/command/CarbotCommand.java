package com.example.fabriccarbot.command;

import carpet.utils.Translations;
import com.example.fabriccarbot.FabricCarbot;
import com.example.fabriccarbot.data.BotManager;
import com.example.fabriccarbot.data.BotRecord;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.Vec2;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class CarbotCommand {
    private static final String NL = "\n";

    /** 待确认操作：玩家名 -> 操作 */
    private static final Map<String, PendingConfirmation> PENDING = new ConcurrentHashMap<>();
    private static final long CONFIRM_TIMEOUT_MS = 120_000L; // 120 秒自动取消

    private static final class PendingConfirmation {
        final String type;
        final String target;
        final long expiresAt;

        PendingConfirmation(String type, String target) {
            this.type = type;
            this.target = target;
            this.expiresAt = System.currentTimeMillis() + CONFIRM_TIMEOUT_MS;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    /** 每条子命令的动态权限级别（可通过 /carbot perm 修改） */
    private static final Map<String, PermissionLevel> CMD_PERM = new ConcurrentHashMap<>();

    static {
        CMD_PERM.put("add", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("spawn", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("kill", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("list", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("remove", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("remove-bot", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("script", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("confirm", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("perm", PermissionLevel.ADMINS);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext buildContext) {
        // 权限检查闭包：动态读取 CMD_PERM
        Function<String, Predicate<CommandSourceStack>> perm = cmd -> source -> {
            PermissionLevel required = CMD_PERM.getOrDefault(cmd, PermissionLevel.GAMEMASTERS);
            return source.permissions() instanceof LevelBasedPermissionSet set
                    && set.level().isEqualOrHigherThan(required);
        };

        LiteralArgumentBuilder<CommandSourceStack> add = literal("add")
                .requires(perm.apply("add"))
                .then(argument("botName", StringArgumentType.word())
                        .then(argument("alias", StringArgumentType.greedyString())
                                .executes(ctx -> addBot(ctx,
                                        StringArgumentType.getString(ctx, "botName"),
                                        StringArgumentType.getString(ctx, "alias")))));

        LiteralArgumentBuilder<CommandSourceStack> spawn = literal("spawn")
                .requires(perm.apply("spawn"))
                .then(argument("alias", StringArgumentType.greedyString())
                        .executes(ctx -> spawnBot(ctx, StringArgumentType.getString(ctx, "alias"))));

        LiteralArgumentBuilder<CommandSourceStack> kill = literal("kill")
                .requires(perm.apply("kill"))
                .then(argument("alias", StringArgumentType.greedyString())
                        .executes(ctx -> killBot(ctx, StringArgumentType.getString(ctx, "alias"))));

        LiteralArgumentBuilder<CommandSourceStack> list = literal("list")
                .requires(perm.apply("list"))
                .executes(CarbotCommand::listBots)
                .then(literal("expand")
                        .requires(perm.apply("list"))
                        .then(argument("alias", StringArgumentType.greedyString())
                                .executes(ctx -> listExpand(ctx, StringArgumentType.getString(ctx, "alias")))));

        LiteralArgumentBuilder<CommandSourceStack> remove = literal("remove")
                .requires(perm.apply("remove"))
                .then(argument("alias", StringArgumentType.greedyString())
                        .executes(ctx -> removeBot(ctx, StringArgumentType.getString(ctx, "alias"))));

        LiteralArgumentBuilder<CommandSourceStack> removeBot = literal("remove-bot")
                .requires(perm.apply("remove-bot"))
                .then(argument("botName", StringArgumentType.word())
                        .executes(ctx -> removeBotByName(ctx, StringArgumentType.getString(ctx, "botName"))));

        LiteralArgumentBuilder<CommandSourceStack> script = literal("script")
                .requires(perm.apply("script"))
                .then(literal("add")
                        .requires(perm.apply("script"))
                        .then(argument("aliasAndCmd", StringArgumentType.greedyString())
                                .executes(ctx -> scriptAdd(ctx,
                                        StringArgumentType.getString(ctx, "aliasAndCmd")))))
                .then(literal("remove")
                        .requires(perm.apply("script"))
                        .then(argument("aliasAndIndex", StringArgumentType.greedyString())
                                .executes(ctx -> scriptRemove(ctx,
                                        StringArgumentType.getString(ctx, "aliasAndIndex")))))
                .then(literal("run")
                        .requires(perm.apply("script"))
                        .then(argument("botName", StringArgumentType.greedyString())
                                .executes(ctx -> scriptRun(ctx,
                                        StringArgumentType.getString(ctx, "botName")))))
                .then(literal("run-all")
                        .requires(perm.apply("script"))
                        .then(argument("alias", StringArgumentType.greedyString())
                                .executes(ctx -> scriptRunAll(ctx,
                                        StringArgumentType.getString(ctx, "alias")))))
                .then(literal("list")
                        .requires(perm.apply("script"))
                        .then(argument("alias", StringArgumentType.greedyString())
                                .executes(ctx -> scriptList(ctx,
                                        StringArgumentType.getString(ctx, "alias")))))
                .then(literal("clear")
                        .requires(perm.apply("script"))
                        .then(argument("alias", StringArgumentType.greedyString())
                                .executes(ctx -> scriptClear(ctx,
                                        StringArgumentType.getString(ctx, "alias")))));

        LiteralArgumentBuilder<CommandSourceStack> confirm = literal("confirm")
                .requires(perm.apply("confirm"))
                .executes(CarbotCommand::confirmPending);

        LiteralArgumentBuilder<CommandSourceStack> cancel = literal("cancel")
                .requires(perm.apply("confirm"))
                .executes(CarbotCommand::cancelPending);

        LiteralArgumentBuilder<CommandSourceStack> permCmd = literal("perm")
                .requires(perm.apply("perm"))
                .then(argument("command", StringArgumentType.word())
                        .then(argument("level", StringArgumentType.string())
                                .executes(ctx -> setPerm(ctx,
                                        StringArgumentType.getString(ctx, "command"),
                                        StringArgumentType.getString(ctx, "level")))));

        dispatcher.register(literal("carbot")
                .then(add)
                .then(spawn)
                .then(kill)
                .then(list)
                .then(remove)
                .then(removeBot)
                .then(script)
                .then(confirm)
                .then(cancel)
                .then(permCmd)
                .then(literal("help").executes(CarbotCommand::help)));
    }

    // ------------------------------------------------------------------ 基础命令

    private static int addBot(CommandContext<CommandSourceStack> ctx, String botName, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        Vec3 pos = source.getPosition();
        String dim = source.getLevel().dimension().identifier().toString();
        Vec2 rot = source.getRotation();
        float yaw = rot.y;
        float pitch = rot.x;

        manager.addBot(botName, alias, dim, pos.x, pos.y, pos.z, yaw, pitch);
        source.sendSuccess(() -> Component.literal(
                "§a已添加假人登记: §f" + botName + " §a(别名 §f" + alias + "§a)，位置 " +
                String.format(Locale.ROOT, "%.2f %.2f %.2f", pos.x, pos.y, pos.z) +
                " 维度 §f" + dim + " §a朝向 §f" + String.format(Locale.ROOT, "%.1f %.1f", yaw, pitch)), false);
        return 1;
    }

    private static int spawnBot(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        for (BotRecord bot : bots) {
            String cmd = String.format(Locale.ROOT,
                    "player %s spawn at %.2f %.2f %.2f facing %.1f %.1f in %s",
                    bot.name, bot.x, bot.y, bot.z, bot.yaw, bot.pitch, bot.dimension);
            manager.executeCommand(server, source, cmd);
        }

        final int count = bots.size();
        final String fAlias = alias;
        source.sendSuccess(() -> Component.literal(
                        "§a已召唤 §f" + count + " §a个假人 (别名 §f" + fAlias + "§a)。")
                .append(Component.literal(" "))
                .append(btn("§a[▶运行脚本]", "/carbot script run-all " + fAlias, "为整组所有在线假人运行脚本"))
                .append(Component.literal(" §7或 §f/carbot list expand " + fAlias + " §7查看详情")), false);
        return 1;
    }

    private static int killBot(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        for (BotRecord bot : bots) {
            manager.executeCommand(server, source, "player " + bot.name + " kill");
        }

        source.sendSuccess(() -> Component.literal(
                "§a已召回 §f" + bots.size() + " §a个假人 (别名 §f" + alias + "§a)"), false);
        return 1;
    }

    // ------------------------------------------------------------------ 列表（折叠 + 交互按钮）

    private static int listBots(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        Map<String, List<BotRecord>> grouped = manager.getBotsGroupedByAlias();
        if (grouped.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§7暂无假人登记。"), false);
            return 1;
        }

        int total = manager.getAllBots().size();
        MutableComponent out = Component.literal(
                "§6◆ 假人列表 §7(" + total + " 个 / " + grouped.size() + " 组)").append(NL);

        int idx = 1;
        for (Map.Entry<String, List<BotRecord>> entry : grouped.entrySet()) {
            String alias = entry.getKey();
            List<BotRecord> bots = entry.getValue();
            int online = 0;
            for (BotRecord bot : bots) {
                ServerPlayer player = source.getServer().getPlayerList().getPlayer(bot.name);
                if (player != null && player.isAlive()) online++;
            }
            out.append(Component.literal("§e" + idx++ + ". §f" + alias
                    + " §8(" + bots.size() + " 个, " + online + " 在线)  "));
            out.append(btn("§a[召唤]", "/carbot spawn " + alias, "召唤该组假人"));
            out.append(btn("§e[召回]", "/carbot kill " + alias, "杀死该组假人"));
            out.append(Component.literal("   "));
            out.append(btn("§b[展开]", "/carbot list expand " + alias, "查看组内假人"));
            out.append(Component.literal("            "));
            out.append(btn("§c[移除]", "/carbot remove " + alias, "删除该组登记"));
            out.append(NL);
        }

        out.append(Component.literal("§7提示: 点 §a[召唤] §7生成假人，点 §b[展开] §7查看详情并运行脚本"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private static int listExpand(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        MutableComponent out = Component.literal("§6◆ 假人详情 · 别名 §f" + alias + "§7").append(NL);

        for (BotRecord bot : bots) {
            ServerPlayer player = source.getServer().getPlayerList().getPlayer(bot.name);
            String status = (player != null && player.isAlive()) ? "§a在线" : "§c离线";
            out.append(Component.literal("§e· §f" + bot.name + " §8(" + status + "§8)")).append(NL);
            out.append(Component.literal("  §7位置: "
                    + String.format(Locale.ROOT, "%.2f %.2f %.2f", bot.x, bot.y, bot.z)
                    + " 维度: " + bot.dimension + " 朝向: "
                    + String.format(Locale.ROOT, "%.1f %.1f", bot.yaw, bot.pitch))).append(NL);

            List<String> cmds = bot.getPostSpawnCommands();
            if (!cmds.isEmpty()) {
                out.append(Component.literal("  §7生成后脚本 (" + cmds.size() + " 条):")).append(NL);
                for (int i = 0; i < cmds.size(); i++) {
                    out.append(Component.literal("    §7" + (i + 1) + ". §f" + cmds.get(i) + "  "));
                    out.append(btn("§c[×]", "/carbot script remove " + alias + " " + i, "删除这条脚本"));
                    out.append(NL);
                }
            } else {
                out.append(Component.literal("  §7生成后脚本: §8无")).append(NL);
            }
            out.append(NL);
        }

        // 整组只显示一个运行脚本按钮，避免同别名多假人重复弹按钮
        out.append(Component.literal("§7▶ 为整组 §f" + bots.size() + " §7个假人运行脚本: "));
        out.append(btn("§a[▶运行脚本]", "/carbot script run-all " + alias,
                "依次执行本组所有在线假人的生成后脚本"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    // ------------------------------------------------------------------ 删除与确认

    private static int removeBot(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        String key = actorName(source);

        if (matchesPending(key, "remove", alias)) {
            PENDING.remove(key);
            BotManager manager = FabricCarbot.botManager;
            int count = manager.getBotsByAlias(alias).size();
            manager.removeBot(alias);
            source.sendSuccess(() -> Component.literal(
                    "§a已删除 §f" + count + " §a条登记 (别名 §f" + alias + "§a)"), false);
            return 1;
        }

        PENDING.put(key, new PendingConfirmation("remove", alias));
        source.sendSuccess(() -> Component.literal(
                "§e⚠ 确认删除别名 §f" + alias + " §e下的所有假人？此操作不可撤销。"
                        + NL + "§7输入 §f/carbot confirm §7确认删除，"
                        + "输入 §f/carbot cancel §7取消 "
                        + "(§7120§7秒后自动取消) 或点 ").append(
                btn("§a[确认删除]", "/carbot confirm", "确认删除")).append(" ").append(
                btn("§c[取消]", "/carbot cancel", "取消这次删除")), false);
        return 1;
    }

    private static int removeBotByName(CommandContext<CommandSourceStack> ctx, String botName) {
        CommandSourceStack source = ctx.getSource();
        String key = actorName(source);

        if (FabricCarbot.botManager.getBotByName(botName) == null) {
            source.sendFailure(Component.literal("§c未找到假人: §f" + botName));
            return 0;
        }

        if (matchesPending(key, "remove-bot", botName)) {
            PENDING.remove(key);
            FabricCarbot.botManager.removeBotByName(botName);
            source.sendSuccess(() -> Component.literal(
                    "§a已删除假人登记: §f" + botName), false);
            return 1;
        }

        PENDING.put(key, new PendingConfirmation("remove-bot", botName));
        source.sendSuccess(() -> Component.literal(
                "§e⚠ 确认删除假人 §f" + botName + " §e的登记？此操作不可撤销。"
                        + NL + "§7输入 §f/carbot confirm §7确认删除，"
                        + "输入 §f/carbot cancel §7取消 "
                        + "(§7120§7秒后自动取消) 或点 ").append(
                btn("§a[确认删除]", "/carbot confirm", "确认删除")).append(" ").append(
                btn("§c[取消]", "/carbot cancel", "取消这次删除")), false);
        return 1;
    }

    /** /carbot confirm —— 确认执行待删除操作 */
    private static int confirmPending(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String key = actorName(source);
        PendingConfirmation p = PENDING.get(key);
        if (p == null || p.isExpired()) {
            PENDING.remove(key);
            source.sendFailure(Component.literal(
                    "§7没有待确认的删除操作（或已超时）。"));
            return 0;
        }

        PENDING.remove(key);
        BotManager manager = FabricCarbot.botManager;
        if (p.type.equals("remove")) {
            int count = manager.getBotsByAlias(p.target).size();
            manager.removeBot(p.target);
            source.sendSuccess(() -> Component.literal(
                    "§a已确认删除 §f" + count + " §a条登记 (别名 §f" + p.target + "§a)"), false);
        } else if (p.type.equals("remove-bot")) {
            manager.removeBotByName(p.target);
            source.sendSuccess(() -> Component.literal(
                    "§a已确认删除假人登记: §f" + p.target), false);
        }
        return 1;
    }

    /** /carbot cancel —— 取消待确认操作 */
    private static int cancelPending(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String key = actorName(source);
        PendingConfirmation p = PENDING.remove(key);
        if (p == null || p.isExpired()) {
            source.sendSuccess(() -> Component.literal("§7当前没有待确认的操作。"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal(
                "§a已取消: §f" + p.type + " " + p.target), false);
        return 1;
    }

    private static boolean matchesPending(String key, String type, String target) {
        PendingConfirmation p = PENDING.get(key);
        return p != null && !p.isExpired() && p.type.equals(type) && p.target.equals(target);
    }

    private static String actorName(CommandSourceStack source) {
        return source.getPlayer() != null
                ? source.getPlayer().getName().getString()
                : source.getTextName();
    }

    // ------------------------------------------------------------------ 生成后脚本（手动运行）

    private static int scriptAdd(CommandContext<CommandSourceStack> ctx, String aliasAndCmd) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        int sp = aliasAndCmd.indexOf(' ');
        if (sp < 0) {
            source.sendFailure(Component.literal("§c用法: /carbot script add <别名> <命令>[;<命令>...]"));
            return 0;
        }
        String alias = aliasAndCmd.substring(0, sp);
        String commands = aliasAndCmd.substring(sp + 1);

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        List<String> parsed = Arrays.stream(commands.split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        if (parsed.isEmpty()) {
            source.sendFailure(Component.literal("§c脚本内容为空。"));
            return 0;
        }

        final int[] updated = {0};
        for (BotRecord bot : bots) {
            List<String> existing = new ArrayList<>(bot.getPostSpawnCommands());
            existing.addAll(parsed);
            manager.updatePostSpawnCommands(bot.name, existing);
            updated[0]++;
        }

        final int added = parsed.size();
        source.sendSuccess(() -> Component.literal(
                "§a已为 §f" + updated[0] + " §a个假人追加 §f" + added
                        + " §a条脚本 (别名 §f" + alias + "§a)。用 §f/carbot script list "
                        + alias + " §a查看。"), false);
        return 1;
    }

    /** /carbot script remove <别名> <索引>  —— 单个 greedyString 参数，Java 侧按最后一个空格拆分 */
    private static int scriptRemove(CommandContext<CommandSourceStack> ctx, String aliasAndIndex) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        int sp = aliasAndIndex.lastIndexOf(' ');
        if (sp < 0) {
            source.sendFailure(Component.literal("§c用法: /carbot script remove <别名> <索引>"));
            return 0;
        }
        String alias = aliasAndIndex.substring(0, sp);
        int index;
        try {
            index = Integer.parseInt(aliasAndIndex.substring(sp + 1).trim());
        } catch (NumberFormatException e) {
            source.sendFailure(Component.literal("§c索引不是数字。"));
            return 0;
        }

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        final int[] updated = {0};
        for (BotRecord bot : bots) {
            List<String> existing = new ArrayList<>(bot.getPostSpawnCommands());
            if (index >= 0 && index < existing.size()) {
                existing.remove(index);
                manager.updatePostSpawnCommands(bot.name, existing);
                updated[0]++;
            }
        }

        if (updated[0] == 0) {
            source.sendFailure(Component.literal("§c索引 " + index + " 超出范围。"));
            return 0;
        }
        final int updatedCount = updated[0];
        source.sendSuccess(() -> Component.literal(
                "§a已从 §f" + updatedCount + " §a个假人移除第 §f" + (index + 1) + " §a条脚本"), false);
        return 1;
    }

    /** /carbot script run <假人名> —— 立即执行该假人的脚本（点击按钮触发） */
    private static int scriptRun(CommandContext<CommandSourceStack> ctx, String botName) {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        BotManager manager = FabricCarbot.botManager;

        BotRecord bot = manager.getBotByName(botName);
        if (bot == null) {
            source.sendFailure(Component.literal("§c未找到假人: §f" + botName));
            return 0;
        }

        List<String> cmds = bot.getPostSpawnCommands();
        if (cmds.isEmpty()) {
            source.sendFailure(Component.literal("§c假人 §f" + botName + " §c没有脚本。"));
            return 0;
        }

        ServerPlayer player = server.getPlayerList().getPlayer(botName);
        if (player == null || !player.isAlive()) {
            source.sendFailure(Component.literal("§c假人 §f" + botName + " §c未在线，请先召唤假人。"));
            return 0;
        }

        for (String raw : cmds) {
            String expanded = raw.replace("{name}", botName);
            manager.executeCommand(server, source, expanded);
        }
        source.sendSuccess(() -> Component.literal(
                "§a已为 §f" + botName + " §a执行 §f" + cmds.size() + " §a条脚本"), false);
        return 1;
    }

    /** /carbot script run-all <别名> —— 依次执行整组所有在线假人的脚本（只反馈一次） */
    private static int scriptRunAll(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        int executed = 0;
        int offline = 0;
        for (BotRecord bot : bots) {
            List<String> cmds = bot.getPostSpawnCommands();
            if (cmds.isEmpty()) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(bot.name);
            if (player == null || !player.isAlive()) {
                offline++;
                continue;
            }
            for (String raw : cmds) {
                String expanded = raw.replace("{name}", bot.name);
                manager.executeCommand(server, source, expanded);
            }
            executed++;
        }

        final int executedCount = executed;
        final int offlineCount = offline;
        source.sendSuccess(() -> Component.literal(
                "§a已为 §f" + executedCount + " §a个在线假人执行脚本"
                        + (offlineCount > 0 ? "§7 (" + offlineCount + " 个离线已跳过)" : "")), false);
        return 1;
    }

    private static int scriptList(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        MutableComponent out = Component.literal("§6◆ 脚本 · 别名 §f" + alias + "§7").append(NL);

        for (BotRecord bot : bots) {
            List<String> cmds = bot.getPostSpawnCommands();
            out.append(Component.literal("§e· §f" + bot.name + " §8(" + cmds.size() + " 条)"));
            if (!cmds.isEmpty()) {
                for (int i = 0; i < cmds.size(); i++) {
                    out.append(NL);
                    out.append(Component.literal("    §7" + (i + 1) + ". §f" + cmds.get(i) + "  "));
                    out.append(btn("§c[×]", "/carbot script remove " + alias + " " + i, "删除这条脚本"));
                }
            } else {
                out.append(Component.literal(" §8— 无"));
            }
            out.append(NL);
        }

        // 整组一个运行按钮
        out.append(Component.literal("§7▶ 为整组 §f" + bots.size() + " §7个假人运行脚本: "));
        out.append(btn("§a[▶运行脚本]", "/carbot script run-all " + alias,
                "依次执行本组所有在线假人的生成后脚本"));
        out.append(NL);
        out.append(Component.literal("§7提示: §f{name} §7会被替换成假人名，例如 §f/player {name} use once"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private static int scriptClear(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("§c未找到别名: §f" + alias));
            return 0;
        }

        for (BotRecord bot : bots) {
            manager.updatePostSpawnCommands(bot.name, List.of());
        }

        source.sendSuccess(() -> Component.literal(
                "§a已清空 §f" + bots.size() + " §a个假人的脚本 (别名 §f" + alias + "§a)"), false);
        return 1;
    }

    // ------------------------------------------------------------------ 权限设置

    private static int setPerm(CommandContext<CommandSourceStack> ctx, String command, String level) {
        CommandSourceStack source = ctx.getSource();
        try {
            PermissionLevel perm = PermissionLevel.valueOf(level.toUpperCase(Locale.ROOT));
            CMD_PERM.put(command, perm);
            source.sendSuccess(() -> Component.literal(
                    "§a命令 §f" + command + " §a权限已设为 §f" + perm.name()), false);
            return 1;
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal(
                    "§c无效等级，可用: ALL, MODERATORS, GAMEMASTERS, ADMINS, OWNERS"));
            return 0;
        }
    }

    // ------------------------------------------------------------------ 帮助

    private static int help(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        MutableComponent out = tr("command.fabriccarbot.help_title").append(NL);
        out.append(NL);
        out.append(tr("command.fabriccarbot.help_add")).append(NL);
        out.append(tr("command.fabriccarbot.help_spawn")).append(NL);
        out.append(tr("command.fabriccarbot.help_kill")).append(NL);
        out.append(tr("command.fabriccarbot.help_list")).append(NL);
        out.append(tr("command.fabriccarbot.help_list_expand")).append(NL);
        out.append(tr("command.fabriccarbot.help_remove")).append(NL);
        out.append(tr("command.fabriccarbot.help_remove_bot")).append(NL);
        out.append(tr("command.fabriccarbot.help_script")).append(NL);
        out.append(tr("command.fabriccarbot.help_script_remove")).append(NL);
        out.append(tr("command.fabriccarbot.help_script_run")).append(NL);
        out.append(tr("command.fabriccarbot.help_script_run_all")).append(NL);
        out.append(tr("command.fabriccarbot.help_script_list")).append(NL);
        out.append(tr("command.fabriccarbot.help_script_clear")).append(NL);
        out.append(tr("command.fabriccarbot.help_confirm")).append(NL);
        out.append(tr("command.fabriccarbot.help_cancel")).append(NL);
        out.append(tr("command.fabriccarbot.help_perm")).append(NL);
        out.append(tr("command.fabriccarbot.help_help")).append(NL);
        out.append(NL);
        out.append(tr("command.fabriccarbot.help_footer"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    /**
     * 服务端优先解析：跟随 /carpet language 切换语言（Carpet 的 Translations 由 canHasTranslations 合并）。
     * 若服务端没有该 key（例如语言文件缺失），回退到客户端 Component.translatable。
     */
    private static MutableComponent tr(String key) {
        if (Translations.hasTranslation(key)) {
            return Component.literal(Translations.tr(key));
        }
        return Component.translatable(key);
    }

    private static MutableComponent btn(String label, String command, String hover) {
        return Component.literal(label).setStyle(Style.EMPTY
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }
}