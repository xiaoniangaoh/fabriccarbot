package com.example.fabriccarbot.gui;

import com.example.fabriccarbot.FabricCarbot;
import com.example.fabriccarbot.data.BotManager;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.network.chat.Component;

/**
 * BotGui —— /carbot gui 的服务端菜单提供者。
 * MenuConstructor.createMenu(int containerId, Inventory inventory, Player player) → new BotMenu(...)
 * SimpleMenuProvider 构造顺序：(MenuConstructor, Component) —— 注意不是 (Supplier, Component)。
 * page 0 主列表 / page 1 组内列表 / page 2 操作子菜单 / page 3 删除确认，均由 BotMenu.page 路由。
 */
public class BotGui implements MenuProvider {

    private final ServerPlayer player;
    private final String alias;

    public BotGui(ServerPlayer player, String alias) {
        this.player = player;
        this.alias = alias;
    }

    public static MenuProvider openMain(ServerPlayer player) {
        return new BotGui(player, null);
    }

    public static MenuProvider openGroup(ServerPlayer player, String alias) {
        return new BotGui(player, alias);
    }

    @Override
    public Component getDisplayName() {
        return Lang.tr("carbot.gui.title_main");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new BotMenu(containerId, inventory, new SimpleContainer(54), this.player, 0, alias, FabricCarbot.botManager);
    }
}
