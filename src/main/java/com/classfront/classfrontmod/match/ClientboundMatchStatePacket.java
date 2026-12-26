package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端 的对局状态包（每 2 tick 一次，每人一份）。
 *
 * <p>必须每人一份的原因是 {@link #myTeam} 是接收者视角的信息。</p>
 *
 * <p>客户端解包策略：列表为空则按数量新建，否则<b>按序就地更新已有对象</b> ——
 * 世界渲染和小地图航点持有这些对象引用，重建会让图标闪烁。</p>
 */
public record ClientboundMatchStatePacket(@NotNull String stage, int remainingTicks,
                                          int scoreA, int scoreB, byte myTeam,
                                          @NotNull List<PointState> points,
                                          @NotNull List<AmmoState> ammoPoints,
                                          @NotNull List<PlayerTeam> playerTeams) implements CustomPacketPayload {

    public static final byte TEAM_NONE = 0;
    public static final byte TEAM_A = 1;
    public static final byte TEAM_B = 2;

    public static final Type<ClientboundMatchStatePacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "match_state"));

    /** 单个占领点的可同步状态。 */
    public record PointState(@NotNull String title, double x, double y, double z,
                             @NotNull String owner, @NotNull String capturing, @NotNull String lastProgress,
                             int progress, boolean contested,
                             @Nullable AABB box) {
    }

    public record AmmoState(double x, double y, double z) {
    }

    /**
     * 玩家 → 队伍。客户端只有自己的队伍是不够的：队友名牌、友军标记都要靠它。
     * 人数规模是「一个班」，整份列表几十字节，跟着状态包一起发最省事。
     */
    public record PlayerTeam(@NotNull java.util.UUID uuid, byte team) {
    }

    public static final StreamCodec<FriendlyByteBuf, ClientboundMatchStatePacket> STREAM_CODEC =
            StreamCodec.of(ClientboundMatchStatePacket::encode, ClientboundMatchStatePacket::decode);

    private static void encode(FriendlyByteBuf buf, ClientboundMatchStatePacket p) {
        buf.writeUtf(p.stage());
        buf.writeVarInt(p.remainingTicks());
        buf.writeVarInt(p.scoreA());
        buf.writeVarInt(p.scoreB());
        buf.writeByte(p.myTeam());

        buf.writeVarInt(p.points().size());
        for (PointState s : p.points()) {
            buf.writeUtf(s.title());
            buf.writeDouble(s.x());
            buf.writeDouble(s.y());
            buf.writeDouble(s.z());
            buf.writeUtf(s.owner());
            buf.writeUtf(s.capturing());
            buf.writeUtf(s.lastProgress());
            buf.writeVarInt(s.progress());
            buf.writeBoolean(s.contested());
            AABB box = s.box();
            buf.writeBoolean(box != null);
            if (box != null) {
                buf.writeDouble(box.minX);
                buf.writeDouble(box.minY);
                buf.writeDouble(box.minZ);
                buf.writeDouble(box.maxX);
                buf.writeDouble(box.maxY);
                buf.writeDouble(box.maxZ);
            }
        }

        buf.writeVarInt(p.ammoPoints().size());
        for (AmmoState s : p.ammoPoints()) {
            buf.writeDouble(s.x());
            buf.writeDouble(s.y());
            buf.writeDouble(s.z());
        }

        buf.writeVarInt(p.playerTeams().size());
        for (PlayerTeam t : p.playerTeams()) {
            buf.writeUUID(t.uuid());
            buf.writeByte(t.team());
        }
    }

    private static ClientboundMatchStatePacket decode(FriendlyByteBuf buf) {
        String stage = buf.readUtf();
        int remaining = buf.readVarInt();
        int scoreA = buf.readVarInt();
        int scoreB = buf.readVarInt();
        byte myTeam = buf.readByte();

        int pointCount = buf.readVarInt();
        List<PointState> points = new ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            String title = buf.readUtf();
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            String owner = buf.readUtf();
            String capturing = buf.readUtf();
            String lastProgress = buf.readUtf();
            int progress = buf.readVarInt();
            boolean contested = buf.readBoolean();
            AABB box = null;
            if (buf.readBoolean()) {
                box = new AABB(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble());
            }
            points.add(new PointState(title, x, y, z, owner, capturing, lastProgress, progress, contested, box));
        }

        int ammoCount = buf.readVarInt();
        List<AmmoState> ammo = new ArrayList<>(ammoCount);
        for (int i = 0; i < ammoCount; i++) {
            ammo.add(new AmmoState(buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }

        int teamCount = buf.readVarInt();
        List<PlayerTeam> playerTeams = new ArrayList<>(teamCount);
        for (int i = 0; i < teamCount; i++) {
            playerTeams.add(new PlayerTeam(buf.readUUID(), buf.readByte()));
        }
        return new ClientboundMatchStatePacket(stage, remaining, scoreA, scoreB, myTeam, points, ammo, playerTeams);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
