package com.classfront.classfrontmod.client.notification;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一条通知，移植自 BlockFront 的通知实现（面板、状态机、缓动、文本排版）。
 *
 * <p>尺寸规则与 BlockFront 一致：宽度固定 {@value #WIDTH}，左右内边距 {@value #PADDING}，
 * 左侧徽标 {@value #ICON_SIZE}×{@value #ICON_SIZE}，文字宽度随之缩进；高度由标题/正文行数
 * 与按钮行是否存在动态叠加。<br>
 * 状态机 {@code ENTERING → VISIBLE → EXITING → REMOVED}：
 * 入场从右侧小幅位移 + 淡入 + 类型色闪一下，显示期按 {@code duration} 计时（底部有剩余时间条），
 * 超时或点击后向右位移 + 淡出。<strong>没有关闭叉</strong>，点面板即 {@link #hurry()} 加速退场。</p>
 */
public final class Notification {
    public static final int WIDTH = 170;
    public static final int PADDING = 6;
    public static final int ICON_SIZE = 11;
    public static final int ICON_GAP = 4;
    public static final int TEXT_WIDTH = WIDTH - PADDING * 2;
    /** 标题与正文之间的额外行距。 */
    public static final int GROUP_GAP = 2;
    public static final int ACTION_HEIGHT = 12;
    public static final int ACTION_GAP = 6;

    /** 默认存活时长（tick）。好友上下线提醒这类一次性消息用 6 秒。 */
    public static final int DEFAULT_DURATION = 120;
    private static final int ENTER_TICKS = 12;
    private static final int EXIT_TICKS = 8;
    /** 点击（{@link #hurry()}）之后到开始退场的时间，让"我点过了"有个短暂反馈。 */
    private static final int HURRY_TICKS = 10;
    /** 被点击过的通知退场更快，手感上区别于自然超时。 */
    private static final int FAST_EXIT_TICKS = 5;
    private static final int CLICK_FLASH_TICKS = 6;
    /** 入场横向位移（px）。原 BF 是整个面板宽地飞进来，这里缩短成"滑到位置"配合淡入。 */
    private static final float ENTER_SLIDE = 46.0F;
    private static final float EXIT_SLIDE = 26.0F;
    private static final float Y_LERP = 0.30F;

    /** 通知生命周期状态。 */
    public enum State {
        ENTERING,
        VISIBLE,
        EXITING,
        REMOVED
    }

    private final Component title;
    private final @Nullable Component message;
    private final NotificationType type;
    private final @Nullable ResourceLocation icon;
    private final boolean spinner;
    private final int tintColor;
    private final List<NotificationAction> actions;
    private final int duration;
    private final @Nullable Runnable onClick;
    private final Component tooltip;

    private State state = State.ENTERING;
    private int age;
    private boolean dismissed;
    private boolean hurryRequested;
    /** 点击后的退场倒计时，{@code >= 0} 表示正在倒数到退场。 */
    private int hurryCountdown = -1;
    /** 点击反馈的剩余 tick。 */
    private int clickFlash;

    private int x;
    private int height;
    private int textX;
    private List<FormattedCharSequence> titleLines = List.of();
    private List<FormattedCharSequence> messageLines = List.of();
    private List<Rect> actionRects = List.of();
    private boolean measured;

    /** 参与重试插值的当前 Y（float），由管理器在 layout 前给出目标值。 */
    private float animY = Float.NaN;
    /** 上一 tick 的 animY：渲染端用 partialTick 插值，否则 20Hz 的整数像素跳动会有明显卡顿。 */
    private float prevAnimY = Float.NaN;
    private int targetY;

    private Notification(Builder builder) {
        this.title = builder.title;
        this.message = builder.message;
        this.type = builder.type;
        this.icon = builder.icon;
        this.spinner = builder.spinner;
        this.tintColor = builder.tintColor == null ? builder.type.titleColor() : builder.tintColor;
        this.actions = List.copyOf(builder.actions);
        this.duration = builder.duration;
        this.onClick = builder.onClick;
        this.tooltip = builder.tooltip;
    }

    public static Builder builder() {
        return new Builder();
    }

    // ---------------------------------------------------------------- 生命周期

    void tick() {
        if (this.state == State.REMOVED) {
            return;
        }
        this.age++;
        if (this.clickFlash > 0) {
            this.clickFlash--;
        }
        if (this.state == State.ENTERING) {
            if (this.age >= ENTER_TICKS) {
                this.state = State.VISIBLE;
                this.age = 0;
                if (this.hurryRequested) {
                    // 入场途中就被点了：进场后照样走短倒计时
                    this.hurryCountdown = HURRY_TICKS;
                }
            }
        } else if (this.state == State.VISIBLE) {
            if (this.hurryCountdown > 0) {
                if (--this.hurryCountdown == 0) {
                    this.enterExiting();
                }
            } else if (this.duration > 0 && this.age >= this.duration) {
                this.enterExiting();
            }
        } else if (this.state == State.EXITING && this.age >= this.exitTicks()) {
            this.state = State.REMOVED;
        }
        if (!Float.isNaN(this.animY)) {
            this.prevAnimY = this.animY;
            this.animY += (this.targetY - this.animY) * Y_LERP;
        }
    }

    private void enterExiting() {
        this.state = State.EXITING;
        this.age = 0;
    }

    private int exitTicks() {
        return this.hurryRequested ? FAST_EXIT_TICKS : EXIT_TICKS;
    }

    /** 立即关闭：动作按钮、被挤出队列等场景调用。 */
    public void dismiss() {
        if (this.dismissed || this.state == State.REMOVED) {
            return;
        }
        this.dismissed = true;
        if (this.state != State.EXITING) {
            this.enterExiting();
        }
    }

    /**
     * 点击面板：不再是"立刻消失"，而是加速退场 —— 先给一下微弱白闪作为反馈，
     * 再在 {@code HURRY_TICKS} 内开始位移淡出（比自然超时快得多）。
     */
    public void hurry() {
        if (this.state == State.REMOVED || this.state == State.EXITING) {
            return;
        }
        this.hurryRequested = true;
        this.clickFlash = CLICK_FLASH_TICKS;
        if (this.state == State.VISIBLE) {
            this.hurryCountdown = HURRY_TICKS;
        }
    }

    public boolean isRemoved() {
        return this.state == State.REMOVED;
    }

    public boolean isLeaving() {
        return this.state == State.EXITING;
    }

    // ---------------------------------------------------------------- 布局

    void setStackPosition(int x, int targetY, Font font) {
        this.x = x;
        this.targetY = targetY;
        if (Float.isNaN(this.animY)) {
            this.animY = targetY;
            this.prevAnimY = targetY;
        }
        if (!this.measured) {
            this.measure(font);
            this.measured = true;
        }
        int y = this.top();
        int indent = this.hasBadge() ? ICON_SIZE + ICON_GAP : 0;
        this.textX = x + PADDING + indent;
        List<Rect> rects = new ArrayList<>(this.actions.size());
        int rowY = y + this.height - PADDING - ACTION_HEIGHT;
        int cursor = this.textX;
        for (NotificationAction action : this.actions) {
            int width = font.width(action.label()) + 10;
            rects.add(new Rect(cursor, rowY, width, ACTION_HEIGHT));
            cursor += width + 6;
        }
        this.actionRects = List.copyOf(rects);
    }

    private void measure(Font font) {
        int indent = this.hasBadge() ? ICON_SIZE + ICON_GAP : 0;
        int wrap = TEXT_WIDTH - indent;
        this.titleLines = List.copyOf(font.split(this.title, wrap));
        this.messageLines = this.message == null ? List.of() : List.copyOf(font.split(this.message, wrap));
        int lines = this.titleLines.size() + this.messageLines.size();
        int textHeight = lines * font.lineHeight + Math.max(0, lines - 1) * GROUP_GAP;
        int value = PADDING * 2 + textHeight;
        if (!this.actions.isEmpty()) {
            value += ACTION_GAP + ACTION_HEIGHT;
        }
        this.height = Math.max(value, PADDING * 2 + ICON_SIZE);
    }

    // ---------------------------------------------------------------- 命中测试与动画量

    boolean contains(int mouseX, int mouseY) {
        return mouseX >= this.x && mouseX <= this.x + WIDTH && mouseY >= this.top() && mouseY <= this.top() + this.height;
    }

    List<Rect> actionRects() {
        return this.actionRects;
    }

    /**
     * 入场/出场横向偏移（像素，含小数）。入场用带轻微回弹的缓动——滑到位时会越过一点点再吸附，
     * 出场用加速缓动，离开屏幕时越来越快。
     */
    float slideOffset(float partialTick) {
        if (this.state == State.ENTERING) {
            return ENTER_SLIDE * (1.0F - backOut(this.enterPhase(partialTick)));
        }
        if (this.state == State.EXITING) {
            return EXIT_SLIDE * easeInCubic(this.exitPhase(partialTick));
        }
        return 0.0F;
    }

    /** 面板整体透明度 0 → 1 → 0：入场快速淡入，出场先慢后快地淡出。 */
    float panelAlpha(float partialTick) {
        if (this.state == State.ENTERING) {
            return easeOutCubic(Mth.clamp(this.enterPhase(partialTick) * 1.5F, 0.0F, 1.0F));
        }
        if (this.state == State.EXITING) {
            float t = this.exitPhase(partialTick);
            return Mth.clamp(1.0F - t * t, 0.0F, 1.0F);
        }
        return 1.0F;
    }

    /** 入场时整块面板被类型色着色的强度（1 → 0）。 */
    float entryFlash(float partialTick) {
        if (this.state != State.ENTERING) {
            return 0.0F;
        }
        return 1.0F - this.enterPhase(partialTick);
    }

    /** 点击反馈的白闪强度（1 → 0），替代原来"点叉"的即时反馈。 */
    float clickFlash(float partialTick) {
        if (this.clickFlash <= 0) {
            return 0.0F;
        }
        return Mth.clamp((this.clickFlash - partialTick) / CLICK_FLASH_TICKS, 0.0F, 1.0F);
    }

    /** 剩余时间比例（1 → 0）；常驻通知恒为 0，被点击后按加速倒计时显示。 */
    float remainingRatio(float partialTick) {
        if (this.duration <= 0 || this.state != State.VISIBLE) {
            return 0.0F;
        }
        if (this.hurryCountdown > 0) {
            return Mth.clamp((this.hurryCountdown - partialTick) / HURRY_TICKS, 0.0F, 1.0F);
        }
        return Mth.clamp(1.0F - (this.age + partialTick) / this.duration, 0.0F, 1.0F);
    }

    public boolean hurrying() {
        return this.hurryCountdown > 0;
    }

    private float enterPhase(float partialTick) {
        return Mth.clamp((this.age + partialTick) / ENTER_TICKS, 0.0F, 1.0F);
    }

    private float exitPhase(float partialTick) {
        return Mth.clamp((this.age + partialTick) / this.exitTicks(), 0.0F, 1.0F);
    }

    private static float easeInCubic(float t) {
        return t * t * t;
    }

    private static float easeOutCubic(float t) {
        float p = 1.0F - t;
        return 1.0F - p * p * p;
    }

    /** 终点附近轻微过冲再收回，给滑入一点"吸附感"。 */
    private static float backOut(float t) {
        if (t >= 1.0F) {
            return 1.0F;
        }
        float c = 1.2F;
        float p = t - 1.0F;
        return 1.0F + (c + 1.0F) * p * p * p + c * p * p;
    }

    // ---------------------------------------------------------------- 取值

    public int top() {
        return Math.round(Float.isNaN(this.animY) ? this.targetY : this.animY);
    }

    /** 渲染用的亚像素 top（上一 tick → 当前 tick 按 partialTick 插值），见 {@link NotificationRenderer}。 */
    float top(float partialTick) {
        if (Float.isNaN(this.animY)) {
            return this.targetY;
        }
        float prev = Float.isNaN(this.prevAnimY) ? this.animY : this.prevAnimY;
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prev, this.animY);
    }

    public int left() {
        return this.x;
    }

    public int height() {
        return this.height;
    }

    public int textX() {
        return this.textX;
    }

    public Component title() {
        return this.title;
    }

    public NotificationType type() {
        return this.type;
    }

    public int tintColor() {
        return this.tintColor;
    }

    public List<FormattedCharSequence> titleLines() {
        return this.titleLines;
    }

    public List<FormattedCharSequence> messageLines() {
        return this.messageLines;
    }

    public List<NotificationAction> actions() {
        return this.actions;
    }

    public Component tooltip() {
        return this.tooltip;
    }

    boolean hasBadge() {
        return this.spinner || this.icon != null || this.type.icon() != null;
    }

    boolean isSpinner() {
        return this.spinner;
    }

    @Nullable
    ResourceLocation icon() {
        return this.icon != null ? this.icon : this.type.icon();
    }

    boolean iconTinted() {
        return this.icon == null ? this.type.iconTinted() : true;
    }

    @Nullable
    Runnable onClick() {
        return this.onClick;
    }

    int age() {
        return this.age;
    }

    /** 面板内部矩形，用于命中测试。 */
    public record Rect(int x, int y, int width, int height) {
        boolean contains(int mouseX, int mouseY) {
            return mouseX >= this.x && mouseX <= this.x + this.width
                && mouseY >= this.y && mouseY <= this.y + this.height;
        }
    }

    /** 流式构造器。 */
    public static final class Builder {
        private Component title = Component.empty();
        private @Nullable Component message;
        private NotificationType type = NotificationType.NEUTRAL;
        private @Nullable ResourceLocation icon;
        private boolean spinner;
        private @Nullable Integer tintColor;
        private final List<NotificationAction> actions = new ArrayList<>();
        private int duration = DEFAULT_DURATION;
        private @Nullable Runnable onClick;
        private Component tooltip = Component.empty();

        private Builder() {
        }

        public Builder title(Component title) {
            this.title = title;
            return this;
        }

        public Builder message(@Nullable Component message) {
            this.message = message;
            return this;
        }

        public Builder type(NotificationType type) {
            this.type = type;
            return this;
        }

        public Builder icon(@Nullable ResourceLocation icon) {
            this.icon = icon;
            return this;
        }

        /** 用 16 帧转圈替代静态图标，表示"进行中的异步任务"。 */
        public Builder spinner() {
            this.spinner = true;
            return this;
        }

        /** 覆盖入场着色与计时条颜色，默认取类型色。 */
        public Builder tint(int color) {
            this.tintColor = color;
            return this;
        }

        public Builder action(NotificationAction action) {
            this.actions.add(action);
            return this;
        }

        public Builder action(Component label, Runnable action) {
            return this.action(new NotificationAction(label, null, action));
        }

        /** 存活时长（tick）；传 0 表示不自动消失。 */
        public Builder duration(int duration) {
            this.duration = duration;
            return this;
        }

        public Builder onClick(@Nullable Runnable onClick) {
            this.onClick = onClick;
            return this;
        }

        public Builder tooltip(@Nullable Component tooltip) {
            this.tooltip = tooltip == null ? Component.empty() : tooltip;
            return this;
        }

        public Notification build() {
            return new Notification(this);
        }
    }
}
