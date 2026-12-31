package com.classfront.classfrontmod.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.corpse.CorpseRenderTypes;
import com.classfront.classfrontmod.client.hud.DamageDirectionHud;
import com.classfront.classfrontmod.client.hud.GunHud;
import com.classfront.classfrontmod.client.hud.HealthHud;
import com.classfront.classfrontmod.client.hud.TracerHud;
import com.classfront.classfrontmod.client.renderer.GunGeoModel;
import com.classfront.classfrontmod.client.renderer.GunItemRenderer;
import com.classfront.classfrontmod.client.renderer.RecruitRenderer;
import com.classfront.classfrontmod.entity.FengyoujingProjectile;
import com.classfront.classfrontmod.entity.ModEntities;
import com.classfront.classfrontmod.entity.ThrownGrenadeEntity;
import com.classfront.classfrontmod.friends.presence.PresenceNameSync;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.item.ModItems;
import cool.muyucloud.netherlink.client.NliClient;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import software.bernie.geckolib.renderer.GeoItemRenderer;

@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientEvents {

    /** 内置 NetherLink 的客户端入口（窗口标题钩子）。 */
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // 校门玻璃门贴图带透明像素（能看穿），必须走 cutout 渲染层（与原版门一致）。
        event.enqueueWork(() -> {
            // 玻璃门/木窗门的玻璃部分透明，需走 cutout 渲染层（与原版门一致）。配电室门保持不透明，不动。
            var rt = net.minecraft.client.renderer.RenderType.cutout();
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.classfront.classfrontmod.block.ModBlocks.CAMPUS_GLASS_DOOR.get(), rt);
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.classfront.classfrontmod.block.ModBlocks.DIAMOND_GLASS_DOOR.get(), rt);
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.classfront.classfrontmod.block.ModBlocks.WOOD_WINDOW_DOOR.get(), rt);
        });
        NliClient.init();
        // 倒地布娃娃相机：强制 Sable 走「第一人称绑在头部」而不是默认的拉远相机
        com.classfront.classfrontmod.client.match.SableClientConfig.forceFirstPersonRagdollCamera();
        // NliClient 把实例名来源设成窗口标题钩子；这里换成我们自己的"玩家实时状态"命名。
        // 必须在 NliClient.init() 之后调用，因为它俩写的是同一个 supplier。
        PresenceNameSync.install();
        // 手雷的「已拉栓」模型谓词：读 CUSTOM_DATA 的 bf_primed（对应 BF 的 bf:primed）。
        // 必须在 enqueueWork 里注册 —— ItemProperties 属于资源重载后的客户端状态。
        event.enqueueWork(() -> {
            ResourceLocation primed = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "primed");
            for (DeferredItem<GrenadeItem> holder : ModItems.GRENADES) {
                ItemProperties.register(holder.get(), primed,
                        (stack, level, entity, seed) -> GrenadeItem.isPrimed(stack) ? 1.0F : 0.0F);
            }
        });
    }
    /** 粒子 provider：枪口火焰（寿命 1 tick ≈ 0.05s）。 */
    @SubscribeEvent
    public static void onRegisterParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(com.classfront.classfrontmod.particle.ModParticleTypes.MUZZLE_FLASH.get(),
                com.classfront.classfrontmod.client.particle.MuzzleFlashParticle.Provider::new);
    }

    /** 玩家模型（默认/纤细）追加中枪血渍叠层。 */
    @SubscribeEvent
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (net.minecraft.client.resources.PlayerSkin.Model model : event.getSkins()) {
            if (event.getSkin(model) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr) {
                pr.addLayer(new com.classfront.classfrontmod.client.blood.BloodRenderLayer<>(pr));
            }
        }
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {        event.registerEntityRenderer(ModEntities.FENGYOUJING_PROJECTILE.get(),
                context -> new ThrownItemRenderer<FengyoujingProjectile>(context, 1.0F, true));
        event.registerEntityRenderer(ModEntities.THROWN_GRENADE.get(),
                context -> new ThrownItemRenderer<ThrownGrenadeEntity>(context, 1.0F, true));
        event.registerEntityRenderer(ModEntities.RECRUIT.get(), RecruitRenderer::new);
        // 尸体视角锚点：没有任何外观，用一个空渲染器兜住即可（相机在它内部，本就看不见）
        event.registerEntityRenderer(ModEntities.CORPSE_CAMERA.get(), context -> new NoopRenderer(context));
    }

    /** 注册尸体专用 shader（血迹混合）。没它尸体就退化成普通实体皮肤，不会崩。 */
    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        CorpseRenderTypes.registerShaders(event);
    }

    /** 所有枪共用一个 GeckoLib 渲染器：资源路径由 GunGeoModel 按 gunId 动态解析。 */
    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        GeoItemRenderer<GunItem> renderer = new GunItemRenderer(new GunGeoModel());
        renderer.useAlternateGuiLighting();
        IClientItemExtensions extensions = new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return renderer;
            }
        };
        Item[] guns = ModGuns.GUN_LIST.stream()
                .map(h -> (Item) h.get())
                .toArray(Item[]::new);
        event.registerItem(extensions, guns);
    }

    /** HUD：替换原版准星为 BF 动态准星，并叠加弹药显示与生命值面板。 */
    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.replaceLayer(VanillaGuiLayers.CROSSHAIR, GunHud::renderCrosshair);
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "gun_ammo"),
                GunHud::renderAmmo);
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "player_health"),
                HealthHud::render);
        // 战斗物品栏：武器区（热键栏 0/1/2）+ 投掷物区（3..6，按键 4~7）+ 捏雷进度条
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "loadout_hud"),
                com.classfront.classfrontmod.client.hud.LoadoutHud::render);
        // 右下角「手持物名称」：非枪物品始终显示（枪走弹药面板），取代被压下的 SELECTED_ITEM_NAME
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "held_item_name"),
                com.classfront.classfrontmod.client.hud.HeldItemHud::render);
        // 受击方向提示：准星周围指向攻击者的箭头
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "damage_direction"),
                DamageDirectionHud::render);
        // 子弹擦身而过的微弱红晕
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "tracer_whizz"),
                TracerHud::render);
        // 征服模式：顶部队伍/分数/占领点/倒计时横条 + 居中横幅
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "match_hud"),
                com.classfront.classfrontmod.client.match.DominationHud::render);
        // 倒地（DBNO）界面：挣扎倒计时 / 5 点倒地血 / 救援进度 / 附近队友的救援与拖动提示
        event.registerAbove(VanillaGuiLayers.CROSSHAIR,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "downed_hud"),
                com.classfront.classfrontmod.client.hud.DownedHud::render);
        // 死亡镜头转场黑幕（重生/交还相机时遮住区块装载与视角切换）
        event.registerAbove(
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "downed_hud"),
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "death_fade"),
                com.classfront.classfrontmod.client.match.DeathCinematic::renderFade);
        // 淘汰者卡片（死亡转场）：画在死亡黑幕之上，转场结束前一直可见
        event.registerAbove(
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "death_fade"),
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "death_card"),
                com.classfront.classfrontmod.client.match.DeathCardRenderer::render);
        // 准备阶段过场运镜：电影黑边 + 地图名主标题 + 「占领」副标题
        event.registerAbove(
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "death_card"),
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "warmup_cinematic"),
                com.classfront.classfrontmod.client.match.WarmupCinematic::renderOverlay);
    }
}
