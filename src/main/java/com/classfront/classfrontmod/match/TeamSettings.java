package com.classfront.classfrontmod.match;

/**
 * 每个存档独立的「阵营名称 / 颜色」设置（存在存档目录 {@code classfrontmod/team_settings.json}）。
 *
 * <p>名称为空串表示使用本地化默认名（阵营A / 阵营B）。颜色为 RGB（0xRRGGBB）。</p>
 */
public record TeamSettings(String nameA, int colorA, String nameB, int colorB) {

    public static final int DEFAULT_COLOR_A = 0x7C8608;
    public static final int DEFAULT_COLOR_B = 0x7E3A31;
    public static final int MAX_NAME_LEN = 16;

    public static final TeamSettings DEFAULT =
            new TeamSettings("", DEFAULT_COLOR_A, "", DEFAULT_COLOR_B);

    public TeamSettings sanitized() {
        return new TeamSettings(
                sanitizeName(nameA), colorA & 0xFFFFFF,
                sanitizeName(nameB), colorB & 0xFFFFFF);
    }

    private static String sanitizeName(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (s.length() > MAX_NAME_LEN) {
            s = s.substring(0, MAX_NAME_LEN);
        }
        return s;
    }
}
