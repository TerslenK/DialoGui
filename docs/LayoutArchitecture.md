# DialoGui Layered Layout Architecture

DialoGui builds a layered grid from a sequence of text components. `GridBuilder` controls the shared layout, while each `GridLayerBuilder` defines its own cells, spacing, alignment, and offsets. Horizontal movement components position the cursor; rendering hooks position the glyphs vertically.

This document describes the calculations in [GridBuilder.kt](../src/main/kotlin/io/terslenk/dialoGui/layout/GridBuilder.kt) and the rendering contract in [DialoGuiContext](../src/main/kotlin/io/terslenk/dialoGui/core/DialoGui.kt). Coordinates and dimensions are measured in GUI pixels, and row and column indices start at zero.

## 1. Working Within the Dialog Text Layout

The grid builder works within three constraints of the dialog text layout:

- **Sequential components:** Layers must share a stream of text components. The builder creates overlap by moving the cursor backward between layers.
- **Independent line centering:** Each line is centered separately, so unequal line widths would give rows different horizontal origins.
- **Fixed text line height:** The builder uses a 9-pixel text line height. The global `rowHeight` must be a positive multiple of 9; additional spacer lines produce larger row heights.

DialoGui treats this text layout as a coordinate plane. Its positioning depends on the context supplying accurate component widths and movement components for the requested distances.

## 2. Layer Overlap and Drawing Order

`renderOrder` selects how the builder emits components:

- **`ROW_MAJOR` (default):** Process one logical row at a time, visiting its layers in declaration order. This supports contexts that use normal text lines for vertical placement. Layer order applies within each row: a background in a later row can cover a foreground tile shifted across that row boundary.
- **`LAYER_MAJOR`:** Emit every row of one layer before starting the next layer. All glyphs share one text baseline and receive absolute vertical offsets. This preserves component order across row boundaries, so later background rows cannot cover an earlier foreground layer. The context must support vertical shifts across the full grid height. Empty lines after the content reserve the normal dialog body height.

The bundled demo uses `GridRenderOrder.LAYER_MAJOR`. Declaration order determines stacking; there is no separate Z-index property.

Two variables track horizontal position:

- `layerAdvance` is the cursor's X coordinate while constructing the current layer's row.
- `cursor` records where the preceding emitted layer row left the cursor.

Before drawing the next nonempty layer row on the same text line, the builder appends `layerMoveFunc(-cursor)` when the cursor is nonzero. This returns it to the shared origin, `X = 0`, without inserting a newline. The next layer row then applies its own `offsetX`.

For example, if one layer ends at `X = 100`, a movement of `-100` returns the cursor to the origin. The next layer can then draw over the same horizontal region. A layer with a missing or empty row is skipped.

## 3. Independent Horizontal Spacing and Alignment

Each layer defines its horizontal cell advance:

```text
cellWidth = defaultCharWidth + charSpacing
```

`cellWidth` is the distance between consecutive cell origins. A component's measured width can differ from that distance.

For each resolved component, the builder first applies any rendering transformation, then measures its cursor advance as `compWidth`. The width used for alignment is `renderWidth` when specified, or `compWidth` otherwise:

```text
alignmentWidth = renderWidth ?: compWidth

LEFT:   alignmentOffset = 0
CENTER: alignmentOffset = (cellWidth - alignmentWidth) / 2
RIGHT:  alignmentOffset = cellWidth - alignmentWidth
```

Division here uses floating-point arithmetic, so centering can require fractional horizontal movement. The target position for column `x` is:

```text
targetX = offsetX + x * cellWidth + alignmentOffset
movement = targetX - layerAdvance
```

The builder appends that movement, draws the component, and increases `layerAdvance` by `compWidth`. It then moves to the cell's logical end:

```text
targetCellEnd = offsetX + (x + 1) * cellWidth
remaining = targetCellEnd - layerAdvance
```

This final movement can be positive or negative. It keeps subsequent cells aligned even when a component is wider than its cell. Empty cells also advance to their logical end.

## 4. Independent Row Heights and Vertical Offsets

The global `rowHeight` determines the default logical row spacing and reserved text height. A layer can specify its own positive `rowHeight`, even when it is not a multiple of 9. The builder shifts the layer's components relative to the text baseline used by the selected rendering order.

For logical row `y`:

```text
layerCellHeight = layer.rowHeight ?: grid.rowHeight
baselineY = ROW_MAJOR ? grid.rowHeight * y : 0
yDisplacement = layerCellHeight * y - baselineY
```

For example, with a global row height of 18 and a layer row height of 16, `ROW_MAJOR` uses displacements of `0`, `-2`, `-4`, and so on. `LAYER_MAJOR` uses `0`, `16`, `32`, and so on from its shared baseline. Both place the layer's rows at the same vertical coordinates.

When `renderHeight` is specified, the builder also centers the rendered tile vertically within the layer's cell:

```text
centering = (layerCellHeight - renderHeight) / 2
finalOffsetY = offsetY + yDisplacement + centering
```

Without `renderHeight`, `centering` is zero. Positive offsets move content downward; negative offsets move it upward.

The builder selects a rendering hook as follows:

1. If `renderWidth` or `renderHeight` is specified, or `finalOffsetY` cannot be represented exactly as an `Int`, it calls `context.renderTile(...)`. This includes fractional offsets and values outside the `Int` range.
2. Otherwise, a nonzero integer offset goes through the resolved `shiftVertically(...)` hook.
3. With no size override and a zero offset, the component is used unchanged.

These hooks delegate rendering to the context. The default `shiftVertically` implementation returns the component unchanged, and the default `renderTile` implementation rejects custom dimensions and offsets that cannot be represented exactly as an `Int`. Supporting those features requires a custom context. The bundled `DemoFontContext` supports integer vertical shifts by selecting generated fonts with adjusted `ascent` values; it does not override `renderTile`. It registers shift fonts as components are built, so the demo constructs its dialog before writing the resource pack. Generated bitmap padding preserves the original grayscale and alpha samples to keep shifted and unshifted tiles the same color.

Row displacement is calculated with `Long` arithmetic before conversion to the renderer's floating-point coordinates, preventing large layer row heights from wrapping into negative displacements.

## 5. Keeping Centered Lines Aligned

If one centered line is 100 pixels wide and another is 80 pixels wide, their left edges differ by 10 pixels. To preserve a shared horizontal origin, the builder pads every output line to the same total advance.

During construction, it tracks:

- `messageWidth`: the greatest component start, cursor end, or declared tile right edge. A tile's `renderWidth` can exceed its measured cursor advance.
- `maxLogicalWidth`: the greatest X coordinate at the end of a layer's row, including empty cells.
- `minX`: the smallest layer origin or component cursor coordinate, starting at zero. Negative offsets and oversized centered or right-aligned components can extend left of the logical origin.
- `rowAdvances[index]`: the final cursor position on each emitted content line. `ROW_MAJOR` emits one content line per logical row; `LAYER_MAJOR` emits one for the entire grid.

The shared width includes the full horizontal span and is rounded up to a whole pixel:

```text
originOffset = -minX
contentWidth = ceil(max(messageWidth, maxLogicalWidth) - minX)
```

Every emitted content line receives the same leading movement, `originOffset`, so content at negative logical X coordinates fits inside the dialog body. This translation preserves the relative positions of all layers and rows. Each content line then receives trailing movement through the global movement function:

```text
padding = contentWidth - originOffset - rowAdvances[index]
```

For example, content spanning `X = -20` to `X = 10` needs a 30-pixel body content area. A leading movement of 20 pixels maps those logical coordinates to `0` and `30` without changing their separation.

This matters even when the last layer is narrower than earlier layers, or has no content on a particular row. The padding uses the row's actual final cursor position, while `contentWidth` accounts for all layers and rows.

In `ROW_MAJOR` mode, the builder appends `rowHeight / 9 - 1` spacer lines after each logical row. In `LAYER_MAJOR` mode, it appends `rowsCount * (rowHeight / 9) - 1` spacer lines after the single content line. Each spacer line receives movement equal to `contentWidth`, so both modes reserve the same text dimensions.

All output lines therefore have the same total advance and are centered around a shared horizontal origin. These width calculations track cursor positions, logical cell ends, and explicit tile widths. Glyph overhang that is not represented by the measured advance or `renderWidth` remains the context's responsibility.

## 6. Rendering Contract and Limits

Layer overrides for `measureWidth`, `move`, and `shiftVertically` take precedence over the corresponding grid overrides, which fall back to the context. Tile rendering always goes through `context.renderTile`, and final row translation and padding use the global movement function. All movement implementations must use compatible pixel units for rewinds and padding to remain accurate.

The builder validates the following constraints when processing nonempty layer rows:

- Cell advance must be between 1 and 1,016 pixels.
- Layer row height and any specified render dimensions must be positive.
- Layer offsets and measured component widths must be finite.

The completed content width must not exceed 1,016 pixels. `BuiltGrid.bodyWidth` adds 8 pixels of dialog padding, for a maximum of 1,024 pixels. A context may impose further restrictions on supported glyphs, movement increments, tile sizes, or vertical offsets.
