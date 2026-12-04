package io.terslenk.dialogui.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;

/** Maintainer-only metadata export. No server, world, graphics context or network is started. */
public final class EditorItemOrder {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var vanilla = new net.minecraft.server.packs.VanillaPackResourcesBuilder().pushJarResources()
            .exposeNamespace("minecraft").build(new net.minecraft.server.packs.PackLocationInfo("vanilla",
                net.minecraft.network.chat.Component.literal("vanilla"),
                net.minecraft.server.packs.repository.PackSource.BUILT_IN, java.util.Optional.empty()));
        var resources = new net.minecraft.server.packs.resources.MultiPackResourceManager(
            net.minecraft.server.packs.PackType.SERVER_DATA, java.util.List.of(vanilla.fullResources()));
        var lookup = net.minecraft.core.HolderLookup.Provider.create(VanillaRegistries.createWorldLookup()
            .listRegistries().map(registry -> withTags(registry, resources)));
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)
            .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        CreativeModeTabs.tryRebuildTabContents(FeatureFlags.DEFAULT_FLAGS, false, lookup);
        var order = new LinkedHashSet<String>();
        for (var tab : CreativeModeTabs.allTabs()) {
            if (tab.getType() != CreativeModeTab.Type.CATEGORY) continue;
            for (var stack : tab.getDisplayItems()) {
                if (stack.getItem() != Items.AIR) order.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }
        BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR)
            .map(item -> BuiltInRegistries.ITEM.getKey(item).toString()).sorted().forEach(order::add);
        var ids = new JsonArray();
        order.forEach(ids::add);
        var result = new JsonObject();
        result.addProperty("minecraftVersion", "26.3");
        result.add("items", ids);
        Files.writeString(Path.of(args[0]), result.toString());
        System.out.println("Exported " + order.size() + " creative-ordered item IDs");
    }

    private static <T> net.minecraft.core.HolderLookup.RegistryLookup<T> withTags(
        net.minecraft.core.HolderLookup.RegistryLookup<T> registry,
        net.minecraft.server.packs.resources.ResourceManager resources) {
        @SuppressWarnings("unchecked") var key = (net.minecraft.resources.ResourceKey<net.minecraft.core.Registry<T>>) (Object) registry.key();
        var tags = net.minecraft.tags.TagLoader.loadTagsForRegistry(resources, key,
            net.minecraft.tags.TagLoader.ElementLookup.fromGetters(key, registry, registry));
        var named = new java.util.HashMap<net.minecraft.tags.TagKey<T>, net.minecraft.core.HolderSet.Named<T>>();
        try {
            var constructor = net.minecraft.core.HolderSet.Named.class.getDeclaredConstructor(
                net.minecraft.core.HolderOwner.class, net.minecraft.tags.TagKey.class);
            constructor.setAccessible(true);
            var bind = net.minecraft.core.HolderSet.Named.class.getDeclaredMethod("bind", java.util.List.class);
            bind.setAccessible(true);
            var bindTags = net.minecraft.core.Holder.Reference.class.getDeclaredMethod("bindTags", java.util.Collection.class);
            bindTags.setAccessible(true);
            for (var entry : tags.entrySet()) {
                @SuppressWarnings("unchecked") var set = (net.minecraft.core.HolderSet.Named<T>) constructor.newInstance(registry, entry.getKey());
                bind.invoke(set, entry.getValue());
                named.put(entry.getKey(), set);
            }
            for (var holder : registry.listElements().toList()) {
                bindTags.invoke(holder, tags.entrySet().stream().filter(e -> e.getValue().contains(holder)).map(java.util.Map.Entry::getKey).toList());
            }
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("Version-specific tag binding failed", e); }
        return new net.minecraft.core.HolderLookup.RegistryLookup.Delegate<T>() {
            public net.minecraft.core.HolderLookup.RegistryLookup<T> parent() { return registry; }
            public java.util.Optional<net.minecraft.core.HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag) { return java.util.Optional.ofNullable(named.get(tag)); }
            public java.util.stream.Stream<net.minecraft.core.HolderSet.Named<T>> listTags() { return named.values().stream(); }
        };
    }
}
