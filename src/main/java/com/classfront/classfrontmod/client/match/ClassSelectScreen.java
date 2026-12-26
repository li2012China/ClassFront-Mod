package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.loadout.ClassLoadout;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 兵种选择屏基类，对应 BlockFront 的 {@code dc}。
 *
 * <p>左侧兵种列表 + 右侧 3D 角色预览（拿该兵种的枪、穿队伍色皮甲）+ 底部装备预览 +
 * 限额覆盖层。点选的落地动作交给子类 {@link #onPick(SoldierClass)}（具体屏 = BF 的 {@code dd}）。</p>
 *
 * <p>3D 预览直接复用原版 {@link InventoryScreen#renderEntityInInventoryFollowsAngle}：
 * 临时给本地玩家换上这套配装 → 渲染 → 立刻还原，玩家的实际物品栏不受影响。</p>
 */
public abstract class ClassSelectScreen extends Screen {

    private static final int ROW_W = 150;
    private static final int ROW_H = 26;
    private static final int ROW_GAP = 4;
    private static final int PANEL_COLOR = 0x66202020;
    private static final int PANEL_BORDER = 0xFF555555;

    @Nullable
    private final Screen parent;
    protected final MatchTeam team;

    private final List<SoldierClass> options = new ArrayList<>();
    private int[] counts;
    protected int selected;
    private int hoverIndex = -1;

    protected ClassSelectScreen(Component title, @Nullable Screen parent, MatchTeam team,
                                int[] counts, int current) {
        super(title);
        this.parent = parent;
        this.team = team;
        this.counts = counts == null ? new int[SoldierClass.COUNT] : counts;
        this.selected = current;
        for (SoldierClass cls : SoldierClass.values()) {
            this.options.add(cls);
        }
    }

    /** 服务端刷新了人数快照（同屏内再次收到开屏包）。 */
    public void refresh(int[] newCounts, int current) {
        this.counts = newCounts == null ? new int[SoldierClass.COUNT] : newCounts;
        this.selected = current;
        this.rebuildOptions();
    }

    private void rebuildOptions() {
        this.clearWidgets();
        this.init();
    }

    // ---------------------------------------------------------------- 布局

    @Override
    protected void init() {
        int listTop = this.height / 2 - (this.options.size() * (ROW_H + ROW_GAP)) / 2;
        int left = this.width / 2 - 170;
        for (int i = 0; i < this.options.size(); i++) {
            SoldierClass cls = this.options.get(i);
            int limit = limitOf(cls);
            int used = usedOf(cls);
            Component label = Component.translatable(cls.langName());
            if (limit >= 0) {
                label = label.copy().append(Component.literal("  " + used + "/" + limit));
            }
            Button button = Button.builder(label, b -> onPick(cls))
                    .bounds(left, listTop + i * (ROW_H + ROW_GAP), ROW_W, ROW_H)
                    .build();
            // 到上限且自己不在该兵种里 → 不可选
            button.active = limit < 0 || used < limit || cls.id() == this.selected;
            this.addRenderableWidget(button);
        }
        this.addRenderableWidget(Button.builder(
                        Component.translatable("classfrontmod.menu.button.back"), b -> onClose())
                .bounds(this.width / 2 - 60, this.height - 36, 120, 20)
                .build());
    }

    private int limitOf(SoldierClass cls) {
        return cls.defaultLimit();
    }

    private int usedOf(SoldierClass cls) {
        return cls.id() >= 0 && cls.id() < this.counts.length ? this.counts[cls.id()] : 0;
    }

    /** 当前预览展示的兵种：鼠标悬停优先，否则高亮已选，再否则第一项。 */
    private SoldierClass previewed() {
        if (this.hoverIndex >= 0 && this.hoverIndex < this.options.size()) {
            return this.options.get(this.hoverIndex);
        }
        for (SoldierClass cls : this.options) {
            if (cls.id() == this.selected) {
                return cls;
            }
        }
        return this.options.isEmpty() ? SoldierClass.RIFLEMAN : this.options.get(0);
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        hoverIndex = hitRow(mouseX, mouseY);
        super.render(gfx, mouseX, mouseY, partialTick);
        gfx.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 92, 0xFFFFFF);
        SoldierClass cls = previewed();
        renderPreview(gfx, cls, mouseX, mouseY);
        renderInfo(gfx, cls);
        // 交战中换兵种不是即时生效的，写清楚免得玩家以为点了没反应
        gfx.drawCenteredString(this.font,
                Component.translatable("classfrontmod.class.pending.hint"),
                this.width / 2, this.height - 52, 0xAAAAAA);
    }

    private int hitRow(int mouseX, int mouseY) {
        int listTop = this.height / 2 - (this.options.size() * (ROW_H + ROW_GAP)) / 2;
        int left = this.width / 2 - 170;
        if (mouseX < left || mouseX > left + ROW_W) {
            return -1;
        }
        for (int i = 0; i < this.options.size(); i++) {
            int y = listTop + i * (ROW_H + ROW_GAP);
            if (mouseY >= y && mouseY <= y + ROW_H) {
                return i;
            }
        }
        return -1;
    }

    /** 右侧 3D 角色预览：临时换装 → 渲染 → 还原。 */
    private void renderPreview(GuiGraphics gfx, SoldierClass cls, int mouseX, int mouseY) {
        int x0 = this.width / 2 + 10;
        int x1 = this.width / 2 + 130;
        int y0 = this.height / 2 - 78;
        int y1 = this.height / 2 + 58;
        gfx.fill(x0, y0, x1, y1, PANEL_COLOR);
        gfx.renderOutline(x0, y0, x1 - x0, y1 - y0, PANEL_BORDER);

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ClassLoadout loadout = cls.loadout(this.team.isTeamA());
        int color = this.team.getColor();
        // ★ 只在「预览兵种变了」时才真的换装：写玩家装备槽会触发属性重算，
        //   每帧无脑写一遍既浪费又可能让护甲值抖动。
        ItemStack oldMain = player.getItemInHand(InteractionHand.MAIN_HAND);
        ItemStack wantMain = loadout.primaryStack();
        ItemStack wantHead = dyed(Items.LEATHER_HELMET, color);
        ItemStack wantChest = dyed(Items.LEATHER_CHESTPLATE, color);
        boolean changed = !ItemStack.matches(oldMain, wantMain)
                || !ItemStack.matches(player.getItemBySlot(EquipmentSlot.HEAD), wantHead)
                || !ItemStack.matches(player.getItemBySlot(EquipmentSlot.CHEST), wantChest);
        if (!changed) {
            renderFigure(gfx, player, x0, y0, x1, y1, mouseX, mouseY);
            return;
        }
        ItemStack oldHead = player.getItemBySlot(EquipmentSlot.HEAD);
        ItemStack oldChest = player.getItemBySlot(EquipmentSlot.CHEST);
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, wantMain);
            player.setItemSlot(EquipmentSlot.HEAD, wantHead);
            player.setItemSlot(EquipmentSlot.CHEST, wantChest);
            renderFigure(gfx, player, x0, y0, x1, y1, mouseX, mouseY);
        } finally {
            // 立刻还原：预览只是一次渲染，绝不能真的改玩家装备
            player.setItemInHand(InteractionHand.MAIN_HAND, oldMain);
            player.setItemSlot(EquipmentSlot.HEAD, oldHead);
            player.setItemSlot(EquipmentSlot.CHEST, oldChest);
        }
    }

    private static void renderFigure(GuiGraphics gfx, LocalPlayer player,
                                     int x0, int y0, int x1, int y1, int mouseX, int mouseY) {
        int cx = (x0 + x1) / 2;
        int cy = (y0 + y1) / 2;
        float ax = Mth.clamp((mouseX - cx) / 110.0F, -0.7F, 0.7F);
        float ay = Mth.clamp((mouseY - cy) / 110.0F, -0.7F, 0.7F);
        // 参数顺序：(gfx, x0, y0, x1, y1, scale, 竖直偏移, 水平角, 俯仰角, 实体)
        InventoryScreen.renderEntityInInventoryFollowsAngle(
                gfx, x0, y0, x1, y1, 44, 0.0F, ax, ay, player);
    }

    /** 说明文字 + 装备图标 + 限额覆盖层。 */
    private void renderInfo(GuiGraphics gfx, SoldierClass cls) {
        int x0 = this.width / 2 + 10;
        int y = this.height / 2 + 64;
        int limit = limitOf(cls);
        int used = usedOf(cls);
        if (limit >= 0 && used >= limit && cls.id() != this.selected) {
            gfx.drawString(this.font, Component.translatable("classfrontmod.class.limit.reached",
                    used, limit), x0, y, 0xFFDD55);
            return;
        }
        gfx.drawString(this.font, Component.translatable(cls.langDesc()), x0, y, 0xBBBBBB);
        ClassLoadout loadout = cls.loadout(this.team.isTeamA());
        int iconY = y + 16;
        gfx.renderItem(loadout.primaryStack(), x0, iconY);
        gfx.renderItem(loadout.secondaryStack(), x0 + 20, iconY);
        gfx.drawString(this.font, Component.translatable("classfrontmod.class.preview.loadout"),
                x0 + 42, iconY + 4, 0x888888);
    }

    private static ItemStack dyed(net.minecraft.world.item.Item item, int color) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(color, false));
        return stack;
    }

    // ---------------------------------------------------------------- 交互

    /** 子类实现点选落地：发包 / 写本地状态 / 关屏。 */
    protected abstract void onPick(SoldierClass cls);

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.parent);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    /**
     * ★ 绝不能暂停游戏。
     *
     * <p>{@link Screen#isPauseScreen()} 默认返回 {@code true}，而 {@code Minecraft} 里
     * {@code pause = hasSingleplayerServer() && screen.isPauseScreen() && !published}
     * —— 单人对局一开屏就 {@code pause}。暂停期间 {@code SoundEngine#tick(paused)} 会跳过
     * {@code tickNonPaused()}，正在播的对局音乐（流式 ogg）读不到后续缓冲就哑了，
     * 于是「单人模式一选兵种音乐就没了」。局内屏必须和物品栏一样不暂停。</p>
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
