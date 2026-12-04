# JEI demo asset fix

## Cause

The demo previously expected `../resourcepack` or `./resourcepack` beside the **server's current working directory**, not the plugin JAR. Ordinary plugin installation therefore failed on the first `/jei` when that source directory was absent.

The inventory layout also rendered `I`, `P` and `R` in a bitmap font without any matching glyph providers. The JEI panel textures and bundled item atlases were separate; this primarily broke the inventory visuals.

## Changes

- The Gradle `processResources` task packages the demo source pack under `dialo_gui/demo-pack/` in the plugin JAR.
- `DemoPackResources.install()` extracts the packaged files into `plugins/DialoGui/demo-pack/` on first use. The code no longer depends on running from a source checkout.
- A `dialo_gui:inventory` font provides three private-use characters, `U+E200` for the item slot, `U+E201` for a *static placeholder* player preview, and `U+E202` for a crafting arrow.
- `JeiDemoDialog` refers to those actual glyphs, and `DemoFontContext` registers their metrics and generated offset variants.
- If a remote player tries to download the pack from the default `localhost` URL, the demo reports that the server needs an accessible `-Ddialogui.packUrl=` instead of waiting silently.
- `DemoPackResourcesTest` covers extraction and verification of the new glyph files. Existing `DemoFontContextTest` assertions were updated to accommodate additional bitmap providers.

## Test steps

1. On Java 25, build using `gradle clean test build`.
2. Copy the resulting plugin JAR into a Paper 26.3 server's `plugins/` folder. No extra `resourcepack/` directory is required.
3. Start the server and run `/jei`. The plugin should produce `plugins/DialoGui/demo-pack/` and `plugins/DialoGui/resourcepack.zip`.
4. On a local client, accept the resource-pack request. Verify the item slots, placeholder player box, crafting arrow, button frames and item icons.
5. For remote clients, publish the generated ZIP at a reachable URL and pass `-Ddialogui.packUrl=https://your-domain/path/resourcepack.zip` to the **server JVM**.
6. The included `resourcepack/pack.mcmeta` has a legacy `pack_format` value; verify its compatibility with the exact Minecraft client you use and update it if rejected. This patch does not claim to establish the correct current value.

## Limitations

- A font texture cannot display a live 3D player. The player window is a placeholder, not a model renderer.
- The generated pack still needs a Minecraft-version-compatible `pack.mcmeta`.
- A locally hosted pack URL (`localhost`) does not work for players connecting from another computer.
- The complete plugin build and live Minecraft test require Java 25/Paper 26.3 and have **not** been run in this environment.
