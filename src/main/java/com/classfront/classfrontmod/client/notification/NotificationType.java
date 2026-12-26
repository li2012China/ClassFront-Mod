package com.classfront.classfrontmod.client.notification;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 通知类型，决定标题颜色与左侧 11×11 图标。
 *
 * <p>移植自 BlockFront 的通知类型枚举：图标大多为白色字形，需要按类型色渲染着色；
 * {@code update.png} 与 {@code challenge.png} 自带颜色，不能染色（{@code iconTinted = false}）。</p>
 */
public enum NotificationType {
    NEUTRAL(0xFFFFFF, null, false),
    INFO(0x4EA6FF, "info", true),
    SUCCESS(0x5CD65C, "check", true),
    WARNING(0xFFB02E, "warning", true),
    ERROR(0xE04B4B, "cross", true),
    UPDATE(0xFFFF55, "update", false),
    CHALLENGE(0x5CD65C, "reward", true);

    /** 转圈动画贴图（竖排 16 帧，每帧 11 像素高）。 */
    public static final ResourceLocation SPINNER = texture("loading");
    public static final int SPINNER_SIZE = 11;
    public static final int SPINNER_FRAMES = 16;
    public static final int SPINNER_TEXTURE_HEIGHT = SPINNER_SIZE * SPINNER_FRAMES;
    /** 每帧停留的 tick 数（20 tick/s → 10 帧每秒，转一圈约 1.6 秒）。 */
    public static final int SPINNER_TICKS_PER_FRAME = 2;

    private final int titleColor;
    private final @Nullable ResourceLocation icon;
    private final boolean iconTinted;

    NotificationType(int titleColor, @Nullable String icon, boolean iconTinted) {
        this.titleColor = titleColor;
        this.icon = icon == null ? null : texture(icon);
        this.iconTinted = iconTinted;
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "textures/gui/notifications/" + name + ".png");
    }

    public int titleColor() {
        return this.titleColor;
    }

    @Nullable
    public ResourceLocation icon() {
        return this.icon;
    }

    public boolean iconTinted() {
        return this.iconTinted;
    }
}
