package com.classfront.classfrontmod.match;

/**
 * 每个存档独立的语音设置（存在存档目录 {@code classfrontmod/voice_settings.json}）。
 *
 * <p>两个阵营（TeamA / TeamB）的 AI 阵营语音包、战前动员音频、战前动员字幕都可以<b>分别</b>配置；
 * 「语音音量」「动员音量」也属于本模组的独立缩放，取值 0% ~ 150%，不影响原版音量选项。</p>
 *
 * @param voicePackA     阵营 A 的 AI 语音资源包：{@code default} 跟随已启用的资源包 / {@code gb} /
 *                       {@code us} / {@code off} 关闭
 * @param rallyAudioA    阵营 A 的战前动员音频 key（见 {@link RallyAudio}），{@code none} = 不播放
 * @param rallySubtitleA 阵营 A 的战前动员字幕（留空则使用该音频的默认字幕）
 * @param voiceVolume    AI 语音音量倍率（0.0 ~ 1.5）
 * @param rallyVolume    战前动员音量倍率（0.0 ~ 1.5）
 */
public record VoiceSettings(
        String voicePackA, String rallyAudioA, String rallySubtitleA,
        String voicePackB, String rallyAudioB, String rallySubtitleB,
        float voiceVolume, float rallyVolume) {

    public static final String PACK_DEFAULT = "default";
    public static final String PACK_GB = "gb";
    public static final String PACK_US = "us";
    public static final String PACK_OFF = "off";

    public static final int MAX_SUBTITLE_LEN = 200;
    public static final float MIN_VOLUME = 0.0F;
    public static final float MAX_VOLUME = 1.5F;

    public static final VoiceSettings DEFAULT = new VoiceSettings(
            PACK_DEFAULT, RallyAudio.STUDENT1.key(), "",
            PACK_DEFAULT, RallyAudio.STUDENT1.key(), "",
            1.0F, 1.0F);

    /** 某阵营的 AI 语音资源包。 */
    public String voicePackFor(String teamName) {
        return MatchTeam.TEAM_B.equals(teamName) ? voicePackB : voicePackA;
    }

    /** 某阵营的战前动员音频 key。 */
    public String rallyAudioFor(String teamName) {
        return MatchTeam.TEAM_B.equals(teamName) ? rallyAudioB : rallyAudioA;
    }

    /** 某阵营的战前动员字幕。 */
    public String rallySubtitleFor(String teamName) {
        return MatchTeam.TEAM_B.equals(teamName) ? rallySubtitleB : rallySubtitleA;
    }

    public VoiceSettings sanitized() {
        return new VoiceSettings(
                sanitizePack(voicePackA),
                RallyAudio.byKey(rallyAudioA).key(),
                sanitizeSubtitle(rallySubtitleA),
                sanitizePack(voicePackB),
                RallyAudio.byKey(rallyAudioB).key(),
                sanitizeSubtitle(rallySubtitleB),
                sanitizeVolume(voiceVolume),
                sanitizeVolume(rallyVolume));
    }

    private static String sanitizePack(String raw) {
        return switch (raw == null ? "" : raw) {
            case PACK_GB, PACK_US, PACK_OFF -> raw;
            default -> PACK_DEFAULT;
        };
    }

    private static String sanitizeSubtitle(String raw) {
        String sub = raw == null ? "" : raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (sub.length() > MAX_SUBTITLE_LEN) {
            sub = sub.substring(0, MAX_SUBTITLE_LEN);
        }
        return sub;
    }

    public static float sanitizeVolume(float raw) {
        if (Float.isNaN(raw)) {
            return 1.0F;
        }
        return Math.max(MIN_VOLUME, Math.min(MAX_VOLUME, raw));
    }
}
