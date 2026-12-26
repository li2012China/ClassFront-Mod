package com.classfront.classfrontmod.client.audio;

import com.classfront.classfrontmod.ClassFrontMod;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.EXTEfx;

/**
 * OpenAL EFX 能力的探测与封装修饰层。
 *
 * <p>Minecraft 自己在 {@code com.mojang.blaze3d.audio.Library} 里调用过
 * {@code AL.createCapabilities(ALC.createCapabilities(device))}，所以只要驱动（OpenAL Soft）
 * 支持 EFX，LWJGL 的 {@link EXTEfx} 静态入口就已经有函数指针了。这里只负责：</p>
 * <ul>
 *   <li>{@link #isSupported()} —— 能力探测；不支持时整个声学物理静默降级为 no-op</li>
 *   <li>低通滤波器的<b>池化</b>分配 / 改参数 / 归还</li>
 *   <li>一个全局混响总线（aux effect slot），所有音源挂 aux send</li>
 * </ul>
 *
 * <p><b>坑：OpenAL 的低通滤波器没有"截止频率"这个参数。</b> 它只有 {@code AL_LOWPASS_GAIN}
 * （整体增益）和 {@code AL_LOWPASS_GAINHF}（高频增益，参考频率固定 5000Hz）两个可调量。
 * 所以"遮挡程度"要映射成高频增益的衰减，而不是调某个 cutoff。</p>
 *
 * <h3>★ AL 错误状态是全局的，必须自己擦屁股</h3>
 * <p>OpenAL 的错误队列挂在当前 context 上，<b>任何线程</b>留下的错误都会被下一个
 * {@code alGetError()} 读到。Minecraft 的 {@code OpenAlUtil#checkALError} 在
 * {@code alGenSources} / {@code alGenBuffers} 之后调用它，只要队列里有别人留下的错误，
 * MC 就会判定自己分配失败 —— 表现为日志里刷
 * {@code Allocate new source: Invalid name parameter} 然后<b>整个游戏再没有任何声音</b>。</p>
 *
 * <p>所以这里的每条 AL 调用都遵循三段式：<b>调用前清空 → 调用 → 调用后清空并记录</b>。
 * 只要错误累计超过 {@value #ERROR_BUDGET} 次，立刻永久停用整个声学物理。</p>
 */
public final class OpenAlFx {
    /** {@code AL_LOWPASS_GAINHF} 的下限：留一点高频，避免完全变成一团嗡嗡。 */
    private static final float MIN_HF = 0.02F;
    private static final float MIN_GAIN = 0.15F;

    /** 滤波器池容量 —— 与 {@link SpatialAudio} 同时跟踪的音源上限一致。 */
    public static final int MAX_FILTERS = 48;
    /** 累计多少次 AL 错误就永久停用（留点余量给偶发的驱动抖动）。 */
    private static final int ERROR_BUDGET = 8;

    @Nullable
    private static Boolean supported;
    private static long nextProbeAt;
    /** 探测失败后隔多久再试（毫秒）。 */
    private static final long PROBE_INTERVAL_MS = 5_000L;
    private static int auxSlot;
    private static int reverb;
    private static boolean reverbReady;
    private static boolean failed;
    private static int errorCount;

    /** 池化的低通滤波器：分配（{@code alGenFilters}）只做 {@value #MAX_FILTERS} 次，之后只借用/归还。 */
    private static final int[] FILTER_IDS = new int[MAX_FILTERS];
    private static final boolean[] FILTER_USED = new boolean[MAX_FILTERS];

    private OpenAlFx() {
    }

    /**
     * 驱动是否支持 EFX。
     *
     * <p>结果只在"支持"时才被记住：游戏刚启动 / 声音设备重载时还没有 AL context，
     * 这时返回 false 但下次还会重新探测。</p>
     */
    public static synchronized boolean isSupported() {
        if (failed) {
            return false;
        }
        if (supported != null && supported) {
            return true;
        }
        // 探测失败时别每次播放都重来一遍（游戏刚起来时压根还没有 AL context）
        long now = System.currentTimeMillis();
        if (now < nextProbeAt) {
            return false;
        }
        nextProbeAt = now + PROBE_INTERVAL_MS;
        supported = probe();
        return supported;
    }

    private static boolean probe() {
        try {
            long context = ALC10.alcGetCurrentContext();
            if (context == 0L) {
                return false;
            }
            long device = ALC10.alcGetContextsDevice(context);
            if (device == 0L) {
                return false;
            }
            ALCCapabilities capabilities = ALC.createCapabilities(device);
            ClassFrontMod.LOGGER.info("ClassFront 声学物理：OpenAL EFX {}", capabilities.ALC_EXT_EFX ? "可用" : "不可用");
            return capabilities.ALC_EXT_EFX;
        } catch (Throwable error) {
            ClassFrontMod.LOGGER.debug("ClassFront 声学物理：EFX 探测失败", error);
            return false;
        }
    }

    /** 是否已经因为出错被永久停用。 */
    public static synchronized boolean isFailed() {
        return failed;
    }

    /**
     * 当前线程能不能碰 OpenAL。
     *
     * <p>{@link SpatialAudio} 的周期更新跑在 <b>渲染线程</b>，而 context 是 MC 在声音引擎里
     * current 起来的。万一这个线程上根本没有 current context，所有 AL 调用都会产生错误 ——
     * 那就什么都别做，直接降级（宁可没效果，也不能把错误留给 MC 把声音搞没了）。</p>
     */
    public static boolean hasContext() {
        try {
            if (ALC10.alcGetCurrentContext() != 0L) {
                return true;
            }
        } catch (Throwable ignored) {
            // 忽略：走下面的停用分支
        }
        disable(new IllegalStateException("当前线程没有 current OpenAL context（线程=" + Thread.currentThread().getName() + "）"));
        return false;
    }

    /** 一次性永久关停（真出过一次错就别再折腾了，免得每 tick 打印）。 */
    private static synchronized void disable(Throwable error) {
        if (!failed) {
            ClassFrontMod.LOGGER.warn("ClassFront 声学物理已停用：{}", error.toString());
        }
        failed = true;
        supported = Boolean.FALSE;
    }

    /**
     * 清空并消费掉错误队列里残留的错误。
     *
     * <p><b>这是防止游戏突然没声音的关键</b>：把我们自己产生的错误吃掉，
     * MC 的 {@code checkALError} 才不会替我们背锅。</p>
     *
     * @return 第一个错误码（{@code AL_NO_ERROR} 表示一切正常）
     */
    private static int drain(String where) {
        int first = AL10.AL_NO_ERROR;
        try {
            for (int i = 0; i < 8; i++) {
                int error = AL10.alGetError();
                if (error == AL10.AL_NO_ERROR) {
                    break;
                }
                if (first == AL10.AL_NO_ERROR) {
                    first = error;
                }
            }
        } catch (Throwable ignored) {
            return AL10.AL_NO_ERROR;
        }
        if (first != AL10.AL_NO_ERROR) {
            noteError(where, first);
        }
        return first;
    }

    private static String describe(int error) {
        if (error == AL10.AL_INVALID_NAME) {
            return "AL_INVALID_NAME（id 无效 / 已被删除）";
        }
        if (error == AL10.AL_INVALID_ENUM) {
            return "AL_INVALID_ENUM（参数不被支持）";
        }
        if (error == AL10.AL_INVALID_VALUE) {
            return "AL_INVALID_VALUE（取值越界）";
        }
        if (error == AL10.AL_INVALID_OPERATION) {
            return "AL_INVALID_OPERATION（状态不允许 / 无 context）";
        }
        if (error == AL10.AL_OUT_OF_MEMORY) {
            return "AL_OUT_OF_MEMORY（OpenAL 对象耗尽）";
        }
        return "0x" + Integer.toHexString(error);
    }

    private static synchronized void noteError(String where, int error) {
        errorCount++;
        if (errorCount <= ERROR_BUDGET) {
            ClassFrontMod.LOGGER.warn("ClassFront 声学物理：AL 错误 @{} → {}（第 {} 次，线程={}）",
                where, describe(error), errorCount, Thread.currentThread().getName());
        }
        if (errorCount >= ERROR_BUDGET) {
            disable(new IllegalStateException("AL 错误累计 " + errorCount + " 次，最后一次在 " + where + "：" + describe(error)));
        }
    }

    /**
     * 给某个音源借一个低通滤波器并挂上。
     *
     * <p>滤波器是<b>池化</b>的：整个进程只 {@code alGenFilters} {@value #MAX_FILTERS} 次，
     * 用完归还（只解绑，不删除）。以前是「每次播放都 gen + 用完 delete」，
     * 在音源密集时每秒几十次对象创建/销毁，不仅抖，还容易踩到无效 id。</p>
     *
     * @return filter id，{@code 0} 表示失败（调用方应放弃跟踪这个音源）
     */
    public static int attachLowpass(int source) {
        if (!isSupported() || !hasContext() || source <= 0) {
            return 0;
        }
        if (!AL10.alIsSource(source)) {
            // 音源已经被 MC 回收/删除了 —— 千万别往它身上写参数，那会产生 AL_INVALID_NAME
            return 0;
        }
        int slot = -1;
        synchronized (FILTER_IDS) {
            for (int i = 0; i < MAX_FILTERS; i++) {
                if (!FILTER_USED[i]) {
                    slot = i;
                    FILTER_USED[i] = true;
                    break;
                }
            }
            if (slot < 0) {
                return 0;
            }
        }
        try {
            drain("attachLowpass:pre");
            if (FILTER_IDS[slot] == 0) {
                int filter = EXTEfx.alGenFilters();
                if (drain("alGenFilters") != AL10.AL_NO_ERROR || filter == 0) {
                    synchronized (FILTER_IDS) {
                        FILTER_USED[slot] = false;
                    }
                    return 0;
                }
                FILTER_IDS[slot] = filter;
                EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
            }
            int filter = FILTER_IDS[slot];
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, 1.0F);
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, 1.0F);
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
            drain("attachLowpass:post");
            return filter;
        } catch (Throwable error) {
            synchronized (FILTER_IDS) {
                FILTER_USED[slot] = false;
            }
            disable(error);
            return 0;
        }
    }

    /**
     * 更新某个已挂的滤波器。
     *
     * <p>只改 filter 对象本身 —— OpenAL 会自动同步到所有引用它的 source，
     * 所以整个注销过程不必再碰 source id。</p>
     *
     * @param gain   整体增益（0..1）
     * @param gainHf 高频增益（0..1，越小越闷）
     */
    public static void setLowpass(int filter, float gain, float gainHf) {
        if (failed || filter == 0 || !hasContext()) {
            return;
        }
        try {
            drain("setLowpass:pre");
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, clamp(gain, MIN_GAIN, 1.0F));
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, clamp(gainHf, MIN_HF, 1.0F));
            drain("setLowpass:post");
        } catch (Throwable error) {
            disable(error);
        }
    }

    /**
     * 音源不再参与声学物理：解绑并把滤波器归还池子。
     *
     * <p><b>只解绑不删除</b> —— 滤波器复用，避免频繁的 alGen/alDelete。</p>
     */
    public static void release(int source, int filter) {
        try {
            // 已经停用后只把滤波器收回池子，不再碰任何 OpenAL 对象
            if (source > 0 && !failed && AL10.alIsSource(source)) {
                drain("release:pre");
                AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
                detachReverbSend(source);
                drain("release:post");
            }
            if (filter != 0) {
                synchronized (FILTER_IDS) {
                    for (int i = 0; i < MAX_FILTERS; i++) {
                        if (FILTER_IDS[i] == filter && FILTER_USED[i]) {
                            FILTER_USED[i] = false;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable error) {
            disable(error);
        }
    }

    /** 确保全局混响总线已经建好。 */
    public static synchronized boolean ensureReverb() {
        if (failed) {
            return false;
        }
        if (reverbReady) {
            return true;
        }
        if (!isSupported() || !hasContext()) {
            return false;
        }
        try {
            drain("ensureReverb:pre");
            auxSlot = EXTEfx.alGenAuxiliaryEffectSlots();
            reverb = EXTEfx.alGenEffects();
            EXTEfx.alEffecti(reverb, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
            applyReverb(0.0F);
            EXTEfx.alAuxiliaryEffectSloti(auxSlot, EXTEfx.AL_EFFECTSLOT_EFFECT, reverb);
            drain("ensureReverb:post");
            reverbReady = drain("ensureReverb") == AL10.AL_NO_ERROR;
            return reverbReady;
        } catch (Throwable error) {
            disable(error);
            return false;
        }
    }

    /** 把某个音源的 aux send 接到全局混响槽（距离衰减交给 OpenAL 自动算）。 */
    public static void attachReverbSend(int source) {
        if (!reverbReady || !hasContext() || source <= 0 || !AL10.alIsSource(source)) {
            return;
        }
        try {
            drain("attachReverbSend:pre");
            AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, auxSlot, 0, EXTEfx.AL_FILTER_NULL);
            AL10.alSourcei(source, EXTEfx.AL_AUXILIARY_SEND_FILTER_GAIN_AUTO, AL10.AL_TRUE);
            AL10.alSourcei(source, EXTEfx.AL_AUXILIARY_SEND_FILTER_GAINHF_AUTO, AL10.AL_TRUE);
            drain("attachReverbSend:post");
        } catch (Throwable error) {
            disable(error);
        }
    }

    /** 某个音源不再参与混响。 */
    private static void detachReverbSend(int source) {
        if (!reverbReady) {
            return;
        }
        AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
    }

    /**
     * 按听者所处环境调整混响预设。
     *
     * @param enclosure 0 = 完全空旷的室外，1 = 完全封闭的小房间
     */
    public static synchronized void setReverb(float enclosure) {
        if (!reverbReady || !hasContext()) {
            return;
        }
        try {
            drain("setReverb:pre");
            applyReverb(enclosure);
            drain("setReverb:post");
        } catch (Throwable error) {
            disable(error);
        }
    }

    /** 真正往 effect 上写参数（建槽期间 {@code reverbReady} 还是 false，所以单独抽出来）。 */
    private static void applyReverb(float enclosure) {
        float t = clamp(enclosure, 0.0F, 1.0F);
        // 室外基本不给混响，越封闭衰减时间越长、越密
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_GAIN, lerp(0.02F, 0.42F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_GAINHF, lerp(0.35F, 0.55F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DENSITY, lerp(0.35F, 0.92F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DIFFUSION, 0.75F);
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_TIME, lerp(0.5F, 2.8F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_HFRATIO, 0.65F);
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_REFLECTIONS_GAIN, lerp(0.05F, 0.45F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_REFLECTIONS_DELAY, 0.02F);
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_LATE_REVERB_GAIN, lerp(0.05F, 0.55F, t));
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_LATE_REVERB_DELAY, 0.01F);
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_AIR_ABSORPTION_GAINHF, 0.994F);
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_ROOM_ROLLOFF_FACTOR, 0.0F);
        EXTEfx.alAuxiliaryEffectSloti(auxSlot, EXTEfx.AL_EFFECTSLOT_EFFECT, reverb);
    }

    private static float clamp(float value, float min, float max) {
        return Math.min(max, Math.max(min, value));
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }
}
