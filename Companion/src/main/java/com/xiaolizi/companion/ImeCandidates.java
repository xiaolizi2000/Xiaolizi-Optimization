package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;

/**
 * 在聊天框上方自绘输入法候选词。
 *
 * <p>MC 26.3 在无边框全屏下会把 Windows 的 IME 候选窗藏到游戏窗口后面
 * （Mojang 自己的 MC-310143）。原版只画拼音预编辑串，不画候选列表，
 * 所以中文能打、但看不到选哪个字。这里直接向 imm32 读当前候选列表，
 * 用模组自己的 HUD 画出来，并支持鼠标点选。</p>
 *
 * <p>所有 Win32 调用都只从渲染线程发起；任何一步失败就整体静默关闭，
 * 绝不影响原版输入。</p>
 */
final class ImeCandidates {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");

    /** imm32 的 NI_SELECTCANDIDATESTR：按索引选中候选词。 */
    private static final int NI_SELECTCANDIDATESTR = 0x0012;
    private static final int NI_CLOSECANDIDATE = 0x0011;
    private static final int NI_COMPOSITIONSTR = 0x0015;
    private static final int CPS_CANCEL = 0x0004;
    private static final int SCS_SETSTR = 0x0001;
    /** ImmGetCompositionStringW 的 GCS_COMPSTR：读取当前拼音串。 */
    private static final int GCS_COMPSTR = 0x0008;
    private static final int MAX_SHOWN = 9;
    private static final int ROW_H = 18;

    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup IMM;
    private static final MethodHandle GET_CONTEXT;
    private static final MethodHandle CREATE_CONTEXT;
    private static final MethodHandle ASSOCIATE_CONTEXT;
    private static final MethodHandle GET_LIST;
    private static final MethodHandle NOTIFY;
    private static final MethodHandle SET_COMPOSITION;
    private static final MethodHandle GET_COMPOSITION;

    private static final boolean AVAILABLE;

    static {
        MethodHandle getContext = null;
        MethodHandle createContext = null;
        MethodHandle associateContext = null;
        MethodHandle getList = null;
        MethodHandle notify = null;
        MethodHandle setComposition = null;
        MethodHandle getComposition = null;
        SymbolLookup lookup = null;
        boolean ok = false;
        try {
            lookup = SymbolLookup.libraryLookup("imm32", Arena.global());
            getContext = LINKER.downcallHandle(
                    lookup.find("ImmGetContext").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            createContext = LINKER.downcallHandle(
                    lookup.find("ImmCreateContext").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.ADDRESS));
            associateContext = LINKER.downcallHandle(
                    lookup.find("ImmAssociateContext").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            getList = LINKER.downcallHandle(
                    lookup.find("ImmGetCandidateListW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            notify = LINKER.downcallHandle(
                    lookup.find("ImmNotifyIME").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            setComposition = LINKER.downcallHandle(
                    lookup.find("ImmSetCompositionStringW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            getComposition = LINKER.downcallHandle(
                    lookup.find("ImmGetCompositionStringW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            ok = true;
        } catch (Throwable t) {
            LOG.warn("[xl-ime] imm32 不可用，候选面板关闭: {}", t.toString());
        }
        IMM = lookup;
        GET_CONTEXT = getContext;
        CREATE_CONTEXT = createContext;
        ASSOCIATE_CONTEXT = associateContext;
        GET_LIST = getList;
        NOTIFY = notify;
        SET_COMPOSITION = setComposition;
        GET_COMPOSITION = getComposition;
        AVAILABLE = ok;
    }

    private static long context;
    private static long contextHwnd;
    private static boolean attachTried;
    private static boolean attachFailed;
    private static boolean loggedContext;
    private static boolean loggedList;
    private static boolean loggedDraw;

    private static long lastQuery;
    private static ChatScreen lastChat;
    private static long ignoreUntil;
    private static final List<String> ITEMS = new ArrayList<>();
    private static int selection;
    private static int pageStart;
    private static final List<int[]> BOUNDS = new ArrayList<>();

    private ImeCandidates() {
    }

    /** 聊天框每帧调用：更新候选并画在输入框上方。 */
    static void render(GuiGraphicsExtractor g, ChatScreen screen, Minecraft mc) {
        if (!AVAILABLE) return;
        try {
            if (lastChat != screen) {
                // 新打开的聊天框先清空，避免把走动时残留的 composition 当成候选。
                lastChat = screen;
                clear();
                lastQuery = 0L;
                ignoreUntil = System.currentTimeMillis() + 120L;
            }
            if (System.currentTimeMillis() < ignoreUntil) return;

            EditBox box = ImeFix.inputOf(screen);
            if (box == null || !box.isFocused()) {
                clear();
                return;
            }
            Window window = mc.getWindow();
            if (window == null) return;
            long hwnd = ImeFix.hwnd(window);
            if (hwnd == 0L) return;

            long now = System.currentTimeMillis();
            if (now - lastQuery >= 45L) {
                lastQuery = now;
                query(hwnd);
            }
            if (ITEMS.isEmpty()) return;

            draw(g, screen, mc.font, box);
        } catch (Throwable t) {
            if (!loggedList) {
                loggedList = true;
                LOG.warn("[xl-ime] 候选绘制失败，后续静默: {}", t.toString());
            }
            clear();
        }
    }

    /** 聊天界面被点：点中候选就选中它，返回 true 表示这次点击归我们。 */
    static boolean click(double mx, double my) {
        if (ITEMS.isEmpty() || BOUNDS.isEmpty()) return false;
        for (int i = 0; i < BOUNDS.size(); i++) {
            int[] b = BOUNDS.get(i);
            if (mx >= b[0] && mx <= b[0] + b[2] && my >= b[1] && my <= b[1] + b[3]) {
                select(b[4]);
                return true;
            }
        }
        return false;
    }

    static boolean hasCandidates() {
        return !ITEMS.isEmpty();
    }

    /**
     * 当前窗口的输入法是否正在拼写。正在拼写时空格/回车要交给输入法选词，
     * 不能被页面或搜索框当成普通空格、提交键吃掉。
     */
    static boolean isComposing(long hwnd) {
        if (!AVAILABLE || hwnd == 0L) return false;
        try {
            long ctx = contextFor(hwnd);
            if (ctx == 0L) return false;
            int length = (int) GET_COMPOSITION.invokeExact(
                    MemorySegment.ofAddress(ctx), GCS_COMPSTR,
                    MemorySegment.ofAddress(0L), 0);
            return length > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    static void clear() {
        ITEMS.clear();
        BOUNDS.clear();
        selection = 0;
        pageStart = 0;
    }

    /** 离开聊天框 / 切换界面时调用。 */
    /** 把输入法里残留的拼音/候选彻底取消，避免走动按键攒下来的内容跑到聊天框。 */
    static void cancelComposition(Minecraft mc) {
        clear();
        if (!AVAILABLE) return;
        try {
            Window window = mc.getWindow();
            if (window == null) return;
            long hwnd = ImeFix.hwnd(window);
            if (hwnd == 0L) return;
            long ctx = contextFor(hwnd);
            if (ctx == 0L) return;
            MemorySegment himc = MemorySegment.ofAddress(ctx);
            NOTIFY.invokeExact(himc, NI_COMPOSITIONSTR, CPS_CANCEL, 0);
            NOTIFY.invokeExact(himc, NI_CLOSECANDIDATE, 0, 0);
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment empty = arena.allocate(2L);
                empty.set(ValueLayout.JAVA_CHAR, 0L, '\0');
                SET_COMPOSITION.invokeExact(himc, SCS_SETSTR, empty, 2, empty, 2);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 暂时把窗口的输入法上下文摘掉，世界里按 WASD 就不会再喂给输入法。 */
    static long detachIme(long hwnd) {
        if (!AVAILABLE || hwnd == 0L) return 0L;
        try {
            MemorySegment old = (MemorySegment) ASSOCIATE_CONTEXT.invokeExact(
                    MemorySegment.ofAddress(hwnd), MemorySegment.NULL);
            return old.address();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** 回到文本框时确保窗口有可用的输入法上下文。 */
    static long ensureIme(long hwnd) {
        if (!AVAILABLE || hwnd == 0L) return 0L;
        try {
            return contextFor(hwnd);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** 回到文本框时把原来的输入法上下文接回去。 */
    static void attachIme(long hwnd, long ctx) {
        if (!AVAILABLE || hwnd == 0L || ctx == 0L) return;
        try {
            ASSOCIATE_CONTEXT.invokeExact(
                    MemorySegment.ofAddress(hwnd), MemorySegment.ofAddress(ctx));
        } catch (Throwable ignored) {
        }
    }

    static void close() {
        clear();
        lastQuery = 0L;
        lastChat = null;
    }

    private static void query(long hwnd) {
        try {
            long ctx = contextFor(hwnd);
            if (ctx == 0L) {
                clear();
                return;
            }
            MemorySegment himc = MemorySegment.ofAddress(ctx);
            int size = (int) GET_LIST.invokeExact(himc, 0, MemorySegment.NULL, 0);
            if (size <= 0) {
                clear();
                return;
            }
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment buf = arena.allocate(size);
                int got = (int) GET_LIST.invokeExact(himc, 0, buf, size);
                if (got <= 0) {
                    clear();
                    return;
                }
                int count = buf.get(ValueLayout.JAVA_INT, 8L);
                int sel = buf.get(ValueLayout.JAVA_INT, 12L);
                int page = buf.get(ValueLayout.JAVA_INT, 16L);
                if (count <= 0) {
                    clear();
                    return;
                }
                List<String> next = new ArrayList<>(Math.min(count, 16));
                for (int i = 0; i < count && i < 16; i++) {
                    int offset = buf.get(ValueLayout.JAVA_INT, 24L + i * 4L);
                    if (offset <= 0 || offset >= size) continue;
                    MemorySegment text = buf.asSlice(offset);
                    StringBuilder sb = new StringBuilder();
                    for (long p = 0; p + 2 <= size - offset && sb.length() < 64; p += 2) {
                        char ch = text.get(ValueLayout.JAVA_CHAR, p);
                        if (ch == 0) break;
                        sb.append(ch);
                    }
                    if (sb.length() > 0) next.add(sb.toString());
                }
                ITEMS.clear();
                ITEMS.addAll(next);
                selection = Math.max(0, Math.min(sel, ITEMS.size() - 1));
                pageStart = Math.max(0, page);
                if (!loggedList) {
                    loggedList = true;
                    LOG.info("[xl-ime] 读到候选 count={} sel={} page={} items={}", count, sel, page, ITEMS);
                }
            }
        } catch (Throwable t) {
            if (!loggedList) {
                loggedList = true;
                LOG.warn("[xl-ime] 读取候选失败，后续静默: {}", t.toString());
            }
            clear();
        }
    }

    private static long contextFor(long hwnd) {
        try {
            if (context != 0L && contextHwnd == hwnd) return context;
            contextHwnd = hwnd;
            MemorySegment ctxSeg = (MemorySegment) GET_CONTEXT.invokeExact(MemorySegment.ofAddress(hwnd));
            context = ctxSeg.address();
            if (!loggedContext) {
                loggedContext = true;
                LOG.info("[xl-ime] hwnd={} context={}", hwnd, context);
            }
            if (context == 0L && !attachTried) {
                attachTried = true;
                MemorySegment createdSeg = (MemorySegment) CREATE_CONTEXT.invokeExact();
                long created = createdSeg.address();
                if (created != 0L) {
                    MemorySegment oldSeg = (MemorySegment) ASSOCIATE_CONTEXT.invokeExact(
                            MemorySegment.ofAddress(hwnd), MemorySegment.ofAddress(created));
                    long old = oldSeg.address();
                    MemorySegment nowSeg = (MemorySegment) GET_CONTEXT.invokeExact(MemorySegment.ofAddress(hwnd));
                    context = nowSeg.address();
                    LOG.info("[xl-ime] 关联 IMM 上下文 old={} created={} now={}", old, created, context);
                } else {
                    attachFailed = true;
                    LOG.warn("[xl-ime] ImmCreateContext 返回 0");
                }
            }
            return context;
        } catch (Throwable t) {
            if (!attachFailed) {
                attachFailed = true;
                LOG.warn("[xl-ime] 获取 IMM 上下文失败: {}", t.toString());
            }
            return 0L;
        }
    }

    private static void select(int index) {
        try {
            if (context == 0L) return;
            int absolute = pageStart + Math.max(0, index);
            int ok = (int) NOTIFY.invokeExact(
                    MemorySegment.ofAddress(context), NI_SELECTCANDIDATESTR, 0, absolute);
            LOG.info("[xl-ime] 选中候选 {} -> {} (ok={})", index, absolute, ok);
        } catch (Throwable t) {
            LOG.warn("[xl-ime] 选中候选失败: {}", t.toString());
        } finally {
            clear();
        }
    }

    private static void draw(GuiGraphicsExtractor g, ChatScreen screen, Font font, EditBox box) {
        BOUNDS.clear();
        int n = Math.min(ITEMS.size(), MAX_SHOWN);

        // 每项宽度按文字算，最多 5 个一行；一行放不下就减列，绝不越过面板。
        int inner = 6;
        int gap = 4;
        int itemH = 14;
        int maxW = Math.max(40, screen.width - 8);
        int innerW = Math.max(20, maxW - inner * 2);

        int[] widths = new int[n];
        for (int i = 0; i < n; i++) {
            widths[i] = Math.min(font.width(ITEMS.get(i)) + 16, innerW);
        }

        int cols = Math.min(5, n);
        int rows;
        while (true) {
            rows = (n + cols - 1) / cols;
            int widest = 0;
            for (int r = 0; r < rows; r++) {
                int w = 0;
                for (int c = 0; c < cols; c++) {
                    int i = r * cols + c;
                    if (i >= n) break;
                    w += widths[i];
                    if (c > 0) w += gap;
                }
                widest = Math.max(widest, w);
            }
            if (widest <= innerW || cols == 1) break;
            cols--;
        }

        // 单行只有一个超长候选时，格子也不能宽过屏幕。
        for (int i = 0; i < n; i++) widths[i] = Math.min(widths[i], innerW);

        int panelW = inner * 2;
        for (int r = 0; r < rows; r++) {
            int w = 0;
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i >= n) break;
                w += widths[i];
                if (c > 0) w += gap;
            }
            panelW = Math.max(panelW, inner * 2 + w);
        }
        panelW = Math.min(panelW, maxW);

        int panelH = rows * itemH + (rows - 1) * 2 + inner * 2;
        int x = 4;
        // 输入框上方要留给官方候选栏/预编辑条，面板再往上让开，不覆盖它。
        int officialBarSpace = 46;
        int y = Math.max(4, box.getY() - panelH - officialBarSpace);

        if (!loggedDraw) {
            loggedDraw = true;
            LOG.info("[xl-ime] 绘制候选 n={} screen={}x{} boxY={} panel={},{} {}x{}",
                    n, screen.width, screen.height, box.getY(), x, y, panelW, panelH);
        }

        Paint.roundRect(g, x, y, panelW, panelH, 5, 0xE0101416);
        Paint.roundRect(g, x, y, 2, panelH, 1, 0xFF1FC97A);
        Paint.roundRect(g, x, y, panelW, 1, 1, 0x30FFFFFF);

        int cy = y + inner;
        for (int r = 0; r < rows; r++) {
            int cx = x + inner;
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i >= n) break;
                int w = widths[i];
                boolean selected = i == selection;
                if (selected) {
                    Paint.roundRect(g, cx, cy - 1, w, itemH, 3, 0x331FC97A);
                }
                String num = String.valueOf(i + 1);
                g.text(font, num, cx + 3, cy + 3, selected ? 0xFF1FC97A : 0xFF5E736C, false);
                String text = fit(font, ITEMS.get(i), Math.max(1, w - 15));
                g.text(font, text, cx + 12, cy + 3, selected ? 0xFFE8FFF4 : 0xFFD8E6E0, false);
                BOUNDS.add(new int[]{cx, cy - 1, w, itemH, i});
                cx += w + gap;
            }
            cy += itemH + 2;
        }
    }

    /** 候选太长时截断加省略号，避免越过自己的格子压到旁边的候选。 */
    private static String fit(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String dots = "…";
        int room = maxWidth - font.width(dots);
        if (room <= 0) return font.plainSubstrByWidth(dots, maxWidth);
        return font.plainSubstrByWidth(text, room) + dots;
    }
}
