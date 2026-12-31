package com.classfront.classfrontmod.match;

import org.jetbrains.annotations.Nullable;

/**
 * 战前动员音频表（准备阶段开局播放一条，屏幕中下方同步显示字幕）。
 *
 * <p>音频文件在 {@code assets/classfrontmod/sounds/voice/rally/<key>.ogg}，
 * 声音事件为 {@code classfrontmod:voice.rally.<key>}（注册于 {@link MatchSounds}）。
 * 默认字幕走语言键 {@code voice.classfrontmod.rally.<key>.subtitle}，可在存档的语音设置里覆盖。</p>
 */
public enum RallyAudio {

    NONE("none", null, 0),
    STUDENT1("student1", MatchSounds.RALLY_STUDENT1, 161),
    STUDENT2B("student2b", MatchSounds.RALLY_STUDENT2B, 137),
    STUDENT2("student2", MatchSounds.RALLY_STUDENT2, 195),
    UNION1("union1", MatchSounds.RALLY_UNION1, 124),
    LEADER1("leader1", MatchSounds.RALLY_LEADER1, 209),
    CANTEEN1("canteen1", MatchSounds.RALLY_CANTEEN1, 128);

    private final String key;
    @Nullable
    private final java.util.function.Supplier<net.minecraft.sounds.SoundEvent> sound;
    /** 音频时长（tick），用于字幕显示时长。 */
    private final int durationTicks;

    RallyAudio(String key, @Nullable java.util.function.Supplier<net.minecraft.sounds.SoundEvent> sound, int durationTicks) {
        this.key = key;
        this.sound = sound;
        this.durationTicks = durationTicks;
    }

    public String key() {
        return key;
    }

    @Nullable
    public java.util.function.Supplier<net.minecraft.sounds.SoundEvent> sound() {
        return sound;
    }

    public int durationTicks() {
        return durationTicks;
    }

    public boolean enabled() {
        return sound != null;
    }

    public String soundPath() {
        return "voice.rally." + key;
    }

    public String nameKey() {
        return "voice.classfrontmod.rally." + key;
    }

    public String defaultSubtitleKey() {
        return "voice.classfrontmod.rally." + key + ".subtitle";
    }

    /** 按 key 查（未知/为空回退到默认项，不返回 null）。 */
    public static RallyAudio byKey(@Nullable String key) {
        if (key != null) {
            for (RallyAudio a : values()) {
                if (a.key.equals(key)) {
                    return a;
                }
            }
        }
        return STUDENT1;
    }

    /** GUI 下拉用的全部选项（含「无」）。 */
    public static RallyAudio[] options() {
        return values();
    }
}
