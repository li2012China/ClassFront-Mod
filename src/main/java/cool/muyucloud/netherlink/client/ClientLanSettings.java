package cool.muyucloud.netherlink.client;

/**
 * 「对局域网开放」时是否向好友开放的状态。
 *
 * <p>ClassFront：好友加入恒为开 —— {@code ShareToLanScreen} 与暂停菜单里的开关按钮都已删除，
 * 玩家不再被允许手动关掉。这里保留读写口是为了兼容上游调用点：读取恒定返回 {@code true}，
 * 写入「关」的请求会被忽略。</p>
 */
public final class ClientLanSettings {
    private ClientLanSettings() {
    }

    public static boolean friendsOpen() {
        return true;
    }

    /** 保留兼容：请求开启生效，请求关闭被忽略。 */
    @SuppressWarnings("unused")
    public static void setFriendsOpen(boolean value) {
        // 恒开，不做任何变更
    }
}
