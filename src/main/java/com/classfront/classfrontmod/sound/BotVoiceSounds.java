package com.classfront.classfrontmod.sound;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashMap;
import java.util.Map;

/**
 * 人机的全部音效注册（复刻 BlockFront 的 {@code team/} 语音 + 共用惨叫/战吼音）。
 *
 * <p>两套阵营语音（{@code team_a} / {@code team_b}）各 7 种类型（go / grenade / hurt /
 * reloading / spotted / taunt / intro），再加上全人类共用的 10 种（scream / scream_explosion /
 * hurt / gasp / panic / cough / warcry / warcry_distant / warcry_crowd / whistle）。</p>
 *
 * <p>{@link #BY_ID} 把「音效事件完整 id」映射到注册holder，供语音包（{@code VoicePack}）
 * 按 JSON 里写的 ResourceLocation 反查，也供客户端把网络包里的 id 解回 {@link SoundEvent}。</p>
 */
public final class BotVoiceSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, ClassFrontMod.MODID);

    /** 音效事件完整 id（{@code "<modid>:<path>"}）→ 注册 holder。 */
    private static final Map<String, DeferredHolder<SoundEvent, SoundEvent>> BY_ID = new HashMap<>();

    private static DeferredHolder<SoundEvent, SoundEvent> reg(String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, path);
        DeferredHolder<SoundEvent, SoundEvent> holder =
                SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(id));
        BY_ID.put(id.toString(), holder);
        return holder;
    }

    // ---- 阵营 A 语音（7 种）-------------------------------------------------
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_GO = reg("team_a.bot.go");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_GRENADE = reg("team_a.bot.grenade");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_HURT = reg("team_a.bot.hurt");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_RELOADING = reg("team_a.bot.reloading");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_SPOTTED = reg("team_a.bot.spotted");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_TAUNT = reg("team_a.bot.taunt");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_A_INTRO = reg("team_a.bot.intro");

    // ---- 阵营 B 语音（7 种）-------------------------------------------------
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_GO = reg("team_b.bot.go");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_GRENADE = reg("team_b.bot.grenade");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_HURT = reg("team_b.bot.hurt");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_RELOADING = reg("team_b.bot.reloading");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_SPOTTED = reg("team_b.bot.spotted");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_TAUNT = reg("team_b.bot.taunt");
    public static final DeferredHolder<SoundEvent, SoundEvent> TEAM_B_INTRO = reg("team_b.bot.intro");

    // ---- 全人类共用（10 种）------------------------------------------------
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_SCREAM = reg("team.shared.scream");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_SCREAM_EXPLOSION = reg("team.shared.scream.explosion");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_HURT = reg("team.shared.hurt");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_GASP = reg("team.shared.gasp");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_PANIC = reg("team.shared.panic");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_COUGH = reg("team.shared.cough");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_WARCRY = reg("team.shared.warcry");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_WARCRY_DISTANT = reg("team.shared.warcry.distant");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_WARCRY_CROWD = reg("team.shared.warcry.crowd");
    public static final DeferredHolder<SoundEvent, SoundEvent> SHARED_WHISTLE = reg("team.shared.whistle");

    // ---- 内置语音包的独立事件（每存档强制指定语音包时用，不受资源包启用状态影响）----
    /** 空事件：语音包设为「关闭」时路由到这里静默。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> SILENT = reg("voice.silent");
    private static final Map<String, DeferredHolder<SoundEvent, SoundEvent>> PACK_EVENTS = new HashMap<>();

    static {
        for (String pack : new String[]{"gb", "us"}) {
            for (String type : new String[]{"go", "grenade", "hurt", "reloading", "spotted", "taunt", "intro"}) {
                PACK_EVENTS.put(pack + "." + type, reg("voice." + pack + "." + type));
            }
        }
    }

    private BotVoiceSounds() {
    }

    /** 按完整 id 反查 holder（语音包解析用）。 */
    public static DeferredHolder<SoundEvent, SoundEvent> byId(String fullId) {
        return BY_ID.get(fullId);
    }

    /** 客户端：把网络包里的 id 解回 {@link SoundEvent}（找不到返回 null，调用方判空跳过）。 */
    public static SoundEvent resolveEvent(ResourceLocation id) {
        DeferredHolder<SoundEvent, SoundEvent> holder = BY_ID.get(id.toString());
        return holder == null ? null : holder.get();
    }
}
