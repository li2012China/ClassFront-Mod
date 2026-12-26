package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.NotNull;

/**
 * 尸体专用渲染管线：自定义 core shader（叠加血迹/烧伤）+ 按皮肤纹理缓存的 RenderType。
 *
 * <p>{@code rendertype_corpse} 相比原版 {@code entity_cutout} 多做一件事：从 Sampler3
 * （blood.png / burned.png）按同一套 UV 采样一张血迹图，混进皮肤颜色里。
 * 它在 {@code 0.5 * BloodFac} 的强度下渐显，所以尸体躺得越久越血腥。</p>
 */
public final class CorpseRenderTypes {
    private static final ResourceLocation CORPSE_SHADER_ID =
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "rendertype_corpse");
    private static final Map<ResourceLocation, RenderType> CACHE = new ConcurrentHashMap<>();

    @Nullable
    private static ShaderInstance shaderInstance;
    private static float bloodFactor = 1.0F;

    private CorpseRenderTypes() {
    }

    /** 必须在 {@link RegisterShadersEvent} 里调用，把自定义 shader 编进资源重载流程。 */
    public static void registerShaders(@NotNull RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CORPSE_SHADER_ID,
                    DefaultVertexFormat.NEW_ENTITY), shader -> shaderInstance = shader);
        } catch (IOException e) {
            ClassFrontMod.LOGGER.error("[corpse] Failed to load rendertype_corpse shader", e);
        }
    }

    @Nullable
    public static ShaderInstance shaderInstance() {
        return shaderInstance;
    }

    /** 取（缓存的）某个皮肤纹理对应的尸体 RenderType。 */
    @NotNull
    public static RenderType corpse(@NotNull ResourceLocation texture) {
        return CACHE.computeIfAbsent(texture, CorpseRenderTypes::create);
    }

    @NotNull
    private static RenderType create(@NotNull ResourceLocation texture) {
        // ★ 改用原版实体类型：Sodium 0.8.13 接管了共享 bufferSource 的 endBatch，对不认识的自建
        // RenderType（带自定义 shader）会静默丢弃——所以之前"几何体/着色器都正常、屏幕却什么都没有"。
        // entityCutoutNoCull 是标准实体类型，Sodium/原版都正常合批上屏，且同样走 NEW_ENTITY
        // 顶点格式（皮肤 UV/光照与原版实体一致）。代价是暂时去掉血迹/烧伤着色，皮肤稳定后再补。
        return RenderType.entityCutoutNoCull(texture);
    }

    /**
     * 设置血迹强度并立刻同步到 GPU uniform。
     *
     * <p>OpenGL 的 uniform 是挂在当前 program 上的，所以要先确保 program 已激活
     * （这里显式 {@code setShader}），再写值，否则对还没 use 过的 program 赋值是空操作。</p>
     */
    public static void setBloodFactor(float factor) {
        bloodFactor = factor;
        ShaderInstance shader = shaderInstance;
        if (shader == null) {
            return;
        }
        RenderSystem.setShader(() -> shader);
        shader.safeGetUniform("BloodFac").set(bloodFactor);
    }

    /** 依据死亡类型选择采样 Sampler3 的贴图：烧焦还是血迹。 */
    public static void setCorpseOverlay(@NotNull ResourceLocation overlay) {
        RenderSystem.setShaderTexture(3, overlay);
    }
}
