    function syncToolButtons() {
        document.querySelectorAll('.tool-btn[data-tool]').forEach(button => {
            const selected = button.dataset.tool === activeTool;
            button.classList.toggle('active', selected);
            button.setAttribute('aria-pressed', String(selected));
        });
        if ($('buttonToolBtn')) $('buttonToolBtn').classList.toggle('tool-on', activeTool === 'button' || buttonTool);
    }
    function setEditorTool(tool, options = {}) {
        const allowed = ['select', 'paint', 'erase', 'rect', 'fill', 'eyedropper', 'text', 'button', 'move', 'ruler'];
        if (!allowed.includes(tool)) return;
        if (previewMode) setPreviewMode(false);
        activeTool = tool;
        if (tool !== 'ruler') rulerDrag = null;
        if (tool !== 'rect') rectDrag = null;
        updateRulerControls();
        isDrawing = false; labelDrag = null; itemBodyDrag = null; imgDrag = null; buttonDrag = null; buttonMoveDrag = null; rectDrag = null;
        buttonTool = tool === 'button';
        if (tool === 'erase') currentBrushRaw = ' ';
        if (tool === 'paint' && currentBrushRaw === ' ') currentBrushRaw = 'M';
        if (tool !== 'text' && selectedLabel < 0) labelMode = false;
        if (tool !== 'move' && selectedItemBody < 0) itemBodyMode = false;
        if (tool === 'text' && selectedItemBody >= 0) { selectedItemBody = -1; itemBodyMode = false; }
        if (tool === 'text' && selectedButton) selectedButton = null;
        if (tool !== 'button' && !selectedButton) buttonTool = false;
        if (['paint', 'erase', 'rect', 'fill', 'eyedropper', 'select', 'move', 'button'].includes(tool) && !options.keepSelection) {
            if (['paint', 'erase', 'rect', 'fill', 'eyedropper'].includes(tool)) {
                selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
            } else if (tool === 'button') {
                selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
            } else if (tool === 'select') {
                labelMode = selectedLabel >= 0; itemBodyMode = selectedItemBody >= 0;
            }
        }
        syncToolButtons(); renderLabelsList(); renderItemsList(); renderButtonList(); syncContextBar();
        if (options.showInspector !== false && ['text', 'button'].includes(tool)) showInspector('component');
        if (tool === 'text') setStatus('Text tool: click a label to select it, or click empty canvas to create one.');
        else if (tool === 'button') setStatus('Button tool: drag over cells on the active layer.');
        else if (tool === 'move') setStatus('Move tool: drag labels, buttons, or the active layer. Hold Shift to lock axis, Alt for free placement, or use Arrow keys to nudge.');
        else if (tool === 'ruler') setStatus('Ruler tool: drag between two points. Midpoint guides stay visible after switching tools.');
        else if (tool === 'rect') setStatus('Rect tool: drag across cells to fill a rectangle. Hold Shift for a hollow border.');
        else if (tool === 'fill') setStatus('Fill tool: click any cell to flood-fill contiguous matching cells on the active layer.');
        else if (tool === 'eyedropper') setStatus('Pick tool: click any cell on the active layer to sample its brush or texture.');
        else setStatus('');
        render();
    }
    const UI_PREFERENCES_KEY = 'dialogui.ui.preferences.v1';
    function readUiPreferences() {
        try {
            const value = JSON.parse(localStorage.getItem(UI_PREFERENCES_KEY) || '{}');
            return value && typeof value === 'object' ? value : {};
        } catch (_) { return {}; }
    }
    function persistUiPreferences(overrides = {}) {
        try {
            const shell = document.querySelector('.app-shell');
            const current = readUiPreferences();
            const next = {
                ...current,
                leftCollapsed: shell?.classList.contains('left-collapsed') ?? false,
                rightCollapsed: shell?.classList.contains('right-collapsed') ?? false,
                sidebarTab: document.querySelector('.sidebar-nav [role="tab"][aria-selected="true"]')?.id || 'sideStructureTab'
            };
            localStorage.setItem(UI_PREFERENCES_KEY, JSON.stringify({ ...next, ...overrides }));
        } catch (_) { /* Preferences are optional; the editor still works in restricted storage contexts. */ }
    }

    function renderQuickTextureBrushes() {
        const host = $('quickTextureBrushes');
        if (!host) return;
        host.replaceChildren();
        const textures = customBrushes.filter(b => b.type === 'texture');
        textures.slice(0, 12).forEach(b => {
            const btn = el('button', {
                type: 'button',
                class: 'quick-tex-btn' + (currentBrushRaw === b.char ? ' active' : ''),
                title: (b.filename || b.assetId || ('Texture ' + b.char)) + ' — click to paint',
                onclick: () => selectBrush(b.char)
            });
            if (b.content) btn.append(el('img', { src: b.content, alt: b.char }));
            else btn.textContent = b.char;
            host.append(btn);
        });
    }

    function syncContextBar() {
        const paintGroup = $('ctxPaintGroup');
        const rulerGroup = $('ctxRulerGroup');
        const hintGroup = $('ctxHintGroup');
        const msg = $('ctxToolMessage');
        const select = $('ctxBrushSelect');
        if (!paintGroup || !rulerGroup || !hintGroup) return;

        const hasMeasurement = Boolean(rulerDrag || rulerMeasurement);
        const showRuler = !previewMode && (activeTool === 'ruler' || hasMeasurement);
        const showPaint = !previewMode && ['paint', 'rect', 'fill'].includes(activeTool);

        paintGroup.hidden = !showPaint;
        rulerGroup.hidden = !showRuler;

        if (select) {
            const options = [
                ['M', 'Main Field'],
                ['S', 'Sub Field'],
                ...customBrushes.map(b => [b.char, `${b.char} · ${(b.filename || b.assetId || 'Texture').replace(/\.[^.]+$/, '').slice(0, 18)}`]),
                ...itemDefs.map(d => [d.char, `Item · ${typeof prettyItem === 'function' ? prettyItem(d.itemId) : d.itemId}`])
            ];
            const signature = options.map(o => o[0] + ':' + o[1]).join('|');
            if (select.dataset.sig !== signature) {
                select.replaceChildren(...options.map(([value, label]) => el('option', { value, text: label })));
                select.dataset.sig = signature;
            }
            if (options.some(o => o[0] === currentBrushRaw)) select.value = currentBrushRaw;
        }

        if (previewMode) {
            hintGroup.hidden = false;
            if (msg) msg.textContent = 'Preview mode · Test tooltips, buttons, and screen links';
        } else if (!showPaint && !showRuler) {
            hintGroup.hidden = false;
            const hints = {
                erase: 'Eraser · Click or drag to remove cells',
                eyedropper: 'Pick · Click a cell to sample its brush',
                select: 'Select · Click any object to inspect it',
                move: 'Move · Drag layers or objects · Shift locks axis · Arrows nudge',
                text: 'Text · Click canvas to create a label, or click an existing one',
                button: 'Button · Drag over cells to mark a clickable region'
            };
            if (msg) msg.textContent = hints[activeTool] || '';
        } else {
            hintGroup.hidden = true;
        }
    }

    function closeAddMenu() {
        const popover = $('addPopover'), trigger = $('addMenuBtn');
        if (popover) popover.hidden = true;
        if (trigger) trigger.setAttribute('aria-expanded', 'false');
    }

    function setupSidebarViews() {
        const scroll = $('sidebarScroll');
        if (!scroll || scroll.dataset.organized === 'true') return;
        const uiPrefs = readUiPreferences();
        const shell = document.querySelector('.app-shell');
        shell?.classList.toggle('left-collapsed', uiPrefs.leftCollapsed === true);
        shell?.classList.toggle('right-collapsed', uiPrefs.rightCollapsed === true);

        const structurePane = $('sideStructurePane');
        const assetsPane = $('sideAssetsPane');
        const layerSearch = $('layerFilter');
        const assetSearch = $('assetFilter');

        const applyFilters = () => {
            const layerQuery = (layerSearch?.value || '').trim().toLowerCase();
            document.querySelectorAll('#layerList .layer-row').forEach(row => {
                row.hidden = layerQuery !== '' && !row.textContent.toLowerCase().includes(layerQuery);
            });
            const assetQuery = (assetSearch?.value || '').trim().toLowerCase();
            document.querySelectorAll('#customBrushesList .gallery-item').forEach(item => {
                item.hidden = assetQuery !== '' && !(item.title + ' ' + item.textContent).toLowerCase().includes(assetQuery);
            });
        };
        layerSearch?.addEventListener('input', applyFilters);
        assetSearch?.addEventListener('input', applyFilters);
        window.applySidebarFiltersNow = applyFilters;

        const tabs = [
            ['structure', $('sideStructureTab'), structurePane],
            ['assets', $('sideAssetsTab'), assetsPane]
        ].filter(([, tab, pane]) => tab && pane);

        const activate = key => {
            tabs.forEach(([name, tab, pane]) => {
                const active = name === key;
                tab.setAttribute('aria-selected', String(active));
                tab.tabIndex = active ? 0 : -1;
                pane.hidden = !active;
            });
            persistUiPreferences({ sidebarTab: key === 'assets' ? 'sideAssetsTab' : 'sideStructureTab' });
        };
        tabs.forEach(([name, tab], index) => {
            tab.onclick = () => activate(name);
            tab.onkeydown = e => {
                let next = index;
                if (e.key === 'ArrowRight') next = (index + 1) % tabs.length;
                else if (e.key === 'ArrowLeft') next = (index + tabs.length - 1) % tabs.length;
                else if (e.key === 'Home') next = 0;
                else if (e.key === 'End') next = tabs.length - 1;
                else return;
                e.preventDefault(); tabs[next][1].focus(); activate(tabs[next][0]);
            };
        });

        const addBtn = $('addMenuBtn'), addPopover = $('addPopover');
        if (addBtn && addPopover) {
            addBtn.onclick = e => {
                e.stopPropagation();
                const open = addPopover.hidden;
                addPopover.hidden = !open;
                addBtn.setAttribute('aria-expanded', String(open));
            };
            addPopover.addEventListener('click', e => {
                if (e.target.closest?.('button')) closeAddMenu();
            });
            document.addEventListener('click', e => {
                if (!addPopover.hidden && !addPopover.contains(e.target) && e.target !== addBtn && !addBtn.contains?.(e.target)) {
                    closeAddMenu();
                }
            });
            window.addEventListener('keydown', e => {
                if (e.key === 'Escape' && !addPopover.hidden) { closeAddMenu(); addBtn.focus(); }
            });
        }
        if ($('addLayerQuickBtn')) $('addLayerQuickBtn').onclick = () => $('addLayerBtn')?.click();

        scroll.dataset.organized = 'true';
        const initialTab = uiPrefs.sidebarTab === 'sideAssetsTab' ? 'assets' : 'structure';
        activate(initialTab);
        applyFilters();
    }

    function openInsertGroup(groupId) {
        // Keep the user's current Layers/Assets view stable; only expand compact object drawers when relevant.
        if (groupId === 'insertContentGroup') {
            if ($('objectsLabelsGroup') && labels.length > 0) $('objectsLabelsGroup').open = true;
            if ($('objectsItemsGroup') && itemBodies.length > 0) $('objectsItemsGroup').open = true;
        } else if (groupId === 'insertComponentsGroup') {
            if ($('objectsButtonsGroup') && layers.some(l => (l.buttons || []).length > 0)) $('objectsButtonsGroup').open = true;
        }
    }
    function applySidebarFilters() {
        if (typeof window.applySidebarFiltersNow === 'function') window.applySidebarFiltersNow();
    }
    function isTypingTarget(target) {
        return target?.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target?.tagName || '');
    }
    function fitCanvas() {
        const viewport = $('canvasViewport');
        if (!viewport || !canvasLogicalWidth || !canvasLogicalHeight) return;
        const availableWidth = Math.max(120, viewport.clientWidth - 96);
        const availableHeight = Math.max(120, viewport.clientHeight - 176);
        const frameExtraW = showFrame ? 32 : 0;
        const frameExtraH = showFrame ? 78 : 0;
        const scale = Math.max(0.5, Math.min(4, availableWidth / (canvasLogicalWidth + frameExtraW), availableHeight / (canvasLogicalHeight + frameExtraH)));
        viewZoom = Math.round(scale * 100) / 100;
        $('zoomSelect').value = 'fit';
        render();
    }
    function stepCanvasZoom(direction) {
        const stops = [0.5, 0.75, 1, 1.25, 1.5, 2, 3, 4];
        let index = stops.reduce((best, value, i) => Math.abs(value - viewZoom) < Math.abs(stops[best] - viewZoom) ? i : best, 0);
        index = Math.max(0, Math.min(stops.length - 1, index + direction));
        viewZoom = stops[index];
        $('zoomSelect').value = String(viewZoom);
        render();
    }
    function setupCanvasPan() {
        const viewport = $('canvasViewport');
        if (!viewport) return;
        viewport.addEventListener('mousedown', e => {
            if (previewMode || isTypingTarget(e.target)) return;
            if (e.button !== 1 && !(e.button === 0 && spacePanHeld)) return;
            panGesture = { x: e.clientX, y: e.clientY, left: viewport.scrollLeft, top: viewport.scrollTop };
            viewport.classList.add('panning'); e.preventDefault(); e.stopPropagation();
        }, true);
        window.addEventListener('mousemove', e => {
            if (!panGesture) return;
            viewport.scrollLeft = panGesture.left - (e.clientX - panGesture.x);
            viewport.scrollTop = panGesture.top - (e.clientY - panGesture.y);
        });
        window.addEventListener('mouseup', () => {
            if (!panGesture) return;
            panGesture = null; viewport.classList.remove('panning');
        });
        window.addEventListener('keydown', e => {
            if (e.code !== 'Space' || isTypingTarget(e.target) || e.repeat) return;
            spacePanHeld = true;
            if (!previewMode) viewport.style.cursor = 'grab';
            if (e.target === document.body || e.target === document.documentElement) e.preventDefault();
        });
        window.addEventListener('keyup', e => {
            if (e.code !== 'Space') return;
            spacePanHeld = false;
            if (!panGesture) viewport.style.cursor = '';
        });
        window.addEventListener('blur', () => { spacePanHeld = false; panGesture = null; viewport.classList.remove('panning'); viewport.style.cursor = ''; });
    }
    function setupPanelToggles() {
        const shell = document.querySelector('.app-shell');
        const left = $('toggleSidebarBtn'), right = $('toggleInspectorBtn');
        const preferences = readUiPreferences();
        shell.classList.toggle('left-collapsed', preferences.leftCollapsed === true);
        shell.classList.toggle('right-collapsed', preferences.rightCollapsed === true);
        const update = () => {
            left.setAttribute('aria-pressed', String(shell.classList.contains('left-collapsed')));
            right.setAttribute('aria-pressed', String(shell.classList.contains('right-collapsed')));
            left.textContent = shell.classList.contains('left-collapsed') ? 'Show tools' : 'Hide tools';
            right.textContent = shell.classList.contains('right-collapsed') ? 'Show properties' : 'Hide properties';
        };
        left.onclick = () => { shell.classList.toggle('left-collapsed'); update(); persistUiPreferences(); render(); };
        right.onclick = () => { shell.classList.toggle('right-collapsed'); update(); persistUiPreferences(); render(); };
        update();
    }
    function validateExportProject() {
        const issues = [];
        const renderedCells = layers.reduce((sum, layer) => sum + (layer.visible ? layer.grid.flat().filter(char => char !== ' ').length : 0), 0);
        const referenced = new Set();
        layers.forEach(layer => layer.grid.flat().forEach(char => { if (char !== ' ') referenced.add(char); }));
        const knownBrushes = new Set(['M', 'S', ...customBrushes.map(brush => brush.char), ...itemDefs.map(def => def.char)]);
        const unknownBrushes = [...referenced].filter(char => !knownBrushes.has(char));
        unknownBrushes.forEach(char => issues.push(`Grid cells reference brush “${char}”, but no matching texture or item-cell definition exists in the project.`));
        customBrushes.forEach(brush => {
            if (referenced.has(brush.char) && brush.type === 'texture' && !brush.content) issues.push(`Texture brush “${brush.char}” has no embedded preview image; check that its font/glyph exists in your resource pack.`);
            if (referenced.has(brush.char) && brush.type === 'texture' && brush.content && !brush.imageObj) issues.push(`Texture brush “${brush.char}” is referenced but its preview could not be confirmed. Re-open or replace the texture if it is missing.`);
        });
        itemDefs.forEach(def => { if (referenced.has(def.char) && !normItemId(def.itemId)) issues.push(`Item cell “${def.char}” has an invalid item identifier.`); });
        labels.forEach((label, index) => { if (!validLabel(label)) issues.push(`Text label ${index + 1} has invalid text, size, color, or bounds.`); });
        if (labels.length) issues.push('Text labels use generated bitmap-font assets. Download the label assets and merge them into your target resource pack.');
        if (itemBodies.length) issues.push('Item Bodies are emitted sequentially by Paper dialogs. Their X/Y values are editor metadata/comments, not native absolute positioning.');
        layers.forEach(layer => (layer.buttons || []).forEach(button => {
            if (button.action?.type === 'callback' && !String(button.action.key || '').trim()) issues.push(`Button “${button.name}” uses a callback action with an empty callback key.`);
        }));
        layers.forEach(layer => {
            if (layer.bar && (!layer.bar.filled || !layer.bar.empty)) issues.push(`Bar layer “${layer.name}” needs both filled and empty texture brushes.`);
            if (layer.row && !Array.isArray(layer.row.slots)) issues.push(`Slot row “${layer.name}” has no slot configuration.`);
        });
        const panel = $('exportValidation');
        if (panel) {
            panel.replaceChildren();
            const heading = el('strong', { text: issues.length ? `${issues.length} warning${issues.length === 1 ? '' : 's'} found` : 'Project looks ready' });
            const details = el('p', { text: `${screens.length} screen${screens.length === 1 ? '' : 's'} · ${layers.length} active-screen layers · ${renderedCells} visible painted cells · ${labels.length} text labels · ${itemBodies.length} item bodies · ${itemDefs.length} item definitions` });
            panel.append(heading, details);
            if (issues.length) {
                const list = el('ul'); issues.forEach(message => list.append(el('li', { text: message }))); panel.append(list); panel.dataset.state = 'warning';
            } else { panel.dataset.state = 'ok'; panel.append(el('p', { text: 'No obvious export issues were detected. Still verify generated assets and output in your target Paper/Minecraft version.' })); }
        }
        const badge = $('exportValidationBadge');
        const badgeText = $('exportValidationBadgeText');
        if (badge) badge.dataset.state = issues.length ? 'warning' : 'ok';
        if (badgeText) badgeText.textContent = issues.length ? `${issues.length} warning${issues.length === 1 ? '' : 's'}` : 'Validation passed · 0 issues';
        return issues;
    }

    function activateExportSubTab(tabKey) {
        const map = {
            kotlin: ['exportNavKotlin', 'exportSubKotlin'],
            bundle: ['exportNavBundle', 'exportSubBundle'],
            bridge: ['exportNavBridge', 'exportSubBridge'],
            png: ['exportNavPng', 'exportSubPng']
        };
        Object.entries(map).forEach(([key, [navId, paneId]]) => {
            const active = key === tabKey;
            const nav = $(navId), pane = $(paneId);
            if (nav) nav.setAttribute('aria-selected', String(active));
            if (pane) pane.hidden = !active;
        });
    }
    function openExportModal(subTab = 'kotlin') {
        const dialog = $('exportDialog');
        if ($('exportScreenBadge') && screens[activeScreen]) $('exportScreenBadge').textContent = screens[activeScreen].name;
        validateExportProject();
        activateExportSubTab(subTab);
        if (dialog && !dialog.open) dialog.showModal?.();
    }
    function openProjectModal() {
        const dialog = $('projectDialog');
        if (dialog && !dialog.open) dialog.showModal?.();
    }
    function showInspector(name) {
        if (name === 'project') { openProjectModal(); return; }
        if (name === 'export') { openExportModal(); return; }
        inspectorTabs.forEach(tab => {
            if ($(tab + 'Pane')) $(tab + 'Pane').hidden = tab !== name;
            if ($(tab + 'Tab')) {
                $(tab + 'Tab').ariaSelected = String(tab === name);
                $(tab + 'Tab').tabIndex = tab === name ? 0 : -1;
            }
        });
    }
    function updateWorkspace() {
        const layer = layers[currentLayerIndex];
        if (!layer) return;
        if ($('activeLayerTitle')) $('activeLayerTitle').textContent = layer.name;
        const isTexture = creatingTexture || customBrushes.some(b => b.char === currentBrushRaw);
        const isButtonMode = selectedLabel < 0 && !creatingTexture && selectedItemBody < 0 && (buttonTool || Boolean(getSelectedButton()));
        const isItemCell = selectedLabel < 0 && !creatingTexture && !isButtonMode && selectedItemBody < 0 && itemDefs.some(d => d.char === currentBrushRaw);
        $('labelSection').hidden = selectedLabel < 0;
        $('textureSection').hidden = selectedLabel >= 0 || !isTexture || isButtonMode;
        $('builtinProperties').hidden = selectedLabel >= 0 || isTexture || isButtonMode || isItemCell;
        $('buttonSection').hidden = !isButtonMode; $('itemCellSection').hidden = !isItemCell;
        $('itemBodySection').hidden = !itemBodyMode || isButtonMode;
        syncInteractiveForms();
        const cellSummary = layer
            ? (layer.cellW === layer.renderW && layer.cellH === layer.renderH
                ? `${layer.cellW}×${layer.cellH} px`
                : `${layer.renderW}×${layer.renderH} tile / ${layer.cellW}×${layer.cellH} step`)
            : '';
        const activeCols = layer ? layerFittedCols(layer) : gridWidth;
        const activeRows = layer ? layerFittedRows(layer) : gridHeight;
        $('canvasInfo').textContent = `${activeCols} × ${activeRows} cells${cellSummary ? ' · ' + cellSummary : ''} · ${layers.length} layers`;
        if (typeof syncLayerSizeUi === 'function' && layer) syncLayerSizeUi(layer);
        $('selectionTitle').textContent = selectedLabel >= 0 ? 'Text label' : isButtonMode ? 'Interactive button' : isItemCell ? 'Item cell · ' + prettyItem(selectedItemDef().itemId) :
            selectedItemBody >= 0 ? 'Item body · ' + (itemBodies[selectedItemBody]?.material || 'Item') :
                selectedButton ? 'Button · ' + selectedButton.name :
                    creatingTexture ? 'New texture brush' : isTexture ? 'Texture ' + currentBrushRaw :
                        ({ M: 'Main Field', S: 'Sub Field', ' ': 'Eraser' })[currentBrushRaw] || 'Brush';
        const descriptions = {
            select: 'Select labels, item bodies, buttons, and layer objects without painting.',
            paint: 'Click and drag to paint the active brush on the selected layer.',
            erase: 'Click and drag to clear cells from the selected layer.',
            rect: 'Drag across cells to fill a rectangle with the active brush (or Eraser). Hold Shift for a 1-cell hollow outline.',
            fill: 'Click to flood-fill contiguous matching cells within the active layer grid.',
            eyedropper: 'Click any cell on the active layer to pick its tile, texture, item cell, or eraser.',
            text: 'Click an existing label to edit it, or click empty space to create a label.',
            button: 'Drag across cells to define a clickable button region.',
            move: 'Drag labels, item bodies, buttons, or the active tile/image layer. Hold Shift to lock axis, Alt to bypass snap, or nudge with Arrow keys.',
            ruler: 'Drag between two points to measure ΔX, ΔY, and distance. Choose pixels or active-layer cells; midpoint guides remain available for snapping.'
        };
        const desc = previewMode ? 'Preview mode is active. Switch to Edit to change the design.' : descriptions[activeTool] || 'Select an object or choose a tool.';
        $('selectionDescription').textContent = desc;
        if ($('selectionHelpTip')) $('selectionHelpTip').title = desc;
        $('canvasHint').textContent = previewMode ? 'Preview · Switch to Edit to continue designing' :
            selectedLabel >= 0 ? 'Text selected · Drag to move · Drag the blue corner to resize' :
                activeTool === 'button' ? 'Button tool · Drag over cells to mark an interactive region' :
                    activeTool === 'move' ? 'Move tool · Drag active layer or objects · Shift axis-lock · Arrows nudge' :
                        activeTool === 'ruler' ? 'Ruler · Drag between two points · Dashed lines mark the measurement midpoint' :
                        activeTool === 'rect' ? 'Rect fill · Drag over cells · Hold Shift for hollow border' :
                        activeTool === 'fill' ? 'Flood fill · Click a cell to fill contiguous matching cells' :
                        activeTool === 'eyedropper' ? 'Pick · Click a cell on the active layer to sample its brush' :
                        activeTool === 'select' ? 'Select tool · Click an object to inspect it' :
                            activeTool === 'erase' ? 'Eraser · Click and drag to remove cells' : 'Paint tool · Click and drag to paint';
        $('selectionKicker').textContent = selectedLabel >= 0 || selectedItemBody >= 0 || selectedButton ? 'Selected object' : 'Active tool';
        if ($('sidebarActiveLayer')) $('sidebarActiveLayer').textContent = layer.name;
        if ($('sidebarSelection')) $('sidebarSelection').textContent = selectedLabel >= 0 ? 'Text · ' + (labels[selectedLabel]?.text || 'Label') : selectedItemBody >= 0 ? 'Item · ' + (itemBodies[selectedItemBody]?.material || 'Item') : selectedButton ? 'Button · ' + selectedButton.name : selectedItemDef() ? 'Item cell · ' + prettyItem(selectedItemDef().itemId) : ({ M: 'Paint · Main Field', S: 'Paint · Sub Field', ' ': 'Erase' })[currentBrushRaw] || (creatingTexture ? 'New texture' : 'Tool · ' + activeTool);
        if ($('exportScreenBadge') && screens[activeScreen]) $('exportScreenBadge').textContent = screens[activeScreen].name;
        syncToolButtons();
        syncContextBar();
        canvas.classList.toggle('move-tool', !previewMode && activeTool === 'move');
        const zoomLabel = Math.round(viewZoom * 100) + '%';
        if ($('zoomReadout')) $('zoomReadout').textContent = zoomLabel;
        if ($('zoomSelect') && $('zoomSelect').value !== 'fit' && Number($('zoomSelect').value) !== viewZoom) $('zoomSelect').value = String(viewZoom);
        canvas.style.width = (canvas.width / displayPixelRatio + 2) + 'px';
        canvas.style.height = (canvas.height / displayPixelRatio + 2) + 'px';
    }
    function renderLayerList() {
        $('layerCount').textContent = layers.length;
        $('delLayerBtn').disabled = layers.length <= 1 || layers[currentLayerIndex]?.locked;
        $('layerList').replaceChildren();
        layers.forEach((layer, index) => {
            const row = document.createElement('div');
            row.className = 'layer-row' + (index === currentLayerIndex ? ' active' : '');
            row.draggable = true;

            row.ondragstart = e => {
                if (row.dataset.renaming === 'true') {
                    e.preventDefault();
                    return;
                }
                e.dataTransfer.setData('text/plain', index);
                e.dataTransfer.effectAllowed = 'move';
            };
            row.ondragover = e => { e.preventDefault(); e.dataTransfer.dropEffect = 'move'; };
            row.ondrop = e => {
                e.preventDefault();
                const fromIndex = parseInt(e.dataTransfer.getData('text/plain'));
                if (fromIndex !== index && !isNaN(fromIndex)) {
                    const moved = layers.splice(fromIndex, 1)[0];
                    layers.splice(index, 0, moved);
                    currentLayerIndex = index;
                    refresh();
                    recordHistory();
                }
            };

            const visBtn = document.createElement('button');
            visBtn.type = 'button';
            visBtn.innerHTML = layer.visible ? '<svg viewBox="0 0 24 24" width="14" height="14" stroke="currentColor" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"><path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"></path><circle cx="12" cy="12" r="3"></circle></svg>' : '<svg viewBox="0 0 24 24" width="14" height="14" stroke="currentColor" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"><path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19m-6.72-1.07a3 3 0 1 1-4.24-4.24"></path><line x1="1" y1="1" x2="23" y2="23"></line></svg>';
            visBtn.style.padding = '3px'; visBtn.style.background = 'transparent'; visBtn.style.border = 'none'; visBtn.style.cursor = 'pointer'; visBtn.style.color = layer.visible ? '#a9c4ed' : '#666e69'; visBtn.style.display = 'flex'; visBtn.style.alignItems = 'center';
            visBtn.title = 'Toggle visibility';
            visBtn.onclick = (e) => { e.stopPropagation(); layer.visible = !layer.visible; refresh(); recordHistory(); };

            const lockBtn = document.createElement('button');
            lockBtn.type = 'button';
            lockBtn.innerHTML = layer.locked ? '<svg viewBox="0 0 24 24" width="13" height="13" stroke="currentColor" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"></rect><path d="M7 11V7a5 5 0 0 1 10 0v4"></path></svg>' : '<svg viewBox="0 0 24 24" width="13" height="13" stroke="currentColor" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"></rect><path d="M7 11V7a5 5 0 0 1 9.9-1"></path></svg>';
            lockBtn.style.padding = '3px'; lockBtn.style.background = 'transparent'; lockBtn.style.border = 'none'; lockBtn.style.cursor = 'pointer'; lockBtn.style.color = layer.locked ? '#e9a0a4' : '#565d6d'; lockBtn.style.display = 'flex'; lockBtn.style.alignItems = 'center';
            lockBtn.title = 'Toggle lock';
            lockBtn.onclick = (e) => { e.stopPropagation(); layer.locked = !layer.locked; refresh(); recordHistory(); };

            const thumb = document.createElement('canvas');
            thumb.width = 20; thumb.height = 20;
            thumb.style.background = '#00000044';
            thumb.style.borderRadius = '3px';
            thumb.style.flexShrink = '0';

            const tCtx = thumb.getContext('2d');
            if (layer.grid && layer.grid.length > 0) {
                const scaleX = 20 / (layerCols(layer) * layer.cellW || 1);
                const scaleY = 20 / (layerRows(layer) * layer.cellH || 1);
                const tScale = Math.min(scaleX, scaleY);
                tCtx.fillStyle = '#ffffff88';
                layer.grid.forEach((r, gy) => r.forEach((c, gx) => {
                    if (c !== ' ') tCtx.fillRect((layer.offsetX + gx * layer.cellW) * tScale, (layer.offsetY + gy * layer.cellH) * tScale, layer.cellW * tScale, layer.cellH * tScale);
                }));
            }

            const name = document.createElement('span');
            name.textContent = layer.name;
            name.style.flex = "1";
            name.title = "Double-click to rename";

            let meta = null;
            if (!layer.image && !layer.bar && !layer.row) {
                const spaced = layer.cellW !== layer.renderW || layer.cellH !== layer.renderH;
                const customSize = layer.cellW !== 18 || layer.cellH !== 18;
                if (spaced || customSize) {
                    meta = document.createElement('span');
                    meta.className = 'layer-meta';
                    if (spaced) {
                        const overlap = layer.cellW < layer.renderW || layer.cellH < layer.renderH;
                        meta.dataset.state = overlap ? 'overlap' : 'spaced';
                        meta.textContent = `${layer.renderW}/${layer.cellW}`;
                        meta.title = `Tile ${layer.renderW}×${layer.renderH} inside ${layer.cellW}×${layer.cellH} step`;
                    } else {
                        meta.dataset.state = 'compact';
                        meta.textContent = `${layer.cellW}×${layer.cellH}`;
                        meta.title = `Compact ${layer.cellW}×${layer.cellH} px grid`;
                    }
                }
            }

            const editBtn = document.createElement('button');
            editBtn.type = 'button';
            editBtn.className = 'rename-layer-btn';
            editBtn.textContent = '✎';
            editBtn.title = 'Rename layer';

            const startRename = () => {
                if (layer.locked) {
                    setStatus('Cannot rename a locked layer.');
                    return;
                }
                if (row.dataset.renaming === 'true') return;
                row.dataset.renaming = 'true';
                row.draggable = false;

                const input = document.createElement('input');
                input.type = 'text';
                input.value = layer.name;
                input.className = 'layer-rename-input';
                input.onclick = e => e.stopPropagation();
                input.ondblclick = e => e.stopPropagation();
                input.onmousedown = e => e.stopPropagation();

                let finished = false;
                const finish = (save) => {
                    if (finished) return;
                    finished = true;
                    row.dataset.renaming = 'false';
                    row.draggable = true;
                    if (save) {
                        const val = input.value.trim();
                        if (val && val !== layer.name) {
                            layer.name = val;
                            recordHistory();
                            updateWorkspace();
                            updateOutput();
                        }
                    }
                    renderLayerList();
                };

                input.onkeydown = e => {
                    if (e.key === 'Enter') {
                        e.preventDefault();
                        e.stopPropagation();
                        finish(true);
                    } else if (e.key === 'Escape') {
                        e.preventDefault();
                        e.stopPropagation();
                        finish(false);
                    }
                };
                input.onblur = () => finish(true);

                name.replaceWith(input);
                editBtn.style.display = 'none';
                if (meta) meta.style.display = 'none';
                setTimeout(() => {
                    input.focus();
                    input.select();
                }, 10);
            };

            editBtn.onclick = (e) => {
                e.stopPropagation();
                startRename();
            };

            name.ondblclick = (e) => {
                e.stopPropagation();
                startRename();
            };

            row.onclick = () => {
                if (row.dataset.renaming === 'true') return;
                if (currentLayerIndex !== index) {
                    currentLayerIndex = index;
                    document.querySelectorAll('#layerList .layer-row').forEach((r, i) => r.classList.toggle('active', i === currentLayerIndex));
                    $('delLayerBtn').disabled = layers.length <= 1 || layers[currentLayerIndex]?.locked;
                    updateLayerInputs(); updateCanvasSize(); render();
                }
                showInspector('grid');
            };

            row.ondblclick = (e) => {
                if (e.target === visBtn || e.target === lockBtn || visBtn.contains(e.target) || lockBtn.contains(e.target)) return;
                e.stopPropagation();
                startRename();
            };

            if (meta) row.append(visBtn, lockBtn, thumb, name, meta, editBtn);
            else row.append(visBtn, lockBtn, thumb, name, editBtn);
            $('layerList').append(row);
        });
        applySidebarFilters();
    }
    function setPreviewMode(enabled) {
        if (!enabled && jeiState) {
            jeiState = null;
            setStatus('JEI page converted to an editable snapshot. Full export now uses your edited layout.');
            updateOutput();
        }
        previewMode = enabled;
        isDrawing = false; labelDrag = null; itemBodyDrag = null; rectDrag = null;
        $('editModeBtn').classList.toggle('primary', !enabled);
        $('previewModeBtn').classList.toggle('primary', enabled);
        $('editModeBtn').ariaPressed = String(!enabled);
        $('previewModeBtn').ariaPressed = String(enabled);
        $('gridToggle').disabled = enabled;
        document.querySelectorAll('.tool-btn[data-tool]').forEach(button => { button.disabled = enabled; });
        canvas.classList.toggle('preview', enabled);
        syncContextBar();
        renderDialogFrame();
        render();
    }
    function alignmentReferenceRect() {
        const base = layers.find(layer => !layer.image && !layer.bar && !layer.row && !layer.rowFrame) || layers[0];
        const w = Math.max(1, gridWidth * (Number(base?.cellW) || 18));
        const h = Math.max(1, gridHeight * (Number(base?.cellH) || globalRowHeight || 18));
        return { x: Number(base?.offsetX) || 0, y: Number(base?.offsetY) || 0, w, h };
    }
    function centerElement(axis) {
        const ref = alignmentReferenceRect();
        const doX = axis === 'x' || axis === 'both', doY = axis === 'y' || axis === 'both';
        const roundHalf = value => Math.round(value * 2) / 2;
        const centerLeft = w => ref.x + (ref.w - w) / 2;
        const centerTop = h => ref.y + (ref.h - h) / 2;
        if (selectedLabel >= 0 && labels[selectedLabel]) {
            const obj = labels[selectedLabel], b = labelBounds(obj);
            if (doX) obj.x = boundedInt(Math.round(centerLeft(b.width)), 0, Math.min(1000, 1016 - b.width), obj.x);
            if (doY) obj.y = boundedInt(Math.round(centerTop(b.height)), 0, 4000, obj.y);
            labelMode = true;
        } else if (selectedItemBody >= 0 && itemBodies[selectedItemBody]) {
            const obj = itemBodies[selectedItemBody];
            if (doX) obj.x = boundedInt(Math.round(centerLeft(16)), 0, 1000, obj.x);
            if (doY) obj.y = boundedInt(Math.round(centerTop(16)), 0, 4000, obj.y);
            itemBodyMode = true;
        } else if (getSelectedButton()) {
            const button = getSelectedButton(), layer = layerOfButton(button);
            if (!layer) return;
            if (layer.locked) { setStatus("The selected button's layer is locked. Unlock it before centering."); return; }
            const bw = button.w * layer.cellW, bh = button.h * layer.cellH;
            if (doX) button.x = Math.max(0, Math.min(layerFittedCols(layer) - button.w, Math.round((centerLeft(bw) - layer.offsetX) / layer.cellW)));
            if (doY) button.y = Math.max(0, Math.min(layerFittedRows(layer) - button.h, Math.round((centerTop(bh) - layer.offsetY) / layer.cellH)));
            currentLayerIndex = layers.indexOf(layer);
            selectedButton = button;
            updateLayerDropdown(); updateLayerInputs();
        } else {
            const layer = layers[currentLayerIndex];
            if (!layer || layer.locked) { setStatus('The active layer is locked. Unlock it before centering.'); return; }
            let box;
            if (layer.image || layer.bar || layer.row) {
                const w = layer.bar ? (layer.bar.segments - 1) * layer.cellW + layer.renderW : layer.row ? (layer.row.count - 1) * layer.cellW + layer.renderW : layer.renderW;
                box = { x: layer.offsetX, y: layer.offsetY, w, h: layer.renderH };
            } else {
                let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
                for (let y = 0; y < (layer.grid || []).length; y++) for (let x = 0; x < (layer.grid[y] || []).length; x++) {
                    if (layer.grid[y][x] === ' ') continue;
                    const left = layer.offsetX + x * layer.cellW + (layer.cellW - layer.renderW) / 2;
                    const top = layer.offsetY + y * layer.cellH + (layer.cellH - layer.renderH) / 2;
                    minX = Math.min(minX, left); minY = Math.min(minY, top);
                    maxX = Math.max(maxX, left + layer.renderW); maxY = Math.max(maxY, top + layer.renderH);
                }
                box = Number.isFinite(minX)
                    ? { x: minX, y: minY, w: maxX - minX, h: maxY - minY }
                    : { x: layer.offsetX, y: layer.offsetY, w: layerFittedCols(layer) * layer.cellW, h: layerFittedRows(layer) * layer.cellH };
            }
            if (doX) layer.offsetX = roundHalf(layer.offsetX + centerLeft(box.w) - box.x);
            if (doY) layer.offsetY = roundHalf(layer.offsetY + centerTop(box.h) - box.y);
            updateLayerInputs();
        }
        renderLabelsList(); renderItemsList(); renderButtonList();
        updateCanvasSize(true); render(); updateOutput();
        setStatus(`Centered ${selectedLabel >= 0 ? 'text label' : selectedItemBody >= 0 ? 'item body' : getSelectedButton() ? 'button' : 'active layer'} ${axis === 'x' ? 'horizontally' : axis === 'y' ? 'vertically' : 'horizontally and vertically'}.`);
    }

    function setupExportAndProjectModals() {
        const projectDialog = $('projectDialog');
        const exportDialog = $('exportDialog');
        $('projectSettingsBtn').onclick = () => openProjectModal();
        $('exportWorkflowBtn').onclick = () => openExportModal('kotlin');
        if ($('closeProjectDialogBtn')) $('closeProjectDialogBtn').onclick = () => projectDialog?.close();
        if ($('closeExportDialogBtn')) $('closeExportDialogBtn').onclick = () => exportDialog?.close();

        [projectDialog, exportDialog].forEach(dlg => {
            dlg?.addEventListener('click', e => { if (e.target === dlg) dlg.close(); });
        });
        if ($('templatesList')) {
            $('templatesList').addEventListener('click', e => {
                if (e.target.closest?.('button') && projectDialog?.open) projectDialog.close();
            });
        }
        [['exportNavKotlin', 'kotlin'], ['exportNavBundle', 'bundle'], ['exportNavBridge', 'bridge'], ['exportNavPng', 'png']].forEach(([id, key]) => {
            const btn = $(id);
            if (!btn) return;
            btn.onclick = () => {
                activateExportSubTab(key);
                if (key === 'bundle') validateExportProject();
            };
        });
        if ($('exportValidationBadge')) {
            $('exportValidationBadge').onclick = () => {
                validateExportProject();
                activateExportSubTab('bundle');
            };
        }
        if ($('exportSaveJsonShortcut')) {
            $('exportSaveJsonShortcut').onclick = () => $('saveProjectBtn')?.click();
        }
        if ($('exportAssetPackModalBtn')) {
            $('exportAssetPackModalBtn').onclick = () => $('exportAssetPackBtn')?.click();
        }
    }

    function setupWorkspaceEvents() {
        inspectorTabs.forEach((name, index) => {
            const tab = $(name + 'Tab');
            if (!tab) return;
            tab.onclick = () => showInspector(name);
            tab.addEventListener('keydown', event => {
                let next;
                if (event.key === 'ArrowRight') next = (index + 1) % inspectorTabs.length;
                if (event.key === 'ArrowLeft') next = (index + inspectorTabs.length - 1) % inspectorTabs.length;
                if (event.key === 'Home') next = 0;
                if (event.key === 'End') next = inspectorTabs.length - 1;
                if (next === undefined) return;
                event.preventDefault(); showInspector(inspectorTabs[next]); $(inspectorTabs[next] + 'Tab').focus();
            });
        });
        setupExportAndProjectModals();
        $('validateExportBtn').onclick = () => { const warnings = validateExportProject(); setStatus(warnings.length ? `Validation found ${warnings.length} potential issue(s). Review Export before downloading.` : 'Validation complete. No obvious export issues found.'); };
        $('exportPngPanelBtn').onclick = () => $('exportPngBtn').click();
        if ($('ctxBrushSelect')) $('ctxBrushSelect').onchange = e => { if (e.target.value) selectBrush(e.target.value); };
        if ($('activeLayerTitle')) {
            $('activeLayerTitle').style.cursor = 'pointer';
            $('activeLayerTitle').title = 'Double-click to rename active layer';
            $('activeLayerTitle').ondblclick = () => {
                const activeRow = document.querySelector('#layerList .layer-row.active');
                const editBtn = activeRow?.querySelector('.rename-layer-btn');
                if (editBtn) editBtn.click();
            };
        }
        $('brushGridSettingsBtn').onclick = () => showInspector('grid');
        $('importAssetsBtn').onclick = () => $('bulkAssetsInput').click();
        $('bulkAssetsInput').onchange = async e => {
            const files = Array.from(e.target.files || []); e.target.value = '';
            await importAssetFiles(files);
        };
        $('exportAssetPackBtn').onclick = () => {
            try { downloadFile(zipFiles(assetPackFiles()), 'application/zip', 'dialo-gui-assets-overlay.zip'); setStatus('Downloaded texture/font overlay. Merge the assets/ directory into your Minecraft resource pack.'); }
            catch (error) { setStatus('Could not export assets: ' + error.message); }
        };
        $('composeScreenBtn').onclick = () => { $('projectDialog')?.close?.(); composeScreenPrompt(); };
        $('newTextureBtn').onclick = () => {
            resetBrushForm(); selectedLabel = -1; labelMode = false; selectedItemBody = -1; itemBodyMode = false; creatingTexture = true;
            const assetsTab = $('sideAssetsTab'); if (assetsTab) assetsTab.click();
            renderLabelsList(); render(); showInspector('component'); $('newBrushChar').focus();
        };
        $('editModeBtn').onclick = () => setPreviewMode(false);
        $('previewModeBtn').onclick = () => setPreviewMode(true);
        $('rulerUnits').onchange = () => render();
        $('rulerSnapToggle').onchange = () => { render(); setStatus($('rulerSnapToggle').checked ? 'Ruler midpoint snapping enabled. Move an object near a cyan midpoint guide to align its center.' : 'Ruler midpoint snapping disabled.'); };
        $('clearRulerBtn').onclick = () => { rulerDrag = null; rulerMeasurement = null; $('rulerSnapToggle').checked = false; updateRulerControls(); render(); setStatus('Ruler measurement cleared.'); };
        $('centerHorizontalBtn').onclick = () => centerElement('x');
        $('centerVerticalBtn').onclick = () => centerElement('y');
        $('centerBothBtn').onclick = () => centerElement('both');
        $('gridToggle').onchange = event => { showGrid = event.target.checked; render(); };
        $('globalSnapToggle').onchange = event => { $('snapToggle').checked = event.target.checked; render(); };
        $('snapToggle').onchange = event => { $('globalSnapToggle').checked = event.target.checked; render(); };
        $('zoomSelect').onchange = event => {
            if (event.target.value === 'fit') { fitCanvas(); return; }
            viewZoom = Math.max(0.5, Math.min(4, Number(event.target.value) || 2)); render();
        };
        $('fitCanvasBtn').onclick = fitCanvas;
        $('zoomOutBtn').onclick = () => stepCanvasZoom(-1);
        $('zoomInBtn').onclick = () => stepCanvasZoom(1);
        document.querySelectorAll('.tool-btn[data-tool]').forEach(button => button.addEventListener('click', () => setEditorTool(button.dataset.tool)));
        setupPanelToggles(); setupCanvasPan();
        window.addEventListener('resize', () => { if ($('zoomSelect').value === 'fit') fitCanvas(); else render(); });
        $('duplicateLayerBtn').onclick = () => {
            const layer = layers[currentLayerIndex];
            layers.splice(currentLayerIndex + 1, 0, { ...layer, name: layer.name + ' copy', grid: layer.grid.map(row => [...row]), buttons: clone(layer.buttons || []) });
            currentLayerIndex++;
            updateLayerDropdown(); updateLayerInputs(); refresh(); showInspector('grid');
        };
        $('exportPngBtn').onclick = () => {
            try {
                const output = createPreviewCanvas();
                const link = document.createElement('a');
                link.download = 'dialogui-preview.png'; link.href = output.toDataURL('image/png'); link.click();
                setStatus('PNG exported at 2× resolution with a transparent background.');
            } catch (error) { setStatus('Could not export PNG: ' + error.message); }
        };
        updateRulerControls();
        renderQuickTextureBrushes();
        syncContextBar();
        renderLabelsList();
    }
