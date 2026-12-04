package io.terslenk.dialogui.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector4f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** Maintainer-only batch export; no client classes from this tool are shipped in the library. */
public final class NativeCatalogExporter {
    private record Entry(String id, String model, ItemStack stack) {}
    // Keep batches below the client's GUI item-atlas capacity at GUI scale 4.
    private static final int COLUMNS = 8, ROWS = 4, CELL = 20, MARGIN = 8;
    private static List<Entry> entries;
    private static final JsonObject icons = new JsonObject();
    private static final JsonArray missing = new JsonArray();
    private static int page, frames, scale;
    private static boolean capturing, done;

    public static void afterFrame() {
        if (done) return;
        try {
            var client = Minecraft.getInstance();
            if (!client.isGameLoadFinished() || client.gui.overlay() != null) return;
            if (entries == null) {
                var lookup = net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
                BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)
                    .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
                entries = BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR).map(item -> {
                    var stack = new ItemStack(item);
                    var model = stack.get(DataComponents.ITEM_MODEL);
                    return new Entry(BuiltInRegistries.ITEM.getKey(item).toString(), model == null ? "" : model.toString(), stack);
                }).sorted(Comparator.comparing(Entry::id)).toList();
                client.gui.setScreen(new CatalogScreen());
                System.out.println("[IconCatalog] Exporting " + entries.size() + " default vanilla item stacks");
                return;
            }
            if (capturing || ++frames < 5) return;
            capturing = true;
            capture(client);
        } catch (Throwable error) { fail(error); }
    }

    private static final class CatalogScreen extends Screen {
        CatalogScreen() { super(Component.literal("DialoGui vanilla atlas export")); }
        @Override public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float tick) {}
        @Override public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float tick) {
            Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState.clearColorOverride = new Vector4f(0f);
            int first = page * COLUMNS * ROWS;
            for (int i = 0; i < COLUMNS * ROWS && first + i < entries.size(); i++) {
                graphics.item(entries.get(first + i).stack(), MARGIN + (i % COLUMNS) * CELL + 2,
                    MARGIN + (i / COLUMNS) * CELL + 2);
            }
        }
    }

    private static void capture(Minecraft client) {
        var target = client.gameRenderer.mainRenderTarget();
        var texture = target.getColorTexture();
        scale = (int) client.getWindow().getGuiScale();
        int width = target.width, height = target.height, cellPixels = 16 * scale;
        if (width < (MARGIN * 2 + COLUMNS * CELL) * scale || height < (MARGIN * 2 + ROWS * CELL) * scale)
            throw new IllegalStateException("Catalog does not fit rendering surface");
        if (texture.getFormat().blockSize() != 4) throw new IllegalStateException("Expected RGBA8 target");
        var device = RenderSystem.getDevice();
        var buffer = device.createBuffer(() -> "DialoGui catalog readback", 9, (long) width * height * 4);
        int first = page * COLUMNS * ROWS;
        int count = Math.min(COLUMNS * ROWS, entries.size() - first);
        String atlasName = "atlas_" + page + ".png";
        device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
            try (buffer; var mapped = buffer.map(true, false);
                 var atlas = new NativeImage(COLUMNS * cellPixels, ((count + COLUMNS - 1) / COLUMNS) * cellPixels, true)) {
                var pixels = mapped.data();
                if ((pixels.getInt((height - 1) * width * 4) >>> 24) != 0)
                    throw new IllegalStateException("Catalog background is not transparent");
                for (int i = 0; i < count; i++) {
                    int col = i % COLUMNS, row = i / COLUMNS, ink = 0;
                    for (int y = 0; y < cellPixels; y++) for (int x = 0; x < cellPixels; x++) {
                        int sx = (MARGIN + col * CELL + 2) * scale + x;
                        int sy = height - 1 - ((MARGIN + row * CELL + 2) * scale + y);
                        int abgr = pixels.getInt((sx + sy * width) * 4);
                        if ((abgr >>> 24) != 0) ink++;
                        atlas.setPixelABGR(col * cellPixels + x, row * cellPixels + y, abgr);
                    }
                    var entry = entries.get(first + i);
                    if (ink == 0) { missing.add(entry.id()); continue; }
                    var icon = new JsonObject();
                    icon.addProperty("atlas", atlasName);
                    icon.addProperty("x", col * cellPixels);
                    icon.addProperty("y", row * cellPixels);
                    icon.addProperty("model", entry.model());
                    icons.add(entry.id(), icon);
                }
                var output = Path.of(System.getProperty("dialogui.probe.output"));
                Files.createDirectories(output);
                atlas.writeToFile(output.resolve(atlasName));
                System.out.println("[IconCatalog] " + Math.min(first + count, entries.size()) + "/" + entries.size());
                page++;
                frames = 0;
                capturing = false;
                if (first + count == entries.size()) {
                    var result = new JsonObject();
                    result.addProperty("minecraftVersion", "26.3");
                    result.addProperty("renderer", "Minecraft 26.3 native GUI, default stacks, no world");
                    result.addProperty("cellSize", cellPixels);
                    result.addProperty("registeredItems", entries.size());
                    result.add("icons", icons);
                    result.add("missing", missing);
                    Files.writeString(output.resolve("catalog.json"), result.toString());
                    Files.writeString(output.resolve("result.json"), "{\"exported\":" + icons.size() + ",\"missing\":" + missing.size() + "}");
                    done = true;
                    client.stop();
                }
            } catch (Throwable error) { fail(error); }
        }, 0);
    }

    private static void fail(Throwable error) {
        done = true;
        error.printStackTrace();
        try { Files.writeString(Path.of(System.getProperty("dialogui.probe.output"), "failure.txt"), error.toString()); }
        catch (Exception ignored) {}
        Minecraft.getInstance().stop();
    }
}
