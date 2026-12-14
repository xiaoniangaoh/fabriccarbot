package com.example.fabriccarbot.gui;

import com.example.fabriccarbot.data.BotManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 搜索专用铁砧菜单：玩家在铁砧改名框输入关键词，点击结果槽确认。
 *
 * 关键点：
 *   1. 免经验：getCost() 恒为 0，mayPickup() 恒 true。
 *   2. 改名框只有在输入槽有物品时才可编辑，因此构造时预置一个占位物品。
 *   3. 确认动作在 clicked() 里拦截结果槽完成，不调用 super，
 *      因此不会真的给玩家任何物品（占位物品不会被取走/复制）。
 */
public class AnvilSearchMenu extends AnvilMenu {

    private final ServerPlayer player;
    private final BotManager manager;
    private String keyword = "";

    public AnvilSearchMenu(int containerId, Inventory inventory, ServerPlayer player, BotManager manager) {
        super(containerId, inventory);
        this.player = player;
        this.manager = manager;
        // 占位物品：让客户端的改名输入框变为可编辑状态。
        // 客户端的 AnvilScreen.slotChanged 会无条件把输入槽物品的 hover name 写进改名框，
        // 因此这里必须给占位物品一个空的 CUSTOM_NAME，否则改名框会被预填成「纸」。
        ItemStack placeholder = new ItemStack(Items.PAPER);
        placeholder.set(DataComponents.CUSTOM_NAME, Component.empty());
        this.getSlot(INPUT_SLOT).set(placeholder);
    }

    @Override
    public boolean setItemName(String name) {
        boolean result = super.setItemName(name);
        this.keyword = name == null ? "" : name;
        return result;
    }

    @Override
    public int getCost() {
        return 0; // 免经验
    }

    @Override
    protected boolean mayPickup(Player p, boolean hasStack) {
        return true;
    }

    /**
     * 点击结果槽（用键盘回车确认改名后，再点结果槽）即视为确认搜索。
     * 这里不调用 super，所以既不会给物品，也不会有经验结算。
     */
    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player clicker) {
        if (slotId == RESULT_SLOT) {
            confirmSearch();
            return;
        }
        super.clicked(slotId, button, input, clicker);
    }

    private void confirmSearch() {
        String kw = keyword == null ? "" : keyword.trim();
        this.player.closeContainer();
        if (kw.isEmpty()) {
            this.player.sendSystemMessage(Lang.tr("command.fabriccarbot.gui_search_prompt"));
            return;
        }
        this.player.openMenu(new SimpleMenuProvider(
                (id, inv, pl) -> {
                    BotMenu menu = new BotMenu(id, inv, new SimpleContainer(54), this.player, 0, null, manager);
                    menu.setSearchKeyword(kw);
                    return menu;
                },
                Lang.trf("carbot.gui.title_search", kw)));
    }
}
