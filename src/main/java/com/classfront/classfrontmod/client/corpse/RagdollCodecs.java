package com.classfront.classfrontmod.client.corpse;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

/**
 * 布娃娃所需的编解码工具。
 *
 * <p>单独放在这里而不是塞进 {@link RagdollSetup}，是因为 RagdollSetup 会被服务端加载，
 * 而这个 holder 持有 codec 常量更清晰；同时避免 record 里堆叠一堆静态成员。</p>
 */
public final class RagdollCodecs {
    private RagdollCodecs() {
    }

    public static final StreamCodec<ByteBuf, RagdollSetup> SETUP = StreamCodec.composite(
            ByteBufCodecs.BOOL, RagdollSetup::blood,
            ByteBufCodecs.BOOL, RagdollSetup::burned,
            ByteBufCodecs.BOOL, RagdollSetup::explosive,
            ByteBufCodecs.FLOAT, setup -> setup.deathImpulse().x(),
            ByteBufCodecs.FLOAT, setup -> setup.deathImpulse().y(),
            ByteBufCodecs.FLOAT, setup -> setup.deathImpulse().z(),
            (blood, burned, explosive, x, y, z) ->
                    new RagdollSetup(blood, burned, explosive, new Vector3f(x, y, z)));

    @NotNull
    public static StreamCodec<ByteBuf, RagdollSetup> setup() {
        return SETUP;
    }
}
