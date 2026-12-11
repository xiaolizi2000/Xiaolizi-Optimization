package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 标题屏右上角时钟：第一行年月日，第二行时分秒。 */
public final class TitleClock {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private TitleClock() {
    }

    /** 日期格式跟随模组当前语言，避免英文界面里仍出现「年/月/日」。 */
    private static DateTimeFormatter dateFormat() {
        return switch (I18n.code()) {
            case "zh_cn", "zh_tw", "zh_hk", "ja_jp" -> DateTimeFormatter.ofPattern("yyyy年MM月dd日");
            case "ko_kr" -> DateTimeFormatter.ofPattern("yyyy년 MM월 dd일");
            case "ru_ru" -> DateTimeFormatter.ofPattern("dd.MM.yyyy");
            default -> DateTimeFormatter.ofPattern("yyyy-MM-dd");
        };
    }

    public static void render(GuiGraphicsExtractor g, Screen screen) {
        Font font = Minecraft.getInstance().font;
        LocalDateTime now = LocalDateTime.now();
        String date = dateFormat().format(now);
        String time = TIME.format(now);

        int pad = 5;
        int line = font.lineHeight + 1;
        int textWidth = Math.max(font.width(date), font.width(time));
        int w = textWidth + pad * 2;
        int h = line * 2 + pad * 2 - 1;
        int x = Math.max(4, screen.width - w - 10);
        int y = 8;

        Paint.roundRect(g, x, y, w, h, 6, Paint.withAlpha(0x0A1412, 0xC8));
        Paint.stroke(g, x, y, w, h, 6, Paint.withAlpha(Theme.APPLE_GREEN, 0x55));
        g.text(font, date, x + pad, y + pad, 0xFFFFFFFF, false);
        g.text(font, time, x + pad, y + pad + line, 0xFF8BEA9E, false);
    }
}
