package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

/**
 * 原版音乐在放什么。
 *
 * <p>原版 BGM 是 {@code MusicManager} 挑的，没有"当前曲目"的公开字段，
 * 但 {@code getCurrentMusicTranslationKey()} 在没放歌时返回 null，
 * 放歌时给出 {@code music.overworld.sweden} 这样的短键，正好拿来找语言文件里的曲名。</p>
 */
public final class VanillaMusic {

    private VanillaMusic() {
    }

    /** 正在放的原版曲名；没在放返回 null。 */
    public static String title() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.getMusicManager() == null) return null;
            String key = mc.getMusicManager().getCurrentMusicTranslationKey();
            if (key == null || key.isBlank()) return null;
            String name = I18n.get(key);
            // 语言文件没这条、或者拿到的是 music/game/nightly 这种键：只留最后一段
            if (name == null || name.isBlank() || name.equals(key) || name.indexOf('/') >= 0) {
                int cut = Math.max(key.lastIndexOf('.'), key.lastIndexOf('/'));
                String tail = cut >= 0 ? key.substring(cut + 1) : key;
                tail = tail.replace('_', ' ').trim();
                name = tail.isEmpty() ? key : Character.toUpperCase(tail.charAt(0)) + tail.substring(1);
            }
            return name;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
