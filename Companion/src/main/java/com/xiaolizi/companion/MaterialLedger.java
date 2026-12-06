package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Session-local blueprint comparison using coordinates selected from the crosshair. */
public final class MaterialLedger {

    public enum Stage {
        OFF,
        BLUEPRINT_FIRST,
        BLUEPRINT_SECOND,
        TARGET_FIRST,
        TARGET_SECOND,
        READY
    }

    public record MaterialCount(String id, String name, int required, int placed) {
        public int missing() {
            return Math.max(0, required - placed);
        }
    }

    private static final int MAX_VOLUME = 32_768;
    private static Stage stage = Stage.OFF;
    private static BlockPos blueprintFirst;
    private static BlockPos blueprintSecond;
    private static BlockPos targetFirst;
    private static BlockPos targetSecond;
    private static String blueprintDimension;
    private static String targetDimension;
    private static int width;
    private static int height;
    private static int depth;
    private static List<BlockState> blueprint = List.of();
    private static List<MaterialCount> counts = List.of();
    private static String status = "先采集蓝图区域";

    private MaterialLedger() {
    }

    public static Stage stage() {
        return stage;
    }

    public static boolean selecting() {
        return stage != Stage.OFF && stage != Stage.READY;
    }

    public static String status() {
        return status;
    }

    public static List<MaterialCount> counts() {
        return counts;
    }

    public static int volume() {
        return width * height * depth;
    }

    public static void beginBlueprint() {
        clear();
        stage = Stage.BLUEPRINT_FIRST;
        status = "蓝图角点 1/2：准星瞄准方块，按 G 记录";
    }

    public static void beginTarget() {
        if (blueprint.isEmpty()) {
            status = "请先采集有效蓝图";
            return;
        }
        targetFirst = null;
        targetSecond = null;
        counts = List.of();
        stage = Stage.TARGET_FIRST;
        status = "施工区角点 1/2：准星瞄准方块，按 G 记录";
    }

    public static void stopSelection() {
        if (selecting()) {
            stage = blueprint.isEmpty() ? Stage.OFF : Stage.READY;
            status = "已退出选取模式";
        }
    }

    public static void capture(Minecraft mc) {
        if (!selecting()) return;
        if (mc.player == null || mc.level == null) {
            status = "请先进入世界再选取方块";
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            status = "准星没有指向方块";
            return;
        }
        BlockPos pos = hit.getBlockPos().immutable();
        if (mc.level.getBlockState(pos).isAir()) {
            status = "不能将空气方块作为区域角点";
            return;
        }
        String dimension = mc.level.dimension().toString();
        switch (stage) {
            case BLUEPRINT_FIRST -> {
                blueprintFirst = pos;
                blueprintDimension = dimension;
                stage = Stage.BLUEPRINT_SECOND;
                status = coordinate("蓝图角点 1/2 已记录", pos);
            }
            case BLUEPRINT_SECOND -> {
                if (!dimension.equals(blueprintDimension)) {
                    status = "维度已变化，请重新记录蓝图";
                    return;
                }
                blueprintSecond = pos;
                if (!captureBlueprint(mc)) return;
                stage = Stage.READY;
                status = "蓝图已采集 " + volume() + " 格；现在开始记录施工区";
            }
            case TARGET_FIRST -> {
                if (!dimension.equals(blueprintDimension)) {
                    status = "施工区必须与蓝图在同一维度";
                    return;
                }
                targetFirst = pos;
                targetDimension = dimension;
                stage = Stage.TARGET_SECOND;
                status = coordinate("施工区角点 1/2 已记录", pos);
            }
            case TARGET_SECOND -> {
                if (!dimension.equals(targetDimension)) {
                    status = "维度已变化，请重新记录施工区";
                    return;
                }
                targetSecond = pos;
                compare(mc);
            }
            default -> {
            }
        }
    }

    private static boolean captureBlueprint(Minecraft mc) {
        int nextWidth = Math.abs(blueprintSecond.getX() - blueprintFirst.getX()) + 1;
        int nextHeight = Math.abs(blueprintSecond.getY() - blueprintFirst.getY()) + 1;
        int nextDepth = Math.abs(blueprintSecond.getZ() - blueprintFirst.getZ()) + 1;
        long volume = (long) nextWidth * nextHeight * nextDepth;
        if (volume > MAX_VOLUME) {
            status = "蓝图区域 " + volume + " 格，超过上限 " + MAX_VOLUME + "；请缩小范围";
            blueprintFirst = null;
            blueprintSecond = null;
            stage = Stage.BLUEPRINT_FIRST;
            return false;
        }
        List<BlockState> states = new ArrayList<>((int) volume);
        BlockPos min = min(blueprintFirst, blueprintSecond);
        for (int y = 0; y < nextHeight; y++) {
            for (int z = 0; z < nextDepth; z++) {
                for (int x = 0; x < nextWidth; x++) {
                    BlockPos pos = min.offset(x, y, z);
                    if (!mc.level.hasChunkAt(pos)) {
                        status = "蓝图区域包含未加载区块，请靠近区域后重试";
                        blueprintFirst = null;
                        blueprintSecond = null;
                        stage = Stage.BLUEPRINT_FIRST;
                        return false;
                    }
                    states.add(mc.level.getBlockState(pos));
                }
            }
        }
        width = nextWidth;
        height = nextHeight;
        depth = nextDepth;
        blueprint = List.copyOf(states);
        counts = List.of();
        return true;
    }

    private static void compare(Minecraft mc) {
        int targetWidth = Math.abs(targetSecond.getX() - targetFirst.getX()) + 1;
        int targetHeight = Math.abs(targetSecond.getY() - targetFirst.getY()) + 1;
        int targetDepth = Math.abs(targetSecond.getZ() - targetFirst.getZ()) + 1;
        if (targetWidth != width || targetHeight != height || targetDepth != depth) {
            stage = Stage.TARGET_FIRST;
            targetFirst = null;
            targetSecond = null;
            status = String.format("施工区尺寸需为 %d×%d×%d 格；请重新选择施工区", width, height, depth);
            return;
        }
        if (!mc.level.dimension().toString().equals(blueprintDimension)
                || !mc.level.dimension().toString().equals(targetDimension)) {
            stage = Stage.TARGET_FIRST;
            targetFirst = null;
            targetSecond = null;
            status = "当前维度与蓝图不符，请在蓝图所在维度重选施工区";
            return;
        }

        BlockPos min = min(targetFirst, targetSecond);
        Map<String, int[]> totals = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0; x < width; x++) {
                    BlockPos pos = min.offset(x, y, z);
                    if (!mc.level.hasChunkAt(pos)) {
                        status = "施工区包含未加载区块；请靠近区域后刷新";
                        stage = Stage.TARGET_FIRST;
                        targetFirst = null;
                        targetSecond = null;
                        return;
                    }
                    BlockState expected = blueprint.get(index(x, y, z));
                    Item item = expected.getBlock().asItem();
                    if (expected.isAir() || item == null || item == net.minecraft.world.item.Items.AIR) continue;
                    String id = BuiltInRegistries.ITEM.getKey(item).toString();
                    int[] amount = totals.computeIfAbsent(id, ignored -> new int[2]);
                    names.computeIfAbsent(id, ignored -> new ItemStack(item).getHoverName().getString());
                    amount[0]++;
                    if (mc.level.getBlockState(pos).equals(expected)) amount[1]++;
                }
            }
        }
        List<MaterialCount> result = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : totals.entrySet()) {
            result.add(new MaterialCount(entry.getKey(), names.get(entry.getKey()),
                    entry.getValue()[0], entry.getValue()[1]));
        }
        result.sort((a, b) -> Integer.compare(b.missing(), a.missing()));
        counts = List.copyOf(result);
        stage = Stage.READY;
        status = String.format("对照完成：%d 种材料，已放 %d 格，缺少 %d 格",
                counts.size(), counts.stream().mapToInt(MaterialCount::placed).sum(),
                counts.stream().mapToInt(MaterialCount::missing).sum());
    }

    public static void refresh(Minecraft mc) {
        if (stage == Stage.READY && targetFirst != null && targetSecond != null) compare(mc);
    }

    private static int index(int x, int y, int z) {
        return (y * depth + z) * width + x;
    }

    private static BlockPos min(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()));
    }

    private static String coordinate(String label, BlockPos pos) {
        return label + "，X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ();
    }

    public static String aimStatus(Minecraft mc) {
        if (!selecting()) return "";
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            return "白框方块 X " + pos.getX() + " Y " + pos.getY() + " Z " + pos.getZ() + "，按 G 记录";
        }
        return "准星瞄准方块，按 G 记录角点";
    }

    public static void clear() {
        stage = Stage.OFF;
        blueprintFirst = null;
        blueprintSecond = null;
        targetFirst = null;
        targetSecond = null;
        blueprintDimension = null;
        targetDimension = null;
        width = 0;
        height = 0;
        depth = 0;
        blueprint = List.of();
        counts = List.of();
        status = "先采集蓝图区域";
    }
}
