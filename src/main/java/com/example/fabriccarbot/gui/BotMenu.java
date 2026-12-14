package com.example.fabriccarbot.gui;

import com.example.fabriccarbot.command.CarbotCommand;
import com.example.fabriccarbot.data.BotManager;
import com.example.fabriccarbot.data.BotRecord;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 假人 GUI（基于 ChestMenu，27 槽箱子菜单）。
 *
 * 页面：
 *   page 0 = 主列表（按别名分组，每组一项，可用搜索关键词过滤）
 *   page 1 = 组内假人列表（每个假人一个玩家头颅）
 *   page 2 = 单假人操作子菜单（召唤 / 召回 / 脚本 / 删除 / 返回）
 *   page 3 = 删除确认（确认删除 / 取消）
 *
 * 槽位布局：
 *   内容槽 0-22；底行 23 = close、24 = refresh、25 = prev（玩家头颅）、26 = next（玩家头颅）
 *
 * 防批量拿取（防呆）：
 *   clicked() 永不调用 super，GUI 内物品不会被取走；
 *   PICKUP_ALL / QUICK_CRAFT（批量拿取 / 快速合成）一律拦截；
 *   quickMoveStack() 恒返回 EMPTY；canTakeItemForPickAll() 恒 false；
 *   一旦相对上一状态有超过 2 个物品被取走，立即回滚到上一状态并提示玩家。
 *
 * 所有命令复用 CarbotCommand 的公共入口：
 *   spawnBotOne / killBotOne / scriptRun / removeBotByName。
 */
public class BotMenu extends ChestMenu {

    // ------------------------------------------------------------------ 槽位布局

    /** 内容槽数量（0-44，大箱子 6 行 × 9 列，最后一行为导航行）。 */
    private static final int CONTENT_SLOTS = 45;
    /** 底行最左：书与笔（搜索入口）。 */
    private static final int SLOT_SEARCH = 45;
    /** 底行左：上一页（MHF_ArrowLeft 头颅）。 */
    private static final int SLOT_PREV = 48;
    /** 底行中：关闭。 */
    private static final int SLOT_CLOSE = 49;
    /** 底行右：下一页（MHF_ArrowRight 头颅）。 */
    private static final int SLOT_NEXT = 50;
    /** 底行最右：刷新。 */
    private static final int SLOT_REFRESH = 53;
    /** 底行空位：整组召唤（仅在组内假人列表页显示）。 */
    private static final int SLOT_GROUP_SPAWN = 46;
    /** 底行空位：整组召回（仅在组内假人列表页显示）。 */
    private static final int SLOT_GROUP_RECALL = 47;

    // ------------------------------------------------------------------ 页面编号

    private static final int PAGE_MAIN = 0;
    private static final int PAGE_GROUP = 1;
    private static final int PAGE_ACTIONS = 2;
    private static final int PAGE_CONFIRM = 3;

    /** 单次最多允许取走的物品数量。 */
    private static final int MAX_TAKE_PER_CLICK = 2;

    // ------------------------------------------------------------------ 状态

    private final ServerPlayer player;
    private final BotManager manager;

    /** 当前页面。 */
    private int page;
    /** 当前别名组（page 1/2/3 有效）。 */
    private String currentAlias = "";
    /** 当前别名组内的假人列表。 */
    private final List<BotRecord> currentBots = new ArrayList<>();
    /** 当前选中的假人名（page 2/3 有效）。 */
    private String selectedBotName = "";
    /** 主列表的搜索关键词。 */
    private String searchKeyword = "";
    /** page 0 / page 1 的分页偏移（内容槽 0-22）。 */
    private int listOffset;

    /** 上一状态的槽位快照，用于回滚被取走的物品。 */
    private final Map<Integer, ItemStack> slotSnapshot = new HashMap<>();
    /** 内容槽 -> 别名组（page 0）。 */
    private final Map<Integer, String> slotToAlias = new HashMap<>();
    /** 内容槽 -> 假人名（page 1）。 */
    private final Map<Integer, String> slotToBotName = new HashMap<>();
    /** 内容槽 -> 被玩家手持头颅替换后的显示物品（仅本页面内有效）。 */
    private final Map<Integer, ItemStack> headOverrides = new HashMap<>();
    /** headOverrides 所属页面编号，切页后自动失效。 */
    private int overridesPage = -1;

    // ------------------------------------------------------------------ 构造

    public BotMenu(int containerId, Inventory inventory, Container container, ServerPlayer player,
                   int page, String alias, BotManager manager) {
        super(MenuType.GENERIC_9x6, containerId, inventory, container, 6);
        this.player = player;
        this.manager = manager;
        this.page = page;
        this.currentAlias = alias == null ? "" : alias;
        if (!this.currentAlias.isEmpty()) {
            reloadCurrentBots();
            if (page == PAGE_MAIN) {
                // /carbot gui <alias>：从主列表直接进入该组的 page 1
                this.page = PAGE_GROUP;
            }
        }
        renderContent();
    }

    /** 设置主列表的搜索关键词（铁砧搜索流程使用）。 */
    public void setSearchKeyword(String keyword) {
        this.searchKeyword = keyword == null ? "" : keyword.trim();
        this.listOffset = 0;
        renderContent();
    }

    /** 当前页面编号。 */
    public int getPage() {
        return page;
    }

    // ------------------------------------------------------------------ 渲染

    /** 重建所有槽位内容并刷新快照（不同步到客户端）。 */
    private void renderContent() {
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            slots.get(i).set(ItemStack.EMPTY);
        }
        slotToAlias.clear();
        slotToBotName.clear();

        renderBottomRow();

        switch (page) {
            case PAGE_MAIN -> renderGroupList();
            case PAGE_GROUP -> renderBotList();
            case PAGE_ACTIONS -> renderActionMenu();
            case PAGE_CONFIRM -> renderConfirmMenu();
            default -> {
            }
        }

        applyHeadOverrides();
        snapshotSlots();
    }

    /** 把本页面内被替换过的头颅重新贴回对应内容槽。 */
    private void applyHeadOverrides() {
        if (overridesPage != page) {
            headOverrides.clear();
            overridesPage = page;
            return;
        }
        for (Map.Entry<Integer, ItemStack> entry : headOverrides.entrySet()) {
            int index = entry.getKey();
            if (index < 0 || index >= CONTENT_SLOTS) {
                continue;
            }
            ItemStack current = slots.get(index).getItem();
            if (current.isEmpty() || !current.is(Items.PLAYER_HEAD)) {
                continue;
            }
            slots.get(index).set(entry.getValue().copy());
        }
    }

    /** 重建内容并同步到客户端。 */
    private void render() {
        renderContent();
        broadcastChanges();
    }

    private void renderBottomRow() {
        // prev / next 使用箭头物品，纯净版 carpet+carbot 也能正常显示材质
        ItemStack prev = new ItemStack(Items.ARROW);
        prev.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.head_prev"));
        ItemStack next = new ItemStack(Items.ARROW);
        next.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.head_next"));

        ItemStack search = new ItemStack(Items.WRITABLE_BOOK);
        search.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.head_search"));

        ItemStack refresh = new ItemStack(Items.BOOK);
        refresh.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.head_refresh"));

        ItemStack close = new ItemStack(Items.BARRIER);
        close.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.head_close"));

        slots.get(SLOT_SEARCH).set(search);
        slots.get(SLOT_PREV).set(prev);
        slots.get(SLOT_CLOSE).set(close);
        slots.get(SLOT_NEXT).set(next);
        slots.get(SLOT_REFRESH).set(refresh);

        // 底行其余空槽必须显式清空，否则换页后会遗留上一页的按钮
        slots.get(SLOT_GROUP_SPAWN).set(ItemStack.EMPTY);
        slots.get(SLOT_GROUP_RECALL).set(ItemStack.EMPTY);

        renderGroupBatchButtons();
    }

    /** 组内假人列表页额外提供整组召唤 / 整组召回，作用于当前别名组全部假人。 */
    private void renderGroupBatchButtons() {
        if (page != PAGE_GROUP || currentAlias == null || currentAlias.isEmpty()) {
            return;
        }
        int total = currentBots.size();
        int online = countOnline(currentBots);

        ItemStack groupSpawn = new ItemStack(Items.EMERALD_BLOCK);
        groupSpawn.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.group_spawn"));
        groupSpawn.set(DataComponents.LORE, loreOf(
                Lang.trf("carbot.gui.group_batch_lore", currentAlias, total, online)));

        ItemStack groupRecall = new ItemStack(Items.REDSTONE_BLOCK);
        groupRecall.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.group_recall"));
        groupRecall.set(DataComponents.LORE, loreOf(
                Lang.trf("carbot.gui.group_batch_lore", currentAlias, total, online)));

        slots.get(SLOT_GROUP_SPAWN).set(groupSpawn);
        slots.get(SLOT_GROUP_RECALL).set(groupRecall);
    }

    /** page 0：按别名分组的主列表（每组一项，可用关键词过滤）。 */
    private void renderGroupList() {
        List<Map.Entry<String, List<BotRecord>>> entries = filteredGroups();
        if (entries.isEmpty()) {
            if (!searchKeyword.isEmpty()) {
                player.sendSystemMessage(Lang.tr("command.fabriccarbot.gui_no_results"));
            }
            return;
        }

        listOffset = clampOffset(listOffset, entries.size());

        int slot = 0;
        for (int idx = listOffset; idx < entries.size() && slot < CONTENT_SLOTS; idx++, slot++) {
            Map.Entry<String, List<BotRecord>> entry = entries.get(idx);
            List<BotRecord> bots = entry.getValue();
            String alias = displayAlias(entry.getKey(), bots);
            int total = bots.size();
            int online = countOnline(bots);

            ItemStack stack = playerHead(alias, Lang.trf("carbot.gui.group_entry", alias, total, online));
            stack.set(DataComponents.LORE, loreOf(Lang.trf("carbot.gui.group_entry", alias, total, online)));
            slots.get(slot).set(stack);
            slotToAlias.put(slot, alias);
        }
    }

    /** page 1：组内假人列表（玩家头颅）。 */
    private void renderBotList() {
        if (currentBots.isEmpty()) {
            return;
        }

        listOffset = clampOffset(listOffset, currentBots.size());

        int slot = 0;
        for (int idx = listOffset; idx < currentBots.size() && slot < CONTENT_SLOTS; idx++, slot++) {
            BotRecord bot = currentBots.get(idx);
            if (bot == null || bot.name == null) {
                continue;
            }
            boolean online = isOnline(bot.name);
            String status = online
                    ? Lang.tr("command.fabriccarbot.status_online").getString()
                    : Lang.tr("command.fabriccarbot.status_offline").getString();

            ItemStack stack = playerHead(bot.name, Lang.trf("carbot.gui.bot_entry", bot.name, status));
            stack.set(DataComponents.LORE, loreOf(
                    Lang.trf("carbot.gui.bot_entry", bot.name, status),
                    Lang.trf("carbot.gui.bot_pos",
                            String.format(Locale.ROOT, "%.2f %.2f %.2f", bot.x, bot.y, bot.z),
                            bot.dimension == null ? "" : bot.dimension,
                            bot.yaw, bot.pitch)));
            slots.get(slot).set(stack);
            slotToBotName.put(slot, bot.name);
        }
    }

    /** page 2：单假人操作子菜单（0=召唤 1=召回 2=脚本 3=删除 4=返回）。 */
    private void renderActionMenu() {
        ItemStack spawn = new ItemStack(Items.EMERALD);
        spawn.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.action_spawn"));

        ItemStack recall = new ItemStack(Items.REDSTONE);
        recall.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.action_recall"));

        ItemStack script = new ItemStack(Items.BOOK);
        script.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.action_script"));

        ItemStack remove = new ItemStack(Items.BARRIER);
        remove.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.action_remove"));

        ItemStack back = new ItemStack(Items.ARROW);
        back.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.back"));

        slots.get(0).set(spawn);
        slots.get(1).set(recall);
        slots.get(2).set(script);
        slots.get(3).set(remove);
        slots.get(4).set(back);
    }

    /** page 3：删除确认（0=确认删除 1=取消）。 */
    private void renderConfirmMenu() {
        String status = isOnline(selectedBotName)
                ? Lang.tr("command.fabriccarbot.status_online").getString()
                : Lang.tr("command.fabriccarbot.status_offline").getString();

        ItemStack confirm = new ItemStack(Items.EMERALD);
        confirm.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.confirm_delete"));
        confirm.set(DataComponents.LORE, loreOf(
                Lang.trf("carbot.gui.bot_entry", selectedBotName, status)));

        ItemStack cancel = new ItemStack(Items.REDSTONE);
        cancel.set(DataComponents.CUSTOM_NAME, Lang.tr("carbot.gui.cancel"));
        cancel.set(DataComponents.LORE, loreOf(
                Lang.trf("carbot.gui.bot_entry", selectedBotName, status)));

        slots.get(0).set(confirm);
        slots.get(1).set(cancel);
    }

    // ------------------------------------------------------------------ 数据

    private void reloadCurrentBots() {
        currentBots.clear();
        if (currentAlias.isEmpty()) {
            return;
        }
        List<BotRecord> bots = manager.getBotsByAlias(currentAlias);
        if (bots != null) {
            currentBots.addAll(bots);
        }
    }

    /** 按关键词过滤后的别名分组（别名命中或组内假人名命中即保留）。 */
    private List<Map.Entry<String, List<BotRecord>>> filteredGroups() {
        Map<String, List<BotRecord>> all = manager.getBotsGroupedByAlias();
        List<Map.Entry<String, List<BotRecord>>> entries = new ArrayList<>(all.entrySet());

        String keyword = searchKeyword == null ? "" : searchKeyword.trim().toLowerCase(Locale.ROOT);
        if (!keyword.isEmpty()) {
            entries.removeIf(entry -> !groupMatches(entry.getKey(), entry.getValue(), keyword));
        }
        return entries;
    }

    private boolean groupMatches(String key, List<BotRecord> bots, String keyword) {
        if (key != null && key.toLowerCase(Locale.ROOT).contains(keyword)) {
            return true;
        }
        if (bots == null) {
            return false;
        }
        for (BotRecord bot : bots) {
            if (bot != null && bot.name != null && bot.name.toLowerCase(Locale.ROOT).contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /** 取分组的原始大小写别名（管理器内部以小写为键）。 */
    private String displayAlias(String key, List<BotRecord> bots) {
        if (bots != null) {
            for (BotRecord bot : bots) {
                if (bot == null || bot.aliases == null) {
                    continue;
                }
                for (String alias : bot.aliases) {
                    if (alias != null && alias.equalsIgnoreCase(key)) {
                        return alias;
                    }
                }
            }
        }
        return key;
    }

    private int countOnline(List<BotRecord> bots) {
        int count = 0;
        if (bots == null) {
            return count;
        }
        for (BotRecord bot : bots) {
            if (bot != null && isOnline(bot.name)) {
                count++;
            }
        }
        return count;
    }

    private boolean isOnline(String botName) {
        if (botName == null || botName.isEmpty() || this.player.level() == null) {
            return false;
        }
        ServerPlayer online = this.player.level().getServer().getPlayerList().getPlayer(botName);
        return online != null && online.isAlive();
    }

    private static int clampOffset(int offset, int total) {
        if (offset <= 0 || total <= CONTENT_SLOTS) {
            return 0;
        }
        int maxOffset = ((total - 1) / CONTENT_SLOTS) * CONTENT_SLOTS;
        return Math.min(offset, maxOffset);
    }

    // ------------------------------------------------------------------ 物品构造

    private ItemStack playerHead(String profileName, Component name) {
        ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
        stack.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(profileName));
        // createUnresolved 会让原版给头颅追加灰字 component.profile.dynamic（中文“实时更新”），
        // 用 TOOLTIP_DISPLAY 把 PROFILE 组件的 tooltip 隐藏掉。
        stack.set(DataComponents.TOOLTIP_DISPLAY,
                TooltipDisplay.DEFAULT.withHidden(DataComponents.PROFILE, true));
        stack.set(DataComponents.CUSTOM_NAME, name);
        return stack;
    }

    private static ItemLore loreOf(Component... lines) {
        return new ItemLore(List.of(lines));
    }

    // ------------------------------------------------------------------ 防批量拿取

    private void snapshotSlots() {
        slotSnapshot.clear();
        for (int i = 0; i < slots.size(); i++) {
            ItemStack item = slots.get(i).getItem();
            if (!item.isEmpty()) {
                slotSnapshot.put(i, item.copy());
            }
        }
    }

    /** 相对上一状态被取走的物品总数。 */
    private int takenSinceSnapshot() {
        int taken = 0;
        for (Map.Entry<Integer, ItemStack> entry : slotSnapshot.entrySet()) {
            int index = entry.getKey();
            if (index < 0 || index >= slots.size()) {
                continue;
            }
            ItemStack original = entry.getValue();
            ItemStack current = slots.get(index).getItem();
            int diff = original.getCount() - current.getCount();
            if (diff > 0) {
                taken += diff;
            }
        }
        return taken;
    }

    /** 回滚到上一状态。 */
    private void restoreSnapshot() {
        for (int i = 0; i < slots.size(); i++) {
            if (slotSnapshot.containsKey(i)) {
                slots.get(i).set(slotSnapshot.get(i).copy());
            } else {
                slots.get(i).set(ItemStack.EMPTY);
            }
        }
    }

    /** 超过阈值则回滚并提示；返回 true 表示本次操作已被阻止。 */
    private boolean enforceTakeLimit(Player target) {
        if (takenSinceSnapshot() <= MAX_TAKE_PER_CLICK) {
            return false;
        }
        restoreSnapshot();
        target.sendSystemMessage(Lang.tr("command.fabriccarbot.too_many_items"));
        return true;
    }

    /** 批量拿取 / 快速合成类输入一律拦截。 */
    private static boolean isBulkInput(ContainerInput input) {
        return input == ContainerInput.PICKUP_ALL || input == ContainerInput.QUICK_CRAFT;
    }

    // ------------------------------------------------------------------ 点击分发

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        // 1) 批量拿取 / 快速合成：直接拦截并回滚
        if (isBulkInput(input)) {
            restoreSnapshot();
            player.sendSystemMessage(Lang.tr("command.fabriccarbot.too_many_items"));
            return;
        }

        // 2) 相对上一状态一次性取走超过 2 个物品：阻止并恢复上一状态
        if (enforceTakeLimit(player)) {
            return;
        }

        // 3) 正常分发（完全不调用 super.clicked，GUI 内物品不会被取走）
        dispatch(slotId, button, input, player);
    }

    private void dispatch(int slotId, int button, ContainerInput input, Player player) {
        if (slotId == SLOT_CLOSE) {
            this.player.closeContainer();
            return;
        }
        if (slotId == SLOT_SEARCH) {
            openSearch();
            return;
        }
        if (slotId == SLOT_REFRESH) {
            refresh(player);
            return;
        }
        if (slotId == SLOT_PREV) {
            previousPage(player);
            return;
        }
        if (slotId == SLOT_NEXT) {
            nextPage(player);
            return;
        }
        if (slotId == SLOT_GROUP_SPAWN) {
            if (page == PAGE_GROUP && !currentAlias.isEmpty()) {
                CarbotCommand.spawnBotGroup(this.player, currentAlias);
                rerenderGroupList();
            }
            return;
        }
        if (slotId == SLOT_GROUP_RECALL) {
            if (page == PAGE_GROUP && !currentAlias.isEmpty()) {
                CarbotCommand.killBotGroup(this.player, currentAlias);
                rerenderGroupList();
            }
            return;
        }
        if (slotId < 0 || slotId >= CONTENT_SLOTS) {
            return;
        }

        // 4) 内容槽（0-44）：右键且手持带名玩家头颅时，用该头颅替换被点击槽位的显示头
        if (button == 1 && tryReplaceHead(slotId, player)) {
            return;
        }

        switch (page) {
            case PAGE_MAIN -> clickMain(slotId);
            case PAGE_GROUP -> clickGroup(slotId);
            case PAGE_ACTIONS -> clickAction(slotId, player);
            case PAGE_CONFIRM -> clickConfirm(slotId, player);
            default -> {
            }
        }
    }

    /** 书与笔：打开免经验铁砧搜索菜单。 */
    private void openSearch() {
        this.player.closeContainer();
        this.player.sendSystemMessage(Lang.tr("command.fabriccarbot.gui_search_hint"));
        this.player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inv, pl) -> new AnvilSearchMenu(id, inv, this.player, manager),
                Lang.tr("carbot.gui.title_search_new")));
    }

    /** page 0：点击分组 -> 进入该组的假人列表（page 1）。 */
    private void clickMain(int slotId) {
        String alias = slotToAlias.get(slotId);
        if (alias == null) {
            return;
        }
        currentAlias = alias;
        reloadCurrentBots();
        listOffset = 0;
        page = PAGE_GROUP;
        render();
    }

    /** page 1：点击假人 -> 进入操作子菜单（page 2）。 */
    private void clickGroup(int slotId) {
        String botName = slotToBotName.get(slotId);
        if (botName == null) {
            return;
        }
        selectedBotName = botName;
        page = PAGE_ACTIONS;
        render();
    }

    /** page 2：0=召唤 1=召回 2=脚本 3=删除（-> page 3） 4=返回（-> page 1）。 */
    private void clickAction(int slotId, Player player) {
        switch (slotId) {
            case 0 -> {
                CarbotCommand.spawnBotOne(this.player, selectedBotName);
                render();
            }
            case 1 -> {
                CarbotCommand.killBotOne(this.player, selectedBotName);
                render();
            }
            case 2 -> {
                CarbotCommand.scriptRun(this.player, selectedBotName);
                render();
            }
            case 3 -> {
                page = PAGE_CONFIRM;
                render();
            }
            case 4 -> {
                page = PAGE_GROUP;
                render();
            }
            default -> {
            }
        }
    }

    /** page 3：0=确认删除 1=取消（-> page 1）。 */
    private void clickConfirm(int slotId, Player player) {
        if (slotId == 0) {
            confirmDelete();
        } else if (slotId == 1) {
            page = PAGE_GROUP;
            render();
        }
    }

    /**
     * 删除确认：CarbotCommand.removeBotByName 是「登记待确认 -> 确认后删除」的两段式接口，
     * GUI 自身已经提供确认页（page 3），因此先登记再确认，连续调用即可完成删除。
     */
    private void confirmDelete() {
        String botName = selectedBotName;
        if (botName == null || botName.isEmpty()) {
            page = PAGE_GROUP;
            render();
            return;
        }

        CarbotCommand.removeBotByName(this.player, botName);
        if (manager.getBotByName(botName) != null) {
            // 第一次只是登记待确认，第二次才会真正删除
            CarbotCommand.removeBotByName(this.player, botName);
        }

        selectedBotName = "";
        reloadCurrentBots();
        page = PAGE_GROUP;
        listOffset = clampOffset(listOffset, currentBots.size());
        render();
    }

    // ------------------------------------------------------------------ 手持头颅替换

    /**
     * 内容槽（0-22）手持头颅替换：
     * 玩家主手拿着带自定义名称的玩家头颅时，点击一个「本身就是头颅」的内容槽，
     * 就把该槽位显示成手持头颅的同款物品（含名称与纹理）。
     *
     * @return true 表示本次点击已被该逻辑消费（不再进入页面动作）
     */
    private boolean tryReplaceHead(int slotId, Player player) {
        ItemStack current = slots.get(slotId).getItem();
        if (current.isEmpty() || !current.is(Items.PLAYER_HEAD)) {
            return false;
        }

        ItemStack held = player.getMainHandItem();
        if (held == null || held.isEmpty() || !held.is(Items.PLAYER_HEAD)) {
            return false;
        }

        Component heldName = held.get(DataComponents.CUSTOM_NAME);
        String headName = heldName == null ? "" : heldName.getString();
        if (headName.isEmpty()) {
            return false;
        }

        ItemStack replacement = held.copy();
        replacement.setCount(1);
        slots.get(slotId).set(replacement);
        headOverrides.put(slotId, replacement.copy());
        overridesPage = page;
        // 替换后重置基线，避免防呆逻辑把这次替换当成"取走物品"
        snapshotSlots();
        broadcastChanges();
        player.sendSystemMessage(Lang.trf("carbot.gui.head_replaced", headName));
        return true;
    }

    // ------------------------------------------------------------------ 导航

    private void refresh(Player target) {
        if (page == PAGE_GROUP) {
            reloadCurrentBots();
        }
        listOffset = clampOffset(listOffset, page == PAGE_MAIN
                ? filteredGroups().size() : currentBots.size());
        render();
        target.sendSystemMessage(Lang.tr("command.fabriccarbot.refresh"));
    }

    /** 整组动作后只重绘，不额外发“已刷新”提示（命令本身已有反馈）。 */
    private void rerenderGroupList() {
        if (page == PAGE_GROUP) {
            reloadCurrentBots();
        }
        render();
    }

    private void previousPage(Player target) {
        switch (page) {
            case PAGE_MAIN -> {
                if (listOffset > 0) {
                    listOffset = Math.max(0, listOffset - CONTENT_SLOTS);
                    render();
                    target.sendSystemMessage(Lang.tr("command.fabriccarbot.page_prev"));
                }
            }
            case PAGE_GROUP -> {
                if (listOffset > 0) {
                    listOffset = Math.max(0, listOffset - CONTENT_SLOTS);
                    render();
                    target.sendSystemMessage(Lang.tr("command.fabriccarbot.page_prev"));
                } else {
                    // 组内第一页：回到主列表
                    page = PAGE_MAIN;
                    listOffset = 0;
                    render();
                }
            }
            case PAGE_ACTIONS, PAGE_CONFIRM -> {
                page = PAGE_GROUP;
                render();
            }
            default -> {
            }
        }
    }

    private void nextPage(Player target) {
        switch (page) {
            case PAGE_MAIN -> {
                int total = filteredGroups().size();
                if (listOffset + CONTENT_SLOTS < total) {
                    listOffset += CONTENT_SLOTS;
                    render();
                    target.sendSystemMessage(Lang.tr("command.fabriccarbot.page_next"));
                }
            }
            case PAGE_GROUP -> {
                if (listOffset + CONTENT_SLOTS < currentBots.size()) {
                    listOffset += CONTENT_SLOTS;
                    render();
                    target.sendSystemMessage(Lang.tr("command.fabriccarbot.page_next"));
                }
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ 覆盖

    /** 快速移动（Shift 点击）一律拒绝。 */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        enforceTakeLimit(player);
        return ItemStack.EMPTY;
    }

    /** 禁止批量拿取（双击收集同类物品）。 */
    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
