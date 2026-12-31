package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.ServerboundTeamSettingsPacket;
import com.classfront.classfrontmod.match.TeamSettings;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端缓存的当前存档阵营名称/颜色（由服务端同步），并负责把修改提交回服务端。
 */
@OnlyIn(Dist.CLIENT)
public final class TeamSettingsClient {

    private static String nameA = "";
    private static String nameB = "";
    private static int colorA = TeamSettings.DEFAULT_COLOR_A;
    private static int colorB = TeamSettings.DEFAULT_COLOR_B;

    private TeamSettingsClient() {
    }

    public static void onPacket(com.classfront.classfrontmod.match.ClientboundTeamSettingsPacket p) {
        nameA = p.nameA() == null ? "" : p.nameA();
        nameB = p.nameB() == null ? "" : p.nameB();
        colorA = p.colorA() & 0xFFFFFF;
        colorB = p.colorB() & 0xFFFFFF;
        MatchTeam.applyStyles(nameA, colorA, nameB, colorB);
    }

    public static String nameA() {
        return nameA;
    }

    public static String nameB() {
        return nameB;
    }

    public static int colorA() {
        return colorA;
    }

    public static int colorB() {
        return colorB;
    }

    public static void save(String a, int ca, String b, int cb) {
        TeamSettings s = new TeamSettings(a, ca, b, cb).sanitized();
        nameA = s.nameA();
        nameB = s.nameB();
        colorA = s.colorA();
        colorB = s.colorB();
        MatchTeam.applyStyles(nameA, colorA, nameB, colorB);
        PacketDistributor.sendToServer(new ServerboundTeamSettingsPacket(
                s.nameA(), s.colorA(), s.nameB(), s.colorB()));
    }

    public static void reset() {
        nameA = "";
        nameB = "";
        colorA = TeamSettings.DEFAULT_COLOR_A;
        colorB = TeamSettings.DEFAULT_COLOR_B;
        MatchTeam.resetStyles();
    }

    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TeamSettingsScreen) {
            return;
        }
        mc.setScreen(new TeamSettingsScreen());
    }
}
