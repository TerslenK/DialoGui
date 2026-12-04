    function labelGlyph(char) {
        const data = MINECRAFT_FONT[char];
        if (!data) return { char, width: 6, advance: 7, top: 0, height: 8 };
        const [advance, top, ...rows] = data;
        return { rows, width: Math.max(0, advance - 1), advance, top, height: rows.length };
    }
    // Rich text: "\n" = new line, [#rrggbb]colored[/] runs, optional word wrap (label.maxW, GUI px) and align.
    // Colored runs are baked into the exported glyph image, so the text component is tinted white.
    const hasRichColors = label => /\[#[0-9a-fA-F]{6}\]/.test(label.text);
    function labelRuns(label) {
        const out = [], stack = []; let color = null; const t = label.text;
        for (let i = 0; i < t.length;) {
            const m = /^\[(#[0-9a-fA-F]{6})\]/.exec(t.slice(i, i + 9));
            if (m) { stack.push(color); color = m[1]; i += 9; continue; }
            if (t.startsWith('[/]', i)) { color = stack.pop() || null; i += 3; continue; }
            const ch = String.fromCodePoint(t.codePointAt(i)); out.push({ ch, color }); i += ch.length;
        }
        return out;
    }
    function labelLayout(label) {
        const maxN = label.maxW ? label.maxW * 8 / label.size : 0, lines = [[]]; let w = 0;
        for (const r of labelRuns(label)) {
            if (r.ch === '\n') { lines.push([]); w = 0; continue; }
            const g = labelGlyph(r.ch); let cur = lines[lines.length - 1];
            if (maxN && r.ch !== ' ' && cur.length && w + g.advance > maxN) {
                let k = cur.length; while (k > 0 && cur[k - 1].ch !== ' ') k--;
                const carry = k > 0 ? cur.splice(k) : [];
                while (cur.length && cur[cur.length - 1].ch === ' ') cur.pop();
                lines.push(carry); cur = carry; w = carry.reduce((a, x) => a + x.g.advance, 0);
            }
            cur.push({ ch: r.ch, color: r.color, g }); w += g.advance;
        }
        const lineW = l => l.reduce((a, x) => a + x.g.advance, 0), all = lines.flat().map(x => x.g);
        const width = Math.max(1, Math.ceil(maxN), ...lines.map(lineW));
        const top = Math.min(0, ...all.map(g => g.top)), bottom = Math.max(8, ...all.map(g => g.top + g.height)), placed = [];
        lines.forEach((l, li) => {
            let x = label.align === 'center' ? Math.floor((width - lineW(l)) / 2) : label.align === 'right' ? width - lineW(l) : 0;
            l.forEach(it => { placed.push({ g: it.g, x, line: li, color: it.color }); x += it.g.advance; });
        });
        return { glyphs: all, placed, top, width, height: bottom - top + (lines.length - 1) * 9 };
    }
    function labelBounds(label) {
        const layout = labelLayout(label);
        return { width: Math.ceil(layout.width * label.size / 8), height: Math.ceil(layout.height * label.size / 8) };
    }
    function labelRasterScale(label) {
        // Smallest texture resolution that represents size / 8 exactly.
        // E.g. size 10 uses 4 texture pixels per GUI pixel, so every source
        // glyph pixel is a uniform 5 × 5 block rather than a rounded 1 or 2.
        let a = label.size, b = 8;
        while (b) [a, b] = [b, a % b];
        return 8 / a;
    }
    function validLabel(label) {
        return label && typeof label.text === 'string' && label.text.trim().length > 0 && label.text.length <= 400 && (label.maxW == null || (Number.isInteger(label.maxW) && label.maxW >= 0 && label.maxW <= 1000)) && (label.align == null || ['left', 'center', 'right'].includes(label.align))
            && Number.isInteger(label.x) && label.x >= 0 && label.x <= 1000
            && Number.isInteger(label.y) && label.y >= 0 && label.y <= 4000
            && Number.isInteger(label.size) && label.size >= 4 && label.size <= 72
            && /^#[0-9a-f]{6}$/i.test(label.color) && label.x + labelBounds(label).width <= 1016;
    }
    const labelBitmapCache = new Map();
    function labelBitmap(label, forceWhite = false) {
        const key = JSON.stringify([label.text, label.size, forceWhite ? "#ffffff" : label.color, label.maxW || 0, label.align || 'left']);
        if (labelBitmapCache.has(key)) return labelBitmapCache.get(key);
        const layout = labelLayout(label), glyphs = layout.glyphs;
        const natural = document.createElement('canvas');
        natural.width = layout.width; natural.height = layout.height;
        const pen = natural.getContext('2d'); pen.fillStyle = forceWhite ? '#ffffff' : label.color;
        pen.font = '8px monospace'; pen.textBaseline = 'top';
        layout.placed.forEach(({ g, x: cursor, line, color }) => {
            pen.fillStyle = forceWhite ? '#ffffff' : (color || label.color); const dy = line * 9 - layout.top;
            if (g.rows) g.rows.forEach((row, y) => { for (let x = 0; x < g.width; x++) if (row & (1 << x)) pen.fillRect(cursor + x, g.top + dy + y, 1, 1); });
            else pen.fillText(g.char, cursor, dy, g.width);
        });
        const result = document.createElement('canvas'), bounds = labelBounds(label);
        const resolution = labelRasterScale(label);
        result.width = bounds.width * resolution; result.height = bounds.height * resolution;
        const scaled = result.getContext('2d'); scaled.imageSmoothingEnabled = false;
        const scale = label.size / 8 * resolution;
        // Rounded bounds are transparent padding, never a stretch target.
        scaled.drawImage(natural, 0, 0, layout.width * scale, layout.height * scale);
        if (labelBitmapCache.size >= 256) labelBitmapCache.clear();
        labelBitmapCache.set(key, result);
        return result;
    }
    function labelAdvance(label) {
        const bitmap = labelBitmap(label), pixels = bitmap.getContext('2d').getImageData(0, 0, bitmap.width, bitmap.height).data;
        for (let x = bitmap.width - 1; x >= 0; x--) {
            for (let y = 0; y < bitmap.height; y++) if (pixels[(y * bitmap.width + x) * 4 + 3]) return Math.ceil((x + 1) / labelRasterScale(label)) + 1;
        }
        return 1;
    }

    function drawItemBodies(ctx, scale, preview) {
        itemBodies.forEach((ib, index) => {
            const w = 16 * scale;
            const h = 16 * scale;
            const x = ib.x * scale;
            const y = ib.y * scale;

            ctx.fillStyle = 'rgba(255, 170, 0, 0.4)';
            ctx.fillRect(x, y, w, h);
            ctx.strokeStyle = '#ffaa00';
            ctx.lineWidth = 1;
            ctx.strokeRect(x, y, w, h);

            if (!preview) {
                ctx.fillStyle = '#ffaa00';
                ctx.font = 'bold ' + (10 * scale) + 'px sans-serif';
                ctx.textAlign = 'center';
                ctx.textBaseline = 'middle';
                ctx.fillText('I', x + w/2, y + h/2 + (1 * scale));
            }

            if (index === selectedItemBody && !preview) {
                ctx.strokeStyle = '#5b9eff'; ctx.lineWidth = 2;
                ctx.strokeRect(x - 2, y - 2, w + 4, h + 4);

                if (itemBodyDrag && isSnapEnabled()) {
                    ctx.strokeStyle = '#5b9eff77'; ctx.setLineDash([4, 4]);
                    ctx.lineWidth = 1;
                    ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(1000 * scale, y); ctx.stroke();
                    ctx.beginPath(); ctx.moveTo(x, 0); ctx.lineTo(x, 1000 * scale); ctx.stroke();
                    ctx.setLineDash([]);
                }
            }
        });
    }

    function drawLabels(ctx, scale, preview) {
        labels.forEach((label, index) => {
            const bounds = labelBounds(label);
            // Filter only at the final preview resolution, preserving fractional
            // pixel coverage instead of magnifying a pre-rounded low-res image.
            ctx.imageSmoothingEnabled = labelRasterScale(label) > 1;
            ctx.imageSmoothingQuality = 'high';
            ctx.drawImage(labelBitmap(label), label.x * scale, label.y * scale, bounds.width * scale, bounds.height * scale);
            ctx.imageSmoothingEnabled = false;
            if (index === selectedLabel && !preview) {
                ctx.strokeStyle = '#5b9eff'; ctx.lineWidth = 1;
                ctx.strokeRect(label.x * scale - 2, label.y * scale - 2, bounds.width * scale + 4, bounds.height * scale + 4);
                ctx.fillStyle = '#5b9eff';
                ctx.fillRect((label.x + bounds.width) * scale - 4, (label.y + bounds.height) * scale - 4, 8, 8);

                if (labelDrag && isSnapEnabled()) {
                    ctx.strokeStyle = '#5b9eff77'; ctx.setLineDash([4, 4]);
                    ctx.beginPath(); ctx.moveTo(0, label.y * scale); ctx.lineTo(target.width, label.y * scale); ctx.stroke();
                    ctx.beginPath(); ctx.moveTo(label.x * scale, 0); ctx.lineTo(label.x * scale, target.height); ctx.stroke();
                    ctx.setLineDash([]);
                }
            }
        });
    }

    function renderItemsList() {
        $('itemCount').textContent = itemBodies.length;
        $('itemsList').replaceChildren();
        itemBodies.forEach((ib, index) => {
            const row = document.createElement('div'); row.className = 'custom-brush-item' + (index === selectedItemBody ? ' active' : '');
            const text = document.createElement('span'); text.textContent = ib.material;
            const actionButton = (label, onClick) => { const btn = document.createElement('button'); btn.className = 'action-btn'; btn.textContent = label; btn.onclick = onClick; return btn; };
            row.append(text, actionButton('Select', () => selectItemBody(index)));
            $('itemsList').append(row);
        });
        $('itemBodyProperties').hidden = selectedItemBody < 0;
        $('itemBodyEmpty').hidden = selectedItemBody >= 0;
        const ib = itemBodies[selectedItemBody];
        if (ib) {
            $('itemMaterial').value = ib.material; $('itemX').value = ib.x; $('itemY').value = ib.y;
        }
    }
    function selectItemBody(index, options = {}) {
        if (!options.keepTool) { activeTool = 'move'; syncToolButtons(); }
        selectedItemBody = index; itemBodyMode = true; isDrawing = false; buttonTool = false; selectedButton = null;
        document.querySelectorAll('.brushes .brush-btn').forEach(button => button.classList.remove('active'));
        renderItemsList(); render();
        showInspector('component');
    }
    function renderLabelsList() {
        $('labelCount').textContent = labels.length;
        $('labelsEmpty').hidden = labels.length > 0;
        $('labelEmpty').hidden = selectedLabel >= 0;
        $('labelsList').replaceChildren();
        labels.forEach((label, index) => {
            const row = document.createElement('div'); row.className = 'custom-brush-item' + (index === selectedLabel ? ' active' : '');
            const text = document.createElement('span'); text.textContent = label.text;
            row.append(text, actionButton('Select', () => selectLabel(index)));
            $('labelsList').append(row);
        });
        $('labelProperties').hidden = selectedLabel < 0;
        $('exportLabelsBtn').hidden = $('labelAssetsHint').hidden = labels.length === 0;
        const label = labels[selectedLabel];
        if (label) {
            $('labelText').value = label.text; $('labelX').value = label.x; $('labelY').value = label.y;
            $('labelSize').value = label.size; $('labelColor').value = label.color;
            $('labelMaxW').value = label.maxW || 0; $('labelAlign').value = label.align || 'left'; $('labelShared').checked = !!label.shared;
        }
    }
    function selectLabel(index, options = {}) {
        if (!options.keepTool) { activeTool = 'text'; syncToolButtons(); }
        selectedLabel = index; labelMode = true; isDrawing = false; buttonTool = false; selectedButton = null;
        document.querySelectorAll('.brushes .brush-btn').forEach(button => button.classList.remove('active'));
        renderLabelsList(); render();
        showInspector('component');
    }
    function isSnapEnabled() {
        return Boolean($('globalSnapToggle')?.checked || $('snapToggle')?.checked);
    }
    function canvasPoint(e) {
        const rect = canvas.getBoundingClientRect();
        const style = window.getComputedStyle?.(canvas);
        const left = style ? parseFloat(style.borderLeftWidth) : canvas.clientLeft;
        const top = style ? parseFloat(style.borderTopWidth) : canvas.clientTop;
        const right = style ? parseFloat(style.borderRightWidth) : canvas.clientLeft;
        const bottom = style ? parseFloat(style.borderBottomWidth) : canvas.clientTop;
        // DOMRect preserves fractional CSS pixels; clientWidth/Height round them.
        const width = rect.width ? rect.width - left - right : canvas.clientWidth;
        const height = rect.height ? rect.height - top - bottom : canvas.clientHeight;
        return { x: (e.clientX - rect.left - left) * canvas.width / width / displayScale + canvasOriginX,
            y: (e.clientY - rect.top - top) * canvas.height / height / displayScale + canvasOriginY };
    }
    function startItemDrag(e) {
        const point = canvasPoint(e);
        let target = -1;
        for (let i = itemBodies.length - 1; i >= 0; i--) {
            const ib = itemBodies[i];
            if (point.x >= ib.x && point.x <= ib.x + 16 && point.y >= ib.y && point.y <= ib.y + 16) { target = i; break; }
        }
        if (target < 0) {
            if (itemBodyMode && selectedItemBody >= 0 && itemBodies[selectedItemBody]) {
                // Move the selected item body to the clicked location
                const ib = itemBodies[selectedItemBody];
                const snap = isSnapEnabled();
                const snapSize = snap && layers[currentLayerIndex] ? { w: layers[currentLayerIndex].cellW, h: layers[currentLayerIndex].cellH } : { w: 1, h: 1 };

                let targetX = point.x - 8;
                let targetY = point.y - 8;

                if (snap) {
                    targetX = Math.round(targetX / snapSize.w) * snapSize.w;
                    targetY = Math.round(targetY / snapSize.h) * snapSize.h;
                }

                ib.x = Math.max(0, targetX);
                ib.y = Math.max(0, targetY);

                const elX = document.getElementById('itemX');
                const elY = document.getElementById('itemY');
                if (elX) elX.value = ib.x;
                if (elY) elY.value = ib.y;

                itemBodyDrag = { index: selectedItemBody, start: point, original: { ...ib } };
                refresh();
                recordHistory();
                e.preventDefault();
                return true;
            }
            return false;
        }
        if (target >= 0) {
            if (activeTool === 'select') {
                selectItemBody(target, { keepTool: true }); e.preventDefault(); return true;
            }
            selectItemBody(target);
            itemBodyDrag = { index: target, start: point, original: { ...itemBodies[target] } };
            e.preventDefault(); return true;
        }
        return false;
    }
    function startLabelDrag(e) {
        const point = canvasPoint(e);
        const selected = labels[selectedLabel];
        const bounds = selected && labelBounds(selected);
        const handle = selected && Math.abs(point.x - selected.x - bounds.width) <= 4 && Math.abs(point.y - selected.y - bounds.height) <= 4;
        const index = handle ? selectedLabel : labels.findLastIndex(label => {
            const b = labelBounds(label);
            return point.x >= label.x && point.x <= label.x + b.width && point.y >= label.y && point.y <= label.y + b.height;
        });
        if (index < 0) { if (labelMode) { selectedLabel = -1; renderLabelsList(); render(); } return false; }
        if (activeTool === 'select') { selectLabel(index, { keepTool: true }); e.preventDefault(); return true; }
        selectLabel(index, { keepTool: true });
        labelDrag = { index, resize: Boolean(handle), start: point, original: { ...labels[index] } };
        e.preventDefault(); return true;
    }
    function moveItemDrag(e) {
        if (!itemBodyDrag) return;
        const point = canvasPoint(e), drag = itemBodyDrag, ib = itemBodies[drag.index];
        if (!ib) { itemBodyDrag = null; return; }
        const snap = isSnapEnabled();
        const snapSize = snap && layers[currentLayerIndex] ? { w: layers[currentLayerIndex].cellW, h: layers[currentLayerIndex].cellH } : { w: 1, h: 1 };
        let targetX = drag.original.x + point.x - drag.start.x;
        let targetY = drag.original.y + point.y - drag.start.y;
        if (snap) { targetX = Math.round(targetX / snapSize.w) * snapSize.w; targetY = Math.round(targetY / snapSize.h) * snapSize.h; }
        const rulerSnap = snapBoxToRulerMidpoint(targetX, targetY, 16, 16);
        targetX = rulerSnap.x; targetY = rulerSnap.y;
        ib.x = boundedInt(targetX, 0, 1000, ib.x);
        ib.y = boundedInt(targetY, 0, 4000, ib.y);
        renderItemsList(); render(); updateOutput();
    }
    function moveLabelDrag(e) {
        if (!labelDrag) return;
        const point = canvasPoint(e), drag = labelDrag, label = labels[drag.index];
        if (!label) { labelDrag = null; return; }
        const snap = isSnapEnabled();
        const snapSize = snap && layers[currentLayerIndex] ? { w: layers[currentLayerIndex].cellW, h: layers[currentLayerIndex].cellH } : { w: 1, h: 1 };
        if (drag.resize) {
            const bounds = labelBounds(drag.original);
            const factor = Math.max((point.x - drag.original.x) / bounds.width, (point.y - drag.original.y) / bounds.height);
            const candidate = { ...label, size: boundedInt(drag.original.size * factor, 4, 72, label.size) };
            if (validLabel(candidate)) label.size = candidate.size;
        } else {
            let targetX = drag.original.x + point.x - drag.start.x;
            let targetY = drag.original.y + point.y - drag.start.y;
            if (snap) {
                targetX = Math.round(targetX / snapSize.w) * snapSize.w;
                targetY = Math.round(targetY / snapSize.h) * snapSize.h;
            }
            const bounds = labelBounds(label);
            const rulerSnap = snapBoxToRulerMidpoint(targetX, targetY, bounds.width, bounds.height);
            targetX = rulerSnap.x; targetY = rulerSnap.y;
            label.x = boundedInt(Math.round(targetX), 0, Math.min(1000, 1016 - bounds.width), label.x);
            label.y = boundedInt(targetY, 0, 4000, label.y);
        }
        renderLabelsList(); render(); updateOutput();
    }
    function setupItemBodyEvents() {
        $('addItemBtn').onclick = () => {
            openInsertGroup('insertContentGroup');
            const ib = { material: 'DIAMOND_SWORD', x: 8, y: 8 };
            itemBodies.push(ib);
            selectItemBody(itemBodies.length - 1);
            updateCanvasSize(); refresh(); recordHistory();
        };
        $('deleteItemBtn').onclick = () => {
            itemBodies.splice(selectedItemBody, 1);
            selectedItemBody = -1; itemBodyDrag = null; itemBodyMode = false;
            updateCanvasSize(); refresh(); recordHistory();
        };
        ['itemMaterial'].forEach(id => $(id).onchange = e => { if (itemBodies[selectedItemBody]) { itemBodies[selectedItemBody].material = e.target.value; refresh(); recordHistory(); } });
        ['itemX', 'itemY'].forEach(id => $(id).onchange = e => { if (itemBodies[selectedItemBody]) { itemBodies[selectedItemBody][id.replace('item', '').toLowerCase()] = boundedInt(e.target.value, 0, 4000, 8); refresh(); recordHistory(); } });
    }
    function setupLabelEvents() {
        $('addLabelBtn').onclick = () => {
            openInsertGroup('insertContentGroup');
            if (labels.length >= 256) return setStatus('A project can contain up to 256 labels.');
            labels.push({ text: 'Crafting', x: 8, y: 8 + labels.length * 12, size: 8, color: '#404040', maxW: 0, align: 'left' });
            updateCanvasSize(); selectLabel(labels.length - 1); updateOutput();
        };
        for (const id of ['labelText', 'labelX', 'labelY', 'labelSize', 'labelColor', 'labelMaxW', 'labelAlign']) {
            $(id).addEventListener('input', () => {
                if (selectedLabel < 0) return;
                const candidate = { ...labels[selectedLabel], text: $('labelText').value, x: Number($('labelX').value), y: Number($('labelY').value), size: Number($('labelSize').value), color: $('labelColor').value, maxW: Number($('labelMaxW').value) || 0, align: $('labelAlign').value };
                if (!validLabel(candidate)) { setStatus('Use nonempty single-line text, size 4–72, and a label that fits within 1016 pixels.'); return; }
                labels[selectedLabel] = candidate;
                updateCanvasSize(); render(); updateOutput('label:' + selectedLabel + ':' + id);
                // Keep the text input caret stable while editing.
                const row = $('labelsList').children[selectedLabel]; if (row) row.children[0].textContent = candidate.text;
                setStatus('');
            });
            $(id).addEventListener('change', renderLabelsList);
            $(id).addEventListener('blur', endHistoryEdit);
        }
        $('deleteLabelBtn').onclick = () => { labels.splice(selectedLabel, 1); selectedLabel = -1; labelDrag = null; updateCanvasSize(); refresh(); };
        $('exportLabelsBtn').onclick = () => downloadLabelAssets();
    }
    function exportItemBodies() {
        return itemBodies.map(ib => `
    // Editor item: ${JSON.stringify(ib)}
    item(ItemStack(Material.${ib.material})) {
        // Note: ItemDialogBody is a sequentially rendered dialog row.
        // Absolute positioning overlay is not supported natively by PaperMC dialogs,
        // so X: ${ib.x}, Y: ${ib.y} are provided here for your own custom layout logic.
    }
`).join('');
    }
    function importLabelLayers(dsl) {
        const importedItems = [];
        dsl = dsl.replace(/^\s*\/\/ Editor item: ([^\n]+)\r?\n[\s\S]*?^\s*\}\s*$/gm, (_, json) => {
            try { importedItems.push(JSON.parse(json)); } catch(e){} return '';
        });
        itemBodies = importedItems; selectedItemBody = -1; itemBodyMode = false; itemBodyDrag = null;

        const imported = [];
        const result = dsl.replace(/^\s*\/\/ Editor label: ([^\n]+)\r?\n[\s\S]*?^\s*\/\/ End editor label\s*$/gm, (_, json) => {
            const label = JSON.parse(json);
            if (!validLabel(label)) throw new Error('Invalid label metadata in DSL.');
            imported.push(label); return '';
        });
        if (!/\bgrid\s*\{/.test(result.replace(/"(?:\\.|[^"\\])*"/g, '""'))) throw new Error('Paste an editor grid block.');
        labels = imported; selectedLabel = -1; labelMode = false; selectedItemBody = -1; itemBodyMode = false; labelDrag = null;
        return result;
    }
    function downloadFile(bytes, type, name) {
        const url = URL.createObjectURL(new Blob([bytes], { type }));
        const link = document.createElement('a'); link.href = url; link.download = name; link.click();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    // Stored ZIP entries need no dependency or network access.

    function buildDialogBundleBytes() {
        const files = [];

        // 1. Generate dialog.json containing the project data
        const data = screenData();
        data.labels = labels.map(label => ({ ...label, w: labelBounds(label).width, h: labelBounds(label).height, advance: labelAdvance(label) }));
        data.renderLayers = drawLayers().map(({ sourceLayerIndex, ...layer }) => layer);
        files.push(['dialog.json', JSON.stringify(data, null, 2)]);

        // 2. Export the same PNG/font mapping used by Kotlin code and the standalone asset pack.
        for (const b of data.customBrushes) if (b.type === 'texture') b.assignedUnicode = autoBrushGlyph(b.char);
        files.push(...assetPackFiles().filter(([path]) => path !== 'pack.mcmeta'));
        files.push(['layout.kt', generateDsl().combined]);
        files.push(['ASSETS.md', 'Load the bundle once with UiAssets.fromBundle(Path.of("layout.dialog")).\nCreate DialoGui(assets.context(baseContext)), then build layout.kt with this GUI and the assets variable.\nAfter building every dialog state, call assets.writeResources(zip) into your resource pack.\nAlso include the bundle label fonts/PNGs if the layout has labels. Existing manually mapped fonts remain external dependencies.\nNamed texture IDs survive paint-token changes. Do not edit generated font JSON.\n']);

        // 3. Generate label assets
        const labelFiles = labelAssetFiles();
        labelFiles.forEach(lf => files.push(lf));

        // Re-stringify dialog.json now that customBrushes have assignedUnicode
        files[0][1] = JSON.stringify(data, null, 2);

        return zipFiles(files);
    }

    function drawLayersFor(data) {
        const backup = [layers, itemDefs, gridWidth, gridHeight];
        try {
            layers = data.layers; itemDefs = data.itemDefs || [];
            gridWidth = data.gridWidth; gridHeight = data.gridHeight;
            return drawLayers().map(({ sourceLayerIndex, ...layer }) => layer);
        } finally {
            [layers, itemDefs, gridWidth, gridHeight] = backup;
        }
    }

    function buildUnifiedBundleBytes() {
        if (typeof stashActive === 'function') stashActive();
        const files = [];
        const project = typeof projectData === 'function' ? projectData() : null;
        if (project) {
            files.push(['editor-project.json', JSON.stringify(project, null, 2)]);
        }
        const brushes = customBrushes.map(({ imageObj, ...b }) => (
            b.type === 'texture' ? { ...b, assignedUnicode: autoBrushGlyph(b.char) } : { ...b }
        ));
        const exportedScreens = screens.map((screen, idx) => {
            const raw = idx === activeScreen ? screenData() : clone(screen.data);
            const measuredLabels = (raw.labels || []).map(label => ({
                ...label,
                w: labelBounds(label).width,
                h: labelBounds(label).height,
                advance: labelAdvance(label)
            }));
            const safeFont = 'editor_labels_' + String(screen.id || ('s' + (idx + 1))).replace(/[^a-z0-9_.-]/gi, '_').toLowerCase();
            const data = { ...raw, labels: measuredLabels, renderLayers: drawLayersFor(raw) };
            delete data.customBrushes;
            if (measuredLabels.length) {
                labelAssetFilesFor(measuredLabels, safeFont).forEach(lf => files.push(lf));
            }
            return { id: screen.id, name: screen.name, externalId: screen.externalId, labelFont: safeFont, data };
        });
        files.push(['screens.json', JSON.stringify({ version: 1, active: activeScreen, customBrushes: brushes, screens: exportedScreens }, null, 2)]);

        // Backwards-compatible active screen dialog.json + editor_labels.json.
        const activeData = { ...clone(exportedScreens[activeScreen].data), customBrushes: brushes };
        files.push(['dialog.json', JSON.stringify(activeData, null, 2)]);
        files.push(...assetPackFiles().filter(([path]) => path !== 'pack.mcmeta'));
        if (labels.length) {
            labelAssetFiles().forEach(lf => files.push(lf));
        }

        // Include linked Component Studio runtime plan automatically when present and valid.
        const hasStudio = typeof studioProject !== 'undefined' && (
            (studioProject.components || []).length > 0 ||
            Object.values(studioProject.layouts || {}).some(list => (list || []).length > 0)
        );
        if (hasStudio && typeof studioExportErrors === 'function' && typeof studioRuntimeDocument === 'function' && studioExportErrors().length === 0) {
            files.push(['ui-project.json', JSON.stringify(studioRuntimeDocument(), null, 2)]);
        }
        if (typeof generateBindingKotlin === 'function' && typeof resolvedExportClassName === 'function') {
            files.push([resolvedExportClassName() + '.kt', generateBindingKotlin().text]);
        }
        return zipFiles(files);
    }

    function exportDialogFile() {
        // Download as .dialog (which is just a ZIP)
        downloadFile(buildDialogBundleBytes(), 'application/zip', 'layout.dialog');
    }

    function exportUnifiedBundle() {
        const baseName = (typeof resolvedResourcePath === 'function' ? resolvedResourcePath().split('/').pop() : '') || 'layout.dialog';
        const fileName = baseName.endsWith('.dialog') ? baseName : baseName + '.dialog';
        downloadFile(buildUnifiedBundleBytes(), 'application/zip', fileName);
        setStatus(`Downloaded unified bundle ${fileName} (all ${screens.length} screen${screens.length === 1 ? '' : 's'}, editable project + assets).`);
    }

    function normalizeDevBridgeUrl(raw) {
        const trimmed = String(raw || 'http://127.0.0.1:41937').trim().replace(/\/+$/, '');
        const match = trimmed.match(/^(https?):\/\/(\[::1\]|[a-zA-Z0-9.-]+)(?::(\d{1,5}))?$/);
        if (!match) {
            throw new Error('Enter a valid local URL such as http://127.0.0.1:41937.');
        }
        const protocol = match[1].toLowerCase();
        const host = match[2].toLowerCase();
        const port = match[3] ? Number(match[3]) : null;
        if (port !== null && (port < 1 || port > 65535)) {
            throw new Error('Enter a valid port number (1–65535).');
        }
        if (host !== '127.0.0.1' && host !== 'localhost' && host !== '[::1]') {
            throw new Error('Live preview only connects to localhost / 127.0.0.1 for safety.');
        }
        return `${protocol}://${host}${port ? ':' + port : ''}`;
    }

    async function sendLivePreviewToServer(rawUrl = $('devBridgeUrl')?.value) {
        const statusEl = $('livePreviewStatus');
        const btn = $('sendLivePreviewBtn');
        const report = message => {
            if (statusEl) statusEl.textContent = message;
            setStatus(message);
        };
        let origin;
        try {
            origin = normalizeDevBridgeUrl(rawUrl);
        } catch (error) {
            report(error.message);
            return { ok: false, error: error.message };
        }
        let bytes;
        try {
            bytes = buildUnifiedBundleBytes();
        } catch (error) {
            const msg = 'Could not build .dialog bundle: ' + error.message;
            report(msg);
            return { ok: false, error: msg };
        }
        if (btn) btn.disabled = true;
        const byteCount = Number(bytes?.size ?? bytes?.byteLength ?? 0);
        report(`Sending ${Math.max(1, Math.round(byteCount / 1024))} KB bundle to ${origin}…`);
        try {
            const doFetch = typeof window !== 'undefined' && typeof window.fetch === 'function' ? window.fetch : fetch;
            const response = await doFetch(`${origin}/preview`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/zip' },
                body: bytes
            });
            const payload = await response.json().catch(() => ({}));
            if (!response.ok || !payload.ok) {
                const reason = payload.error || `HTTP ${response.status}`;
                report(`Server rejected preview: ${reason}`);
                return { ok: false, error: reason };
            }
            const players = Number(payload.players) || 0;
            const packNote = payload.assetsUpdated ? ' · resource pack refreshed' : '';
            const msg = players > 0
                ? `Live preview pushed to ${players} player${players === 1 ? '' : 's'}${packNote}.`
                : `Live preview uploaded (no players online yet — join and run /devbridge)${packNote}.`;
            report(msg);
            return payload;
        } catch {
            const msg = `Could not reach ${origin}. Run /devbridge in-game or start the server with -Ddialogui.devBridge=true.`;
            report(msg);
            return { ok: false, error: msg };
        } finally {
            if (btn) btn.disabled = false;
        }
    }

    function zipFiles(files) {
        const encoder = new TextEncoder(), parts = [], directory = []; let offset = 0;
        const crc32 = bytes => {
            let crc = -1;
            for (const byte of bytes) { crc ^= byte; for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ (0xedb88320 & -(crc & 1)); }
            return (crc ^ -1) >>> 0;
        };
        for (const [path, data] of files) {
            const name = encoder.encode(path), bytes = typeof data === 'string' ? encoder.encode(data) : data;
            const header = new Uint8Array(30 + name.length), h = new DataView(header.buffer), crc = crc32(bytes);
            h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint16(6, 0x800, true);
            h.setUint32(14, crc, true); h.setUint32(18, bytes.length, true); h.setUint32(22, bytes.length, true); h.setUint16(26, name.length, true); header.set(name, 30);
            parts.push(header, bytes);
            const central = new Uint8Array(46 + name.length), c = new DataView(central.buffer);
            c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint16(8, 0x800, true);
            c.setUint32(16, crc, true); c.setUint32(20, bytes.length, true); c.setUint32(24, bytes.length, true); c.setUint16(28, name.length, true); c.setUint32(42, offset, true); central.set(name, 46);
            directory.push(central); offset += header.length + bytes.length;
        }
        const directorySize = directory.reduce((sum, entry) => sum + entry.length, 0);
        const end = new Uint8Array(22), e = new DataView(end.buffer);
        e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true);
        e.setUint32(12, directorySize, true); e.setUint32(16, offset, true);
        return new Blob([...parts, ...directory, end], { type: 'application/zip' });
    }
    function labelAssetFilesFor(labelList, fontName = 'editor_labels') {
        const files = [], providers = [];
        labelList.forEach((label, index) => {
            const bitmap = labelBitmap(label, !hasRichColors(label));
            const resolution = labelRasterScale(label);
            // Ascent 8 matches the bundled GUI tiles. Padding permits labels above that baseline.
            const texture = document.createElement('canvas'); texture.width = bitmap.width; texture.height = Math.max(bitmap.height, 8 * resolution);
            texture.getContext('2d').drawImage(bitmap, 0, 0);
            const binary = atob(texture.toDataURL('image/png').split(',')[1]);
            files.push([`assets/dialo_gui/textures/${fontName}/${index}.png`, Uint8Array.from(binary, c => c.charCodeAt(0))]);
            providers.push({ type: 'bitmap', file: `dialo_gui:${fontName}/${index}.png`, height: texture.height / resolution, ascent: 8 - label.y, chars: [String.fromCharCode(0xe000 + index)] });
        });
        files.push([`assets/dialo_gui/font/${fontName}.json`, JSON.stringify({ providers }, null, 2)]);
        return files;
    }
    function labelAssetFiles() {
        return labelAssetFilesFor(labels, 'editor_labels');
    }
    function downloadLabelAssets() {
        downloadFile(zipFiles(labelAssetFiles()), 'application/zip', 'dialogui-label-assets.zip');
        setStatus('Merge the ZIP assets folder into your resource pack, then reload the pack.');
    }
    function screenData() {
        return { version: 2, gridWidth, gridHeight, globalRowHeight, layers,
            customBrushes: customBrushes.map(({ imageObj, ...brush }) => brush), labels, itemBodies, itemDefs, dialog: dialogConfig, jei: jeiState };
    }
    function validateProject(source) {
        if (!source || typeof source !== 'object' || Array.isArray(source)) throw new Error('Invalid editor project.');
        // Work on a copy so a failed import can never partially rewrite the caller's data.
        let data = clone(source);
        const isRecord = value => value && typeof value === 'object' && !Array.isArray(value);
        const integer = (n, min, max) => Number.isInteger(n) && n >= min && n <= max;
        const finiteFrom = (value, fallback) => value !== null && value !== undefined && value !== '' && Number.isFinite(Number(value)) ? Number(value) : fallback;
        const readGrid = layer => Array.isArray(layer?.grid) ? layer.grid : [];
        const rawRows = (Array.isArray(data.layers) ? data.layers : []).flatMap(layer => readGrid(layer));
        const inferredWidth = rawRows.reduce((width, row) => Math.max(width, Array.isArray(row) ? row.length : typeof row === 'string' ? [...row].length : 0), 1);
        const inferredHeight = (Array.isArray(data.layers) ? data.layers : []).reduce((height, layer) => Math.max(height, readGrid(layer).length), 1);

        // Version 1 stored text as brush cells and textBodies. Migrate it before
        // applying the current schema defaults, preserving those labels as text.
        if (data.version === 1 && Array.isArray(data.layers)) {
            data.customBrushes = Array.isArray(data.customBrushes) ? data.customBrushes : [];
            data.labels = Array.isArray(data.labels) ? data.labels : [];
            for (const layer of data.layers) {
                if (!Array.isArray(layer?.grid)) continue;
                layer.grid.forEach((row, y) => {
                    if (!Array.isArray(row)) return;
                    row.forEach((char, x) => {
                        const brush = data.customBrushes.find(b => b?.char === char && b.type === 'text');
                        if (!brush) return;
                        data.labels.push({ text: String(brush.content || '').replace(/[\r\n]+/g, ' ').slice(0, 400),
                            x: Math.max(0, Math.round(finiteFrom(layer.offsetX, 0) + x * finiteFrom(layer.cellW, 18))),
                            y: Math.max(0, Math.round(finiteFrom(layer.offsetY, 0) + y * finiteFrom(layer.cellH, 18))), size: 8, color: '#404040' });
                        row[x] = ' ';
                    });
                });
            }
            for (const body of data.textBodies || []) {
                const text = typeof body === 'string' ? body : body?.text;
                if (typeof text === 'string' && text.trim()) data.labels.push({ text: text.replace(/[\r\n]+/g, ' ').slice(0, 400), x: 8, y: 8 + data.labels.length * 12, size: 8, color: '#404040' });
            }
            data.customBrushes = data.customBrushes.filter(b => b && (b.type === 'texture' || (b.type == null && typeof b.content === 'string')));
            data.version = 2;
            delete data.textBodies;
        }

        // Some older standalone dialog.json files omitted the version field.
        // Their shape is still the legacy single-screen schema, so treat them as v2.
        if (data.version == null && Array.isArray(data.layers)) data.version = 2;
        if (data.version !== 2) throw new Error(`Unsupported editor project version: ${String(data.version)}.`);
        if (!Array.isArray(data.layers) || !data.layers.length) throw new Error('Invalid editor project: no layers were found.');

        // Older v2 projects predate some optional fields (labels, item definitions,
        // dialog settings, and item bodies). Supply defaults rather than rejecting
        // an otherwise usable project.
        data.customBrushes = Array.isArray(data.customBrushes) ? data.customBrushes : [];
        data.labels = Array.isArray(data.labels) ? data.labels : (Array.isArray(data.textLabels) ? data.textLabels : Array.isArray(data.textBodies) ? data.textBodies : []);
        data.itemBodies = Array.isArray(data.itemBodies) ? data.itemBodies : [];
        data.itemDefs = Array.isArray(data.itemDefs) ? data.itemDefs : [];
        data.dialog = isRecord(data.dialog) ? data.dialog : defaultDialog();

        const widthSource = data.gridWidth ?? data.columns ?? data.width;
        const heightSource = data.gridHeight ?? data.rows ?? data.height;
        data.gridWidth = widthSource == null ? inferredWidth : finiteFrom(widthSource, NaN);
        data.gridHeight = heightSource == null ? inferredHeight : finiteFrom(heightSource, NaN);
        const rowHeightSource = data.globalRowHeight ?? data.rowHeight;
        data.globalRowHeight = rowHeightSource == null ? 18 : finiteFrom(rowHeightSource, NaN);
        if (!integer(data.gridWidth, 1, MAX_COLUMNS) || !integer(data.gridHeight, 1, 50)
            || !integer(data.globalRowHeight, 9, 99) || data.globalRowHeight % 9
            || data.labels.length > 256) throw new Error('Invalid editor project dimensions or label count.');

        // Normalize legacy layer fields and resize ordinary cell grids to the
        // declared dimensions. Bar/slot-row layers intentionally store no cell grid.
        data.layers = data.layers.map((sourceLayer, index) => {
            if (!isRecord(sourceLayer)) throw new Error(`Invalid layer ${index + 1} in project.`);
            const layer = sourceLayer;
            layer.name = typeof layer.name === 'string' && layer.name.trim() ? layer.name : `Layer ${index + 1}`;
            layer.visible = typeof layer.visible === 'boolean' ? layer.visible : true;
            layer.locked = typeof layer.locked === 'boolean' ? layer.locked : false;
            layer.cellW = finiteFrom(layer.cellW ?? layer.stepW ?? layer.stepWidth, 18);
            layer.cellH = finiteFrom(layer.cellH ?? layer.stepH ?? layer.stepHeight, data.globalRowHeight);
            layer.renderW = finiteFrom(layer.renderW ?? layer.tileW ?? layer.tileWidth, layer.cellW);
            layer.renderH = finiteFrom(layer.renderH ?? layer.tileH ?? layer.tileHeight, layer.cellH);
            layer.offsetX = finiteFrom(layer.offsetX ?? layer.x, 0);
            layer.offsetY = finiteFrom(layer.offsetY ?? layer.y, 0);
            if (!integer(layer.cellW, 1, 100) || !integer(layer.cellH, 1, 100)
                || !validTextureSize(layer.renderW) || !validTextureSize(layer.renderH)
                || !Number.isFinite(layer.offsetX) || !Number.isFinite(layer.offsetY)) {
                throw new Error(`Invalid dimensions or offset on layer “${layer.name}”.`);
            }
            const oldGrid = readGrid(layer);
            const virtualLayer = Boolean(layer.bar || layer.row || layer.rowFrame);
            if (virtualLayer && oldGrid.length === 0) {
                layer.grid = [];
            } else {
                const maxRowLen = oldGrid.reduce((m, row) => Math.max(m, Array.isArray(row) ? row.length : typeof row === 'string' ? [...row].length : 0), 0);
                const rows = Math.min(MAX_LAYER_GRID_CELLS, Math.max(data.gridHeight, oldGrid.length));
                const cols = Math.min(MAX_LAYER_GRID_CELLS, Math.max(data.gridWidth, maxRowLen));
                layer.grid = Array.from({ length: rows }, (_, y) => {
                    const oldRow = oldGrid[y];
                    const cells = Array.isArray(oldRow) ? oldRow : typeof oldRow === 'string' ? [...oldRow] : [];
                    return Array.from({ length: cols }, (_, x) => cells[x] ?? ' ');
                });
            }
            layer.buttons = Array.isArray(layer.buttons) ? layer.buttons : [];
            return layer;
        });

        const ids = new Set();
        data.customBrushes = data.customBrushes.map(brush => {
            if (!isRecord(brush)) return brush;
            // An omitted brush type/font/glyph means the older texture-brush shape.
            return { ...brush, assetId: brush.assetId || (typeof brush.char === 'string' && brush.char ? brushAssetId(brush) : ''), type: brush.type || 'texture', content: typeof brush.content === 'string' ? brush.content : '',
                font: typeof brush.font === 'string' ? brush.font : 'minecraft:default', glyph: typeof brush.glyph === 'string' ? brush.glyph : '' };
        });
        const assetIds = new Set();
        for (const b of data.customBrushes) {
            if (!validAssetId(b?.assetId) || assetIds.has(b.assetId)) throw new Error('Invalid or duplicate asset ID.');
            assetIds.add(b.assetId);
            if (!b || !validBrushChar(b.char) || ids.has(b.char) || b.type !== 'texture'
                || typeof b.content !== 'string'
                || (b.type === 'texture' && ((!b.content.startsWith('data:image/') && b.content !== '') || !validFont(b.font) || typeof b.glyph !== 'string' || (b.glyph && parseGlyph(b.glyph) !== b.glyph)))) throw new Error('Invalid brush in project.');
            if ((b.width != null || b.height != null) && (!validTextureSize(b.width) || !validTextureSize(b.height))) throw new Error('Invalid texture dimensions.');
            ids.add(b.char);
        }
        data.itemDefs = normItemDefs(data.itemDefs, ids);
        data.dialog = normDialog(data.dialog);

        // Earlier label records lacked wrapping/alignment/interactivity metadata.
        data.labels = data.labels.map(label => {
            if (!isRecord(label)) return label;
            const text = typeof label.text === 'string' ? label.text : typeof label.content === 'string' ? label.content : '';
            const migrated = { ...label, text: text.replace(/[\r\n]+/g, ' ').slice(0, 400),
                x: boundedInt(label.x ?? label.offsetX, 0, 1000, 8), y: boundedInt(label.y ?? label.offsetY, 0, 4000, 8),
                size: boundedInt(label.size, 4, 72, 8), color: asHex(label.color, '#404040'),
                maxW: Number.isInteger(label.maxW) && label.maxW >= 0 && label.maxW <= 1000 ? label.maxW : 0,
                align: asPick(label.align, ['left', 'center', 'right'], 'left') };
            // Very old text layers could extend past the canvas. Introduce wrapping
            // only when necessary so those projects can still be opened safely.
            const availableWidth = Math.max(1, 1016 - migrated.x);
            if (migrated.maxW > availableWidth) migrated.maxW = availableWidth;
            if (migrated.x + labelBounds(migrated).width > 1016) migrated.maxW = availableWidth;
            return migrated;
        }).filter(label => typeof label?.text === 'string' && label.text.trim().length > 0);
        if (data.labels.length > 256) throw new Error('A project can contain at most 256 text labels.');

        for (const l of data.layers) {
            const virtualLayer = Boolean(l.bar || l.row || l.rowFrame);
            const rowLen = Array.isArray(l.grid?.[0]) ? l.grid[0].length : 0;
            if ((!virtualLayer || l.grid.length > 0) && (!Array.isArray(l.grid) || l.grid.length < data.gridHeight || l.grid.length > MAX_LAYER_GRID_CELLS
                || rowLen < data.gridWidth || rowLen > MAX_LAYER_GRID_CELLS
                || !l.grid.every(row => Array.isArray(row) && row.length === rowLen && row.every(c => typeof c === 'string' && c.length === 1 && ('MSms '.includes(c) || ids.has(c))))) ) {
                throw new Error(`Invalid cell grid on layer “${l.name}”.`);
            }
        }
        for (const label of data.labels) {
            if (!validLabel(label)) throw new Error('Invalid text label in project.');
            if (label.interactive) label.interactive = normInteractive(label.interactive); else delete label.interactive;
        }
        for (const l of data.layers) l.buttons = normButtons(l.buttons, Math.max(data.gridWidth, layerCols(l)), Math.max(data.gridHeight, layerRows(l)));
        for (const ib of data.itemBodies) {
            if (!isRecord(ib) || typeof ib.material !== 'string' || typeof ib.x !== 'number' || typeof ib.y !== 'number') throw new Error('Invalid item body in project.');
        }
        return data;
    }
    function loadScreen(data) {
        data = validateProject(data);
        // Commit only after validating the whole project.
        projectEpoch++;
        isDrawing = false; labelDrag = null; itemBodyDrag = null;
        buttonDrag = null; buttonMoveDrag = null; imgDrag = null; panGesture = null; rulerDrag = null;
        rulerMeasurement = null;
        ({ gridWidth, gridHeight, globalRowHeight, layers, customBrushes, labels, itemBodies = [], itemDefs, dialog: dialogConfig } = data);
        jeiState = data.jei && typeof data.jei.query === 'string' ? { query: data.jei.query.slice(0, 400), page: Math.max(0, Math.floor(Number(data.jei.page) || 0)) } : null;
        currentLayerIndex = 0; currentBrushRaw = 'M'; labelDrag = null;
        selectedButton = null; buttonTool = false; buttonDrag = null; builtForms = { def: null, button: null, label: null };
        renderDialogPanel();
        $('widthInput').value = gridWidth; $('heightInput').value = gridHeight; $('globalRowHeight').value = globalRowHeight;
        resetBrushForm(); selectBrush('M');
        updateLayerDropdown(); updateLayerInputs(); updateCanvasSize();
        updateRulerControls();
        customBrushes.forEach(loadBrushImage); refresh();
        if (jeiState) setPreviewMode(true);
    }
