package com.example.fabriccarbot;

import carpet.CarpetServer;
import carpet.CarpetExtension;
import carpet.api.settings.SettingsManager;
import carpet.utils.Translations;
import com.example.fabriccarbot.command.CarbotCommand;
import com.example.fabriccarbot.data.BotManager;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class FabricCarbot implements ModInitializer, CarpetExtension {
    public static final String MOD_ID = "fabriccarbot";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static BotManager botManager;

    private static SettingsManager settingsManager;

    @Override
    public void onInitialize() {
        botManager = new BotManager();
        botManager.load();
        CarpetServer.manageExtension(this);
        LOGGER.info("FabricCarbot initialized");
    }

    @Override
    public void onServerLoaded(MinecraftServer server) {
        // Server loaded, data packs ready
    }

    @Override
    public void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext buildContext) {
        CarbotCommand.register(dispatcher, buildContext);
    }

    @Override
    public String version() {
        return "1.2.0";
    }

    @Override
    public SettingsManager extensionSettingsManager() {
        if (settingsManager == null) {
            settingsManager = new SettingsManager("1.2.0", "carbot", "FabricCarbot");
            settingsManager.parseSettingsClass(CarpetSettings.class);
        }
        return settingsManager;
    }

    @Override
    public Map<String, String> canHasTranslations(String language) {
        String path = String.format("assets/%s/lang/%s.json", MOD_ID, language);
        Map<String, String> result = loadLangFile(path);
        if (result.isEmpty() && !language.equals("en_us")) {
            result = loadLangFile(String.format("assets/%s/lang/en_us.json", MOD_ID));
        }
        return result;
    }

    private static Map<String, String> loadLangFile(String resourcePath) {
        try (InputStream is = FabricCarbot.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (is == null) return Collections.emptyMap();
            Gson gson = new Gson();
            return gson.fromJson(
                new InputStreamReader(is, StandardCharsets.UTF_8),
                new TypeToken<Map<String, String>>() {}.getType()
            );
        } catch (Exception e) {
            LOGGER.error("Failed to load lang file: {}", resourcePath, e);
            return Collections.emptyMap();
        }
    }
}