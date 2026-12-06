package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地聊天档案：进世界后把聊天（玩家发言 + 系统提示）按世界/服务器写进
 * {@code config/xiaolizi-chat/}，界面里可以往上翻，也可以导出成带时间、玩家名、内容的日志。
 *
 * <p>只写本地文件，不上传；同一世界/服务器共用一个文件，退出重进还能接着看。</p>
 */
public final class ChatArchive {

    public record Entry(long time, String sender, String content, boolean system) {
        public String clock() {
            return CLOCK.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
        }

        public String line() {
            String who = system ? "[系统]" : "<" + sender + ">";
            return "[" + STAMP.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
                    + "] " + who + " " + content;
        }
    }

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern SAVED = Pattern.compile(
            "^\\[([^\\]]+)\\] (?:<([^>]+)>|\\[([^\\]]+)\\])\\s?(.*)$");
    private static final int MAX_ENTRIES = 4000;
    private static final long MAX_FILE_BYTES = 4L * 1024L * 1024L;

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Set<GuiMessage> SEEN =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static java.lang.reflect.Field chatListField;
    private static boolean warned;
    private static Path currentFile;
    private static String currentKey = "";
    private static int version;

    private ChatArchive() {
    }

    /** 登录新世界：清空旧列表，按新世界重新读档。 */
    public static synchronized void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        ENTRIES.clear();
        SEEN.clear();
        currentFile = null;
        currentKey = "";
        version++;
        ensureBound();
    }

    /** 退出世界：保留当前列表给界面看，但不再往旧文件里写。 */
    public static synchronized void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        currentFile = null;
        currentKey = "";
        SEEN.clear();
        version++;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        tick();
    }

    /**
     * 从原版 ChatComponent.allMessages 里捞新消息。
     *
     * <p>不依赖聊天事件：系统提示、玩家聊天、成就/死亡提示都会进这份列表，
     * 而且能区分 PLAYER / SYSTEM_SERVER。</p>
     */
    private static synchronized void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.gui == null || mc.gui.hud == null) return;
        ensureBound();
        try {
            ChatComponent chat = mc.gui.hud.getChat();
            if (chat == null) return;
            if (chatListField == null) {
                chatListField = ChatComponent.class.getDeclaredField("allMessages");
                chatListField.setAccessible(true);
            }
            Object raw = chatListField.get(chat);
            if (!(raw instanceof List<?> list)) return;
            for (Object item : list) {
                if (!(item instanceof GuiMessage message)) continue;
                if (SEEN.add(message)) {
                    record(message);
                }
            }
            SEEN.retainAll(list);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("[xl-chat] 读取原版聊天列表失败", t);
            }
        }
    }

    private static void record(GuiMessage message) {
        String full = message.content() == null ? "" : message.content().getString();
        if (message.source() == GuiMessageSource.PLAYER) {
            String[] parsed = splitPlayer(full);
            add(parsed[0], parsed[1], false);
        } else {
            add("系统", full, true);
        }
    }

    /** 玩家聊天在 ChatComponent 里已经被装饰成「<名字> 内容」，这里再拆一次。 */
    private static String[] splitPlayer(String full) {
        String text = full == null ? "" : full.trim();
        Matcher angle = Pattern.compile("^<([^>]{1,64})>\\s?(.*)$").matcher(text);
        if (angle.matches()) return new String[]{angle.group(1), angle.group(2)};
        Matcher bracket = Pattern.compile("^\\[([^\\]]{1,64})\\]\\s?(.*)$").matcher(text);
        if (bracket.matches()) return new String[]{bracket.group(1), bracket.group(2)};
        int colon = text.indexOf(": ");
        if (colon > 0 && colon <= 64) {
            return new String[]{text.substring(0, colon), text.substring(colon + 2)};
        }
        int arrow = text.indexOf(" » ");
        if (arrow > 0 && arrow <= 64) {
            return new String[]{text.substring(0, arrow), text.substring(arrow + 3)};
        }
        return new String[]{"玩家", text};
    }

    /** 当前世界/服务器对应的日志文件；没进世界时返回 null。 */
    public static synchronized Path currentFile() {
        ensureBound();
        return currentFile;
    }

    public static synchronized List<Entry> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(ENTRIES));
    }

    public static synchronized int version() {
        return version;
    }

    public static synchronized String currentKey() {
        return currentKey;
    }

    /** 把当前世界的聊天复制一份到 exports/，返回导出的文件。 */
    public static synchronized Path exportCurrent() throws IOException {
        ensureBound();
        if (currentFile == null || !Files.isRegularFile(currentFile) || Files.size(currentFile) == 0L) {
            throw new IOException("当前世界还没有聊天记录");
        }
        Path dir = exportDir();
        String name = (currentKey.isBlank() ? "chat" : currentKey) + "-"
                + FILE_STAMP.format(LocalDateTime.now()) + ".log";
        Path out = dir.resolve(name);
        Files.copy(currentFile, out, StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    /** 打开导出目录。 */
    public static boolean openExportFolder() {
        try {
            Path dir = exportDir();
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                new ProcessBuilder("explorer.exe", dir.toString()).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", dir.toString()).start();
            } else {
                new ProcessBuilder("xdg-open", dir.toString()).start();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static synchronized void ensureBound() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) return;
            String key = worldKey(mc);
            if (key.isBlank()) return;
            if (key.equals(currentKey) && currentFile != null) return;
            currentKey = key;
            Path dir = baseDir();
            currentFile = dir.resolve(safe(key) + ".log");
            LOG.info("[xl-chat] 记录到 {}", currentFile);
            ENTRIES.clear();
            loadTail(currentFile);
            version++;
        } catch (Throwable ignored) {
        }
    }

    private static void add(String sender, String content, boolean system) {
        ensureBound();
        String cleanSender = safeName(sender);
        String cleanContent = content == null ? "" : content.replaceAll("[\\r\\n]+", " ").trim();
        if (cleanContent.isEmpty()) return;
        Entry entry = new Entry(System.currentTimeMillis(), cleanSender, cleanContent, system);
        ENTRIES.add(entry);
        while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.remove(0);
        version++;
        if (currentFile != null) append(currentFile, entry);
    }

    private static void append(Path file, Entry entry) {
        try {
            Files.createDirectories(file.getParent());
            if (Files.isRegularFile(file) && Files.size(file) > MAX_FILE_BYTES) {
                Path old = file.resolveSibling(file.getFileName() + ".1");
                Files.move(file, old, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(file, entry.line() + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
        }
    }

    private static void loadTail(Path file) {
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int start = Math.max(0, lines.size() - MAX_ENTRIES);
            for (int i = start; i < lines.size(); i++) {
                Entry entry = parse(lines.get(i));
                if (entry != null) ENTRIES.add(entry);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Entry parse(String line) {
        if (line == null || line.isBlank()) return null;
        Matcher m = SAVED.matcher(line);
        if (!m.matches()) return null;
        try {
            long time = LocalDateTime.parse(m.group(1), STAMP)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            String sender = m.group(2);
            boolean system = false;
            if (sender == null) {
                sender = m.group(3);
                system = true;
            }
            return new Entry(time, sender == null ? "系统" : sender, m.group(4), system);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String worldKey(Minecraft mc) {
        if (mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null) {
            String folder = "world";
            try {
                Path root = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
                if (root != null) {
                    Path name = root.toAbsolutePath().normalize().getFileName();
                    if (name != null && !name.toString().isBlank()) folder = name.toString();
                }
            } catch (Throwable ignored) {
                try {
                    folder = mc.getSingleplayerServer().getWorldData().getLevelName();
                } catch (Throwable ignored2) {
                }
            }
            return "sp-" + folder;
        }
        ServerData server = mc.getCurrentServer();
        if (server != null) {
            return "mp-" + (server.name == null ? "server" : server.name)
                    + "-" + (server.ip == null ? "" : server.ip);
        }
        return "unknown";
    }

    private static String stripSender(String full, String sender) {
        if (full == null) return "";
        String text = full.trim();
        if (sender != null && !sender.isBlank()) {
            String a = "<" + sender + "> ";
            String b = sender + ": ";
            if (text.startsWith(a)) return text.substring(a.length());
            if (text.startsWith(b)) return text.substring(b.length());
        }
        return text;
    }

    private static String safeName(String name) {
        if (name == null || name.isBlank()) return "系统";
        return name.replaceAll("[\\r\\n\\t]+", " ").trim();
    }

    private static String safe(String key) {
        String out = key.replaceAll("[^\\p{L}\\p{N}._-]+", "_");
        out = out.replaceAll("_+", "_").replaceAll("^_|_$", "");
        if (out.isBlank()) out = "world";
        return out.length() > 72 ? out.substring(0, 72) : out;
    }

    private static Path baseDir() throws IOException {
        Path dir = Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config").resolve("xiaolizi-chat");
        Files.createDirectories(dir);
        return dir;
    }

    private static Path exportDir() throws IOException {
        Path dir = baseDir().resolve("exports");
        Files.createDirectories(dir);
        return dir;
    }
}
