    // ---- canvas drawing & hover tooltips -----------------------------------------------------------
    function drawButtonRegions(g, scale, preview) {
        if (preview) return;
        const strokeRegion = (layer, x, y, w, h, color, dash) => {
            g.strokeStyle = color; g.lineWidth = 2; g.setLineDash(dash ? [4, 3] : []);
            g.strokeRect((layer.offsetX + x * layer.cellW) * scale + 1, (layer.offsetY + y * layer.cellH) * scale + 1, w * layer.cellW * scale - 2, h * layer.cellH * scale - 2);
            g.setLineDash([]);
        };
        layers.forEach(layer => {
            if (!layer.visible) return;
            (layer.buttons || []).forEach(btn => {
                strokeRegion(layer, btn.x, btn.y, btn.w, btn.h, btn === selectedButton ? '#5b9eff' : '#2fd1b4', btn !== selectedButton);
                g.fillStyle = btn === selectedButton ? '#5b9eff' : '#2fd1b4';
                g.font = 'bold ' + Math.max(8, 5 * scale) + 'px sans-serif'; g.textAlign = 'left'; g.textBaseline = 'top';
                g.fillText('B', (layer.offsetX + btn.x * layer.cellW) * scale + 4, (layer.offsetY + btn.y * layer.cellH) * scale + 3);
            });
        });
        if (buttonDrag) {
            const layer = layers[buttonDrag.layer];
            strokeRegion(layer, Math.min(buttonDrag.x0, buttonDrag.x1), Math.min(buttonDrag.y0, buttonDrag.y1), Math.abs(buttonDrag.x1 - buttonDrag.x0) + 1, Math.abs(buttonDrag.y1 - buttonDrag.y0) + 1, '#ffd24a', true);
        }
    }
    function cellAt(layer, p) {
        return { x: Math.floor((p.x - layer.offsetX) / layer.cellW), y: Math.floor((p.y - layer.offsetY) / layer.cellH) };
    }
    function findButtonAt(p) {
        for (let li = layers.length - 1; li >= 0; li--) {
            const layer = layers[li];
            if (!layer.visible) continue;
            const c = cellAt(layer, p), list = layer.buttons || [];
            for (let i = list.length - 1; i >= 0; i--) if (c.x >= list[i].x && c.x < list[i].x + list[i].w && c.y >= list[i].y && c.y < list[i].y + list[i].h) return { layer, li, btn: list[i] };
        }
        return null;
    }
    function startButtonGesture(e) {
        const p = canvasPoint(e), hit = findButtonAt(p);
        e.preventDefault();
        if (hit) { currentLayerIndex = hit.li; updateLayerDropdown(); updateLayerInputs(); selectButton(hit.btn); return; }
        if (!buttonTool) { selectedButton = null; renderButtonList(); render(); return; }
        const layer = layers[currentLayerIndex], c = cellAt(layer, p);
        const x = Math.max(0, Math.min(layerFittedCols(layer) - 1, c.x)), y = Math.max(0, Math.min(layerFittedRows(layer) - 1, c.y));
        buttonDrag = { layer: currentLayerIndex, x0: x, y0: y, x1: x, y1: y };
        render();
    }
    function moveButtonObject(e) {
        if (!buttonMoveDrag) return;
        const drag = buttonMoveDrag, p = canvasPoint(e), layer = drag.layer, button = drag.button;
        let x = drag.original.x + Math.round((p.x - drag.start.x) / Math.max(1, layer.cellW));
        let y = drag.original.y + Math.round((p.y - drag.start.y) / Math.max(1, layer.cellH));
        if (isSnapEnabled()) { x = Math.round(x); y = Math.round(y); }
        const globalLeft = layer.offsetX + x * layer.cellW, globalTop = layer.offsetY + y * layer.cellH;
        const rulerSnap = snapBoxToRulerMidpoint(globalLeft, globalTop, button.w * layer.cellW, button.h * layer.cellH);
        if (rulerSnap.snappedX) x = Math.round((rulerSnap.x - layer.offsetX) / layer.cellW);
        if (rulerSnap.snappedY) y = Math.round((rulerSnap.y - layer.offsetY) / layer.cellH);
        button.x = Math.max(0, Math.min(layerFittedCols(layer) - button.w, x));
        button.y = Math.max(0, Math.min(layerFittedRows(layer) - button.h, y));
        renderButtonList(); render(); updateOutput();
    }

    function moveButtonDrag(e) {
        if (!buttonDrag) return;
        const layer = layers[buttonDrag.layer], c = cellAt(layer, canvasPoint(e));
        buttonDrag.x1 = Math.max(0, Math.min(layerFittedCols(layer) - 1, c.x)); buttonDrag.y1 = Math.max(0, Math.min(layerFittedRows(layer) - 1, c.y));
        render();
    }
    function finishButtonDrag() {
        const drag = buttonDrag; buttonDrag = null;
        if (!drag) return false;
        const layer = layers[drag.layer];
        layer.buttons = layer.buttons || [];
        const count = layers.reduce((n, l) => n + (l.buttons?.length || 0), 0) + 1;
        const btn = { name: 'Button ' + count, x: Math.min(drag.x0, drag.x1), y: Math.min(drag.y0, drag.y1), w: Math.abs(drag.x1 - drag.x0) + 1, h: Math.abs(drag.y1 - drag.y0) + 1, hover: newHover('custom', 'Button ' + count), action: newAction('callback', '') };
        layer.buttons.push(btn);
        selectedButton = btn; buttonTool = false; activeTool = 'select'; syncToolButtons();
        refresh(); showInspector('component'); setStatus('Button created. Edit its name, tooltip, and click action in Object properties.');
        return true;
    }
    function hoverTargetAt(p) {
        for (let li = layers.length - 1; li >= 0; li--) {
            const layer = layers[li];
            if (!layer.visible) continue;
            const c = cellAt(layer, p);
            if (c.x < 0 || c.y < 0 || c.x >= layerCols(layer) || c.y >= layerRows(layer)) continue;
            const def = itemDefs.find(d => d.char === layer.grid[c.y][c.x]);
            const lines = def && tooltipLines(def.hover, def.itemId);
            if (lines) return lines;
        }
        for (let i = labels.length - 1; i >= 0; i--) {
            const label = labels[i];
            if (!label.interactive?.enabled) continue;
            const b = labelBounds(label);
            if (p.x >= label.x && p.x <= label.x + b.width && p.y >= label.y && p.y <= label.y + b.height) { const lines = tooltipLines(label.interactive.hover); if (lines) return lines; }
        }
        const hit = findButtonAt(p);
        return hit ? tooltipLines(hit.btn.hover) : null;
    }
    let mcTip = null;
    function showMcTooltip(lines, e) {
        if (!mcTip) { mcTip = el('div', { id: 'mcTooltip' }); document.body.append(mcTip); }
        mcTip.replaceChildren(...lines.map(l => el('div', { text: l.text || '\u00a0', style: 'color:' + l.color })));
        mcTip.style.display = 'block';
        const w = mcTip.offsetWidth, h = mcTip.offsetHeight;
        mcTip.style.left = Math.max(4, Math.min(window.innerWidth - w - 4, e.clientX + 12)) + 'px';
        mcTip.style.top = Math.max(4, Math.min(window.innerHeight - h - 4, e.clientY - 12)) + 'px';
    }
    function hideMcTooltip() { if (mcTip) mcTip.style.display = 'none'; }
