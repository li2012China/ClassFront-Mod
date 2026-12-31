package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.gun.network.ClientboundTracerPacket;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.client.hud.ClientHealthTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * 客户端飞行子弹（曳光）管理器。
 *
 * <p>服务端把每次射击的弹道折线广播给 72 格内的客户端（{@code TracerSync}），
 * 这里负责：① 沿折线把"子弹头"以高速推进；② 在世界空间画一条带拖尾的发光折线
 * （曳光弹效果，参考 BlockFront 的 {@code BulletWhizzEffect_gA}）；③ 当子弹从玩家
 * 身边擦过时触发微弱屏闪 + 呼啸音。</p>
 *
 * <p>子弹方向恒定（无重力），所以一条曳光就是 origin→end 的直线段；推进的"头"只是
 * 用来决定拖尾画到哪、以及呼啸判定的当前位置。</p>
 */
public final class BulletTracerManager {

    /** 子弹飞行速度（格 / tick）。约 120 m/s，既像子弹又看得见。 */
    private static final double SPEED = 6.0;
    /** 拖尾长度（格）。决定曳光看起来多长。 */
    private static final double TAIL = 14.0;
    /** 硬上限（tick），与 BF 的 lg>=200 一致 —— 防止极远射击的曳光永不停。 */
    private static final long MAX_AGE_TICKS = 200;
    /** 呼啸判定：子弹头距本地玩家眼睛 ≤ 此值。 */
    private static final float WHIZZ_RADIUS = 12.0F;
    /** 且距终点（m）> 此值 —— 打到脸前不叫"擦身而过"。 */
    private static final float WHIZZ_MIN_DIST_TO_END = 10.0F;
    /** 呼啸音播放概率（每颗子弹一次），避免连发糊成一片。 */
    private static final float WHIZZ_SOUND_CHANCE = 0.7F;

    private static final Random RANDOM = new Random();
    private static final List<Tracer> ACTIVE = new ArrayList<>();
    /**
     * 子弹擦身提示强度（整体屏边红晕）。上限压得很低，且每个 tick 最多涨一小步、渲染时再按
     * partialTick 插值 —— 否则混战时几十颗 AI 子弹同 tick 刷满、20Hz 锯齿衰减，整屏会疯狂闪红。
     */
    private static final float WHIZZ_MAX = 0.5F;
    private static final float WHIZZ_ATTACK = 0.12F;
    private static final float WHIZZ_DECAY = 0.03F;
    private static float whizzIntensity = 0.0F;
    private static float prevWhizzIntensity = 0.0F;

    private BulletTracerManager() {
    }

    /** 当前屏闪强度（0..1），供 {@code TracerHud} 画微弱红晕。 */
    public static float whizzIntensity() {
        return whizzIntensity;
    }

    /** 渲染用屏闪强度：在上一 tick 与当前 tick 之间线性插值，避免 20Hz 阶梯闪。 */
    public static float whizzIntensity(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prevWhizzIntensity, whizzIntensity);
    }

    /** 收到服务端曳光包：逐条加入活动列表。shooter 为射手 UUID（自己的子弹不触发呼啸）。 */
    public static void onTracers(UUID shooter, List<ClientboundTracerPacket.TracerData> tracers) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        for (ClientboundTracerPacket.TracerData t : tracers) {
            ACTIVE.add(new Tracer(t.origin(), t.end(), t.color(), now, shooter));
        }
    }

    /** 每客户端 tick：推进 + 呼啸判定 + 清理。 */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        LocalPlayer player = mc.player;
        long now = level.getGameTime();
        prevWhizzIntensity = whizzIntensity;
        boolean anyWhiz = false;
        Iterator<Tracer> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Tracer t = it.next();
            long age = now - t.spawnTick;
            if (age > MAX_AGE_TICKS) {
                it.remove();
                continue;
            }
            double head = SPEED * age;
            if (head - TAIL > t.length) {
                it.remove();
                continue;
            }
            // 自己射出的子弹不触发呼啸 / 擦身屏闪（否则连发时耳边全是自己子弹的呼啸声）
            boolean ownShot = player != null && t.shooter != null && t.shooter.equals(player.getUUID());
            if (player != null && !t.whizzed && !ownShot) {
                Vec3 hp = t.origin.add(t.dir.scale(head));
                if (hp.distanceTo(player.getEyePosition()) <= WHIZZ_RADIUS
                        && hp.distanceTo(t.end) > WHIZZ_MIN_DIST_TO_END) {
                    t.whizzed = true;
                    anyWhiz = true;
                    // 只做很小的屏边提示，且绝不叠层驱动「受伤闪红」（hitFlash 只留给真正中弹）：
                    // 否则 AI 混战时每颗掠过附近的子弹都会给全屏红色叠层加分，屏幕会疯狂闪烁。
                    if (RANDOM.nextFloat() < WHIZZ_SOUND_CHANCE) {
                        SoundEvent ev = GunSounds.bulletPass();
                        if (ev != null) {
                            level.playSound((Player) player, BlockPos.containing(hp), ev,
                                    SoundSource.AMBIENT, 0.5F, 0.9F + RANDOM.nextFloat() * 0.2F);
                        }
                    }
                }
            }
        }
        whizzIntensity = Math.max(0.0F, whizzIntensity - WHIZZ_DECAY);
        if (anyWhiz) {
            whizzIntensity = Math.min(WHIZZ_MAX, whizzIntensity + WHIZZ_ATTACK);
        }
    }

    /** 世界空间渲染：在 AFTER_ENTITIES 阶段画发光折线。 */
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || ACTIVE.isEmpty()) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Vec3 cameraPos = event.getCamera().getPosition();
        long now = level.getGameTime();
        float pt = event.getPartialTick().getGameTimeDeltaTicks();

        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (Tracer t : ACTIVE) {
            double age = (now - t.spawnTick) + pt;
            double head = SPEED * age;
            double tail = head - TAIL;
            if (tail >= t.length) {
                continue;
            }
            double from = Math.max(0.0, tail);
            double to = Math.min(t.length, head);
            if (to <= from) {
                continue;
            }
            // 越接近终点越淡（子弹"飞出去"的感觉）
            float a = (float) Mth.clamp(1.0 - (head - t.length) / TAIL, 0.25, 1.0);
            Vec3 p0 = t.origin.add(t.dir.scale(from));
            Vec3 p1 = t.origin.add(t.dir.scale(to));
            int r = (t.color >> 16) & 0xFF;
            int g = (t.color >> 8) & 0xFF;
            int b = t.color & 0xFF;
            lines.addVertex(pose.last().pose(), (float) p0.x, (float) p0.y, (float) p0.z)
                    // 注意：r/g/b 是 0..255 的 int；若第四个参数传 float，Java 会选
                    // setColor(float,float,float,float) 重载，它内部再 ×255，导致颜色被二次放大
                    // 成紫。这里把 alpha 也转成 int，强制走 setColor(int,int,int,int)，按 0..255 直写。
                    .setColor(r, g, b, (int) (a * 255.0F)).setNormal(0.0F, 1.0F, 0.0F);
            lines.addVertex(pose.last().pose(), (float) p1.x, (float) p1.y, (float) p1.z)
                    // 注意：r/g/b 是 0..255 的 int；若第四个参数传 float，Java 会选
                    // setColor(float,float,float,float) 重载，它内部再 ×255，导致颜色被二次放大
                    // 成紫。这里把 alpha 也转成 int，强制走 setColor(int,int,int,int)，按 0..255 直写。
                    .setColor(r, g, b, (int) (a * 255.0F)).setNormal(0.0F, 1.0F, 0.0F);
        }
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }

    /** 单条曳光（客户端）。 */
    private static final class Tracer {
        final Vec3 origin;
        final Vec3 dir;     // 归一化方向
        final double length;
        final Vec3 end;
        final int color;
        final long spawnTick;
        final UUID shooter;
        boolean whizzed = false;

        Tracer(Vec3 origin, Vec3 end, int color, long spawnTick, UUID shooter) {
            this.origin = origin;
            this.end = end;
            this.dir = end.subtract(origin).normalize();
            this.length = origin.distanceTo(end);
            this.color = color;
            this.spawnTick = spawnTick;
            this.shooter = shooter;
        }
    }
}
