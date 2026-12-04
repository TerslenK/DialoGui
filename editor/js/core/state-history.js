
    let screens = [{ id: "s1", name: "Screen 1", externalId: "dialo_gui:screen_1", data: null }], activeScreen = 0;
    let labels = [];
    let itemBodies = [];
    let selectedItemBody = -1;
    let itemBodyDrag = null;
    let itemBodyMode = false;
    let selectedLabel = -1;
    let labelDrag = null;
    let labelMode = false;
    let editingBrush = null;
    let itemDefs = [];
    let jeiState = null;
    let buttonTool = false;
    let selectedButton = null;
    let buttonDrag = null;
    let dialogConfig = null;   // assigned below once defaultDialog() is available
    const exportOptions = {
        mode: 'full',
        header: false,
        guiVar: 'guiBuilder',
        iconVar: 'icons',
        packageName: 'com.example.plugin.ui',
        className: '',
        resourcePath: '/dialogs/layout.dialog'
    };
    const $ = id => document.getElementById(id);
    let previewMode = false;
    let showGrid = true;
    let viewZoom = 2;
    let activeTool = 'paint';
    // The ruler is a temporary canvas overlay and is never included in project data or exports.
    // A measurement remembers the active layer grid at the time it was taken so its cell units stay stable.
    let rulerDrag = null;
    let rulerMeasurement = null;
    let rectDrag = null;
    let spacePanHeld = false;
    let panGesture = null;
    let creatingTexture = false;
    const inspectorTabs = ['component', 'grid', 'dialog'];
    const HISTORY_LIMIT = 100;
    const HISTORY_BYTE_LIMIT = 32 * 1024 * 1024;
    const MAX_LAYER_GRID_CELLS = 200;

    function layerRows(layer) {
        return Array.isArray(layer?.grid) && layer.grid.length > 0 ? layer.grid.length : gridHeight;
    }
    function layerCols(layer) {
        return Array.isArray(layer?.grid) && layer.grid.length > 0 && Array.isArray(layer.grid[0])
            ? layer.grid[0].length
            : gridWidth;
    }
    function canvasReferenceBounds(targetLayers = layers, baseW = gridWidth, baseH = gridHeight) {
        let width = 0, height = 0;
        for (const l of (targetLayers || [])) {
            if (!l) continue;
            const cellW = Math.max(1, Number(l.cellW) || 18);
            const cellH = Math.max(1, Number(l.cellH) || 18);
            const ox = Number(l.offsetX) || 0;
            const oy = Number(l.offsetY) || 0;
            if (l.image) {
                width = Math.max(width, ox + (Number(l.renderW) || 0));
                height = Math.max(height, oy + (Number(l.renderH) || 0));
            } else if (!l.bar && !l.row && !l.rowFrame) {
                width = Math.max(width, ox + baseW * cellW);
                height = Math.max(height, oy + baseH * cellH);
                if (Array.isArray(l.grid)) {
                    for (let y = 0; y < l.grid.length; y++) {
                        const row = l.grid[y];
                        if (!Array.isArray(row)) continue;
                        for (let x = 0; x < row.length; x++) {
                            if (row[x] !== ' ') {
                                width = Math.max(width, ox + (x + 1) * cellW);
                                height = Math.max(height, oy + (y + 1) * cellH);
                            }
                        }
                    }
                }
            }
        }
        return { width: width || baseW * 18, height: height || baseH * 18 };
    }
    function layerFittedCols(layer, targetLayers = layers, baseW = gridWidth, baseH = gridHeight) {
        if (!layer || layer.image || layer.bar || layer.row || layer.rowFrame) return layerCols(layer);
        const ref = canvasReferenceBounds(targetLayers, baseW, baseH);
        const cellW = Math.max(1, Number(layer.cellW) || 18);
        const fit = Math.floor((ref.width - (Number(layer.offsetX) || 0)) / cellW);
        return Math.min(MAX_LAYER_GRID_CELLS, Math.max(baseW, layerCols(layer), fit));
    }
    function layerFittedRows(layer, targetLayers = layers, baseW = gridWidth, baseH = gridHeight) {
        if (!layer || layer.image || layer.bar || layer.row || layer.rowFrame) return layerRows(layer);
        const ref = canvasReferenceBounds(targetLayers, baseW, baseH);
        const cellH = Math.max(1, Number(layer.cellH) || 18);
        const fit = Math.floor((ref.height - (Number(layer.offsetY) || 0)) / cellH);
        return Math.min(MAX_LAYER_GRID_CELLS, Math.max(baseH, layerRows(layer), fit));
    }
    function ensureLayerGridSize(layer, minCols, minRows) {
        if (!layer || !Array.isArray(layer.grid)) return;
        const targetCols = Math.min(MAX_LAYER_GRID_CELLS, Math.max(layerCols(layer), minCols, gridWidth));
        const targetRows = Math.min(MAX_LAYER_GRID_CELLS, Math.max(layerRows(layer), minRows, gridHeight));
        for (let y = 0; y < layer.grid.length; y++) {
            while (layer.grid[y].length < targetCols) layer.grid[y].push(' ');
        }
        while (layer.grid.length < targetRows) {
            layer.grid.push(Array(targetCols).fill(' '));
        }
    }
    function layerVisualBounds(layer) {
        if (!layer) return null;
        if (layer.bar) {
            const w = Math.max(1, (layer.bar.segments - 1) * layer.cellW + layer.renderW);
            return { x: layer.offsetX, y: layer.offsetY, w, h: layer.renderH, hasTiles: true };
        }
        if (layer.row) {
            const w = Math.max(1, (layer.row.count - 1) * layer.cellW + layer.renderW);
            return { x: layer.offsetX, y: layer.offsetY, w, h: layer.renderH, hasTiles: true };
        }
        if (layer.image) {
            return { x: layer.offsetX, y: layer.offsetY, w: layer.renderW, h: layer.renderH, hasTiles: true };
        }
        let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
        const rows = Array.isArray(layer.grid) ? layer.grid.length : 0;
        for (let y = 0; y < rows; y++) {
            const row = layer.grid[y];
            if (!Array.isArray(row)) continue;
            for (let x = 0; x < row.length; x++) {
                if (row[x] === ' ') continue;
                const left = layer.offsetX + x * layer.cellW + (layer.cellW - layer.renderW) / 2;
                const top = layer.offsetY + y * layer.cellH + (layer.cellH - layer.renderH) / 2;
                minX = Math.min(minX, left);
                minY = Math.min(minY, top);
                maxX = Math.max(maxX, left + layer.renderW);
                maxY = Math.max(maxY, top + layer.renderH);
            }
        }
        if (Number.isFinite(minX)) {
            return { x: minX, y: minY, w: maxX - minX, h: maxY - minY, hasTiles: true };
        }
        return {
            x: layer.offsetX,
            y: layer.offsetY,
            w: layerFittedCols(layer) * layer.cellW,
            h: layerFittedRows(layer) * layer.cellH,
            hasTiles: false
        };
    }
    const editHistory = { entries: [], index: -1, bytes: 0, group: null, restoring: false };
    let projectEpoch = 0;

    const AUTOSAVE_DELAY = 700;
    const autosave = {
        db: null, started: false, ready: false, paused: false, pending: null,
        current: null, saved: null, savedAt: null, edited: false,
        timer: null, writing: null, startup: null, connecting: false,
        key: null
    };
    function autosaveStatus(message, state = 'pending') {
        $('autosaveStatus').textContent = message;
        $('autosaveStatus').dataset.state = state;
        $('retryAutosaveBtn').hidden = state !== 'error';
    }
    function autosaveFailure(error) {
        const reason = error?.name === 'QuotaExceededError' ? 'Storage full' : 'Autosave unavailable';
        autosaveStatus(reason + ' · Save Project for a backup', 'error');
        $('autosaveStatus').title = error?.message || reason;
    }
    function savedStatus() {
        $('autosaveStatus').title = '';
        const time = autosave.savedAt ? new Date(autosave.savedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
        autosaveStatus('Saved locally' + (time ? ' · ' + time : ''), 'saved');
    }
    function openAutosaveDatabase() {
        return new Promise((resolve, reject) => {
            let request, settled = false;
            const timeout = setTimeout(() => fail(new Error('Local storage did not respond. Close other editor tabs and retry.')), 5000);
            const fail = error => {
                if (settled) return;
                settled = true; clearTimeout(timeout); reject(error);
            };
            try {
                if (!window.indexedDB) throw new Error('This browser does not allow local autosave here.');
                request = window.indexedDB.open('dialogui-grid-editor', 1);
                request.onupgradeneeded = () => {
                    if (!request.result.objectStoreNames.contains('sessions')) request.result.createObjectStore('sessions');
                };
                request.onerror = () => fail(request.error);
                request.onblocked = () => fail(new Error('Another editor tab is blocking local storage. Close it and retry.'));
                request.onsuccess = () => {
                    if (settled) { request.result.close(); return; }
                    settled = true; clearTimeout(timeout); resolve(request.result);
                };
            } catch (error) { fail(error); }
        });
    }
    function autosaveTransaction(db, mode, record) {
        return new Promise((resolve, reject) => {
            try {
                const transaction = db.transaction('sessions', mode);
                const store = transaction.objectStore('sessions');
                const request = mode === 'readonly' ? store.get(autosave.key) : store.put(record, autosave.key);
                // Request success is not enough: a later transaction abort must
                // never be reported as a saved project.
                transaction.oncomplete = () => resolve(request.result);
                transaction.onabort = () => reject(transaction.error || request.error || new Error('Local save was interrupted.'));
                transaction.onerror = () => {}; // The default abort reports the failure above.
            } catch (error) { reject(error); }
        });
    }
    function queueAutosave() {
        clearTimeout(autosave.timer); autosave.timer = null;
        if (!autosave.ready || autosave.paused) return;
        if (autosave.current === autosave.saved && !autosave.writing) { savedStatus(); return; }
        if (!autosave.edited) { autosaveStatus('Autosave ready'); return; }
        autosaveStatus(autosave.writing ? 'Saving…' : 'Changes not saved yet');
        autosave.timer = setTimeout(() => { void flushAutosave(); }, AUTOSAVE_DELAY);
    }
    function scheduleAutosave() {
        if (!autosave.started) return;
        const snapshot = JSON.stringify(projectData());
        if (snapshot === autosave.current) return;
        autosave.current = snapshot; autosave.edited = true;
        queueAutosave();
    }
    async function flushAutosave() {
        clearTimeout(autosave.timer); autosave.timer = null;
        if (autosave.writing) return autosave.writing;
        if (!autosave.ready || autosave.paused || !autosave.edited || autosave.current === autosave.saved) return;
        const save = async () => {
            try {
                // Serialize writes and drain the newest state, so an older,
                // slower save cannot overwrite a subsequent Undo or edit.
                while (autosave.ready && !autosave.paused && autosave.current !== autosave.saved) {
                    const record = { version: 1, savedAt: new Date().toISOString(), project: autosave.current };
                    autosaveStatus('Saving…');
                    await autosaveTransaction(autosave.db, 'readwrite', record);
                    autosave.saved = record.project; autosave.savedAt = record.savedAt;
                }
                if (autosave.current === autosave.saved) savedStatus();
            } catch (error) { autosaveFailure(error); }
        };
        autosave.writing = save();
        try { await autosave.writing; }
        finally { autosave.writing = null; }
    }
    async function connectAutosave() {
        if (autosave.connecting) return;
        autosave.connecting = true; autosave.ready = false;
        autosaveStatus('Checking saved session…');
        try {
            autosave.db?.close();
            const db = await openAutosaveDatabase();
            autosave.db = db;
            db.onversionchange = () => {
                db.close();
                if (autosave.db !== db) return;
                autosave.db = null; autosave.ready = false;
                autosaveFailure(new Error('Local storage changed in another tab. Retry to reconnect.'));
            };
            const record = await autosaveTransaction(db, 'readonly');
            if (autosave.db !== db) throw new Error('Local storage connection closed. Retry to reconnect.');
            autosave.ready = true;
            if (record !== undefined) {
                // Keep the current editor untouched until the user chooses.
                autosave.paused = true; autosave.pending = { record, data: null };
                try {
                    if (record?.version !== 1 || typeof record.project !== 'string' ||
                        typeof record.savedAt !== 'string' || !Number.isFinite(Date.parse(record.savedAt))) throw new Error('Invalid recovery record.');
                    autosave.pending.data = validateProjectFile(JSON.parse(record.project));
                    $('recoveryMessage').textContent = 'Saved session from ' + new Date(record.savedAt).toLocaleString() + '. Restore it, or keep your current project. Autosave is paused until you choose.';
                } catch {
                    $('recoveryMessage').textContent = 'The saved session could not be read. You can download its saved copy. Choose Keep current project to replace it and resume autosave.';
                }
                $('restoreSessionBtn').disabled = !autosave.pending.data;
                $('recoveryBanner').hidden = false;
                autosaveStatus('Recovery choice needed');
            } else {
                autosave.paused = false; autosave.pending = null;
                autosave.saved = null; autosave.savedAt = null;
                $('recoveryBanner').hidden = true;
                queueAutosave();
            }
        } catch (error) { autosaveFailure(error); }
        finally { autosave.connecting = false; }
    }
    function resolveRecovery(restore) {
        const pending = autosave.pending;
        if (!pending || (restore && !pending.data)) return;
        if (restore) {
            // Opening a recovered project participates in Undo like a JSON import.
            loadProject(JSON.parse(JSON.stringify(pending.data)));
            autosave.saved = pending.record.project; autosave.savedAt = pending.record.savedAt;
            setStatus('Saved session restored. Undo returns to your previous project.');
        }
        autosave.pending = null; autosave.paused = false; autosave.edited = true;
        $('recoveryBanner').hidden = true;
        // Keeping a blank project is also an explicit choice to replace the old save.
        queueAutosave();
    }
    function setupAutosave() {
        autosave.started = true;
        autosave.current = JSON.stringify(projectData());
        autosave.key = window.location?.pathname || 'GridEditor.html';
        $('restoreSessionBtn').onclick = () => resolveRecovery(true);
        $('keepCurrentSessionBtn').onclick = () => resolveRecovery(false);
        $('downloadRecoveryBtn').onclick = () => {
            const record = autosave.pending?.record;
            if (record === undefined) return;
            try {
                const bytes = typeof record?.project === 'string' ? record.project : JSON.stringify(record, null, 2);
                downloadFile(bytes, 'application/json', 'dialogui-recovered-project.json');
            } catch (error) { setStatus('Could not download the saved copy: ' + error.message); }
        };
        $('retryAutosaveBtn').onclick = () => {
            if (autosave.ready && autosave.db) return flushAutosave();
            return autosave.startup = connectAutosave();
        };
        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'hidden') void flushAutosave();
        });
        window.addEventListener('pagehide', () => { void flushAutosave(); });
        window.addEventListener('beforeunload', event => {
            if (autosave.edited && (autosave.current !== autosave.saved || autosave.writing)) {
                void flushAutosave();
                event.preventDefault(); event.returnValue = '';
            }
        });
        autosave.startup = connectAutosave();
    }

    function historyEntry(project = JSON.stringify(projectData())) {
        return { project, selection: { currentLayerIndex, currentBrushRaw, selectedLabel, labelMode, activeTool } };
    }
    function updateHistoryButtons() {
        $('undoBtn').disabled = editHistory.index <= 0;
        $('redoBtn').disabled = editHistory.index >= editHistory.entries.length - 1;
    }
    function initializeHistory() {
        const entry = historyEntry();
        editHistory.entries = [entry]; editHistory.index = 0;
        editHistory.bytes = entry.project.length * 2; editHistory.group = null;
        updateHistoryButtons();
    }
    function recordHistory(group = null) {
        // A gesture is one logical edit. Do not capture intermediate mousemove states;
        // the mouseup handler records the final state once the gesture flags are cleared.
        if (editHistory.index < 0 || editHistory.restoring || isImporting
            || isDrawing || labelDrag || itemBodyDrag || buttonDrag || buttonMoveDrag || imgDrag) return;
        const entry = historyEntry();
        if (entry.project === editHistory.entries[editHistory.index].project) return;
        // An edit after Undo replaces the abandoned branch.
        for (const removed of editHistory.entries.splice(editHistory.index + 1)) editHistory.bytes -= removed.project.length * 2;
        if (group && editHistory.group === group && editHistory.index > 0) {
            editHistory.bytes -= editHistory.entries.pop().project.length * 2;
            editHistory.index--;
        }
        editHistory.entries.push(entry); editHistory.index++;
        editHistory.bytes += entry.project.length * 2; editHistory.group = group;
        // Always retain the current and previous states, even for a large image.
        while (editHistory.entries.length > 2 &&
        (editHistory.entries.length > HISTORY_LIMIT + 1 || editHistory.bytes > HISTORY_BYTE_LIMIT)) {
            editHistory.bytes -= editHistory.entries.shift().project.length * 2;
            editHistory.index--;
        }
        updateHistoryButtons();
    }
    function endHistoryEdit() { editHistory.group = null; }
    function navigateHistory(direction) {
        // Finish any in-flight gesture before applying the requested undo/redo.
        // A drag is committed as one state, not a series of mousemove snapshots.
        isDrawing = false; labelDrag = null; itemBodyDrag = null;
        buttonDrag = null; buttonMoveDrag = null; imgDrag = null;
        panGesture = null; rulerDrag = null;
        updateRulerControls();
        recordHistory(); endHistoryEdit();
        const index = editHistory.index + direction;
        if (index < 0 || index >= editHistory.entries.length) return;
        const entry = editHistory.entries[index];
        editHistory.restoring = true;
        try {
            loadProject(JSON.parse(entry.project));
            currentLayerIndex = Math.min(entry.selection.currentLayerIndex, layers.length - 1);
            currentBrushRaw = entry.selection.currentBrushRaw;
            selectedLabel = entry.selection.selectedLabel < labels.length ? entry.selection.selectedLabel : -1;
            labelMode = entry.selection.labelMode;
            // Tool mode is part of the editing context. Without restoring it,
            // a label can be selected after Undo while subsequent drags paint tiles.
            activeTool = entry.selection.activeTool || (labelMode ? 'text' : 'paint');
            buttonTool = activeTool === 'button';
            syncToolButtons();
            editHistory.index = index;
            document.querySelectorAll('.brushes .brush-btn').forEach(button => button.classList.toggle('active', button.dataset.brush === currentBrushRaw && !labelMode));
            updateLayerDropdown(); updateLayerInputs(); refresh();
            setStatus(direction < 0 ? 'Undone.' : 'Redone.');
        } finally {
            editHistory.restoring = false;
            updateHistoryButtons();
        }
    }
    function setupHistoryEvents() {
        $('undoBtn').onclick = () => navigateHistory(-1);
        $('redoBtn').onclick = () => navigateHistory(1);

        let nudging = false;
        window.addEventListener('keydown', event => {
            if (typeof isPixelStudioOpen === 'function' && isPixelStudioOpen()) return;
            const target = event.target;
            if (target?.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target?.tagName || '')) return;
            if (!previewMode && !event.ctrlKey && !event.metaKey && !event.altKey) {
                const shortcuts = { v: 'select', b: 'paint', e: 'erase', g: 'rect', f: 'fill', i: 'eyedropper', t: 'text', u: 'button', m: 'move', r: 'ruler' };
                const tool = shortcuts[event.key.toLowerCase()];
                if (tool) { event.preventDefault(); setEditorTool(tool); return; }
                if (event.key === 'Escape') { setEditorTool('select'); return; }
            }

            if (itemBodyMode && selectedItemBody >= 0 && !previewMode) {
                if (event.key === 'Delete' || event.key === 'Backspace') {
                    event.preventDefault();
                    itemBodies.splice(selectedItemBody, 1);
                    selectedItemBody = -1;
                    itemBodyDrag = null;
                    refresh();
                    recordHistory();
                    return;
                }
                let dx = 0, dy = 0;
                if (event.key === 'ArrowUp') dy = -1;
                else if (event.key === 'ArrowDown') dy = 1;
                else if (event.key === 'ArrowLeft') dx = -1;
                else if (event.key === 'ArrowRight') dx = 1;

                if (dx !== 0 || dy !== 0) {
                    event.preventDefault();
                    const ib = itemBodies[selectedItemBody];
                    const step = event.shiftKey ? 10 : 1;
                    const newX = boundedInt(ib.x + dx * step, 0, 1000, ib.x);
                    const newY = boundedInt(ib.y + dy * step, 0, 4000, ib.y);
                    if (newX !== ib.x || newY !== ib.y) {
                        ib.x = newX; ib.y = newY;
                        nudging = true;
                        renderItemsList(); render(); updateOutput();
                    }
                    return;
                }
            }

            if (labelMode && selectedLabel >= 0 && !previewMode) {
                if (event.key === 'Delete' || event.key === 'Backspace') {
                    event.preventDefault();
                    labels.splice(selectedLabel, 1);
                    selectedLabel = -1;
                    labelDrag = null;
                    refresh();
                    return;
                }
                let dx = 0, dy = 0;
                if (event.key === 'ArrowUp') dy = -1;
                else if (event.key === 'ArrowDown') dy = 1;
                else if (event.key === 'ArrowLeft') dx = -1;
                else if (event.key === 'ArrowRight') dx = 1;

                if (dx !== 0 || dy !== 0) {
                    event.preventDefault();
                    const label = labels[selectedLabel];
                    const step = event.shiftKey ? 10 : 1;
                    const newX = boundedInt(label.x + dx * step, 0, Math.min(1000, 1016 - labelBounds(label).width), label.x);
                    const newY = boundedInt(label.y + dy * step, 0, 4000, label.y);
                    if (newX !== label.x || newY !== label.y) {
                        label.x = newX;
                        label.y = newY;
                        nudging = true;
                        renderLabelsList(); render(); updateOutput();
                    }
                    return;
                }
            }

            if (activeTool === 'move' && !previewMode && !itemBodyMode && !labelMode && !getSelectedButton()) {
                let dx = 0, dy = 0;
                if (event.key === 'ArrowUp') dy = -1;
                else if (event.key === 'ArrowDown') dy = 1;
                else if (event.key === 'ArrowLeft') dx = -1;
                else if (event.key === 'ArrowRight') dx = 1;
                if (dx !== 0 || dy !== 0) {
                    const layer = layers[currentLayerIndex];
                    if (layer && !layer.locked) {
                        event.preventDefault();
                        const step = event.shiftKey ? 9 : 1;
                        layer.offsetX = (Number(layer.offsetX) || 0) + dx * step;
                        layer.offsetY = (Number(layer.offsetY) || 0) + dy * step;
                        nudging = true;
                        updateLayerInputs(); updateCanvasSize(true); render(); updateOutput('layer-nudge');
                    }
                    return;
                }
            }

            if (!(event.ctrlKey || event.metaKey) || event.altKey) return;
            const key = event.key.toLowerCase();
            if (key !== 'z' && key !== 'y') return;
            event.preventDefault();
            navigateHistory(key === 'y' || event.shiftKey ? 1 : -1);
        });
        window.addEventListener('keyup', event => {
            if (nudging && event.key.startsWith('Arrow')) {
                nudging = false;
                endHistoryEdit();
            }
        });
    }
