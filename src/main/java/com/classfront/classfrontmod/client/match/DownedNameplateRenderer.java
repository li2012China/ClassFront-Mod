package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.MatchTeam;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 倒地单位（玩家与 AI）的世界空间名称标签。
 *
 * <p>倒地玩家由 Sable 布娃娃接管（玩家实体被隐藏/骑在座椅上），原版名牌事件不会再触发；
 * AI 倒地时虽然实体还在，但原版名牌在 {@code onNameTag} 里被统一禁掉，改由这里手动画，
 * 以便两种单位共用同一套规则：</p>
 * <ul>
 *   <li>倒地期间一直显示（同队 + 有视线 + ≤64 格），彻底死亡后从状态快照消失才不再绘制；</li>
 *   <li>呼救中（{@code helpCalling}，玩家点击呼救或 AI 自动求救）名签像呼吸灯一样明暗闪烁。</li>
 * </ul>
 */
public final class DownedNameplateRenderer {

    private static final double MAX_DISTANCE = 64.0;
    /** AI 倒地时是躺在地上的，名牌锚点取身体上方高度。 */
    private static final double AI_LYING_LABEL_HEIGHT = 0.85;

    private DownedNameplateRenderer() {
    }

    public static void render(RenderLevelStageEvent event, PoseStack pose, MultiBufferSource.BufferSource buffers,
                              float partialTick) {
        if (!DominationClientState.active()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer self = mc.player;
        if (level == null || self == null || mc.options.hideGui) {
            return;
        }
        MatchTeam mine = DominationClientState.myTeam();
        if (mine == null) {
            return;
        }
        long gameTime = level.getGameTime();
        Vec3 cam = event.getCamera().getPosition();
        for (DownedClientState.View view : DownedClientState.views()) {
            if (view.id().equals(self.getUUID())) {
                continue;
            }
            Entity ent = DownedClientState.findByUuid(level, view.id());
            if (!(ent instanceof LivingEntity target) || target == self || !target.isAlive()) {
                continue;
            }
            MatchTeam theirs = DownedClientState.teamOf(level, target);
            if (theirs == null || !mine.equals(theirs)) {
                continue;
            }
            Vec3 head = labelAnchor(level, view.id(), target, partialTick);
            if (self.getEyePosition().distanceTo(head) > MAX_DISTANCE) {
                continue;
            }
            // 有视线才显示（用真正的标签位置做遮挡检测）
            BlockHitResult hit = level.clip(new ClipContext(self.getEyePosition(), head,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
                continue;
            }
            int color = theirs.getColor();
            int alpha = 255;
            if (view.helpCalling()) {
                // 呼吸灯：约 1.4 秒一个周期
                float wave = 0.5F + 0.5F * Mth.sin((gameTime + partialTick) * 0.45F);
                alpha = (int) (Mth.lerp(wave, 0.25F, 1.0F) * 255.0F);
            }
            Component name = Component.literal(target.getName().getString());
            Font font = mc.font;
            float w = font.width(name);
            pose.pushPose();
            pose.translate(head.x - cam.x, head.y - cam.y + 0.55, head.z - cam.z);
            pose.mulPose(event.getCamera().rotation());
            pose.scale(0.025F, -0.025F, 0.025F);
            font.drawInBatch(name, -w / 2.0F, 0.0F, (alpha << 24) | (color & 0xFFFFFF),
                    false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL,
                    (int) (alpha * 0.35F) << 24, 0x00F000F0);
            pose.popPose();
        }
    }

    /** 标签锚点：玩家取 Sable 布娃娃头部世界坐标；AI 取实体坐标上方一点（模型已躺倒）。 */
    private static Vec3 labelAnchor(ClientLevel level, java.util.UUID id, LivingEntity target, float partialTick) {
        if (target instanceof Player) {
            Vec3 head = SableRagdollCamera.headPosition(level, id, partialTick);
            if (head != null) {
                return head;
            }
            return target.getEyePosition(partialTick);
        }
        return target.getPosition(partialTick).add(0.0, AI_LYING_LABEL_HEIGHT, 0.0);
    }
}
