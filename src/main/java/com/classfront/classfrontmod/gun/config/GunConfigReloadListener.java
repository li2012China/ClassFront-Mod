package com.classfront.classfrontmod.gun.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/**
 * 通用 JSON 配置重载监听器：把某目录下所有 *.json 解码进全局 Map<ResourceLocation, T>。
 * 数据包重载（含 /reload）时自动重新加载 —— 即“数据驱动 + 热重载”。
 */
public final class GunConfigReloadListener<T> extends SimplePreparableReloadListener<Map<ResourceLocation, T>> {
    private static final Logger LOGGER = LoggerFactory.getLogger(GunConfigReloadListener.class);

    private final String folder;
    private final Codec<T> codec;
    private final Map<ResourceLocation, T> registry;

    public GunConfigReloadListener(String folder, Codec<T> codec, Map<ResourceLocation, T> registry) {
        this.folder = folder;
        this.codec = codec;
        this.registry = registry;
    }

    @Override
    protected Map<ResourceLocation, T> prepare(ResourceManager rm, ProfilerFiller profiler) {
        Map<ResourceLocation, T> out = new HashMap<>();
        for (Map.Entry<ResourceLocation, Resource> entry :
                rm.listResources(folder, loc -> loc.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation loc = entry.getKey();
            ResourceLocation id = idOf(loc);
            try (Reader reader = entry.getValue().openAsReader()) {
                JsonElement json = JsonParser.parseReader(reader);
                codec.parse(JsonOps.INSTANCE, json)
                        .resultOrPartial(err -> LOGGER.error("Failed to load gun config {}: {}", loc, err))
                        .ifPresent(v -> out.put(id, v));
            } catch (IOException | RuntimeException e) {
                LOGGER.error("Error loading gun config {}", loc, e);
            }
        }
        return out;
    }

    @Override
    protected void apply(Map<ResourceLocation, T> data, ResourceManager rm, ProfilerFiller profiler) {
        registry.clear();
        registry.putAll(data);
        LOGGER.info("[ClassFront] Loaded {} gun config entries from {}", data.size(), folder);
    }

    private ResourceLocation idOf(ResourceLocation loc) {
        String path = loc.getPath();
        String rel = path.substring(folder.length() + 1);
        rel = rel.substring(0, rel.length() - 5); // 去掉 .json
        return ResourceLocation.fromNamespaceAndPath(loc.getNamespace(), rel.replace('/', '_'));
    }
}
