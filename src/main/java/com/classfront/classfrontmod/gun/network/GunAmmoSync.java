package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 弹匣状态同步（服务端 → 客户端）：把权威弹量 / 换弹剩余时间推给持枪玩家，
 * 供 HUD 显示「本弹匣剩余 / 弹匣容量」。
 */
public final class GunAmmoSync {
    private GunAmmoSync() {
    }

    /** 把当前弹匣状态推给该玩家（仅服务端玩家有效）。 */
    public static void send(Player player, GunItem gun, ItemStack stack) {
        if (!(player instanceof ServerPlayer sp)) {
            return;
        }
        long fin = gun.getReloadFinish(stack);
        int remaining = 0;
        if (fin > 0) {
            remaining = (int) Math.max(1L, fin - player.level().getGameTime());
        }
        sp.connection.send(new ClientboundCustomPayloadPacket(
                new ClientboundAmmoPacket(gun.getAmmo(stack), gun.getReserve(stack), remaining)));
    }
}
