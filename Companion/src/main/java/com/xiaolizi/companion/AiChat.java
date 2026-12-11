package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 聊天栏里用 # 开头的消息直接交给大模型，不再发到服务器。
 *
 * <p>接口按 OpenAI 兼容格式走：{@code POST <base>/v1/chat/completions}。
 * 模型可以在回复末尾写 {@code [[cmd:time set day]]} 来让客户端替它发一条游戏指令；
 * 只有玩家明确要求操作游戏时才应该这么做，设置里也能一键关掉执行权限。</p>
 */
public final class AiChat {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "xl-ai-chat");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);
    private static final List<Turn> HISTORY = new ArrayList<>();
    private static volatile String lastTest = "";
    private static final int MAX_HISTORY = 8;
    private static final Pattern CMD_TAG = Pattern.compile(
            "\\[\\[cmd:([^\\]\\r\\n]{1,200})\\]\\]|<cmd>([^<\\r\\n]{1,200})</cmd>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SAY_TAG = Pattern.compile(
            "\\[\\[say:([^\\]\\r\\n]{1,220})\\]\\]|<say>([^<\\r\\n]{1,220})</say>",
            Pattern.CASE_INSENSITIVE);
    private static final int MAX_CHAT_CHARS = 220;
    private static final int MAX_REPLY_LINES = 10;
    private static final int MAX_LINE_CHARS = 220;

    private record Turn(String role, String content) {
    }

    private AiChat() {
    }

    /**
     * @return true 表示这条消息已经被 AI 接管，调用方应取消原版发送。
     */
    public static boolean handle(String raw) {
        if (raw == null || !raw.startsWith("#")) return false;
        String text = raw.substring(1).trim();
        if (text.isEmpty() || "help".equalsIgnoreCase(text) || "帮助".equals(text)) {
            help();
            return true;
        }
        if ("clear".equalsIgnoreCase(text) || "reset".equalsIgnoreCase(text)
                || "清空".equals(text) || "新对话".equals(text)) {
            HISTORY.clear();
            say("§a对话已清空，可以重新开始。");
            return true;
        }
        if ("status".equalsIgnoreCase(text) || "状态".equals(text)) {
            status();
            return true;
        }
        if (BUSY.get()) {
            say("§e上一条还在等回复，稍等一下。");
            return true;
        }
        String problem = configProblem();
        if (problem != null) {
            say("§c" + problem);
            return true;
        }
        HISTORY.add(new Turn("user", text));
        trimHistory();
        BUSY.set(true);
        say("§7[AI] 正在思考…");
        POOL.submit(() -> {
            try {
                String reply = request(HISTORY);
                Minecraft.getInstance().execute(() -> deliver(reply));
            } catch (Throwable t) {
                String reason = shortReason(t);
                LOG.warn("[xl-ai] 请求失败：{}", reason);
                Minecraft.getInstance().execute(() -> {
                    HISTORY.remove(HISTORY.size() - 1);
                    say("§c[AI] 请求失败：" + reason);
                    say("§7检查 API 地址、Key、模型名和网络；用 §f/xl ai §7打开设置。");
                });
            } finally {
                BUSY.set(false);
            }
        });
        return true;
    }

    /** 设置页的「测试连接」。 */
    public static void test() {
        if (BUSY.get()) {
            say("§e上一条还在等回复，稍等一下。");
            return;
        }
        String problem = configProblem();
        if (problem != null) {
            lastTest = problem;
            say("§c" + problem);
            return;
        }
        BUSY.set(true);
        lastTest = "正在请求模型…";
        say("§7[AI] 正在测试连接…");
        POOL.submit(() -> {
            try {
                String reply = request(List.of(new Turn("user", "只回复两个字：可用")));
                lastTest = "连接成功：" + oneLine(reply);
                Minecraft.getInstance().execute(() -> {
                    say("§a[AI] 连接成功：§f" + oneLine(reply));
                    say("§7模型 " + CompanionConfig.aiModel() + "，地址 " + CompanionConfig.aiBaseUrl());
                });
            } catch (Throwable t) {
                String reason = shortReason(t);
                lastTest = "连接失败：" + reason;
                LOG.warn("[xl-ai] 测试失败：{}", reason);
                Minecraft.getInstance().execute(() -> say("§c[AI] 连接失败：" + reason));
            } finally {
                BUSY.set(false);
            }
        });
    }

    /** 设置页每帧读一次，这样测试结果不用退出去看聊天栏。 */
    public static String lastTest() {
        return lastTest;
    }

    private static String configProblem() {
        if (CompanionConfig.aiBaseUrl().isEmpty()) {
            return "还没配置大模型接口：按 F7 打开工具箱 → AI 对话，或输入 /xl ai。";
        }
        if (CompanionConfig.aiModel().isEmpty()) return "还没填模型名。";
        return null;
    }

    private static void status() {
        String url = CompanionConfig.aiBaseUrl();
        say("§b[AI] §f" + (url.isEmpty() ? "未配置接口" : url));
        say("§7模型：§f" + CompanionConfig.aiModel()
                + "　§7Key：§f" + (CompanionConfig.aiApiKey().isEmpty() ? "未填" : "已填")
                + "　§7指令：§f" + (CompanionConfig.aiCommands() ? "允许" : "关闭")
                + "　§7公屏：§f" + (CompanionConfig.aiChat() ? "允许" : "关闭"));
        say("§7历史 " + (HISTORY.size() / 2) + " 轮；输入 §f#清空 §7重置。");
    }

    private static void help() {
        say("§b[AI] 用法：");
        say("§f#问题 §7→ 直接问模型，例如 §f#钻石一般在哪层");
        say("§f#让它把时间改成白天 §7→ 模型可回一条指令并在客户端执行");
        say("§f#帮我在公屏说晚上好 §7→ 模型可发一条公屏聊天");
        say("§f#清空 §7→ 忘掉之前的对话；§f#状态 §7→ 看接口配置");
        say("§7配置：§f/xl ai §7（或 F7 工具箱 → AI 对话）");
    }

    // ---------------------------------------------------------------- 请求

    private static String request(List<Turn> turns) throws Exception {
        String endpoint = endpoint(CompanionConfig.aiBaseUrl());
        JsonObject body = new JsonObject();
        body.addProperty("model", CompanionConfig.aiModel());
        body.addProperty("stream", false);
        body.addProperty("temperature", 0.6);
        body.addProperty("max_tokens", 700);

        JsonArray messages = new JsonArray();
        JsonObject system = new JsonObject();
        system.addProperty("role", "system");
        system.addProperty("content", systemPrompt());
        messages.add(system);
        for (Turn turn : turns) {
            JsonObject msg = new JsonObject();
            msg.addProperty("role", turn.role());
            msg.addProperty("content", turn.content());
            messages.add(msg);
        }
        body.add("messages", messages);

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(35))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "XiaoliziCompanion/1.4.1")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        String key = CompanionConfig.aiApiKey();
        if (!key.isEmpty()) builder.header("Authorization", "Bearer " + key);

        HttpResponse<String> response = HTTP.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String raw = response.body() == null ? "" : response.body();
        if (response.statusCode() / 100 != 2) {
            throw new IllegalException(httpError(response.statusCode(), raw));
        }
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        JsonElement error = root.get("error");
        if (error != null && !error.isJsonNull()) {
            String message = error.isJsonObject() && error.getAsJsonObject().has("message")
                    ? error.getAsJsonObject().get("message").getAsString()
                    : error.toString();
            throw new IllegalException(message);
        }
        JsonArray choices = root.has("choices") && root.get("choices").isJsonArray()
                ? root.getAsJsonArray("choices") : null;
        if (choices == null || choices.isEmpty()) throw new IllegalException("返回里没有 choices");
        JsonObject choice = choices.get(0).getAsJsonObject();
        if (choice.has("message") && choice.get("message").isJsonObject()) {
            String text = content(choice.getAsJsonObject("message"));
            if (!text.isBlank()) return text;
        }
        if (choice.has("text")) return choice.get("text").getAsString();
        throw new IllegalException("返回里没有正文");
    }

    private static String content(JsonObject message) {
        JsonElement element = message.get("content");
        if (element == null || element.isJsonNull()) return "";
        if (element.isJsonPrimitive()) return element.getAsString();
        if (!element.isJsonArray()) return "";
        StringBuilder out = new StringBuilder();
        for (JsonElement part : element.getAsJsonArray()) {
            if (!part.isJsonObject()) continue;
            JsonObject obj = part.getAsJsonObject();
            if (obj.has("text") && obj.get("text").isJsonPrimitive()) {
                out.append(obj.get("text").getAsString());
            }
        }
        return out.toString();
    }

    private static String endpoint(String base) {
        String url = base.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.endsWith("/chat/completions")) return url;
        if (url.endsWith("/v1")) return url + "/chat/completions";
        if (url.contains("/api/v3")) return url + "/chat/completions";
        return url + "/v1/chat/completions";
    }

    private static String httpError(int status, String raw) {
        try {
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            JsonObject error = root.has("error") && root.get("error").isJsonObject()
                    ? root.getAsJsonObject("error") : null;
            if (error != null && error.has("message")) {
                return "HTTP " + status + "：" + error.get("message").getAsString();
            }
        } catch (Throwable ignored) {
        }
        String clean = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        if (clean.length() > 180) clean = clean.substring(0, 180) + "…";
        return "HTTP " + status + (clean.isEmpty() ? "" : "：" + clean);
    }

    // ---------------------------------------------------------------- 显示与指令

    private static void deliver(String reply) {
        String text = reply == null ? "" : reply;
        List<String> commands = new ArrayList<>();
        Matcher matcher = CMD_TAG.matcher(text);
        while (matcher.find() && commands.size() < 3) {
            String command = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (command != null && !command.isBlank()) commands.add(command.trim());
        }
        text = matcher.replaceAll("");
        List<String> chats = new ArrayList<>();
        Matcher sayMatcher = SAY_TAG.matcher(text);
        while (sayMatcher.find() && chats.size() < 3) {
            String message = sayMatcher.group(1) != null ? sayMatcher.group(1) : sayMatcher.group(2);
            if (message != null && !message.isBlank()) chats.add(message.trim());
        }
        text = sayMatcher.replaceAll("");
        text = text.replace("```", "").replace("**", "").replace("`", "").replace("§", "").trim();
        if (text.isEmpty() && commands.isEmpty() && chats.isEmpty()) {
            say("§e[AI] 模型没有返回正文。");
            return;
        }
        HISTORY.add(new Turn("assistant", reply == null ? "" : reply));
        trimHistory();
        if (!text.isEmpty()) sendLong(text);
        for (String command : commands) runCommand(command);
        for (String chat : chats) sendChat(chat);
    }

    private static void runCommand(String raw) {
        String command = raw.trim();
        while (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isEmpty()) return;
        if (!CompanionConfig.aiCommands()) {
            say("§7[AI] 生成了一条指令，但执行权限在设置里关着：§f/" + oneLine(command));
            return;
        }
        String head = command.split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (isProtected(head)) {
            say("§c[AI] 出于安全拦截了管理指令：§f/" + oneLine(command));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) {
            say("§7[AI] 当前不在世界内，指令没有发送。");
            return;
        }
        try {
            say("§b[AI 指令] §f/" + oneLine(command));
            mc.player.connection.sendCommand(command);
        } catch (Throwable t) {
            say("§c[AI 指令] 发送失败：" + shortReason(t));
        }
    }

    private static boolean isProtected(String head) {
        return switch (head) {
            case "stop", "ban", "ban-ip", "pardon", "kick", "op", "deop", "whitelist" -> true;
            default -> false;
        };
    }

    private static void sendChat(String raw) {
        String message = raw == null ? "" : raw.replace('\n', ' ').replace('\r', ' ')
                .replace("§", "").trim();
        if (message.isEmpty()) return;
        if (message.length() > MAX_CHAT_CHARS) message = message.substring(0, MAX_CHAT_CHARS);
        if (!CompanionConfig.aiChat()) {
            say("§7[AI] 生成了一条公屏聊天，但发送权限在设置里关着：§f" + oneLine(message));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) {
            say("§7[AI] 当前不在世界内，聊天没有发送。");
            return;
        }
        try {
            say("§b[AI 聊天] §f" + oneLine(message));
            mc.player.connection.sendChat(message);
        } catch (Throwable t) {
            say("§c[AI 聊天] 发送失败：" + shortReason(t));
        }
    }

    /** 一条长回复拆成几行，避免整段挤在聊天栏一行里。 */
    private static void sendLong(String text) {
        List<String> lines = new ArrayList<>();
        String remaining = text;
        while (!remaining.isEmpty() && lines.size() < MAX_REPLY_LINES) {
            if (remaining.length() <= MAX_LINE_CHARS) {
                lines.add(remaining);
                break;
            }
            int cut = remaining.lastIndexOf('\n', MAX_LINE_CHARS);
            if (cut <= 0) cut = remaining.lastIndexOf(' ', MAX_LINE_CHARS);
            if (cut <= 0) cut = MAX_LINE_CHARS;
            lines.add(remaining.substring(0, cut).trim());
            remaining = remaining.substring(cut).trim();
        }
        if (!remaining.isEmpty()) lines.add("…");
        for (String line : lines) {
            if (!line.isEmpty()) say("§b[AI] §f" + line);
        }
    }

    private static String oneLine(String text) {
        String clean = text == null ? "" : text.replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() > 120 ? clean.substring(0, 120) + "…" : clean;
    }

    private static String shortReason(Throwable t) {
        String text = t == null ? "未知错误" : (t.getMessage() == null ? t.toString() : t.getMessage());
        return oneLine(text.replaceAll("(?i)(sk-[a-z0-9_-]{6,})", "sk-***"));
    }

    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(text));
        }
    }

    private static void trimHistory() {
        while (HISTORY.size() > MAX_HISTORY) HISTORY.remove(0);
    }

    // ---------------------------------------------------------------- 上下文

    private static String systemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("你是 Xiaolizi's Companion 里的 Minecraft AI 助手。")
                .append("优先按 Minecraft Java 版 26.3 的知识回答；区分 Java 版和基岩版，不确定就直说。")
                .append("用简体中文回答，直接、简短，聊天栏里不显示 Markdown 表格和代码块。")
                .append("你可以看到下面这份玩家状态，但看不到具体地形方块，不要编造坐标或方块。")
                .append("\n\n如果玩家明确要求你操作游戏（改时间、天气、传送、给物品等），")
                .append("可以在回复最后单独一行写一条指令，格式 [[cmd:time set day]]，不要带斜杠，一次最多 3 条。")
                .append("如果玩家明确要求你在公屏发言、转告或聊天，可以写 [[say:要发送的内容]]，一次最多 3 条，不要带斜杠。")
                .append("玩家没有要求操作或发言时，不要输出指令/公屏标签。只能输出 Minecraft Java 指令，不要执行封禁、踢人、OP 这类服务器管理操作。");
        String persona = CompanionConfig.aiPersona();
        if (!persona.isEmpty()) {
            sb.append("\n\n玩家额外设定：").append(persona);
        }
        sb.append("\n\n当前状态：\n").append(gameContext());
        return sb.toString();
    }

    private static String gameContext() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return "玩家不在世界内（当前在菜单界面）。";
        StringBuilder sb = new StringBuilder();
        sb.append("玩家：").append(mc.player.getName().getString()).append('\n');
        sb.append("维度：").append(mc.player.level().dimension().toString()).append('\n');
        sb.append(String.format(Locale.ROOT, "坐标：%.1f %.1f %.1f%n",
                mc.player.getX(), mc.player.getY(), mc.player.getZ()));
        sb.append(String.format(Locale.ROOT, "生命：%.1f/20　饥饿：%d/20%n",
                mc.player.getHealth(), mc.player.getFoodData().getFoodLevel()));
        var held = mc.player.getMainHandItem();
        sb.append("主手：").append(held.isEmpty() ? "空手"
                : held.getHoverName().getString() + " ×" + held.getCount()).append('\n');
        sb.append("本地音乐：").append(MusicPlayer.playing() && MusicPlayer.current() != null
                ? MusicPlayer.current().title() : "未播放");
        return sb.toString();
    }

    /** 给自己一个明确的错误类型，方便把服务端的说明原样给玩家看。 */
    private static final class IllegalException extends Exception {
        IllegalException(String message) {
            super(message);
        }
    }
}
