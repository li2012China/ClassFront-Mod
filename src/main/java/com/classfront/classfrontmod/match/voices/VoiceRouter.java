package com.classfront.classfrontmod.match.voices;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.VoiceSettings;
import com.classfront.classfrontmod.match.VoiceSettingsManager;
import net.minecraft.resources.ResourceLocation;

/**
 * 每存档语音资源包路由：把「阵营语音事件」（{@code team_a.bot.go} / {@code team_b.bot.*}）
 * 按当前存档设置改写成实际要播的声音事件 —— 两个阵营各自独立配置。
 *
 * <ul>
 *   <li>{@code default}：原样返回 —— 由启用的资源包（英阵营 / 美阵营）决定声音，未装则无声；</li>
 *   <li>{@code gb} / {@code us}：改写成内置的 {@code voice.gb.<类型>} / {@code voice.us.<类型>}，
 *       音频已放在主资源目录里，<b>不受资源包启用状态影响</b>；</li>
 *   <li>{@code off}：改写成空事件 {@code voice.silent}（静音，不报错）。</li>
 * </ul>
 *
 * <p>统一在 {@code EntitySoundPacket} 构造时调用，所以 AI 喊话、呼救语音等所有走该包的
 * 阵营语音都会自动应用设置。</p>
 */
public final class VoiceRouter {

    private static final String[] TYPES = {"go", "grenade", "hurt", "reloading", "spotted", "taunt", "intro"};

    private VoiceRouter() {
    }

    /** 把阵营语音事件 id 路由成当前存档实际要播的事件 id（非阵营语音原样返回）。 */
    public static ResourceLocation route(ResourceLocation id) {
        if (id == null || !ClassFrontMod.MODID.equals(id.getNamespace())) {
            return id;
        }
        String path = id.getPath();
        String team;
        if (path.startsWith("team_a.bot.")) {
            team = MatchTeam.TEAM_A;
        } else if (path.startsWith("team_b.bot.")) {
            team = MatchTeam.TEAM_B;
        } else {
            return id;
        }
        String type = voiceType(path);
        if (type == null) {
            return id;
        }
        String pack;
        try {
            pack = VoiceSettingsManager.get().settings().voicePackFor(team);
        } catch (Throwable t) {
            return id;
        }
        if (pack == null || pack.equals(VoiceSettings.PACK_DEFAULT)) {
            return id;
        }
        if (VoiceSettings.PACK_OFF.equals(pack)) {
            return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "voice.silent");
        }
        if (VoiceSettings.PACK_GB.equals(pack) || VoiceSettings.PACK_US.equals(pack)) {
            return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "voice." + pack + "." + type);
        }
        return id;
    }

    /** 识别 {@code team_a.bot.<type>} / {@code team_b.bot.<type>}，返回 type；不是则返回 null。 */
    private static String voiceType(String path) {
        if (!path.startsWith("team_a.bot.") && !path.startsWith("team_b.bot.")) {
            return null;
        }
        String type = path.substring("team_a.bot.".length());
        for (String t : TYPES) {
            if (t.equals(type)) {
                return type;
            }
        }
        return null;
    }
}
