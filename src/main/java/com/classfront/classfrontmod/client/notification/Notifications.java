package com.classfront.classfrontmod.client.notification;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * 通知管理器，对应 BlockFront 的 {@code cJ}。
 *
 * <p>维护「显示中」列表（上限 {@value #MAX_VISIBLE} 条）与等待队列，每 tick 推进状态机，
 * 并绘制面板。渲染有两条互斥路径：世界里挂 {@link RenderGuiEvent.Post}，主菜单等纯界面挂
 * {@link ScreenEvent.Render.Post}；点击同理，世界里走 {@link InputEvent.MouseButton.Pre}，
 * 界面里走 {@link ScreenEvent.MouseButtonPressed.Pre}。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class Notifications {
    /** 同时可见的最大条数（BlockFront fH）。 */
    public static final int MAX_VISIBLE = 3;
    public static final int MARGIN = 4;
    public static final int SPACING = 4;

    private static final List<Notification> ACTIVE = new ArrayList<>();
    private static final Deque<Notification> QUEUE = new ArrayDeque<>();
    private static final int MAX_QUEUE = 8;

    private Notifications() {
    }

    /** 用 builder 推送一条通知；超过可见上限时排队。 */
    public static void push(Consumer<Notification.Builder> config) {
        Notification.Builder builder = Notification.builder();
        config.accept(builder);
        push(builder.build());
    }

    public static void push(Notification notice) {
        // 好友轮询在 NetherLink 的后台线程回调里发通知，统一丢回主线程再入队。
        Minecraft.getInstance().execute(() -> enqueue(notice));
    }

    private static void enqueue(Notification notice) {
        if (ACTIVE.size() < MAX_VISIBLE) {
            ACTIVE.add(notice);
        } else if (QUEUE.size() < MAX_QUEUE) {
            QUEUE.add(notice);
        } else {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_IN, 1.0F));
    }

    /** 清空当前与排队中的所有通知。 */
    public static void clear() {
        ACTIVE.clear();
        QUEUE.clear();
    }

    public static int visibleCount() {
        return ACTIVE.size();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ACTIVE.removeIf(notice -> {
            notice.tick();
            return notice.isRemoved();
        });
        while (ACTIVE.size() < MAX_VISIBLE && !QUEUE.isEmpty()) {
            ACTIVE.add(QUEUE.poll());
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (ACTIVE.isEmpty()) {
            return;
        }
        GuiGraphics gfx = event.getGuiGraphics();
        Font font = client.font;
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        int[] mouse = scaledMouse(client);
        layout(gfx, font);

        PoseStack pose = gfx.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 400.0F);
        for (Notification notice : ACTIVE) {
            NotificationRenderer.render(client, gfx, font, notice, partialTick, notice.contains(mouse[0], mouse[1]));
        }
        pose.popPose();

        Component tooltip = hoverTooltip(mouse[0], mouse[1]);
        if (tooltip != null) {
            gfx.renderTooltip(font, tooltip, mouse[0], mouse[1]);
        }
    }

    /**
     * 界面里的补渲染：原版 {@code GameRenderer#render} 只在 {@code level != null} 时调用
     * {@code Gui#render}，所以主菜单 / 好友列表这些纯界面下 {@link RenderGuiEvent.Post} 压根不触发。
     * 这里在界面渲染完之后再画一遍，两条路径靠 {@code level} 互斥，不会重复绘制。
     */
    @SubscribeEvent
    public static void onRenderMenu(ScreenEvent.Render.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null || ACTIVE.isEmpty()) {
            return;
        }
        GuiGraphics gfx = event.getGuiGraphics();
        Font font = client.font;
        layout(gfx, font);

        int mouseX = event.getMouseX();
        int mouseY = event.getMouseY();
        PoseStack pose = gfx.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 400.0F);
        for (Notification notice : ACTIVE) {
            NotificationRenderer.render(client, gfx, font, notice, event.getPartialTick(), notice.contains(mouseX, mouseY));
        }
        pose.popPose();

        // 界面里不吞点击（pollClick 也跳过 screen != null 的情况），所以只画 tooltip 不做按钮命中
        Component tooltip = hoverTooltip(mouseX, mouseY);
        if (tooltip != null) {
            gfx.renderTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    private static void layout(GuiGraphics gfx, Font font) {
        int left = gfx.guiWidth() - MARGIN - Notification.WIDTH;
        int top = MARGIN;
        for (Notification notice : ACTIVE) {
            notice.setStackPosition(left, top, font);
            top += notice.height() + SPACING;
        }
    }

    private static Component hoverTooltip(int mouseX, int mouseY) {
        for (Notification notice : ACTIVE) {
            if (!notice.contains(mouseX, mouseY)) {
                continue;
            }
            List<Notification.Rect> rects = notice.actionRects();
            List<NotificationAction> actions = notice.actions();
            for (int i = 0; i < rects.size(); i++) {
                if (rects.get(i).contains(mouseX, mouseY)) {
                    Component tooltip = actions.get(i).tooltip();
                    return tooltip == null ? Component.empty() : tooltip;
                }
            }
            Component tooltip = notice.tooltip();
            if (tooltip != null && !tooltip.getString().isEmpty()) {
                return tooltip;
            }
            // 面板本身没有专门 tooltip 时给一句「点击加速关闭」
            return Component.translatable("classfrontmod.notification.tooltip.hurry");
        }
        return null;
    }

    /**
     * 世界里（没开界面）的点击。此时通知画在 HUD 之上，吃下这次点击是安全的，所以命中后
     * 取消事件，免得顺手挖掉一块方块 / 打出一击。
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        Minecraft client = Minecraft.getInstance();
        if (client.screen != null || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_1 || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        int[] mouse = scaledMouse(client);
        if (handleClick(mouse[0], mouse[1], false)) {
            event.setCanceled(true);
        }
    }

    /**
     * 纯界面（主菜单 / 好友列表）里的点击。
     *
     * <p>这条路必须存在，而且不能靠轮询左键：原版 {@code MouseHandler#onPress} 里
     * {@code isLeftPressed} 的赋值被 {@code screen != null} / {@code overlay != null} 挡在前面
     * （javap 偏移 421~449），界面里那个标志永远是 false，<strong>轮询在这里根本检测不到点击</strong>。</p>
     */
    @SubscribeEvent
    public static void onScreenMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_1) {
            return;
        }
        // 事件自带的就是已按 GUI 缩放换算过的坐标，不需要再转一次
        if (handleClick((int) event.getMouseX(), (int) event.getMouseY(), true)) {
            event.setCanceled(true);
        }
    }

    /**
     * 按命中顺位处理一次点击，命中返回 true（调用方据此取消事件）。
     *
     * <p>界面里只认「点面板加速关闭」；动作按钮与整条 onClick 只在世界里生效，因为界面中
     * 通知是浮在目标按钮之上的，抢它的点击事件容易误操作。</p>
     */
    private static boolean handleClick(int mouseX, int mouseY, boolean menu) {
        for (Notification notice : ACTIVE) {
            if (!notice.contains(mouseX, mouseY)) {
                continue;
            }
            if (!menu) {
                List<Notification.Rect> rects = notice.actionRects();
                for (int i = 0; i < rects.size(); i++) {
                    if (rects.get(i).contains(mouseX, mouseY)) {
                        notice.actions().get(i).action().run();
                        notice.dismiss();
                        return true;
                    }
                }
                Runnable onClick = notice.onClick();
                if (onClick != null) {
                    onClick.run();
                    notice.dismiss();
                    return true;
                }
            }
            // 没有关闭叉：点面板任何地方都是"加速退场"，不是立刻消失
            notice.hurry();
            return true;
        }
        return false;
    }

    private static int[] scaledMouse(Minecraft client) {
        Window window = client.getWindow();
        double scaleX = window.getGuiScaledWidth() / (double) Math.max(1, window.getScreenWidth());
        double scaleY = window.getGuiScaledHeight() / (double) Math.max(1, window.getScreenHeight());
        int x = (int) Math.round(client.mouseHandler.xpos() * scaleX);
        int y = (int) Math.round(client.mouseHandler.ypos() * scaleY);
        return new int[]{x, y};
    }
}
