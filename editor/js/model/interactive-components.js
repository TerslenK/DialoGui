    const MC_ITEM_IDS = BUNDLED_ITEM_ICONS.order.map(id => id.substring('minecraft:'.length));
    const nativeItemAtlases = new Map();
    function drawNativeItem(g, id, x, y, w, h) {
        const entry = BUNDLED_ITEM_ICONS.icons[normItemId(id)];
        if (!entry) return false;
        const [index, sx, sy] = entry;
        let asset = nativeItemAtlases.get(index);
        if (!asset) {
            asset = { image: new Image(), ready: false, failed: false };
            nativeItemAtlases.set(index, asset);
            asset.image.onload = () => { asset.ready = true; render(); renderItemDefs(); };
            asset.image.onerror = () => { asset.failed = true; };
            asset.image.src = BUNDLED_ITEM_ICONS.atlases[index];
        }
        if (!asset.ready) return false;
        g.save(); g.imageSmoothingEnabled = false;
        const size = Math.min(w, h), cell = BUNDLED_ITEM_ICONS.cellSize;
        g.drawImage(asset.image, sx, sy, cell, cell, x + (w - size) / 2, y + (h - size) / 2, size, size);
        g.restore();
        return true;
    }

    // Mirrors JeiDemoDialog: 20px controls, 16px icons on an 18px pitch, 8 x 14 items.
    const JEI = Object.freeze({ columns: 8, rows: 14, pageSize: 112, panelX: 464, panelY: 20, footerY: 280, iconX: 472, iconY: 24 });
    function jeiPage(query = '', page = 0) {
        query = String(query).slice(0, 400);
        const terms = query.toLowerCase().trim().split(/\s+/).filter(Boolean);
        const results = BUNDLED_ITEM_ICONS.order.filter(id => terms.every(term => id.replace(/^minecraft:/, '').includes(term)));
        const pages = Math.max(1, Math.ceil(results.length / JEI.pageSize));
        page = Math.max(0, Math.min(Number.isFinite(page) ? Math.floor(page) : 0, pages - 1));
        return { query, page, pages, total: results.length, items: results.slice(page * JEI.pageSize, (page + 1) * JEI.pageSize) };
    }
    function makeJeiProject(query = '', page = 0) {
        const state = jeiPage(query, page), x = JEI.panelX;
        const rows = 17, grid = () => Array.from({ length: rows }, () => Array(8).fill(' '));
        const layer = (name, px, py, pitch = 20, size = 20) => ({ name, visible: true, locked: false,
            cellW: pitch, cellH: pitch, renderW: size, renderH: size, offsetX: px, offsetY: py, grid: grid(), buttons: [] });
        const action = key => newAction('callback', 'jei_' + key);
        const button = (name, bx, width, key, enabled = true) => ({ name, x: bx, y: 0, w: width, h: 1,
            state: enabled ? 'normal' : 'disabled', hover: newHover('custom', name), action: action(key) });
        const header = layer('JEI header', x, 0);
        header.grid[0] = ['M', 'M', 'S', 'S', 'S', 'S', 'M', 'M'];
        header.buttons = [button('Previous page', 0, 2, 'prev', state.page > 0), button('Next page', 6, 2, 'next', state.page < state.pages - 1)];
        const panel = layer('JEI panel', x, JEI.panelY);
        for (let y = 0; y < 13; y++) panel.grid[y].fill('S');
        const footer = layer('JEI search', x, JEI.footerY);
        footer.grid[0] = ['S', 'S', 'S', 'S', 'S', 'S', 'S', 'M'];
        footer.buttons = [button('Search item IDs', 0, 7, 'search'), button('Clear search', 7, 1, 'clear', !!query)];
        const items = layer('JEI items', JEI.iconX, JEI.iconY, 18, 16);
        const defs = state.items.map((id, i) => {
            const char = String.fromCharCode(0xE300 + i);
            items.grid[Math.floor(i / 8)][i % 8] = char;
            return { ...newItemDef(char, id), action: newAction('none'), hover: { ...newHover('custom', prettyItem(id)), showId: true } };
        });
        const label = (text, px, py, width, color = '#ffffff', align = 'center') => ({ text, x: px, y: py, maxW: width, align, size: 8, color });
        const captions = [label('<', x, 6, 40, state.page ? '#ffffff' : '#555555'), label(`${state.page + 1}/${state.pages}`, x + 40, 6, 80),
            label('>', x + 120, 6, 40, state.page < state.pages - 1 ? '#ffffff' : '#555555'),
            label(query || 'Search...', x + 4, 286, 132, query ? '#ffffff' : '#8b8b8b', 'left'), label('x', x + 140, 286, 20, query ? '#ffffff' : '#555555')];
        if (!state.total) captions.push(label('No matching items', x, 132, 160, '#8b8b8b'));
        const dialog = defaultDialog();
        dialog.title.text = 'JEI'; dialog.type = 'multiAction'; dialog.afterAction = 'NONE';
        dialog.multiAction = { ...dialog.multiAction, columns: 1, exitEnabled: false,
            actions: [{ label: query || 'Click to Search...', tooltip: '', width: 150, action: action('search') }] };
        return { version: 2, gridWidth: 8, gridHeight: rows, globalRowHeight: 18, customBrushes: [], itemBodies: [],
            labels: captions, itemDefs: defs, layers: [header, panel, footer, items], dialog, jei: { query: state.query, page: state.page } };
    }
    function applyJeiPage(query, page) {
        loadScreen(makeJeiProject(query, page));
        setPreviewMode(true); hideMcTooltip();
    }
    function previewJeiAction(action) {
        if (!jeiState || action?.type !== 'callback') return false;
        const state = jeiPage(jeiState.query, jeiState.page);
        if (action.key === 'jei_prev') applyJeiPage(state.query, state.page - 1);
        else if (action.key === 'jei_next') applyJeiPage(state.query, state.page + 1);
        else if (action.key === 'jei_clear') applyJeiPage('', 0);
        else if (action.key === 'jei_search') {
            const popup = document.createElement('dialog');
            popup.setAttribute('aria-label', 'JEI search');
            popup.className = 'jei-search-dialog';
            const form = el('form', { method: 'dialog' });
            const input = el('input', { type: 'text', value: state.query, placeholder: 'Search item IDs', 'aria-label': 'Search item IDs', maxlength: 400 });
            const submit = el('button', { type: 'submit', text: 'Search' });
            form.append(el('h3', { text: 'JEI search' }), input, submit); popup.append(form); document.body.append(popup);
            popup.addEventListener('close', () => { const query = input.value; popup.remove(); if (jeiState) applyJeiPage(query, 0); });
            popup.showModal(); input.focus();
        } else return false;
        return true;
    }
    function jeiKotlin(ctx) {
        ctx.iconProviderUsed = true;
        const gui = exportOptions.guiVar.trim() || 'guiBuilder', icons = exportOptions.iconVar.trim() || 'icons';
        const name = 'jei_' + slug(ctx.dialogId);
        return `// Uses the live library browser, including search, paging and server item ordering.\n` +
            `// Reuse WidgetFonts(8) for the default tiles; write ${name}Fonts.writeResources(zip) with your pack.\n` +
            `// Bake ${icons} with iconShift(JeiDemoDialog.ITEM_OFFSET_Y, JeiDemoDialog.ICON_SIZE).\n` +
            `val ${name}Fonts = io.terslenk.dialoGui.layout.WidgetFonts(8)\n` +
            `val ${name} = io.terslenk.dialoGui.demo.JeiDemoDialog(${gui}, ${name}Fonts, ${icons}, sourceItems = io.terslenk.dialoGui.demo.JeiDemoDialog.allItemIds().filter { ${icons}.icon(it) != null })\n` +
            `${name}.prepareResources()\n` +
            `val dialog = ${name}.build(${kotlinString(jeiState.query)}, ${jeiState.page})\n`;
    }


    // ---- actions & tooltips -------------------------------------------------------------
    const newAction = (type = 'callback', key = '') => ({ type, key, command: '', url: '', targetKind: 'screen', target: '' });
    const normAction = (a, d = 'none') => {
        a = a && typeof a === 'object' ? a : {};
        return { type: asPick(a.type, ACTION_TYPES, d), key: asStr(a.key, '', 64), command: asStr(a.command, '', 256), url: asStr(a.url, '', 512), targetKind: asPick(a.targetKind, ['screen', 'external'], 'screen'), target: asStr(a.target, '', 256) };
    };
    const newHover = (mode = 'custom', name = '') => ({ mode, name, nameColor: '#ffffff', lore: [], showId: true });
    const normHover = (h, d = 'none') => {
        h = h && typeof h === 'object' ? h : {};
        return {
            mode: asPick(h.mode, ['none', 'vanilla', 'custom'], d), name: asStr(h.name, '', 200), nameColor: asHex(h.nameColor, '#ffffff'),
            lore: (Array.isArray(h.lore) ? h.lore : []).slice(0, 32).map(l => ({ text: asStr(l?.text, '', 200), color: asHex(l?.color, '#aaaaaa') })),
            showId: asBool(h.showId, true)
        };
    };
    const newActionButton = (label, key = '') => ({ label, tooltip: '', width: 150, action: newAction('callback', key) });
    const normActionButton = (b, label) => {
        b = b && typeof b === 'object' ? b : {};
        return { label: asStr(b.label, label, 120), tooltip: asStr(b.tooltip, '', 300), width: boundedInt(b.width, 1, 1024, 150), action: normAction(b.action, 'callback') };
    };

    // ---- dialog model ---------------------------------------------------------------------
    function defaultDialog() {
        return {
            type: 'notice',
            title: { text: 'Dialog Title', useColor: false, color: '#ffffff', bold: false, italic: false, underlined: false },
            externalTitle: { enabled: false, text: '', useColor: false, color: '#ffffff' },
            canCloseWithEscape: true, pause: false, afterAction: 'CLOSE',
            notice: { custom: false, button: newActionButton('OK', 'ok') },
            confirmation: { yes: newActionButton('Yes', 'yes'), no: newActionButton('No', 'no') },
            multiAction: { actions: [newActionButton('Action 1', 'action_1')], exitEnabled: false, exit: newActionButton('Close', 'close'), columns: 1 },
            serverLinks: { exitEnabled: false, exit: newActionButton('Back', 'back'), columns: 1, buttonWidth: 200, links: [{ label: 'Website', url: 'https://example.com' }] },
            inputs: []
        };
    }
    function uniqueInputKey(prefix) {
        const used = new Set(dialogConfig.inputs.map(i => i.key));
        if (!used.has(prefix)) return prefix;
        for (let n = 2; ; n++) if (!used.has(prefix + '_' + n)) return prefix + '_' + n;
    }
    function newInput(type) {
        const base = { type, key: uniqueInputKey({ text: 'search', boolean: 'enabled', single: 'choice', range: 'amount' }[type]), label: { text: 'Search', boolean: 'Enabled', single: 'Choice', range: 'Amount' }[type], labelVisible: true, width: 200 };
        if (type === 'text') return { ...base, placeholder: '', initial: '', maxLength: 32, routes: [] };
        if (type === 'boolean') return { ...base, initial: false, routes: [] };
        if (type === 'single') return { ...base, options: [{ id: 'a', label: 'Option A', initial: true }, { id: 'b', label: 'Option B', initial: false }], routes: [] };
        return { ...base, start: 0, end: 10, step: 1, initial: 5, routes: [] };
    }
    function normInput(i) {
        i = i && typeof i === 'object' ? i : {};
        const type = asPick(i.type, INPUT_TYPES, 'text');
        const out = { type, key: asStr(i.key, 'input', 64).replace(/[^A-Za-z0-9_]/g, '_') || 'input', label: asStr(i.label, '', 120), labelVisible: asBool(i.labelVisible, true), width: boundedInt(i.width, 1, 1024, 200) };
        if (type === 'text') Object.assign(out, { placeholder: asStr(i.placeholder, '', 120), initial: asStr(i.initial, '', 1024), maxLength: boundedInt(i.maxLength, 1, 4096, 32) });
        else if (type === 'boolean') out.initial = asBool(i.initial, false);
        else if (type === 'single') {
            out.options = (Array.isArray(i.options) ? i.options : []).slice(0, 64).map((o, n) => ({ id: asStr(o?.id, 'option_' + (n + 1), 64), label: asStr(o?.label, '', 120), initial: asBool(o?.initial, false) }));
            let seen = false; out.options.forEach(o => { if (o.initial && seen) o.initial = false; seen = seen || o.initial; });
        } else {
            const start = asNum(i.start, -1e6, 1e6, 0), end = asNum(i.end, -1e6, 1e6, 10);
            Object.assign(out, { start, end, step: asNum(i.step, 0, 1e6, 1), initial: asNum(i.initial, Math.min(start, end), Math.max(start, end), start) });
        }
        const operators = type === 'range' ? ['equals', 'notEquals', 'greaterThan', 'greaterOrEqual', 'lessThan', 'lessOrEqual']
            : type === 'text' ? ['equals', 'notEquals', 'contains', 'startsWith', 'endsWith'] : ['equals', 'notEquals'];
        out.routes = (Array.isArray(i.routes) ? i.routes : []).slice(0, 32).map(r => ({
            operator: asPick(r?.operator, operators, 'equals'), value: type === 'range' ? String(asNum(r?.value, -1e6, 1e6, 0)) : asStr(r?.value, '', 512),
            targetKind: asPick(r?.targetKind, ['screen', 'external'], 'screen'), target: asStr(r?.target, '', 256)
        }));
        return out;
    }
    function normDialog(d) {
        const def = defaultDialog();
        d = d && typeof d === 'object' ? d : {};
        const t = d.title || {}, x = d.externalTitle || {}, nt = d.notice || {}, cf = d.confirmation || {}, mc = d.multiAction || {}, sl = d.serverLinks || {};
        return {
            type: asPick(d.type, DIALOG_TYPES, 'notice'),
            title: { text: asStr(t.text, def.title.text, 200), useColor: asBool(t.useColor, false), color: asHex(t.color, '#ffffff'), bold: asBool(t.bold, false), italic: asBool(t.italic, false), underlined: asBool(t.underlined, false) },
            externalTitle: { enabled: asBool(x.enabled, false), text: asStr(x.text, '', 200), useColor: asBool(x.useColor, false), color: asHex(x.color, '#ffffff') },
            canCloseWithEscape: asBool(d.canCloseWithEscape, true), pause: asBool(d.pause, false), afterAction: asPick(d.afterAction, AFTER_ACTIONS, 'CLOSE'),
            notice: { custom: asBool(nt.custom, false), button: normActionButton(nt.button, 'OK') },
            confirmation: { yes: normActionButton(cf.yes, 'Yes'), no: normActionButton(cf.no, 'No') },
            multiAction: {
                actions: Array.isArray(mc.actions) ? mc.actions.slice(0, 64).map((a, n) => normActionButton(a, 'Action ' + (n + 1))) : def.multiAction.actions,
                exitEnabled: asBool(mc.exitEnabled, false), exit: normActionButton(mc.exit, 'Close'), columns: boundedInt(mc.columns, 1, 16, 1)
            },
            serverLinks: {
                exitEnabled: asBool(sl.exitEnabled, false), exit: normActionButton(sl.exit, 'Back'), columns: boundedInt(sl.columns, 1, 16, 1), buttonWidth: boundedInt(sl.buttonWidth, 1, 1024, 200),
                links: Array.isArray(sl.links) ? sl.links.slice(0, 64).map(l => ({ label: asStr(l?.label, 'Link', 100), url: asStr(l?.url, '', 512) })) : def.serverLinks.links
            },
            inputs: (Array.isArray(d.inputs) ? d.inputs.slice(0, 32) : []).map(normInput)
        };
    }

    // ---- item cells & button regions ---------------------------------------------------------
    const newItemDef = (char, itemId) => ({ char, itemId, iconMode: 'provider', font: 'dialo_gui:default', glyph: '', width: 16, height: 16, hover: newHover('vanilla', ''), action: newAction('callback', '') });
    function normItemDefs(list, ids) {
        const out = [];
        for (const d of Array.isArray(list) ? list : []) {
            if (!d || !validItemChar(d.char) || ids.has(d.char)) throw new Error('Invalid item cell in project.');
            ids.add(d.char);
            out.push({
                char: d.char, itemId: normItemId(d.itemId) || 'minecraft:stone', iconMode: asPick(d.iconMode, ['provider', 'glyph', 'sprite', 'texture'], 'provider'), brush: asStr(d.brush, '', 1),
                font: asStr(d.font, 'dialo_gui:default', 100), glyph: asStr(d.glyph, '', 16), width: boundedInt(d.width, 1, 256, 16), height: boundedInt(d.height, 1, 256, 16),
                hover: normHover(d.hover, 'vanilla'), action: normAction(d.action, 'callback'),
                state: asPick(d?.state, ['normal', 'disabled', 'selected'], 'normal'), tint: asHex(d?.tint, ''), disabledNote: asStr(d?.disabledNote, '', 200)
            });
        }
        return out;
    }
    function normButtons(list, gw, gh) {
        return (Array.isArray(list) ? list : []).slice(0, 64).map((b, i) => ({
            name: asStr(b?.name, 'Button ' + (i + 1), 80), x: boundedInt(b?.x, 0, gw - 1, 0), y: boundedInt(b?.y, 0, gh - 1, 0),
            w: boundedInt(b?.w, 1, gw, 1), h: boundedInt(b?.h, 1, gh, 1), hover: normHover(b?.hover, 'custom'), action: normAction(b?.action, 'callback'),
            state: asPick(b?.state, ['normal', 'disabled', 'selected'], 'normal'), tint: asHex(b?.tint, ''), disabledNote: asStr(b?.disabledNote, '', 200)
        }));
    }
    const normInteractive = i => ({ enabled: asBool(i?.enabled, false), hover: normHover(i?.hover, 'custom'), action: normAction(i?.action, 'callback') });

    const isItemChar = c => itemDefs.some(d => d.char === c);
    const findCellBrush = c => customBrushes.find(b => b.char === c) || itemDefs.find(d => d.char === c);
    const isCellBrush = c => Boolean(findCellBrush(c));
    const selectedItemDef = () => itemDefs.find(d => d.char === currentBrushRaw) || null;
    const getSelectedButton = () => selectedButton && layers.some(l => l.buttons?.includes(selectedButton)) ? selectedButton : null;
    const layerOfButton = btn => layers.find(l => l.buttons?.includes(btn));

    function usedChars() {
        const used = new Set(['M', 'S', 'm', 's', ' ', 'L']);
        customBrushes.forEach(b => used.add(b.char)); itemDefs.forEach(d => used.add(d.char));
        layers.forEach(l => l.grid.forEach(row => row.forEach(c => used.add(c))));
        return used;
    }
    function* freeChars(used = usedChars()) {
        for (const c of 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789') if (!used.has(c)) yield c;
        for (let code = 0xc0; code < 0x250; code++) { const c = String.fromCharCode(code); if (!used.has(c)) yield c; }
    }

    function tooltipLines(hover, itemId = '') {
        if (!hover || hover.mode === 'none') return null;
        if (hover.mode === 'vanilla') return itemId ? [{ text: prettyItem(itemId), color: '#ffffff' }, { text: itemId, color: DARK_GRAY }] : null;
        const lines = [];
        if (hover.name) lines.push({ text: hover.name, color: hover.nameColor });
        hover.lore.forEach(l => lines.push({ text: l.text, color: l.color }));
        if (itemId && hover.showId) lines.push({ text: itemId, color: DARK_GRAY });
        return lines.length ? lines : null;
    }
    dialogConfig = defaultDialog();
