package io.terslenk.dialogui.probe;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Compares exported client pixels with the current software renderer, not its fallback icons. */
public final class RenderComparison {
    public static void main(String[] args) throws Exception {
        var output = Path.of(args[0]);
        String[] names = {"minecraft_stone", "minecraft_chest", "minecraft_shield", "minecraft_red_bed",
            "minecraft_oak_door", "minecraft_tinted_potion", "nova_model_preview"};
        String[] ids = {"minecraft:stone", "minecraft:chest", "minecraft:shield", "minecraft:red_bed",
            "minecraft:oak_door", "minecraft:potion", "nova:unknown_item_filter"};
        String[] labels = {"Stone", "Chest", "Shield", "Red bed", "Oak door", "Tinted potion*", "Nova model*"};
        var checks = new StringBuilder();
        var sheet = new BufferedImage(1400, 510, BufferedImage.TYPE_INT_ARGB);
        var g = sheet.createGraphics();
        g.setColor(new Color(0x15191F));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.setColor(Color.WHITE);
        g.drawString("Minecraft 26.3 native inventory rendering", 20, 28);
        g.drawString("Current software renderer (before fallback icons)", 20, 258);
        try (var vanilla = new ZipFile(args[1]); var nova = new ZipFile(args[2])) {
            var type = Class.forName("io.terslenk.dialoGui.ItemModelRenderer");
            var renderer = type.getConstructor(ZipFile.class, int.class, int.class, List.class)
                .newInstance(vanilla, 3, 2, List.of(nova));
            for (int i = 0; i < names.length; i++) {
                var nativeIcon = ImageIO.read(output.resolve(names[i] + ".png").toFile());
                int transparent = 0, ink = 0;
                for (int y = 0; y < nativeIcon.getHeight(); y++) for (int x = 0; x < nativeIcon.getWidth(); x++) {
                    if ((nativeIcon.getRGB(x, y) >>> 24) == 0) transparent++; else ink++;
                }
                if (transparent == 0 || ink == 0) throw new IllegalStateException("Invalid alpha/empty render: " + names[i]);
                int x = 20 + i * 196;
                checker(g, x, 42, 180, 174);
                g.drawImage(nativeIcon, x - 6, 32, 192, 192, null);
                g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
                g.setColor(Color.WHITE);
                g.drawString(labels[i], x, 234);
                checker(g, x, 272, 180, 174);
                var software = (BufferedImage) type.getMethod("render", String.class).invoke(renderer, ids[i]);
                if (software != null) {
                    ImageIO.write(software, "png", output.resolve("software_" + names[i] + ".png").toFile());
                    g.drawImage(software, x + 42, 310, 96, 96, null);
                } else {
                    g.setColor(new Color(0xF0A070));
                    g.drawString("Needs fallback", x + 28, 360);
                }
                checks.append(names[i]).append(": native ink=").append(ink).append(", transparent=")
                    .append(transparent).append("; software=").append(software == null ? type.getMethod("getLastFailure").invoke(renderer) : "rendered")
                    .append('\n');
            }
        }
        g.setColor(new Color(0xCCD3DD));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("*Potion: native uses a custom color; software cannot consume that component. Nova: paper carrier + nova:unknown_item_filter model.", 20, 474);
        g.drawString("Native icons retain their original transparent pixels. Checkerboards are only part of this comparison sheet.", 20, 496);
        g.dispose();
        ImageIO.write(sheet, "png", output.resolve("comparison.png").toFile());
        Files.writeString(output.resolve("validation.txt"), checks);
        System.out.println(checks);
    }

    private static void checker(Graphics2D g, int x, int y, int width, int height) {
        for (int yy = 0; yy < height; yy += 6) for (int xx = 0; xx < width; xx += 6) {
            g.setColor(new Color(((xx / 6 + yy / 6) % 2 == 0) ? 0x29323D : 0x323D49));
            g.fillRect(x + xx, y + yy, Math.min(6, width - xx), Math.min(6, height - yy));
        }
    }
}
