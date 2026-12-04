    // ---- Kotlin code generation ---------------------------------------------------------
    const kColor = hex => hex.toLowerCase() === DARK_GRAY ? 'NamedTextColor.DARK_GRAY' : 'TextColor.color(0x' + hex.slice(1).toUpperCase() + ')';
    const kTextLine = (text, color) => 'Component.text(' + kotlinString(text) + (color && color.toLowerCase() !== '#ffffff' ? ', ' + kColor(color) : '') + ')';
    function kTitle(t) {
        let s = 'Component.text(' + kotlinString(t.text || '') + (t.useColor ? ', ' + kColor(t.color) : '') + ')';
        if (t.bold) s += '.decorate(TextDecoration.BOLD)';
        if (t.italic) s += '.decorate(TextDecoration.ITALIC)';
        if (t.underlined) s += '.decorate(TextDecoration.UNDERLINED)';
        return s;
    }
    function addKey(ctx, key, note) {
        if (!ctx.keys.has(key)) ctx.keys.set(key, new Set());
        ctx.keys.get(key).add(note);
    }
    function kHoverEvent(hover, itemId) {
        if (!hover || hover.mode === 'none') return null;
        if (hover.mode === 'vanilla') return itemId ? `HoverEvent.showItem(Key.key(${kotlinString(itemId)}), 1)` : null;
        const lines = tooltipLines(hover, itemId);
        if (!lines) return null;
        let expr = kTextLine(lines[0].text, lines[0].color);
        for (const line of lines.slice(1)) expr += '.appendNewline().append(' + kTextLine(line.text, line.color) + ')';
        return `HoverEvent.showText(${expr})`;
    }
    function kClickEvent(action, fallback, ctx, note) {
        if (action?.type === 'goto') action = gotoAsCallback(action, ctx);
        if (!action) return null;
        if (action.type === 'callback') {
            const key = action.key.trim() || fallback;
            addKey(ctx, key, note); ctx.clicks = true;
            return `editorClick(${kotlinString(key)})`;
        }
        if (action.type === 'command' && action.command.trim()) return `ClickEvent.runCommand(${kotlinString(action.command.trim())})`;
        if (action.type === 'url' && action.url.trim()) {
            if (!/^https?:\/\//i.test(action.url.trim())) ctx.warnings.push(`URL "${action.url.trim()}" should start with http:// or https://`);
            return `ClickEvent.openUrl(${kotlinString(action.url.trim())})`;
        }
        return null;
    }
    function kDialogAction(action, fallback, ctx, note) {
        if (action?.type === 'goto') action = gotoAsCallback(action, ctx);
        if (action.type === 'callback') {
            const key = action.key.trim() || fallback;
            addKey(ctx, key, note); ctx.dialogActions = true;
            return `editorAction(${kotlinString(key)}, ${kotlinString(ctx.dialogId || '')})`;
        }
        if (action.type === 'command' && action.command.trim()) return `DialogAction.staticAction(ClickEvent.runCommand(${kotlinString(action.command.trim())}))`;
        if (action.type === 'url' && action.url.trim()) return `DialogAction.staticAction(ClickEvent.openUrl(${kotlinString(action.url.trim())}))`;
        return 'null';
    }
    function kActionButton(b, ctx, note) {
        const tooltip = b.tooltip.trim() ? 'Component.text(' + kotlinString(b.tooltip) + ')' : 'null';
        return `ActionButton.create(Component.text(${kotlinString(b.label)}), ${tooltip}, ${b.width}, ${kDialogAction(b.action, slug(b.label), ctx, note)})`;
    }
    function kDialogType(d, ctx) {
        if (d.type === 'notice') {
            if (d.notice.custom) return `DialogType.notice(\n        ${kActionButton(d.notice.button, ctx, 'notice button')}\n    )`;
            if (d.inputs.some(inp => (inp.routes || []).length)) return `DialogType.notice(\n        ${kActionButton({ label: 'OK', tooltip: '', width: 150, action: { type: 'callback', key: '__dialo_gui_submit__' } }, ctx, 'default notice submit')}\n    )`;
            return 'DialogType.notice()';
        }
        if (d.type === 'confirmation') {
            return `DialogType.confirmation(\n        ${kActionButton(d.confirmation.yes, ctx, 'confirmation: yes')},\n        ${kActionButton(d.confirmation.no, ctx, 'confirmation: no')}\n    )`;
        }
        if (d.type === 'multiAction') {
            const m = d.multiAction;
            if (!m.actions.length) ctx.warnings.push('MultiAction needs at least one button.');
            const list = m.actions.map(a => '            ' + kActionButton(a, ctx, 'button "' + a.label + '"')).join(',\n');
            const exit = m.exitEnabled ? kActionButton(m.exit, ctx, 'exit button') : 'null';
            return `DialogType.multiAction(\n        listOf(\n${list}\n        ),\n        ${exit},\n        ${m.columns}\n    )`;
        }
        const s = d.serverLinks;
        return `DialogType.serverLinks(${s.exitEnabled ? kActionButton(s.exit, ctx, 'exit button') : 'null'}, ${s.columns}, ${s.buttonWidth})`;
    }
    const kFloat = n => (Number.isInteger(n) ? n + '.0' : String(n)) + 'f';
    function kInput(inp, ctx) {
        const label = kTitle({ text: inp.label });
        if (!/^[A-Za-z0-9_]+$/.test(inp.key)) ctx.warnings.push(`Input key "${inp.key}" may only use letters, digits and _.`);
        const key = kotlinString(inp.key);
        if (inp.type === 'text') return `DialogInput.text(${key}, ${inp.width}, ${label}, ${inp.labelVisible}, ${kotlinString(inp.initial)}, ${inp.maxLength}, null)`;
        if (inp.type === 'boolean') return `DialogInput.bool(${key}, ${label}, ${inp.initial}, "true", "false")`;
        if (inp.type === 'single') {
            if (!inp.options.length) ctx.warnings.push(`Choice input "${inp.key}" needs at least one option.`);
            const opts = inp.options.map(o => `SingleOptionDialogInput.OptionEntry.create(${kotlinString(o.id)}, ${o.label ? 'Component.text(' + kotlinString(o.label) + ')' : 'null'}, ${o.initial})`).join(', ');
            return `DialogInput.singleOption(${key}, ${inp.width}, listOf(${opts}), ${label}, ${inp.labelVisible})`;
        }
        return `DialogInput.numberRange(${key}, ${label}, ${kFloat(inp.start)}, ${kFloat(inp.end)}).initial(${kFloat(inp.initial)}).step(${kFloat(inp.step)}).width(${inp.width}).build()`;
    }
    function indentBlock(text, spaces) {
        const pad = ' '.repeat(spaces);
        return text.split('\n').map(line => line ? pad + line : line).join('\n');
    }

    // Replaces cells inside each button region by a unique character so tiles/ingredients can carry their own hover/click.
    function planButtons(drawn) {
        const pool = freeChars();
        const out = drawn.map(l => ({ ...l, origGrid: l.grid, grid: l.grid.map(row => row.slice()), interactive: false }));
        const remaps = [];
        layers.forEach((src, si) => {
            if (!src.visible) return;
            (src.buttons || []).forEach(btn => {
                if (btn.hover.mode === 'none' && btn.action.type === 'none' && !stateTint(btn)) return;
                const mapped = new Map();
                out.forEach(r => {
                    if (r.sourceLayerIndex !== si) return;
                    const rRows = layerRows(r), rCols = layerCols(r);
                    for (let y = btn.y; y < Math.min(rRows, btn.y + btn.h); y++) for (let x = btn.x; x < Math.min(rCols, btn.x + btn.w); x++) {
                        const c = r.origGrid[y][x];
                        if (c === ' ' || r.grid[y][x] !== c || isItemChar(c)) continue;
                        let next = mapped.get(c);
                        if (!next) {
                            next = pool.next().value;
                            if (!next) continue;
                            mapped.set(c, next); remaps.push({ char: next, base: c, btn });
                        }
                        r.grid[y][x] = next; r.interactive = true;
                    }
                });
            });
            out.forEach(r => { if (r.sourceLayerIndex === si && r.origGrid.some(row => row.some(isItemChar))) r.interactive = true; });
        });
        return { layers: out, remaps };
    }
    const leadRows = layer => Math.max(0, Math.floor((layer.offsetY || 0) / globalRowHeight));
    const fmtNum = n => Number.isInteger(n) ? String(n) : String(Math.round(n * 1000) / 1000);

    function buildGridDsl(ctx) {
        const styleDefs = []; let styleN = 0;
        const mkStyle = (hoverExpr, clickExpr, tint) => {
            if (!hoverExpr && !clickExpr && !tint) return null;
            const name = 'style' + styleN++;
            styleDefs.push(`    val ${name}: (Component) -> Component = { c -> c${tint ? '.color(TextColor.color(0x' + tint.slice(1) + '))' : ''}${hoverExpr ? '.hoverEvent(' + hoverExpr + ')' : ''}${clickExpr ? '.clickEvent(' + clickExpr + ')' : ''} }`);
            return name;
        };
        const itemStyles = new Map();
        const itemStyle = def => {
            if (!itemStyles.has(def.char)) itemStyles.set(def.char, mkStyle(kHoverEvent(stateHover(def, def.hover), def.itemId), def.state === 'disabled' ? null : kClickEvent(def.action, slug(itemShort(def.itemId)) + '_click', ctx, 'item ' + def.itemId), stateTint(def)));
            return itemStyles.get(def.char);
        };

        const iconVar = exportOptions.iconVar.trim() || 'icons';
        const plan = planButtons(drawLayers());
        let body = '';
        let hasM = false, hasS = false, hasIsoM = false, hasIsoS = false;
        const usedCustomBrushes = new Set(), usedItemDefs = new Set();

        for (const layer of plan.layers) {
            const flat = layer.origGrid.flat();
            if (flat.every(c => c === ' ')) continue;
            if (flat.includes('M')) hasM = true;
            if (flat.includes('S')) hasS = true;
            if (flat.includes('m')) hasIsoM = true;
            if (flat.includes('s')) hasIsoS = true;
            flat.forEach(c => {
                if (customBrushes.some(b => b.char === c)) usedCustomBrushes.add(c);
                if (isItemChar(c)) usedItemDefs.add(c);
            });

            const cols = layerCols(layer), rows = layerRows(layer);
            let minX = cols, minY = rows;
            for (let y = 0; y < rows; y++) for (let x = 0; x < cols; x++) {
                if (layer.grid[y][x] !== ' ') { if (x < minX) minX = x; if (y < minY) minY = y; }
            }
            // Hover/click binds to the text line a glyph is on, so interactive layers keep their real row index
            // (blank lead rows replace the vertical offset, like ICON_LEAD_ROWS in JeiDemoDialog).
            let lead = 0;
            if (layer.interactive) {
                minY = 0; lead = leadRows(layer);
                if (layer.cellH !== globalRowHeight) ctx.warnings.push(`Layer "${layer.name}": cell height ${layer.cellH} differs from row height ${globalRowHeight}; hover lines may not match the drawn tiles.`);
            }
            const expOffsetX = layer.offsetX + minX * layer.cellW;
            const expOffsetY = layer.offsetY + (minY < rows ? minY * layer.cellH : 0) - lead * globalRowHeight;

            if (layer.name) body += '    // Layer: ' + layer.name.replace(/[\r\n]/g, ' ') + '\n';
            body += '    layer {\n';
            if (expOffsetX !== 0) body += '        offsetX = ' + expOffsetX + '\n';
            if (expOffsetY !== 0) body += '        offsetY = ' + expOffsetY + '\n';
            if (layer.cellW !== 18) body += '        defaultCharWidth = ' + layer.cellW + '\n';
            if (layer.cellH !== globalRowHeight) body += '        rowHeight = ' + layer.cellH + '\n';
            body += '        renderWidth = ' + layer.renderW + '\n';
            body += '        renderHeight = ' + layer.renderH + '\n';
            if (flat.some(c => itemDefs.some(d => d.char === c && d.iconMode === 'provider'))) body += `        measureWidth = { c -> ${iconVar}.advance(c) }\n`;

            const rowStrs = Array(lead).fill('');
            for (let y = minY; y < rows; y++) rowStrs.push(layer.grid[y].slice(minX).join('').trimEnd());
            while (rowStrs.length > 0 && rowStrs[rowStrs.length - 1] === '') rowStrs.pop();
            if (rowStrs.length === 0) body += '        structure()\n';
            else {
                body += '        structure(\n';
                rowStrs.forEach((row, i) => { body += '            ' + kotlinString(row) + (i < rowStrs.length - 1 ? ',' : '') + '\n'; });
                body += '        )\n';
            }
            body += '    }\n\n';
        }

        // Only expose the IconProvider setting when an exported item cell actually uses it.
        ctx.iconProviderUsed = [...usedItemDefs].some(char => itemDefs.find(def => def.char === char)?.iconMode === 'provider');

        let tail = '';
        if (hasM) tail += '    autoTile(\'M\', mainFieldTileset)\n';
        if (hasS) tail += '    autoTile(\'S\', subFieldTileset)\n';
        if (hasIsoM) tail += '    ingredient(\'m\', mainFieldTileset.getTile(false, false, false, false, false, false, false, false))\n';
        if (hasIsoS) tail += '    ingredient(\'s\', subFieldTileset.getTile(false, false, false, false, false, false, false, false))\n';

        const unmapped = [];
        const brushExpr = b => {
            if (namedBrush(b)) { ctx.assets = true; return `assets.texture(${kotlinString(brushAssetId(b))})`; }
            return b.glyph && validFont(b.font) ? `Component.text(${kotlinString(b.glyph)}).font(Key.key(${kotlinString(b.font)}))` : null;
        };
        usedCustomBrushes.forEach(char => {
            const b = customBrushes.find(cb => cb.char === char);
            if (b.width != null) tail += '    // Texture size: ' + JSON.stringify({ char: b.char, width: b.width, height: b.height }) + '\n';
            const expr = brushExpr(b);
            if (expr) tail += `    ingredient(${kotlinChar(b.char)}, ${expr})\n`;
            else { unmapped.push(b.char); tail += `    // Brush ${b.char}: set its font key and glyph in the editor.\n`; }
        });

        // Item cells: sprite (or custom glyph) component with hover + click attached.
        usedItemDefs.forEach(char => {
            const def = itemDefs.find(d => d.char === char);
            let icon;
            if (def.iconMode === 'provider') {
                icon = `${iconVar}.icon(${kotlinString(def.itemId)}) ?: Component.text("?")`;
                tail += `    // Item icon for ${def.itemId}: ${iconVar} is your IconProvider (bitmap font glyph); "?" is shown if it has none.\n`;
            } else if (def.iconMode === 'texture') {
                const tb = customBrushes.find(b => b.char === def.brush);
                icon = tb ? brushExpr(tb) : null;
                if (!icon) { unmapped.push(char); tail += `    // Icon cell ${char}: ${tb ? 'set the font key and glyph of texture brush ' + tb.char : 'pick a texture brush'} in the editor.\n`; return; }
            } else if (def.iconMode === 'glyph') {
                icon = def.glyph && validFont(def.font) ? `Component.text(${kotlinString(def.glyph)}).font(Key.key(${kotlinString(def.font)}))` : null;
                if (!icon) { unmapped.push(char); tail += `    // Item cell ${char} (${def.itemId}): set its font key and glyph in the editor.\n`; return; }
            } else {
                const [ns, path] = def.itemId.includes(':') ? def.itemId.split(':') : ['minecraft', def.itemId];
                icon = `MiniMessage.miniMessage().deserialize(${kotlinString(`<sprite:"minecraft:items":"${ns}:item/${path}">`)})`;
            }
            const style = itemStyle(def);
            tail += `    // ${def.iconMode === 'texture' ? 'Icon cell (texture brush ' + def.brush + ')' : 'Item cell: ' + def.itemId}\n    ingredient(${kotlinChar(char)}, ${style ? style + '(' + icon + ')' : '(' + icon + ')'})\n`;
        });

        // Button regions: remapped tiles/ingredients carrying the button style.
        const btnStyles = new Map();
        const btnStyle = btn => {
            if (!btnStyles.has(btn)) btnStyles.set(btn, mkStyle(kHoverEvent(stateHover(btn, btn.hover), ''), btn.state === 'disabled' ? null : kClickEvent(btn.action, slug(btn.name), ctx, 'button "' + btn.name + '"'), stateTint(btn)));
            return btnStyles.get(btn);
        };
        const emitted = new Set();
        plan.remaps.forEach(({ char, base, btn }) => {
            const style = btnStyle(btn);
            if (!style) return;
            if (!emitted.has(btn)) { emitted.add(btn); tail += `    // Button: ${btn.name.replace(/[\r\n]/g, ' ')}\n`; }
            if (base === 'M' || base === 'S') {
                ctx.tileset = true;
                tail += `    autoTile(${kotlinChar(char)}, StyledTileset(${base === 'M' ? 'mainFieldTileset' : 'subFieldTileset'}, ${style}))\n`;
            } else if (base === 'm' || base === 's') {
                tail += `    ingredient(${kotlinChar(char)}, ${style}(${base === 'm' ? 'mainFieldTileset' : 'subFieldTileset'}.getTile(false, false, false, false, false, false, false, false)))\n`;
            } else {
                const expr = brushExpr(customBrushes.find(b => b.char === base) || {});
                if (expr) tail += `    ingredient(${kotlinChar(char)}, ${style}(${expr}))\n`;
            }
        });

        // Hitboxes cover the extra text line(s) of a row (a glyph only carries hover/click on its first line).
        if (globalRowHeight > 9) {
            const boxes = [];
            layers.forEach(src => {
                if (!src.visible) return;
                const lead = leadRows(src);
                src.grid.forEach((row, y) => {
                    for (let x = 0; x < row.length;) {
                        const def = itemDefs.find(d => d.char === row[x]);
                        if (!def) { x++; continue; }
                        let x1 = x;
                        while (x1 + 1 < row.length && row[x1 + 1] === row[x]) x1++;
                        const style = itemStyle(def);
                        if (style) boxes.push({ row: y + lead, x: src.offsetX + x * src.cellW, width: (x1 - x + 1) * src.cellW, style });
                        x = x1 + 1;
                    }
                });
                (src.buttons || []).forEach(btn => {
                    const style = btnStyle(btn);
                    if (!style) return;
                    for (let y = btn.y; y < Math.min(gridHeight, btn.y + btn.h); y++) {
                        boxes.push({ row: y + lead, x: src.offsetX + btn.x * src.cellW, width: Math.min(btn.w, gridWidth - btn.x) * src.cellW, style });
                    }
                });
            });
            if (boxes.length) {
                tail += '\n    // Hitboxes: hover/click binds to text lines, so these cover the extra line(s) of each interactive row.\n';
                boxes.forEach(b => { tail += `    hitbox(${b.row}, ${fmtNum(b.x)}, ${fmtNum(b.width)}, ${b.style})\n`; });
            }
        }

        let out = (ctx.assets ? '// Named textures: load layout.dialog with UiAssets.fromBundle, wrap the GUI context with assets.context(baseContext), then build before assets.writeResources(zip).\n' : '') + 'grid {\n    rowHeight = ' + globalRowHeight + '\n\n';
        if (styleDefs.length) out += '    // Hover / click styles\n' + styleDefs.join('\n') + '\n\n';
        out += body + tail;
        out += exportLabelLayers(ctx);
        out += '}\n';
        out += exportItemBodies();
        return { text: out, unmapped };
    }

    function buildFullDialog(ctx, gridText) {
        const d = dialogConfig, gui = exportOptions.guiVar.trim() || 'guiBuilder';
        const L = [];
        if (d.type === 'serverLinks' && d.serverLinks.links.length) {
            L.push('// Links listed by the ServerLinks dialog come from the server. Register them once, e.g. in onEnable():');
            d.serverLinks.links.forEach(l => L.push(`// server.serverLinks.addLink(Component.text(${kotlinString(l.label)}), java.net.URI.create(${kotlinString(l.url)}))`));
            L.push('');
        }
        L.push(`val dialog = ${gui}.buildDialog(${kTitle(d.title)}) {`);
        if (d.externalTitle.enabled && d.externalTitle.text.trim()) L.push('    externalTitle = ' + kTitle(d.externalTitle));
        L.push('    type = ' + kDialogType(d, ctx));
        L.push('    canCloseWithEscape = ' + d.canCloseWithEscape);
        L.push('    pause = ' + d.pause);
        L.push('    afterAction = DialogAfterAction.' + d.afterAction);
        if (d.type === 'serverLinks' && d.inputs.some(inp => (inp.routes || []).length) && !d.serverLinks.exitEnabled) ctx.warnings.push('Conditional input routes on a ServerLinks dialog need its Exit button enabled so the inputs can be submitted.');
        if (d.inputs.length) {
            const keys = d.inputs.map(i => i.key);
            if (new Set(keys).size !== keys.length) ctx.warnings.push('Dialog input keys must be unique.');
            L.push('', '    // Inputs');
            d.inputs.forEach(inp => L.push(`    input(${kInput(inp, ctx)})`));
        }
        L.push('', '    body {', indentBlock(gridText.trimEnd(), 8), '    }', '}');
        return L.join('\n') + '\n';
    }

    function buildHeader(ctx) {
        const L = [
            '// ===== File header: imports + helpers (paste once at the top level of your file; package io.terslenk.dialoGui) =====',
            'import io.papermc.paper.dialog.DialogResponseView',
            'import io.papermc.paper.registry.data.dialog.ActionButton',
            'import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction',
            'import io.papermc.paper.registry.data.dialog.action.DialogAction',
            'import io.papermc.paper.registry.data.dialog.action.DialogActionCallback',
            'import io.papermc.paper.registry.data.dialog.input.DialogInput',
            'import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput',
            'import io.papermc.paper.registry.data.dialog.type.DialogType',
            'import io.terslenk.dialoGui.dialog.DialoGuiDialogs',
            'import io.terslenk.dialoGui.layout.GridAlignment',
            'import io.terslenk.dialoGui.layout.GridRenderOrder',
            'import io.terslenk.dialoGui.layout.Tileset',
            'import io.terslenk.dialoGui.assets.UiAssets',
            'import org.bukkit.Material',
            'import org.bukkit.inventory.ItemStack',
            'import net.kyori.adventure.key.Key',
            'import net.kyori.adventure.text.Component',
            'import net.kyori.adventure.text.event.ClickCallback',
            'import net.kyori.adventure.text.event.ClickEvent',
            'import net.kyori.adventure.text.event.HoverEvent',
            'import net.kyori.adventure.text.format.NamedTextColor',
            'import net.kyori.adventure.text.format.TextColor',
            'import net.kyori.adventure.text.format.TextDecoration',
            'import net.kyori.adventure.text.minimessage.MiniMessage',
            'import org.bukkit.entity.Player',
            'import java.time.Duration',
            '',
            '// ===== Helper functions =====',
            ''
        ];
        const needsDialogRouting = !!ctx.navigationUsed || (ctx.inputRoutes || []).length > 0;
        if (needsDialogRouting) {
            L.push('/** Opens an editor-defined or externally registered dialog by its namespaced ID. */',
                'fun openDialogById(player: Player, id: String): Boolean = DialoGuiDialogs.open(player, id)', '');
        }
        if (ctx.keys.size || (ctx.inputRoutes || []).length) {
            L.push('private val actionOptions = ClickCallback.Options.builder()', '    .uses(ClickCallback.UNLIMITED_USES)', '    .lifetime(Duration.ofMinutes(30))', '    .build()', '');
            L.push('/** Callback target for all interactive items, labels and dialog action buttons in the editor. */');
            L.push('private fun handleAction(key: String, player: Player, view: DialogResponseView?, sourceDialogId: String? = null) {');
            if ((ctx.inputSnapshots || []).length) {
                L.push('    // Submitted input values are available only from a dialog action callback:');
                const seen = new Set();
                (ctx.inputSnapshots || []).forEach(i => {
                    const identity = i.dialogId + '|' + i.key;
                    if (seen.has(identity)) return;
                    seen.add(identity);
                    const getter = i.type === 'boolean' ? 'getBoolean' : i.type === 'range' ? 'getFloat' : 'getText';
                    L.push(`    // ${i.dialogId}: view?.${getter}(${kotlinString(i.key)})`);
                });
            }
            const grouped = new Map();
            (ctx.inputRoutes || []).forEach(route => {
                if (!grouped.has(route.dialogId)) grouped.set(route.dialogId, []);
                grouped.get(route.dialogId).push(route);
            });
            if (grouped.size) {
                L.push('', '    // Conditional routes run first, after an action button submits the dialog inputs.', '    if (view != null && sourceDialogId != null) {', '        when (sourceDialogId) {');
                for (const [dialogId, routes] of grouped) {
                    L.push(`            ${kotlinString(dialogId)} -> {`);
                    for (const route of routes) {
                        const k = kotlinString(route.inputKey), v = kotlinString(route.value);
                        let condition;
                        if (route.inputType === 'range') {
                            const ops = { equals: '==', notEquals: '!=', greaterThan: '>', greaterOrEqual: '>=', lessThan: '<', lessOrEqual: '<=' };
                            const n = Number(route.value);
                            if (!Number.isFinite(n)) continue;
                            const operand = Number.isInteger(n) ? `${n}.0f` : `${n}f`;
                            condition = `(view.getFloat(${k}) ?: Float.NaN) ${ops[route.operator] || '=='} ${operand}`;
                        } else if (route.inputType === 'boolean') {
                            const want = route.value === 'true' ? 'true' : 'false';
                            condition = `view.getBoolean(${k}) ${(route.operator === 'notEquals') ? '!=' : '=='} ${want}`;
                        } else {
                            const valueExpr = `view.getText(${k}).orEmpty()`;
                            const ops = { equals: '==', notEquals: '!=', contains: 'contains', startsWith: 'startsWith', endsWith: 'endsWith' };
                            if (route.operator === 'contains' || route.operator === 'startsWith' || route.operator === 'endsWith') condition = `${valueExpr}.${ops[route.operator]}(${v})`;
                            else condition = `${valueExpr} ${ops[route.operator] || '=='} ${v}`;
                        }
                        L.push(`                if (${condition}) { openDialogById(player, ${kotlinString(route.targetId)}); return }`);
                    }
                    L.push('            }');
                }
                L.push('            else -> Unit', '        }', '    }');
            }
            if (needsDialogRouting) {
                L.push('', '    // Grid/label click callbacks encode their destination directly in the callback key.',
                    '    if (key.startsWith("__dialo_gui_open__:")) { openDialogById(player, key.removePrefix("__dialo_gui_open__:")); return }');
            }
            if (ctx.keys.size) {
                L.push('', '    when (key) {');
                ctx.keys.forEach((notes, key) => L.push(`        ${kotlinString(key)} -> { /* ${[...notes].join(', ').replace(/\*\//g, '* /')} */ }`));
                L.push('        else -> {}', '    }');
            }
            L.push('}', '');
            if (ctx.clicks) L.push('private fun editorClick(key: String): ClickEvent = ClickEvent.callback({ audience ->', '    (audience as? Player)?.let { handleAction(key, it, null) }', '}, actionOptions)', '');
            if (ctx.dialogActions) L.push('private fun editorAction(key: String, sourceDialogId: String): DialogAction = DialogAction.customClick(DialogActionCallback { view, audience ->', '    (audience as? Player)?.let { handleAction(key, it, view, sourceDialogId) }', '}, actionOptions)', '');
        }
        if (ctx.tileset) {
            L.push('/** Wraps a tileset so every tile it returns carries hover/click styling (a textured button). */',
                'private class StyledTileset(private val base: Tileset, private val style: (Component) -> Component) : Tileset {',
                '    override fun getTile(n: Boolean, w: Boolean, e: Boolean, s: Boolean, nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean): Component =',
                '        style(base.getTile(n, w, e, s, nw, ne, sw, se))', '}', '');
        }
        L.push('// ===== Dialog =====', '');
        return L.join('\n');
    }

    function dialogTargetId(kind, target) {
        if (kind === 'external') return String(target || '').trim();
        return screens.find(screen => screen.id === target)?.externalId || '';
    }
    function exportInputRoutes(ctx) {
        ctx.dialogId = screens[activeScreen]?.externalId || 'dialo_gui:screen_1';
        ctx.inputRoutes = [];
        ctx.inputSnapshots = [];
        for (const inp of dialogConfig.inputs || []) {
            ctx.inputSnapshots.push({ dialogId: ctx.dialogId, key: inp.key, type: inp.type });
            for (const route of inp.routes || []) {
                const targetId = dialogTargetId(route.targetKind, route.target);
                if (!DIALOG_ID_RE.test(targetId)) {
                    ctx.warnings.push(`Input "${inp.key}" has a conditional route without a valid target dialog ID.`);
                    continue;
                }
                ctx.inputRoutes.push({ dialogId: ctx.dialogId, inputKey: inp.key, inputType: inp.type,
                    operator: route.operator || 'equals', value: String(route.value ?? ''), targetId });
            }
        }
    }
    function mergeExportContexts(contexts) {
        const merged = { keys: new Map(), clicks: false, dialogActions: false, navigationUsed: false, tileset: false, iconProviderUsed: false, warnings: [], inputRoutes: [], inputSnapshots: [] };
        for (const ctx of contexts) {
            for (const [key, notes] of ctx.keys) {
                if (!merged.keys.has(key)) merged.keys.set(key, new Set());
                notes.forEach(note => merged.keys.get(key).add(note));
            }
            merged.clicks = merged.clicks || ctx.clicks;
            merged.dialogActions = merged.dialogActions || ctx.dialogActions;
            merged.navigationUsed = merged.navigationUsed || !!ctx.navigationUsed;
            merged.tileset = merged.tileset || ctx.tileset;
            merged.iconProviderUsed = merged.iconProviderUsed || !!ctx.iconProviderUsed;
            merged.warnings.push(...ctx.warnings);
            merged.inputRoutes.push(...(ctx.inputRoutes || []));
            merged.inputSnapshots.push(...(ctx.inputSnapshots || []));
        }
        return merged;
    }
    function splitKotlinHeader(headerText, referencedSource = '') {
        const helperMarker = '// ===== Helper functions =====';
        const dialogMarker = '\n// ===== Dialog =====';
        const helperStart = headerText.indexOf(helperMarker);
        if (helperStart < 0) return { imports: headerText.trim(), helpers: '' };
        const importBlock = headerText.slice(0, helperStart);
        const afterHelpers = headerText.indexOf(dialogMarker, helperStart);
        const helpers = headerText.slice(helperStart + helperMarker.length, afterHelpers >= 0 ? afterHelpers : headerText.length).trim();
        const source = helpers + '\n' + referencedSource;
        const importLines = importBlock.split('\n').filter(line => {
            if (!line.startsWith('import ')) return false;
            const path = line.slice(7).trim();
            const simpleName = path.split('.').pop().replaceAll('`', '');
            const symbol = new RegExp('(^|[^A-Za-z0-9_])' + simpleName + '([^A-Za-z0-9_]|$)');
            return symbol.test(source);
        });
        return { imports: importLines.join('\n').trim(), helpers };
    }

    function composeKotlinExport(dialogText, ctx) {
        const sections = splitKotlinHeader(buildHeader(ctx), dialogText);
        const combined = [sections.imports, sections.helpers, dialogText.trim()].filter(Boolean).join('\n\n') + '\n';
        return {
            dialogText: dialogText.trim() + '\n',
            imports: sections.imports ? sections.imports + '\n' : '',
            helpers: sections.helpers ? sections.helpers + '\n' : '',
            combined
        };
    }

    function toPascalCase(raw, fallback = 'CustomDialog') {
        const parts = String(raw || '').replace(/[^A-Za-z0-9]+/g, ' ').trim().split(/\s+/).filter(Boolean);
        if (!parts.length) return fallback;
        let name = parts.map(p => p[0].toUpperCase() + p.slice(1)).join('');
        if (/^[0-9]/.test(name)) name = 'Dialog' + name;
        return name;
    }
    function toEnumName(raw, fallback = 'SCREEN') {
        let name = String(raw || '').replace(/[^A-Za-z0-9]+/g, '_').replace(/^_+|_+$/g, '').toUpperCase();
        if (!name) name = fallback;
        if (/^[0-9]/.test(name)) name = 'SCREEN_' + name;
        return name;
    }
    function resolvedExportPackage() {
        const raw = String(exportOptions.packageName || '').trim();
        return /^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$/.test(raw) ? raw : 'com.example.plugin.ui';
    }
    function resolvedExportClassName() {
        const raw = String(exportOptions.className || '').trim();
        if (/^[A-Za-z_][A-Za-z0-9_]*$/.test(raw)) return raw;
        const screenName = screens[activeScreen]?.name || dialogConfig?.title?.text || 'Custom';
        const base = toPascalCase(screenName, 'Custom');
        return base.endsWith('Dialog') ? base : base + 'Dialog';
    }
    function resolvedResourcePath() {
        const raw = String(exportOptions.resourcePath || '').trim();
        if (!raw) return '/dialogs/layout.dialog';
        return raw.startsWith('/') ? raw : '/' + raw;
    }
    function collectProjectCallbacks() {
        const keys = new Map();
        const record = (key, note) => {
            const clean = String(key || '').trim();
            if (!clean || clean.startsWith('__dialo_gui_open__:')) return;
            if (!keys.has(clean)) keys.set(clean, new Set());
            if (note) keys.get(clean).add(note);
        };
        const collectAction = (action, fallback, note) => {
            if (action?.type === 'callback') record(action.key?.trim() || fallback, note);
        };
        screens.forEach((screen, idx) => {
            const data = idx === activeScreen ? screenData() : screen.data;
            if (!data) return;
            const tag = screen.name || `Screen ${idx + 1}`;
            (data.layers || []).forEach(layer => {
                (layer.buttons || []).forEach((btn, bi) => collectAction(btn.action, slug(btn.name || ('button_' + bi)), `${tag}: button "${btn.name}"`));
            });
            (data.itemDefs || []).forEach(def => collectAction(def.action, slug(itemShort(def.itemId || '')) + '_click', `${tag}: item ${def.itemId}`));
            (data.labels || []).forEach(lbl => {
                if (lbl.interactive?.enabled) collectAction(lbl.interactive.action, slug(lbl.text || 'label'), `${tag}: label "${lbl.text}"`);
            });
            const d = data.dialog;
            if (d) {
                if (d.type === 'notice' && d.notice?.custom) collectAction(d.notice.button?.action, slug(d.notice.button?.label || 'ok'), `${tag}: notice button`);
                if (d.type === 'confirmation') {
                    collectAction(d.confirmation?.yes?.action, slug(d.confirmation?.yes?.label || 'yes'), `${tag}: confirmation yes`);
                    collectAction(d.confirmation?.no?.action, slug(d.confirmation?.no?.label || 'no'), `${tag}: confirmation no`);
                }
                if (d.type === 'multiAction') {
                    (d.multiAction?.actions || []).forEach(a => collectAction(a.action, slug(a.label || 'action'), `${tag}: action "${a.label}"`));
                    if (d.multiAction?.exitEnabled) collectAction(d.multiAction.exit?.action, slug(d.multiAction.exit?.label || 'exit'), `${tag}: exit button`);
                }
                if (d.type === 'serverLinks' && d.serverLinks?.exitEnabled) {
                    collectAction(d.serverLinks.exit?.action, slug(d.serverLinks.exit?.label || 'exit'), `${tag}: exit button`);
                }
            }
        });
        if (typeof studioProject !== 'undefined' && Array.isArray(studioProject?.callbacks)) {
            studioProject.callbacks.forEach(cb => record(cb, 'Component Studio route'));
        }
        return keys;
    }

    function generateBindingKotlin() {
        const pkg = resolvedExportPackage();
        const cls = resolvedExportClassName();
        const resPath = resolvedResourcePath();
        const callbacks = collectProjectCallbacks();
        const usedEnums = new Set();
        const screenEntries = screens.map((s, idx) => {
            let enumName = toEnumName(s.name, `SCREEN_${idx + 1}`);
            let candidate = enumName, n = 2;
            while (usedEnums.has(candidate)) candidate = `${enumName}_${n++}`;
            usedEnums.add(candidate);
            return { enumName: candidate, id: s.id, externalId: s.externalId };
        });
        const defaultScreen = screenEntries[activeScreen] || screenEntries[0];
        const usedMethods = new Set(['onAction', 'onAnyAction']);
        const handlerLines = [];
        for (const [key, notes] of callbacks) {
            let method = 'on' + toPascalCase(key, 'Action');
            let candidate = method, n = 2;
            while (usedMethods.has(candidate)) candidate = `${method}${n++}`;
            usedMethods.add(candidate);
            const comment = [...notes].join(', ').replace(/\*\//g, '* /');
            handlerLines.push(`        /** ${comment} (key: \`${key}\`) */`);
            handlerLines.push(`        fun ${candidate}(handler: (BundleActionEvent) -> Unit) { bundle.onAction(${kotlinString(key)}, handler) }`);
        }
        const sampleHandler = callbacks.size
            ? `    //     on${toPascalCase([...callbacks.keys()][0], 'Action')} { event -> /* handle click */ }\n`
            : '';
        const hasLinkedStudio = typeof studioProject !== 'undefined' && (
            (studioProject.components || []).length > 0 ||
            Object.values(studioProject.layouts || {}).some(list => (list || []).length > 0)
        );
        const warnings = [];
        if (hasLinkedStudio && typeof studioExportErrors === 'function') {
            warnings.push(...studioExportErrors());
        }
        const code = `package ${pkg}

import io.papermc.paper.dialog.Dialog
import io.terslenk.dialoGui.assets.DialoGuiPack
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.editor.BundleActionEvent
import io.terslenk.dialoGui.editor.DialoGuiBundle
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.nio.file.Path

/**
 * Typed DialoGui binding for \`${resPath}\`.
 *
 * 1. Download the unified \`.dialog\` bundle and save it to \`src/main/resources${resPath}\`.
 * 2. Load once during plugin startup before writing your resource pack:
 *    \`\`\`kotlin
 *    val pack = DialoGuiPack.create()
 *    val ui = ${cls}.fromResource(pack, plugin) {
${sampleHandler} *    }.prepareResources()
 *    pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"))
 *    \`\`\`
 * 3. Open for a player after they accept the resource pack: \`ui.open(player)\`.
 */
class ${cls} private constructor(val bundle: DialoGuiBundle) {

    enum class Screen(val screenId: String, val externalId: String) {
${screenEntries.map(s => `        ${s.enumName}(${kotlinString(s.id)}, ${kotlinString(s.externalId)})`).join(',\n')}
    }

    class Handlers(private val bundle: DialoGuiBundle) {
${handlerLines.join('\n')}${handlerLines.length ? '\n' : ''}        fun onAction(key: String, handler: (BundleActionEvent) -> Unit) { bundle.onAction(key, handler) }
        fun onAnyAction(handler: (BundleActionEvent) -> Unit) { bundle.onAnyAction(handler) }
    }

    /** Warm all fonts, named textures, and variants before calling \`pack.writeZip(...)\`. */
    fun prepareResources(): ${cls} {
        bundle.prepareResources()
        return this
    }

    /** Register all screens in \`DialoGuiDialogs\` under their stable external IDs. */
    fun registerAll(): ${cls} {
        bundle.registerAll()
        return this
    }

    fun buildDialog(screen: Screen = Screen.${defaultScreen.enumName}): Dialog =
        bundle.buildDialog(screen.screenId)

    fun open(player: Player, screen: Screen = Screen.${defaultScreen.enumName}): Boolean =
        bundle.open(player, screen.screenId)

    fun refresh(player: Player) = bundle.refresh(player)

    fun close(player: Player) = bundle.close(player)

    companion object {
        const val DEFAULT_RESOURCE_PATH = ${kotlinString(resPath)}

        fun fromResource(
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            resourcePath: String = DEFAULT_RESOURCE_PATH,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null,
            configure: Handlers.() -> Unit = {}
        ): ${cls} = wrap(
            DialoGuiBundle.fromResource(${cls}::class.java, resourcePath, pack, plugin, icons, catalog, runtime),
            configure
        )

        fun fromFile(
            bundlePath: Path,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null,
            configure: Handlers.() -> Unit = {}
        ): ${cls} = wrap(
            DialoGuiBundle.load(bundlePath, pack, plugin, icons, catalog, runtime),
            configure
        )

        private fun wrap(bundle: DialoGuiBundle, configure: Handlers.() -> Unit): ${cls} {
            Handlers(bundle).apply(configure)
            return ${cls}(bundle)
        }
    }
}
`;
        return {
            dialogText: code,
            imports: '',
            helpers: '',
            combined: code,
            text: code,
            unmapped: [],
            warnings: [...new Set(warnings)],
            ctx: { keys: callbacks, iconProviderUsed: false, warnings }
        };
    }

    function buildStandaloneRegionsGrid(ctx) {
        const drawn = drawLayers();
        let body = '';
        let hasM = false, hasS = false, hasIsoM = false, hasIsoS = false;
        const usedCustomBrushes = new Set(), usedItemDefs = new Set();
        const unmapped = [];

        for (const layer of drawn) {
            const flat = layer.grid.flat();
            if (flat.every(c => c === ' ')) continue;
            if (flat.includes('M')) hasM = true;
            if (flat.includes('S')) hasS = true;
            if (flat.includes('m')) hasIsoM = true;
            if (flat.includes('s')) hasIsoS = true;
            flat.forEach(c => {
                if (customBrushes.some(b => b.char === c)) usedCustomBrushes.add(c);
                if (isItemChar(c)) usedItemDefs.add(c);
            });
            const cols = layerCols(layer), rows = layerRows(layer);
            let minX = cols, minY = rows;
            for (let y = 0; y < rows; y++) for (let x = 0; x < cols; x++) {
                if (layer.grid[y][x] !== ' ') { if (x < minX) minX = x; if (y < minY) minY = y; }
            }
            const expOffsetX = layer.offsetX + minX * layer.cellW;
            const expOffsetY = layer.offsetY + minY * layer.cellH;
            const usesProvider = flat.some(c => itemDefs.some(d => d.char === c && d.iconMode === 'provider'));
            if (layer.name) body += '    // Layer: ' + layer.name.replace(/[\r\n]/g, ' ') + '\n';
            body += '    layer {\n';
            if (expOffsetX !== 0) body += '        offsetX = ' + fmtNum(expOffsetX) + '\n';
            if (expOffsetY !== 0) body += '        offsetY = ' + fmtNum(expOffsetY) + '\n';
            if (layer.cellW !== 18) body += '        defaultCharWidth = ' + layer.cellW + '\n';
            if (layer.cellH !== globalRowHeight) body += '        rowHeight = ' + layer.cellH + '\n';
            if (!usesProvider) {
                body += '        renderWidth = ' + layer.renderW + '\n';
                body += '        renderHeight = ' + layer.renderH + '\n';
            } else {
                body += '        measureWidth = { c -> icons.advance(c) }\n';
                body += '        shiftVertically = { c, px -> runCatching { icons.translate(c, px) }.getOrElse { pack.context.shiftVertically(c, px) } }\n';
            }
            const rowStrs = [];
            for (let y = minY; y < rows; y++) rowStrs.push(layer.grid[y].slice(minX).join('').trimEnd());
            while (rowStrs.length > 0 && rowStrs[rowStrs.length - 1] === '') rowStrs.pop();
            if (rowStrs.length === 0) body += '        structure()\n';
            else {
                body += '        structure(\n';
                rowStrs.forEach((row, i) => { body += '            ' + kotlinString(row) + (i < rowStrs.length - 1 ? ',' : '') + '\n'; });
                body += '        )\n';
            }
            body += '    }\n\n';
        }
        ctx.iconProviderUsed = [...usedItemDefs].some(char => itemDefs.find(def => def.char === char)?.iconMode === 'provider');

        let tail = '';
        if (hasM) tail += "    autoTile('M', pack.mainFieldTileset)\n";
        if (hasS) tail += "    autoTile('S', pack.subFieldTileset)\n";
        if (hasIsoM) tail += "    ingredient('m', pack.mainFieldTileset.getTile(false, false, false, false, false, false, false, false))\n";
        if (hasIsoS) tail += "    ingredient('s', pack.subFieldTileset.getTile(false, false, false, false, false, false, false, false))\n";

        const brushExpr = b => {
            if (namedBrush(b)) { ctx.assets = true; return `pack.assets.texture(${kotlinString(brushAssetId(b))})`; }
            return b.glyph && validFont(b.font) ? `Component.text(${kotlinString(b.glyph)}).font(Key.key(${kotlinString(b.font)}))` : null;
        };
        usedCustomBrushes.forEach(char => {
            const b = customBrushes.find(cb => cb.char === char);
            const expr = brushExpr(b);
            if (expr) tail += `    ingredient(${kotlinChar(b.char)}, ${expr})\n`;
            else { unmapped.push(b.char); tail += `    // Brush ${b.char}: map its font key and glyph in the editor.\n`; }
        });
        usedItemDefs.forEach(char => {
            const def = itemDefs.find(d => d.char === char);
            let icon;
            if (def.iconMode === 'provider') icon = `icons.icon(${kotlinString(def.itemId)}) ?: Component.text("?")`;
            else if (def.iconMode === 'texture') {
                const tb = customBrushes.find(b => b.char === def.brush);
                icon = tb ? brushExpr(tb) : null;
            } else if (def.iconMode === 'glyph') {
                icon = def.glyph && validFont(def.font) ? `Component.text(${kotlinString(def.glyph)}).font(Key.key(${kotlinString(def.font)}))` : null;
            } else {
                const [ns, path] = def.itemId.includes(':') ? def.itemId.split(':') : ['minecraft', def.itemId];
                icon = `MiniMessage.miniMessage().deserialize(${kotlinString(`<sprite:"minecraft:items":"${ns}:item/${path}">`)})`;
            }
            if (!icon) { unmapped.push(char); return; }
            const tint = stateTint(def);
            const styled = tint ? `(${icon}).color(TextColor.color(0x${tint.slice(1)}))` : icon;
            tail += `    ingredient(${kotlinChar(char)}, ${styled})\n`;
        });

        // Hit regions (modern REGIONS mode — no char remapping or hitbox row hacks).
        let regions = '';
        let regionIdx = 0;
        layers.forEach((src, li) => {
            if (!src.visible) return;
            src.grid.forEach((row, y) => {
                for (let x = 0; x < row.length;) {
                    const def = itemDefs.find(d => d.char === row[x]);
                    if (!def) { x++; continue; }
                    let x1 = x;
                    while (x1 + 1 < row.length && row[x1 + 1] === row[x]) x1++;
                    const disabled = def.state === 'disabled';
                    const hover = kHoverEvent(stateHover(def, def.hover), def.itemId);
                    const click = disabled ? null : kClickEvent(def.action, slug(itemShort(def.itemId)) + '_click', ctx, 'item ' + def.itemId);
                    if (hover || click || disabled) {
                        regions += `    hitRegion(${kotlinString('item-' + regionIdx++)}, ${fmtNum(src.offsetX + x * src.cellW)}, ${fmtNum(src.offsetY + y * src.cellH)}, ${fmtNum((x1 - x + 1) * src.cellW)}, ${fmtNum(src.cellH)}, priority = ${10 + li}, enabled = ${!disabled}${click ? `, click = ${click}` : ''}${hover ? `, hover = ${hover}` : ''})\n`;
                    }
                    x = x1 + 1;
                }
            });
            (src.buttons || []).forEach((btn, bi) => {
                const disabled = btn.state === 'disabled';
                const hover = kHoverEvent(stateHover(btn, btn.hover), '');
                const click = disabled ? null : kClickEvent(btn.action, slug(btn.name), ctx, 'button "' + btn.name + '"');
                if (!hover && !click && !disabled) return;
                const bw = Math.min(btn.w, gridWidth - btn.x) * src.cellW;
                const bh = Math.min(btn.h, gridHeight - btn.y) * src.cellH;
                regions += `    hitRegion(${kotlinString('btn-' + slug(btn.name) + '-' + regionIdx++)}, ${fmtNum(src.offsetX + btn.x * src.cellW)}, ${fmtNum(src.offsetY + btn.y * src.cellH)}, ${fmtNum(bw)}, ${fmtNum(bh)}, priority = ${50 + li}, enabled = ${!disabled}${click ? `, click = ${click}` : ''}${hover ? `, hover = ${hover}` : ''})\n`;
            });
        });
        labels.forEach((label, index) => {
            const { width, height } = labelBounds(label);
            const rowCount = Math.max(1, Math.ceil((label.y + height) / globalRowHeight));
            const rows = ['L', ...Array(rowCount - 1).fill('')];
            tail += `\n    layer {\n        offsetX = ${label.x}\n        alignment = GridAlignment.LEFT\n        defaultCharWidth = ${width}\n        structure(${rows.map(kotlinString).join(', ')})\n        measureWidth = { ${labelAdvance(label)}f }\n        shiftVertically = { c, _ -> c }\n        ingredient('L', Component.text(${kotlinString(String.fromCharCode(0xe000 + index))})\n            .font(Key.key("dialo_gui:editor_labels"))\n            .color(TextColor.color(${(hasRichColors(label) ? '#ffffff' : label.color).replace('#', '0x')}))\n            .shadowColor(ShadowColor.none()))\n    }\n`;
            if (label.interactive?.enabled) {
                const hover = kHoverEvent(label.interactive.hover, '');
                const click = kClickEvent(label.interactive.action, slug(label.text), ctx, 'label "' + label.text.replace(/[\r\n*]/g, ' ') + '"');
                if (hover || click) {
                    regions += `    hitRegion(${kotlinString('label-' + regionIdx++)}, ${label.x}, ${label.y}, ${width}, ${height}, priority = 100${click ? `, click = ${click}` : ''}${hover ? `, hover = ${hover}` : ''})\n`;
                }
            }
        });
        if (regions) tail += '\n    // Interactive hit regions\n' + regions;

        let out = 'grid {\n    renderOrder = GridRenderOrder.LAYER_MAJOR\n    interactionMode = GridInteractionMode.REGIONS\n    rowHeight = ' + globalRowHeight + '\n\n' + body + tail + '}\n';
        out += exportItemBodies();
        return { text: out, unmapped };
    }

    function generateStandaloneClassKotlin() {
        const pkg = resolvedExportPackage();
        const cls = resolvedExportClassName();
        const ctx = { keys: new Map(), clicks: false, dialogActions: false, navigationUsed: false, tileset: false, iconProviderUsed: false, warnings: [], inputRoutes: [], inputSnapshots: [] };
        exportInputRoutes(ctx);
        const grid = buildStandaloneRegionsGrid(ctx);
        const d = dialogConfig;
        const dialogLines = [];
        dialogLines.push(`fun buildDialog(): Dialog = pack.gui.buildDialog(${kTitle(d.title)}) {`);
        if (d.externalTitle.enabled && d.externalTitle.text.trim()) dialogLines.push('    externalTitle = ' + kTitle(d.externalTitle));
        dialogLines.push('    type = ' + kDialogType(d, ctx));
        dialogLines.push('    canCloseWithEscape = ' + d.canCloseWithEscape);
        dialogLines.push('    pause = ' + d.pause);
        dialogLines.push('    afterAction = DialogAfterAction.' + d.afterAction);
        if (d.inputs.length) {
            dialogLines.push('', '    // Inputs');
            d.inputs.forEach(inp => dialogLines.push(`    input(${kInput(inp, ctx)})`));
        }
        dialogLines.push('', '    body {', indentBlock(grid.text.trimEnd(), 8), '    }', '}');

        const memberLines = [];
        memberLines.push(`fun register(): Dialog = buildDialog().also { DialoGuiDialogs.register(DIALOG_ID, it) }`, '');
        memberLines.push('fun open(player: Player) { player.showDialog(buildDialog()) }', '');
        memberLines.push(dialogLines.join('\n'));

        const needsRouting = !!ctx.navigationUsed || (ctx.inputRoutes || []).length > 0;
        if (ctx.keys.size || (ctx.inputRoutes || []).length) {
            memberLines.push('', 'private val actionOptions = ClickCallback.Options.builder()',
                '    .uses(ClickCallback.UNLIMITED_USES)',
                '    .lifetime(Duration.ofMinutes(30))',
                '    .build()', '');
            memberLines.push('private fun handleAction(key: String, player: Player, view: DialogResponseView?, sourceDialogId: String? = null) {');
            if ((ctx.inputRoutes || []).length) {
                memberLines.push('    if (view != null && sourceDialogId != null) {');
                for (const route of ctx.inputRoutes) {
                    const k = kotlinString(route.inputKey), v = kotlinString(route.value);
                    let condition;
                    if (route.inputType === 'range') {
                        const ops = { equals: '==', notEquals: '!=', greaterThan: '>', greaterOrEqual: '>=', lessThan: '<', lessOrEqual: '<=' };
                        const n = Number(route.value);
                        if (!Number.isFinite(n)) continue;
                        condition = `(view.getFloat(${k}) ?: Float.NaN) ${ops[route.operator] || '=='} ${Number.isInteger(n) ? n + '.0f' : n + 'f'}`;
                    } else if (route.inputType === 'boolean') {
                        condition = `view.getBoolean(${k}) ${route.operator === 'notEquals' ? '!=' : '=='} ${route.value === 'true' ? 'true' : 'false'}`;
                    } else {
                        const expr = `view.getText(${k}).orEmpty()`;
                        if (['contains', 'startsWith', 'endsWith'].includes(route.operator)) condition = `${expr}.${route.operator}(${v})`;
                        else condition = `${expr} ${route.operator === 'notEquals' ? '!=' : '=='} ${v}`;
                    }
                    memberLines.push(`        if (${condition}) { DialoGuiDialogs.open(player, ${kotlinString(route.targetId)}); return }`);
                }
                memberLines.push('    }');
            }
            if (needsRouting) {
                memberLines.push('    if (key.startsWith("__dialo_gui_open__:")) { DialoGuiDialogs.open(player, key.removePrefix("__dialo_gui_open__:")); return }');
            }
            memberLines.push('    onAction(key, player, view)');
            memberLines.push('}');
            if (ctx.clicks) memberLines.push('', 'private fun editorClick(key: String): ClickEvent<*> = ClickEvent.callback({ audience ->', '    (audience as? Player)?.let { handleAction(key, it, null) }', '}, actionOptions)');
            if (ctx.dialogActions) memberLines.push('', 'private fun editorAction(key: String, sourceDialogId: String): DialogAction = DialogAction.customClick(DialogActionCallback { view, audience ->', '    (audience as? Player)?.let { handleAction(key, it, view, sourceDialogId) }', '}, actionOptions)');
        }
        memberLines.push('', 'companion object {', `    const val DIALOG_ID = ${kotlinString(ctx.dialogId)}`, '}');

        const classBody = `class ${cls}(\n    private val pack: DialoGuiPack,\n    private val icons: IconProvider = IconProvider { null },\n    private val onAction: (key: String, player: Player, response: DialogResponseView?) -> Unit = { _, _, _ -> }\n) {\n${indentBlock(memberLines.join('\n'), 4)}\n}\n`;
        const candidateImports = [
            'import io.papermc.paper.dialog.Dialog',
            'import io.papermc.paper.dialog.DialogResponseView',
            'import io.papermc.paper.registry.data.dialog.ActionButton',
            'import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction',
            'import io.papermc.paper.registry.data.dialog.action.DialogAction',
            'import io.papermc.paper.registry.data.dialog.action.DialogActionCallback',
            'import io.papermc.paper.registry.data.dialog.input.DialogInput',
            'import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput',
            'import io.papermc.paper.registry.data.dialog.type.DialogType',
            'import io.terslenk.dialoGui.assets.DialoGuiPack',
            'import io.terslenk.dialoGui.assets.IconProvider',
            'import io.terslenk.dialoGui.dialog.DialoGuiDialogs',
            'import io.terslenk.dialoGui.layout.GridAlignment',
            'import io.terslenk.dialoGui.layout.GridInteractionMode',
            'import io.terslenk.dialoGui.layout.GridRenderOrder',
            'import net.kyori.adventure.key.Key',
            'import net.kyori.adventure.text.Component',
            'import net.kyori.adventure.text.event.ClickCallback',
            'import net.kyori.adventure.text.event.ClickEvent',
            'import net.kyori.adventure.text.event.HoverEvent',
            'import net.kyori.adventure.text.format.NamedTextColor',
            'import net.kyori.adventure.text.format.ShadowColor',
            'import net.kyori.adventure.text.format.TextColor',
            'import net.kyori.adventure.text.format.TextDecoration',
            'import net.kyori.adventure.text.minimessage.MiniMessage',
            'import org.bukkit.Material',
            'import org.bukkit.entity.Player',
            'import org.bukkit.inventory.ItemStack',
            'import java.time.Duration'
        ].filter(line => {
            const simpleName = line.slice(7).trim().split('.').pop().replaceAll('`', '');
            return new RegExp('(^|[^A-Za-z0-9_])' + simpleName + '([^A-Za-z0-9_]|$)').test(classBody);
        });
        const fullSource = `package ${pkg}\n\n${candidateImports.join('\n')}\n\n${classBody}`;
        return {
            dialogText: fullSource,
            imports: candidateImports.join('\n') + '\n',
            helpers: '',
            combined: fullSource,
            text: fullSource,
            unmapped: grid.unmapped,
            warnings: [...new Set(ctx.warnings)],
            ctx
        };
    }

    function downloadKotlinFile() {
        const result = generateDsl();
        const content = (exportOptions.mode === 'binding' || exportOptions.mode === 'class')
            ? result.text
            : (exportOptions.header ? result.combined : result.text);
        const fileName = resolvedExportClassName() + '.kt';
        downloadFile(content, 'text/plain;charset=utf-8', fileName);
        setStatus(`Downloaded ${fileName}.`);
    }

    function generateDsl() {
        if (exportOptions.mode === 'binding') return generateBindingKotlin();
        if (exportOptions.mode === 'class') return generateStandaloneClassKotlin();
        const ctx = { keys: new Map(), clicks: false, dialogActions: false, navigationUsed: false, tileset: false, iconProviderUsed: false, warnings: [], inputRoutes: [], inputSnapshots: [] };
        exportInputRoutes(ctx);
        if (jeiState && exportOptions.mode === 'full') {
            const dialogText = jeiKotlin(ctx) + `
// Register this dialog under its stable external ID.
DialoGuiDialogs.register(${kotlinString(ctx.dialogId)}, dialog)
`;
            const sections = composeKotlinExport(dialogText, ctx);
            return { ...sections, text: exportOptions.header ? sections.combined : sections.dialogText, unmapped: [], warnings: [], ctx };
        }
        const grid = buildGridDsl(ctx);
        let dialogText = exportOptions.mode === 'grid' ? grid.text : buildFullDialog(ctx, grid.text);
        if (exportOptions.mode === 'full') dialogText += `\n// Register this dialog under its stable external ID.\nDialoGuiDialogs.register(${kotlinString(ctx.dialogId)}, dialog)\n`;
        const sections = composeKotlinExport(dialogText, ctx);
        const text = exportOptions.header ? sections.combined : sections.dialogText;
        return { ...sections, text, unmapped: grid.unmapped, warnings: [...new Set(ctx.warnings)], ctx };
    }

    function updateExportDependencyVisibility(result, allScreens = false) {
        const mode = allScreens ? 'full' : exportOptions.mode;
        const isFileMode = mode === 'binding' || mode === 'class';
        const iconProviderUsed = !!(result?.iconProviderUsed || result?.ctx?.iconProviderUsed);
        const guiGroup = $('exportGuiVarGroup');
        const iconGroup = $('exportIconVarGroup');
        const pkgGroup = $('exportPackageGroup');
        const clsGroup = $('exportClassGroup');
        const resGroup = $('exportResourcePathGroup');
        const headerToggle = $('exportHeader')?.closest('label');
        if (guiGroup) guiGroup.hidden = mode !== 'full';
        if (iconGroup) iconGroup.hidden = isFileMode || !iconProviderUsed;
        if (pkgGroup) pkgGroup.hidden = !isFileMode;
        if (clsGroup) clsGroup.hidden = !isFileMode;
        if (resGroup) resGroup.hidden = mode !== 'binding';
        if (headerToggle) headerToggle.hidden = isFileMode;

        const modeHint = $('exportModeHint');
        if (modeHint) modeHint.textContent = mode === 'binding'
            ? 'Generates a typed Kotlin wrapper that loads your exported .dialog bundle at runtime. Visual tweaks require re-exporting only the .dialog file.'
            : mode === 'class'
                ? 'Generates a complete, compile-ready Kotlin class using DialoGuiPack, LAYER_MAJOR, and hitRegion(...) with no external .dialog bundle required.'
                : jeiState && mode === 'full' ? 'Live JEI: exports JeiDemoDialog with working paging and search. Choose Edit to customize a static page.'
                : mode === 'grid'
                    ? 'Creates only grid { ... } content. Paste it inside the body { ... } of a dialog you already build.'
                    : allScreens
                        ? 'Generates every editor tab as a complete dialog, then registers the IDs so connected dialogs can open each other.'
                        : 'Creates a complete dialog with buildDialog(...), its body, and its stable ID registration.';

        const needed = [];
        if (mode === 'full') needed.push(`DialoGui variable “${exportOptions.guiVar.trim() || 'guiBuilder'}”`);
        if (!isFileMode && iconProviderUsed) needed.push(`IconProvider variable “${exportOptions.iconVar.trim() || 'icons'}”`);
        const note = $('exportDependencyHint');
        if (note) {
            if (mode === 'binding') note.textContent = `Complete .kt file (${resolvedExportClassName()}.kt) — drop your unified .dialog bundle at src/main/resources${resolvedResourcePath()}.`;
            else if (mode === 'class') note.textContent = `Complete .kt file (${resolvedExportClassName()}.kt) — instantiate with DialoGuiPack.create().`;
            else if (needed.length) note.textContent = 'This output uses: ' + needed.join(' and ') + '. These names must match variables that already exist in your Kotlin plugin.';
            else note.textContent = 'This grid body uses neither a DialoGui variable nor an IconProvider variable. Only keep the imports/helpers that the generated code or your project actually needs.';
        }
    }

    let isImporting = false;
    function updateOutput(historyGroup = null) {
        if (isImporting) return;
        const result = generateDsl();
        $('code-output').value = result.text;
        $('code-imports').value = result.imports;
        $('code-helpers').value = result.helpers;
        updateExportDependencyVisibility(result);
        const isFileMode = exportOptions.mode === 'binding' || exportOptions.mode === 'class';
        $('exportSupportDetails').hidden = exportOptions.mode !== 'full';
        $('codeOutputLabel').textContent = isFileMode
            ? `${resolvedExportClassName()}.kt`
            : (exportOptions.header ? 'Combined Kotlin output' : 'Dialog code to paste');
        $('copyBtn').disabled = result.unmapped.length > 0;
        $('copyBtn').title = result.unmapped.length ? 'Map texture glyphs before copying' : (isFileMode ? `Copy ${resolvedExportClassName()}.kt` : (exportOptions.header ? 'Copy combined Kotlin output' : 'Copy dialog code only'));
        $('copyBtn').querySelector('span').textContent = isFileMode ? 'Copy .kt file' : (exportOptions.header ? 'Copy combined code' : 'Copy dialog code');
        if ($('downloadKotlinBtn')) {
            $('downloadKotlinBtn').disabled = result.unmapped.length > 0;
            $('downloadKotlinBtn').textContent = `Download ${resolvedExportClassName()}.kt`;
        }
        let hint = result.unmapped.length ? 'Missing texture mappings: ' + result.unmapped.join(', ')
            : exportOptions.mode === 'binding'
                ? `Save as ${resolvedExportClassName()}.kt and download the unified .dialog bundle to src/main/resources${resolvedResourcePath()}.`
            : exportOptions.mode === 'class'
                ? `Self-contained Kotlin class using DialoGuiPack, LAYER_MAJOR, and hitRegion(...).`
            : exportOptions.mode === 'full'
                ? (exportOptions.header
                    ? 'Combined output includes the generated imports, helpers, and complete dialog. Existing project variables are listed above when needed.'
                    : 'Paste the dialog declaration where you create dialogs. Copy required imports and helper functions from the expandable section below once per Kotlin file.')
                : labels.length ? 'Paste inside body { ... } and merge the downloaded label assets into your resource pack.' : 'Paste this grid body inside an existing body { ... } block.';
        if (result.warnings.length) hint += ' ⚠ ' + result.warnings.slice(0, 3).join(' · ');
        $('exportHint').textContent = hint;
        recordHistory(historyGroup);
        scheduleAutosave();
    }

    function exportLabelLayers(ctx) {
        return labels.map((label, index) => {
            const { width, height } = labelBounds(label);
            const rowCount = Math.max(1, Math.ceil((label.y + height) / globalRowHeight));
            const rows = ['L', ...Array(rowCount - 1).fill('')];
            let extra = '', hitboxes = '';
            const it = label.interactive;
            if (it?.enabled) {
                const hover = kHoverEvent(it.hover, ''), click = kClickEvent(it.action, slug(label.text), ctx, 'label "' + label.text.replace(/[\r\n*]/g, ' ') + '"');
                if (hover) extra += `.hoverEvent(${hover})`;
                if (click) extra += `.clickEvent(${click})`;
                if (extra && globalRowHeight > 9) {
                    const style = `{ c -> c${hover ? '.hoverEvent(' + hover + ')' : ''}${click ? '.clickEvent(' + click + ')' : ''} }`;
                    for (let r = Math.floor(label.y / globalRowHeight); r <= Math.floor((label.y + height - 1) / globalRowHeight); r++) hitboxes += `    hitbox(${r}, ${label.x}, ${width}) ${style}\n`;
                }
            }
            return `\n    // Editor label: ${JSON.stringify(label)}\n    layer {\n        offsetX = ${label.x}\n        alignment = GridAlignment.LEFT\n        defaultCharWidth = ${width}\n        structure(${rows.map(kotlinString).join(', ')})\n        measureWidth = { ${labelAdvance(label)}f }\n        ingredient('L', Component.text(${kotlinString(String.fromCharCode(0xe000 + index))})\n            .font(Key.key("dialo_gui:editor_labels"))\n            .color(net.kyori.adventure.text.format.TextColor.color(${(hasRichColors(label) ? '#ffffff' : label.color).replace('#', '0x')}))\n            .style { it.shadowColor(net.kyori.adventure.text.format.ShadowColor.none()) }${extra})\n    }\n${hitboxes}    // End editor label\n`;
        }).join('');
    }
