package com.classfront.classfrontmod.item;

import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BlockFront 全部枪械（96 把）的物品注册。每把枪的 geo/动画/贴图名与注册 id 一致
 * （{@code gun_kar98k} -> geo/item/gun_kar98k.geo.json 等）。
 * 数值按枪型类别套用 BF 的 gun_damage_configs / gun_spread 配置。
 */
public final class ModGuns {

    public static final Map<String, DeferredItem<GunItem>> GUNS = new LinkedHashMap<>();
    public static final List<DeferredItem<GunItem>> GUN_LIST = new ArrayList<>();

    private ModGuns() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath("classfrontmod", path);
    }

    private static void reg(String id, String damage, String spread, int interval,
            int mag, int reload, boolean auto, int pellets, double penetration,
            double maxDistance, double spreadDeg, float recoilPitch, float recoilYaw, int reserve) {
        DeferredItem<GunItem> holder = ModItems.ITEMS.registerItem(id,
                props -> GunItem.builder(id, rl(damage))
                        .spread(rl(spread))
                        .pattern(pellets > 1 ? rl("shotgun") : null)
                        .pelletCount(pellets).fireIntervalTicks(interval)
                        .penetrationLimit(penetration).maxDistance(maxDistance)
                        .magSize(mag).reloadTicks(reload).fullAuto(auto)
                        .reserveSize(reserve)
                        .maxSpreadDeg(spreadDeg)
                        .recoil(recoilPitch, recoilYaw)
                        .properties(props).build(),
                new Item.Properties());
        GUNS.put(id, holder);
        GUN_LIST.add(holder);
    }

    static {
        reg("gun_ak74", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_bar", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_batr", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_bazooka", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_becker", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_beretta_m1934", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_blyskawica", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_breda_safat", "mg", "mg", 3, 100, 140, true, 1, 1.2, 96.0, 2.8, 1.05f, 0.45f, 200);
        reg("gun_bren_mk2", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_brownbess", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_browning30", "mg", "mg", 3, 100, 140, true, 1, 1.2, 96.0, 2.8, 1.05f, 0.45f, 200);
        reg("gun_browning_a5", "shotgun", "shotgun", 26, 6, 90, false, 14, 0.5, 32.0, 4.0, 3.4f, 1.0f, 42);
        reg("gun_browning_hipower", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_carcano_m38", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_carcano_m91ts_carbine", "carbine", "carbine", 8, 15, 60, false, 1, 1.0, 80.0, 1.5, 1.6f, 0.45f, 60);
        reg("gun_colt", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_de_lisle_carbine", "carbine", "carbine", 8, 15, 60, false, 1, 1.0, 80.0, 1.5, 1.6f, 0.45f, 60);
        reg("gun_dp28", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_fb_vis", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_fg42", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_fiat_revelli", "mg", "mg", 3, 100, 140, true, 1, 1.2, 96.0, 2.8, 1.05f, 0.45f, 200);
        reg("gun_flammenwerfer_34", "none", "flamethrower", 5, 100, 80, true, 1, 0.3, 16.0, 3.0, 0.3f, 0.2f, 200);
        reg("gun_fn_model_1910", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_fusil_1917", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_gewehr_43", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_glisenti_model_1910", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_greasegun", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_howell", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_kar98k", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_kbk_wz_29", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_kis", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_kop_pal", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_lebel_1886", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_lee_enfield_mk1", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_lee_enfield_turner", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_lewisgun", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_luger", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_m1928a1_thompson", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_m1_carbine", "m1_carbine", "carbine", 7, 15, 55, false, 1, 1.0, 80.0, 1.4, 1.4f, 0.4f, 60);
        reg("gun_m1_garand", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_m1a1_thompson", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_m2_carbine", "m1_carbine", "carbine", 7, 15, 55, false, 1, 1.0, 80.0, 1.4, 1.4f, 0.4f, 60);
        reg("gun_m2_flamethrower", "none", "flamethrower", 5, 100, 80, true, 1, 0.3, 16.0, 3.0, 0.3f, 0.2f, 200);
        reg("gun_m30", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_m4a4", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_mac_mle_1931", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_mas_38", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_mauser_c96", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_mauser_m712", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_melon_cannon", "none", "default", 10, 1, 60, false, 1, 3.0, 64.0, 1.0, 2.0f, 0.5f, 4);
        reg("gun_mg34", "mg", "mg", 3, 100, 140, true, 1, 1.2, 96.0, 2.8, 1.05f, 0.45f, 200);
        reg("gun_mg42", "mg", "mg_rapid", 2, 100, 140, true, 1, 1.2, 96.0, 2.8, 0.95f, 0.5f, 200);
        reg("gun_model_1930", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_model_1935", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_model_38", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_modele_1892_revolver", "revolver", "revolver", 14, 6, 70, false, 1, 0.8, 48.0, 1.8, 2.8f, 0.8f, 36);
        reg("gun_mosin_nagant", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_mp40", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_mp41", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_mp_3008", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_nagant_m1895", "revolver", "revolver", 14, 6, 70, false, 1, 0.8, 48.0, 1.8, 2.8f, 0.8f, 36);
        reg("gun_panzerbuchse39", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_panzerfaust", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_panzerschreck", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_piat", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_pistolet_automatique_modele_1935a", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_pps43", "smg_ppsh", "smg_rapid", 2, 71, 70, true, 1, 0.7, 48.0, 2.4, 0.8f, 0.5f, 142);
        reg("gun_ppsh", "smg_ppsh", "smg_rapid", 2, 71, 70, true, 1, 0.7, 48.0, 2.4, 0.8f, 0.5f, 142);
        reg("gun_ptrs", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_springfield", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_sten_mk2", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_stg44", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_tokarev_avt40", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_tokarev_svt40", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_tokarev_tt33", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_trenchgun", "shotgun", "shotgun", 26, 6, 90, false, 14, 0.5, 32.0, 4.0, 3.4f, 1.0f, 42);
        reg("gun_type100", "smg", "smg", 3, 32, 55, true, 1, 0.7, 48.0, 2.2, 0.95f, 0.45f, 128);
        reg("gun_type11", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_type14", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_type18_shotgun", "shotgun", "shotgun", 26, 6, 90, false, 14, 0.5, 32.0, 4.0, 3.4f, 1.0f, 42);
        reg("gun_type26", "revolver", "revolver", 14, 6, 70, false, 1, 0.8, 48.0, 1.8, 2.8f, 0.8f, 36);
        reg("gun_type38", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_type4", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_type4_70mm", "anti_tank", "at", 40, 1, 120, false, 1, 3.0, 96.0, 1.0, 4.0f, 0.8f, 5);
        reg("gun_type92", "mg_type_92", "mg", 3, 30, 120, true, 1, 1.2, 96.0, 2.8, 1.1f, 0.5f, 120);
        reg("gun_type94", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_type96", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_type98", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_type99", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_vickers_k", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        reg("gun_walther_p38", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_webley_mk6", "revolver", "revolver", 14, 6, 70, false, 1, 0.8, 48.0, 1.8, 2.8f, 0.8f, 36);
        reg("gun_welrod", "welrod", "pistol", 20, 6, 60, false, 1, 1.0, 40.0, 1.2, 2.2f, 0.6f, 24);
        reg("gun_winchester_1895", "rifle", "rifle", 10, 10, 70, false, 1, 1.0, 96.0, 1.5, 2.0f, 0.5f, 60);
        reg("gun_wz_35", "pistol", "pistol", 6, 8, 45, false, 1, 0.5, 40.0, 2.0, 1.9f, 0.55f, 48);
        reg("gun_zb26", "lmg", "lmg", 3, 50, 110, true, 1, 1.0, 80.0, 2.6, 1.15f, 0.5f, 150);
        // ===== 本 mod 自有武器（Blockbench 自制）=====
        // 粉笔盒枪：机关枪，盒装弹匣 120 发 / 备弹 600，套用 mg 数值（伤害 9、爆头 15、间隔 3 tick）
        reg("gun_chalk_box", "mg", "mg", 3, 120, 140, true, 1, 1.2, 96.0, 2.8, 1.05f, 0.45f, 600);
    }
}