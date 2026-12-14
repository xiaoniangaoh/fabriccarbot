package com.example.fabriccarbot.command;

import carpet.utils.Translations;
import com.example.fabriccarbot.FabricCarbot;
import com.example.fabriccarbot.data.BotManager;
import com.example.fabriccarbot.data.BotRecord;
import com.example.fabriccarbot.gui.BotGui;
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
import net.minecraft.world.MenuProvider;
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
        CMD_PERM.put("spawn-bot", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("kill", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("kill-bot", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("list", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("remove", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("remove-bot", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("script", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("confirm", PermissionLevel.GAMEMASTERS);
        CMD_PERM.put("gui", PermissionLevel.GAMEMASTERS);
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

        LiteralArgumentBuilder<CommandSourceStack> spawnBotOne = literal("spawn-bot")
                .requires(perm.apply("spawn-bot"))
                .then(argument("botName", StringArgumentType.word())
                        .executes(ctx -> spawnBotOne(ctx, StringArgumentType.getString(ctx, "botName"))));

        LiteralArgumentBuilder<CommandSourceStack> kill = literal("kill")
                .requires(perm.apply("kill"))
                .then(argument("alias", StringArgumentType.greedyString())
                        .executes(ctx -> killBot(ctx, StringArgumentType.getString(ctx, "alias"))));

        LiteralArgumentBuilder<CommandSourceStack> killBotOne = literal("kill-bot")
                .requires(perm.apply("kill-bot"))
                .then(argument("botName", StringArgumentType.word())
                        .executes(ctx -> killBotOne(ctx, StringArgumentType.getString(ctx, "botName"))));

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

        LiteralArgumentBuilder<CommandSourceStack> search = literal("search")
                .requires(perm.apply("list"))
                .then(argument("keyword", StringArgumentType.greedyString())
                        .executes(ctx -> searchBots(ctx, StringArgumentType.getString(ctx, "keyword"))));

        LiteralArgumentBuilder<CommandSourceStack> addpos = literal("addpos")
                .requires(perm.apply("add"))
                .then(argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> addPos(ctx, StringArgumentType.getString(ctx, "args"))));

        LiteralArgumentBuilder<CommandSourceStack> move = literal("move")
                .requires(perm.apply("add"))
                .then(argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> moveBot(ctx, StringArgumentType.getString(ctx, "args"))));

        LiteralArgumentBuilder<CommandSourceStack> permCmd = literal("perm")
                .requires(perm.apply("perm"))
                .then(argument("command", StringArgumentType.word())
                        .then(argument("level", StringArgumentType.string())
                                .executes(ctx -> setPerm(ctx,
                                        StringArgumentType.getString(ctx, "command"),
                                        StringArgumentType.getString(ctx, "level")))));

        LiteralArgumentBuilder<CommandSourceStack> gui = literal("gui")
                .requires(perm.apply("gui"))
                .executes(ctx -> {
                    CommandSourceStack src = ctx.getSource();
                    ServerPlayer player = src.getPlayer();
                    if (player == null) {
                        src.sendFailure(trf("command.fabriccarbot.player_only"));
                        return 0;
                    }
                    player.openMenu(BotGui.openMain(player));
                    return 1;
                })
                .then(argument("alias", StringArgumentType.word())
                        .executes(ctx -> {
                            CommandSourceStack src = ctx.getSource();
                            ServerPlayer player = src.getPlayer();
                            if (player == null) {
                                src.sendFailure(trf("command.fabriccarbot.player_only"));
                                return 0;
                            }
                            player.openMenu(BotGui.openGroup(player, StringArgumentType.getString(ctx, "alias")));
                            return 1;
                        }));

        dispatcher.register(literal("carbot")
                .then(add)
                .then(spawn)
                .then(spawnBotOne)
                .then(kill)
                .then(killBotOne)
                .then(list)
                .then(remove)
                .then(removeBot)
                .then(script)
                .then(search)
                .then(addpos)
                .then(move)
                .then(confirm)
                .then(cancel)
                .then(permCmd)
                .then(gui)
                .then(literal("help").executes(CarbotCommand::help)));

        // 快捷入口 /cb：直接打开假人 GUI（与 /carbot gui 共用同一份权限与逻辑）
        LiteralArgumentBuilder<CommandSourceStack> cb = literal("cb")
                .requires(perm.apply("gui"))
                .executes(ctx -> {
                    CommandSourceStack src = ctx.getSource();
                    ServerPlayer player = src.getPlayer();
                    if (player == null) {
                        src.sendFailure(tr("command.fabriccarbot.player_only"));
                        return 0;
                    }
                    player.openMenu(BotGui.openMain(player));
                    return 1;
                });
        dispatcher.register(cb);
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
        final String fBotName = botName, fAlias = alias, fDim = dim;
        final Vec3 fPos = pos; final float fYaw = yaw, fPitch = pitch;
        source.sendSuccess(() -> trf("command.fabriccarbot.added", fBotName, fAlias,
                String.format(Locale.ROOT, "%.2f %.2f %.2f", fPos.x, fPos.y, fPos.z),
                fDim, fYaw, fPitch), false);
        return 1;
    }

    private static int addPos(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;
        String[] p = args.trim().split("\\s+");
        if (p.length < 5) {
            source.sendFailure(trf("command.fabriccarbot.addpos_usage"));
            return 0;
        }
        String botName = p[0], alias = p[1];
        double x, y, z;
        try { x = Double.parseDouble(p[2]); y = Double.parseDouble(p[3]); z = Double.parseDouble(p[4]); }
        catch (NumberFormatException e) { source.sendFailure(trf("command.fabriccarbot.addpos_usage")); return 0; }
        String dim = p.length > 5 ? p[5] : source.getLevel().dimension().identifier().toString();
        float yaw = source.getRotation().y, pitch = source.getRotation().x;
        if (p.length > 7) {
            try { yaw = Float.parseFloat(p[6]); pitch = Float.parseFloat(p[7]); }
            catch (NumberFormatException e) { source.sendFailure(trf("command.fabriccarbot.addpos_usage")); return 0; }
        }
        manager.addBot(botName, alias, dim, x, y, z, yaw, pitch);
        final String fBotName = botName, fAlias = alias, fDim = dim;
        final double fx = x, fy = y, fz = z; final float fyaw = yaw, fpitch = pitch;
        source.sendSuccess(() -> trf("command.fabriccarbot.addpos_added", fBotName, fAlias,
                String.format(Locale.ROOT, "%.2f %.2f %.2f", fx, fy, fz), fDim, fyaw, fpitch), false);
        return 1;
    }

    private static int moveBot(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;
        String[] p = args.trim().split("\\s+");
        if (p.length < 4) {
            source.sendFailure(trf("command.fabriccarbot.move_usage"));
            return 0;
        }
        String botName = p[0];
        BotRecord record = manager.getBotByName(botName);
        if (record == null) {
            source.sendFailure(trf("command.fabriccarbot.not_found", botName));
            return 0;
        }
        double x, y, z;
        try { x = Double.parseDouble(p[1]); y = Double.parseDouble(p[2]); z = Double.parseDouble(p[3]); }
        catch (NumberFormatException e) { source.sendFailure(trf("command.fabriccarbot.move_usage")); return 0; }
        String dim = p.length > 4 ? p[4] : record.dimension;
        float yaw = record.yaw, pitch = record.pitch;
        if (p.length > 6) {
            try { yaw = Float.parseFloat(p[5]); pitch = Float.parseFloat(p[6]); }
            catch (NumberFormatException e) { source.sendFailure(trf("command.fabriccarbot.move_usage")); return 0; }
        }
        manager.updateBotPosition(botName, dim, x, y, z, yaw, pitch);
        final String fBotName = botName, fDim = dim;
        final double fx = x, fy = y, fz = z; final float fyaw = yaw, fpitch = pitch;
        source.sendSuccess(() -> trf("command.fabriccarbot.moved", fBotName,
                String.format(Locale.ROOT, "%.2f %.2f %.2f", fx, fy, fz), fDim, fyaw, fpitch), false);
        return 1;
    }

    private static int searchBots(CommandContext<CommandSourceStack> ctx, String keyword) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;
        String kw = keyword.toLowerCase(Locale.ROOT);
        List<BotRecord> hits = manager.getAllBots().stream()
                .filter(b -> b.name.toLowerCase(Locale.ROOT).contains(kw)
                        || (b.aliases != null && b.aliases.stream().anyMatch(a -> a != null && a.toLowerCase(Locale.ROOT).contains(kw))))
                .toList();
        if (hits.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.search_none", keyword));
            return 0;
        }
        Map<String, List<BotRecord>> grouped = new LinkedHashMap<>();
        for (BotRecord b : hits) {
            String g = (b.aliases != null && !b.aliases.isEmpty()) ? b.aliases.get(0) : b.name;
            grouped.computeIfAbsent(g.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(b);
        }
        MutableComponent out = trf("command.fabriccarbot.search_title", keyword, hits.size(), grouped.size()).append(NL);
        for (BotRecord b : hits) {
            ServerPlayer player = source.getServer().getPlayerList().getPlayer(b.name);
            boolean isOnline = player != null && player.isAlive();
            String status = isOnline
                    ? trf("command.fabriccarbot.status_online").getString()
                    : trf("command.fabriccarbot.status_offline").getString();
            String alias = (b.aliases != null && !b.aliases.isEmpty()) ? b.aliases.get(0) : b.name;
            out.append(trf("command.fabriccarbot.search_entry", b.name, alias, status));
            out.append(btnTr("command.fabriccarbot.btn_run_script_one", "/carbot script run " + b.name,
                    trf("command.fabriccarbot.btn_run_script_one_hover").getString()));
            out.append(Component.literal("   "));
            out.append(btnTr("command.fabriccarbot.btn_spawn_one", "/carbot spawn-bot " + b.name,
                    trf("command.fabriccarbot.btn_spawn_one_hover").getString()));
            out.append(Component.literal("   "));
            out.append(btnTr("command.fabriccarbot.btn_kill_one", "/carbot kill-bot " + b.name,
                    trf("command.fabriccarbot.btn_kill_one_hover").getString()));
            out.append(Component.literal("          "));
            out.append(btnTr("command.fabriccarbot.btn_remove_bot", "/carbot remove-bot " + b.name,
                    trf("command.fabriccarbot.btn_remove_bot_hover").getString()));
            out.append(NL);
            out.append(trf("command.fabriccarbot.search_pos",
                    String.format(Locale.ROOT, "%.2f %.2f %.2f", b.x, b.y, b.z),
                    b.dimension,
                    b.yaw, b.pitch)).append(NL);
        }
        out.append(trf("command.fabriccarbot.search_hint"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private static int spawnBot(CommandContext<CommandSourceStack> ctx, String alias) {
        return spawnBot(ctx.getSource(), alias);
    }

    /** GUI 专用入口：与 /carbot spawn <alias> 共用同一份逻辑（整组召唤） */
    public static int spawnBotGroup(ServerPlayer player, String alias) {
        return spawnBot(player.createCommandSourceStack(), alias);
    }

    private static int spawnBot(CommandSourceStack source, String alias) {
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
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
        source.sendSuccess(() -> trf("command.fabriccarbot.spawned", count, fAlias)
                .append(Component.literal(" "))
                .append(btnTr("command.fabriccarbot.btn_run_script", "/carbot script run-all " + fAlias,
                        trf("command.fabriccarbot.btn_run_script_hover").getString()))
                .append(Component.literal(" "))
                .append(trf("command.fabriccarbot.spawn_tail", fAlias)), false);
        return 1;
    }

    private static int spawnBotOne(CommandContext<CommandSourceStack> ctx, String botName) {
        return spawnBotOne(ctx.getSource(), botName);
    }

    /** GUI 专用入口：与 /carbot spawn-bot 共用同一份逻辑 */
    public static int spawnBotOne(ServerPlayer player, String botName) {
        return spawnBotOne(player.createCommandSourceStack(), botName);
    }

    private static int spawnBotOne(CommandSourceStack source, String botName) {
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        BotRecord bot = manager.getBotByName(botName);
        if (bot == null) {
            source.sendFailure(trf("command.fabriccarbot.not_found", botName));
            return 0;
        }

        String cmd = String.format(Locale.ROOT,
                "player %s spawn at %.2f %.2f %.2f facing %.1f %.1f in %s",
                bot.name, bot.x, bot.y, bot.z, bot.yaw, bot.pitch, bot.dimension);
        manager.executeCommand(server, source, cmd);

        final String fName = botName;
        source.sendSuccess(() -> trf("command.fabriccarbot.spawned_one", fName), false);
        return 1;
    }

    private static int killBot(CommandContext<CommandSourceStack> ctx, String alias) {
        return killBot(ctx.getSource(), alias);
    }

    /** GUI 专用入口：与 /carbot kill <alias> 共用同一份逻辑（整组召回） */
    public static int killBotGroup(ServerPlayer player, String alias) {
        return killBot(player.createCommandSourceStack(), alias);
    }

    private static int killBot(CommandSourceStack source, String alias) {
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
            return 0;
        }

        for (BotRecord bot : bots) {
            manager.executeCommand(server, source, "player " + bot.name + " kill");
        }

        source.sendSuccess(() -> trf("command.fabriccarbot.killed", bots.size(), alias), false);
        return 1;
    }

    private static int killBotOne(CommandContext<CommandSourceStack> ctx, String botName) {
        return killBotOne(ctx.getSource(), botName);
    }

    /** GUI 专用入口：与 /carbot kill-bot 共用同一份逻辑 */
    public static int killBotOne(ServerPlayer player, String botName) {
        return killBotOne(player.createCommandSourceStack(), botName);
    }

    private static int killBotOne(CommandSourceStack source, String botName) {
        BotManager manager = FabricCarbot.botManager;
        MinecraftServer server = source.getServer();

        BotRecord bot = manager.getBotByName(botName);
        if (bot == null) {
            source.sendFailure(trf("command.fabriccarbot.not_found", botName));
            return 0;
        }

        manager.executeCommand(server, source, "player " + bot.name + " kill");
        final String fName = botName;
        source.sendSuccess(() -> trf("command.fabriccarbot.killed_one", fName), false);
        return 1;
    }

    // ------------------------------------------------------------------ 列表（折叠 + 交互按钮）

    private static int listBots(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        Map<String, List<BotRecord>> grouped = manager.getBotsGroupedByAlias();
        if (grouped.isEmpty()) {
            source.sendSuccess(() -> trf("command.fabriccarbot.empty"), false);
            return 1;
        }

        int total = manager.getAllBots().size();
        MutableComponent out = trf("command.fabriccarbot.list_title", total, grouped.size()).append(NL);

        int idx = 1;
        for (Map.Entry<String, List<BotRecord>> entry : grouped.entrySet()) {
            String alias = entry.getKey();
            List<BotRecord> bots = entry.getValue();
            int online = 0;
            for (BotRecord bot : bots) {
                ServerPlayer player = source.getServer().getPlayerList().getPlayer(bot.name);
                if (player != null && player.isAlive()) online++;
            }
            out.append(trf("command.fabriccarbot.list_entry", idx++, alias, bots.size(), online));
            out.append(btnTr("command.fabriccarbot.btn_spawn", "/carbot spawn " + alias,
                    trf("command.fabriccarbot.btn_spawn_hover").getString()));
            out.append(btnTr("command.fabriccarbot.btn_kill", "/carbot kill " + alias,
                    trf("command.fabriccarbot.btn_kill_hover").getString()));
            out.append(Component.literal("   "));
            out.append(btnTr("command.fabriccarbot.btn_expand", "/carbot list expand " + alias,
                    trf("command.fabriccarbot.btn_expand_hover").getString()));
            out.append(Component.literal("            "));
            out.append(btnTr("command.fabriccarbot.btn_remove", "/carbot remove " + alias,
                    trf("command.fabriccarbot.btn_remove_hover").getString()));
            out.append(NL);
        }

        out.append(trf("command.fabriccarbot.list_hint"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private static int listExpand(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
            return 0;
        }

        MutableComponent out = trf("command.fabriccarbot.detail_header", alias).append(NL);

        for (BotRecord bot : bots) {
            ServerPlayer player = source.getServer().getPlayerList().getPlayer(bot.name);
            boolean isOnline = player != null && player.isAlive();
            String status = isOnline
                    ? trf("command.fabriccarbot.status_online").getString()
                    : trf("command.fabriccarbot.status_offline").getString();
            out.append(trf("command.fabriccarbot.detail_bot", bot.name, status))
                    .append(btnTr("command.fabriccarbot.btn_run_script_one", "/carbot script run " + bot.name,
                            trf("command.fabriccarbot.btn_run_script_one_hover").getString()))
                    .append(Component.literal("   "))
                    .append(btnTr("command.fabriccarbot.btn_spawn_one", "/carbot spawn-bot " + bot.name,
                            trf("command.fabriccarbot.btn_spawn_one_hover").getString()))
                    .append(Component.literal("   "))
                    .append(btnTr("command.fabriccarbot.btn_kill_one", "/carbot kill-bot " + bot.name,
                            trf("command.fabriccarbot.btn_kill_one_hover").getString()))
                    .append(Component.literal("          "))
                    .append(btnTr("command.fabriccarbot.btn_remove_bot", "/carbot remove-bot " + bot.name,
                            trf("command.fabriccarbot.btn_remove_bot_hover").getString()))
                    .append(NL);
            out.append(trf("command.fabriccarbot.detail_pos",
                    String.format(Locale.ROOT, "%.2f %.2f %.2f", bot.x, bot.y, bot.z),
                    bot.dimension,
                    String.format(Locale.ROOT, "%.1f %.1f", bot.yaw, bot.pitch))).append(NL);

            List<String> cmds = bot.getPostSpawnCommands();
            if (!cmds.isEmpty()) {
                out.append(trf("command.fabriccarbot.scripts_label", cmds.size())).append(NL);
                for (int i = 0; i < cmds.size(); i++) {
                    out.append(trf("command.fabriccarbot.detail_script_item", i + 1, cmds.get(i)));
                    out.append(btnTr("command.fabriccarbot.btn_delete_script", "/carbot script remove " + alias + " " + i,
                            trf("command.fabriccarbot.btn_delete_script_hover").getString()));
                    out.append(NL);
                }
            } else {
                out.append(trf("command.fabriccarbot.no_scripts")).append(NL);
            }
            out.append(NL);
        }

        // 整组只显示一个运行脚本按钮，避免同别名多假人重复弹按钮
        out.append(trf("command.fabriccarbot.script_run_all_hint", bots.size()));
        out.append(btnTr("command.fabriccarbot.btn_run_script", "/carbot script run-all " + alias,
                trf("command.fabriccarbot.btn_run_script_all_hover").getString()));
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
            source.sendSuccess(() -> trf("command.fabriccarbot.removed_alias", count, alias), false);
            return 1;
        }

        PENDING.put(key, new PendingConfirmation("remove", alias));
        source.sendSuccess(() -> trf("command.fabriccarbot.confirm_remove_alias", alias)
                .append(Component.literal(" "))
                .append(btnTr("command.fabriccarbot.btn_confirm", "/carbot confirm",
                        trf("command.fabriccarbot.btn_confirm_hover").getString()))
                .append(Component.literal(" "))
                .append(btnTr("command.fabriccarbot.btn_cancel", "/carbot cancel",
                        trf("command.fabriccarbot.btn_cancel_hover").getString())), false);
        return 1;
    }

    private static int removeBotByName(CommandContext<CommandSourceStack> ctx, String botName) {
        return removeBotByName(ctx.getSource(), botName);
    }

    /** GUI 专用入口 */
    public static int removeBotByName(ServerPlayer player, String botName) {
        return removeBotByName(player.createCommandSourceStack(), botName);
    }

    private static int removeBotByName(CommandSourceStack source, String botName) {
        String key = actorName(source);

        if (FabricCarbot.botManager.getBotByName(botName) == null) {
            source.sendFailure(trf("command.fabriccarbot.script_bot_not_found", botName));
            return 0;
        }

        if (matchesPending(key, "remove-bot", botName)) {
            PENDING.remove(key);
            // 若假人在线，先召回，再删登记，避免留下无登记的野假人
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(botName);
            boolean killed = false;
            if (online != null && online.isAlive()) {
                FabricCarbot.botManager.executeCommand(source.getServer(), source, "player " + botName + " kill");
                killed = true;
            }
            FabricCarbot.botManager.removeBotByName(botName);
            final boolean fKilled = killed;
            source.sendSuccess(() -> trf("command.fabriccarbot.removed_bot", botName,
                    fKilled ? trf("command.fabriccarbot.removed_bot_killed").getString() : ""), false);
            return 1;
        }

        PENDING.put(key, new PendingConfirmation("remove-bot", botName));
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(botName);
        String extra = (online != null && online.isAlive())
                ? trf("command.fabriccarbot.confirm_remove_bot_online").getString() : "";
        source.sendSuccess(() -> trf("command.fabriccarbot.confirm_remove_bot", botName, extra)
                .append(Component.literal(" "))
                .append(btnTr("command.fabriccarbot.btn_confirm", "/carbot confirm",
                        trf("command.fabriccarbot.btn_confirm_hover").getString()))
                .append(Component.literal(" "))
                .append(btnTr("command.fabriccarbot.btn_cancel", "/carbot cancel",
                        trf("command.fabriccarbot.btn_cancel_hover").getString())), false);
        return 1;
    }

    /** /carbot confirm —— 确认执行待删除操作 */
    private static int confirmPending(CommandContext<CommandSourceStack> ctx) {
        return confirmPending(ctx.getSource());
    }

    /** GUI 专用确认入口：复用 PENDING 确认流（召回在线假人后删登记） */
    public static int confirmPending(ServerPlayer player) {
        return confirmPending(player.createCommandSourceStack());
    }

    private static int confirmPending(CommandSourceStack source) {
        String key = actorName(source);
        PendingConfirmation p = PENDING.get(key);
        if (p == null || p.isExpired()) {
            PENDING.remove(key);
            source.sendFailure(trf("command.fabriccarbot.no_pending"));
            return 0;
        }

        PENDING.remove(key);
        BotManager manager = FabricCarbot.botManager;
        if (p.type.equals("remove")) {
            int count = manager.getBotsByAlias(p.target).size();
            manager.removeBot(p.target);
            source.sendSuccess(() -> trf("command.fabriccarbot.confirmed_remove_alias", count, p.target), false);
        } else if (p.type.equals("remove-bot")) {
            // 若假人在线，先召回，再删登记，避免留下无登记的野假人
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(p.target);
            if (online != null && online.isAlive()) {
                FabricCarbot.botManager.executeCommand(source.getServer(), source, "player " + p.target + " kill");
            }
            manager.removeBotByName(p.target);
            source.sendSuccess(() -> trf("command.fabriccarbot.confirmed_remove_bot", p.target), false);
        }
        return 1;
    }

    /** /carbot cancel —— 取消待确认操作 */
    private static int cancelPending(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String key = actorName(source);
        PendingConfirmation p = PENDING.remove(key);
        if (p == null || p.isExpired()) {
            source.sendSuccess(() -> trf("command.fabriccarbot.no_pending_cancel"), false);
            return 1;
        }
        source.sendSuccess(() -> trf("command.fabriccarbot.cancelled", p.type, p.target), false);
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
            source.sendFailure(trf("command.fabriccarbot.script_usage_add"));
            return 0;
        }
        String alias = aliasAndCmd.substring(0, sp);
        String commands = aliasAndCmd.substring(sp + 1);

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
            return 0;
        }

        List<String> parsed = Arrays.stream(commands.split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        if (parsed.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.script_empty"));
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
        source.sendSuccess(() -> trf("command.fabriccarbot.script_added", added, updated[0], alias), false);
        return 1;
    }

    /** /carbot script remove <别名> <索引>  —— 单个 greedyString 参数，Java 侧按最后一个空格拆分 */
    private static int scriptRemove(CommandContext<CommandSourceStack> ctx, String aliasAndIndex) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        int sp = aliasAndIndex.lastIndexOf(' ');
        if (sp < 0) {
            source.sendFailure(trf("command.fabriccarbot.script_usage_remove"));
            return 0;
        }
        String alias = aliasAndIndex.substring(0, sp);
        int index;
        try {
            index = Integer.parseInt(aliasAndIndex.substring(sp + 1).trim());
        } catch (NumberFormatException e) {
            source.sendFailure(trf("command.fabriccarbot.script_index_nan"));
            return 0;
        }

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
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
            source.sendFailure(trf("command.fabriccarbot.script_index_oob", index));
            return 0;
        }
        final int updatedCount = updated[0];
        source.sendSuccess(() -> trf("command.fabriccarbot.script_removed", index + 1, updatedCount), false);
        return 1;
    }

    /** /carbot script run <假人名> —— 立即执行该假人的脚本（点击按钮触发） */
    private static int scriptRun(CommandContext<CommandSourceStack> ctx, String botName) {
        return scriptRun(ctx.getSource(), botName);
    }

    public static int scriptRun(ServerPlayer player, String botName) {
        return scriptRun(player.createCommandSourceStack(), botName);
    }

    private static int scriptRun(CommandSourceStack source, String botName) {
        MinecraftServer server = source.getServer();
        BotManager manager = FabricCarbot.botManager;

        BotRecord bot = manager.getBotByName(botName);
        if (bot == null) {
            source.sendFailure(trf("command.fabriccarbot.script_bot_not_found", botName));
            return 0;
        }

        List<String> cmds = bot.getPostSpawnCommands();
        if (cmds.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.script_bot_none", botName));
            return 0;
        }

        ServerPlayer player = server.getPlayerList().getPlayer(botName);
        if (player == null || !player.isAlive()) {
            source.sendFailure(trf("command.fabriccarbot.script_bot_offline", botName));
            return 0;
        }

        for (String raw : cmds) {
            String expanded = raw.replace("{name}", botName);
            manager.executeCommand(server, source, expanded);
        }
        source.sendSuccess(() -> trf("command.fabriccarbot.script_run_one", cmds.size(), botName), false);
        return 1;
    }

    /** /carbot script run-all <别名> —— 依次执行整组所有在线假人的脚本（只反馈一次） */
    private static int scriptRunAll(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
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
        source.sendSuccess(() -> trf("command.fabriccarbot.script_run_all_result", executedCount,
                offlineCount > 0 ? trf("command.fabriccarbot.script_run_all_offline", offlineCount).getString() : ""), false);
        return 1;
    }

    private static int scriptList(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
            return 0;
        }

        MutableComponent out = trf("command.fabriccarbot.script_list_title", alias).append(NL);

        for (BotRecord bot : bots) {
            List<String> cmds = bot.getPostSpawnCommands();
            out.append(trf("command.fabriccarbot.script_list_entry", bot.name, cmds.size()));
            if (!cmds.isEmpty()) {
                for (int i = 0; i < cmds.size(); i++) {
                    out.append(NL);
                    out.append(trf("command.fabriccarbot.script_list_item", i + 1, cmds.get(i)));
                    out.append(btnTr("command.fabriccarbot.btn_delete_script", "/carbot script remove " + alias + " " + i,
                            trf("command.fabriccarbot.btn_delete_script_hover").getString()));
                }
            } else {
                out.append(trf("command.fabriccarbot.script_list_none"));
            }
            out.append(NL);
        }

        // 整组一个运行按钮
        out.append(trf("command.fabriccarbot.script_run_all_hint", bots.size()));
        out.append(btnTr("command.fabriccarbot.btn_run_script", "/carbot script run-all " + alias,
                trf("command.fabriccarbot.btn_run_script_all_hover").getString()));
        out.append(NL);
        out.append(trf("command.fabriccarbot.script_hint"));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private static int scriptClear(CommandContext<CommandSourceStack> ctx, String alias) {
        CommandSourceStack source = ctx.getSource();
        BotManager manager = FabricCarbot.botManager;

        List<BotRecord> bots = manager.getBotsByAlias(alias);
        if (bots.isEmpty()) {
            source.sendFailure(trf("command.fabriccarbot.not_found", alias));
            return 0;
        }

        for (BotRecord bot : bots) {
            manager.updatePostSpawnCommands(bot.name, List.of());
        }

        source.sendSuccess(() -> trf("command.fabriccarbot.script_cleared", bots.size(), alias), false);
        return 1;
    }

    // ------------------------------------------------------------------ 权限设置

    private static int setPerm(CommandContext<CommandSourceStack> ctx, String command, String level) {
        CommandSourceStack source = ctx.getSource();
        try {
            PermissionLevel perm = PermissionLevel.valueOf(level.toUpperCase(Locale.ROOT));
            CMD_PERM.put(command, perm);
            source.sendSuccess(() -> trf("command.fabriccarbot.perm_set", command, perm.name()), false);
            return 1;
        } catch (IllegalArgumentException e) {
            source.sendFailure(trf("command.fabriccarbot.perm_invalid"));
            return 0;
        }
    }

    // ------------------------------------------------------------------ 帮助

    private static int help(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        MutableComponent out = tr("command.fabriccarbot.help_title").append(NL);
        out.append(NL);
        out.append(tr("command.fabriccarbot.help_add")).append(NL);
        out.append(tr("command.fabriccarbot.help_addpos")).append(NL);
        out.append(tr("command.fabriccarbot.help_move")).append(NL);
        out.append(tr("command.fabriccarbot.help_search")).append(NL);
        out.append(tr("command.fabriccarbot.help_spawn")).append(NL);
        out.append(tr("command.fabriccarbot.help_spawn_bot")).append(NL);
        out.append(tr("command.fabriccarbot.help_kill")).append(NL);
        out.append(tr("command.fabriccarbot.help_kill_bot")).append(NL);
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
        out.append(tr("command.fabriccarbot.help_gui")).append(NL);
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

    /**
     * 变长参数版本：模板里的 %s / %.1f 等占位符用 String.format 填充（Carpet 的 Translations.tr 没有可变参重载）。
     * 服务端有该 key 时用服务端模板（跟随 /carpet language），否则回退到客户端 Component.translatable。
     */
    private static MutableComponent trf(String key, Object... args) {
        if (Translations.hasTranslation(key)) {
            String template = Translations.tr(key);
            return Component.literal(args.length == 0 ? template : String.format(Locale.ROOT, template, args));
        }
        return Component.translatable(key, args);
    }

    private static MutableComponent btn(String label, String command, String hover) {
        return Component.literal(label).setStyle(Style.EMPTY
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    /** 按钮 label 走语言文件，跟随 /carpet language 切换 */
    private static MutableComponent btnTr(String labelKey, String command, String hover) {
        String label = Translations.hasTranslation(labelKey)
                ? Translations.tr(labelKey)
                : Component.translatable(labelKey).getString();
        return Component.literal(label).setStyle(Style.EMPTY
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }
}