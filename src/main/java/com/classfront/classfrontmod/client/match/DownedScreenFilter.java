package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;

/**
 * 倒地与死亡转场期间的全屏黑白滤镜：使用原版后处理链 {@code color_convolve}（Saturation = 0）。
 *
 * <p>直接复用 {@code GameRenderer#loadEffect / shutdownEffect}：后处理在原版管线里
 * 于关卡渲染（含手部）之后、GUI 之前执行，GUI 不受影响；倒地结束且彻底死亡镜头播完
 * （交还新玩家视角）立刻还原。镜头期间持续保持该滤镜，不会因为相机 / 实体切换被清掉。</p>
 */
public final class DownedScreenFilter {

    private static final ResourceLocation DOWNED_POST =
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "shaders/post/downed.json");
    private static final String DOWNED_POST_NAME = DOWNED_POST.toString();

    private static boolean applied;
    private static boolean failed;

    private DownedScreenFilter() {
    }

    /** 在客户端每 tick 调用（即使 level 为 null 也要调，用于离世/退存档时清理）。 */
    public static void tick(Minecraft mc) {
        boolean want = mc.level != null && mc.player != null
                && (DownedClientState.selfDowned() || DeathCinematic.active());
        PostChain current = mc.gameRenderer.currentEffect();
        boolean ours = current != null && DOWNED_POST_NAME.equals(current.getName());
        if (want) {
            if (!ours && !failed) {
                applied = true;
                try {
                    mc.gameRenderer.loadEffect(DOWNED_POST);
                    if (mc.gameRenderer.currentEffect() == null) {
                        // loadEffect 内部失败时会把 postEffect 置 null（并已打 warn）
                        failed = true;
                        applied = false;
                    }
                } catch (Throwable t) {
                    failed = true;
                    applied = false;
                    ClassFrontMod.LOGGER.warn("[downed] 加载黑白滤镜失败：{}", t.toString());
                }
            } else if (ours) {
                applied = true;
            }
        } else if (ours || applied) {
            applied = false;
            try {
                if (ours) {
                    mc.gameRenderer.shutdownEffect();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 资源重载后允许重新尝试加载。 */
    public static void onResourceReload() {
        failed = false;
    }
}
