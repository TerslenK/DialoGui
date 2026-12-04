package io.terslenk.dialogui.probe;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import org.joml.Vector4f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Minecraft 26.3 prototype. Uses vanilla GUI item extraction, rendering and GPU readback. */
public final class NativeIconProbe {
    private record Sample(String name, ItemStack stack) {}
    private static final int CELL = 32;
    private static final int MARGIN = 16;
    private static final List<Sample> samples = new ArrayList<>();
    private static int frames;
    private static boolean installed;
    private static boolean capturing;
    private static boolean done;

    public static void afterFrame() {
        if (Boolean.getBoolean("dialogui.probe.catalog")) {
            NativeCatalogExporter.afterFrame();
            return;
        }
        if (done) return;
        try {
            var client = Minecraft.getInstance();
            if (!client.isGameLoadFinished() || client.gui.overlay() != null) return;
            if (!installed) {
                // 26.3 normally receives default components during login. Bootstrap the vanilla
                // defaults locally so this offline renderer does not need to join/create a world.
                var lookup = net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
                net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)
                    .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
                samples.add(new Sample("minecraft_stone", new ItemStack(Items.STONE)));
                samples.add(new Sample("minecraft_chest", new ItemStack(Items.CHEST)));
                samples.add(new Sample("minecraft_shield", new ItemStack(Items.SHIELD)));
                samples.add(new Sample("minecraft_red_bed", new ItemStack(Items.BED.red())));
                samples.add(new Sample("minecraft_oak_door", new ItemStack(Items.OAK_DOOR)));
                var potion = new ItemStack(Items.POTION);
                potion.set(DataComponents.POTION_CONTENTS,
                    new PotionContents(Optional.empty(), Optional.of(0x35C9B0), List.of(), Optional.empty()));
                samples.add(new Sample("minecraft_tinted_potion", potion));
                String novaModel = System.getProperty("dialogui.probe.novaModel");
                if (novaModel != null) {
                    // Model-only probe: preserves Nova's model, but does not pretend to register a Nova item.
                    var custom = new ItemStack(Items.PAPER);
                    custom.set(DataComponents.ITEM_MODEL, Identifier.parse(novaModel));
                    samples.add(new Sample("nova_model_preview", custom));
                }
                client.gui.setScreen(new ProbeScreen());
                installed = true;
                System.out.println("[IconProbe] Installed native item screen with " + samples.size() + " samples");
                return;
            }
            if (++frames < 12 || capturing) return;
            capturing = true;
            capture(client);
        } catch (Throwable error) {
            fail(error);
        }
    }

    private static final class ProbeScreen extends Screen {
        ProbeScreen() { super(Component.literal("DialoGui native icon probe")); }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState.clearColorOverride = new Vector4f(0f);
            for (int i = 0; i < samples.size(); i++) {
                graphics.item(samples.get(i).stack(), MARGIN + i * CELL + 8, MARGIN + 8);
            }
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {}
    }

    private static void capture(Minecraft client) {
        var target = client.gameRenderer.mainRenderTarget();
        var texture = target.getColorTexture();
        int width = target.width;
        int height = target.height;
        int scale = (int) client.getWindow().getGuiScale();
        if (texture.getFormat().blockSize() != 4) throw new IllegalStateException("Expected RGBA8 target");
        var device = RenderSystem.getDevice();
        // Same GPU readback path as Minecraft screenshots, retaining alpha instead of forcing it opaque.
        var buffer = device.createBuffer(() -> "DialoGui icon readback", 9, (long) width * height * 4);
        device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
            try (buffer; var mapped = buffer.map(true, false);
                 var sheet = new NativeImage(samples.size() * CELL * scale, CELL * scale, false)) {
                var pixels = mapped.data();
                var output = Path.of(System.getProperty("dialogui.probe.output"));
                Files.createDirectories(output);
                int count = 0;
                for (int i = 0; i < samples.size(); i++) {
                    try (var icon = new NativeImage(CELL * scale, CELL * scale, false)) {
                        int opaquePixels = 0;
                        int transparentPixels = 0;
                        for (int y = 0; y < CELL * scale; y++) for (int x = 0; x < CELL * scale; x++) {
                            int sourceX = (MARGIN + i * CELL) * scale + x;
                            int sourceY = height - 1 - (MARGIN * scale + y);
                            int abgr = pixels.getInt((sourceX + sourceY * width) * 4);
                            if ((abgr >>> 24) != 0) opaquePixels++;
                            else transparentPixels++;
                            icon.setPixelABGR(x, y, abgr);
                            sheet.setPixelABGR(i * CELL * scale + x, y, abgr);
                        }
                        if (opaquePixels == 0) throw new IllegalStateException("Empty native render: " + samples.get(i).name());
                        if (transparentPixels == 0) throw new IllegalStateException("Missing transparency: " + samples.get(i).name());
                        icon.writeToFile(output.resolve(samples.get(i).name() + ".png"));
                        count++;
                    }
                }
                sheet.writeToFile(output.resolve("native-sheet.png"));
                Files.writeString(output.resolve("result.json"), "{\"renderer\":\"Minecraft 26.3 GUI\",\"samples\":" + count +
                    ",\"guiScale\":" + scale + ",\"cellPixels\":" + CELL * scale + "}");
                System.out.println("[IconProbe] Exported " + count + " native icons to " + output);
                done = true;
                client.stop();
            } catch (Throwable error) {
                fail(error);
            }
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
