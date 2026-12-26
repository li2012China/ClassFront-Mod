package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.mixin.ModelPartAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelPart.Cube;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaterniond;

/**
 * 把一副标准人形骨架（{@code ModelLayers.PLAYER} 那套）拆成六块刚体，并用关节接起来。
 *
 * <p>部位顺序<b>必须稳定</b>：{@link CorpseManager} 靠索引把「当前快照」和「上一tick快照」
 * 的两套部位一一对应起来求速度，两次调用走的是同一段代码，所以只要这里是固定顺序就不会错位。</p>
 *
 * <p>每个 ModelPart 的 {@code storePose()} 给出的是它当前（死亡姿势下）的局部偏移与旋转，
 * 关节锚点则直接用该 ModelPart 的旋转原点 —— 那本来就是脖子/肩膀/胯的位置，
 * 正是物理上合理的连接点。</p>
 */
public final class HumanoidRagdollBuilder {
    private static final Quaterniond IDENTITY = new Quaterniond();

    private HumanoidRagdollBuilder() {
    }

    @NotNull
    public static <T extends LivingEntity> List<CorpsePart> build(@NotNull CorpseFactory factory,
                                                                  @NotNull HumanoidModel<T> model,
                                                                  @NotNull ResourceLocation texture) {
        // 头 = head + hat（帽子层共享同一张皮肤，只是 UV 区不同）
        CorpsePart head = factory.part(CorpsePartType.HEAD, model.head.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.head, model.hat)));
        CorpsePart body = factory.part(CorpsePartType.BODY, model.body.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.body)));
        CorpsePart rightArm = factory.part(CorpsePartType.ARM, model.rightArm.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.rightArm)));
        CorpsePart leftArm = factory.part(CorpsePartType.ARM, model.leftArm.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.leftArm)));
        CorpsePart rightLeg = factory.part(CorpsePartType.LEG, model.rightLeg.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.rightLeg)));
        CorpsePart leftLeg = factory.part(CorpsePartType.LEG, model.leftLeg.storePose(), 1.0,
                ModelPiece.basic(texture, cubesOf(model.leftLeg)));

        head.connect(body, CorpsePart.LIMIT_NECK, IDENTITY);
        rightArm.connect(body, CorpsePart.LIMIT_SHOULDER, IDENTITY);
        leftArm.connect(body, CorpsePart.LIMIT_SHOULDER, IDENTITY);
        rightLeg.connect(body, CorpsePart.LIMIT_HIP, IDENTITY);
        leftLeg.connect(body, CorpsePart.LIMIT_HIP, IDENTITY);

        List<CorpsePart> parts = new ArrayList<>(6);
        parts.add(head);
        parts.add(body);
        parts.add(rightArm);
        parts.add(leftArm);
        parts.add(rightLeg);
        parts.add(leftLeg);
        return parts;
    }

    @NotNull
    private static List<Cube> cubesOf(@NotNull ModelPart... parts) {
        List<Cube> cubes = new ArrayList<>();
        for (ModelPart part : parts) {
            // ModelPart 是 final 类，编译期无法直接转成 mixin 接口，故绕一层 Object
            cubes.addAll(((ModelPartAccessor) (Object) part).classfront$cubes());
        }
        return cubes;
    }
}
