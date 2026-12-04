    // ===================================================================
    // SCREENS (Figma-style frames): tabs, shared layers, "Go to screen" links
    // ===================================================================
    const newScreenId = () => 's' + Math.random().toString(36).slice(2, 8);
    const newScreenExternalId = () => { const used = new Set(screens.map(screen => screen.externalId)); for (let i = 1; ; i++) { const id = `dialo_gui:screen_${i}`; if (!used.has(id)) return id; } };
    const brushList = () => customBrushes.map(({ imageObj, ...b }) => b);
    const stripBrushes = d => { const c = clone(d); delete c.customBrushes; return c; };
    // Resize a single layer's backing grid when synchronizing shared layers between screens.
    // Keep this separate from resizeGrid(w, h), which resizes the editor's overall row/column count.
    function resizeLayerGrid(layer, w, h) {
        const l = clone(layer);
        l.grid = Array.from({ length: h }, (_, y) => Array.from({ length: w }, (_, x) => l.grid[y]?.[x] ?? ' '));
        return l;
    }
    function stashActive() {
        const cur = screens[activeScreen];
        cur.data = stripBrushes(screenData());
        for (const L of cur.data.labels) if (L.shared) screens.forEach((s, i) => {
            if (i === activeScreen || !s.data) return;
            const j = s.data.labels.findIndex(x => x.shared === L.shared); if (j >= 0) s.data.labels[j] = clone(L);
        });
        for (const L of cur.data.layers) if (L.shared) screens.forEach((s, i) => {
            if (i === activeScreen || !s.data) return;
            const j = s.data.layers.findIndex(x => x.shared === L.shared);
            if (j < 0) return;
            const o = s.data.layers[j], nl = { ...resizeLayerGrid(L, s.data.gridWidth, s.data.gridHeight), visible: o.visible, locked: o.locked };
            if (L.bar) { nl.bar = { ...L.bar, value: o.bar ? o.bar.value : L.bar.value, max: o.bar ? o.bar.max : L.bar.max }; nl.grid = barGrid(nl.bar, s.data.gridWidth, s.data.gridHeight); }
            s.data.layers[j] = nl;
        });
    }
    function projectData() {
        stashActive();
        return { version: 3, active: activeScreen, customBrushes: brushList(), screens: screens.map(s => ({ id: s.id, name: s.name, externalId: s.externalId, data: s.data })) };
    }
    // Validates a multi-screen (version 3) project without touching editor state.
    function validateScreens(data) {
        if (!Array.isArray(data.screens) || !data.screens.length || data.screens.length > 64) throw new Error('Invalid editor project.');
        const projectBrushes = Array.isArray(data.customBrushes) ? clone(data.customBrushes) : [];
        const active = Number.isInteger(data.active) && data.screens[data.active] ? data.active : 0;
        const usedDialogIds = new Set(), usedScreenIds = new Set();
        const parsed = data.screens.map((s, i) => {
            let externalId = DIALOG_ID_RE.test(asStr(s?.externalId, '', 256)) ? s.externalId : `dialo_gui:screen_${i + 1}`;
            if (usedDialogIds.has(externalId)) {
                let suffix = i + 1;
                do { externalId = `dialo_gui:screen_${suffix++}`; } while (usedDialogIds.has(externalId));
            }
            usedDialogIds.add(externalId);
            let internalId = asStr(s?.id, '', 24) || newScreenId();
            while (usedScreenIds.has(internalId)) internalId = newScreenId();
            usedScreenIds.add(internalId);
            return { id: internalId, name: asStr(s?.name, 'Screen', 60) || 'Screen', externalId,
                data: stripBrushes(validateProject({ ...clone(s.data), customBrushes: clone(projectBrushes) })) };
        });
        return { version: 3, active, customBrushes: projectBrushes, screens: parsed };
    }
    // Validates any supported project file (single-screen or multi-screen) without touching editor state.
    function validateProjectFile(data) {
        return data?.version === 3 ? validateScreens(data) : validateProject(data);
    }
    function loadProject(data) {
        const backup = [screens, activeScreen];
        try {
            if (data?.version !== 3) {
                screens = [{ id: newScreenId(), name: 'Screen 1', externalId: 'dialo_gui:screen_1', data: null }]; activeScreen = 0;
                loadScreen(data);
            } else {
                const project = validateScreens(data);
                screens = project.screens; activeScreen = project.active;
                loadScreen({ ...clone(project.screens[project.active].data), customBrushes: clone(project.customBrushes) });
            }
        } catch (err) { [screens, activeScreen] = backup; throw err; }
        renderScreenTabs();
    }
    function switchScreen(i, quiet) {
        if (i === activeScreen || !screens[i]) return;
        stashActive(); activeScreen = i;
        loadScreen({ ...clone(screens[i].data), customBrushes: brushList() });
        renderScreenTabs(); if (!quiet) updateOutput();
    }
    // A composition is a snapshot: it copies visual components, not the source Paper dialog's title or actions.
    function composeScreen(sourceIndex, x = 0, y = 0) {
        if (!Number.isInteger(sourceIndex) || !screens[sourceIndex] || sourceIndex === activeScreen) throw new Error('Choose another screen.');
        if (!Number.isFinite(x) || !Number.isFinite(y) || Math.abs(x) > 4096 || Math.abs(y) > 4096) throw new Error('Offsets must be between -4096 and 4096.');
        stashActive();
        const source = screens[sourceIndex], additions = source.data.layers.filter(layer => !layer.shared).map(layer => {
            const newLayer = clone(layer);
            delete newLayer.shared; delete newLayer.locked;
            newLayer.name = source.name + ' / ' + newLayer.name;
            newLayer.offsetX = (Number(newLayer.offsetX) || 0) + x;
            newLayer.offsetY = (Number(newLayer.offsetY) || 0) + y;
            return resizeLayerGrid(newLayer, gridWidth, gridHeight);
        });
        if (layers.length + additions.length > 128) throw new Error('Combined layers exceed the 128 layer limit.');
        // Screen-local interactive buttons live on copied layers and preserve their actions.
        layers.push(...additions);
        for (const original of source.data.labels || []) {
            if (original.shared) continue;
            const label = clone(original); delete label.shared;
            label.x = (Number(label.x) || 0) + x; label.y = (Number(label.y) || 0) + y;
            labels.push(label);
        }
        currentLayerIndex = layers.length - 1;
        refresh(); renderScreenTabs();
        setStatus(`Added ${additions.length} layer(s) from ${source.name}. The source dialog's title and dialog-level inputs/actions are not merged.`);
    }
    function composeScreenPrompt() {
        const options = screens.map((s,i)=>i === activeScreen ? null : `${i+1}: ${s.name}`).filter(Boolean);
        if (!options.length) { setStatus('Create a second screen before composing.'); return; }
        const choice = prompt('Compose layers from another screen into the current one (snapshot).\n' + options.join('\n') + '\nEnter screen number:');
        if (choice === null) return;
        const dx = prompt('Horizontal offset in GUI pixels:', '0'); if (dx === null) return;
        const dy = prompt('Vertical offset in GUI pixels:', '0'); if (dy === null) return;
        try { composeScreen(Number(choice) - 1, Number(dx), Number(dy)); }
        catch (error) { setStatus(error.message); }
    }
    function addScreen(dup) {
        stashActive();
        const src = clone(screens[activeScreen].data);
        if (!dup) {
            src.labels = src.labels.filter(l => l.shared); src.itemBodies = [];
            const base = clone(src.layers.find(l => !l.shared) || src.layers[0]);
            delete base.shared; base.name = 'Layer'; base.buttons = []; base.grid = base.grid.map(r => r.map(() => ' '));
            src.layers = [...src.layers.filter(l => l.shared), base];
        }
        screens.push({ id: newScreenId(), name: dup ? screens[activeScreen].name + ' copy' : 'Screen ' + (screens.length + 1), externalId: newScreenExternalId(), data: src });
        switchScreen(screens.length - 1);
    }
    let deleteArmed = 0;
    function deleteScreen() {
        if (screens.length < 2) return;
        if (!deleteArmed) { deleteArmed = setTimeout(() => { deleteArmed = 0; renderScreenTabs(); }, 3000); renderScreenTabs(); return; }
        clearTimeout(deleteArmed); deleteArmed = 0;
        screens.splice(activeScreen, 1); activeScreen = Math.min(activeScreen, screens.length - 1);
        loadScreen({ ...clone(screens[activeScreen].data), customBrushes: brushList() });
        renderScreenTabs(); updateOutput();
    }
    function renderScreenTabs() {
        const host = $('screenTabs'); host.replaceChildren();
        screens.forEach((s, i) => {
            const b = el('button', { class: 'screen-tab' + (i === activeScreen ? ' active' : ''), title: 'Click to open, double-click to rename', text: s.name });
            b.onclick = () => switchScreen(i);
            b.ondblclick = () => {
                const inp = el('input', {}); inp.value = s.name; inp.style.cssText = 'width:120px;margin:0 4px;align-self:center'; b.replaceWith(inp); inp.focus(); inp.select();
                let done = false;
                const fin = ok => { if (done) return; done = true; if (ok && inp.value.trim()) { s.name = inp.value.trim().slice(0, 60); updateOutput(); } renderScreenTabs(); };
                inp.onkeydown = e => { if (e.key === 'Enter') fin(true); else if (e.key === 'Escape') fin(false); };
                inp.onblur = () => fin(true);
            };
            host.append(b);
        });
        [['+', 'New blank screen (keeps shared layers)', () => addScreen(false)], ['⧉', 'Duplicate this screen', () => addScreen(true)], [deleteArmed ? 'Delete?' : '✕', deleteArmed ? 'Click again to delete this screen' : 'Delete this screen', deleteScreen]]
            .forEach(([t, title, fn]) => { const b = el('button', { class: 'screen-tool', title, text: t }); b.onclick = fn; if (t === '✕' || t === 'Delete?') { b.disabled = screens.length < 2; if (deleteArmed) b.style.color = '#ff8a8a'; } host.append(b); });
    }
    function gotoAsCallback(a, ctx) {
        let targetId = '';
        if (a?.targetKind === 'external') targetId = String(a.target || '').trim();
        else {
            const targetScreen = screens.find(x => x.id === a?.target);
            if (targetScreen) targetId = targetScreen.externalId || '';
        }
        if (!DIALOG_ID_RE.test(targetId)) {
            ctx.warnings.push('A dialog navigation action needs a valid target: an editor screen with an external ID, or a namespaced external Paper dialog ID.');
            return { type: 'none' };
        }
        ctx.navigationUsed = true;
        return { type: 'callback', key: '__dialo_gui_open__:' + targetId, command: '', url: '' };
    }
    function generateAllDslParts() {
        stashActive();
        const cur = activeScreen, hdr = exportOptions.header, oldMode = exportOptions.mode, parts = [], contexts = [];
        try {
            exportOptions.mode = 'full'; exportOptions.header = false;
            screens.forEach((screen, i) => {
                switchScreen(i, true);
                const result = generateDsl(); contexts.push(result.ctx);
                const variable = `dialog_${slug(screen.name)}_${i + 1}`;
                let code = result.dialogText.replace(/^val dialog = /m, `val ${variable} = `);
                code = code.replace(/\n?\/\/ Register this dialog under its stable external ID\.\nDialoGuiDialogs\.register\([^\n]+\)\n?/, '');
                parts.push(`// ===== Screen: ${screen.name} · ${screen.externalId} =====\n` + code.trim());
            });
        } finally { exportOptions.header = hdr; exportOptions.mode = oldMode; switchScreen(cur, true); }
        const merged = mergeExportContexts(contexts);
        const dialogDefinitions = parts.join('\n\n') + '\n\n' +
            `val editorDialogs: Map<String, io.papermc.paper.dialog.Dialog> = mapOf(\n` + screens.map((screen, index) => `    ${kotlinString(screen.externalId)} to dialog_${slug(screen.name)}_${index + 1}`).join(',\n') + '\n)\n' +
            'io.terslenk.dialoGui.dialog.DialoGuiDialogs.registerAll(editorDialogs)\n' +
            '/** Open an editor-defined dialog or resolve an external Paper dialog ID. */\n' +
            'fun openScreen(player: org.bukkit.entity.Player, id: String): Boolean = io.terslenk.dialoGui.dialog.DialoGuiDialogs.open(player, id)';
        const sections = composeKotlinExport(dialogDefinitions, merged);
        return { ...sections, text: hdr ? sections.combined : sections.dialogText, warnings: [...new Set(merged.warnings)], iconProviderUsed: !!merged.iconProviderUsed };
    }
    function generateAllDsl() { return generateAllDslParts().text; }
    function actionAt(p) {
        for (let li = layers.length - 1; li >= 0; li--) {
            const layer = layers[li]; if (!layer.visible) continue;
            const c = cellAt(layer, p);
            if (c.x < 0 || c.y < 0 || c.x >= gridWidth || c.y >= gridHeight) continue;
            const def = itemDefs.find(d => d.char === layer.grid[c.y][c.x]);
            if (def && def.state !== 'disabled' && def.action.type === 'goto') return def.action;
        }
        for (let i = labels.length - 1; i >= 0; i--) {
            const l = labels[i], b = labelBounds(l);
            if (l.interactive?.enabled && p.x >= l.x && p.x <= l.x + b.width && p.y >= l.y && p.y <= l.y + b.height) return l.interactive.action;
        }
        const hb = findButtonAt(p)?.btn; return hb && hb.state !== 'disabled' ? hb.action : undefined;
    }
    canvas.addEventListener('click', e => {
        if (!previewMode) return;
        const a = actionAt(canvasPoint(e));
        if (a) previewSubmit(a, false);
    });
    const _updateLayerInputs = updateLayerInputs;
    updateLayerInputs = function () { _updateLayerInputs(); $('layerSharedInput').checked = !!layers[currentLayerIndex]?.shared; };
    $('layerSharedInput').onchange = e => {
        const L = layers[currentLayerIndex]; if (!L) return;
        if (L.row || L.rowFrame) { e.target.checked = false; return setStatus("Slot rows can't be shared (their icon cells are per screen). Duplicate the screen instead."); }
        if (e.target.checked) {
            L.shared = L.shared || 'l' + newScreenId(); stashActive();
            screens.forEach((s, i) => {
                if (i === activeScreen || !s.data || s.data.layers.some(x => x.shared === L.shared)) return;
                s.data.layers.splice(Math.min(currentLayerIndex, s.data.layers.length), 0, resizeLayerGrid(L, s.data.gridWidth, s.data.gridHeight));
            });
        } else delete L.shared;
        updateOutput();
    };
    $('exportAllBtn').onclick = () => {
        const result = generateAllDslParts();
        $('code-output').value = result.text;
        $('code-imports').value = result.imports;
        $('code-helpers').value = result.helpers;
        updateExportDependencyVisibility(result, true);
        $('exportSupportDetails').hidden = false;
        $('copyBtn').disabled = false;
        $('codeOutputLabel').textContent = exportOptions.header ? 'Combined Kotlin output' : 'All dialog definitions';
        $('copyBtn').title = exportOptions.header ? 'Copy combined Kotlin output' : 'Copy all dialog definitions';
        $('copyBtn').querySelector('span').textContent = exportOptions.header ? 'Copy combined code' : 'Copy all dialogs';
        $('exportHint').textContent = exportOptions.header
            ? 'Generated all dialogs with shared imports and helpers combined. The dependency note above lists required existing variables.'
            : 'Generated all dialog definitions. Copy imports at the top of your Kotlin file and helpers once at file/class level; paste the dialog declarations where you build your dialogs.';
        if (result.warnings.length) $('exportHint').textContent += ' ⚠ ' + result.warnings.slice(0, 3).join(' · ');
        setStatus('Generated paste-ready code for all ' + screens.length + ' screens.');
    };
    renderScreenTabs();
