package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Xiaolizi's Companion —— Xiaolizi's Launcher 的游戏内伴侣。
 *
 * <p>三件事：主菜单角标、F9 启动器信息面板、{@code /xl} 客户端命令。
 * 数据全部来自本机启动器档案（launcher.properties 与 {@code ~/.xiaolizi/play-stats.properties}），
 * 不联网、不上传、不改存档。</p>
 */
@Mod(value = XiaoliziCompanion.MODID, dist = Dist.CLIENT)
public final class XiaoliziCompanion {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");
    private static boolean durSelfTest;
    private boolean expeditionTickWarned;

    public static final String MODID = "xiaolizicompanion";
    public static final String NAME = "Xiaolizi's Companion";
    public static final String VERSION = "1.4.1";

    private static KeyMapping panelKey;
    private static KeyMapping settingsKey;
    private static KeyMapping lanKey;
    private static KeyMapping creditsKey;
    private static KeyMapping toolboxKey;
    private static KeyMapping musicKey;
    private static KeyMapping musicNextKey;
    /** 连锁挖掘的开关键（反引号 `）。 */
    private static KeyMapping chainKey;
    private static KeyMapping materialSelectKey;
    private static KeyMapping mapKey;
    /** 聊天记录：J 打开，和聊天栏右上角的「聊天记录」按钮等价。 */
    private static KeyMapping chatLogKey;
    private static KeyMapping copyCoordsKey;
    private static KeyMapping stackKey;
    private static KeyMapping blinkKey;
    private static KeyMapping browserKey;
    private static KeyMapping studioKey;
    /** 游戏内下载器：O 打开，后台继续。 */
    private static KeyMapping downloadKey;
    /** 录像：世界里按 R 开始/停止，空闲时按 R 打开录像列表。 */
    private static KeyMapping replayKey;
    /** 客户端自己记一份连锁状态，只为了提示文字；真正的判定在服务端。 */
    private static boolean chainClientOn;
    /** 按键绑定里属于本模组自己的分组，不再塞进「杂项 / 其它」。 */
    private static KeyMapping.Category keyCategory;
    private static boolean musicLoaded;
    private static boolean mapLoadAttempted;
    private static boolean browserTested;
    private static boolean studioTested;
    private static boolean downloadTested;
    /** 录像自检：进世界 5 秒后开录，8 秒后自动保存并打开列表。 */
    private static int replayTestTicks = -1;
    private static boolean replayTestStarted;
    /** 本次进世界是否已经自动开过播，退出世界后归零。 */
    private static boolean autoPlayedInWorld;
    /** 是否正处在原版制作人员名单（《Alpha（credits）》）里，本地音乐要让位。 */
    private static boolean creditsHold;
    /** 每帧由 ScreenEvent.Render 顺手记下：当前屏幕是不是制作人员名单。 */
    private static boolean creditsScreenNow;    /** 这一局游戏是不是已经在标题屏续过上次的进度。 */
    private static boolean resumedAtTitle;
    /** 长按快进/快退：按住了多少 tick、下一次跳的钟点。 */
    private static int seekHoldTicks;
    private static long seekNextAt;
    /** 上一次画面里画界面的时间：拿它判断现在是不是开着界面（世界里没界面就不会刷新）。 */
    private static volatile long screenRenderAt;
    private static volatile boolean seekScreenOk;
    /** 经验值数字这一层是不是正被我们抬高着。 */
    private static boolean expLevelShifted;
    private static double lastGamma = -999;
    private static long sessionStartMillis = System.currentTimeMillis();
    private static net.minecraft.client.gui.screens.Screen lastScreen;
    private static long lastScreenLog;

    public XiaoliziCompanion(IEventBus modBus, ModContainer container) {
        try {
        CompanionConfig.load();
        // NeoForge 模组配置：主题在「视频」页里
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, CompanionClientConfig.SPEC);
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                net.neoforged.neoforge.client.gui.ConfigurationScreen::new);
        // 优化内核（原 OptimizeCore）已并进本模组，这里点一下火
        try {
            com.optimizecore.OptimizeCore.init(modBus);
        } catch (Throwable t) {
            System.out.println("[xl] 优化内核启动失败: " + t);
        }
        // 按键绑定里单独一组「Xiaolizi's Companion」，不再混在杂项里
        try {
            keyCategory = KeyMapping.Category.register(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "keys"));
        } catch (Throwable t) {
            LOG.warn("[xl-keys] 分组注册失败，退回杂项: " + t);
            keyCategory = KeyMapping.Category.MISC;
        }
        // 只占 F7~F10、F12：F1 隐藏界面、F2 截图、F3 调试、F4 旁观特效、F5 视角、F6 调试选项、
        // F11 全屏全是原版的，一个都不碰；致谢名单默认不占键，从面板/设置里进
        panelKey = new KeyMapping("key.xiaolizicompanion.panel", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F9, keyCategory);
        settingsKey = new KeyMapping("key.xiaolizicompanion.settings", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F10, keyCategory);
        lanKey = new KeyMapping("key.xiaolizicompanion.lan", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F8, keyCategory);
        creditsKey = new KeyMapping("key.xiaolizicompanion.credits", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), keyCategory);
        toolboxKey = new KeyMapping("key.xiaolizicompanion.toolbox", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F7, keyCategory);
        musicKey = new KeyMapping("key.xiaolizicompanion.music", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_END, keyCategory);
        // 切歌走小键盘 1-9 / 0 / . / 方向键，不再额外占一个功能键
        musicNextKey = new KeyMapping("key.xiaolizicompanion.musicnext", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), keyCategory);
        // 连锁挖掘：反引号 ` 切换（挖的时候才生效，默认不占别的键）
        chainKey = new KeyMapping("key.xiaolizicompanion.chain", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_GRAVE, keyCategory);
        materialSelectKey = new KeyMapping("key.xiaolizicompanion.material_select", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G, keyCategory);
        mapKey = new KeyMapping("key.xiaolizicompanion.map", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_M, keyCategory);
        chatLogKey = new KeyMapping("key.xiaolizicompanion.chatlog", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_J, keyCategory);
        copyCoordsKey = new KeyMapping("key.xiaolizicompanion.copycoords", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_K, keyCategory);
        stackKey = new KeyMapping("key.xiaolizicompanion.stack", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_P, keyCategory);
        studioKey = new KeyMapping("key.xiaolizicompanion.studio", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_N, keyCategory);
        downloadKey = new KeyMapping("key.xiaolizicompanion.download", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_O, keyCategory);
        // 指南里写的就是 B；之前只建了字段没注册，导致 B 打不开浏览器。
        browserKey = new KeyMapping("key.xiaolizicompanion.browser", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_B, keyCategory);
        replayKey = new KeyMapping("key.xiaolizicompanion.replay", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_R, keyCategory);
        modBus.addListener(this::onRegisterKeys);
        modBus.addListener(ThirstSystem::register);
        // 尸体：独立实体 + 自建静态模型，不受 Fresh Move / Fresh Animations 驱动
        CorpseSystem.register(modBus);
        // 堆叠上限提高 + 武器装备可叠 + 爆掉自动换新
        GearStackSystem.register(modBus);
        modBus.addListener(CorpseRenderer::register);
        modBus.addListener(PlayerAnimationClient::addLayers);
        NeoForge.EVENT_BUS.addListener(ChainMiner::onBreak);
        NeoForge.EVENT_BUS.addListener(ThirstSystem::tick);
        NeoForge.EVENT_BUS.addListener(ThirstSystem::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(ThirstSystem::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(ThirstSystem::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(this::onRegisterServerCommands);
        NeoForge.EVENT_BUS.addListener(QolExtras::onDeath);
        NeoForge.EVENT_BUS.addListener(QolExtras::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onScreenRenderPre);
        NeoForge.EVENT_BUS.addListener(this::onScreenRender);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onScreenKey);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onWorldKey);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onAttack);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onClientTick);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onScreenClick);
        NeoForge.EVENT_BUS.addListener(InputFeedback::onWorldClick);
        NeoForge.EVENT_BUS.addListener(this::onScreenKey);
        NeoForge.EVENT_BUS.addListener(this::onInputKey);
        NeoForge.EVENT_BUS.addListener(this::onScreenClick);
        NeoForge.EVENT_BUS.addListener(this::onScreenDrag);
        NeoForge.EVENT_BUS.addListener(this::onScreenRelease);
        NeoForge.EVENT_BUS.addListener(this::onScreenInit);
        NeoForge.EVENT_BUS.addListener(this::onRenderGui);
        NeoForge.EVENT_BUS.addListener(this::onGuiLayerPre);
        NeoForge.EVENT_BUS.addListener(this::onGuiLayerPost);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onRegisterClientCommands);
        NeoForge.EVENT_BUS.addListener(this::onClientChat);
        NeoForge.EVENT_BUS.addListener(ChatArchive::onClientTick);
        NeoForge.EVENT_BUS.addListener(ChatArchive::onLogin);
        NeoForge.EVENT_BUS.addListener(ChatArchive::onLogout);
        // 进游戏第一声淡入、退出游戏淡出
        NeoForge.EVENT_BUS.addListener(this::onClientLoggingIn);
        NeoForge.EVENT_BUS.addListener(this::onClientStopping);
        MusicPlayer.requestFadeIn(3.0f, 0L);
        } catch (Throwable t) {
            System.out.println("[xl-init] 构造失败: " + t);
            t.printStackTrace(System.out);
            throw t;
        }
    }

    /** 进世界：如果这时候才起播（自动播放），从静音升上来。 */
    private void onClientLoggingIn(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        MusicPlayer.requestFadeIn(3.0f);
    }

    /** 退出游戏：界面线程已经不 tick 了，这里自己把音量压到 0 再关音频线。 */
    private void onClientStopping(net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent event) {
        MusicPlayer.fadeOutAndStop(3000L);
    }

    /** 本次游戏会话已运行秒数。 */
    public static long sessionSeconds() {
        return Math.max(0L, (System.currentTimeMillis() - sessionStartMillis) / 1000L);
    }

    public static KeyMapping panelKey() {
        return panelKey;
    }

    // ------------------------------------------------------------ 键位不打架

    private static java.lang.reflect.Field keyField;
    private static boolean keysNormalized;

    private static boolean isOurs(KeyMapping m) {
        return m != null && (m == panelKey || m == settingsKey || m == lanKey
                || m == creditsKey || m == toolboxKey || m == musicKey || m == musicNextKey
                || m == chainKey || m == chatLogKey || m == studioKey || m == copyCoordsKey
                || m == stackKey || m == blinkKey || m == browserKey || m == downloadKey);
    }

    /** 读 KeyMapping 里那个 protected 的 key 字段（拿不到就返回 -1）。 */
    private static int keyCode(KeyMapping m) {
        try {
            if (keyField == null) {
                keyField = KeyMapping.class.getDeclaredField("key");
                keyField.setAccessible(true);
            }
            Object k = keyField.get(m);
            if (k instanceof com.mojang.blaze3d.platform.InputConstants.Key ik) return ik.getValue();
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static void setKeyCode(KeyMapping m, int code) {
        try {
            m.setKey(InputConstants.Type.KEYBOARD.getOrCreate(code));
        } catch (Throwable ignored) {
        }
    }

    /** 方向键左右 + 小键盘 4/6（SDL 扫描码）：这几个键专门留给“长按快进/快退”。 */
    private static boolean isSeekKey(int code) {
        return code == 79 || code == 80 || code == 92 || code == 94;
    }

    /**
     * 开局检查一遍：本模组的键只要跟别人（原版、别的模组、或者我们自己两个键）撞了，
     * 就把这七个键按默认表整体重排，只躲开已经被人占掉的键；首选 F6~F10 + F12，
     * 都被占了才退到别的空档，实在没有就置空让人自己绑。改完直接存 options.txt。
     */
    private static void normalizeKeys(Minecraft mc) {
        if (keysNormalized) return;
        KeyMapping[] all;
        try {
            all = mc.options.keyMappings;
        } catch (Throwable t) {
            return;
        }
        if (all == null || all.length == 0) return;
        keysNormalized = true;
        boolean conflict = false;
        for (KeyMapping m : all) {
            if (!isOurs(m)) continue;
            int c = keyCode(m);
            StringBuilder hit = new StringBuilder();
            if (c > 0) {
                for (KeyMapping o : all) {
                    if (o != m && keyCode(o) == c) {
                        hit.append('[').append(o.getName()).append(']');
                        conflict = true;
                    }
                }
            }
            LOG.info("[xl-keys] " + m.getName() + " code=" + c + " 撞=" + hit);
        }
        LOG.info("[xl-keys] 冲突=" + conflict + " 映射数=" + all.length);
        // 左右方向键（含小键盘 4/6）留给长按快进/快退：被“下一首”占着就让出来
        try {
            if (musicNextKey != null && isSeekKey(keyCode(musicNextKey))) {
                setKeyCode(musicNextKey, InputConstants.UNKNOWN.getValue());
                LOG.info("[xl-keys] 下一首占用了方向键，已让出给长按快进/快退");
                mc.options.save();
            }
        } catch (Throwable ignored) {
        }
        if (!conflict) return;

        KeyMapping[] order = {settingsKey, panelKey, lanKey, toolboxKey};
        int[] defs = {InputConstants.KEY_F10, InputConstants.KEY_F9,
                InputConstants.KEY_F8, InputConstants.KEY_F7};
        int[] pool = {InputConstants.KEY_F12, InputConstants.KEY_F10, InputConstants.KEY_F9,
                InputConstants.KEY_F8, InputConstants.KEY_F7};
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (KeyMapping o : all) {
            if (isOurs(o)) continue;
            int c = keyCode(o);
            if (c > 0) taken.add(c);
        }
        for (int i = 0; i < order.length; i++) {
            KeyMapping m = order[i];
            if (m == null) continue;
            int pick = -1;
            if (!taken.contains(defs[i])) {
                pick = defs[i];
            } else {
                for (int cand : pool) {
                    if (!taken.contains(cand)) {
                        pick = cand;
                        break;
                    }
                }
            }
            if (pick > 0) {
                setKeyCode(m, pick);
                taken.add(pick);
            } else {
                setKeyCode(m, InputConstants.UNKNOWN.getValue());
            }
        }
        // 下一首、致谢名单本来就不占功能键，冲突时直接置空，让人自己决定
        if (musicNextKey != null) setKeyCode(musicNextKey, InputConstants.UNKNOWN.getValue());
        if (creditsKey != null) setKeyCode(creditsKey, InputConstants.UNKNOWN.getValue());
        try {
            mc.options.save();
        } catch (Throwable ignored) {
        }
        LOG.info("[xl-keys] 检测到键位冲突，已按默认表重排并存盘");
    }

    /** ` 键：切换连锁挖掘。判定在服务端，这边发一条隐藏命令告诉它，同时弹个动作栏提示。 */
    private static void toggleChain(Minecraft mc) {
        if (!CompanionConfig.chainEnabled()) {
            try {
                if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("连锁挖掘已在设置中关闭"));
            } catch (Throwable ignored) {
            }
            return;
        }
        chainClientOn = !chainClientOn;
        LOG.info("[xl-chain] 按键切换 → " + (chainClientOn ? "开" : "关"));
        try {
            if (mc.getConnection() != null) mc.getConnection().sendCommand("xlchain " + (chainClientOn ? "on" : "off"));
        } catch (Throwable ignored) {
        }
        try {
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.literal(chainClientOn
                        ? "连锁挖掘：开（最多 " + CompanionConfig.chainLimit() + " 块）"
                        : "连锁挖掘：关"));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 服务端注册 /xlchain on|off：只给客户端按键用，执行后不回话，聊天栏不会刷屏。 */
    private void onRegisterServerCommands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        try {
            event.getDispatcher().register(Commands.literal("xlchain")
                    .then(Commands.literal("on").executes(ctx -> {
                        ChainMiner.set(ctx.getSource().getPlayer(), true);
                        return 1;
                    }))
                    .then(Commands.literal("off").executes(ctx -> {
                        ChainMiner.set(ctx.getSource().getPlayer(), false);
                        return 1;
                    }))
                    .then(Commands.literal("toggle").executes(ctx -> {
                        ChainMiner.toggle(ctx.getSource().getPlayer());
                        return 1;
                    })));
        } catch (Throwable ignored) {
        }
    }

    /**
     * 长按 ← / →（含小键盘 4 / 6）快退、快进自定义音乐。
     * 只在有界面的时候生效（标题屏、暂停菜单、模组面板），世界里走路不会误触；
     * 按住约 0.35 秒才算长按，之后快进每 0.14 秒跳 2 秒，快退每 0.45 秒退 3 秒。
     */
    private static void tickSeekHold(Minecraft mc) {
        if (!MusicPlayer.playing()) { seekHoldTicks = 0; return; }
        // 只在开着界面（标题屏 / 暂停菜单 / 模组面板）时算，世界里走路不会误触
        if (!seekScreenOk || System.currentTimeMillis() - screenRenderAt > 200) { seekHoldTicks = 0; return; }
        boolean left = InputConstants.isKeyDown(80) || InputConstants.isKeyDown(92);
        boolean right = InputConstants.isKeyDown(79) || InputConstants.isKeyDown(94);
        if (left == right) { seekHoldTicks = 0; return; }
        if (++seekHoldTicks < 7) return;
        long now = System.currentTimeMillis();
        if (now < seekNextAt) return;
        if (right) {
            seekNextAt = now + 140;
            MusicPlayer.fastForward(2.0);
        } else {
            seekNextAt = now + 450;
            MusicPlayer.rewind(3.0);
        }
    }

    private void onRegisterKeys(RegisterKeyMappingsEvent event) {
        // NeoForge 自己维护一份"模组分组"列表，得在这里报一次；组名走 lang 的 key.category.xiaolizicompanion.keys
        try {
            if (keyCategory != null && keyCategory != KeyMapping.Category.MISC) {
                event.registerCategory(keyCategory);
            }
        } catch (Throwable ignored) {
        }
        if (panelKey != null) event.register(panelKey);
        if (settingsKey != null) event.register(settingsKey);
        if (lanKey != null) event.register(lanKey);
        if (toolboxKey != null) event.register(toolboxKey);
        if (creditsKey != null) event.register(creditsKey);
        if (musicKey != null) event.register(musicKey);
        if (musicNextKey != null) event.register(musicNextKey);
        if (chainKey != null) event.register(chainKey);
        if (materialSelectKey != null) event.register(materialSelectKey);
        if (mapKey != null) event.register(mapKey);
        if (chatLogKey != null) event.register(chatLogKey);
        if (copyCoordsKey != null) event.register(copyCoordsKey);
        if (stackKey != null) event.register(stackKey);
        if (blinkKey != null) event.register(blinkKey);
        if (browserKey != null) event.register(browserKey);
        if (studioKey != null) event.register(studioKey);
        if (downloadKey != null) event.register(downloadKey);
    }

    /** 工作台界面里"合成箭头"正下方那枚拆解按钮（跟着面板真实坐标走，配方书展开也不会跑偏）。 */
    private static int[] craftSalvageRect(net.minecraft.client.gui.screens.Screen sc) {
        int left = sc.width / 2 - 88;
        int top = sc.height / 2 - 83;
        try {
            Class<?> c = Class.forName("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen");
            var fl = c.getDeclaredField("leftPos");
            var ft = c.getDeclaredField("topPos");
            fl.setAccessible(true);
            ft.setAccessible(true);
            left = fl.getInt(sc);
            top = ft.getInt(sc);
        } catch (Throwable ignored) {
        }
        return new int[]{left + 87, top + 51, 36, 15};
    }

    /** 3×3 合成格里有没有能拆的工具。 */
    private static boolean craftGridHasTool() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return false;
            var menu = mc.player.containerMenu;
            for (int i = 1; i <= 9; i++) {
                var s = menu.getSlot(i).getItem();
                if (!s.isEmpty() && s.isDamageableItem() && SalvageRules.canSalvage(s)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void drawCraftSalvage(net.minecraft.client.gui.GuiGraphicsExtractor g,
                                         net.minecraft.client.gui.screens.Screen sc,
                                         int mouseX, int mouseY) {
        try {
            int[] r = craftSalvageRect(sc);
            boolean hover = mouseX >= r[0] && mouseX <= r[0] + r[2]
                    && mouseY >= r[1] && mouseY <= r[1] + r[3];
            boolean ready = craftGridHasTool();
            int accent = LauncherInfo.accentColor();

            int body = ready ? (hover ? 0xF01FC97A : 0xC81FC97A) : 0xC81E2A25;
            Paint.roundRect(g, r[0], r[1], r[2], r[3], 7, body);
            Paint.stroke(g, r[0], r[1], r[2], r[3], 7,
                    Paint.withAlpha(ready ? accent : 0xFFFFFF, ready ? 220 : 26));

            String label = "拆解";
            var font = Minecraft.getInstance().font;
            int col = ready ? (hover ? 0xFF07130D : 0xFF08120C) : 0xFF7F948F;
            g.text(font, label, r[0] + (r[2] - font.width(label)) / 2, r[1] + 4, col, false);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 一键拆解：把合成格里的工具按耐久折成材料，满耐久给整份，快坏了给 1 个。
     */
    private static void oneClickCraftSalvage() {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component
                    .literal("拆解仅限单人存档"));
            return;
        }
        var uuid = mc.player.getUUID();

        // 先在客户端算出结果，用来给一句即时反馈
        String preview = null;
        String previewName = null;
        try {
            var menu = mc.player.containerMenu;
            for (int i = 1; i <= 9; i++) {
                var s = menu.getSlot(i).getItem();
                if (s.isEmpty() || !s.isDamageableItem() || !SalvageRules.canSalvage(s)) continue;
                StringBuilder sb = new StringBuilder();
                for (SalvageRules.Out o : SalvageRules.salvageByDurability(s)) {
                    if (sb.length() > 0) sb.append(" + ");
                    sb.append(new net.minecraft.world.item.ItemStack(o.item()).getHoverName().getString())
                            .append(" ×").append(o.count());
                }
                previewName = s.getHoverName().getString();
                preview = sb.length() > 0 ? sb.toString() : null;
                break;
            }
        } catch (Throwable ignored) {
        }

        server.execute(() -> {
            var sp = server.getPlayerList().getPlayers().stream()
                    .filter(p -> p.getUUID().equals(uuid)).findFirst().orElse(null);
            if (sp == null) return;
            var menu = sp.containerMenu;
            int slot = -1;
            net.minecraft.world.item.ItemStack target = null;
            for (int i = 1; i <= 9; i++) {
                var s = menu.getSlot(i).getItem();
                if (!s.isEmpty() && s.isDamageableItem() && SalvageRules.canSalvage(s)) {
                    slot = i;
                    target = s.copy();
                    break;
                }
            }
            if (slot < 0) return;

            var outs = SalvageRules.salvageByDurability(target);
            var inv = sp.getInventory();
            menu.getSlot(slot).set(net.minecraft.world.item.ItemStack.EMPTY);
            StringBuilder log = new StringBuilder("[xl-craft-salvage] ")
                    .append(net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(target.getItem()).toString())
                    .append(" dur=").append(Math.round(SalvageRules.durabilityFraction(target) * 100)).append("% -> ");
            for (SalvageRules.Out o : outs) {
                int before = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i).getItem() == o.item()) before += inv.getItem(i).getCount();
                }
                var add = new net.minecraft.world.item.ItemStack(o.item(), o.count());
                if (!inv.add(add)) sp.drop(add, false, null);
                int after = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i).getItem() == o.item()) after += inv.getItem(i).getCount();
                }
                log.append(o.item()).append(" +").append(after - before).append(" ");
            }
            LOG.info(log.toString());
            inv.setChanged();
            menu.broadcastChanges();
            sp.inventoryMenu.broadcastChanges();
        });

        if (preview != null) {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component
                    .literal("拆解 " + previewName + " → " + preview));
        } else {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component
                    .literal("合成格内无工具"));
        }
    }

    private void onScreenClick(ScreenEvent.MouseButtonPressed.Pre event) {
        try {
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            if (event.getButton() == 1 && BackButton.ours(sc)
                    && BackButton.click(sc, event.getMouseX(), event.getMouseY())) {
                event.setCanceled(true);
                return;
            }
            if (sc instanceof net.minecraft.client.gui.screens.ChatScreen) {
                if (event.getButton() == 0
                        && ImeCandidates.click(event.getMouseX(), event.getMouseY())) {
                    event.setCanceled(true);
                    return;
                }
                if (event.getButton() == 1 && CommandHints.click(event.getMouseX(), event.getMouseY())) {
                    event.setCanceled(true);
                }
                return;
            }
            if (sc instanceof net.minecraft.client.gui.screens.TitleScreen) {
                if (event.getButton() == 1 && ModuleDock.click(sc, event.getMouseX(), event.getMouseY())) {
                    event.setCanceled(true);
                    return;
                }
                // 音量按钮和向上弹出的滑块要优先吃掉点击
                if (event.getButton() == 1
                        && MusicHud.volumeClick(event.getMouseX(), event.getMouseY())) {
                    event.setCanceled(true);
                    return;
                }
                // 先看是不是要拖歌词：歌词可能正好压在按钮上
                if (event.getButton() == 1
                        && MusicHud.lyricDragStart(event.getMouseX(), event.getMouseY())) {
                    event.setCanceled(true);
                    return;
                }
                // 卡片上的「音乐文件夹」、扁平条上的走带键 / 歌词 / 文件夹
                if (event.getButton() != 1) return;
                int act = MusicHud.hitTitleAction(event.getMouseX(), event.getMouseY());
                if (act == MusicHud.ACT_NONE) return;
                event.setCanceled(true);
                switch (act) {
                    case MusicHud.ACT_PREV -> MusicPlayer.previous();
                    case MusicHud.ACT_TOGGLE -> MusicPlayer.toggle();
                    case MusicHud.ACT_NEXT -> MusicPlayer.next();
                    case MusicHud.ACT_LYRICS -> Minecraft.getInstance().setScreenAndShow(new LyricsScreen(sc));
                    case MusicHud.ACT_FOLDER -> Minecraft.getInstance().setScreenAndShow(
                            new FileBrowserScreen(sc, MusicPlayer.folder()));
                    case MusicHud.ACT_CARD -> MusicHud.reopenCard();
                    default -> {
                    }
                }
                return;
            }
            if (!(sc instanceof net.minecraft.client.gui.screens.inventory.CraftingScreen)) return;
            if (event.getButton() != 1) return;
            int[] r = craftSalvageRect(sc);
            int mx = (int) event.getMouseX();
            int my = (int) event.getMouseY();
            if (mx >= r[0] && mx <= r[0] + r[2] && my >= r[1] && my <= r[1] + r[3]) {
                event.setCanceled(true);
                oneClickCraftSalvage();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 标题屏：按住歌词拖着走，松手写进配置。 */
    private void onScreenDrag(ScreenEvent.MouseDragged.Pre event) {
        try {
            if (MusicHud.volumeDragging()) {
                net.minecraft.client.gui.screens.Screen sc = event.getScreen();
                if (sc instanceof net.minecraft.client.gui.screens.TitleScreen) {
                    MusicHud.volumeDrag(event.getMouseX(), event.getMouseY());
                    event.setCanceled(true);
                    return;
                }
            }
            if (!MusicHud.dragging()) return;
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            if (!(sc instanceof net.minecraft.client.gui.screens.TitleScreen)) return;
            MusicHud.lyricDrag(event.getMouseX(), event.getMouseY(), sc.width, sc.height);
            event.setCanceled(true);
        } catch (Throwable ignored) {
        }
    }

    private void onScreenRelease(ScreenEvent.MouseButtonReleased.Pre event) {
        try {
            if (MusicHud.volumeDragging()) {
                MusicHud.volumeDragEnd();
                event.setCanceled(true);
                return;
            }
            if (!MusicHud.dragging()) return;
            MusicHud.lyricDragEnd();
            event.setCanceled(true);
        } catch (Throwable ignored) {
        }
    }

    /** 仅处理显式前缀的词典输入；英文斜杠指令和普通聊天继续交给原版。 */
    private void onClientChat(net.neoforged.neoforge.client.event.ClientChatEvent event) {
        // 聊天里以 # 开头：交给 AI，绝不发到服务器
        if (AiChat.handle(event.getMessage())) {
            event.setCanceled(true);
            return;
        }
        if (ChineseCommands.handle(event.getMessage())) {
            event.setCanceled(true);
        }
    }

    private void onRenderGui(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        try {
            Minecraft mc = Minecraft.getInstance();
            // F1：原版把所有 HUD 收走，只留一句桌面歌词
            if (mc.gui != null && mc.gui.hud != null && mc.gui.hud.isHidden()) {
                MusicHud.renderDesktopOnly(event.getGuiGraphics(), mc);
                return;
            }
            HudOverlay.render(event.getGuiGraphics(), Minecraft.getInstance());
            ReplayRecorder.renderHud(event.getGuiGraphics(), Minecraft.getInstance());
            if (Minecraft.getInstance().gui.screen() == null) {
                try {
                    if (CompanionConfig.thirstHudEnabled()) {
                        ThirstSystem.renderHud(event.getGuiGraphics(), Minecraft.getInstance());
                    }
                    if (CompanionConfig.minimapEnabled()) {
                        XiaoliziMap.renderMinimap(event.getGuiGraphics(), Minecraft.getInstance());
                    }
                    if (CompanionConfig.navHudEnabled()) {
                        NavHud.render(event.getGuiGraphics(), Minecraft.getInstance());
                    }
                } catch (Throwable t) {
                    LOG.warn("[xl-hud] minimap/nav render failed", t);
                }
                InputFeedback.renderHud(event);
            }
            MusicHud.renderInGame(event.getGuiGraphics(), Minecraft.getInstance());
            EasterEggs.render(event.getGuiGraphics());
            PaperDoll.render(event.getGuiGraphics());
        } catch (Throwable ignored) {
        }
    }

    /**
     * 本地音乐在放的时候，经验值那串等级数字整体抬 3 像素，
     * 免得正好压在彩虹进度条上面。
     */
    private void onGuiLayerPre(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre event) {
        try {
            if (!MusicPlayer.playing()) return;
            if (!net.neoforged.neoforge.client.gui.VanillaGuiLayers.EXPERIENCE_LEVEL.equals(event.getName())) return;
            event.getGuiGraphics().pose().pushMatrix();
            event.getGuiGraphics().pose().translate(0f, -3f);
            expLevelShifted = true;
        } catch (Throwable ignored) {
        }
    }

    private void onGuiLayerPost(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Post event) {
        if (!expLevelShifted) return;
        expLevelShifted = false;
        try {
            event.getGuiGraphics().pose().popMatrix();
        } catch (Throwable ignored) {
        }
    }

    private void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        try {
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            if (sc instanceof net.minecraft.client.gui.screens.TitleScreen) {
                RpgTitleLayout.render(sc, event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
            }
        } catch (Throwable t) {
            LOG.warn("[xl-title] 标题菜单背景绘制失败", t);
        }
    }

    private void onScreenRender(ScreenEvent.Render.Post event) {
        try {
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            String simple = sc.getClass().getSimpleName();
            if (System.currentTimeMillis() - lastScreenLog > 1500L) {
                lastScreenLog = System.currentTimeMillis();
                LOG.info("[xl-screen] {}", sc.getClass().getName());
            }
            if (!(sc instanceof net.minecraft.client.gui.screens.TitleScreen)) {
                TitleBackground.deactivate();
            }
            creditsScreenNow = sc instanceof net.minecraft.client.gui.screens.WinScreen;
            // 顺便记一下“现在开着界面”以及这个界面适不适合长按快进快退
            screenRenderAt = System.currentTimeMillis();
            seekScreenOk = sc instanceof net.minecraft.client.gui.screens.TitleScreen
                    || sc instanceof net.minecraft.client.gui.screens.PauseScreen
                    || sc instanceof CompanionScreen
                    || sc instanceof CompanionSettingsScreen;
            if (!(sc instanceof LanScreen) && !(sc instanceof net.minecraft.client.gui.screens.CreditsAndAttributionScreen)
                    && !(sc instanceof CompanionScreen) && !(sc instanceof CompanionSettingsScreen)
                    && !"WinScreen".equals(simple) && !"CreditsAndAttributionScreen".equals(simple)) {
                lastScreen = sc;
            }
            if (sc instanceof net.minecraft.client.gui.screens.TitleScreen) {
                MusicHud.renderTitle(event.getGuiGraphics(), Minecraft.getInstance(),
                        event.getMouseX(), event.getMouseY());
                ModuleDock.render(event.getGuiGraphics(), sc, event.getMouseX(), event.getMouseY());
                RpgTitleLayout.renderFooter(sc, event.getGuiGraphics());
                TitleClock.render(event.getGuiGraphics(), sc);
            }
            if (sc instanceof net.minecraft.client.gui.screens.inventory.CraftingScreen) {
                drawCraftSalvage(event.getGuiGraphics(), sc, event.getMouseX(), event.getMouseY());
            }
            if (sc instanceof net.minecraft.client.gui.screens.ChatScreen chat) {
                ImeFix.apply(chat);
                CommandHints.render(event.getGuiGraphics(), chat, Minecraft.getInstance());
                ImeCandidates.render(event.getGuiGraphics(), chat, Minecraft.getInstance());
            } else {
                ImeCandidates.close();
            }
            EasterEggs.render(event.getGuiGraphics());
            // 界面里的输入反馈：涟漪、按键徽标、光标圈。HUD 隐藏时这里仍要能画。
            InputFeedback.renderScreen(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
            // 每个自绘界面统一一枚“返回”，位置避开标题和工具栏
            if (BackButton.ours(sc)) {
                BackButton.draw(event.getGuiGraphics(), sc, event.getMouseX(), event.getMouseY());
            }
            // 纸娃娃只在游戏内（无界面）由 onRenderGui 画，这里不再叠到界面上
            if (!CompanionConfig.badgeEnabled()) return;
            TitleBadge.render(event.getScreen(), event.getGuiGraphics(),
                    event.getMouseX(), event.getMouseY(), event.getPartialTick());
        } catch (Throwable ignored) {
            // 渲染层永远不该把游戏带走
        }
    }

    /**
     * 当前界面是否正在收文字。自绘输入框不会注册成子控件，所以不能只看 Screen.getFocused()。
     */
    private boolean textInputActive(net.minecraft.client.gui.screens.Screen sc) {
        if (sc == null) return false;
        return sc instanceof net.minecraft.client.gui.screens.ChatScreen
                || sc.getFocused() instanceof net.minecraft.client.gui.components.EditBox
                || (sc instanceof ImeGate.TextInputOwner owner && owner.wantsTextInput());
    }

    /**
     * 界面上的快捷键：原版 KeyMapping 只在"没有界面"时计数，标题屏按 F7/F8/F10 收不到，
     * 所以这里单独在按键事件里兜一层，标题屏、暂停菜单里都能直接唤出对应界面。
     */
    private void onScreenKey(ScreenEvent.KeyPressed.Pre event) {
        try {
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            int key = event.getKey();
            // 设置页里再按一次 F10 = 终极自定义，一次键就能进所有模块的集中面板
            if (sc instanceof CompanionSettingsScreen) {
                if (key == InputConstants.KEY_F10) {
                    event.setCanceled(true);
                    net.minecraft.client.gui.screens.Screen root =
                            sc instanceof GlassScreen gs ? gs.parentScreen() : sc;
                    Minecraft.getInstance().setScreenAndShow(new UltimateCustomScreen(root));
                }
                return;
            }
            if (sc instanceof LanScreen || sc instanceof net.minecraft.client.gui.screens.CreditsAndAttributionScreen
                    || sc instanceof ToolboxScreen || sc instanceof CompanionScreen
                    || sc instanceof net.minecraft.client.gui.screens.WinScreen) return;
            // # 中文逐词指令：Tab 补全当前词
            if (sc instanceof net.minecraft.client.gui.screens.ChatScreen chat
                    && key == InputConstants.KEY_TAB && CommandHints.completeHash(chat)) {
                event.setCanceled(true);
                return;
            }
            // 空格暂停/继续音乐：输入框、聊天栏里让位给打字
            boolean typing = textInputActive(sc);
            if (key == InputConstants.KEY_SPACE && !typing
                    && MusicPlayer.enabled() && MusicPlayer.count() > 0) {
                event.setCanceled(true);
                MusicPlayer.toggle();
                return;
            }
            if (!typing && (sc instanceof net.minecraft.client.gui.screens.TitleScreen || sc instanceof GlassScreen)
                    && MusicKeys.handle(key)) {
                event.setCanceled(true);
                return;
            }
            if (key == InputConstants.KEY_F7) {
                // F7 = 工具箱（陶瓦联机在里面第一屏就能点到）
                event.setCanceled(true);
                Minecraft.getInstance().setScreenAndShow(new ToolboxScreen(sc));
            } else if (key == InputConstants.KEY_F8) {
                event.setCanceled(true);
                Credits.open(sc);
            } else if (key == InputConstants.KEY_F10) {
                // F10 = 设置：标题屏、暂停菜单都能开
                event.setCanceled(true);
                net.minecraft.client.gui.screens.Screen root =
                        sc instanceof GlassScreen gs ? gs.parentScreen() : sc;
                Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(root));
            } else if (key == InputConstants.KEY_F9) {
                event.setCanceled(true);
                Minecraft.getInstance().setScreenAndShow(new CompanionScreen(sc));
            } else if (key == InputConstants.KEY_F6) {
                event.setCanceled(true);
                Minecraft.getInstance().setScreenAndShow(new LanScreen(sc));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 游戏内没有界面时的切歌键：小键盘 1-9 / 小数点 / 0 / 方向键。 */
    private void onInputKey(net.neoforged.neoforge.client.event.InputEvent.Key event) {
        try {
            // 这个事件只会在"没有界面"的时候来，界面里的按键走 onScreenKey。
            if (event.getAction() != 1) return;
            if (materialSelectKey != null && materialSelectKey.matches(event.getKeyEvent())) {
                MaterialLedger.capture(Minecraft.getInstance());
            }
            if (mapKey != null && mapKey.matches(event.getKeyEvent())) {
                while (mapKey.consumeClick()) {
                    if (Minecraft.getInstance().player != null && Minecraft.getInstance().level != null) {
                        XiaoliziMapScreen.open(parentScreen());
                    }
                }
            }
            if (chatLogKey != null && chatLogKey.matches(event.getKeyEvent())) {
                while (chatLogKey.consumeClick()) {
                    ChatLogScreen.open(parentScreen());
                }
            }
            if (copyCoordsKey != null && copyCoordsKey.matches(event.getKeyEvent())) {
                while (copyCoordsKey.consumeClick()) QolExtras.copyCoords(Minecraft.getInstance());
            }
            if (stackKey != null && stackKey.matches(event.getKeyEvent())) {
                while (stackKey.consumeClick()) {
                    Minecraft mcStack = Minecraft.getInstance();
                    if (mcStack.player != null && mcStack.getConnection() != null) {
                        mcStack.getConnection().sendCommand("xlstack");
                    }
                }
            }
            if (blinkKey != null && blinkKey.matches(event.getKeyEvent())) {
                while (blinkKey.consumeClick()) {
                    if (Minecraft.getInstance().player != null) {
                        Minecraft.getInstance().setScreenAndShow(new BlinkEditorScreen(parentScreen()));
                    }
                }
            }
            if (browserKey != null && browserKey.matches(event.getKeyEvent())) {
                while (browserKey.consumeClick()) {
                    ChromeBrowserScreen.open(parentScreen());
                }
            }
            if (studioKey != null && studioKey.matches(event.getKeyEvent())) {
                while (studioKey.consumeClick()) {
                    StudioScreen.open(parentScreen());
                }
            }
            if (downloadKey != null && downloadKey.matches(event.getKeyEvent())) {
                while (downloadKey.consumeClick()) {
                    Minecraft.getInstance().setScreenAndShow(new DownloaderScreen(parentScreen()));
                }
            }
            if (replayKey != null && replayKey.matches(event.getKeyEvent())) {
                while (replayKey.consumeClick()) {
                    Minecraft mcReplay = Minecraft.getInstance();
                    if (ReplayRecorder.recording()) {
                        ReplayRecorder.stop(mcReplay);
                    } else {
                        mcReplay.setScreenAndShow(new ReplayScreen(parentScreen()));
                    }
                }
            }
            MusicKeys.handle(event.getKey());
        } catch (Throwable ignored) {
        }
    }

    /**
     * 界面接管：终末之诗换成玻璃版；致谢保持原版自动滚动，只是内容换成了我们的 credits.json。
     */
    /**
     * 聊天栏右上角补一颗「聊天记录」按钮：不抢聊天输入，只是把同一个档案界面开出来。
     */
    private void addChatLogButton(ScreenEvent.Init.Post event, net.minecraft.client.gui.screens.Screen sc) {
        try {
            if (sc.width < 180) return;
            event.addListener(net.minecraft.client.gui.components.Button
                    .builder(Component.literal("聊天记录"),
                            b -> ChatLogScreen.open(null))
                    .bounds(sc.width - 82, 4, 76, 16)
                    .build());
            if (PrivateMessageScreen.available(Minecraft.getInstance())) {
                event.addListener(net.minecraft.client.gui.components.Button
                        .builder(Component.literal("私信"),
                                b -> Minecraft.getInstance().setScreenAndShow(new PrivateMessageScreen(sc)))
                        .bounds(sc.width - 146, 4, 56, 16)
                        .build());
            }
        } catch (Throwable ignored) {
        }
    }

    /** 暂停菜单底部补一颗「Xiaolizi 设置」，和标题屏那颗等价。 */
    private void addPauseButton(ScreenEvent.Init.Post event, net.minecraft.client.gui.screens.Screen sc) {
        int bestW = 0;
        int bestX = sc.width / 2 - 102;
        int bottom = 0;
        for (var child : sc.children()) {
            if (!(child instanceof net.minecraft.client.gui.components.AbstractWidget w)) continue;
            if (w.getWidth() > bestW) {
                bestW = w.getWidth();
                bestX = w.getX();
            }
            bottom = Math.max(bottom, w.getY() + w.getHeight());
        }
        if (bestW < 60) bestW = 204;
        int y = Math.min(bottom + 8, sc.height - 28);
        event.addListener(net.minecraft.client.gui.components.Button
                .builder(Component.literal("Xiaolizi 设置"),
                        b -> Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(sc)))
                .bounds(bestX, y, bestW, 20)
                .build());
    }

    private void onScreenInit(ScreenEvent.Init.Post event) {
        try {
            net.minecraft.client.gui.screens.Screen sc = event.getScreen();
            boolean titleTakeover = sc instanceof net.minecraft.client.gui.screens.TitleScreen
                    && RpgTitleLayout.shouldTakeOver(sc);
            RpgTitleLayout.setTitleScreenActive(titleTakeover);
            if (sc instanceof net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen) {
                fitAccessibilityOptions(sc);
                return;
            }
            String name = sc.getClass().getSimpleName();
            if ("WinScreen".equals(name)) {
                wrapEndPoem(sc);
                return;
            }
            if (sc instanceof net.minecraft.client.gui.screens.PauseScreen) {
                addPauseButton(event, sc);
                return;
            }
            if (sc instanceof net.minecraft.client.gui.screens.ChatScreen) {
                // 原版聊天/斜杠补全保持原样；右上角只多一颗「聊天记录」入口。
                addChatLogButton(event, sc);
                return;
            }
            if (!titleTakeover) return;
            addTitleSettingsButton(event, sc);
            RpgTitleLayout.arrange(sc);
            openDebug(sc);
        } catch (Throwable ignored) {
        }
    }

    private static void fitAccessibilityOptions(net.minecraft.client.gui.screens.Screen screen) {
        try {
            java.lang.reflect.Field listField =
                    net.minecraft.client.gui.screens.options.OptionsSubScreen.class.getDeclaredField("list");
            listField.setAccessible(true);
            Object value = listField.get(screen);
            if (value instanceof net.minecraft.client.gui.components.AbstractWidget list) {
                // 小窗口也留出标题栏和底部按钮的位置，不把列表顶出屏幕。
                int margin = Math.max(4, Math.min(8, screen.width / 40));
                int top = Math.min(32, Math.max(10, screen.height / 6));
                int bottom = Math.min(38, Math.max(10, screen.height / 8));
                int width = Math.max(40, screen.width - margin * 2);
                int height = Math.max(20, screen.height - top - bottom);
                list.setRectangle(margin, top, width, height);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("[xl-accessibility] 无法将辅助功能列表限制在屏幕范围内", e);
        }
    }

    /**
     * 在标题屏那排图标里，紧挨着「模组」塞一颗「XL 设置」，然后把整排重新居中。
     *
     * <p>原版这排图标是按自己那几个算中心的；多出我们这一颗以后总宽变了，
     * 不重新居中就会整排偏右。所以这里先插队，再把同排所有图标一起平移，
     * 让"最左边缘到最右边缘"的中线落在屏幕正中。</p>
     */
    private void addTitleSettingsButton(ScreenEvent.Init.Post event, net.minecraft.client.gui.screens.Screen sc) {
        net.minecraft.client.gui.components.AbstractWidget modsBtn = null;
        int rowY = Integer.MIN_VALUE;
        for (var child : sc.children()) {
            if (!(child instanceof net.minecraft.client.gui.components.AbstractWidget w)) continue;
            String msg = w.getMessage().getString();
            if (msg.equals("模组") || msg.equalsIgnoreCase("Mods")) {
                modsBtn = w;
                rowY = w.getY();
                break;
            }
        }
        if (modsBtn == null) return;

        int slot = 24;
        int bw = 20;
        int gap = 4;

        // 同排这一小撮图标（宽度不超过 24 的才是图标，别把大按钮卷进来）
        java.util.List<net.minecraft.client.gui.components.AbstractWidget> row = new java.util.ArrayList<>();
        for (var child : sc.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w
                    && w.getY() == rowY && w.getWidth() <= 24) {
                row.add(w);
            }
        }

        int wantX = modsBtn.getX() + modsBtn.getWidth() + gap;
        boolean room = wantX + bw <= sc.width - 4;

        int x;
        int y;
        if (room) {
            // 右侧同排的图标让出一个位置
            for (var w : row) {
                if (w.getX() > modsBtn.getX()) w.setX(w.getX() + slot);
            }
            x = wantX;
            y = rowY;
        } else {
            x = modsBtn.getX();
            y = rowY - slot;
        }

        if (room) {
            // 整排居中：算完左右边界再一起平移
            int minX = Integer.MAX_VALUE;
            int maxR = Integer.MIN_VALUE;
            for (var w : row) {
                minX = Math.min(minX, w.getX());
                maxR = Math.max(maxR, w.getX() + w.getWidth());
            }
            minX = Math.min(minX, x);
            maxR = Math.max(maxR, x + bw);
            int target = (sc.width - (maxR - minX)) / 2;
            int dx = target - minX;
            if (dx != 0) {
                for (var w : row) w.setX(w.getX() + dx);
                x += dx;
            }
        }

        var btn = net.minecraft.client.gui.components.SpriteIconButton
                .builder(Component.literal("Xiaolizi 设置"),
                        b -> Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(sc)),
                        true)
                .size(bw, 20)
                .sprite(net.minecraft.resources.Identifier.fromNamespaceAndPath("xiaolizicompanion", "icon/xl_settings"), 16, 16)
                .tooltip(Component.literal("Xiaolizi 设置，F10"))
                .build();
        btn.setX(x);
        btn.setY(y);
        event.addListener(btn);
        LOG.info("[xl-title] 屏={}x{} 模组按钮=({},{} {}x{}) 我们的=({},{}) 右侧有空={}",
                sc.width, sc.height, modsBtn.getX(), rowY, modsBtn.getWidth(), modsBtn.getHeight(), x, y, room);
    }
/**
     * 自检口：config 里写 {@code debug.screen=lan|zh|own|其它}，进了标题屏就打开对应界面。
     * 键永远是空的才会走这里，正常游玩不受影响。
     */
    private static void openDebug(net.minecraft.client.gui.screens.Screen sc) {
        try {
            String which = CompanionConfig.debugScreen();
            if (which == null || which.isBlank()) return;
            CompanionConfig.setDebugScreen("");
            // world / world:xxx —— 先读第一个存档，进世界后再开 xxx（自检用）
            if (which.regionMatches(true, 0, "world", 0, 5)) {
                int colon = which.indexOf(':');
                String rest = colon >= 0 ? which.substring(colon + 1).trim() : "";
                if (!rest.isEmpty()) pendingDebug = rest;
                try {
                    var dir = new java.io.File(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().toFile(), "saves");
                    String[] names = dir.list();
                    if (names != null && names.length > 0) {
                        Minecraft.getInstance().createWorldOpenFlows().openWorld(names[0], () -> { });
                    }
                } catch (Throwable ignored) {
                }
                return;
            }
            openNamed(which, sc);
        } catch (Throwable t) {
            LOG.warn("[xl-debug] 自检口打开失败: " + t, t);
        }
    }

    private static long lastCreditsSwap;
    private static String pendingDebug;
    private static int pendingTicks;

/** 按名字开对应界面：自检口和"读档后补开"共用。 */
    /**
     * 自检用：在玩家头上码 3x3x3 的石头，塞把钻石镐，开连锁挖掉一块，数数还剩几块。
     * 只在 debug.screen=world:chain / chain 时跑，结果写进 latest.log。
     */
    private static void chainSelfCheck() {
        try {
            Minecraft mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            if (server == null || mc.player == null) {
                LOG.info("[xl-chain] 自检跳过：不在单人世界里");
                return;
            }
            java.util.UUID uuid = mc.player.getUUID();
            // 顺带验一下按键那条路：客户端 toggle → /xlchain → 服务端状态
            new Thread(() -> {
                try {
                    Thread.sleep(6000);
                    Minecraft.getInstance().execute(() -> toggleChain(Minecraft.getInstance()));
                    Thread.sleep(2000);
                    Minecraft.getInstance().execute(() -> toggleChain(Minecraft.getInstance()));
                } catch (Throwable t) {
                    LOG.warn("[xl-chain] 按键路径自检失败: " + t, t);
                }
            }, "xl-chain-keycheck").start();
            server.execute(() -> {
                try {
                    var sp = server.getPlayerList().getPlayers().stream()
                            .filter(p -> p.getUUID().equals(uuid)).findFirst().orElse(null);
                    if (sp == null) return;
                    var level = sp.level();
                    net.minecraft.core.BlockPos base = sp.blockPosition().above(4);
                    sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    ChainMiner.set(sp, true);
                    // 跑两遍：先普通（26 块各扣 1 点），再开“不消耗耐久”（整片只算 1 次）
                    for (int round = 0; round < 2; round++) {
                        boolean free = round == 1;
                        CompanionConfig.setChainFreeDurability(free);
                        ChainMiner.clearDrops(level, base, 8);
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dy = 0; dy <= 2; dy++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    level.setBlockAndUpdate(base.offset(dx, dy, dz),
                                            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                                }
                            }
                        }
                        sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE));
                        net.minecraft.world.item.ItemStack tool = sp.getMainHandItem();
                        boolean ok = sp.gameMode.destroyBlock(base.offset(-1, 0, -1));
                        int left = 0;
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dy = 0; dy <= 2; dy++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    if (level.getBlockState(base.offset(dx, dy, dz))
                                            .is(net.minecraft.world.level.block.Blocks.STONE)) left++;
                                }
                            }
                        }
                        LOG.info("[xl-chain] 自检 " + (free ? "不耗耐久" : "普通") + "：放 27 块，破坏=" + ok
                                + "，挖完剩 " + left + " 块，工具损耗 " + tool.getDamageValue()
                                + "，掉落物 " + ChainMiner.countDrops(level, base, 8)
                                + "，上限=" + CompanionConfig.chainLimit());
                    }
                    // 第三轮：徒手挖石头——原版就没掉落，连锁必须不扩散、不凭空掉圆石
                    CompanionConfig.setChainFreeDurability(false);
                    ChainMiner.clearDrops(level, base, 8);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = 0; dy <= 2; dy++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                level.setBlockAndUpdate(base.offset(dx, dy, dz),
                                        net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                            }
                        }
                    }
                    sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                            net.minecraft.world.item.ItemStack.EMPTY);
                    boolean handOk = sp.gameMode.destroyBlock(base.offset(-1, 0, -1));
                    int handLeft = 0;
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = 0; dy <= 2; dy++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                if (level.getBlockState(base.offset(dx, dy, dz))
                                        .is(net.minecraft.world.level.block.Blocks.STONE)) handLeft++;
                            }
                        }
                    }
                    LOG.info("[xl-chain] 自检 徒手：放 27 块，破坏=" + handOk
                            + "，挖完剩 " + handLeft + " 块，掉落物 " + ChainMiner.countDrops(level, base, 8));
                    ChainMiner.set(sp, false);
                } catch (Throwable t) {
                    LOG.warn("[xl-chain] 自检崩了: " + t, t);
                }
            });
        } catch (Throwable t) {
            LOG.warn("[xl-chain] 自检调度失败: " + t, t);
        }
    }

    /** 自检用：往背包里塞几件能拆的东西。只在 debug.screen=salvagedemo 时跑。 */    private static void giveDemoItems() {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayers().stream()
                    .filter(p -> p.getUUID().equals(uuid)).findFirst().orElse(null);
            if (sp == null) return;
            var inv = sp.getInventory();
            inv.add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
            inv.add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
            inv.add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW));
            inv.add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ANVIL));
            inv.setChanged();
            sp.containerMenu.broadcastChanges();
            sp.inventoryMenu.broadcastChanges();
        });
    }

    private static String text(java.util.List<SalvageRules.Out> outs) {
        StringBuilder sb = new StringBuilder();
        for (SalvageRules.Out o : outs) {
            if (sb.length() > 0) sb.append("+");
            sb.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(o.item()).getPath())
                    .append("x").append(o.count());
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    private static void openNamed(String which, net.minecraft.client.gui.screens.Screen sc) {
        try {
            if (which == null || which.isBlank()) return;
            which = which.trim();
            if ("lan".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new LanScreen(sc));

            } else if ("lan-dl".equalsIgnoreCase(which)) {
                LanScreen.autoDownloadOnce = true;
                Minecraft.getInstance().setScreenAndShow(new LanScreen(sc));
            } else if ("files".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(
                        new FileBrowserScreen(sc, Minecraft.getInstance().gameDirectory));
            } else if ("files-music".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(
                        new FileBrowserScreen(sc, MusicPlayer.folder()));
            } else if ("files-music-auto".equalsIgnoreCase(which)) {
                FileBrowserScreen.autoPlayOnce = true;
                Minecraft.getInstance().setScreenAndShow(
                        new FileBrowserScreen(sc, MusicPlayer.folder()));
            } else if ("zh".equalsIgnoreCase(which)) {
                Credits.open(sc);
            } else if ("own".equalsIgnoreCase(which)) {
                Credits.open(sc);
            } else if ("lyrics".equalsIgnoreCase(which)) {
                if (MusicPlayer.count() == 0) MusicPlayer.reload();
                MusicPlayer.playAt(0);
                Minecraft.getInstance().setScreenAndShow(new LyricsScreen(sc));
            } else if ("mods".equalsIgnoreCase(which)) {
                try {
                    Class<?> c = Class.forName("net.neoforged.neoforge.client.gui.modlist.ModListScreen");
                    var m = c.getMethod("create", net.minecraft.client.gui.screens.Screen.class);
                    Minecraft.getInstance().setScreenAndShow(
                            (net.minecraft.client.gui.screens.Screen) m.invoke(null, sc));
                } catch (Throwable ignored) {
                }
            } else if ("config".equalsIgnoreCase(which)) {
                try {
                    var cont = net.neoforged.fml.ModList.get().getModContainerById("xiaolizicompanion").orElse(null);
                    if (cont != null) {
                        Minecraft.getInstance().setScreenAndShow(
                                new net.neoforged.neoforge.client.gui.ConfigurationScreen(cont, sc));
                    }
                } catch (Throwable ex) {
                    LOG.warn("[xl-config] open failed", ex);
                }
            } else if ("panel".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new CompanionScreen(sc));
            } else if ("settings".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(sc));
            } else if ("ai".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new AiSettingsScreen(sc));
            } else if ("replay".equalsIgnoreCase(which) || "record".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new ReplayScreen(sc));
            } else if (which.toLowerCase(java.util.Locale.ROOT).startsWith("online")) {
                int c0 = which.indexOf(':');
                if (c0 > 0) OnlineMusicScreen.autoQuery = which.substring(c0 + 1).trim();
                if (which.toLowerCase(java.util.Locale.ROOT).startsWith("onlineplay")) {
                    OnlineMusicScreen.autoPlayFirst = true;
                }
                Minecraft.getInstance().setScreenAndShow(new OnlineMusicScreen(sc));
            } else if ("keys".equalsIgnoreCase(which)) {
                // 自检：直接开原版「按键绑定」，看本模组分组和有没有红字冲突
                Minecraft mc = Minecraft.getInstance();
                LOG.info("[xl-keys] 打开原版按键绑定");
                mc.execute(() -> {
                    try {
                        var ks = new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(
                                sc, mc.options);
                        mc.setScreenAndShow(ks);
                        LOG.info("[xl-keys] 按键绑定已打开");
                        // 自检专用：列表直接滚到底，本模组的组排在最后，一眼能看见
                        java.util.concurrent.CompletableFuture.runAsync(() -> {
                            try {
                                Thread.sleep(700);
                            } catch (InterruptedException ignored) {
                            }
                            mc.execute(() -> {
                                try {
                                    for (Class<?> c = ks.getClass(); c != null; c = c.getSuperclass()) {
                                        for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                                            if (!net.minecraft.client.gui.components.AbstractSelectionList.class
                                                    .isAssignableFrom(f.getType())) continue;
                                            f.setAccessible(true);
                                            Object o = f.get(ks);
                                            if (o instanceof net.minecraft.client.gui.components.AbstractSelectionList<?> al) {
                                                al.setScrollAmount(9.9E8);
                                            }
                                        }
                                    }
                                } catch (Throwable ignored) {
                                }
                            });
                        });
                    } catch (Throwable t) {
                        LOG.warn("[xl-keys] 打不开按键绑定", t);
                    }
                });
            } else if ("credits-screen".equalsIgnoreCase(which)) {
                // 自检：直接开原版制作人员名单，听《Alpha（credits）》是不是把本地音乐顶掉；
                // 结束回调给个真能关掉的，别按了跳过还卡在这里
                Minecraft mc = Minecraft.getInstance();
                mc.setScreenAndShow(new net.minecraft.client.gui.screens.WinScreen(false,
                        () -> mc.setScreenAndShow(new net.minecraft.client.gui.screens.TitleScreen())));
            } else if ("egg".equalsIgnoreCase(which)) {
                // 自检：直接放出「讲解石」大图，看尺寸和淡入淡出
                EasterEggs.debugShowImage();
            } else if ("eggt".equalsIgnoreCase(which)) {
                // 自检：只放文字彩蛋
                EasterEggs.debugShowText();
            } else if ("chain".equalsIgnoreCase(which)) {                // 自检：在玩家头上码一个 3x3x3 的石头块，开连锁挖掉一角，看整片是否真掉
                chainSelfCheck();
            } else if ("seek".equalsIgnoreCase(which)) {
                // 自检：进标题屏 8 秒后自动快进 20 秒，看播放条上的提示和进度有没有跳
                new Thread(() -> {
                    try {
                        // 等到真的开始放歌，再等 3 秒（让画面上的进度条先跑一会儿）
                        for (int i = 0; i < 180 && !MusicPlayer.playing(); i++) Thread.sleep(1000);
                        Thread.sleep(3000);
                    } catch (InterruptedException ignored) {
                    }
                    MusicPlayer.fastForward(20);
                }, "xl-seek-check").start();
            } else if ("settings-bottom".equalsIgnoreCase(which)) {                CompanionSettingsScreen.debugBottom = true;
                Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(sc));
            } else if ("toolbox".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new ToolboxScreen(sc));
            } else if ("commands".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new CommandBookScreen(sc));
            } else if ("hints".equalsIgnoreCase(which)) {
                // 自检：进世界后打开预填 "/" 的聊天框，并把原版补全结果打进日志
                Minecraft mc = Minecraft.getInstance();
                try {
                    if (mc.getConnection() != null) {
                        var disp = mc.getConnection().getCommands();
                        var src = mc.getConnection().getSuggestionsProvider();
                        var sug = disp.getCompletionSuggestions(disp.parse("", src)).join();
                        var list = sug.getList();
                        LOG.info("[xl-hints] total={}", list.size());
                        for (int i = 0; i < Math.min(list.size(), 15); i++) {
                            LOG.info("[xl-hints] {} -> {}", i, list.get(i).getText());
                        }
                    } else {
                        LOG.warn("[xl-hints] no connection");
                    }
                } catch (Throwable ex) {
                    LOG.warn("[xl-hints] suggest failed", ex);
                }
                var chat = new net.minecraft.client.gui.screens.ChatScreen("", false);
                mc.setScreenAndShow(chat);
                try {
                    var f = net.minecraft.client.gui.screens.ChatScreen.class.getDeclaredField("input");
                    f.setAccessible(true);
                    Object box = f.get(chat);
                    if (box instanceof net.minecraft.client.gui.components.EditBox edit) {
                        edit.setValue("/");
                        edit.setCursorPosition(1);
                    }
                } catch (Throwable ignored) {
                }
            } else if ("salvage".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new SalvageScreen(sc));
            } else if ("crafting".equalsIgnoreCase(which)) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player == null) { LOG.warn("[xl-craft] no player"); }
                if (mc.player != null) {
                  try {
                    var menu = new net.minecraft.world.inventory.CraftingMenu(0, mc.player.getInventory());
                    var pick = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
                    pick.setDamageValue((int) (pick.getMaxDamage() * 0.7));
                    var sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
                    sword.setDamageValue(sword.getMaxDamage() - 5);
                    menu.getSlot(1).set(pick);
                    menu.getSlot(2).set(sword);
                    mc.player.containerMenu = menu;
                    mc.setScreenAndShow(new net.minecraft.client.gui.screens.inventory.CraftingScreen(
                            menu, mc.player.getInventory(), Component.literal("工作台")));
                    LOG.info("[xl-craft] opened");
                  } catch (Throwable t) { LOG.warn("[xl-craft] open failed: " + t, t); }
                }
            } else if ("salvageauto".equalsIgnoreCase(which)) {
                SalvageScreen ss = new SalvageScreen(sc);
                ss.requestAutoTest();
                Minecraft.getInstance().setScreenAndShow(ss);
            } else if ("salvagedemo".equalsIgnoreCase(which)) {
                giveDemoItems();
                Minecraft.getInstance().setScreenAndShow(new SalvageScreen(sc));
            } else if ("zhcmd".equalsIgnoreCase(which)) {
                LOG.info("[xl-zh] 自检：词典 {} 条，{}", ChineseCommands.reload(), ChineseCommands.path());
                ChineseCommands.handle("#白");
                ChineseCommands.handle("#白天");
                // 前缀条目 + 参数原样透传（NBT/组件写法不做任何改写）
                ChineseCommands.handle("#给我 minecraft:stone[minecraft:custom_name='\"NBT测试\"']");
                Minecraft mc0 = Minecraft.getInstance();
                if (mc0.player != null) mc0.player.connection.sendCommand("xl zh reload");
            } else if ("stronghold".equalsIgnoreCase(which)) {
                StrongholdLocator.debugSeed();
                LOG.info("[xl-strong] 自检：{}", StrongholdLocator.detail());
                Minecraft.getInstance().setScreenAndShow(new StrongholdScreen(null));
            } else if ("musictest".equalsIgnoreCase(which)) {
                // 自检：直接走一遍 小键盘点歌 / 方向键切歌 的处理链
                MusicPlayer.reload();
                LOG.info("[xl-music-test] 曲库 {} 首", MusicPlayer.count());
                LOG.info("[xl-music-test] 按小键盘1 -> {}", MusicKeys.handle(89));
                LOG.info("[xl-music-test] index={} title={}", MusicPlayer.index(), MusicPlayer.titleOf(MusicPlayer.index()));
                LOG.info("[xl-music-test] 按小键盘2 -> {}", MusicKeys.handle(90));
                LOG.info("[xl-music-test] index={} title={}", MusicPlayer.index(), MusicPlayer.titleOf(MusicPlayer.index()));
                LOG.info("[xl-music-test] 按右方向键 -> {}", MusicKeys.handle(79));
                LOG.info("[xl-music-test] index={} title={}", MusicPlayer.index(), MusicPlayer.titleOf(MusicPlayer.index()));
                LOG.info("[xl-music-test] 按左方向键 -> {}", MusicKeys.handle(80));
                LOG.info("[xl-music-test] index={} title={}", MusicPlayer.index(), MusicPlayer.titleOf(MusicPlayer.index()));
                // 自检：停在第一首并真的播起来，方便看 HUD 右下角那组歌名/歌词
                MusicPlayer.playAt(0);
            } else if ("win".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(new XlWinScreen(true, () -> { }));
            } else if ("vanilla".equalsIgnoreCase(which)) {
                Minecraft.getInstance().setScreenAndShow(
                        new net.minecraft.client.gui.screens.WinScreen(false, () -> { }));
            } else if ("hurttest".equalsIgnoreCase(which)) {
                // 自检：受伤的红闪/血条闪烁仍然关掉，画面抖动按用户要求保留
                LOG.info("[xl-hurt] 受伤红闪与血条闪烁：已关；相机抖动：保留");
                LOG.info("[xl-compat] sodium={} 兼容={}", com.optimizecore.Compat.sodium(),
                        com.optimizecore.Compat.sodium() ? "让出自家剔除" : "全量生效");
            } else {
                Credits.open(sc);
            }
        } catch (Throwable ignored) {
        }
    }
    /**
     * 终末之诗：原版 WinScreen 换成同内容的玻璃版（滚动、样式、结束逻辑都照旧）。
     * 三页签的致谢名单只留给"选项 → 鸣谢"那条路。
     */
    private static void wrapEndPoem(net.minecraft.client.gui.screens.Screen sc) {
        long now = System.currentTimeMillis();
        if (now - lastCreditsSwap < 1500L) return;
        lastCreditsSwap = now;
        try {
            var fp = net.minecraft.client.gui.screens.WinScreen.class.getDeclaredField("poem");
            fp.setAccessible(true);
            boolean poem = fp.getBoolean(sc);
            Runnable fin = null;
            try {
                var ff = net.minecraft.client.gui.screens.WinScreen.class.getDeclaredField("onFinished");
                ff.setAccessible(true);
                fin = (Runnable) ff.get(sc);
            } catch (Throwable ignored) {
            }
            Minecraft.getInstance().setScreenAndShow(new XlWinScreen(poem, fin != null ? fin : () -> { }));
            LOG.info("[xl-win] wrapped poem=" + poem);
        } catch (Throwable t) {
            LOG.warn("[xl-win] wrap failed", t);
        }
    }

    private static void swapCredits() {
        // 原版致谢屏本身就是自动滚动的，位置、速度、跳过全按原版走，这里不再接管。
    }



    /** 当前界面（我们自己开的窗口不算），关掉子页时回这里。 */
    public static net.minecraft.client.gui.screens.Screen parentScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (lastScreen != null) return lastScreen;
        if (mc.player == null) return new net.minecraft.client.gui.screens.TitleScreen();
        return null;
    }

    /** 复制到系统剪贴板（AWT，不依赖 GLFW 线程）。 */
    private static void copyToClipboard(String text) {
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        } catch (Throwable ignored) {
        }
    }

    private void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Downloader.tick();
        String downloadNotice = Downloader.takeNotice();
        if (downloadNotice != null && mc.gui != null) {
            try {
                mc.gui.chatListener().handleSystemMessage(Component.literal("[Xiaolizi] " + downloadNotice), false);
            } catch (Throwable ignored) {
            }
        }
        if (System.getProperty("xl.browser.test") != null && !browserTested
                && mc.level == null && sessionSeconds() > 25L) {
            browserTested = true;
            String url = System.getProperty("xl.browser.test", "https://example.com/");
            ChromeBrowserScreen.openDebug(url.startsWith("http") ? url : "https://example.com/");
        }
        if (System.getProperty("xl.studio.test") != null && !studioTested
                && mc.level == null && sessionSeconds() > 25L) {
            studioTested = true;
            String sample = System.getProperty("xl.studio.sample",
                    "C:\\Users\\Administrator\\Desktop\\Companion录制素材\\02_工具箱F7.mp4");
            try {
                StudioScreen.openDemo(java.nio.file.Path.of(sample));
            } catch (Throwable ignored) {
            }
        }
        if (System.getProperty("xl.download.test") != null && !downloadTested
                && mc.level == null && sessionSeconds() > 8L) {
            downloadTested = true;
            try {
                mc.setScreenAndShow(new DownloaderScreen(null));
            } catch (Throwable ignored) {
            }
        }
        if (!mapLoadAttempted) {
            mapLoadAttempted = true;
            try {
                XiaoliziMap.load();
            } catch (java.io.IOException e) {
                LOG.warn("[xl-map] 无法读取地图标注: {}", e.getMessage());
            }
        }
        XiaoliziMap.tickCache();
        if (!CompanionConfig.ready()) CompanionConfig.load();
        if (!musicLoaded) {
            musicLoaded = true;
            try {
                MusicPlayer.reload();
            } catch (Throwable ignored) {
            }
        }
        try {
            if (musicKey != null) {
                while (musicKey.consumeClick()) MusicPlayer.toggle();
            }
            if (musicNextKey != null) {
                while (musicNextKey.consumeClick()) MusicPlayer.next();
            }
            if (chainKey != null) {
                while (chainKey.consumeClick()) toggleChain(mc);
            }
            if (materialSelectKey != null) {
                while (materialSelectKey.consumeClick()) {
                    // Capture is handled from the raw no-screen input event so custom bindings work there.
                }
            }
        } catch (Throwable ignored) {
        }
        MusicDuck.tick(mc);
        // 长按方向键左右（含小键盘 4/6）快进快退
        try {
            tickSeekHold(mc);
        } catch (Throwable ignored) {
        }
        try {
            normalizeKeys(mc);
        } catch (Throwable ignored) {
        }
        // 启动器 ↔ 游戏 的音乐设置同步：文件被启动器改过就搬进来
        try {
            MusicSync.useGameDir(mc);
            MusicSync.tick();
        } catch (Throwable ignored) {
        }
        // 原版制作人员名单要奏《Alpha（credits）》：本地音乐先渐隐，降到底再暂停，把声音让出去
        try {
            boolean credits = creditsScreenNow;
            if (credits != creditsHold) {
                creditsHold = credits;
                MusicPlayer.holdForCredits(credits);
                LOG.info("[xl-music] 制作人员名单" + (credits ? "开始：本地音乐渐隐让路" : "结束：音量还原"));
            }
            MusicPlayer.tickFade();
        } catch (Throwable ignored) {
        }
        // 模组字幕在画的时候把原版隐藏式字幕让开，停了再还回去
        try {
            MusicHud.tickCaptions(mc);
        } catch (Throwable ignored) {
        }
        try {
            MusicPlayer.tick();
        } catch (Throwable ignored) {
        }
        // 一进世界就开播：曲库有歌就照记忆点接着上次那首、上次那个位置放，一首都没有就让原版音乐照常响
        if (mc.player != null) {
            if (!autoPlayedInWorld) {
                autoPlayedInWorld = true;
                try {
                    if (MusicPlayer.enabled() && !MusicPlayer.playing() && MusicPlayer.count() > 0) {
                        MusicPlayer.resumeFromSave();
                    }
                } catch (Throwable ignored) {
                }
            }
        } else {
            autoPlayedInWorld = false;
        }
        // 标题屏也接着上次放：开游戏就续上，不用等进世界
        if (mc.player == null && lastScreen instanceof net.minecraft.client.gui.screens.TitleScreen && !resumedAtTitle) {
            try {
                if (MusicPlayer.enabled() && MusicPlayer.count() > 0) {
                    resumedAtTitle = true;
                    MusicPlayer.resumeFromSave();
                }
            } catch (Throwable ignored) {
            }
        }
        if (lastScreen instanceof net.minecraft.client.gui.screens.TitleScreen) openDebug(lastScreen);
        if (pendingDebug != null && mc.player != null) {
            // 进世界后等 5 秒再开：躲开演示世界的开场教学界面
            if (++pendingTicks > 100) {
                String pd = pendingDebug;
                pendingDebug = null;
                pendingTicks = 0;
                openNamed(pd, parentScreen());
            }
        } else {
            pendingTicks = 0;
        }
        HudOverlay.tick(mc);
        ReplayRecorder.tick(mc);
        if (System.getProperty("xl.replay.test") != null) {
            if (replayTestTicks < 0) replayTestTicks = 0;
            if (mc.player != null && !ReplayRecorder.recording()) {
                replayTestTicks++;
                if (!replayTestStarted && replayTestTicks > 100) {
                    replayTestStarted = true;
                    ReplayRecorder.start(mc);
                }
            }
            if (ReplayRecorder.recording() && ReplayRecorder.elapsedMs() > 8000L) {
                ReplayRecorder.stop(mc);
                mc.setScreenAndShow(new ReplayScreen(null));
            }
        }
        try { QolExtras.tick(mc); } catch (Throwable ignored) { }
        try {
            ExpeditionJournal.tick(mc);
            expeditionTickWarned = false;
        } catch (java.io.IOException e) {
            if (!expeditionTickWarned) {
                LOG.warn("[xl-expedition] 远征记录失败: {}", e.getMessage());
                expeditionTickWarned = true;
            }
        }
        if (!durSelfTest && mc.player != null) {
            durSelfTest = true;
            try {
                var fresh = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
                var worn = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
                worn.setDamageValue((int) (worn.getMaxDamage() * 0.66));
                var dying = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_SWORD);
                dying.setDamageValue(dying.getMaxDamage() - 3);
                var logs = "[xl-dur] iron_pickaxe 100%%=" + text(SalvageRules.salvageByDurability(fresh))
                        + " | 34%%=" + text(SalvageRules.salvageByDurability(worn))
                        + " | stone_sword 剩 3 耐久=" + text(SalvageRules.salvageByDurability(dying));
                LOG.info(logs);
            } catch (Throwable ignored) {
            }
        }
        try {
            PerfGovernor.tick(mc);
        RenderRange.tick(mc);
        Extreme.tick(mc);
        SuperExtreme.tick(mc);
        // 伽马值：配置里改了就立刻套到原版选项上（不动原版设置界面时也不会被反复覆盖）
        try {
            double g = CompanionClientConfig.GAMMA.get();
            if (Math.abs(g - lastGamma) > 1e-6) {
                lastGamma = g;
                Gamma.apply(g);
            }
        } catch (Throwable ignored) {
        }
            StrongholdLocator.tick(mc);
            CheatTools.tick(mc);
        } catch (Throwable ignored) {
        }
        if (panelKey == null) return;
        boolean openPanel = false;
        while (panelKey.consumeClick()) openPanel = true;
        boolean openSettings = false;
        if (settingsKey != null) {
            while (settingsKey.consumeClick()) openSettings = true;
        }
        boolean openLan = false;
        if (lanKey != null) {
            while (lanKey.consumeClick()) openLan = true;
        }
        boolean openCredits = false;
        if (creditsKey != null) {
            while (creditsKey.consumeClick()) openCredits = true;
        }
        boolean openToolbox = false;
        if (toolboxKey != null) {
            while (toolboxKey.consumeClick()) openToolbox = true;
        }
        try {
            if (openLan) {
                mc.setScreenAndShow(new LanScreen(parentScreen()));
                return;
            }
            if (openCredits) {
                Credits.open(parentScreen());
                return;
            }
            if (openToolbox) {
                mc.setScreenAndShow(new ToolboxScreen(parentScreen()));
                return;
            }
            if (mc.player == null || mc.level == null) return;
            if (openPanel) mc.setScreenAndShow(new CompanionScreen());
            else if (openSettings) mc.setScreenAndShow(new CompanionSettingsScreen());
        } catch (Throwable ignored) {
        }
    }

    private void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        var dispatcher = event.getDispatcher();

        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("xl")
                .executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null) {
                        ctx.getSource().sendSystemMessage(Component.literal("§e[xl] 面板只能在游戏内界面打开。"));
                        return 0;
                    }
                    mc.setScreenAndShow(new CompanionScreen());
                    return 1;
                })
                .then(Commands.literal("zh")
                        .then(Commands.literal("reload").executes(ctx -> {
                            int n = ChineseCommands.reload();
                            int wn = ChineseWords.reload();
                            LOG.info("[xl-zh] /xl zh reload → 整句 {} 条，逐词 {} 条，{}", n, wn, ChineseCommands.path());
                            if (n < 0) {
                                ctx.getSource().sendSystemMessage(Component.literal("§c[xl] 中文词典载入失败，沿用上一份。"));
                            } else {
                                ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 中文词典已重载：整句 " + n + " 条，逐词 " + wn + " 条。"));
                            }
                            ctx.getSource().sendSystemMessage(Component.literal("§7" + ChineseCommands.path()));
                            return n < 0 ? 0 : 1;
                        }))
                        .then(Commands.literal("path").executes(ctx -> {
                            ctx.getSource().sendSystemMessage(Component.literal("§7" + ChineseCommands.path()));
                            return 1;
                        })))
                .then(Commands.literal("info").executes(ctx -> {
                    for (String line : report()) ctx.getSource().sendSystemMessage(Component.literal(line));
                    return 1;
                }))
                .then(Commands.literal("badge")
                        .then(Commands.literal("on").executes(ctx -> {
                            CompanionConfig.setBadge(true);
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 主菜单角标已开启。"));
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            CompanionConfig.setBadge(false);
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 主菜单角标已关闭。"));
                            return 1;
                        })))
                .then(Commands.literal("color")
                        .then(Commands.argument("hex", StringArgumentType.word()).executes(ctx -> {
                            String hex = StringArgumentType.getString(ctx, "hex");
                            if (!CompanionConfig.setAccent(hex)) {
                                ctx.getSource().sendSystemMessage(Component.literal("§c[xl] 颜色格式为 6 位十六进制，例如 1FC97A。"));
                                return 0;
                            }
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 强调色已改为 #" + hex.toUpperCase() + "。"));
                            return 1;
                        })))
                .then(Commands.literal("reset").executes(ctx -> {
                    CompanionConfig.setAccent("");
                    ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 已恢复启动器自身的主题色。"));
                    return 1;
                }))
                .then(Commands.literal("hud")
                        .then(Commands.literal("on").executes(ctx -> {
                            CompanionConfig.setHud(true);
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] HUD 已开启。"));
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            CompanionConfig.setHud(false);
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] HUD 已关闭。"));
                            return 1;
                        }))
                        .then(Commands.literal("left").executes(ctx -> {
                            CompanionConfig.setHudPos("left");
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] HUD 移到左上角。"));
                            return 1;
                        }))
                        .then(Commands.literal("right").executes(ctx -> {
                            CompanionConfig.setHudPos("right");
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] HUD 移到右上角。"));
                            return 1;
                        })))
                .then(Commands.literal("lan").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.setScreenAndShow(new LanScreen(parentScreen()));
                    return 1;
                }))
                .then(Commands.literal("credits").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    Credits.open(parentScreen());
                    return 1;
                }))
                .then(Commands.literal("perf")
                        .executes(ctx -> {
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] "
                                    + PerfGovernor.statusLine(Minecraft.getInstance())));
                            return 1;
                        })
                        .then(Commands.literal("on").executes(ctx -> {
                            CompanionConfig.setPerfAuto(true);
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 自适应性能已开启：帧率下降时逐档降低画质，稳定后自动还原。"));
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            CompanionConfig.setPerfAuto(false);
                            PerfGovernor.restoreNow(Minecraft.getInstance());
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 自适应性能已关闭，画质已还原。"));
                            return 1;
                        }))
                        .then(Commands.literal("target")
                                .then(Commands.argument("fps", com.mojang.brigadier.arguments.IntegerArgumentType.integer(30, 240))
                                        .executes(ctx -> {
                                            int fps = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "fps");
                                            CompanionConfig.setPerfTarget(fps);
                                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 目标帧率设为 " + fps + "。"));
                                            return 1;
                                        }))))
                .then(Commands.literal("stronghold")
                        .executes(ctx -> {
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] " + StrongholdLocator.detail()));
                            Minecraft mc = Minecraft.getInstance();
                            if (StrongholdLocator.hasEstimate()) {
                                ctx.getSource().sendSystemMessage(Component.literal("§7[xl] " + StrongholdLocator.statusLine(mc)));
                            } else {
                                ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 打开工具箱「要塞定位」，按提示在两个整百点各扔一颗。"));
                            }
                            return 1;
                        })
                        .then(Commands.literal("open").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            mc.execute(() -> mc.setScreenAndShow(new StrongholdScreen(null)));
                            return 1;
                        }))
                        .then(Commands.literal("clear").executes(ctx -> {
                            StrongholdLocator.clear();
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 已清空投掷记录。"));
                            return 1;
                        })))
                .then(Commands.literal("cheat")
                        .executes(ctx -> {
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] " + CheatTools.toggle(Minecraft.getInstance())));
                            return 1;
                        })
                        .then(Commands.literal("on").executes(ctx -> {
                            CheatTools.enable(Minecraft.getInstance());
                            ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 作弊工具已开启：无敌 + 飞行 + 夜视。"));
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            CheatTools.disable(Minecraft.getInstance());
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 作弊工具已关闭，飞行/无敌已还原。"));
                            return 1;
                        })))
                .then(Commands.literal("toolbox").executes(ctx -> {
                    Minecraft.getInstance().setScreenAndShow(new ToolboxScreen(parentScreen()));
                    return 1;
                }))
                .then(Commands.literal("commands")
                        .executes(ctx -> {
                            Minecraft.getInstance().setScreenAndShow(new CommandBookScreen(parentScreen()));
                            return 1;
                        }))
                .then(Commands.literal("salvage").executes(ctx -> {
                    Minecraft.getInstance().setScreenAndShow(new SalvageScreen(parentScreen()));
                    return 1;
                }))
                .then(Commands.literal("coords").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null) {
                        ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 请先进入世界。"));
                        return 0;
                    }
                    String text = String.format("%.1f %.1f %.1f  %s",
                            mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.level().dimension().toString());
                    copyToClipboard(text);
                    ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 坐标已复制：§f" + text));
                    return 1;
                }))
                .then(Commands.literal("seed").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    try {
                        var server = mc.getSingleplayerServer();
                        if (server == null) {
                            ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 仅单人存档可读取种子。"));
                            return 0;
                        }
                        String seed = String.valueOf(server.overworld().getSeed());
                        copyToClipboard(seed);
                        ctx.getSource().sendSystemMessage(Component.literal("§a[xl] 世界种子已复制：§f" + seed));
                        return 1;
                    } catch (Throwable t) {
                        ctx.getSource().sendSystemMessage(Component.literal("§7[xl] 读种子失败：" + t));
                        return 0;
                    }
                }))
                .then(Commands.literal("ai").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> mc.setScreenAndShow(new AiSettingsScreen(parentScreen())));
                    return 1;
                }))
                .then(Commands.literal("settings").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null) return 0;
                    mc.setScreenAndShow(new CompanionSettingsScreen(null));
                    return 1;
                }))
                .then(Commands.literal("config").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null) return 0;
                    mc.setScreenAndShow(new CompanionSettingsScreen());
                    return 1;
                }));

        dispatcher.register(root);

        // 中文名直接挂进补全树：按 / 之后原版的补全窗口列的就是「成就」「杀死」这些纯中文，
        // 点中它拿到一个字面量，交给 ChineseCommands 翻成英文再发，所以补全不影响执行。
        for (String[] alias : CommandHints.aliases()) {
            try {
                if (dispatcher.getRoot().getChild(alias[0]) == null) {
                    dispatcher.register(Commands.literal(alias[0]).executes(ctx -> 1));
                }
            } catch (Throwable ignored) {
            }
        }

    }

    /** /xl info 的多行简报。 */
    public static java.util.List<String> report() {
        LauncherInfo.refresh();
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add("§8§m                                        ");
        out.add("§a§lXiaolizi's Companion §7v" + VERSION);
        out.add("§7启动器：§f" + (LauncherInfo.detected ? "Xiaolizi's Launcher v" + LauncherInfo.launcherVersion : "未检测到档案"));
        out.add("§7版本：§f" + LauncherInfo.versionId());
        out.add("§7分配内存：§f" + LauncherInfo.memoryText());
        out.add("§7Java：§f" + LauncherInfo.javaText());
        out.add("§7已装模组：§f" + LauncherInfo.modCount() + " 个");
        out.add("§7累计游玩：§f" + LauncherInfo.playTotalText() + " §8， 启动 " + LauncherInfo.launches + " 次");
        out.add("§7本次会话：§f" + LauncherInfo.human(sessionSeconds() * 1000L));
        out.add("§8§m                                        ");
        return out;
    }
}


























