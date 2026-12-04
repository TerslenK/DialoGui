    // ===== Shared labels + free-positioned images =====
    $('labelShared').onchange = e => {
        const L = labels[selectedLabel]; if (!L) return;
        if (e.target.checked) {
            L.shared = L.shared || 'k' + newScreenId(); stashActive();
            screens.forEach((s, i) => { if (i !== activeScreen && s.data && !s.data.labels.some(x => x.shared === L.shared)) s.data.labels.push(clone(L)); });
        } else delete L.shared;
        updateOutput();
    };
    $('addImageBtn').onclick = () => { openInsertGroup('insertWidgetsGroup'); $('imageFile').click(); };
    $('imageFile').onchange = e => {
        const f = e.target.files[0]; e.target.value = ''; if (!f) return;
        const fr = new FileReader();
        fr.onload = () => {
            const img = new Image();
            img.onload = () => {
                if (!validTextureSize(img.width) || !validTextureSize(img.height)) return setStatus('Image dimensions must be between 1 and 8192 pixels.');
                const char = nextBrushChar(); if (!char) return setStatus('No brush IDs available.'); addBrushObj(char, 'texture', fr.result, f.name, 'dialo_gui:default', '', { width: img.width, height: img.height });
                const grid = createEmptyGrid(gridWidth, gridHeight).map(r => r.slice()); grid[0][0] = char;
                layers.push({ name: 'Image: ' + f.name.replace(/\.[^.]+$/, '').slice(0, 24), image: true, visible: true, locked: false, buttons: [], grid, cellW: 18, cellH: 18, renderW: img.width, renderH: img.height, offsetX: 0, offsetY: 0 });
                currentLayerIndex = layers.length - 1; updateLayerDropdown(); updateLayerInputs(); refresh(); updateOutput();
            };
            img.src = fr.result;
        };
        fr.readAsDataURL(f);
    };
    let imgDrag = null;
    let buttonMoveDrag = null;
    canvas.parentElement.addEventListener('mousedown', e => {
        const L = layers[currentLayerIndex];
        if (previewMode || activeTool !== 'move' || e.button !== 0 || !(L?.image || L?.bar || L?.row) || L.locked) return;
        const p = canvasPoint(e), bw = L.bar ? (L.bar.segments - 1) * L.cellW + L.renderW : L.row ? (L.row.count - 1) * L.cellW + L.renderW : L.renderW;
        if (p.x < L.offsetX || p.y < L.offsetY || p.x > L.offsetX + bw || p.y > L.offsetY + L.renderH) return;
        imgDrag = { startClientX: e.clientX, startClientY: e.clientY, originalX: L.offsetX, originalY: L.offsetY, boxRelX: 0, boxRelY: 0, boxW: bw, boxH: L.renderH, zoom: viewZoom || 1 };
        canvas.classList.add('dragging');
        e.stopPropagation(); e.preventDefault();
    }, true);
    function moveImageLayer(e) {
        if (!imgDrag) return;
        const L = layers[currentLayerIndex];
        if (!L) { imgDrag = null; canvas.classList.remove('dragging'); return; }
        // Use the original layer offset plus pointer delta in CSS pixels. canvasOriginX/Y
        // changes during updateCanvasSize(), so recomputing from canvasPoint(e) on every
        // move feeds the changing origin back into the drag and can make the layer drift.
        const zoom = Math.max(0.5, Number(imgDrag.zoom) || Number(viewZoom) || 1);
        let dx = (e.clientX - imgDrag.startClientX) / zoom;
        let dy = (e.clientY - imgDrag.startClientY) / zoom;
        if (e.shiftKey) {
            if (Math.abs(dx) >= Math.abs(dy)) dy = 0;
            else dx = 0;
        }
        let x = imgDrag.originalX + dx;
        let y = imgDrag.originalY + dy;
        if (isSnapEnabled()) {
            const snapW = Math.max(1, L.cellW || 1), snapH = Math.max(1, L.cellH || 1);
            x = Math.round(x / snapW) * snapW;
            y = Math.round(y / snapH) * snapH;
        }
        const boxRelX = Number(imgDrag.boxRelX) || 0;
        const boxRelY = Number(imgDrag.boxRelY) || 0;
        const w = Number(imgDrag.boxW) || (L.bar ? (L.bar.segments - 1) * L.cellW + L.renderW : L.row ? (L.row.count - 1) * L.cellW + L.renderW : L.renderW);
        const h = Number(imgDrag.boxH) || L.renderH;
        const rulerSnap = snapBoxToRulerMidpoint(x + boxRelX, y + boxRelY, w, h);
        if (rulerSnap.snappedX) x = rulerSnap.x - boxRelX;
        if (rulerSnap.snappedY) y = rulerSnap.y - boxRelY;
        if (!e.altKey && !isSnapEnabled() && (layers.indexOf(L) > 0 || L.image || L.bar || L.row) && typeof alignmentReferenceRect === 'function') {
            const ref = alignmentReferenceRect();
            const tol = 2.5;
            if (!rulerSnap.snappedX) {
                const bx = x + boxRelX;
                if (Math.abs((bx + w / 2) - (ref.x + ref.w / 2)) <= tol) x = (ref.x + (ref.w - w) / 2) - boxRelX;
                else if (Math.abs(bx - ref.x) <= tol) x = ref.x - boxRelX;
                else if (Math.abs((bx + w) - (ref.x + ref.w)) <= tol) x = (ref.x + ref.w - w) - boxRelX;
            }
            if (!rulerSnap.snappedY) {
                const by = y + boxRelY;
                if (Math.abs((by + h / 2) - (ref.y + ref.h / 2)) <= tol) y = (ref.y + (ref.h - h) / 2) - boxRelY;
                else if (Math.abs(by - ref.y) <= tol) y = ref.y - boxRelY;
                else if (Math.abs((by + h) - (ref.y + ref.h)) <= tol) y = (ref.y + ref.h - h) - boxRelY;
            }
        }
        // Offset inputs and canvas geometry support negative positions. Do not clamp
        // here: clamping made dragged layers jump to (0, 0) and prevented ruler
        // midpoint alignment when the intended position was left/above the origin.
        L.offsetX = Math.round(x);
        L.offsetY = Math.round(y);
        updateCanvasSize(); updateLayerInputs(); render();
    }
    window.addEventListener('mousemove', moveImageLayer);
    window.addEventListener('mouseup', () => { if (imgDrag) { imgDrag = null; canvas.classList.remove('dragging'); updateCanvasSize(); updateOutput(); recordHistory(); } });

    // ===== Bar widget (segmented value/max bar on a layer) =====
    const brushChar = c => (c && customBrushes.some(b => b.char === c)) ? c : ' ';
    function barGrid(b, w, h) {
        const g = createEmptyGrid(w, h), n = Math.max(0, Math.min(b.segments, w));
        const f = b.max > 0 ? Math.round(Math.max(0, Math.min(b.value, b.max)) / b.max * n) : 0;
        for (let i = 0; i < n; i++) g[0][i] = brushChar(i < f ? b.filled : b.empty);
        return g;
    }
    function applyBar(L) {
        const b = L.bar, fb = customBrushes.find(x => x.char === b.filled), eb = customBrushes.find(x => x.char === b.empty);
        const w = Math.max(fb?.width || 0, eb?.width || 0) || 7, h = Math.max(fb?.height || 0, eb?.height || 0) || 5;
        b.segments = Math.max(1, Math.min(Math.round(Number(b.segments)) || 1, gridWidth));
        b.max = Math.max(1, Number(b.max) || 1); b.value = Math.max(0, Math.min(Number(b.value) || 0, b.max));
        b.spacing = Math.max(1, Math.min(Math.round(Number(b.spacing)) || w + 1, 100));
        L.cellW = b.spacing; L.cellH = Math.min(h, 100); L.renderW = w; L.renderH = h;
        L.grid = barGrid(b, gridWidth, gridHeight);
    }
    function updateBarPanel() {
        const L = layers[currentLayerIndex], p = $('barPanel'); p.hidden = !L?.bar; if (!L?.bar) return;
        for (const [id, key] of [['barFilled', 'filled'], ['barEmpty', 'empty']]) {
            const sel = $(id); sel.replaceChildren();
            customBrushes.filter(b => b.type === 'texture').forEach(b => { const o = document.createElement('option'); o.value = b.char; o.textContent = b.char + ' · ' + (b.filename || 'brush'); sel.append(o); });
            sel.value = L.bar[key]; sel.disabled = !!L.locked;
        }
        for (const k of ['value', 'max', 'segments', 'spacing']) { const i = $('bar' + k[0].toUpperCase() + k.slice(1)); i.value = L.bar[k]; i.disabled = !!L.locked; }
        $('barSegments').max = gridWidth;
    }
    const _updateLayerInputs2 = updateLayerInputs;
    updateLayerInputs = function () { _updateLayerInputs2(); updateBarPanel(); };
    const barEdit = (key, conv) => e => {
        const L = layers[currentLayerIndex]; if (!L?.bar || L.locked) return;
        L.bar[key] = conv(e.target.value); applyBar(L); updateLayerInputs(); render(); updateOutput();
    };
    [['barFilled', 'filled', String], ['barEmpty', 'empty', String], ['barValue', 'value', Number], ['barMax', 'max', Number], ['barSegments', 'segments', Number], ['barSpacing', 'spacing', Number]]
        .forEach(([id, key, conv]) => $(id).addEventListener('change', barEdit(key, conv)));
    $('addBarBtn').onclick = () => {
        const mk = (name, fill, edge, hi) => {
            const ex = customBrushes.find(x => x.filename === name); if (ex) return ex.char;
            const char = nextBrushChar(); if (!char) return '';
            const c = document.createElement('canvas'); c.width = 7; c.height = 5; const g = c.getContext('2d');
            g.fillStyle = edge; g.fillRect(0, 0, 7, 5); g.fillStyle = fill; g.fillRect(1, 1, 5, 3); g.fillStyle = hi; g.fillRect(1, 1, 5, 1);
            addBrushObj(char, 'texture', c.toDataURL('image/png'), name, 'dialo_gui:default', '', { width: 7, height: 5 }); return char;
        };
        const filled = mk('bar_filled.png', '#55cc55', '#1b1b1b', '#9dff9d'), empty = mk('bar_empty.png', '#4a4a4a', '#1b1b1b', '#5c5c5c');
        if (!filled || !empty) return setStatus('No brush IDs available.');
        const L = { name: 'Bar', bar: { filled, empty, segments: Math.min(10, gridWidth), value: 7, max: 10, spacing: 8 }, visible: true, locked: false, buttons: [], grid: [], cellW: 8, cellH: 5, renderW: 7, renderH: 5, offsetX: 0, offsetY: 0 };
        applyBar(L); layers.push(L); currentLayerIndex = layers.length - 1;
        updateLayerDropdown(); updateLayerInputs(); refresh(); updateOutput(); showInspector('grid');
    };

    // ===== Texture icon cells + slot rows =====
    function drawDefIcon(g, def, x, y, w, h, marked = false) {
        if (def.iconMode !== 'texture') return drawItemPlaceholder(g, def.itemId, x, y, w, h, marked);
        const b = customBrushes.find(c => c.char === def.brush);
        if (b?.imageObj) g.drawImage(b.imageObj, x, y, w, h);
        else { g.save(); g.fillStyle = 'rgba(255,0,255,.3)'; g.fillRect(x, y, w, h); g.strokeStyle = '#f0f'; g.strokeRect(x, y, w, h); g.restore(); }
        if (marked) { const u = Math.max(1, w / 16); g.fillStyle = '#5b9eff'; g.fillRect(x + w - 4 * u, y + u, 3 * u, 3 * u); }
    }
    const texDef = (char, b, name) => ({ ...newItemDef(char, 'minecraft:stone'), iconMode: 'texture', brush: b.char, width: b.width || 16, height: b.height || 16,
        hover: { ...newHover('custom', name), showId: false }, action: newAction('none', '') });
    $('addIconCellBtn').onclick = () => {
        const b = customBrushes.find(c => c.char === currentBrushRaw && c.type === 'texture') || customBrushes.find(c => c.type === 'texture');
        if (!b) return setStatus('Add a texture brush first (drop an image onto the editor).');
        const char = nextBrushChar(); if (!char) return setStatus('No free brush characters left.');
        itemDefs.push(texDef(char, b, 'Icon ' + char)); selectItemCell(char); refresh();
        setStatus('Icon cell ready: paint it on a layer, then set tooltip and click action in the Component tab.');
    };
    function rowGeometry(L) {
        const r = L.row, d = itemDefs.find(x => x.char === r.slots[0]);
        L.cellW = r.spacing; L.renderW = d?.width || 16; L.renderH = d?.height || 16; L.cellH = Math.min(globalRowHeight, 100);
        const sib = layers.find(l => l.rowFrame === r.id);
        if (sib) {
            const fb = customBrushes.find(b => b.char === r.frame);
            Object.assign(sib, { offsetX: L.offsetX, offsetY: L.offsetY, cellW: L.cellW, cellH: L.cellH, visible: L.visible, locked: L.locked, renderW: fb?.width || L.renderW, renderH: fb?.height || L.renderH });
        }
    }
    function dropDefChar(c) {
        itemDefs = itemDefs.filter(d => d.char !== c);
        layers.forEach(l => l.grid.forEach(row => row.forEach((v, x) => { if (v === c) row[x] = ' '; })));
    }
    function applyRow(L) {
        const r = L.row;
        r.count = Math.max(1, Math.min(Math.round(Number(r.count)) || 1, gridWidth));
        r.spacing = Math.max(1, Math.min(Math.round(Number(r.spacing)) || 20, 100));
        r.slots = r.slots.filter(c => itemDefs.some(d => d.char === c));
        while (r.slots.length > r.count) dropDefChar(r.slots.pop());
        while (r.slots.length < r.count) {
            const base = itemDefs.find(d => d.char === r.slots[r.slots.length - 1]), char = nextBrushChar();
            if (!char) { r.count = r.slots.length; setStatus('No free brush characters left.'); break; }
            const b = customBrushes.find(c => c.char === (base?.brush || r.icon)) || customBrushes.find(c => c.type === 'texture') || { char: '' };
            itemDefs.push(texDef(char, b, 'Slot ' + (r.slots.length + 1))); r.slots.push(char);
        }
        r.selected = Math.max(0, Math.min(Math.round(Number(r.selected)) || 0, r.count));
        L.grid = createEmptyGrid(gridWidth, gridHeight); r.slots.forEach((c, i) => { L.grid[0][i] = c; });
        let sib = layers.find(l => l.rowFrame === r.id);
        const want = r.frame && customBrushes.some(b => b.char === r.frame) && r.selected > 0;
        if (!want && sib) layers.splice(layers.indexOf(sib), 1);
        else if (want) {
            if (!sib) { sib = { name: L.name + ' selection', rowFrame: r.id, visible: true, locked: false, buttons: [], grid: [], cellW: 18, cellH: 18, renderW: 16, renderH: 16, offsetX: 0, offsetY: 0 }; layers.splice(layers.indexOf(L) + 1, 0, sib); }
            sib.grid = createEmptyGrid(gridWidth, gridHeight); sib.grid[0][r.selected - 1] = r.frame;
        }
        rowGeometry(L);
    }
    function syncRows() {
        if (!Array.isArray(layers)) return;
        for (let i = layers.length - 1; i >= 0; i--) {
            if (layers[i].rowFrame && !layers.some(x => x.row?.id === layers[i].rowFrame)) { layers.splice(i, 1); if (currentLayerIndex >= i && currentLayerIndex > 0) currentLayerIndex--; try { renderLayerList(); } catch (e) {} }
        }
        layers.forEach(l => { if (l.row) rowGeometry(l); });
    }
    const _render = render;
    render = function () { syncRows(); _render(); };
    function updateRowPanel() {
        const L = layers[currentLayerIndex], p = $('rowPanel'); p.hidden = !L?.row; if (!L?.row) return;
        const r = L.row, lock = !!L.locked;
        $('rowCount').value = r.count; $('rowCount').max = gridWidth; $('rowSpacing').value = r.spacing; $('rowSelected').value = r.selected; $('rowSelected').max = r.count;
        for (const id of ['rowCount', 'rowSpacing', 'rowSelected', 'rowFrame']) $(id).disabled = lock;
        const fs = $('rowFrame'); fs.replaceChildren();
        const none = document.createElement('option'); none.value = ''; none.textContent = '(none)'; fs.append(none);
        customBrushes.filter(b => b.type === 'texture').forEach(b => { const o = document.createElement('option'); o.value = b.char; o.textContent = b.char + ' · ' + (b.filename || 'brush'); fs.append(o); });
        fs.value = r.frame || '';
        const chips = $('rowChips'); chips.replaceChildren();
        r.slots.forEach((c, i) => { const b = document.createElement('button'); b.textContent = String(i + 1); b.title = 'Edit slot ' + (i + 1); b.onclick = () => selectItemCell(c); chips.append(b); });
    }
    const _updateLayerInputs3 = updateLayerInputs;
    updateLayerInputs = function () { _updateLayerInputs3(); updateRowPanel(); };
    const rowEdit = (key, conv) => e => {
        const L = layers[currentLayerIndex]; if (!L?.row || L.locked) return;
        L.row[key] = conv(e.target.value); applyRow(L); currentLayerIndex = layers.indexOf(L);
        updateLayerDropdown(); updateLayerInputs(); refresh();
    };
    [['rowCount', 'count', Number], ['rowSpacing', 'spacing', Number], ['rowSelected', 'selected', Number], ['rowFrame', 'frame', String]]
        .forEach(([id, key, conv]) => $(id).addEventListener('change', rowEdit(key, conv)));
    $('addRowBtn').onclick = () => {
        const mk = (name, w, h, draw) => {
            let b = customBrushes.find(x => x.filename === name); if (b) return b;
            const char = nextBrushChar(); if (!char) return null;
            const c = document.createElement('canvas'); c.width = w; c.height = h; draw(c.getContext('2d'));
            addBrushObj(char, 'texture', c.toDataURL('image/png'), name, 'dialo_gui:default', '', { width: w, height: h });
            return customBrushes.find(x => x.char === char);
        };
        const icon = mk('slot_icon.png', 16, 16, g => { g.fillStyle = '#1b1b1b'; g.fillRect(0, 0, 16, 16); g.fillStyle = '#5a6068'; g.fillRect(1, 1, 14, 14); g.fillStyle = '#7c848d'; g.fillRect(1, 1, 14, 2); });
        const frame = mk('slot_frame.png', 20, 20, g => { g.strokeStyle = '#ffd24a'; g.lineWidth = 2; g.strokeRect(1, 1, 18, 18); });
        if (!icon || !frame) return setStatus('No brush IDs available.');
        const L = { name: 'Slot row', row: { id: 'r' + newScreenId(), count: Math.min(5, gridWidth), spacing: 20, selected: 1, frame: frame.char, icon: icon.char, slots: [] },
            visible: true, locked: false, buttons: [], grid: [], cellW: 20, cellH: 18, renderW: 16, renderH: 16, offsetX: 0, offsetY: 0 };
        layers.push(L); applyRow(L); currentLayerIndex = layers.indexOf(L);
        updateLayerDropdown(); updateLayerInputs(); refresh(); showInspector('grid');
    };

    // ===== Interactive states (normal / disabled / selected) for buttons and item/icon cells =====
    const STATE_TINT = { disabled: '#7f7f7f', selected: '#ffe48a' };
    const stateTint = o => (o && (o.state === 'disabled' || o.state === 'selected')) ? (o.tint || STATE_TINT[o.state]) : null;
    function stateHover(o, hover) {
        if (o?.state !== 'disabled' || !o.disabledNote?.trim() || hover.mode === 'vanilla') return hover;
        const h = clone(hover);
        if (h.mode === 'none') { h.mode = 'custom'; h.name = o.name || 'Disabled'; h.showId = false; }
        h.lore = [...(h.lore || []), { text: o.disabledNote.trim(), color: '#ff5555' }];
        return h;
    }
    function stateEditor(obj) {
        const host = el('div', { class: 'sub-form' });
        obj.state = obj.state || 'normal';
        const build = () => {
            host.replaceChildren(fieldInput('State', obj, 'state', { type: 'select', options: [['normal', 'Normal'], ['disabled', 'Disabled (no click, tinted)'], ['selected', 'Selected (tinted)']],
                onChange: () => { obj.tint = STATE_TINT[obj.state] || ''; build(); interactiveChanged(); } }));
            if (obj.state !== 'normal') {
                host.append(fieldInput('Tint', obj, 'tint', { type: 'color' }));
                if (obj.state === 'disabled') host.append(fieldInput('Disabled note (extra tooltip line)', obj, 'disabledNote', { placeholder: 'e.g. Requires level 5' }));
                host.append(el('p', { class: 'hint', text: 'Dialogs cannot change look on hover, so a state is static: set it per screen. Export tints the glyphs with .color(...); the editor preview tint is approximate.' }));
            }
        };
        build(); return host;
    }
    function drawStateTints(g, scale) {
        const tintRect = (color, x, y, w, h) => { g.save(); g.globalCompositeOperation = 'source-atop'; g.globalAlpha = .5; g.fillStyle = color; g.fillRect(x * scale, y * scale, w * scale, h * scale); g.restore(); };
        layers.forEach(layer => {
            if (!layer.visible) return;
            (layer.buttons || []).forEach(btn => { const t = stateTint(btn); if (t) tintRect(t, layer.offsetX + btn.x * layer.cellW, layer.offsetY + btn.y * layer.cellH, btn.w * layer.cellW, btn.h * layer.cellH); });
            layer.grid.forEach((row, y) => row.forEach((c, x) => {
                const def = c !== ' ' && itemDefs.find(d => d.char === c), t = stateTint(def); if (!t) return;
                tintRect(t, layer.offsetX + x * layer.cellW + (layer.cellW - def.width) / 2, layer.offsetY + y * layer.cellH + (layer.cellH - def.height) / 2, def.width, def.height);
            }));
        });
    }
