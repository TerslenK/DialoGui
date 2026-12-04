    // ===== Built-in Pixel-Art Texture Studio =====
    const PX_DEFAULT_PALETTE = [
        // Classic Minecraft GUI bevel & slot palette
        '#ffffff', '#dbdbdb', '#c6c6c6', '#a0a0a0', '#8b8b8b', '#555555', '#373737', '#1f1f1f', '#000000',
        // Dark UI & crisp accents
        '#2b2f3a', '#434a5c', '#78b7ff', '#4b8bf5', '#4adede', '#55ff55', '#38b861', '#ffd75e', '#ff9b42', '#ff5555', '#d96bff'
    ];
    const PX_SIZE_PRESETS = [
        [9, 9], [12, 12], [16, 16], [18, 18], [24, 24], [32, 32], [36, 18]
    ];
    const PX_HISTORY_LIMIT = 50;

    const pxState = {
        open: false,
        width: 18,
        height: 18,
        pixels: new Uint8ClampedArray(18 * 18 * 4),
        tool: 'pencil', // 'pencil' | 'eraser' | 'line' | 'rect' | 'fill' | 'eyedropper'
        color: '#c6c6c6',
        alpha: 255,
        brushSize: 1,
        mirrorX: false,
        mirrorY: false,
        showGrid: true,
        editingBrushChar: null,
        preferImageLayer: false,
        history: [],
        historyIndex: -1,
        drawing: false,
        eraseDrag: false,
        dragStart: null,
        dragEnd: null,
        dragShift: false,
        lastPt: null,
        hover: null,
        recentColors: ['#c6c6c6', '#ffffff', '#8b8b8b', '#373737', '#555555'],
        cellPx: 18
    };

    function isPixelStudioOpen() {
        return Boolean(pxState.open);
    }

    function pxHexToRgba(hex, alpha = 255) {
        const clean = String(hex || '#000000').replace(/^#/, '').trim();
        const full = clean.length === 3 ? clean.split('').map(c => c + c).join('') : clean.padEnd(6, '0').slice(0, 6);
        const num = parseInt(full, 16);
        if (!Number.isFinite(num)) return [198, 198, 198, Math.max(0, Math.min(255, alpha | 0))];
        return [(num >> 16) & 255, (num >> 8) & 255, num & 255, Math.max(0, Math.min(255, alpha | 0))];
    }

    function pxRgbaToHex(r, g, b) {
        return '#' + [r, g, b].map(v => Math.max(0, Math.min(255, v | 0)).toString(16).padStart(2, '0')).join('');
    }

    function pxNormalizeHex(raw) {
        const clean = String(raw || '').trim().replace(/^#/, '');
        if (/^[0-9a-fA-F]{3}$/.test(clean)) return '#' + clean.split('').map(c => c + c).join('').toLowerCase();
        if (/^[0-9a-fA-F]{6}$/.test(clean)) return '#' + clean.toLowerCase();
        return null;
    }

    function pxRememberColor(hex) {
        const normalized = pxNormalizeHex(hex);
        if (!normalized) return;
        pxState.recentColors = [normalized, ...pxState.recentColors.filter(c => c !== normalized)].slice(0, 10);
        renderPxRecentColors();
    }

    function pxPushHistory() {
        const snap = { width: pxState.width, height: pxState.height, pixels: new Uint8ClampedArray(pxState.pixels) };
        if (pxState.historyIndex < pxState.history.length - 1) {
            pxState.history = pxState.history.slice(0, pxState.historyIndex + 1);
        }
        pxState.history.push(snap);
        if (pxState.history.length > PX_HISTORY_LIMIT) pxState.history.shift();
        pxState.historyIndex = pxState.history.length - 1;
        syncPxHistoryButtons();
    }

    function pxUndo() {
        if (pxState.historyIndex <= 0) return;
        pxState.historyIndex--;
        const snap = pxState.history[pxState.historyIndex];
        pxState.width = snap.width;
        pxState.height = snap.height;
        pxState.pixels = new Uint8ClampedArray(snap.pixels);
        syncPxSizeInputs();
        syncPxHistoryButtons();
        renderPxAll();
    }

    function pxRedo() {
        if (pxState.historyIndex >= pxState.history.length - 1) return;
        pxState.historyIndex++;
        const snap = pxState.history[pxState.historyIndex];
        pxState.width = snap.width;
        pxState.height = snap.height;
        pxState.pixels = new Uint8ClampedArray(snap.pixels);
        syncPxSizeInputs();
        syncPxHistoryButtons();
        renderPxAll();
    }

    function syncPxHistoryButtons() {
        if ($('pxUndoBtn')) $('pxUndoBtn').disabled = pxState.historyIndex <= 0;
        if ($('pxRedoBtn')) $('pxRedoBtn').disabled = pxState.historyIndex >= pxState.history.length - 1;
    }

    function pxGetPixel(x, y) {
        if (x < 0 || y < 0 || x >= pxState.width || y >= pxState.height) return [0, 0, 0, 0];
        const i = (y * pxState.width + x) * 4;
        const p = pxState.pixels;
        return [p[i], p[i + 1], p[i + 2], p[i + 3]];
    }

    function pxPutRaw(pixels, width, height, x, y, rgba) {
        if (x < 0 || y < 0 || x >= width || y >= height) return false;
        const i = (y * width + x) * 4;
        if (pixels[i] === rgba[0] && pixels[i + 1] === rgba[1] && pixels[i + 2] === rgba[2] && pixels[i + 3] === rgba[3]) {
            return false;
        }
        pixels[i] = rgba[0]; pixels[i + 1] = rgba[1]; pixels[i + 2] = rgba[2]; pixels[i + 3] = rgba[3];
        return true;
    }

    function pxPlotWithSymmetry(x, y, rgba, size = pxState.brushSize) {
        const w = pxState.width, h = pxState.height;
        const half = Math.floor((Math.max(1, size) - 1) / 2);
        let changed = false;
        const stamp = (cx, cy) => {
            for (let dy = 0; dy < size; dy++) {
                for (let dx = 0; dx < size; dx++) {
                    if (pxPutRaw(pxState.pixels, w, h, cx - half + dx, cy - half + dy, rgba)) changed = true;
                }
            }
        };
        stamp(x, y);
        if (pxState.mirrorX) stamp(w - 1 - x, y);
        if (pxState.mirrorY) stamp(x, h - 1 - y);
        if (pxState.mirrorX && pxState.mirrorY) stamp(w - 1 - x, h - 1 - y);
        return changed;
    }

    function pxBresenhamPoints(x0, y0, x1, y1) {
        const pts = [];
        let dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        let dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        let err = dx + dy;
        let x = x0, y = y0;
        while (true) {
            pts.push([x, y]);
            if (x === x1 && y === y1) break;
            const e2 = 2 * err;
            if (e2 >= dy) { err += dy; x += sx; }
            if (e2 <= dx) { err += dx; y += sy; }
        }
        return pts;
    }

    function pxRectPoints(x0, y0, x1, y1, hollow) {
        const minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        const minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
        const pts = [];
        for (let y = minY; y <= maxY; y++) {
            for (let x = minX; x <= maxX; x++) {
                if (hollow && x > minX && x < maxX && y > minY && y < maxY) continue;
                pts.push([x, y]);
            }
        }
        return pts;
    }

    function pxFloodFill(startX, startY, rgba) {
        const w = pxState.width, h = pxState.height;
        if (startX < 0 || startY < 0 || startX >= w || startY >= h) return 0;
        const target = pxGetPixel(startX, startY);
        if (target[0] === rgba[0] && target[1] === rgba[1] && target[2] === rgba[2] && target[3] === rgba[3]) return 0;
        const visited = new Uint8Array(w * h);
        const stack = [[startX, startY]];
        visited[startY * w + startX] = 1;
        let count = 0;
        while (stack.length) {
            const [cx, cy] = stack.pop();
            const i = (cy * w + cx) * 4;
            pxState.pixels[i] = rgba[0];
            pxState.pixels[i + 1] = rgba[1];
            pxState.pixels[i + 2] = rgba[2];
            pxState.pixels[i + 3] = rgba[3];
            count++;
            const neighbors = [[cx + 1, cy], [cx - 1, cy], [cx, cy + 1], [cx, cy - 1]];
            for (const [nx, ny] of neighbors) {
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                const idx = ny * w + nx;
                if (visited[idx]) continue;
                const ni = idx * 4;
                if (pxState.pixels[ni] !== target[0] || pxState.pixels[ni + 1] !== target[1]
                    || pxState.pixels[ni + 2] !== target[2] || pxState.pixels[ni + 3] !== target[3]) continue;
                visited[idx] = 1;
                stack.push([nx, ny]);
            }
        }
        return count;
    }

    function pxResizeCanvas(newW, newH) {
        const w = boundedInt(newW, 1, 128, pxState.width);
        const h = boundedInt(newH, 1, 128, pxState.height);
        if (w === pxState.width && h === pxState.height) {
            syncPxSizeInputs();
            return;
        }
        const next = new Uint8ClampedArray(w * h * 4);
        const copyW = Math.min(pxState.width, w);
        const copyH = Math.min(pxState.height, h);
        for (let y = 0; y < copyH; y++) {
            for (let x = 0; x < copyW; x++) {
                const src = (y * pxState.width + x) * 4;
                const dst = (y * w + x) * 4;
                next[dst] = pxState.pixels[src];
                next[dst + 1] = pxState.pixels[src + 1];
                next[dst + 2] = pxState.pixels[src + 2];
                next[dst + 3] = pxState.pixels[src + 3];
            }
        }
        pxState.width = w;
        pxState.height = h;
        pxState.pixels = next;
        pxPushHistory();
        syncPxSizeInputs();
        renderPxAll();
    }

    function pxTransform(kind) {
        const w = pxState.width, h = pxState.height;
        if (kind === 'clear') {
            pxState.pixels = new Uint8ClampedArray(w * h * 4);
        } else if (kind === 'flipH') {
            const next = new Uint8ClampedArray(w * h * 4);
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                const s = (y * w + x) * 4, d = (y * w + (w - 1 - x)) * 4;
                next[d] = pxState.pixels[s]; next[d + 1] = pxState.pixels[s + 1]; next[d + 2] = pxState.pixels[s + 2]; next[d + 3] = pxState.pixels[s + 3];
            }
            pxState.pixels = next;
        } else if (kind === 'flipV') {
            const next = new Uint8ClampedArray(w * h * 4);
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                const s = (y * w + x) * 4, d = ((h - 1 - y) * w + x) * 4;
                next[d] = pxState.pixels[s]; next[d + 1] = pxState.pixels[s + 1]; next[d + 2] = pxState.pixels[s + 2]; next[d + 3] = pxState.pixels[s + 3];
            }
            pxState.pixels = next;
        } else if (kind === 'rotateCW') {
            const nw = h, nh = w;
            const next = new Uint8ClampedArray(nw * nh * 4);
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                const nx = h - 1 - y, ny = x;
                const s = (y * w + x) * 4, d = (ny * nw + nx) * 4;
                next[d] = pxState.pixels[s]; next[d + 1] = pxState.pixels[s + 1]; next[d + 2] = pxState.pixels[s + 2]; next[d + 3] = pxState.pixels[s + 3];
            }
            pxState.width = nw; pxState.height = nh; pxState.pixels = next;
            syncPxSizeInputs();
        }
        pxPushHistory();
        renderPxAll();
    }

    function pxApplyTemplate(kind) {
        const w = pxState.width, h = pxState.height;
        const buf = new Uint8ClampedArray(w * h * 4);
        const set = (x, y, hex) => pxPutRaw(buf, w, h, x, y, pxHexToRgba(hex, 255));
        if (kind === 'slot') {
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                if (x === 0 || y === 0) set(x, y, x === w - 1 || y === h - 1 ? '#8b8b8b' : '#373737');
                else if (x === w - 1 || y === h - 1) set(x, y, '#ffffff');
                else set(x, y, '#8b8b8b');
            }
        } else if (kind === 'panel') {
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                if (x === 0 || y === 0 || x === w - 1 || y === h - 1) set(x, y, '#000000');
                else if (x === 1 || y === 1) set(x, y, x === w - 2 || y === h - 2 ? '#c6c6c6' : '#ffffff');
                else if (x === w - 2 || y === h - 2) set(x, y, '#555555');
                else set(x, y, '#c6c6c6');
            }
        } else if (kind === 'button') {
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
                if (x === 0 || y === 0 || x === w - 1 || y === h - 1) set(x, y, '#1f1f1f');
                else if (y === 1 || x === 1) set(x, y, '#a0a0a0');
                else if (y === h - 2 || x === w - 2) set(x, y, '#555555');
                else set(x, y, '#7c7c7c');
            }
        } else if (kind === 'clear') {
            // already zeroed
        }
        pxState.pixels = buf;
        pxPushHistory();
        renderPxAll();
    }

    function pxExportPngDataUrl() {
        const w = pxState.width, h = pxState.height;
        const off = document.createElement('canvas');
        off.width = w; off.height = h;
        const octx = off.getContext('2d');
        const imgData = typeof octx.createImageData === 'function' ? octx.createImageData(w, h) : null;
        if (imgData?.data && typeof octx.putImageData === 'function') {
            imgData.data.set(pxState.pixels);
            octx.putImageData(imgData, 0, 0);
        } else {
            for (let y = 0; y < h; y++) {
                for (let x = 0; x < w; x++) {
                    const i = (y * w + x) * 4;
                    const a = pxState.pixels[i + 3];
                    if (a === 0) continue;
                    octx.fillStyle = `rgba(${pxState.pixels[i]},${pxState.pixels[i + 1]},${pxState.pixels[i + 2]},${(a / 255).toFixed(3)})`;
                    octx.fillRect(x, y, 1, 1);
                }
            }
        }
        return off.toDataURL('image/png');
    }

    function pxHasVisiblePixels() {
        for (let i = 3; i < pxState.pixels.length; i += 4) if (pxState.pixels[i] > 0) return true;
        return false;
    }

    function pxSetTool(tool) {
        const allowed = ['pencil', 'eraser', 'line', 'rect', 'fill', 'eyedropper'];
        if (!allowed.includes(tool)) return;
        pxState.tool = tool;
        pxState.dragStart = null; pxState.dragEnd = null;
        const toolButtons = [
            ['pxToolPencilBtn', 'pencil'],
            ['pxToolEraserBtn', 'eraser'],
            ['pxToolLineBtn', 'line'],
            ['pxToolRectBtn', 'rect'],
            ['pxToolFillBtn', 'fill'],
            ['pxToolPickerBtn', 'eyedropper']
        ];
        for (const [id, name] of toolButtons) {
            const btn = $(id);
            if (!btn) continue;
            const active = name === tool;
            btn.classList.toggle('active', active);
            btn.setAttribute('aria-pressed', String(active));
        }
        updatePxStatus();
    }

    function pxSetColor(hex, alpha = pxState.alpha) {
        const normalized = pxNormalizeHex(hex);
        if (!normalized) return;
        pxState.color = normalized;
        pxState.alpha = boundedInt(alpha, 0, 255, 255);
        if ($('pxColorInput')) $('pxColorInput').value = normalized;
        if ($('pxHexInput')) $('pxHexInput').value = normalized;
        if ($('pxAlphaInput')) $('pxAlphaInput').value = String(pxState.alpha);
        if ($('pxAlphaLabel')) $('pxAlphaLabel').textContent = Math.round(pxState.alpha / 255 * 100) + '%';
        document.querySelectorAll('#pixelStudioDialog .px-swatch').forEach(sw => {
            sw.classList.toggle('active', sw.dataset.color === normalized);
        });
    }

    function syncPxSizeInputs() {
        if ($('pxWidthInput')) $('pxWidthInput').value = pxState.width;
        if ($('pxHeightInput')) $('pxHeightInput').value = pxState.height;
        document.querySelectorAll('#pixelStudioDialog .px-preset-btn').forEach(btn => {
            btn.classList.toggle('active', Number(btn.dataset.w) === pxState.width && Number(btn.dataset.h) === pxState.height);
        });
    }

    function updatePxStatus() {
        const el = $('pxCanvasStatus');
        if (!el) return;
        const pos = pxState.hover ? `Pixel (${pxState.hover.x}, ${pxState.hover.y})` : 'Hover canvas to inspect';
        const tip = pxState.tool === 'rect' ? ' · Shift = hollow outline' : pxState.tool === 'pencil' ? ' · Right-click = erase · Alt-click = pick' : '';
        el.textContent = `${pxState.width} × ${pxState.height} px · ${pxState.tool} · ${pos}${tip}`;
    }

    function pxPreviewOverlayPoints() {
        if (!pxState.drawing || !pxState.dragStart || !pxState.dragEnd) return null;
        if (pxState.tool === 'line') {
            return pxBresenhamPoints(pxState.dragStart.x, pxState.dragStart.y, pxState.dragEnd.x, pxState.dragEnd.y);
        }
        if (pxState.tool === 'rect') {
            return pxRectPoints(pxState.dragStart.x, pxState.dragStart.y, pxState.dragEnd.x, pxState.dragEnd.y, pxState.dragShift);
        }
        return null;
    }

    function renderPxCanvas() {
        const cv = $('pxCanvas');
        if (!cv) return;
        const w = pxState.width, h = pxState.height;
        const maxStage = 384;
        const cell = Math.max(4, Math.min(28, Math.floor(maxStage / Math.max(w, h))));
        pxState.cellPx = cell;
        const cw = w * cell, ch = h * cell;
        if (cv.width !== cw) cv.width = cw;
        if (cv.height !== ch) cv.height = ch;
        cv.style.width = cw + 'px';
        cv.style.height = ch + 'px';

        const c = cv.getContext('2d');
        c.imageSmoothingEnabled = false;
        // Checkerboard background
        for (let y = 0; y < h; y++) {
            for (let x = 0; x < w; x++) {
                c.fillStyle = ((x + y) & 1) === 0 ? '#2b2e38' : '#23262f';
                c.fillRect(x * cell, y * cell, cell, cell);
                const i = (y * w + x) * 4;
                const a = pxState.pixels[i + 3];
                if (a > 0) {
                    c.fillStyle = `rgba(${pxState.pixels[i]},${pxState.pixels[i + 1]},${pxState.pixels[i + 2]},${(a / 255).toFixed(3)})`;
                    c.fillRect(x * cell, y * cell, cell, cell);
                }
            }
        }
        // Live shape preview for Line / Rect
        const previewPts = pxPreviewOverlayPoints();
        if (previewPts) {
            const rgba = pxState.eraseDrag ? [0, 0, 0, 0] : pxHexToRgba(pxState.color, pxState.alpha);
            const drawPt = (x, y) => {
                if (x < 0 || y < 0 || x >= w || y >= h) return;
                c.fillStyle = pxState.eraseDrag
                    ? 'rgba(232, 93, 117, 0.45)'
                    : `rgba(${rgba[0]},${rgba[1]},${rgba[2]},${Math.max(0.35, rgba[3] / 255).toFixed(3)})`;
                c.fillRect(x * cell, y * cell, cell, cell);
            };
            for (const [x, y] of previewPts) {
                drawPt(x, y);
                if (pxState.mirrorX) drawPt(w - 1 - x, y);
                if (pxState.mirrorY) drawPt(x, h - 1 - y);
                if (pxState.mirrorX && pxState.mirrorY) drawPt(w - 1 - x, h - 1 - y);
            }
        }
        // Crisp pixel grid lines
        if (pxState.showGrid && cell >= 6) {
            c.strokeStyle = 'rgba(255, 255, 255, 0.09)';
            c.lineWidth = 1;
            for (let x = 0; x <= w; x++) {
                c.beginPath(); c.moveTo(x * cell + 0.5, 0); c.lineTo(x * cell + 0.5, ch); c.stroke();
            }
            for (let y = 0; y <= h; y++) {
                c.beginPath(); c.moveTo(0, y * cell + 0.5); c.lineTo(cw, y * cell + 0.5); c.stroke();
            }
        }
        // Symmetry center guides
        if (pxState.mirrorX) {
            c.strokeStyle = 'rgba(120, 183, 255, 0.65)';
            c.lineWidth = 1.5;
            c.beginPath(); c.moveTo(cw / 2, 0); c.lineTo(cw / 2, ch); c.stroke();
        }
        if (pxState.mirrorY) {
            c.strokeStyle = 'rgba(120, 183, 255, 0.65)';
            c.lineWidth = 1.5;
            c.beginPath(); c.moveTo(0, ch / 2); c.lineTo(cw, ch / 2); c.stroke();
        }
        // Hover pixel outline
        if (pxState.hover) {
            c.strokeStyle = '#ffd75e';
            c.lineWidth = 1.5;
            c.strokeRect(pxState.hover.x * cell + 0.5, pxState.hover.y * cell + 0.5, cell - 1, cell - 1);
        }
    }

    function renderPxPreview() {
        const pv = $('pxPreviewCanvas');
        if (!pv) return;
        const w = pxState.width, h = pxState.height;
        const scale = Math.max(1, Math.min(4, Math.floor(96 / Math.max(w, h))));
        const pw = w * scale, ph = h * scale;
        if (pv.width !== pw) pv.width = pw;
        if (pv.height !== ph) pv.height = ph;
        pv.style.width = pw + 'px';
        pv.style.height = ph + 'px';
        const c = pv.getContext('2d');
        c.clearRect(0, 0, pw, ph);
        c.imageSmoothingEnabled = false;
        for (let y = 0; y < h; y++) {
            for (let x = 0; x < w; x++) {
                const i = (y * w + x) * 4;
                const a = pxState.pixels[i + 3];
                if (a === 0) continue;
                c.fillStyle = `rgba(${pxState.pixels[i]},${pxState.pixels[i + 1]},${pxState.pixels[i + 2]},${(a / 255).toFixed(3)})`;
                c.fillRect(x * scale, y * scale, scale, scale);
            }
        }
        if ($('pxPreviewScale')) $('pxPreviewScale').textContent = `${w}×${h} px (${scale}× preview)`;
    }

    function renderPxAll() {
        renderPxCanvas();
        renderPxPreview();
        updatePxStatus();
    }

    function renderPxRecentColors() {
        const host = $('pxRecentSwatches');
        if (!host) return;
        host.replaceChildren();
        pxState.recentColors.forEach(hex => {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'px-swatch' + (pxState.color === hex ? ' active' : '');
            btn.dataset.color = hex;
            btn.title = hex;
            btn.style.background = hex;
            btn.onclick = () => pxSetColor(hex, 255);
            host.append(btn);
        });
    }

    function pxEventCell(e) {
        const cv = $('pxCanvas');
        if (!cv) return null;
        const rect = cv.getBoundingClientRect();
        const scaleX = cv.width / Math.max(1, rect.width || cv.width);
        const scaleY = cv.height / Math.max(1, rect.height || cv.height);
        const cx = Math.floor(((e.clientX - rect.left) * scaleX) / Math.max(1, pxState.cellPx));
        const cy = Math.floor(((e.clientY - rect.top) * scaleY) / Math.max(1, pxState.cellPx));
        if (cx < 0 || cy < 0 || cx >= pxState.width || cy >= pxState.height) return null;
        return { x: cx, y: cy };
    }

    function pxSampleCell(x, y) {
        const [r, g, b, a] = pxGetPixel(x, y);
        if (a === 0) {
            pxSetTool('eraser');
            return;
        }
        const hex = pxRgbaToHex(r, g, b);
        pxSetColor(hex, a);
        pxRememberColor(hex);
        pxSetTool('pencil');
    }

    function openPixelStudio(options = {}) {
        const dialog = $('pixelStudioDialog');
        if (!dialog) return;
        const brush = options.brush || null;
        pxState.editingBrushChar = brush ? brush.char : null;
        pxState.preferImageLayer = Boolean(options.asImageLayer);

        if (brush) {
            const w = boundedInt(brush.width || brush.imageObj?.naturalWidth || 18, 1, 128, 18);
            const h = boundedInt(brush.height || brush.imageObj?.naturalHeight || 18, 1, 128, 18);
            pxState.width = w;
            pxState.height = h;
            pxState.pixels = new Uint8ClampedArray(w * h * 4);
            const copyImageToPixels = img => {
                const off = document.createElement('canvas');
                off.width = w; off.height = h;
                const octx = off.getContext('2d');
                octx.imageSmoothingEnabled = false;
                octx.drawImage(img, 0, 0, w, h);
                const imgData = typeof octx.getImageData === 'function' ? octx.getImageData(0, 0, w, h) : null;
                if (imgData?.data && imgData.data.length === w * h * 4) {
                    pxState.pixels = new Uint8ClampedArray(imgData.data);
                }
            };
            if (brush.imageObj && (brush.imageObj.complete === undefined || (brush.imageObj.complete && brush.imageObj.naturalWidth > 0))) {
                copyImageToPixels(brush.imageObj);
            } else if (brush.content) {
                const tmp = new Image();
                const expectedChar = brush.char;
                tmp.onload = () => {
                    if (!pxState.open || pxState.editingBrushChar !== expectedChar) return;
                    copyImageToPixels(tmp);
                    pxState.history = [];
                    pxState.historyIndex = -1;
                    pxPushHistory();
                    renderPxAll();
                };
                tmp.src = brush.content;
            }
            if ($('pxStudioTitle')) $('pxStudioTitle').textContent = `Edit Texture (${brush.char})`;
            if ($('pxNameInput')) $('pxNameInput').value = (brush.filename || brushAssetId(brush).split(':').pop() || 'custom_texture').replace(/\.png$/i, '');
            if ($('pxSaveBrushBtn')) $('pxSaveBrushBtn').textContent = `Update brush (${brush.char})`;
        } else {
            const layer = layers[currentLayerIndex];
            const defW = boundedInt(options.width ?? layer?.renderW ?? 18, 1, 128, 18);
            const defH = boundedInt(options.height ?? layer?.renderH ?? 18, 1, 128, 18);
            pxState.width = defW;
            pxState.height = defH;
            pxState.pixels = new Uint8ClampedArray(defW * defH * 4);
            if ($('pxStudioTitle')) $('pxStudioTitle').textContent = options.asImageLayer ? 'Draw Custom Image' : 'Draw Custom Texture Brush';
            if ($('pxNameInput')) $('pxNameInput').value = 'custom_tile_' + (customBrushes.length + 1);
            if ($('pxSaveBrushBtn')) $('pxSaveBrushBtn').textContent = 'Save as Texture Brush';
        }

        pxState.history = [];
        pxState.historyIndex = -1;
        pxState.drawing = false;
        pxState.dragStart = null;
        pxState.dragEnd = null;
        pxState.hover = null;
        pxPushHistory();
        syncPxSizeInputs();
        pxSetTool('pencil');
        pxSetColor(pxState.color, pxState.alpha);
        renderPxRecentColors();
        renderPxAll();

        pxState.open = true;
        if (typeof dialog.showModal === 'function') {
            if (!dialog.open) dialog.showModal();
        } else {
            dialog.open = true;
        }
    }

    function closePixelStudio() {
        const dialog = $('pixelStudioDialog');
        pxState.open = false;
        pxState.drawing = false;
        pxState.dragStart = null;
        pxState.dragEnd = null;
        if (dialog) {
            if (typeof dialog.close === 'function') {
                if (dialog.open) dialog.close();
            } else {
                dialog.open = false;
            }
        }
    }

    function savePixelStudioTexture({ asImageLayer = false } = {}) {
        if (!pxHasVisiblePixels()) {
            setStatus('Draw at least one visible pixel before saving.');
            if ($('pxCanvasStatus')) $('pxCanvasStatus').textContent = 'Canvas is empty — draw at least one pixel first.';
            return null;
        }
        const rawName = String($('pxNameInput')?.value || 'custom_texture').trim().replace(/\.png$/i, '');
        const safeName = rawName.replace(/[^a-zA-Z0-9_-]+/g, '_').replace(/^_+|_+$/g, '') || 'custom_texture';
        const filename = safeName + '.png';
        const dataUrl = pxExportPngDataUrl();
        const w = pxState.width, h = pxState.height;

        let brush = pxState.editingBrushChar ? customBrushes.find(b => b.char === pxState.editingBrushChar) : null;
        if (brush) {
            brush.content = dataUrl;
            brush.filename = filename;
            brush.width = w;
            brush.height = h;
            if (!brush.font) brush.font = AUTO_BRUSH_FONT;
            if (!brush.glyph) brush.glyph = autoBrushGlyph(brush.char);
            loadBrushImage(brush);
            selectBrush(brush.char);
            editBrush(brush);
        } else {
            const char = nextBrushChar();
            if (!char) {
                setStatus('No free grid tokens remain (maximum 58 custom textures).');
                return null;
            }
            brush = {
                char,
                assetId: nextAssetId(filename),
                type: 'texture',
                content: dataUrl,
                filename,
                font: AUTO_BRUSH_FONT,
                glyph: autoBrushGlyph(char),
                width: w,
                height: h,
                imageObj: null
            };
            customBrushes.push(brush);
            loadBrushImage(brush);
            selectBrush(char);
        }

        if (asImageLayer) {
            const grid = createEmptyGrid(gridWidth, gridHeight).map(r => r.slice());
            grid[0][0] = brush.char;
            layers.push({
                name: 'Image: ' + safeName.slice(0, 24),
                image: true,
                visible: true,
                locked: false,
                buttons: [],
                grid,
                cellW: 18,
                cellH: 18,
                renderW: w,
                renderH: h,
                offsetX: 0,
                offsetY: 0
            });
            currentLayerIndex = layers.length - 1;
            updateLayerDropdown();
            updateLayerInputs();
            setEditorTool('move');
        }

        refresh();
        recordHistory();
        closePixelStudio();
        setStatus(asImageLayer
            ? `Created custom image layer “${safeName}” (${w}×${h} px). Drag it with the Move tool.`
            : `Saved custom texture brush “${brush.char}” (${w}×${h} px). Click the canvas to paint.`);
        return brush;
    }

    function setupPixelStudio() {
        const dialog = $('pixelStudioDialog');
        if (!dialog) return;

        // Build size presets
        const presetRow = $('pxPresetRow');
        if (presetRow) {
            presetRow.replaceChildren();
            PX_SIZE_PRESETS.forEach(([w, h]) => {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.className = 'preset-chip px-preset-btn';
                btn.dataset.w = String(w);
                btn.dataset.h = String(h);
                btn.textContent = `${w}×${h}`;
                btn.onclick = () => pxResizeCanvas(w, h);
                presetRow.append(btn);
            });
        }

        // Build default Minecraft GUI + accent palette
        const paletteHost = $('pxPaletteSwatches');
        if (paletteHost) {
            paletteHost.replaceChildren();
            PX_DEFAULT_PALETTE.forEach(hex => {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.className = 'px-swatch';
                btn.dataset.color = hex;
                btn.title = hex;
                btn.style.background = hex;
                btn.onclick = () => { pxSetColor(hex, 255); if (pxState.tool === 'eraser' || pxState.tool === 'eyedropper') pxSetTool('pencil'); };
                paletteHost.append(btn);
            });
        }

        // Entry buttons in main editor
        $('openPixelStudioBtn')?.addEventListener('click', () => openPixelStudio());
        $('drawImageLayerBtn')?.addEventListener('click', () => openPixelStudio({ asImageLayer: true, width: 32, height: 32 }));
        $('editBrushPixelsBtn')?.addEventListener('click', () => {
            const brush = customBrushes.find(b => b.char === (editingBrush || currentBrushRaw));
            if (brush) openPixelStudio({ brush });
            else openPixelStudio();
        });

        // Dialog header/footer buttons
        $('pxCloseBtn')?.addEventListener('click', closePixelStudio);
        dialog.addEventListener('close', () => { pxState.open = false; pxState.drawing = false; });
        $('pxSaveBrushBtn')?.addEventListener('click', () => savePixelStudioTexture({ asImageLayer: false }));
        $('pxSaveImageBtn')?.addEventListener('click', () => savePixelStudioTexture({ asImageLayer: true }));
        $('pxDownloadPngBtn')?.addEventListener('click', () => {
            if (!pxHasVisiblePixels()) return;
            const rawName = String($('pxNameInput')?.value || 'custom_texture').trim().replace(/\.png$/i, '') || 'custom_texture';
            const link = document.createElement('a');
            link.download = rawName + '.png';
            link.href = pxExportPngDataUrl();
            link.click();
        });

        // Size inputs
        $('pxWidthInput')?.addEventListener('change', e => pxResizeCanvas(e.target.value, pxState.height));
        $('pxHeightInput')?.addEventListener('change', e => pxResizeCanvas(pxState.width, e.target.value));

        // Tools
        [
            ['pxToolPencilBtn', 'pencil'],
            ['pxToolEraserBtn', 'eraser'],
            ['pxToolLineBtn', 'line'],
            ['pxToolRectBtn', 'rect'],
            ['pxToolFillBtn', 'fill'],
            ['pxToolPickerBtn', 'eyedropper']
        ].forEach(([id, tool]) => $(id)?.addEventListener('click', () => pxSetTool(tool)));

        // Options & transforms
        $('pxBrushSize')?.addEventListener('change', e => { pxState.brushSize = boundedInt(e.target.value, 1, 5, 1); });
        $('pxMirrorX')?.addEventListener('change', e => { pxState.mirrorX = Boolean(e.target.checked); renderPxCanvas(); });
        $('pxMirrorY')?.addEventListener('change', e => { pxState.mirrorY = Boolean(e.target.checked); renderPxCanvas(); });
        $('pxGridToggle')?.addEventListener('change', e => { pxState.showGrid = Boolean(e.target.checked); renderPxCanvas(); });
        $('pxUndoBtn')?.addEventListener('click', pxUndo);
        $('pxRedoBtn')?.addEventListener('click', pxRedo);
        $('pxFlipHBtn')?.addEventListener('click', () => pxTransform('flipH'));
        $('pxFlipVBtn')?.addEventListener('click', () => pxTransform('flipV'));
        $('pxRotateBtn')?.addEventListener('click', () => pxTransform('rotateCW'));
        $('pxClearBtn')?.addEventListener('click', () => pxTransform('clear'));

        // Quick starter templates
        $('pxTplSlotBtn')?.addEventListener('click', () => pxApplyTemplate('slot'));
        $('pxTplPanelBtn')?.addEventListener('click', () => pxApplyTemplate('panel'));
        $('pxTplButtonBtn')?.addEventListener('click', () => pxApplyTemplate('button'));

        // Color controls
        $('pxColorInput')?.addEventListener('input', e => pxSetColor(e.target.value, pxState.alpha));
        $('pxHexInput')?.addEventListener('change', e => {
            const hex = pxNormalizeHex(e.target.value);
            if (hex) pxSetColor(hex, pxState.alpha);
            else e.target.value = pxState.color;
        });
        $('pxAlphaInput')?.addEventListener('input', e => pxSetColor(pxState.color, Number(e.target.value)));

        // Canvas pointer interactions
        const cv = $('pxCanvas');
        if (cv) {
            cv.addEventListener('contextmenu', e => e.preventDefault());
            cv.addEventListener('mousedown', e => {
                if (!pxState.open) return;
                const cell = pxEventCell(e);
                if (!cell) return;
                e.preventDefault();
                if (e.altKey || pxState.tool === 'eyedropper') {
                    pxSampleCell(cell.x, cell.y);
                    renderPxAll();
                    return;
                }
                const erase = e.button === 2 || pxState.tool === 'eraser';
                const rgba = erase ? [0, 0, 0, 0] : pxHexToRgba(pxState.color, pxState.alpha);
                if (!erase) pxRememberColor(pxState.color);

                if (pxState.tool === 'fill' && e.button !== 2) {
                    const filled = pxFloodFill(cell.x, cell.y, rgba);
                    if (filled > 0) { pxPushHistory(); renderPxAll(); }
                    return;
                }
                pxState.drawing = true;
                pxState.eraseDrag = erase;
                pxState.dragStart = { ...cell };
                pxState.dragEnd = { ...cell };
                pxState.dragShift = Boolean(e.shiftKey);
                pxState.lastPt = { ...cell };
                if (pxState.tool === 'pencil' || pxState.tool === 'eraser' || e.button === 2) {
                    pxPlotWithSymmetry(cell.x, cell.y, rgba);
                }
                renderPxAll();
            });
            cv.addEventListener('mousemove', e => {
                if (!pxState.open) return;
                const cell = pxEventCell(e);
                pxState.hover = cell;
                if (pxState.drawing && cell) {
                    pxState.dragEnd = { ...cell };
                    pxState.dragShift = Boolean(e.shiftKey);
                    if (pxState.tool === 'pencil' || pxState.tool === 'eraser' || pxState.eraseDrag) {
                        const rgba = pxState.eraseDrag ? [0, 0, 0, 0] : pxHexToRgba(pxState.color, pxState.alpha);
                        const prev = pxState.lastPt || cell;
                        for (const [x, y] of pxBresenhamPoints(prev.x, prev.y, cell.x, cell.y)) {
                            pxPlotWithSymmetry(x, y, rgba);
                        }
                        pxState.lastPt = { ...cell };
                    }
                    renderPxAll();
                } else {
                    renderPxCanvas();
                    updatePxStatus();
                }
            });
            cv.addEventListener('mouseleave', () => {
                pxState.hover = null;
                if (pxState.open) { renderPxCanvas(); updatePxStatus(); }
            });
        }

        const finishPxStroke = () => {
            if (!pxState.drawing) return;
            const pts = pxPreviewOverlayPoints();
            if (pts) {
                const rgba = pxState.eraseDrag ? [0, 0, 0, 0] : pxHexToRgba(pxState.color, pxState.alpha);
                for (const [x, y] of pts) {
                    pxPlotWithSymmetry(x, y, rgba, 1);
                }
            }
            pxState.drawing = false;
            pxState.eraseDrag = false;
            pxState.dragStart = null;
            pxState.dragEnd = null;
            pxState.lastPt = null;
            pxPushHistory();
            renderPxAll();
        };
        window.addEventListener('mouseup', finishPxStroke);

        // Keyboard shortcuts scoped to Pixel Studio while open
        window.addEventListener('keydown', e => {
            if (!pxState.open) return;
            const target = e.target;
            if (target?.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target?.tagName || '')) return;
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
                e.preventDefault();
                if (e.shiftKey) pxRedo(); else pxUndo();
                return;
            }
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y') {
                e.preventDefault(); pxRedo(); return;
            }
            if (!e.ctrlKey && !e.metaKey && !e.altKey) {
                const map = { b: 'pencil', p: 'pencil', e: 'eraser', l: 'line', g: 'rect', f: 'fill', i: 'eyedropper' };
                const t = map[e.key.toLowerCase()];
                if (t) { e.preventDefault(); pxSetTool(t); }
            }
        });
    }
    setupPixelStudio();
