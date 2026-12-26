package com.classfront.classfrontmod.client.notification;

import net.minecraft.network.chat.Component;

/**
 * 通知里的一个可点击按钮/响应项。
 *
 * @param label  按钮文案
 * @param tooltip 悬停提示，可为 {@code null}
 * @param action 点击回调
 */
public record NotificationAction(Component label, Component tooltip, Runnable action) {
}
