package com.classfront.classfrontmod;

import com.classfront.classfrontmod.block.ModBlocks;
import com.classfront.classfrontmod.client.corpse.CorpseSounds;
import com.classfront.classfrontmod.creativetab.ModCreativeModeTabs;
import com.classfront.classfrontmod.entity.ModEntities;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.friends.NetherLinkBridge;
import com.classfront.classfrontmod.item.ModItems;
import com.classfront.classfrontmod.sound.ModSounds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(ClassFrontMod.MODID)
public class ClassFrontMod {
    public static final String MODID = "classfrontmod";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public ClassFrontMod(IEventBus modEventBus) {
        LOGGER.info("ClassFrontMod initializing");
        // 先触发 ModGuns 的静态块（96 把 BlockFront 枪械注册到 ModItems.ITEMS）
        LOGGER.info("Registering {} BlockFront guns", ModGuns.GUN_LIST.size());
        ModItems.ITEMS.register(modEventBus);
        ModBlocks.BLOCKS.register(modEventBus);
        ModEntities.ENTITY_TYPES.register(modEventBus);
        ModCreativeModeTabs.CREATIVE_MODE_TABS.register(modEventBus);
        GunSounds.SOUNDS.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
        // 征服模式音效 / 音乐（占领、警报、热身/开局/悬念/结算）
        com.classfront.classfrontmod.match.MatchSounds.SOUNDS.register(modEventBus);
        // AI 人机语音 + 共用惨叫/战吼音
        com.classfront.classfrontmod.sound.BotVoiceSounds.SOUNDS.register(modEventBus);
        // 自定义粒子（枪口火焰 muzzle_flash）
        com.classfront.classfrontmod.particle.ModParticleTypes.PARTICLE_TYPES.register(modEventBus);
        // CorpseSounds 的 DeferredHolder 是它的静态字段 —— 必须在这里就把它加载起来，
        // 否则第一次播苍蝇声（游戏中）才初始化，那时 SOUND_EVENT 注册表已经冻结，注册会直接炸。
        LOGGER.info("Registering {} corpse ambience sounds", CorpseSounds.FLIES.size());

        // 内置 NetherLink：好友列表 + WebRTC P2P 联机（服务器生命周期与命令走同时总线）
        NetherLinkBridge.init();
        NeoForge.EVENT_BUS.register(new NetherLinkBridge());

        // 资源包列表里的两套可选阵营语音（GB / US），默认不启用，装哪个用哪个
        modEventBus.addListener(this::onAddPackFinders);
    }

    private void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        event.addPackFinders(
                ResourceLocation.fromNamespaceAndPath(MODID, "packs/voice_gb"),
                PackType.CLIENT_RESOURCES,
                Component.literal("ClassFront 英阵营语音"),
                PackSource.BUILT_IN,
                false,
                Pack.Position.TOP);
        event.addPackFinders(
                ResourceLocation.fromNamespaceAndPath(MODID, "packs/voice_us"),
                PackType.CLIENT_RESOURCES,
                Component.literal("ClassFront 美阵营语音"),
                PackSource.BUILT_IN,
                false,
                Pack.Position.TOP);
    }
}
