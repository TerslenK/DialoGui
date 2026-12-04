    // ---- tiny DOM helper & bound form fields -------------------------------------------------
    function el(tag, props = {}, ...kids) {
        const node = document.createElement(tag);
        for (const [k, v] of Object.entries(props)) {
            if (v === false || v == null) continue;
            if (k === 'class') node.className = v;
            else if (k === 'text') node.textContent = v;
            else if (k.startsWith('on')) node[k] = v;
            else node.setAttribute(k, v === true ? '' : v);
        }
        node.append(...kids.flat().filter(Boolean));
        return node;
    }
    let fieldSeq = 0, gidSeq = 0;
    const gids = new WeakMap();
    const groupOf = (obj, key) => { if (!gids.has(obj)) gids.set(obj, ++gidSeq); return 'ui:' + gids.get(obj) + ':' + key; };
    function interactiveChanged(group = null) {
        renderDialogFrame(); renderItemDefs(); renderButtonList(); render(); updateOutput(group);
    }
    function structureChanged() { renderDialogPanel(); interactiveChanged(); }

    function fieldInput(labelText, obj, key, o = {}) {
        const type = o.type || 'text', id = 'fld' + (++fieldSeq);
        let input;
        if (type === 'select') input = el('select', { id }, ...o.options.map(([value, text]) => el('option', { value, text })));
        else if (type === 'textarea') input = el('textarea', { id, rows: o.rows || 3, spellcheck: 'false' });
        else {
            input = el('input', { id, type: ['number', 'color', 'checkbox'].includes(type) ? type : 'text', placeholder: o.placeholder, maxlength: o.maxLength, spellcheck: type === 'text' ? 'false' : null });
            if (type === 'number') { if (o.min != null) input.min = o.min; if (o.max != null) input.max = o.max; if (o.step != null) input.step = o.step; }
            if (o.list) input.setAttribute('list', o.list);
        }
        if (!labelText) input.setAttribute('aria-label', o.placeholder || key);
        const write = v => { if (type === 'checkbox') input.checked = Boolean(v); else input.value = v ?? ''; };
        const read = () => type === 'checkbox' ? input.checked : input.value;
        write(obj[key]);
        const commit = () => {
            let v = read();
            if (type === 'number') {
                v = o.float ? asNum(v, o.min ?? -1e9, o.max ?? 1e9, undefined) : boundedInt(v, o.min ?? -1e9, o.max ?? 1e9, undefined);
                if (v === undefined) return;
            }
            if (o.parse) { v = o.parse(v); if (v === undefined) { write(obj[key]); return; } write(v); }
            obj[key] = v;
            if (o.onChange) o.onChange(v); else interactiveChanged(groupOf(obj, key));
        };
        input.addEventListener(o.event || (type === 'select' || type === 'checkbox' ? 'change' : 'input'), commit);
        if (type === 'checkbox') return el('label', { class: 'checkbox-row', for: id }, input, labelText);
        const wrap = el('div', { class: 'field-group' + (o.tight ? ' tight' : '') }, labelText ? el('label', { for: id, text: labelText }) : null, input);
        if (o.hint) wrap.append(el('p', { class: 'hint', text: o.hint }));
        return wrap;
    }
    function rowControls(list, index, onChange) {
        const btn = (text, title, fn, disabled) => el('button', { class: 'mini-btn', title, text, disabled, onclick: e => { e.preventDefault(); fn(); } });
        return el('div', { class: 'row-controls' },
            btn('↑', 'Move up', () => { [list[index - 1], list[index]] = [list[index], list[index - 1]]; onChange(); }, index === 0),
            btn('↓', 'Move down', () => { [list[index + 1], list[index]] = [list[index], list[index + 1]]; onChange(); }, index === list.length - 1),
            btn('✕', 'Remove', () => { list.splice(index, 1); onChange(); }));
    }
    function actionEditor(host, action, fallback) {
        host.replaceChildren();
        host.append(fieldInput('Click action', action, 'type', {
            type: 'select', options: [['none', 'None'], ['callback', 'Callback (custom key)'], ['command', 'Run command'], ['url', 'Open URL'], ['goto', 'Open another dialog']],
            onChange: () => { if (action.type === 'goto') { action.targetKind = action.targetKind || 'screen'; if (action.targetKind === 'screen' && !screens.some(x => x.id === action.target)) action.target = (screens.find((x, i) => i !== activeScreen) || screens[0]).id; } actionEditor(host, action, fallback); interactiveChanged(groupOf(action, 'type')); }
        }));
        if (action.type === 'callback') host.append(fieldInput('Callback key', action, 'key', { placeholder: fallback(), hint: 'Passed to handleAction(key, player, view) in the exported code.' }));
        if (action.type === 'command') host.append(fieldInput('Command', action, 'command', { placeholder: '/give @s minecraft:diamond' }));
        if (action.type === 'url') host.append(fieldInput('URL', action, 'url', { placeholder: 'https://example.com' }));
        if (action.type === 'goto') {
            action.targetKind = action.targetKind || 'screen';
            host.append(fieldInput('Target type', action, 'targetKind', { type: 'select', options: [['screen', 'Editor screen'], ['external', 'External Paper dialog ID']], onChange: () => { action.target = action.targetKind === 'screen' ? (screens.find((x, i) => i !== activeScreen) || screens[0]).id : ''; actionEditor(host, action, fallback); interactiveChanged(groupOf(action, 'targetKind')); } }));
            if (action.targetKind === 'screen') host.append(fieldInput('Target screen', action, 'target', { type: 'select', options: screens.map(x => [x.id, x.name + ' · ' + (x.externalId || x.id)]), onChange: () => interactiveChanged(groupOf(action, 'target')) }));
            else host.append(fieldInput('Target dialog ID', action, 'target', { placeholder: 'minecraft:dialog_id', event: 'change', parse: v => DIALOG_ID_RE.test(v.trim()) ? v.trim() : undefined, hint: 'A registered Paper dialog ID or another editor dialog ID.' }));
        }
    }
    function tooltipEditor(host, hover, o = {}) {
        host.replaceChildren();
        const modes = [['none', 'No tooltip']];
        if (o.allowVanilla) modes.push(['vanilla', 'Vanilla item tooltip (showItem)']);
        modes.push(['custom', 'Custom text tooltip']);
        host.append(fieldInput('Hover tooltip', hover, 'mode', {
            type: 'select', options: modes,
            onChange: () => { if (hover.mode === 'custom' && !hover.name && o.defaultName) hover.name = o.defaultName(); tooltipEditor(host, hover, o); interactiveChanged(groupOf(hover, 'mode')); }
        }));
        if (hover.mode === 'vanilla') host.append(el('p', { class: 'hint', text: 'The client draws the real item tooltip: HoverEvent.showItem(Key.key(id), 1).' }));
        if (hover.mode !== 'custom') return;
        host.append(el('div', { class: 'field-row' }, fieldInput('Item name / title', hover, 'name', {}), fieldInput('Color', hover, 'nameColor', { type: 'color', tight: true })));
        hover.lore.forEach((line, i) => host.append(el('div', { class: 'field-row lore-row' },
            fieldInput('', line, 'text', { placeholder: 'Lore line ' + (i + 1) }), fieldInput('', line, 'color', { type: 'color', tight: true }),
            el('button', { class: 'mini-btn', title: 'Remove line', text: '✕', onclick: () => { hover.lore.splice(i, 1); tooltipEditor(host, hover, o); interactiveChanged(); } }))));
        host.append(el('button', { class: 'action-btn', text: '+ Lore line', onclick: () => { hover.lore.push({ text: '', color: '#aaaaaa' }); tooltipEditor(host, hover, o); interactiveChanged(); } }));
        if (o.allowId) host.append(fieldInput('Show gray item ID line', hover, 'showId', { type: 'checkbox' }));
    }
    function actionButtonCard(btn, title, controls = null) {
        const actionHost = el('div', { class: 'sub-form' });
        actionEditor(actionHost, btn.action, () => slug(btn.label));
        return el('div', { class: 'card' }, el('div', { class: 'card-title' }, title, controls),
            fieldInput('Label', btn, 'label', {}), fieldInput('Tooltip (optional)', btn, 'tooltip', { type: 'textarea', rows: 2 }),
            fieldInput('Width', btn, 'width', { type: 'number', min: 1, max: 1024 }), actionHost);
    }
    const textButton = (text, onclick) => el('button', { class: 'action-btn', text, onclick });

    // ---- Dialog configuration panel -----------------------------------------------------------
    function renderDialogPanel() {
        const d = dialogConfig;
        const typeHost = $('dlgTypeBody'); typeHost.replaceChildren();
        typeHost.append(fieldInput('Dialog type', d, 'type', {
            type: 'select', options: [['notice', 'Notice'], ['confirmation', 'Confirmation'], ['multiAction', 'MultiAction'], ['serverLinks', 'ServerLinks']], onChange: structureChanged
        }));
        if (d.type === 'notice') {
            typeHost.append(fieldInput('Custom action button (otherwise the default “OK”)', d.notice, 'custom', { type: 'checkbox', onChange: structureChanged }));
            if (d.notice.custom) typeHost.append(actionButtonCard(d.notice.button, 'Notice button'));
        } else if (d.type === 'confirmation') {
            typeHost.append(actionButtonCard(d.confirmation.yes, 'Positive button (yes)'), actionButtonCard(d.confirmation.no, 'Negative button (no)'));
        } else if (d.type === 'multiAction') {
            const m = d.multiAction;
            m.actions.forEach((b, i) => typeHost.append(actionButtonCard(b, 'Button ' + (i + 1), rowControls(m.actions, i, structureChanged))));
            typeHost.append(textButton('+ Add button', () => { const n = m.actions.length + 1; m.actions.push(newActionButton('Action ' + n, 'action_' + n)); structureChanged(); }),
                fieldInput('Columns', m, 'columns', { type: 'number', min: 1, max: 16 }),
                fieldInput('Exit button', m, 'exitEnabled', { type: 'checkbox', onChange: structureChanged }));
            if (m.exitEnabled) typeHost.append(actionButtonCard(m.exit, 'Exit button'));
        } else {
            const s = d.serverLinks;
            typeHost.append(el('p', { class: 'hint', text: 'Paper shows the server’s own link list. The links below are previewed here and exported as a server.serverLinks.addLink(...) snippet.' }));
            s.links.forEach((link, i) => typeHost.append(el('div', { class: 'card' }, el('div', { class: 'card-title' }, 'Link ' + (i + 1), rowControls(s.links, i, structureChanged)),
                fieldInput('Label', link, 'label', {}), fieldInput('URL', link, 'url', { placeholder: 'https://example.com' }))));
            typeHost.append(textButton('+ Add link', () => { s.links.push({ label: 'Link ' + (s.links.length + 1), url: 'https://example.com' }); structureChanged(); }),
                el('div', { class: 'field-row' }, fieldInput('Columns', s, 'columns', { type: 'number', min: 1, max: 16 }), fieldInput('Button width', s, 'buttonWidth', { type: 'number', min: 1, max: 1024 })),
                fieldInput('Exit button', s, 'exitEnabled', { type: 'checkbox', onChange: structureChanged }));
            if (s.exitEnabled) typeHost.append(actionButtonCard(s.exit, 'Exit button'));
        }

        const base = $('dlgBaseBody'); base.replaceChildren();
        const t = d.title, x = d.externalTitle;
        base.append(fieldInput('Dialog ID (namespace:path)', screens[activeScreen], 'externalId', {
                placeholder: 'dialo_gui:main', event: 'change', parse: v => DIALOG_ID_RE.test(v.trim()) && screens.every((screen, i) => i === activeScreen || screen.externalId !== v.trim()) ? v.trim() : undefined,
                hint: 'Stable ID used by dialog connections. Use lowercase namespace:path.'
            }),
            fieldInput('Title', t, 'text', { placeholder: 'Dialog Title' }),
            el('div', { class: 'field-row' }, fieldInput('Use color', t, 'useColor', { type: 'checkbox' }), fieldInput('', t, 'color', { type: 'color', tight: true })),
            el('div', { class: 'field-row' }, fieldInput('Bold', t, 'bold', { type: 'checkbox' }), fieldInput('Italic', t, 'italic', { type: 'checkbox' }), fieldInput('Underline', t, 'underlined', { type: 'checkbox' })),
            el('div', { class: 'divider' }),
            fieldInput('External title (shown in dialog lists / pause menu)', x, 'enabled', { type: 'checkbox', onChange: structureChanged }));
        if (x.enabled) base.append(fieldInput('External title text', x, 'text', {}), el('div', { class: 'field-row' }, fieldInput('Use color', x, 'useColor', { type: 'checkbox' }), fieldInput('', x, 'color', { type: 'color', tight: true })));
        base.append(el('div', { class: 'divider' }), fieldInput('canCloseWithEscape', d, 'canCloseWithEscape', { type: 'checkbox' }),
            fieldInput('pause (pause the game in singleplayer)', d, 'pause', { type: 'checkbox' }),
            fieldInput('afterAction', d, 'afterAction', { type: 'select', options: AFTER_ACTIONS.map(a => [a, a]) }));

        const inHost = $('dlgInputsBody'); inHost.replaceChildren();
        $('dlgInputCount').textContent = d.inputs.length ? '(' + d.inputs.length + ')' : '';
        d.inputs.forEach((inp, i) => inHost.append(inputCard(inp, i)));
        inHost.append(el('div', { class: 'chip-row' }, ...[['text', '+ Text'], ['boolean', '+ Checkbox'], ['single', '+ Choice'], ['range', '+ Slider']].map(([type, text]) =>
            textButton(text, () => { d.inputs.push(newInput(type)); structureChanged(); }))));
    }
    function inputCard(inp, i) {
        const d = dialogConfig;
        const titles = { text: 'Text input', boolean: 'Boolean checkbox', single: 'Single choice (dropdown)', range: 'Number range' };
        const card = el('div', { class: 'card' }, el('div', { class: 'card-title' }, titles[inp.type], rowControls(d.inputs, i, structureChanged)));
        card.append(fieldInput('Key', inp, 'key', { event: 'change', parse: v => v.replace(/[^A-Za-z0-9_]/g, '_') || undefined }), fieldInput('Label', inp, 'label', {}));
        if (inp.type !== 'boolean') card.append(fieldInput('Show label', inp, 'labelVisible', { type: 'checkbox' }), fieldInput('Width', inp, 'width', { type: 'number', min: 1, max: 1024 }));
        if (inp.type === 'text') {
            card.append(fieldInput('Placeholder (editor preview only)', inp, 'placeholder', {}), fieldInput('Default value', inp, 'initial', {}), fieldInput('Max length', inp, 'maxLength', { type: 'number', min: 1, max: 4096 }));
        } else if (inp.type === 'boolean') {
            card.append(fieldInput('Default: checked', inp, 'initial', { type: 'checkbox' }));
        } else if (inp.type === 'single') {
            const radioName = 'opt' + (++fieldSeq);
            card.append(el('label', { text: 'Options (radio = default)' }));
            inp.options.forEach((opt, oi) => card.append(el('div', { class: 'field-row opt-row' },
                el('input', { type: 'radio', name: radioName, title: 'Default option', checked: opt.initial, onchange: () => { inp.options.forEach(o => { o.initial = o === opt; }); interactiveChanged(); } }),
                fieldInput('', opt, 'id', { placeholder: 'id' }), fieldInput('', opt, 'label', { placeholder: 'Display text' }), rowControls(inp.options, oi, structureChanged))));
            card.append(textButton('+ Option', () => { inp.options.push({ id: 'option_' + (inp.options.length + 1), label: 'Option ' + (inp.options.length + 1), initial: false }); structureChanged(); }));
        } else {
            card.append(el('div', { class: 'field-row' }, fieldInput('Start', inp, 'start', { type: 'number', float: true }), fieldInput('End', inp, 'end', { type: 'number', float: true })),
                el('div', { class: 'field-row' }, fieldInput('Step', inp, 'step', { type: 'number', float: true, min: 0 }), fieldInput('Default', inp, 'initial', { type: 'number', float: true })));
        }
        inp.routes = Array.isArray(inp.routes) ? inp.routes : [];
        card.append(el('div', { class: 'divider' }), el('strong', { text: 'Conditional navigation' }),
            el('p', { class: 'hint', text: 'Checked when the player submits this dialog by clicking an action button. The first matching rule opens its target and takes priority over that button action.' }));
        inp.routes.forEach((route, ri) => {
            const operators = inp.type === 'range'
                ? [['equals', '='], ['notEquals', '≠'], ['greaterThan', '>'], ['greaterOrEqual', '≥'], ['lessThan', '<'], ['lessOrEqual', '≤']]
                : inp.type === 'text'
                    ? [['equals', 'Equals'], ['notEquals', 'Not equals'], ['contains', 'Contains'], ['startsWith', 'Starts with'], ['endsWith', 'Ends with']]
                    : [['equals', 'Equals'], ['notEquals', 'Not equals']];
            const row = el('div', { class: 'card' }, el('div', { class: 'card-title' }, 'Rule ' + (ri + 1), rowControls(inp.routes, ri, structureChanged)));
            if (inp.type === 'boolean') {
                row.append(fieldInput('Value', route, 'value', { type: 'select', options: [['true', 'Checked / true'], ['false', 'Unchecked / false']] }));
            } else if (inp.type === 'single') {
                row.append(fieldInput('Selected option ID', route, 'value', { type: 'select', options: inp.options.map(o => [o.id, o.label || o.id]) }));
            } else {
                row.append(fieldInput('Condition', route, 'operator', { type: 'select', options: operators }));
                row.append(fieldInput(inp.type === 'range' ? 'Number' : 'Text value', route, 'value', inp.type === 'range' ? { type: 'number', float: true } : { placeholder: 'match value' }));
            }
            row.append(fieldInput('Target type', route, 'targetKind', { type: 'select', options: [['screen', 'Editor screen'], ['external', 'External Paper ID']], onChange: () => { route.target = route.targetKind === 'screen' ? (screens.find(x => x.id !== screens[activeScreen]?.id)?.id || screens[0]?.id || '') : ''; structureChanged(); } }));
            if (route.targetKind === 'external') row.append(fieldInput('Target dialog ID', route, 'target', { placeholder: 'minecraft:dialog_id', event: 'change', parse: v => DIALOG_ID_RE.test(v.trim()) ? v.trim() : undefined }));
            else row.append(fieldInput('Target screen', route, 'target', { type: 'select', options: screens.map(x => [x.id, x.name + ' · ' + (x.externalId || x.id)]), onChange: () => interactiveChanged(groupOf(route, 'target')) }));
            card.append(row);
        });
        card.append(textButton('+ Conditional route', () => {
            const options = inp.type === 'boolean' ? 'true' : inp.type === 'single' ? (inp.options[0]?.id || '') : '';
            inp.routes.push({ operator: inp.type === 'range' ? 'greaterOrEqual' : 'equals', value: options,
                targetKind: 'screen', target: screens.find(x => x.id !== screens[activeScreen]?.id)?.id || screens[0]?.id || '' });
            structureChanged();
        }));
        return card;
    }

    // ---- Item cells (palette) & button regions ----------------------------------------------
    function itemHue(id) { let h = 0; for (const c of itemShort(id)) h = (h * 31 + c.charCodeAt(0)) >>> 0; return h % 360; }
    function itemInitials(id) { const p = itemShort(id).split('_').filter(Boolean); return ((p[0]?.[0] || '?') + (p[1]?.[0] || p[0]?.[1] || '')).toUpperCase(); }
    // Use the exact bundled library icon; unknown/custom IDs retain an explicit placeholder.
    function drawItemPlaceholder(g, id, x, y, w, h, marked = false) {
        if (drawNativeItem(g, id, x, y, w, h)) {
            if (marked) { g.save(); g.fillStyle = '#5b9eff'; g.fillRect(x + w - 4, y + 1, 3, 3); g.restore(); }
            return;
        }
        const hue = itemHue(id), u = Math.max(1, Math.min(w, h) / 16);
        g.save();
        if (id && id.includes('barrier')) {
            g.fillStyle = 'rgba(231, 76, 60, 0.2)';
            g.fillRect(x + u, y + u, w - 2 * u, h - 2 * u);
            g.strokeStyle = '#e74c3c';
            g.lineWidth = Math.max(1.5, u * 1.5);
            g.beginPath();
            const cx = x + w / 2, cy = y + h / 2, r = Math.min(w, h) * 0.36;
            g.arc(cx, cy, r, 0, Math.PI * 2);
            g.stroke();
            g.beginPath();
            const diag = r * 0.7071;
            g.moveTo(cx - diag, cy - diag);
            g.lineTo(cx + diag, cy + diag);
            g.stroke();
        } else {
            g.fillStyle = `hsl(${hue} 42% 34%)`; g.fillRect(x + u, y + u, w - 2 * u, h - 2 * u);
            g.fillStyle = `hsl(${hue} 55% 52%)`; g.fillRect(x + u, y + u, w - 2 * u, u * 2);
            g.strokeStyle = `hsl(${hue} 60% 72%)`; g.lineWidth = Math.max(1, u * .75); g.strokeRect(x + u, y + u, w - 2 * u, h - 2 * u);
            g.fillStyle = '#fff'; g.font = `bold ${Math.round(h * .42)}px monospace`; g.textAlign = 'center'; g.textBaseline = 'middle';
            g.fillText(itemInitials(id), x + w / 2, y + h / 2 + u);
        }
        if (marked) { g.fillStyle = '#5b9eff'; g.fillRect(x + w - 4 * u, y + u, 3 * u, 3 * u); }
        g.restore();
    }
    function renderItemDefs() {
        if (!$('itemDefList')) return;
        $('itemDefCount').textContent = itemDefs.length;
        $('itemDefList').replaceChildren();
        itemDefs.forEach(def => {
            const cv = el('canvas', { width: 28, height: 28 });
            drawDefIcon(cv.getContext('2d'), def, 2, 2, 24, 24);
            $('itemDefList').append(el('div', { class: 'gallery-item' + (currentBrushRaw === def.char && !buttonTool && selectedLabel < 0 ? ' active' : ''), title: def.itemId + ' — brush ' + def.char, onclick: () => selectItemCell(def.char) },
                cv, el('div', { class: 'char-label', text: def.char })));
        });
    }
    function selectItemCell(char) {
        selectBrush(char);
        render();
    }
    function addItemDef(raw) {
        openInsertGroup('insertComponentsGroup');
        const id = normItemId(raw);
        if (!id) { setStatus('Enter an item id such as minecraft:diamond_sword.'); return; }
        let def = itemDefs.find(d => d.itemId === id);
        if (!def) {
            const char = nextBrushChar();
            if (!char) { setStatus('No free brush characters left.'); return; }
            def = newItemDef(char, id); itemDefs.push(def);
        }
        selectItemCell(def.char); refresh(); setStatus('Item cell ready — click the grid to paint it. Set tooltip and click action in the Component tab.');
    }
    function renderItemCellForm() {
        const host = $('itemCellForm'); host.replaceChildren();
        const def = selectedItemDef();
        if (!def) return;
        const tipHost = el('div', { class: 'sub-form' }), actHost = el('div', { class: 'sub-form' }), iconHost = el('div', { class: 'sub-form' });
        const rebuildIcon = () => {
            if (def.iconMode === 'texture' && !customBrushes.some(b => b.char === def.brush)) { const b0 = customBrushes.find(c => c.type === 'texture'); if (b0) { def.brush = b0.char; def.width = b0.width || def.width; def.height = b0.height || def.height; } }
            iconHost.replaceChildren(fieldInput('Icon source', def, 'iconMode', { type: 'select', options: [['provider', 'IconProvider (icons.icon(id))'], ['glyph', 'Custom font glyph'], ['sprite', 'MiniMessage <sprite> tag'], ['texture', 'Custom texture brush']], onChange: () => { if (def.iconMode === 'texture' && def.hover.mode === 'vanilla') def.hover.mode = 'custom'; renderItemCellForm(); interactiveChanged(groupOf(def, 'iconMode')); } }));
            if (def.iconMode === 'texture') iconHost.append(fieldInput('Texture brush', def, 'brush', { type: 'select', options: customBrushes.filter(b => b.type === 'texture').map(b => [b.char, b.char + ' · ' + (b.filename || 'brush')]), onChange: () => { const b = customBrushes.find(c => c.char === def.brush); if (b) { def.width = b.width || def.width; def.height = b.height || def.height; } renderItemCellForm(); refresh(); } }));
            else if (def.iconMode === 'glyph') iconHost.append(fieldInput('Font key', def, 'font', { placeholder: 'dialo_gui:default' }), fieldInput('Glyph (character or U+E800)', def, 'glyph', { parse: v => v === '' ? '' : (parseGlyph(v.trim()) || undefined), event: 'change' }));
            else if (def.iconMode === 'sprite') iconHost.append(el('p', { class: 'hint', text: 'Exports a <sprite:"minecraft:items":"minecraft:item/…"> MiniMessage component, like GridBuilder.item(). Only works if your MiniMessage/client supports it.' }));
            else iconHost.append(el('p', { class: 'hint', text: 'Exports icons.icon("id") ?: Component.text("?") and sets measureWidth = { icons.advance(it) } on the icon layer. Item glyphs have a baked vertical shift, so keep the icon layer on the grid row pitch (see ICON_SHIFT in JeiDemoDialog).' }));
        };
        rebuildIcon();
        tooltipEditor(tipHost, def.hover, { allowVanilla: def.iconMode !== 'texture', allowId: def.iconMode !== 'texture', defaultName: () => def.iconMode === 'texture' ? 'Slot ' + def.char : prettyItem(def.itemId) });
        actionEditor(actHost, def.action, () => slug(itemShort(def.itemId)) + '_click');
        host.append(
            ...(def.iconMode === 'texture' ? [] : [el('div', { class: 'property-group-label', text: 'Identity' }), fieldInput('Item ID', def, 'itemId', { list: 'mcItemList', placeholder: 'minecraft:diamond_sword', event: 'change', parse: v => normItemId(v) || undefined, onChange: () => { renderItemCellForm(); interactiveChanged(groupOf(def, 'itemId')); } })]),
            el('div', { class: 'property-group-label', text: 'Appearance & layout' }), iconHost,
            el('div', { class: 'field-row' }, fieldInput('Icon W', def, 'width', { type: 'number', min: 1, max: 256 }), fieldInput('Icon H', def, 'height', { type: 'number', min: 1, max: 256 })),
            el('div', { class: 'property-group-label', text: 'Interaction' }), tipHost, actHost,
            el('div', { class: 'property-group-label', text: 'State variations' }), stateEditor(def), el('div', { class: 'divider' }),
            el('div', { class: 'field-row' },
                textButton('Duplicate', () => { const char = nextBrushChar(); if (!char) return setStatus('No free brush characters left.'); const copy = { ...clone(def), char }; itemDefs.push(copy); selectItemCell(char); refresh(); }),
                el('button', { class: 'action-btn danger-btn', text: 'Delete item cell', onclick: () => {
                        layers.forEach(l => l.grid.forEach(row => row.forEach((c, x) => { if (c === def.char) row[x] = ' '; })));
                        itemDefs = itemDefs.filter(d => d !== def); selectBrush('M'); refresh();
                    } })));
    }
    function renderButtonList() {
        if (!$('buttonList')) return;
        const all = [];
        layers.forEach((layer, li) => (layer.buttons || []).forEach(btn => all.push({ layer, li, btn })));
        $('buttonCount').textContent = all.length;
        $('buttonList').replaceChildren();
        all.forEach(({ layer, btn }) => $('buttonList').append(el('div', { class: 'custom-brush-item btn-row-item' + (btn === selectedButton ? ' active' : '') },
            el('span', { text: btn.name }), el('small', { text: layer.name }), actionButton('Select', () => selectButton(btn)))));
        $('buttonToolBtn').classList.toggle('tool-on', buttonTool);
        syncToolButtons();
    }
    function selectButton(btn) {
        activeTool = 'select'; syncToolButtons();
        selectedButton = btn; buttonTool = false; buttonDrag = null; isDrawing = false;
        selectedLabel = -1; labelMode = false; selectedItemBody = -1; itemBodyMode = false; creatingTexture = false;
        document.querySelectorAll('.brushes .brush-btn').forEach(b => b.classList.remove('active'));
        renderLabelsList(); renderItemsList(); renderItemDefs(); renderButtonList(); render(); showInspector('component');
    }
    function toggleButtonTool() {
        buttonTool = !buttonTool;
        activeTool = buttonTool ? 'button' : 'select'; syncToolButtons(); buttonDrag = null; isDrawing = false;
        if (buttonTool) {
            selectedLabel = -1; labelMode = false; selectedItemBody = -1; itemBodyMode = false; creatingTexture = false; selectedButton = null;
            document.querySelectorAll('.brushes .brush-btn').forEach(b => b.classList.remove('active'));
            showInspector('component'); setStatus('Button tool: drag over cells on the active layer.');
        }
        renderLabelsList(); renderItemsList(); renderItemDefs(); renderButtonList(); render();
    }
    function deleteSelectedButton() {
        const btn = getSelectedButton(), layer = btn && layerOfButton(btn);
        if (!layer) return;
        layer.buttons.splice(layer.buttons.indexOf(btn), 1);
        selectedButton = null; builtForms.button = null; refresh();
    }
    function renderButtonForm() {
        const host = $('buttonForm'); host.replaceChildren();
        const btn = getSelectedButton(), layer = btn && layerOfButton(btn);
        $('buttonToolHint').hidden = Boolean(btn);
        if (!btn) return;
        const tipHost = el('div', { class: 'sub-form' }), actHost = el('div', { class: 'sub-form' });
        tooltipEditor(tipHost, btn.hover, { allowVanilla: false, allowId: false, defaultName: () => btn.name });
        actionEditor(actHost, btn.action, () => slug(btn.name));
        const maxCols = layerFittedCols(layer), maxRows = layerFittedRows(layer);
        host.append(el('div', { class: 'property-group-label', text: 'Layout' }), fieldInput('Name', btn, 'name', {}), el('p', { class: 'hint', text: 'Layer: ' + layer.name }),
            el('div', { class: 'field-row' }, fieldInput('X (cells)', btn, 'x', { type: 'number', min: 0, max: maxCols - 1 }), fieldInput('Y (cells)', btn, 'y', { type: 'number', min: 0, max: maxRows - 1 })),
            el('div', { class: 'field-row' }, fieldInput('Width', btn, 'w', { type: 'number', min: 1, max: maxCols }), fieldInput('Height', btn, 'h', { type: 'number', min: 1, max: maxRows })),
            el('div', { class: 'property-group-label', text: 'Interaction' }), tipHost, actHost,
            el('div', { class: 'property-group-label', text: 'State variations' }), stateEditor(btn), el('div', { class: 'divider' }),
            el('button', { class: 'action-btn danger-btn', text: 'Delete button', onclick: deleteSelectedButton }));
    }
    function renderLabelInteractive() {
        const host = $('labelInteractive'); host.replaceChildren();
        const label = labels[selectedLabel];
        if (!label) return;
        const it = (label.interactive = label.interactive || normInteractive(null));
        const tipHost = el('div', { class: 'sub-form' }), actHost = el('div', { class: 'sub-form' });
        const rebuild = () => { host.replaceChildren(); renderLabelInteractive(); };
        tooltipEditor(tipHost, it.hover, { allowVanilla: false, allowId: false, defaultName: () => label.text });
        actionEditor(actHost, it.action, () => slug(label.text));
        host.append(fieldInput('Interactive label (hover / click)', it, 'enabled', { type: 'checkbox', onChange: () => { rebuild(); interactiveChanged(groupOf(it, 'enabled')); } }));
        if (it.enabled) host.append(tipHost, actHost, el('p', { class: 'hint', text: 'Tip: for a textured button, draw the tiles under the label and mark them with the Buttons tool.' }));
    }
    let builtForms = { def: null, button: null, label: null };
    function syncInteractiveForms() {
        const def = selectedItemDef(), btn = getSelectedButton(), label = labels[selectedLabel] || null;
        if (builtForms.def !== def) { builtForms.def = def; renderItemCellForm(); }
        if (builtForms.button !== btn) { builtForms.button = btn; renderButtonForm(); }
        if (builtForms.label !== label) { builtForms.label = label; renderLabelInteractive(); }
    }
