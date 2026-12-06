package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.sounds.SoundSource;

/**
 * 放本地音乐时把原版音乐让出来：停掉背景乐，并把「音乐」「唱片机」两档压到 20%。
 *
 * <p>只改内存里的音量选项，不动 options.txt——本地音乐一停（或关掉开关），
 * 立刻还原成玩家自己的设置。</p>
 */
public final class MusicDuck {

    private static final double DUCK = 0.2;

    private static boolean ducked;
    private static double savedMusic = -1;
    private static double savedRecords = -1;
    private static int ticker;

    private MusicDuck() {
    }

    public static void tick(Minecraft mc) {
        try {
            boolean want = enabled() && MusicPlayer.playing();
            if (want) {
                if (!ducked) {
                    savedMusic = volume(mc, SoundSource.MUSIC);
                    savedRecords = volume(mc, SoundSource.RECORDS);
                    ducked = true;
                }
                apply(mc, SoundSource.MUSIC, DUCK);
                apply(mc, SoundSource.RECORDS, DUCK);
                // 原版 BGM 每 20 tick 掐一次就够，别每帧都进 SoundManager
                if (++ticker % 20 == 0) {
                    mc.getMusicManager().stopPlaying();
                }
            } else if (ducked) {
                if (savedMusic >= 0) apply(mc, SoundSource.MUSIC, savedMusic);
                if (savedRecords >= 0) apply(mc, SoundSource.RECORDS, savedRecords);
                ducked = false;
                ticker = 0;
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean active() {
        return ducked;
    }

    private static boolean enabled() {
        try {
            return CompanionClientConfig.MUSIC_DUCK.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static double volume(Minecraft mc, SoundSource source) {
        try {
            return mc.options.getSoundSourceVolume(source);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void apply(Minecraft mc, SoundSource source, double v) {
        try {
            OptionInstance<Double> opt = mc.options.getSoundSourceOptionInstance(source);
            if (opt != null) opt.set(Math.max(0, Math.min(1, v)));
        } catch (Throwable ignored) {
        }
    }
}
