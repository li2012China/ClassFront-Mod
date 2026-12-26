package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.corpse.CorpseEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 抓客户端侧的方块更新，实时刷新布娃娃脚下已经烘焙好的地形碰撞体。
 *
 * <p>放进 {@code client} 段是刻意的：这个 mixin 直接调用客户端专属的
 * {@link CorpseEvents}，若挂在公共段，专用服务器加载 {@code Level} 时就会因为
 * 找不到客户端类而崩。</p>
 */
@Mixin(Level.class)
public class LevelBlockChangeMixin {

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("RETURN"))
    private void classfront$onSetBlock(BlockPos pos, BlockState state, int flags, int recursionLeft,
                                       CallbackInfoReturnable<Boolean> cir) {
        if (!((Level) (Object) this instanceof ClientLevel)) {
            return;
        }
        CorpseEvents.onBlockChanged(pos, state);
    }
}
