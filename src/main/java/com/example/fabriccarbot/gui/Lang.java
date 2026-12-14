package com.example.fabriccarbot.gui;

import carpet.utils.Translations;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Locale;

/**
 * 服务端优先解析：跟随 /carpet language 切换语言。
 * 若服务端没有该 key，回退到客户端 Component.translatable，保持可翻译。
 */
public final class Lang {
    private Lang() {}

    public static MutableComponent tr(String key) {
        if (Translations.hasTranslation(key)) {
            return Component.literal(Translations.tr(key));
        }
        return Component.translatable(key);
    }

    public static MutableComponent trf(String key, Object... args) {
        if (Translations.hasTranslation(key)) {
            return Component.literal(String.format(Locale.ROOT, Translations.tr(key), args));
        }
        return Component.translatable(key, args);
    }
}
