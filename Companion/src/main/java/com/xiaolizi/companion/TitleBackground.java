package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.jcodec.api.FrameGrab;
import org.jcodec.api.PictureWithMetadata;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.scale.AWTUtil;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;

/** Loads still images or loops MP4 frames as a dynamic title-screen texture. */
public final class TitleBackground {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-title-background");
    private static final Identifier TEXTURE_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "title_background");
    private static volatile String activePath = "";
    private static volatile boolean decoding;
    private static volatile long decoderGeneration;
    private static volatile VideoFrame pendingFrame;
    private static DynamicTexture texture;
    private static int uploadedFrame = -1;
    private static int nextFrameId;

    private record VideoFrame(int width, int height, int[] argb, int id) {
    }

    private TitleBackground() {
    }

    public static void render(GuiGraphicsExtractor graphics, int screenWidth, int screenHeight) {
        String path = configuredPath();
        if (path.isBlank()) {
            if (!activePath.isBlank()) reset();
            return;
        }
        if (!path.equals(activePath)) load(path);
        uploadPendingVideoFrame();
        if (texture == null) return;

        double screenAspect = screenWidth / (double) screenHeight;
        double textureAspect = texture.getPixels().getWidth() / (double) texture.getPixels().getHeight();
        float u = 0;
        float v = 0;
        float uWidth = 1;
        float vHeight = 1;
        if (textureAspect > screenAspect) {
            uWidth = (float) (screenAspect / textureAspect);
            u = (1 - uWidth) / 2;
        } else {
            vHeight = (float) (textureAspect / screenAspect);
            v = (1 - vHeight) / 2;
        }
        // blit 的 8 参重载最后四个是 u0/u1/v0/v1 端点，不是 u/v + 宽高
        graphics.blit(TEXTURE_ID, 0, 0, screenWidth, screenHeight,
                u, u + uWidth, v, v + vHeight);
        int dim = 48;
        try {
            dim = Math.max(0, Math.min(120, CompanionClientConfig.TITLE_DIM.get()));
        } catch (Throwable ignored) {
        }
        if (dim > 0) {
            float m = Theme.morph();
            int alpha = Math.round(dim + (255 - dim) * 0.42f * m);
            int rgb = Paint.mix(0x000000, 0xFFFFFF, m);
            graphics.fill(0, 0, screenWidth, screenHeight, Paint.withAlpha(rgb, alpha));
        }
    }

    /** Stop decoding when another screen replaces the title screen. */
    public static void deactivate() {
        if (!activePath.isBlank()) reset();
    }

    private static String configuredPath() {
        try {
            return CompanionClientConfig.TITLE_BACKGROUND.get().trim();
        } catch (RuntimeException e) {
            LOG.warn("[xl-title] 读取标题背景配置失败", e);
            return "";
        }
    }

    private static void load(String path) {
        reset();
        activePath = path;
        File file = new File(path);
        String extension = extension(file.getName());
        if (!file.isFile()) {
            LOG.warn("[xl-title] 标题背景文件不存在：{}", file.getAbsolutePath());
            return;
        }
        if ("mp4".equals(extension)) {
            startVideoDecoder(file);
        } else if (extension.equals("png") || extension.equals("jpg")
                || extension.equals("jpeg") || extension.equals("bmp")) {
            loadImage(file, path);
        } else {
            LOG.warn("[xl-title] 不支持的标题背景格式：{}", file.getName());
        }
    }

    private static void loadImage(File file, String path) {
        Thread loader = new Thread(() -> {
            try {
                // NativeImage.read 只认 PNG；JPG/BMP 必须先用 ImageIO 解成像素再转过去
                BufferedImage source = javax.imageio.ImageIO.read(file);
                if (source == null) throw new java.io.IOException("无法识别图片格式");
                BufferedImage image = fitVideoFrame(source);
                NativeImage nativeImage = new NativeImage(image.getWidth(), image.getHeight(), false);
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        nativeImage.setPixel(x, y, image.getRGB(x, y));
                    }
                }
                Minecraft.getInstance().execute(() -> {
                    if (!path.equals(activePath)) {
                        nativeImage.close();
                        return;
                    }
                    registerTexture(nativeImage);
                });
            } catch (Exception e) {
                LOG.warn("[xl-title] 无法读取标题背景图片：{}", file.getAbsolutePath(), e);
            }
        }, "xl-title-background-image");
        loader.setDaemon(true);
        loader.start();
    }

    private static void startVideoDecoder(File file) {
        long generation = ++decoderGeneration;
        decoding = true;
        Thread decoder = new Thread(() -> {
            try {
                while (isDecoding(generation)) {
                    long frameStart = System.nanoTime();
                    boolean reachedEnd = false;
                    try (SeekableByteChannel channel = NIOUtils.readableChannel(file)) {
                        FrameGrab grab = FrameGrab.createFrameGrab(channel);
                        while (isDecoding(generation)) {
                            PictureWithMetadata metadata = grab.getNativeFrameWithMetadata();
                            if (metadata == null) {
                                reachedEnd = true;
                                break;
                            }
                            if (!isDecoding(generation)) break;
                            BufferedImage image = AWTUtil.toBufferedImage(metadata.getPicture());
                            image = fitVideoFrame(image);
                            int[] argb = image.getRGB(0, 0, image.getWidth(), image.getHeight(),
                                    null, 0, image.getWidth());
                            pendingFrame = new VideoFrame(image.getWidth(), image.getHeight(), argb, ++nextFrameId);
                            long duration = Math.round(metadata.getDuration() * 1_000_000_000L);
                            if (duration <= 0 || duration > 100_000_000L) duration = 41_666_667L;
                            long remaining = duration - (System.nanoTime() - frameStart);
                            if (remaining > 0) {
                                Thread.sleep(remaining / 1_000_000L,
                                        (int) (remaining % 1_000_000L));
                            }
                            frameStart = System.nanoTime();
                        }
                    }
                    if (!reachedEnd) break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                if (isDecoding(generation)) LOG.warn("[xl-title] MP4 标题背景播放失败：{}", file.getAbsolutePath(), e);
            } finally {
                if (decoderGeneration == generation) decoding = false;
            }
        }, "xl-title-background-video");
        decoder.setDaemon(true);
        decoder.start();
    }

    private static boolean isDecoding(long generation) {
        return decoding && decoderGeneration == generation && !Thread.currentThread().isInterrupted();
    }

    private static BufferedImage fitVideoFrame(BufferedImage source) {
        int maxWidth = 1600;
        int maxHeight = 900;
        double scale = Math.min(1.0, Math.min(maxWidth / (double) source.getWidth(),
                maxHeight / (double) source.getHeight()));
        if (scale >= 1.0) return source;
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private static void uploadPendingVideoFrame() {
        VideoFrame frame = pendingFrame;
        if (frame == null || frame.id() == uploadedFrame) return;
        if (texture == null || texture.getPixels().getWidth() != frame.width()
                || texture.getPixels().getHeight() != frame.height()) {
            NativeImage pixels = new NativeImage(frame.width(), frame.height(), false);
            registerTexture(pixels);
        }
        ByteBuffer output = texture.getPixels().getPixelBytes();
        int[] argb = frame.argb();
        for (int i = 0; i < argb.length; i++) {
            int color = argb[i];
            int offset = i * 4;
            output.put(offset, (byte) (color >>> 16));
            output.put(offset + 1, (byte) (color >>> 8));
            output.put(offset + 2, (byte) color);
            output.put(offset + 3, (byte) (color >>> 24));
        }
        texture.upload();
        uploadedFrame = frame.id();
    }

    private static void registerTexture(NativeImage image) {
        Minecraft mc = Minecraft.getInstance();
        if (texture != null) {
            mc.getTextureManager().release(TEXTURE_ID);
            texture = null;
        }
        texture = new DynamicTexture(() -> "Xiaolizi title background", image);
        mc.getTextureManager().register(TEXTURE_ID, texture);
        texture.upload();
        uploadedFrame = -1;
    }

    private static void reset() {
        decoderGeneration++;
        decoding = false;
        pendingFrame = null;
        activePath = "";
        uploadedFrame = -1;
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE_ID);
            texture = null;
        }
    }

    private static String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }
}
