package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.ServerboundClassChangePacket;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import org.jetbrains.annotations.Nullable;

/**
 * 局内兵种选择屏，对应 BlockFront 的 {@code dd}。
 *
 * <p>点选落地：本地先高亮（反馈要即时）→ 发 {@link ServerboundClassChangePacket} → 关屏。
 * 真正的换装与限额校验都在服务端，客户端说了不算。</p>
 */
public final class IngameClassSelectScreen extends ClassSelectScreen {

    public IngameClassSelectScreen(@Nullable Screen parent, MatchTeam team, int[] counts, int current) {
        super(Component.translatable("classfrontmod.class.title"), parent, team, counts, current);
    }

    @Override
    protected void onPick(SoldierClass cls) {
        Minecraft mc = Minecraft.getInstance();
        this.selected = cls.id();
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundCustomPayloadPacket(
                    new ServerboundClassChangePacket(cls.id(), 0)));
        }
        onClose();
    }
}
