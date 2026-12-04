    // ---- simulated dialog frame (title bar, inputs, action buttons) ---------------------------------
    let showFrame = true;
    function syncFrameZoom() { const f = $('dialogFrame'); if (f) f.style.setProperty('--z', String(viewZoom)); }
    function styledSpan(spec) {
        const s = el('span', { text: spec.text });
        if (spec.useColor) s.style.color = spec.color;
        if (spec.bold) s.style.fontWeight = '700';
        if (spec.italic) s.style.fontStyle = 'italic';
        if (spec.underlined) s.style.textDecoration = 'underline';
        return s;
    }
    function mcButton(label, width, tip) {
        const b = el('div', { class: 'mc-btn', style: '--w:' + width }, el('span', { text: label }));
        if (tip && tip.trim()) {
            const lines = tip.split('\n').map(text => ({ text, color: '#ffffff' }));
            b.addEventListener('mousemove', e => showMcTooltip(lines, e)); b.addEventListener('mouseleave', hideMcTooltip);
        }
        return b;
    }
    function previewInput(inp) {
        const style = '--w:' + inp.width, label = inp.labelVisible !== false ? el('div', { class: 'mc-label', text: inp.label }) : null;
        if (inp.type === 'text') {
            const value = el('input', { class: 'mc-preview-input', type: 'text', value: inp.initial || '', placeholder: inp.placeholder || '', 'data-dialog-input': inp.key, maxlength: inp.maxLength });
            value.disabled = !previewMode;
            return el('div', { class: 'mc-input' }, label, value);
        }
        if (inp.type === 'boolean') {
            const value = el('input', { class: 'mc-preview-check', type: 'checkbox', 'data-dialog-input': inp.key }); value.checked = !!inp.initial; value.disabled = !previewMode;
            return el('label', { class: 'mc-check' }, value, el('span', { text: inp.label }));
        }
        if (inp.type === 'single') {
            const value = el('select', { class: 'mc-preview-input', style, 'data-dialog-input': inp.key }, ...inp.options.map(o => el('option', { value: o.id, text: o.label || o.id })));
            const sel = inp.options.find(o => o.initial) || inp.options[0]; if (sel) value.value = sel.id; value.disabled = !previewMode;
            return el('div', { class: 'mc-input' }, label, value);
        }
        const value = el('input', { class: 'mc-preview-range', type: 'range', style, min: inp.start, max: inp.end, step: inp.step || 'any', value: inp.initial, 'data-dialog-input': inp.key }); value.disabled = !previewMode;
        const valueLabel = el('span', { text: String(inp.initial) }); value.addEventListener('input', () => { valueLabel.textContent = value.value; });
        return el('div', { class: 'mc-slider-wrap' }, label, value, valueLabel);
    }
    function previewValues() {
        const values = {};
        document.querySelectorAll('#dlgInputs [data-dialog-input]').forEach(control => {
            values[control.getAttribute('data-dialog-input')] = control.type === 'checkbox' ? control.checked : control.type === 'range' ? Number(control.value) : control.value;
        });
        return values;
    }
    function previewRouteTarget(kind, target) {
        if (kind === 'screen') {
            const index = screens.findIndex(screen => screen.id === target);
            if (index >= 0) { switchScreen(index); return true; }
        } else {
            const index = screens.findIndex(screen => screen.externalId === target);
            if (index >= 0) { switchScreen(index); return true; }
            setStatus('This target is an external Paper dialog ID; it can only be opened in Minecraft.');
        }
        return false;
    }
    function previewSubmit(action, submitted = true) {
        if (!previewMode) return;
        if (previewJeiAction(action)) return;
        if (submitted) {
            const values = previewValues();
            for (const inp of dialogConfig.inputs) for (const route of (inp.routes || [])) {
                const value = values[inp.key]; let match = false;
                if (value !== undefined) {
                    if (inp.type === 'range') {
                        const n = Number(value), want = Number(route.value);
                        match = ({ equals: n === want, notEquals: n !== want, greaterThan: n > want, greaterOrEqual: n >= want, lessThan: n < want, lessOrEqual: n <= want })[route.operator] === true;
                    } else {
                        const actual = inp.type === 'boolean' ? String(Boolean(value)) : String(value ?? '');
                        const want = String(route.value ?? '');
                        match = ({ equals: actual === want, notEquals: actual !== want, contains: actual.includes(want), startsWith: actual.startsWith(want), endsWith: actual.endsWith(want) })[route.operator] === true;
                    }
                }
                if (match && previewRouteTarget(route.targetKind, route.target)) return;
            }
        }
        if (action?.type === 'goto') previewRouteTarget(action.targetKind || 'screen', action.target);
    }
    function renderDialogFrame() {
        const frame = $('dialogFrame');
        if (!frame) return;
        const d = dialogConfig;
        frame.classList.toggle('plain', !showFrame);
        const title = $('dlgTitle'); title.replaceChildren(styledSpan(d.title));
        if (d.externalTitle.enabled && d.externalTitle.text) title.append(el('span', { class: 'dlg-external', text: 'external: ' + d.externalTitle.text }));
        $('dlgInputs').replaceChildren(...d.inputs.map(previewInput));
        const actions = $('dlgActions'); actions.replaceChildren();
        const btn = (b, action = null) => {
            const element = mcButton(b.label, b.width, b.tooltip);
            if (action) element.addEventListener('click', () => previewSubmit(action, true));
            else element.addEventListener('click', () => previewSubmit(null, true));
            return element;
        };
        if (d.type === 'notice') actions.append(btn(d.notice.custom ? d.notice.button : { label: 'OK', width: 150, tooltip: '' }, d.notice.custom ? d.notice.button.action : null));
        else if (d.type === 'confirmation') actions.append(el('div', { class: 'row' }, btn(d.confirmation.yes, d.confirmation.yes.action), btn(d.confirmation.no, d.confirmation.no.action)));
        else if (d.type === 'multiAction') {
            const m = d.multiAction;
            actions.append(el('div', { class: 'grid', style: `grid-template-columns: repeat(${m.columns}, auto)` }, ...m.actions.map(b => btn(b, b.action))));
            if (m.exitEnabled) actions.append(btn(m.exit, m.exit.action));
        } else {
            const s = d.serverLinks;
            actions.append(el('div', { class: 'grid', style: `grid-template-columns: repeat(${s.columns}, auto)` }, ...s.links.map(l => mcButton(l.label, s.buttonWidth, ''))));
            if (s.exitEnabled) actions.append(btn(s.exit, s.exit.action));
        }
    }

    function setupInteractiveEvents() {
        $('mcItemList').replaceChildren(...MC_ITEM_IDS.map(id => el('option', { value: 'minecraft:' + id })));
        const search = $('itemSearch');
        const showResults = () => {
            const q = search.value.trim();
            $('itemResults').replaceChildren();
            if (!q) return;
            jeiPage(q).items.slice(0, 14).forEach(id => $('itemResults').append(el('button', { text: itemShort(id), onclick: () => { addItemDef(id); search.value = ''; showResults(); } })));
        };
        search.addEventListener('input', showResults);
        search.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); addItemDef(search.value); search.value = ''; showResults(); } });
        $('addItemDefBtn').onclick = () => { addItemDef(search.value); search.value = ''; showResults(); };
        $('buttonToolBtn').onclick = toggleButtonTool;
        $('frameToggle').onchange = e => { showFrame = e.target.checked; renderDialogFrame(); render(); };
        $('exportMode').onchange = e => { exportOptions.mode = e.target.value; updateOutput(); };
        if ($('exportMode')) $('exportMode').value = exportOptions.mode;
        $('exportHeader').onchange = e => { exportOptions.header = e.target.checked; updateOutput(); };
        $('exportGuiVar').oninput = e => { exportOptions.guiVar = e.target.value; updateOutput(); };
        $('exportIconVar').oninput = e => { exportOptions.iconVar = e.target.value; updateOutput(); };
        if ($('exportPackage')) $('exportPackage').oninput = e => { exportOptions.packageName = e.target.value; updateOutput(); };
        if ($('exportClassName')) $('exportClassName').oninput = e => { exportOptions.className = e.target.value; updateOutput(); };
        if ($('exportResourcePath')) $('exportResourcePath').oninput = e => { exportOptions.resourcePath = e.target.value; updateOutput(); };
        for (const id of ['dialogPane', 'itemCellForm', 'buttonForm', 'labelInteractive']) $(id).addEventListener('focusout', endHistoryEdit);
        canvas.addEventListener('mousemove', e => {
            if (isDrawing || labelDrag || itemBodyDrag || buttonDrag) { hideMcTooltip(); return; }
            const lines = hoverTargetAt(canvasPoint(e));
            if (lines) showMcTooltip(lines, e); else hideMcTooltip();
        });
        canvas.addEventListener('mouseleave', hideMcTooltip);
        window.addEventListener('mousemove', moveButtonDrag);
        window.addEventListener('mouseup', () => { if (buttonDrag) finishButtonDrag(); });
        window.addEventListener('keydown', e => {
            const target = e.target;
            if (target?.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target?.tagName || '')) return;
            if (!previewMode && getSelectedButton() && (e.key === 'Delete' || e.key === 'Backspace')) { e.preventDefault(); deleteSelectedButton(); }
        });
        renderDialogPanel(); renderItemDefs(); renderButtonList(); renderDialogFrame();
    }

    function importContent(dsl) {
        for (const match of dsl.matchAll(/ingredient\(\s*'([^'])'\s*,\s*assets\.texture\("([a-z0-9_:/-]+)"\)\s*\)/g)) {
            const [, char, assetId] = match;
            if (!validBrushChar(char) || !validAssetId(assetId)) continue;
            const existing = customBrushes.find(b => brushAssetId(b) === assetId);
            if (existing) existing.char = char;
            else customBrushes.push({char, assetId, type:'texture', content:'', font:AUTO_BRUSH_FONT, glyph:autoBrushGlyph(char)});
        }
        const literal = '"((?:\\\\.|[^"\\\\])*)"';
        const ingredient = new RegExp("ingredient\\(\\s*'([^'])'\\s*,\\s*Component\\.text\\(" + literal + '\\)(?:\\.font\\(Key\\.key\\(' + literal + '\\)\\))?\\s*\\)', 'g');
        for (const match of dsl.matchAll(ingredient)) {
            const char = match[1], content = decodeKotlin(match[2]), font = match[3] ? decodeKotlin(match[3]) : 'minecraft:default';
            if (!validBrushChar(char)) continue;
            const existing = customBrushes.find(b => b.char === char);
            const b = { char, type: 'texture', content: existing?.content || '', filename: existing?.filename, font, glyph: content };
            if (existing) Object.assign(existing, b); else customBrushes.push(b);
        }
        for (const match of dsl.matchAll(/^\s*\/\/ Texture size: ([^\n]+)$/gm)) {
            try {
                const data = JSON.parse(match[1]);
                const brush = customBrushes.find(b => b.char === data.char);
                if (brush && validTextureSize(data.width) && validTextureSize(data.height)) { brush.width = data.width; brush.height = data.height; }
            } catch { setStatus('Ignored invalid texture size metadata.'); }
        }
    }
    function setupContentEvents() {
        setupLabelEvents(); setupItemBodyEvents(); setupInteractiveEvents();
        $('cancelBrushBtn').onclick = resetBrushForm;
        $('sliceTextureBtn').onclick = () => {
            try { sliceTextureBrush(customBrushes.find(b => b.char === (editingBrush || currentBrushRaw)), Number($('sliceColumns').value), Number($('sliceRows').value)); }
            catch (error) { setStatus(error.message); }
        };
        $('newBrushFile').onchange = () => { $('brushWidth').value = ''; $('brushHeight').value = ''; };
        $('addCustomBrushBtn').onclick = async () => {
            const epoch = projectEpoch;
            const button = $('addCustomBrushBtn');
            const char = $('newBrushChar').value;
            const existing = customBrushes.find(b => b.char === char);
            const explicitFont = $('brushFont').value.trim(), explicitGlyph = parseGlyph($('brushGlyph').value.trim());
            const font = explicitFont || AUTO_BRUSH_FONT, glyph = explicitGlyph || autoBrushGlyph(char);
            try {
                if (!validBrushChar(char)) throw new Error('Choose one letter, digit or symbol; M, S, m and s are reserved.');
                if (existing && editingBrush !== char) throw new Error('That ID exists. Use its Edit button or choose another ID.');
                if (!validFont(font) || !glyph) throw new Error('Invalid font key or glyph. Leave both blank for automatic assignment.');
                button.disabled = true;
                const file = $('newBrushFile').files[0];
                const imported = file ? await normalizeImageToPng(file) : null;
                if (epoch !== projectEpoch) throw new Error('Project changed while the image was loading. Add the brush again.');
                const content = imported?.content ?? existing?.content ?? '';
                const autoSize = $('brushWidth').value === '' && $('brushHeight').value === '';
                const width = autoSize ? imported?.width ?? existing?.imageObj?.naturalWidth ?? existing?.width ?? 18 : Number($('brushWidth').value);
                const height = autoSize ? imported?.height ?? existing?.imageObj?.naturalHeight ?? existing?.height ?? 18 : Number($('brushHeight').value);
                if (!validTextureSize(width) || !validTextureSize(height)) throw new Error('Set both texture dimensions between 1 and 8192 pixels, or leave both blank for native size.');
                const filename = file?.name || existing?.filename;
                const assetId = existing ? brushAssetId(existing) : ($('brushAssetId').value.trim() || nextAssetId(filename));
                if (!validAssetId(assetId) || customBrushes.some(b => b !== existing && brushAssetId(b) === assetId)) throw new Error('Choose a unique asset ID such as editor:slot.');
                if (customBrushes.find(b => b.char === char) !== existing) throw new Error('That brush changed while the image loaded. Choose another ID or edit it again.');
                addBrushObj(char, 'texture', content, filename, font, glyph, { width, height, assetId });
                resetBrushForm(); setStatus('Brush saved. Click the grid to place it.');
            } catch (error) { setStatus(error.message); }
            finally { button.disabled = false; }
        };

        $('saveProjectBtn').onclick = () => {
            const url = URL.createObjectURL(new Blob([JSON.stringify(projectData(), null, 2)], { type: 'application/json' }));
            const link = document.createElement('a'); link.href = url; link.download = 'dialogui-project.json'; link.click();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
        };
        $('loadProjectFile').onchange = async e => {
            const file = e.target.files[0];
            if (!file) return;
            const epoch = projectEpoch;
            try {
                const data = JSON.parse(await file.text());
                if (epoch !== projectEpoch) throw new Error('Project changed while the file was loading. Open the file again.');
                loadProject(data); setStatus('Project opened.');
            }
            catch (error) { setStatus(error.message); }
            e.target.value = '';
        };
    }

    const TILE_SIZE = 16;
    const PNG_SCALE = 2;
    const MAX_COLUMNS = 30;

    let gridWidth = 9;
    let gridHeight = 6;
    let globalRowHeight = 18;

    let layers = [];
    let currentLayerIndex = 0;
    let currentBrushRaw = 'M';
    let isDrawing = false;

    let customBrushes = [];

    const canvas = document.getElementById('gridCanvas');
    const ctx = canvas.getContext('2d');

    const imgMain = new Image();
    const imgSub = new Image();
    let imagesLoaded = 0;

    imgMain.onload = imgSub.onload = () => { imagesLoaded++; if (imagesLoaded === 2) { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init); else init(); } };
    imgMain.src = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAIAAAABgCAQAAAB/c7LCAAAC80lEQVR4nO2c0W3kMAxER4ab2j5SiQvZRk51ZMvSfayVHHCRyIiixoD58hNApjyedbIiTStBohQArx8GngAyAGE8nYeMkKqGwXjF/Jsl/kDRaCsFYz/n5MPxmvkNBhx4nL/99Pn/e/ljvPABlPF43fy7bQqfY988jfG6+U1/Anqs8udffmWRAdclDGALYBMGsAWwCQPYAtjc3gDTSrCu1Q5S/AwMd8C3/Ef3OK/4OZjugHc6/IcYb2eX89lkHL82m1eu/ZVzd1DWE1whfgso6wnO7MyTM89duf06IAxgC2ATBrAFsAkD2ALYhAFsAS2e8iFT2J9o5+O9sToO4RgAeC27nN+ztfNxSbQyn09p+PLzglRzz918PAufriqfT9n6eNwRY0FEgaW/oGRPZQCArffhHBPyeWl+y/lnkEppp6UP9FNWTT7fm0OKfwBIzTvEyvsO7NYDpNNqZHnPb+Wy64BVhAFsAWzCALYANmEAWwCbMIAtgEXNUPcVmbq1f8CznrDgDjD2DxjqCRIZSMk/4RpNZia020skYO+eIKGTz0vUfN/Gp+cHdLbLN/vxZzhvmWJFPWBr9+Of/foTGEtr1/QOfZXE/hc551+PJadfWA+4QqsCh9suhCphAFsAmzCALYBNGMAWwOb2Bri/LyD1H/Tirf0JGn0L3heQ+g+8+hN0+tzfF5D6D/rx1v4EWZ97f8DncJ5xYMXLNCv2D6DFa+b33z+AFq+bf9n+AYx4zfy3XweEAWwBbMIAtgA2YQBbAJswoDVw3Qb3ueyA7/N3Kae3xM6pB3Sev8/p17fuLyCN2+sB7X7+CZffrwfI0f71gF4/f8kQXZD6C5Bs+wk6PyEXvwUU+wNI/QXW/QSbkOsBJ1J/gXU/wSaL6gHanF3qL7DuJ6g75+/GgWkLoSu8+jBGrATZAtiEAWwBbMIAtgA2YYDXxNYEe9n+AdIBGiFSPeHK+wfYnw6nVD4aQ+96QntcItdXhx0RDVA0vEv1hEvvH/AXrqmhE0ZJszYAAAAASUVORK5CYII=";
    imgSub.src = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAIAAAABgCAQAAAB/c7LCAAADIUlEQVR4nO2c0ZXiMAxFnzlphBqglKFKUgrUQCnejyTs2SWRFMv2yxx0f2DGlqMoASz5xQka+QbgsdJwATACUNoTgKweZZ20+FBobxh/8NnfLN2yqdcK9zyFr9TeMv6p3Pz5frd2/d843L8Bud3pAz9Adt0B4ok7+gLA1WlvHd9xB+xhv/sP4a8aPOYvlk4BOC4RALYDbCIAbAfYRADYDrD5+gC4ZoKX+fUp9mpnXwPHHbC4nz6mrX3s6+D8CIwYqfZ+Bj3Xvm/8/2VsL6VVEeBfhnbJ5sRWeABzPaEpxF8BYz2hMQPz4MxjL3z9PCACwHaATQSA7QCbCADbATYRgD6H2Z/vXfQuVRgu2M7HpbalHUqfidzthPZy2s7HNZeN+Xy6F+d149/14WYMo5iRjTiL5svyuEgavcvjDXGVxExs6guuyJq+ILcvlwj1gATgJmZslnx+u0dW7RNuYj2hBidgKy3VklV7Pr/ertn3KZWK9YCyE7P3qTG+l5gIsR1gEwFgO8AmAsB2gE0EgO0Am18SgPrrx0suO/TI0z36gWmJtV09ocMd4NQPOOoJGiOQUvtV6K10V6OC3F4jAYN4gLdY3XECTs4tL1CeCiKbgvRZr+/CowBISj2iBidJj/9T6eYrO4lO9YDlzf9OXit98DxXsGM94PNQRxAv9OCXTITaEQFgO8AmAsB2gE0EgO0Am68PQPPnBTT9gWTv1SdY/OvwvICmP2ilT7D51/x5Ablds9dH943fQR9wLs4qnoAiz6hBj/0DaPaW8dvvH0Czt43fbf8Ahr1l/K+fB0QA2A6wiQCwHWATAWA7wCYCML185ktHlbfXZp4Jtlt/v6J8xtenHiCsv9fQ62eU6jv61AMGSHr+Cnp9+XkE3dr3vIL+PMMg7heYR8gPwEMQMLzmAN4L15hfbcURM2o2qF2/u64v8O4nuAm5HjCj6Qsc+wHK+oRO9QDrN7imL9i/n6B+7x+oHqDpC7z7CbYjZoJsB9hEANgOsIkAsB1gEwGoM4xWTzjw/gFaB80Rm57/0PsHONHqCUffP8DghIZWTzj0/gF/ABc2yIPoIRkpAAAAAElFTkSuQmCC";

    const MASK_TO_COORD = {
        13: [1, 0], 11: [2, 0], 12: [3, 0], 10: [4, 0], 140: [5, 0], 206: [6, 0], 74: [7, 0],
        14: [0, 1], 78: [1, 1], 142: [2, 1], 5: [3, 1], 3: [4, 1], 173: [5, 1], 255: [6, 1], 91: [7, 1],
        7: [0, 2], 23: [1, 2], 39: [2, 2], 143: [3, 2], 79: [4, 2], 37: [5, 2], 55: [6, 2], 19: [7, 2],
        8: [0, 3], 45: [1, 3], 27: [2, 3], 47: [3, 3], 31: [4, 3], 127: [5, 3], 63: [6, 3], 191: [7, 3],
        1: [0, 4], 141: [1, 4], 75: [2, 4], 159: [3, 4], 111: [4, 4], 95: [5, 4], 15: [6, 4], 175: [7, 4],
        9: [0, 5], 6: [1, 5], 0: [2, 5], 4: [3, 5], 2: [4, 5], 223: [5, 5], 207: [6, 5], 239: [7, 5]
    };

    function createEmptyGrid(w, h) {
        const arr = [];
        for(let y=0; y<h; y++) arr.push(new Array(w).fill(' '));
        return arr;
    }

    function init() {
        setupSidebarViews();
        layers.push({ name: "Default Layer", visible: true, locked: false, buttons: [], grid: createEmptyGrid(gridWidth, gridHeight), cellW: 18, cellH: 18, renderW: 18, renderH: 18, offsetX: 0, offsetY: 0 });
        updateLayerDropdown();
        updateLayerInputs();
        updateCanvasSize();
        setupEvents();
        setupWorkspaceEvents();
        setupDragAndDrop();
        renderCustomBrushesList();
        fitCanvas();
        updateOutput();
        initializeHistory();
        setupHistoryEvents();
        setupAutosave();
        syncToolButtons();
    }

    function loadBrushImage(brush) {
        brush.imageObj = null;
        if (brush.type !== 'texture' || !brush.content) return;
        const source = brush.content;
        const img = new Image();
        img.onload = () => {
            if (brush.content !== source) return;
            brush.imageObj = img;
            if (brush.width == null && validTextureSize(img.naturalWidth) && validTextureSize(img.naturalHeight)) {
                brush.width = img.naturalWidth; brush.height = img.naturalHeight;
            }
            updateCanvasSize(); refresh();
        };
        img.onerror = () => setStatus('Could not load preview for brush ' + brush.char);
        img.src = source;
    }

    function renderCustomBrushesList() {
        const list = document.getElementById('customBrushesList');
        list.className = 'gallery-grid';
        list.replaceChildren();
        customBrushes.forEach(b => {
            const item = document.createElement('div');
            item.className = 'gallery-item' + (currentBrushRaw === b.char ? ' active' : '');
            item.title = (b.filename || 'Texture') + (b.width ? ` (${b.width} x ${b.height})` : '');
            item.onclick = (e) => {
                if (e.target.className !== 'delete-btn') {
                    selectBrush(b.char);
                    editBrush(b);
                }
            };
            item.ondblclick = () => {
                if (b.type === 'texture' && typeof openPixelStudio === 'function') openPixelStudio({ brush: b });
            };

            if (b.type === 'texture' && b.content) {
                const image = document.createElement('img');
                image.src = b.content; image.alt = '';
                item.append(image);
            }

            const charLabel = document.createElement('div');
            charLabel.className = 'char-label';
            charLabel.textContent = b.char;
            item.append(charLabel);

            const delBtn = document.createElement('button');
            delBtn.className = 'delete-btn';
            delBtn.textContent = 'X';
            delBtn.title = 'Delete brush ' + b.char;
            delBtn.onclick = (e) => {
                e.stopPropagation();
                layers.forEach(l => l.grid.forEach(row => row.forEach((c, x) => { if (c === b.char) row[x] = ' '; })));
                customBrushes = customBrushes.filter(other => other !== b);
                if (editingBrush === b.char) resetBrushForm();
                selectBrush(currentBrushRaw === b.char ? 'M' : currentBrushRaw);
                refresh();
            };
            item.append(delBtn);
            list.append(item);
        });
        applySidebarFilters();
        if (typeof renderQuickTextureBrushes === 'function') renderQuickTextureBrushes();
        if (typeof syncContextBar === 'function') syncContextBar();
    }

    function updateLayerDropdown() {
        renderLayerList();
        const select = document.getElementById('layerSelect');
        if (!select) return;
        select.innerHTML = '';
        layers.forEach((l, idx) => {
            const opt = document.createElement('option');
            opt.value = idx;
            opt.textContent = `Layer ${idx}: ${l.name}`;
            if (idx === currentLayerIndex) opt.selected = true;
            select.appendChild(opt);
        });
    }

    function resizeGrid(w, h) {
        // Explicit dimension edits take priority over any stale canvas gesture state.
        // updateCanvasSize() defers work during painting/label dragging, which can otherwise
        // leave the visible canvas at the old bounds after an imported/moved layer is resized.
        isDrawing = false;
        labelDrag = null;
        itemBodyDrag = null;
        buttonDrag = null;
        buttonMoveDrag = null;
        imgDrag = null;
        panGesture = null;
        rulerDrag = null;
        rectDrag = null;
        updateRulerControls();

        w = boundedInt(w, 1, MAX_COLUMNS, gridWidth);
        h = boundedInt(h, 1, 50, gridHeight);
        document.getElementById('heightInput').value = h;
        document.getElementById('widthInput').value = w;
        let refW = 0, refH = 0;
        layers.forEach(layer => {
            if (!layer || layer.bar || layer.row || layer.rowFrame) return;
            const ox = Number(layer.offsetX) || 0, oy = Number(layer.offsetY) || 0;
            if (layer.image) {
                refW = Math.max(refW, ox + (Number(layer.renderW) || 0));
                refH = Math.max(refH, oy + (Number(layer.renderH) || 0));
            } else {
                refW = Math.max(refW, ox + w * Math.max(1, Number(layer.cellW) || 18));
                refH = Math.max(refH, oy + h * Math.max(1, Number(layer.cellH) || 18));
            }
        });
        layers.forEach(layer => {
            const oldGrid = Array.isArray(layer.grid) ? layer.grid : [];
            const isVirtual = Boolean(layer.image || layer.bar || layer.row || layer.rowFrame);
            const cellW = Math.max(1, Number(layer.cellW) || 18);
            const cellH = Math.max(1, Number(layer.cellH) || 18);
            const targetW = isVirtual ? w : Math.min(MAX_LAYER_GRID_CELLS, Math.max(w, Math.floor((refW - (Number(layer.offsetX) || 0)) / cellW)));
            const targetH = isVirtual ? h : Math.min(MAX_LAYER_GRID_CELLS, Math.max(h, Math.floor((refH - (Number(layer.offsetY) || 0)) / cellH)));
            const newGrid = [];
            for (let y = 0; y < targetH; y++) {
                const oldRow = Array.isArray(oldGrid[y]) ? oldGrid[y] : [];
                const row = [];
                for (let x = 0; x < targetW; x++) row.push(oldRow[x] || ' ');
                newGrid.push(row);
            }
            layer.grid = newGrid;
            // Keep custom button hitboxes inside the newly resized grid.
            if (Array.isArray(layer.buttons)) {
                for (const button of layer.buttons) {
                    button.w = Math.max(1, Math.min(targetW, Number(button.w) || 1));
                    button.h = Math.max(1, Math.min(targetH, Number(button.h) || 1));
                    button.x = Math.max(0, Math.min(targetW - button.w, Number(button.x) || 0));
                    button.y = Math.max(0, Math.min(targetH - button.h, Number(button.y) || 0));
                }
            }
        });
        gridWidth = w;
        gridHeight = h;

        // Special layers derive their backing grids from model data. Rebuild them
        // after the dimensions change so slot rows and bars cannot extend beyond
        // the new column count (and keep selection-frame siblings in sync).
        const activeLayer = layers[currentLayerIndex];
        const specialLayers = layers.slice();
        for (const layer of specialLayers) {
            if (!layers.includes(layer)) continue;
            if (layer.row) applyRow(layer);
            else if (layer.bar) applyBar(layer);
        }
        currentLayerIndex = activeLayer && layers.includes(activeLayer)
            ? layers.indexOf(activeLayer)
            : Math.max(0, Math.min(currentLayerIndex, layers.length - 1));

        updateCanvasSize(true);
        updateLayerDropdown();
        updateLayerInputs();
        render();
        updateOutput();
    }

    let canvasOriginX = 0, canvasOriginY = 0;
    let canvasLogicalWidth = 162, canvasLogicalHeight = 108;
    let displayScale = 2, displayPixelRatio = 1;
    function updateCanvasResolution() {
        displayPixelRatio = Number.isFinite(window.devicePixelRatio) && window.devicePixelRatio > 0 ? window.devicePixelRatio : 1;
        displayScale = viewZoom * displayPixelRatio;
        const width = Math.ceil(canvasLogicalWidth * displayScale);
        const height = Math.ceil(canvasLogicalHeight * displayScale);
        if (canvas.width !== width) canvas.width = width;
        if (canvas.height !== height) canvas.height = height;
        ctx.imageSmoothingEnabled = false;
    }
    function createPreviewCanvas() {
        const output = document.createElement('canvas');
        output.width = Math.ceil(canvasLogicalWidth * PNG_SCALE);
        output.height = Math.ceil(canvasLogicalHeight * PNG_SCALE);
        renderScene(output.getContext('2d'), output, PNG_SCALE, true);
        return output;
    }
    function updateCanvasSize(force = false) {
        if (!force && (isDrawing || labelDrag)) return;
        let minX = 0, minY = 0;
        let maxW = 0;
        let maxH = 0;
        layers.forEach(l => {
            maxW = Math.max(maxW, gridWidth * l.cellW + l.offsetX);
            maxH = Math.max(maxH, gridHeight * l.cellH + l.offsetY);
        });
        for (const layer of drawLayers()) layer.grid.forEach((row, y) => row.forEach((char, x) => {
            if (char === ' ') return;
            // Standalone image layers use Offset X/Y as the image's top-left corner.
            // Ordinary tile layers center rendered artwork inside each grid cell.
            const left = layer.offsetX + x * layer.cellW + (layer.image ? 0 : (layer.cellW - layer.renderW) / 2);
            const top = layer.offsetY + y * layer.cellH + (layer.image ? 0 : (layer.cellH - layer.renderH) / 2);
            minX = Math.min(minX, left); minY = Math.min(minY, top);
            maxW = Math.max(maxW, left + layer.renderW); maxH = Math.max(maxH, top + layer.renderH);
        }));
        canvasOriginX = minX; canvasOriginY = minY;
        labels.forEach(label => { const bounds = labelBounds(label); maxW = Math.max(maxW, label.x + bounds.width + 4); maxH = Math.max(maxH, label.y + bounds.height + 4); });
        canvasLogicalWidth = (maxW || gridWidth * 18) - minX;
        canvasLogicalHeight = (maxH || gridHeight * 18) - minY;
        updateCanvasResolution();
    }

    function calculateMask(grid, x, y, char) {
        if (char === 'm' || char === 's') return 0;

        const has = (dx, dy) => {
            const nx = x + dx;
            const ny = y + dy;
            return grid[ny] && grid[ny][nx] === char;
        };

        const n = has(0, -1), w = has(-1, 0), e = has(1, 0), s = has(0, 1);
        const nw = has(-1, -1), ne = has(1, -1), sw = has(-1, 1), se = has(1, 1);

        let mask = (n ? 1 : 0) | (w ? 2 : 0) | (e ? 4 : 0) | (s ? 8 : 0);
        if (n && w && nw) mask |= 16;
        if (n && e && ne) mask |= 32;
        if (s && w && sw) mask |= 64;
        if (s && e && se) mask |= 128;

        return mask;
    }

    function render() {
        updateCanvasResolution();
        updateWorkspace(); syncFrameZoom();
        renderScene(ctx, canvas, displayScale, previewMode);
    }
    function renderScene(ctx, target, scale, preview) {
        ctx.clearRect(0, 0, target.width, target.height);
        ctx.imageSmoothingEnabled = false;
        ctx.save(); ctx.translate(-canvasOriginX * scale, -canvasOriginY * scale);

        const activeLayer = layers[currentLayerIndex];
        for (const layer of drawLayers()) {
            ctx.globalAlpha = preview || layer.sourceLayerIndex === currentLayerIndex ? 1.0 : 0.65;

            const rows = layerRows(layer), cols = layerCols(layer);
            for (let y = 0; y < rows; y++) {
                for (let x = 0; x < cols; x++) {
                    const char = layer.grid[y][x];
                    if (char !== ' ') {
                        const drawW = layer.renderW * scale;
                        const drawH = layer.renderH * scale;
                        const cellW = layer.cellW * scale;
                        const cellH = layer.cellH * scale;

                        // Image layers are free-positioned artwork; their offset is the top-left.
                        // Other layers center each rendered tile inside its cell spacing.
                        const offsetX = (layer.offsetX * scale) + (x * cellW) + (layer.image ? 0 : (cellW - drawW) / 2);
                        const offsetY = (layer.offsetY * scale) + (y * cellH) + (layer.image ? 0 : (cellH - drawH) / 2);

                        const customBrush = customBrushes.find(b => b.char === char);
                        const itemDef = customBrush ? null : itemDefs.find(d => d.char === char);

                        if (itemDef) {
                            drawDefIcon(ctx, itemDef, offsetX, offsetY, drawW, drawH, !preview && (itemDef.action.type !== 'none' || itemDef.hover.mode !== 'none'));
                        } else if (customBrush) {
                            if (customBrush.type === 'texture' && customBrush.imageObj) {
                                ctx.drawImage(customBrush.imageObj, offsetX, offsetY, drawW, drawH);
                            } else {
                                ctx.fillStyle = 'rgba(255, 0, 255, 0.3)';
                                ctx.fillRect(offsetX, offsetY, drawW, drawH);
                                ctx.strokeStyle = '#f0f';
                                ctx.strokeRect(offsetX, offsetY, drawW, drawH);
                            }
                        } else if (['M', 'S', 'm', 's'].includes(char)) {
                            const mask = calculateMask(layer.grid, x, y, char);
                            const coords = MASK_TO_COORD[mask] || [2, 5];
                            const img = (char.toUpperCase() === 'M') ? imgMain : imgSub;

                            ctx.drawImage(img, coords[0] * TILE_SIZE, coords[1] * TILE_SIZE, TILE_SIZE, TILE_SIZE, offsetX, offsetY, drawW, drawH);
                        }
                    }
                }
            }
        }
        ctx.globalAlpha = 1.0;
        if (activeLayer && showGrid && !preview) {
            const activeCols = layerFittedCols(activeLayer);
            const activeRows = layerFittedRows(activeLayer);
            const gridLeft = activeLayer.offsetX * scale;
            const gridTop = activeLayer.offsetY * scale;
            const gridRight = (activeLayer.offsetX + activeCols * activeLayer.cellW) * scale;
            const gridBottom = (activeLayer.offsetY + activeRows * activeLayer.cellH) * scale;
            ctx.save();
            ctx.strokeStyle = 'rgba(22, 26, 32, 0.28)';
            ctx.lineWidth = 1;
            for (let x = 0; x <= activeCols; x++) {
                const lineX = (activeLayer.offsetX + x * activeLayer.cellW) * scale;
                ctx.beginPath(); ctx.moveTo(lineX, gridTop); ctx.lineTo(lineX, gridBottom); ctx.stroke();
            }
            for (let y = 0; y <= activeRows; y++) {
                const lineY = (activeLayer.offsetY + y * activeLayer.cellH) * scale;
                ctx.beginPath(); ctx.moveTo(gridLeft, lineY); ctx.lineTo(gridRight, lineY); ctx.stroke();
            }
            const baseLayer = layers[0];
            const isCustomGrid = activeLayer.offsetX !== 0 || activeLayer.offsetY !== 0
                || (baseLayer && (activeLayer.cellW !== baseLayer.cellW || activeLayer.cellH !== baseLayer.cellH));
            if (isCustomGrid) {
                ctx.strokeStyle = 'rgba(124, 164, 255, 0.72)';
                ctx.lineWidth = 1;
                ctx.beginPath();
                ctx.moveTo(gridLeft, gridTop); ctx.lineTo(gridRight, gridTop);
                ctx.lineTo(gridRight, gridBottom); ctx.lineTo(gridLeft, gridBottom);
                ctx.closePath();
                ctx.stroke();
            }
            ctx.restore();
        }
        drawLabels(ctx, scale, preview);
        drawItemBodies(ctx, scale, preview);
        drawStateTints(ctx, scale);
        drawButtonRegions(ctx, scale, preview);
        drawRectPreview(ctx, scale, target, preview);
        drawAlignmentGuides(ctx, scale, target, preview);
        drawRulerOverlay(ctx, scale, target, preview);
        drawInteractionMetrics(ctx, scale, target, preview);
        ctx.restore();
    }

    function drawRectPreview(ctx, scale, target, preview) {
        if (preview || !rectDrag) return;
        const layer = layers[currentLayerIndex];
        if (!layer) return;
        const x0 = Math.min(rectDrag.startX, rectDrag.endX);
        const x1 = Math.max(rectDrag.startX, rectDrag.endX);
        const y0 = Math.min(rectDrag.startY, rectDrag.endY);
        const y1 = Math.max(rectDrag.startY, rectDrag.endY);
        const cols = x1 - x0 + 1, rows = y1 - y0 + 1;
        const left = (layer.offsetX + x0 * layer.cellW) * scale;
        const top = (layer.offsetY + y0 * layer.cellH) * scale;
        const width = cols * layer.cellW * scale;
        const height = rows * layer.cellH * scale;
        const erasing = rectDrag.brush === ' ';
        const dpr = Math.max(1, displayPixelRatio || 1);
        ctx.save();
        ctx.fillStyle = erasing ? 'rgba(232, 93, 117, 0.22)' : 'rgba(110, 168, 255, 0.24)';
        if (rectDrag.hollow && cols > 2 && rows > 2) {
            const cw = layer.cellW * scale, ch = layer.cellH * scale;
            ctx.fillRect(left, top, width, ch);
            ctx.fillRect(left, top + height - ch, width, ch);
            ctx.fillRect(left, top + ch, cw, height - ch * 2);
            ctx.fillRect(left + width - cw, top + ch, cw, height - ch * 2);
        } else {
            ctx.fillRect(left, top, width, height);
        }
        ctx.strokeStyle = erasing ? '#ff7b93' : '#78b7ff';
        ctx.lineWidth = 2 * dpr;
        ctx.setLineDash([4 * dpr, 3 * dpr]);
        ctx.strokeRect(left, top, width, height);
        ctx.setLineDash([]);
        ctx.restore();
    }

    function rulerGridSnapshot() {
        const layer = layers[currentLayerIndex];
        return {
            offsetX: Number(layer?.offsetX) || 0,
            offsetY: Number(layer?.offsetY) || 0,
            cellW: Math.max(1, Number(layer?.cellW) || 18),
            cellH: Math.max(1, Number(layer?.cellH) || 18)
        };
    }
    function updateRulerControls() {
        const hasMeasurement = Boolean(rulerDrag || rulerMeasurement);
        if ($('rulerSnapToggle')) $('rulerSnapToggle').disabled = !hasMeasurement;
        if ($('clearRulerBtn')) $('clearRulerBtn').disabled = !hasMeasurement;
        if (typeof syncContextBar === 'function') syncContextBar();
    }
    function rulerMidpoint() {
        const measurement = rulerDrag || rulerMeasurement;
        if (!measurement) return null;
        return { x: (measurement.start.x + measurement.end.x) / 2, y: (measurement.start.y + measurement.end.y) / 2 };
    }
    function snapBoxToRulerMidpoint(x, y, w, h) {
        if (!$('rulerSnapToggle')?.checked) return { x, y, snappedX: false, snappedY: false };
        const midpoint = rulerMidpoint();
        if (!midpoint) return { x, y, snappedX: false, snappedY: false };
        const tolerance = 5; // GUI pixels, independent of display zoom.
        let snappedX = false, snappedY = false;
        if (Math.abs((x + w / 2) - midpoint.x) <= tolerance) { x = midpoint.x - w / 2; snappedX = true; }
        if (Math.abs((y + h / 2) - midpoint.y) <= tolerance) { y = midpoint.y - h / 2; snappedY = true; }
        return { x: Math.round(x * 2) / 2, y: Math.round(y * 2) / 2, snappedX, snappedY };
    }
    function activeObjectBounds() {
        if (rectDrag) {
            const layer = layers[currentLayerIndex];
            if (layer) {
                const x0 = Math.min(rectDrag.startX, rectDrag.endX), x1 = Math.max(rectDrag.startX, rectDrag.endX);
                const y0 = Math.min(rectDrag.startY, rectDrag.endY), y1 = Math.max(rectDrag.startY, rectDrag.endY);
                return {
                    x: layer.offsetX + x0 * layer.cellW,
                    y: layer.offsetY + y0 * layer.cellH,
                    w: (x1 - x0 + 1) * layer.cellW,
                    h: (y1 - y0 + 1) * layer.cellH,
                    label: rectDrag.hollow ? 'Hollow rect' : (rectDrag.brush === ' ' ? 'Erase rect' : 'Fill rect')
                };
            }
        }
        if (labelDrag && labels[labelDrag.index]) {
            const obj = labels[labelDrag.index], b = labelBounds(obj);
            return { x: obj.x, y: obj.y, w: b.width, h: b.height, label: 'Label' };
        }
        if (itemBodyDrag && itemBodies[itemBodyDrag.index]) {
            const obj = itemBodies[itemBodyDrag.index];
            return { x: obj.x, y: obj.y, w: 16, h: 16, label: 'Item body' };
        }
        if (imgDrag) {
            const layer = layers[currentLayerIndex];
            if (!layer) return null;
            const bounds = layerVisualBounds(layer);
            if (!bounds) return null;
            return { x: bounds.x, y: bounds.y, w: bounds.w, h: bounds.h, label: layer.name || 'Layer', isLayer: true };
        }
        if (buttonMoveDrag) {
            const { button, layer } = buttonMoveDrag;
            return { x: layer.offsetX + button.x * layer.cellW, y: layer.offsetY + button.y * layer.cellH, w: button.w * layer.cellW, h: button.h * layer.cellH, label: 'Button' };
        }
        return null;
    }
    function drawInteractionMetrics(ctx, scale, target, preview) {
        if (preview) return;
        const box = activeObjectBounds();
        if (!box) return;
        const fmt = n => Number.isInteger(n) ? String(n) : String(Math.round(n * 10) / 10);
        const line1 = `${box.label}  X ${fmt(box.x)}  Y ${fmt(box.y)}  W ${fmt(box.w)}  H ${fmt(box.h)} px`;
        const layer = layers[currentLayerIndex];
        const line2 = box.isLayer && layer
            ? `Offset (${fmt(layer.offsetX)}, ${fmt(layer.offsetY)}) px · Shift lock axis · Alt free`
            : layer
            ? `Grid: col ${fmt((box.x - layer.offsetX) / Math.max(1, layer.cellW))} · row ${fmt((box.y - layer.offsetY) / Math.max(1, layer.cellH))} · ${fmt(box.w / Math.max(1, layer.cellW))} × ${fmt(box.h / Math.max(1, layer.cellH))} cells`
            : '';
        const dpr = Math.max(1, displayPixelRatio || 1);
        ctx.save();
        ctx.translate(canvasOriginX * scale, canvasOriginY * scale);
        ctx.font = `${11 * dpr}px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif`;
        const pad = 6 * dpr, lineH = 14 * dpr, gap = 3 * dpr;
        const boxW = Math.max(ctx.measureText(line1).width, ctx.measureText(line2).width) + pad * 2;
        const boxH = pad * 2 + lineH * 2 + gap;
        const objectX = (box.x - canvasOriginX) * scale, objectY = (box.y - canvasOriginY) * scale;
        let x = objectX + 10 * dpr, y = objectY - boxH - 8 * dpr;
        if (x + boxW > target.width - 4 * dpr) x = objectX - boxW - 10 * dpr;
        if (y < 4 * dpr) y = objectY + box.h * scale + 8 * dpr;
        x = Math.max(4 * dpr, Math.min(target.width - boxW - 4 * dpr, x));
        y = Math.max(4 * dpr, Math.min(target.height - boxH - 4 * dpr, y));
        ctx.fillStyle = 'rgba(22, 24, 29, 0.94)'; ctx.strokeStyle = 'rgba(120, 220, 232, 0.95)'; ctx.lineWidth = dpr;
        ctx.beginPath();
        if (typeof ctx.roundRect === 'function') ctx.roundRect(x, y, boxW, boxH, 4 * dpr); else ctx.rect(x, y, boxW, boxH);
        ctx.fill(); ctx.stroke();
        ctx.fillStyle = '#ffedb0'; ctx.fillText(line1, x + pad, y + pad + lineH - 3 * dpr);
        ctx.fillStyle = '#9debf3'; ctx.fillText(line2, x + pad, y + pad + lineH * 2 + gap - 3 * dpr);
        ctx.restore();
    }

    function drawRulerOverlay(ctx, scale, target, preview) {
        if (preview) return;
        const measurement = rulerDrag || rulerMeasurement;
        if (!measurement) return;

        const { start, end } = measurement;
        const dx = end.x - start.x, dy = end.y - start.y;
        const absX = Math.abs(dx), absY = Math.abs(dy);
        const midX = (start.x + end.x) / 2, midY = (start.y + end.y) / 2;
        const grid = measurement.grid || rulerGridSnapshot();
        const unit = $('rulerUnits')?.value || 'pixels';
        const dpr = Math.max(1, displayPixelRatio || 1);
        const left = canvasOriginX, top = canvasOriginY;
        const right = canvasOriginX + canvasLogicalWidth, bottom = canvasOriginY + canvasLogicalHeight;
        const fmt = n => Number.isInteger(n) ? String(n) : String(Math.round(n * 10) / 10);

        ctx.save();
        ctx.lineCap = 'round';
        ctx.lineJoin = 'round';

        // Midpoint alignment guides span the entire canvas, making centering against
        // other layers or the dialog much easier.
        ctx.strokeStyle = 'rgba(104, 224, 239, 0.9)';
        ctx.lineWidth = 1.25 * dpr;
        ctx.setLineDash([6 * dpr, 4 * dpr]);
        ctx.beginPath();
        ctx.moveTo(midX * scale, top * scale);
        ctx.lineTo(midX * scale, bottom * scale);
        ctx.moveTo(left * scale, midY * scale);
        ctx.lineTo(right * scale, midY * scale);
        ctx.stroke();

        // The main segment shows point-to-point distance; the dashed elbow makes
        // horizontal (ΔX) and vertical (ΔY) distances readable independently.
        ctx.strokeStyle = '#ffdc75';
        ctx.lineWidth = 2 * dpr;
        ctx.setLineDash([]);
        ctx.beginPath();
        ctx.moveTo(start.x * scale, start.y * scale);
        ctx.lineTo(end.x * scale, end.y * scale);
        ctx.stroke();

        ctx.strokeStyle = 'rgba(255, 220, 117, 0.75)';
        ctx.lineWidth = 1 * dpr;
        ctx.setLineDash([3 * dpr, 3 * dpr]);
        ctx.beginPath();
        ctx.moveTo(start.x * scale, start.y * scale);
        ctx.lineTo(end.x * scale, start.y * scale);
        ctx.lineTo(end.x * scale, end.y * scale);
        ctx.stroke();
        ctx.setLineDash([]);

        for (const point of [start, end]) {
            ctx.beginPath();
            ctx.arc(point.x * scale, point.y * scale, 4 * dpr, 0, Math.PI * 2);
            ctx.fillStyle = '#17191f'; ctx.fill();
            ctx.lineWidth = 2 * dpr; ctx.strokeStyle = '#ffdc75'; ctx.stroke();
        }
        ctx.beginPath();
        ctx.arc(midX * scale, midY * scale, 3.5 * dpr, 0, Math.PI * 2);
        ctx.fillStyle = '#68e0ef'; ctx.fill();

        // Position the metrics card in canvas coordinates, independent of negative offsets.
        ctx.save();
        ctx.translate(canvasOriginX * scale, canvasOriginY * scale);
        const distance = Math.hypot(dx, dy);
        const line1 = unit === 'cells'
            ? `ΔX ${fmt(absX / Math.max(1, grid.cellW))} cells   ΔY ${fmt(absY / Math.max(1, grid.cellH))} cells   Length ${fmt(Math.hypot(dx / Math.max(1, grid.cellW), dy / Math.max(1, grid.cellH)))} cells`
            : `ΔX ${fmt(absX)} px   ΔY ${fmt(absY)} px   Length ${fmt(distance)} px`;
        const line2 = unit === 'cells'
            ? `Midpoint (column ${fmt((midX - grid.offsetX) / Math.max(1, grid.cellW))}, row ${fmt((midY - grid.offsetY) / Math.max(1, grid.cellH))})`
            : `Midpoint (${fmt(midX)}, ${fmt(midY)}) px`;
        ctx.font = `${12 * dpr}px -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif`;
        const boxPad = 7 * dpr, lineGap = 5 * dpr, lineH = 14 * dpr;
        const boxW = Math.max(ctx.measureText(line1).width, ctx.measureText(line2).width) + boxPad * 2;
        const boxH = boxPad * 2 + lineH * 2 + lineGap;
        const screenMidX = (midX - canvasOriginX) * scale;
        const screenMidY = (midY - canvasOriginY) * scale;
        let boxX = screenMidX + 12 * dpr;
        let boxY = screenMidY - boxH - 10 * dpr;
        if (boxX + boxW > target.width - 4 * dpr) boxX = screenMidX - boxW - 12 * dpr;
        if (boxY < 4 * dpr) boxY = screenMidY + 10 * dpr;
        boxX = Math.max(4 * dpr, Math.min(target.width - boxW - 4 * dpr, boxX));
        boxY = Math.max(4 * dpr, Math.min(target.height - boxH - 4 * dpr, boxY));
        ctx.fillStyle = 'rgba(22, 24, 29, 0.94)';
        ctx.strokeStyle = 'rgba(104, 224, 239, 0.9)';
        ctx.lineWidth = 1 * dpr;
        ctx.beginPath();
        const r = 4 * dpr;
        if (typeof ctx.roundRect === 'function') ctx.roundRect(boxX, boxY, boxW, boxH, r);
        else ctx.rect(boxX, boxY, boxW, boxH);
        ctx.fill(); ctx.stroke();
        ctx.fillStyle = '#ffedb0';
        ctx.fillText(line1, boxX + boxPad, boxY + boxPad + lineH - 3 * dpr);
        ctx.fillStyle = '#9debf3';
        ctx.fillText(line2, boxX + boxPad, boxY + boxPad + lineH * 2 + lineGap - 3 * dpr);
        ctx.restore(); // canvas-coordinate metrics card
        ctx.restore(); // ruler overlay
    }

    function drawAlignmentGuides(ctx, scale, target, preview) {
        if (preview) return;
        let box = null;
        if (labelDrag && labels[labelDrag.index]) {
            const L = labels[labelDrag.index], b = labelBounds(L); box = { x: L.x, y: L.y, w: b.width, h: b.height };
        } else if (itemBodyDrag && itemBodies[itemBodyDrag.index]) {
            const item = itemBodies[itemBodyDrag.index]; box = { x: item.x, y: item.y, w: 16, h: 16 };
        } else if (imgDrag) {
            const L = layers[currentLayerIndex];
            const bounds = layerVisualBounds(L);
            if (bounds) box = { x: bounds.x, y: bounds.y, w: bounds.w, h: bounds.h };
        } else if (buttonMoveDrag) {
            const b = buttonMoveDrag.button, L = buttonMoveDrag.layer; box = { x: L.offsetX + b.x * L.cellW, y: L.offsetY + b.y * L.cellH, w: b.w * L.cellW, h: b.h * L.cellH };
        }
        if (!box) return;
        const candidatesX = [canvasOriginX + canvasLogicalWidth / 2];
        const candidatesY = [canvasOriginY + canvasLogicalHeight / 2];
        if (typeof alignmentReferenceRect === 'function') {
            const ref = alignmentReferenceRect();
            candidatesX.push(ref.x, ref.x + ref.w / 2, ref.x + ref.w);
            candidatesY.push(ref.y, ref.y + ref.h / 2, ref.y + ref.h);
        }
        const rulerCenter = rulerMidpoint();
        if (rulerCenter) { candidatesX.push(rulerCenter.x); candidatesY.push(rulerCenter.y); }
        for (const L of labels) {
            if (labelDrag && labels[labelDrag.index] === L) continue;
            const b = labelBounds(L); candidatesX.push(L.x, L.x + b.width / 2, L.x + b.width); candidatesY.push(L.y, L.y + b.height / 2, L.y + b.height);
        }
        for (const item of itemBodies) {
            if (itemBodyDrag && itemBodies[itemBodyDrag.index] === item) continue;
            candidatesX.push(item.x, item.x + 8, item.x + 16); candidatesY.push(item.y, item.y + 8, item.y + 16);
        }
        const xAnchors = [box.x, box.x + box.w / 2, box.x + box.w], yAnchors = [box.y, box.y + box.h / 2, box.y + box.h];
        const guideX = candidatesX.find(candidate => xAnchors.some(anchor => Math.abs(anchor - candidate) <= 2));
        const guideY = candidatesY.find(candidate => yAnchors.some(anchor => Math.abs(anchor - candidate) <= 2));
        ctx.save(); ctx.strokeStyle = '#78dce8'; ctx.lineWidth = 1 / Math.max(scale, .5); ctx.setLineDash([4 / Math.max(scale, .5), 3 / Math.max(scale, .5)]);
        if (guideX !== undefined) { ctx.beginPath(); ctx.moveTo(guideX * scale, 0); ctx.lineTo(guideX * scale, target.height); ctx.stroke(); }
        if (guideY !== undefined) { ctx.beginPath(); ctx.moveTo(0, guideY * scale); ctx.lineTo(target.width, guideY * scale); ctx.stroke(); }
        ctx.restore();
    }

    const LAYER_SIZE_PRESETS = [9, 10, 12, 14, 16, 18];
    const CANVAS_SIZE_PRESETS = [
        ['canvasPreset9x3', 9, 3],
        ['canvasPreset9x6', 9, 6],
        ['canvasPreset10x7', 10, 7],
        ['canvasPreset11x6', 11, 6]
    ];
    let lastSyncedLayerRef = null;

    function syncLayerSizeUi(layer = layers[currentLayerIndex], { syncCompactToggle = false } = {}) {
        if (!layer) return;
        const locked = Boolean(layer.locked);
        const managed = Boolean(layer.bar || layer.row);
        const isImage = Boolean(layer.image);
        const gapX = layer.cellW - layer.renderW;
        const gapY = layer.cellH - layer.renderH;
        const isCompact = gapX === 0 && gapY === 0;

        const compactToggle = document.getElementById('layerCompactToggle');
        if (compactToggle) {
            if (syncCompactToggle || layer !== lastSyncedLayerRef) {
                compactToggle.checked = !managed && !isImage && isCompact;
                lastSyncedLayerRef = layer;
            }
            compactToggle.disabled = locked || managed || isImage;
        }
        const squareToggle = document.getElementById('layerSquareToggle');
        if (squareToggle) squareToggle.disabled = locked || managed;

        const badge = document.getElementById('layerSpacingBadge');
        if (badge) {
            if (managed) {
                badge.dataset.state = 'managed';
                badge.textContent = layer.bar ? 'Bar widget' : 'Row widget';
            } else if (isImage) {
                badge.dataset.state = 'managed';
                badge.textContent = `${layer.renderW}×${layer.renderH} px`;
            } else if (isCompact) {
                badge.dataset.state = 'compact';
                badge.textContent = `Compact · ${layer.cellW}×${layer.cellH}`;
            } else if (gapX < 0 || gapY < 0) {
                badge.dataset.state = 'overlap';
                badge.textContent = `Overlap (${gapX === gapY ? gapX + 'px' : gapX + '/' + gapY + 'px'})`;
            } else {
                badge.dataset.state = 'spaced';
                badge.textContent = `Spaced (+${gapX === gapY ? gapX + 'px' : gapX + '/+' + gapY + 'px'})`;
            }
        }

        const compactBtn = document.getElementById('compactLayerBtn');
        if (compactBtn) compactBtn.hidden = isCompact || managed || isImage || locked;

        const stepRow = document.getElementById('layerStepRow');
        if (stepRow) stepRow.classList.toggle('linked', Boolean(compactToggle?.checked) && !managed && !isImage);

        LAYER_SIZE_PRESETS.forEach(size => {
            const btn = document.getElementById('layerPreset' + size);
            if (!btn) return;
            btn.disabled = locked || managed || isImage;
            btn.classList.toggle('active', !managed && !isImage && layer.cellW === size && layer.cellH === size && layer.renderW === size && layer.renderH === size);
        });

        const iconSlotBtn = document.getElementById('layerPresetIconSlot');
        if (iconSlotBtn) {
            iconSlotBtn.disabled = locked || managed || isImage;
            iconSlotBtn.classList.toggle('active', !managed && !isImage && layer.cellW === 18 && layer.cellH === 18 && layer.renderW === 16 && layer.renderH === 16);
        }

        const canvasPxBadge = document.getElementById('canvasPixelSizeBadge');
        if (canvasPxBadge) {
            const ref = canvasReferenceBounds();
            canvasPxBadge.textContent = `${Math.round(ref.width)} × ${Math.round(ref.height)} px`;
        }
        CANVAS_SIZE_PRESETS.forEach(([id, cols, rows]) => {
            const btn = document.getElementById(id);
            if (btn) btn.classList.toggle('active', gridWidth === cols && gridHeight === rows);
        });

        const matchBtn = document.getElementById('matchBrushSizeBtn');
        if (matchBtn) {
            const brush = customBrushes.find(b => b.char === currentBrushRaw);
            const canMatch = Boolean(brush) && !locked && !managed && !isImage
                && validTextureSize(brush.width) && validTextureSize(brush.height)
                && brush.width <= 100 && brush.height <= 100
                && (layer.cellW !== brush.width || layer.cellH !== brush.height || layer.renderW !== brush.width || layer.renderH !== brush.height);
            matchBtn.hidden = !canMatch;
            if (canMatch) matchBtn.textContent = `Match brush (${brush.width}×${brush.height} px)`;
        }
    }

    function updateLayerInputs() {
        const layer = layers[currentLayerIndex];
        if (!layer) return;
        const nameInput = document.getElementById('layerNameInput');
        if (nameInput) nameInput.value = layer.name;
        document.getElementById('layerCellWInput').value = layer.cellW;
        document.getElementById('layerCellHInput').value = layer.cellH;
        document.getElementById('layerWInput').value = layer.renderW;
        document.getElementById('layerHInput').value = layer.renderH;
        document.getElementById('layerOffsetXInput').value = layer.offsetX;
        document.getElementById('layerOffsetYInput').value = layer.offsetY || 0;
        const locked = Boolean(layer.locked);
        ['layerCellWInput', 'layerCellHInput', 'layerWInput', 'layerHInput', 'layerOffsetXInput', 'layerOffsetYInput'].forEach(id => {
            const el = document.getElementById(id);
            if (el) el.disabled = locked;
        });
        syncLayerSizeUi(layer);
    }

    function shiftLayer(dx, dy) {
        const layer = layers[currentLayerIndex];
        if (!layer || layer.locked) return;
        const grid = layer.grid;
        const oldRows = layerRows(layer), oldCols = layerCols(layer);
        const cols = layerFittedCols(layer), rows = layerFittedRows(layer);
        const newGrid = createEmptyGrid(cols, rows);
        for (let y = 0; y < oldRows; y++) {
            for (let x = 0; x < oldCols; x++) {
                const nx = x + dx;
                const ny = y + dy;
                if (nx >= 0 && nx < cols && ny >= 0 && ny < rows) {
                    newGrid[ny][nx] = grid[y][x];
                }
            }
        }
        layer.grid = newGrid;
        render();
        updateOutput();
    }

    function addBrushObj(char, type, content, filename, font = '', glyph = '', dimensions = {}) {
        const old = customBrushes.find(other => other.char === char);
        const b = { char, assetId:old ? brushAssetId(old) : nextAssetId(filename), type, content, filename, font, glyph, ...dimensions, imageObj: null };
        const index = customBrushes.findIndex(other => other.char === char);
        if (index >= 0) customBrushes[index] = b;
        else customBrushes.push(b);
        loadBrushImage(b);
        selectBrush(char);
        refresh();
    }

    function setupDragAndDrop() {
        let dragCounter = 0;
        const isFile = e => Array.from(e.dataTransfer.types).includes('Files');
        window.addEventListener('dragenter', e => {
            if (!isFile(e)) return;
            e.preventDefault(); dragCounter++;
            document.getElementById('dropOverlay').style.display = 'flex';
        });
        window.addEventListener('dragleave', e => {
            if (!isFile(e)) return;
            if (--dragCounter <= 0) document.getElementById('dropOverlay').style.display = 'none';
        });
        window.addEventListener('dragover', e => { if (isFile(e)) e.preventDefault(); });
        let pendingDrops = Promise.resolve();
        window.addEventListener('drop', e => {
            if (!isFile(e)) return;
            e.preventDefault(); dragCounter = 0;
            document.getElementById('dropOverlay').style.display = 'none';
            const files = Array.from(e.dataTransfer.files);
            const epoch = projectEpoch;
            pendingDrops = pendingDrops.then(async () => {
                for (const file of files) {
                    try {
                        if (epoch !== projectEpoch) throw new Error('Project changed. Drop the images again.');
                        const imported = await readImage(file);
                        if (epoch !== projectEpoch) throw new Error('Project changed while the image was loading. Drop it again.');
                        if (!validTextureSize(imported.width) || !validTextureSize(imported.height)) throw new Error('Image dimensions must be between 1 and 8192 pixels.');
                        // Allocate only after reading: concurrent files must never share an ID.
                        const char = nextBrushChar();
                        if (!char) throw new Error('No brush IDs available.');
                        addBrushObj(char, 'texture', imported.content, file.name, 'dialo_gui:default', '', { width: imported.width, height: imported.height });
                        setStatus('Image added. Edit its font key and glyph before copying the DSL.');
                    } catch (error) { setStatus(error.message); }
                }
            });
        });
    }

    const starterTemplates = [
        {
            name: "Chest", desc: "11x5 (3 rows)",
            data: {
                version: 2, gridWidth: 11, gridHeight: 5, globalRowHeight: 18,
                customBrushes: [],
                labels: [{ text: "Chest", x: 12, y: 6, size: 8, color: "#404040" }],
                layers: [
                    { name: "Background", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: true, grid: Array(5).fill(Array(11).fill('M')) },
                    { name: "Slots", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: false, grid: [
                            Array(11).fill(' '), [' ', ...Array(9).fill('S'), ' '], [' ', ...Array(9).fill('S'), ' '], [' ', ...Array(9).fill('S'), ' '], Array(11).fill(' ')
                        ] }
                ]
            }
        },
        {
            name: "Crafting", desc: "9x5 (3x3 grid)",
            data: {
                version: 2, gridWidth: 9, gridHeight: 5, globalRowHeight: 18,
                customBrushes: [],
                labels: [{ text: "Crafting", x: 10, y: 6, size: 8, color: "#404040" }, { text: "➡", x: 90, y: 28, size: 16, color: "#404040" }],
                layers: [
                    { name: "Background", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: true, grid: Array(5).fill(Array(9).fill('M')) },
                    { name: "Slots", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: false, grid: [
                            Array(9).fill(' '), [' ', 'S', 'S', 'S', ' ', ' ', ' ', 'S', ' '], [' ', 'S', 'S', 'S', ' ', ' ', ' ', ' ', ' '], [' ', 'S', 'S', 'S', ' ', ' ', ' ', ' ', ' '], Array(9).fill(' ')
                        ] }
                ]
            }
        },
        {
            name: "Confirmation", desc: "8x4 popup",
            data: {
                version: 2, gridWidth: 8, gridHeight: 4, globalRowHeight: 18,
                customBrushes: [],
                labels: [{ text: "Are you sure?", x: 30, y: 14, size: 8, color: "#404040" }, { text: "Yes", x: 26, y: 42, size: 8, color: "#404040" }, { text: "No", x: 98, y: 42, size: 8, color: "#404040" }],
                layers: [
                    { name: "Popup", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: true, grid: Array(4).fill(Array(8).fill('M')) },
                    { name: "Buttons", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: false, grid: [
                            Array(8).fill(' '), Array(8).fill(' '), [' ', 'S', 'S', ' ', ' ', 'S', 'S', ' '], Array(8).fill(' ')
                        ] }
                ]
            }
        },
        {
            name: "Menu", desc: "8x7 list",
            data: {
                version: 2, gridWidth: 8, gridHeight: 7, globalRowHeight: 18,
                customBrushes: [],
                labels: [{ text: "Select Option", x: 30, y: 8, size: 8, color: "#404040" }, { text: "Play", x: 58, y: 24, size: 8, color: "#404040" }, { text: "Settings", x: 48, y: 60, size: 8, color: "#404040" }, { text: "Quit", x: 58, y: 96, size: 8, color: "#404040" }],
                layers: [
                    { name: "Frame", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: true, grid: Array(7).fill(Array(8).fill('M')) },
                    { name: "Options", offsetX: 0, offsetY: 0, cellW: 18, cellH: 18, renderW: 18, renderH: 18, visible: true, locked: false, grid: [
                            Array(8).fill(' '), [' ', ' ', 'S', 'S', 'S', 'S', ' ', ' '], Array(8).fill(' '), [' ', ' ', 'S', 'S', 'S', 'S', ' ', ' '], Array(8).fill(' '), [' ', ' ', 'S', 'S', 'S', 'S', ' ', ' '], Array(8).fill(' ')
                        ] }
                ]
            }
        },
        { name: "JEI Panel", desc: "Live library browser ? 8 ? 14 native icons", data: makeJeiProject() }
    ];

    function renderTemplates() {
        const list = document.getElementById('templatesList');
        starterTemplates.forEach(t => {
            const btn = document.createElement('button');
            btn.style.display = 'flex'; btn.style.flexDirection = 'column'; btn.style.alignItems = 'center'; btn.style.gap = '6px';
            btn.style.background = '#26282f'; btn.style.border = '1px solid #363a45'; btn.style.borderRadius = '4px'; btn.style.padding = '8px'; btn.style.cursor = 'pointer';

            const thumb = document.createElement('canvas');
            thumb.width = 48; thumb.height = 48;
            const ctx = thumb.getContext('2d');
            const scale = Math.min(48 / (t.data.gridWidth * 18), 48 / (t.data.gridHeight * 18));
            ctx.translate((48 - t.data.gridWidth * 18 * scale) / 2, (48 - t.data.gridHeight * 18 * scale) / 2);
            t.data.layers.forEach(l => {
                l.grid.forEach((row, y) => row.forEach((char, x) => {
                    if (char === 'M') { ctx.fillStyle = '#c6c6c6'; ctx.fillRect(x * 18 * scale, y * 18 * scale, 18 * scale, 18 * scale); }
                    if (char === 'S') { ctx.fillStyle = '#8b8b8b'; ctx.fillRect(x * 18 * scale, y * 18 * scale, 18 * scale, 18 * scale); ctx.fillStyle = '#373737'; ctx.fillRect(x * 18 * scale + 1, y * 18 * scale + 1, 16 * scale, 16 * scale); }
                    if (char === 'P' || (t.data.itemDefs && t.data.itemDefs.some(d => d.char === char))) { ctx.fillStyle = '#e74c3c'; ctx.fillRect(x * 18 * scale + 2, y * 18 * scale + 2, Math.max(2, 14 * scale), Math.max(2, 14 * scale)); }
                }));
            });

            const info = document.createElement('div');
            info.style.textAlign = 'center';
            info.innerHTML = `<strong style="display:block;font-size:12px;color:#e3e6ed">${t.name}</strong><small style="font-size:10px;color:#a0b4da">${t.desc}</small>`;

            btn.append(thumb, info);
            btn.onclick = () => {
                loadProject(JSON.parse(JSON.stringify(t.data)));
                recordHistory();
                setStatus(jeiState ? "Live JEI: use arrows, search and clear in Preview. Full Kotlin export uses the library browser. Edit converts this page into a static layout." : `Template '${t.name}' applied.`);
                showInspector('component');
            };
            list.append(btn);
        });
    }


    const GALLERY_ITEMS = {
        "UI Elements": [
            "3x_button.png", "3x_button_unavailable.png", "3x_debug.png", "3x_main_field_card.png",
            "button.png", "button_unavailable.png", "debug.png", "extended_slot.png"
        ],
        "Lit Progress": [
            "lit_progress_0.png", "lit_progress_1.png", "lit_progress_10.png", "lit_progress_11.png",
            "lit_progress_12.png", "lit_progress_13.png", "lit_progress_2.png", "lit_progress_3.png",
            "lit_progress_4.png", "lit_progress_5.png", "lit_progress_6.png", "lit_progress_7.png",
            "lit_progress_8.png", "lit_progress_9.png"
        ],
        "Progress Right": [
            "progress_right_0.png", "progress_right_1.png", "progress_right_10.png", "progress_right_11.png",
            "progress_right_12.png", "progress_right_13.png", "progress_right_14.png", "progress_right_15.png",
            "progress_right_16.png", "progress_right_17.png", "progress_right_18.png", "progress_right_19.png",
            "progress_right_2.png", "progress_right_20.png", "progress_right_21.png", "progress_right_22.png",
            "progress_right_3.png", "progress_right_4.png", "progress_right_5.png", "progress_right_6.png",
            "progress_right_7.png", "progress_right_8.png", "progress_right_9.png", "progress_right_blocked.png"
        ],
        "Small Progress Down": [
            "small_progress_down_0.png", "small_progress_down_1.png", "small_progress_down_10.png",
            "small_progress_down_11.png", "small_progress_down_12.png", "small_progress_down_2.png",
            "small_progress_down_3.png", "small_progress_down_4.png", "small_progress_down_5.png",
            "small_progress_down_6.png", "small_progress_down_7.png", "small_progress_down_8.png",
            "small_progress_down_9.png", "small_progress_down_blocked.png"
        ],
        "Small Progress Right": [
            "small_progress_right_0.png", "small_progress_right_1.png", "small_progress_right_10.png",
            "small_progress_right_11.png", "small_progress_right_12.png", "small_progress_right_2.png",
            "small_progress_right_3.png", "small_progress_right_4.png", "small_progress_right_5.png",
            "small_progress_right_6.png", "small_progress_right_7.png", "small_progress_right_8.png",
            "small_progress_right_9.png", "small_progress_right_blocked.png"
        ]
    };
    const GALLERY_URL_BASE = 'https://raw.githubusercontent.com/OKTW-Network/GUItem/main/assets/guitem/textures/gui_item/';
    // Textures embedded so the gallery works offline / when GitHub is unreachable. Source: OKTW-Network/GUItem
    const GALLERY_DATA = {"3x_button.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAFAAAABQCAYAAACOEfKtAAAAuElEQVR4nO3bwQ0CMQwAwQPRv5Q2ro/UkjKgBrInkGDmb9nav48DAAAAgM+57Q6e5/m88pBvmnMeY4ytFo+6+BestbZn7xfe8ZcEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIy2P9bnnOnTGwAAAADe9wLXrBF0aXjqVQAAAABJRU5ErkJggg==", "3x_button_unavailable.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAFAAAABQCAYAAACOEfKtAAAAoUlEQVR4nO3QwQmAMAAEQbWe9F9J+tEesqKIM/+DY7cNAAAAgOfsq8MxxnnnkbfNOZdaHHcf+RsBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEjASMBIwEBAAAA+JAL39YEaD2ohdQAAAAASUVORK5CYII=", "3x_debug.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAFAAAABQCAYAAACOEfKtAAAB5UlEQVR4nO2awY6DMAxEJ6v9cP7ce9hFpV0IYCfgNu9dIlXyENxpAtNIAAAAkAyTzCS7ex73Y3+tOFtG8xY4GggAANCFeYeuj/POtT1m0/F3BNwUT5FJVqRi0/9nxTL9fl6mPW0zU1FN5+BsdnVeP1/XNpOKqx9hXie4diMenV7zaXUdSfr2FM0OjF364ZwrdJZNa+lAVwPjNy1JpdHv5ZjOsmnrS4xvOl+eojbvydYorGin46kaxoFHdDxV3dbA/Z3v2jXwiM51u7DFfzIms3Q68C5kcw4OHI1szsGBo5HNOThwNOZvvDLO32h1zKbjwPcuXPbH+ZG+NmbTgRsIJ9LHk+N/Kk/vsPt53b7OseR5W+fyRPqqBPlqnTOkTKS9DpRiTiaR1pHkeVvHc3US6YWOp8rVwIYOXNU5t3Zt65ydj6cqvAb6d77H2vX6321kDfRDIh3XgXchm3Nw4Ghkcw4OHI1szsGBo5EtSSaRzqEDNxBOpJ/Epsf7ceSMdOtEOu0Z6a0E+GwS3DuRTn1GulWK0lun1xnpEDiQRPpJx1P1cf+JRHQ8Vd3WwLNnpDOspSTSUR14F7I5BweORjbn4MDRyOYcHDga2ZLkGxNpAACADjR4tvoUajt0PZGmiTzeAAAApOUHap4iernFoh4AAAAASUVORK5CYII=", "3x_main_field_card.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAFAAAABQCAYAAACOEfKtAAAA+UlEQVR4nO3bwQ3CMBAF0b+IqtJkCkkfTlnmBBJcEB5LUcK8+yqrkXPcRJIkSZIk6QcF5/uULY6FGpDh3vv5+1VVAjrcBucuES9JWmsJ+JNGy78F3Pd99PuHW9c1SbJtWzLQY/QFvpw53gw44L8zIGRAyICQASEDQgaEDAgZEDIgZEDIgJABIQNCBoQMCBkQMiBkQMiAkAEhA0IGhAwIGRAyIGRAyICQASEDQgaEDAgZEDIgZEDIgJABIQNCBoQMCBkQMiBkQMiAkAGhvw74PHUl7oNzVVW9tTZliTMjL7CWZZm2yJFGj62Hhz5c4fZ/RgdJkiRJkqTvHtbWI20E1sk/AAAAAElFTkSuQmCC", "button.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAATklEQVR4nO3VsQ3AMAgFURxlf4k12OPPwhjOBgahdL5XI7gOMwC3W9VAROzpcknm7scbb3fRRGaWM89o848IIIAAAgggoPyGklpfDQCmPs1GESz2ORneAAAAAElFTkSuQmCC", "button_unavailable.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAOElEQVR4nO3OsREAIAgEQbQe+q+EfrQDDTBzN2b4iwB+N24Hmbk6A1V13Jid5y8IECBAgAABAgA2R6gEIImWvjwAAAAASUVORK5CYII=", "debug.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAaUlEQVR4nO2UQQ7AIAgEF///5+3B0iOaQIomO5c9mAhOQCNAADDA8CvkjLeBHthYW4gdfEPi9Ele5Y3U/BEyIAMyEBsY0aFVlM9f0QnzD+DVQygDMvAZCNJfuEohDqZg1xOlObqa8PV8AIJBX6l78UMpAAAAAElFTkSuQmCC", "extended_slot.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAFAAAABQCAYAAACOEfKtAAAAoklEQVR4nO3YwQ3DIBBFQYjSE41QiqmCop0OcvkCnGimgfU+ISNRCgAAAAAAAAAAD1V3Dmut3atn9N7LGGPbXtsD9t6Xzriuq9Rat+312jXoXwkYEjD0Pv0B6Q9/zrn8YvrGCQwJGBIwJGBIwJCAIQFDAoYEDAkYEjAkYEjAkIAhAUPH3wNPv+elnMCQgCEBf8mc897h9J4AAAAAAAAAADzCB3a3dRGsOUUhAAAAAElFTkSuQmCC", "lit_progress_0.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAbklEQVR4nO2TSwrAIAxEx955TpFDt6tCKRXNB0Jh3k7N4mVMACGEEA7M7KysA4AjrtPEu7vVeUV7Ai6Br+5IjkwK/0lg1pX3PixwQ3Jk3tMCT7wTXyIwG8So1LaAN9rd+pItyHxFeguq6oUQoo0LR+Y09574KfEAAAAASUVORK5CYII=", "lit_progress_1.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAjElEQVR4nO2SwQ2EMBADHXTVXT9bxVJP2vO9QAjCkU2CEJLnF8cP21pACCFEAHfnSB8ATO1xHmLf7up9xeMLhAKU2plZ6lnhPQuctYrqzQEWzCz1/HcH2BK9+CEBzg6xNVR1gOi0Uf9fmEGSZAaXhqtGHrWM6hU+Nab0RXKfCXhBK/vcwaErCCHEXfwAyDxdHTudivoAAAAASUVORK5CYII=", "lit_progress_10.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAABBklEQVR4nO2TQW7CMBBFv1HvYVakUg/BKkhU5CKsySncNRdJVSSy6i0IK3OSYcHYcQiRBmRVXcxbZb5Hmu8/DqAoiqI8gXOOcvYBwOx1O3/MaVMSkaX0dkSWTptyss4K/WBkIOipgbSWIF/B2gLwAynctjflgbXN/wZirAcz0IvmPGzk8+r3KJ0vM1BsWwAe3b68M+U5mRvhvNi24hRkK+AhzXKFuq5Nb2qOrlrEtvfv1tybymOAd7/7qEd6s1zF6tkHKDbQVTwkfWDJLUMqQUtTyQYxwQCRZcXSVI8EUQIx2vQvOFz4w/ep8Pl4VdO8SZrMJ4xzXwS4B9rjPudAcTWKoij/mSuXbpZ/OxiR7QAAAABJRU5ErkJggg==", "lit_progress_11.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAABDklEQVR4nO2TMW7DMAxFv4LeQ53iAj1EJgdIEF8kc30Kde5FXCRAPeUWcSblJOxQSpaduKADDRn4JpEiwK9PEVAURVFm4JyjnHUAsJgj4OO9HsR0AP0XZ+W8K4nIUvo6IkvnXTkZZ4UOuBEQ8qmAuS7IR7CxAPwgFV7bi/LAxub/A9HWoxnki+YyLOT76vQj7S8TUOxbAB7dVzkS5dmZP8J9sW/FLshGwE2a1Rp1XZte1Cu6ahnL3r5bMxaVRwDPfryGgEezWsfokTUUCegqbpJ+sOSVwZWQS13JBjFBAJHljKWpGgkiB6K16RYcr3zwvSt8fzuqaV4kRWYL49wnAe5O7n6dc6A4GkVRlGfmF4uAnPs7ytOGAAAAAElFTkSuQmCC", "lit_progress_12.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAABFklEQVR4nO2TQU7DMBREx4h7mBVB4hBdpVJRc5GuySnMmosEpRJZsckZGlbmJMMC27GTVP2VUomF38p//BWP5ztAJpPJZISwBU/7krG2VLMFjTHELWALXqr7vr+NgdO+JKmTj5M6SWVarwpbzAx4PTYwTeUSd+LOnQZgE8nfdjRlgZ3GNSMQGQixHlWiF8132uj2q69P6fkyA8WhA2AxvJcTU9Yl84ffLw6dOAXZCNwhzWaLuq7VaOoBQ/UY2p4+OjU1tY4BN/vX53qmN5ttqK59gGIDQ+UOiR9YdEufitfiVFaDDm+A1E7RPNcjQZRAiDb+C44/bmHHVNz+fFTnuZc0qRcoY94ImAVtuc8YMIwmk8lk/jO/kvSuijwyAwoAAAAASUVORK5CYII=", "lit_progress_13.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAABGUlEQVR4nO2TQU7DMBBFvxH3MCuCxCG6SqWi5iJdk1OYNRcJSiWyYpMzNF2ZkwwLxo7tpOpESiWQ/FaZ75H9/ccBMplM5r9w2pe0Zt9iqAWlm8/V1IKMMbczca3u+/42Bk77koh0tDmRjlJJ61WhFhMDTg8NpKlc407cudMAbCS5246mLLDTWDICkQEf61FFetGc40Zer74+pefLDBSHDoDF8F4mpiwn84tbLw6dOAXZCPiQZrNFXddqNPWAoXr0bU8fnUpNrWOAZ//6XE/0ZrP11dIHKDYwVHxI+MCCW7pUnBamshrEOANEmhVNl3okiBLw0YZ/wfGbP+yYCq9PR3WZe0mTeoEy5o0AM6PN9xkD8qPJZDKZv8wPL6ezWtUJPN0AAAAASUVORK5CYII=", "lit_progress_2.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAoElEQVR4nO2S0Q2DMAxELxV7MACbdJ56CnceWAcmcT8aBKoSEZNIUaV7X4ltxeeLAUIIIQ5U1VrWAcDjvpxO/E53db+iuwMuAanpRCTUuPA/DuSm8sZvC9gRkVCTrxZwxrvxTQTkFrGlqCQW2RuYjTEyWq6mhCIHbMb3weX0vcsWD+sxdcy/Jintj6GkKDwRVN8GaCKWrlOFeReSEEK68AG2TWFdO5OxPwAAAABJRU5ErkJggg==", "lit_progress_3.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAArklEQVR4nO2SzQ3CMAyFXxB7ZADm6AV1HDyFmYeu0iNM8jg0ERG0an4qRUj+Ton9FD/bAQzDMIwCVJVH6gDgVG+nE9/d7d336D6BIgNr3YmIa5nC/0xgq6vSeLWBiIi4lnyzgZTSH1/NPA5c8IxFSU+STE3E2DwOPNxccPBjgPTc0uSQtQI+sDw4JeudXuHw/Kwi5G8Xya2Pc47IXeFU7wR0JbauUwVLP6RhGEYX3h1IfLPphxOSAAAAAElFTkSuQmCC", "lit_progress_4.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAwUlEQVR4nO2SSw7CMAxEJ4h7ZMeGeyAVqbeJT2GWnKU9S3dwkmHR9ANq1aStVCH5rZKxFc3YAQzDMIwMVJV79gHAab2dg/hNt3Rf4vAJZBmYSicibssU/mcCc6ly9dUGOkTEbamvMkCSIQSEqwxaBZL8StlpITz3NdCUt/ZQ+GG0he/rfeqoNeUl2UAyjHQGSB8Vz7meFNJWUKF9sB6tt37Hw2uYSqyPV7XEOaXJ3eFUHwR0QpvuUwVzP6RhGMYhfABMsXVVtg7GKwAAAABJRU5ErkJggg==", "lit_progress_5.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAyklEQVR4nO2RQQ6CMBBFf4336M6Nh3ClCUZuY08x3sYEriI7PMl3UygIhBZN0GTeqv0zaf/8ARRFUZQERITf7AOAzXI7K/E+3dx9jtUTSDIwNp1zznySwv8kMDVVqr4I0pIku4+yAEnLx+XY10mSlrEGIhOoAQDXvRvo98MpGC2QPHWUgSr3n2Q2RJvZtu6cM12tynepPuahpzHQrIW0nOqJISqBNtrSBLF8+kMdUvH14aqm2cY0mTOMyI2AjGjjfSJguxpFUZRf5gV+pYJTgFMJnQAAAABJRU5ErkJggg==", "lit_progress_6.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA6ElEQVR4nO2TQQ7BQBSGvxH3qBUSh7AiIXoR684pxtJNCAkrt2BXJ3kW2mmjFVOaIHnfqvP3T/q//01BURRFaYBzTtr0AXTej/MlHqd7dX7F1xtoFKBuOmut+aSF/2hAdoiISHw6eO28mMidSMpakqxJRja4hbAGZhEAm/EUa60BGCyPQI9L3Pe24fZoIPX+9gKQApCMbEXfjKf+JDsa/QHBAS5x9pFZVFRbmjJvJdfKrbRGtnDJA4hElTvw6Akh+BICsDeFuL9mD2nRSva+uqrndENMZo5xbiXgarR6n3OIX42iKMovcwOJt35VFZFL8wAAAABJRU5ErkJggg==", "lit_progress_7.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA+ElEQVR4nO2RsQ3CMBBFvxF7mIogMQQVSCCyCHU8hSkRi4BAIhVbkM5M8mkcJ4QgDESC4l5l/zvp/v0DBEEQhDew1rLLPgDofW7nRzS3e/V/xc8TeMtA23bGGPVNClEGLsspSc1sbO50UpMHhGE8gFm2QXo+xc6PM5CscgAOxXZ6ZwpwwFwHrawnqzw6hbgT+CG7yQzGGFWZGqBIh6FttM9V01Q3BuAAAM0TAA67ySz86ufo1ECR+iFzXUVb27JMpdTqqXQGPaUBUntF81lPDFEJhGiPqhKPV/9wVSq+/niq5/RjmtQCyto1AduitfdZC4bTCIIg/DM3k1+EVToJ4fAAAAAASUVORK5CYII=", "lit_progress_8.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA/ElEQVR4nO2TTQrCMBCFX8R7xJUVPISrCkp7Edf2FHHtRSoKduUtrKt6kufCNP1TjFJQYb5VMzN03rxMAEEQBOENjDHssw4ABp/L+RLt6V6dX/E/DpCaJFmf8ByF5B4uRpKkZu87cI7C+w8PqhEP0kuz0Obj09G3v5+AYJUBKJBvw5aoAlhoFyvzwSrz3gW/HbBN0tkcSZKoStQIeTx2ZZNdptqi+hGAAgCwniadeDqbuxP3eOsFeAvIY9tkoStra1OWrpSxuiu9QUu18Zrl1j+r8cHLAWdt/RUcrvajqFyx+e5VPWfoU6SWUMZsCJgHscd1xoDuagRBEH6ZG7crizPJHwJ8AAAAAElFTkSuQmCC", "lit_progress_9.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAABA0lEQVR4nO2TTU7DMBCFnxH3MCuCxCG6aqUicpGuySnMmosEtRJZcQvSlTnJY8HYddJWTJElWMy3yvxI8+aNAxiGYRgXEEJgzT4AuPq9nD9ivt1PcTW4BUnP+QBukWPSs4w16E+w9gDiJPXxuCRQbh2Bta//BtIg7Nwk3/T7aaPU2/c37XydgGYzAIgYX5YzUVGc+SbVm82gdkF3AhnSL1bous4dRN1gbG9z293r4Oai6giQ2z/dd0f5frHK0aUPUC1gbGVI+cCKLZMrKVe6Ug0KSQDpJeN5rkeDyoFsbfkX7D7lIx5ckfrxqc5zrWlyD3AhPBMIJ3Kn+0IA82kMwzD+M19BpIszjVQHcQAAAABJRU5ErkJggg==", "progress_right_0.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAi0lEQVR4nO3XsQ3DMAxFwR/vrCk0dFy5NAIEIEMjdwNI4jMbJwAAAAAAAPTbe7+77zy6L/ykO8K4AElvhJEBkr4IYwMkPRFGB0jqI7wqDq149Fqr5K3jN+BStQmPCVC1ASWHfuvuK1cNnzxgAyqHT4YHqB4+GRygY/hkaICu4cf5xd8gAAAAAADwP05xMiP5ikEFkAAAAABJRU5ErkJggg==", "progress_right_1.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApElEQVR4nO3XsQ3DMAxE0XOygXZVn15aVFMwbRrDQKBjGPi/ASjx2y4sAQAAAAAAAAAAIN8YI7LPfGQfeCU7QrkAUm6EkgGkvAhlA0g5ESwBImLbxd0RDsfQiIg559aZvXfLXUt/Ap9cb8LTMXSt9WqtbZ3pegMsQ7919pRdy0t/8Ak4l5eKB3AvLxUOkLG8VDRA1vLl/OJvEAAAAAAAAAAA3McblVEuZ1NYmpIAAAAASUVORK5CYII=", "progress_right_10.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoklEQVR4nO3Xwa3CQAxF0QetpLk0kCqSnmHLBv0Rko3RP6cAz/gmWSQBAAAAAACg33mej+4z790H/qU7wrgASW+EkQGSvghjAyQ9EUoCPBatzKqOcKsYurrcdV3LM4/jKLnr6E/gVdWbUFJ13/ely27btjyz6g0oGfqpd0+5avnkBz6ByuWT4QGql08GB+hYPhkaoGv5cb7xNwgAAAAAAPwfTz7uUXCqIvKLAAAAAElFTkSuQmCC", "progress_right_11.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApUlEQVR4nO3XwQ3CMBAEwIVW0lwaSBVJz+GFxAdhkO4wYuZtnb0b+5EEAAAAAACAfvu+n917Xrs3fKW7hOkKSHpLmLKApK+EaQtIekooKeB8w6tZ1SVcKoaOBLs7jmNo3bZtJWed+gk8qroJJa2u6zp82GVZhtZV3YCSoZ969pWrwic/8AQqwyeTF1AdPpm4gI7wyaQFdIWfzjf+BgEAAAAAgP9xA0YGVWyr4mxpAAAAAElFTkSuQmCC", "progress_right_12.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApElEQVR4nO3XwQ3CMBAEwIVW0lwaSBVJz/BFSGAF6Q4jZt7W2buxH0kAAAAAAADot+/7rXvPa/eGI90lTFdA0lvClAUkfSVMW0DSU0JJAbeT3s2qLuFSMXQU6tlxHMM127aVnHXqJ/Co6iaUtLqu66nDLssyXFN1A0qGfurVV64Kn/zAE6gMn0xeQHX4ZOICOsInkxbQFX463/gbBAAAAAAA/scdPS5ZaFJSGLkAAAAASUVORK5CYII=", "progress_right_13.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApUlEQVR4nO3Xwa3CMBAE0OG3kubSQKpIeoYrlwR9pF0W8d7V0tozsQ9JAAAAAAAA6Lfv+717z7/uDV/pLmFcAUlvCSMLSPpKGFtA0lNCSQH3N5zNqi7hVjH0KtCZ4zgu17dtKznr6CfwrOomlLS6ruu/D7ssy+V61Q0oGfqus69cFT75gidQGT4ZXkB1+GRwAR3hk6EFdIUf5xN/gwAAAAAAwO94ACRmXWT2UNpsAAAAAElFTkSuQmCC", "progress_right_14.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAm0lEQVR4nO3XsQ2DQBBFwW+3QnM0QBUUjSNnRpaQdr3IMynS3e07CEgAAAAAAADot+/70b3ns3vDb7ojjAuQ9EYYGSDpizA2QNIToSTAcdGntaojjH4D3ioj3CJAUhfhUbHouq6XDrssy+mzbdtKzlqy6FVnt1w1fHKDT6By+GR4gOrhk8EBOoZPhgboGn6cX/wNAgAAAAAA/+MFmaFdAYdYpA8AAAAASUVORK5CYII=", "progress_right_15.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAq0lEQVR4nO3XMQ7CMBBE0QFxWPsAPkXc+7hLRQWhsLTLRPxXJoqd/XKKSAAAAAAAAAAAAD8QEVG95716Qzd2AY7jKD0FdgGk2giWAaS6CLYBpJoIKQFi06e1siNYn4CXzAiXCCDlRXhkLNp733purXV6b4xx232fb1IW3RURMed8u541vHSBTyBzeMk8QPbwknGAiuEl0wBVw9tprZX/DgMAAAAAAAAAgP/xBJ+MYVl2+fYyAAAAAElFTkSuQmCC", "progress_right_16.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAArUlEQVR4nO3XTQqDMBCG4a/SwyYHyCmSfY47Xbko+AOBmY70fZaK0XmJghIAAAAAAAAAAMAPmJlF33OLvuGd6AjpAkRLGaD3HrYLUgaQ4iKkDSDFRHAJYIuO1vKOkHoH7DwjPCKA5Bfh7bForXXpujnn6bnW2mv1ea64LLpq/w6MMb6Oew0vPeAV8BxeSh7Ae3gpcYCI4dMxMyulhP8RpvHXwwMAAAAAAAAAAHcfwPBnhtBakzMAAAAASUVORK5CYII=", "progress_right_17.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAArUlEQVR4nO3XSw6DMAxF0deKxSYLyCqSeZbrjqg6oEWKZNeIe4YgAr7iIyQAAAAAAAAAAIA/MDOLPucz+oRnoiOkCyDFRkgZIFLaAL33kLsgbQApJoJLAFt0tJZ3hNR3wM4zwiUCSH4RNo9Fa61Lx805v+5rrT1Wr+cXl0VXfb4Hxhjv7V7DSxd4BDyHl5IH8B4+nf1zWEoJ/ylK4dbDS9KthwcAAAAAAAAAAO5eEE1xr1GENikAAAAASUVORK5CYII=", "progress_right_18.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAArUlEQVR4nO3XSwrDMAxF0dfSxdoL8CrsuZerDkqhlH7AIEXB90xDnOjiJEQCAAAAAAAAAAA4gJlZ9DWv0Rf8JzpCugBSbISUAaS4CGkDREkdoPfuvgtcAtiiT2t5R0i9A548I5wigOQX4eaxaK116bw559djrbXL6v384rLoqvf3wBhDkt/w0gkeAc/h03n9IpRSwv8LDrf18NIjwLbDS9LWwwMAAAAAAAAAAHd3fgV/1GcXJ6QAAAAASUVORK5CYII=", "progress_right_19.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApElEQVR4nO3UQQrDIBBG4b+lh9UDeAoP4HEniy5KS0JBmIky79tKNPMQJQAAAAAAAAAAgBuYmUWf+Yw+8J/oCMsFkGIjLBlAiouwbAApJsLSASK4BLBJZ3v13l1vwRY3wDPCFgEkvwgvj01rrVPfjTEu11prj9n/2cbZu+D9Bizld/hSSp7hpe8A6YaXPgFSDi+9A6QdXpJSDw8AAAAAAAAAANwd9iqhgJh5nMEAAAAASUVORK5CYII=", "progress_right_2.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAApElEQVR4nO3XwY2DUAxF0Ze0QnM0QBXQM9kk0mxGkUbY4yjnFGDw5f8FCQAAAAAAAP32fT+7n3nvfuA73RHGBUh6I4wMkPRFGBsg6YlQEuB8umJWdYRbxdDX8sdxXDZz27aSdx19BX6qOgklVdd1PZNkWZbLZladgJKhf/XbV65aPvmAK1C5fDI8QPXyyeAAHcsnQwN0LT/Of/wNAgAAAAAA3+MByEExkGYN3l0AAAAASUVORK5CYII=", "progress_right_20.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoklEQVR4nO3UQQrDIBQA0WnpYfUAOYUH8Lh20UUpNBQs/ijO20pi/hAFSZIkSZIkSZKkC7TWWvSe9+gNf4mOMF0AiI0wZQCIizBtAIiJMHUAGB/hMeKlV9zmvab/AwBKKcOCLhEAxkUYcgRyzl3P1VpP147juPV+zzLaFymlZe6Tv209PHwG2G54eAfYcnh4Bdh2eICth5ckSZIkSZIkScM9AXovbqkDtLSRAAAAAElFTkSuQmCC", "progress_right_21.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAn0lEQVR4nO3VQQqDMBRF0ZeuVtfiAnS36aCDUhBahKSRnDN0YP6/REwAAAAAAAD+oNZae5/56H3gN70jDBcg6RthyABJvwjDBkj6RBg6QNI+Qmnx0hZDl1KazDr8DWjtNgG2bWvyKTS5VsuyXBp23/fT5+u65jiOJrMOpZ64GvOWpl4++Qww3fLJO8CUyyevANMun1z/ewAAAAAAAPziCUPbbqfVcKP3AAAAAElFTkSuQmCC", "progress_right_22.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoElEQVR4nO3VQQrDIBBG4d+e1jmR3na6CKEUAg3CTCf4vmUW6jyFSAAAAAAAAAAAAH/g7p695yt7w1+yI5QLIOVGKBlAyotQNoCUE6F0ACk+QotYNOLQrbWQs5Z/Aaeol/CYAGYWsm7Is+q9L93WGOPyu5lpzhly1lL8wmrMR9p6eOk7wHbDS58AWw4vHQG2HV5a/3sAAAAAAAAAAADc8QbDbHE+9Wy6HwAAAABJRU5ErkJggg==", "progress_right_3.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAo0lEQVR4nO3XwY2DUAxF0TdpheZogCqg58xuxCaKlGCPo5xTgP/3BRYkAAAAAAAA9Nv3/d595q37wGe6I4wLkPRGGBkg6YswNkDSE6EkwP3k3VnVEX4qhp4XP47jkpnbtpXcdfQncFb1JpRUXdf177LLslwys+oNKBn6qkdPuWr55AM+gcrlk+EBqpdPBgfoWD4ZGqBr+XH+428QAAAAAAD4Hr9O6DWMlbuJGwAAAABJRU5ErkJggg==", "progress_right_4.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAo0lEQVR4nO3X0Y2DUAxFwbtpheZogCqgZ/Z3EymKFGSvo8wU4Pd8gA8SAAAAAAAA+u37fnafees+8JXuCOMCJL0RRgZI+iKMDZD0RCgJcD64Mqs6wk/F0Melj+O4PHPbtpK7jv4E/qp6E0qqrut6d9llWS7PrHoDSoa+69lTrlo++YBPoHL5ZHiA6uWTwQE6lk+GBuhafpz/+BsEAAAAAAC+xy/FkDmIpYNZ3gAAAABJRU5ErkJggg==", "progress_right_5.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoklEQVR4nO3X0Q2CQBBF0aet0BwNUAX0jL8mYkwgM67xnAJmdy7wQQIAAAAAAEC/dV337jPv3Qd+0h1huABJb4QhAyR9EYYNkPREKAmwHzg7qzrCrWLo0cLbtl2auSxLyV2H/gSeVb0JJVXneX657DRNl2ZWvQElQ89695Srlk9+4BOoXD4ZPED18snAATqWTwYN0LX8cL7xNwgAAAAAAPyPByxXPYQwCKrSAAAAAElFTkSuQmCC", "progress_right_6.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoUlEQVR4nO3XwQ2CUBBF0aet0BwNUAX0rFsXEhOSGcd4TgHz/1xgQQIAAAAAAEC/fd8f3Wfeuw/8pDvCuABJb4SRAZK+CGMDJD0RSgI8TlyZVR3hVjH0bNnjOC7P3Lat5K6jP4FXVW9CSdV1Xd9edlmWyzOr3oCSoVedPeWq5ZMf+AQql0+GB6hePhkcoGP5ZGiAruXH+cbfIAAAAAAA8D+egx9BgDpaJwEAAAAASUVORK5CYII=", "progress_right_7.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoUlEQVR4nO3XwRGCUAxF0aet0BwNUAX0rFs36shMYhzPKSD/5wILEgAAAAAAAPrt+37rPvPafeA73RHGBUh6I4wMkPRFGBsg6YlQEuD2wqezqiNcKoa+WvQ4jlMzt20ruevoT+BR1ZtQUnVd16eXXZbl1MyqN6Bk6FnPnnLV8skPfAKVyyfDA1QvnwwO0LF8MjRA1/LjfONvEAAAAAAA+B93yfdFfOvE3iIAAAAASUVORK5CYII=", "progress_right_8.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoklEQVR4nO3XwZGDQAxFwb9OheRIgCggZ/bqy5rCVZK15e4ANKMHHEgAAAAAAADot+/72X3mo/vAK90RxgVIeiOMDJD0RRgbIOmJUBLgvHBnVnWEn4qhV0sex3F75rZtJXcd/Qk8q3oTSqqu6/ryssuy3J5Z9QaUDH3XX0+5avnkH3wClcsnwwNUL58MDtCxfDI0QNfy43zibxAAAAAAAPgevwDuSXhVMA4NAAAAAElFTkSuQmCC", "progress_right_9.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAoklEQVR4nO3XwRGCUAxF0aet0BwNUAX0rFs3juhMYhzPKSD/5wILEgAAAAAAAPrt+37rPvPafeAr3RHGBUh6I4wMkPRFGBsg6YlQEuB2wtlZ1REuFUPPLHgcx1szt20ruevoT+BR1ZtQUnVd15eXXZblrZlVb0DJ0E89e8pVyyc/8AlULp8MD1C9fDI4QMfyydAAXcuP842/QQAAAAAA4H/cASfmTXR5cEdHAAAAAElFTkSuQmCC", "progress_right_blocked.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAA80lEQVR4nO3XOxKCMBSF4YOtBY07wD24JcY+q0jPuBbXojuwoaCOVWYYUROUGx39vxbyuCeZBCQAAAAAAAAAAAAso2sUukYh513vfZjb5l2rEoNsN7VyC+oahe2mtp5SWV2jcNzVyVXNfW9JVamB4sqeLr325+m44+dD6yVJzjnz+RULQHocwr3iI+sQigYgTUN4VnxkGYJJx/E0f2R9cIpFp4qPrEIocgvcGlo/q3gpHeqrPhLA7Q5YH1yyjdUO4Ayw6viev74FvvU7oIhv/hI0PwRTKz82vh1+6mcop/hof1Z1uvTWUwIAAAAAAAAAAH/oCnoPq+4QxTDxAAAAAElFTkSuQmCC", "small_progress_down_0.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAUUlEQVR4nO3Uyw0AIAgEUbVnqtiisQFj+HgxmXcmMBcdAwDQIMkleWfHehVDAAHfBszMcPTJmVl4byogEpE5Xgq4RWSPlwNOEZXjbS++YgDABkGeGpHHbqt/AAAAAElFTkSuQmCC", "small_progress_down_1.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAYklEQVR4nO3TuxWAMAhGYXAVlmMBpoCdsbFUD4+U/1cncIuECAAAhvKhqrmZc00vMjNHBInIZv884BQEIIA7h9299OXMrDy3FVCJ6CwfBfxFdJePA94iJsvX3D2r7wIAAL7cMXIhkTtREk0AAAAASUVORK5CYII=", "small_progress_down_10.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAWUlEQVR4nO3TsRGAMAwEwRdDsepFDbhbkZBAgi1BwMxtLv8llgAARXly9+y8s70VRAABvw2YlpO637IV8en4U0R1fF89MDOTpIi4DI4xrBLQEhF5DwEArDoAgL16MntUSe4AAAAASUVORK5CYII=", "small_progress_down_11.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAVklEQVR4nO3TwQ2AQAhE0cFYLL3QAN3ixatxA2pi8t+dnX9ZCQDQVCd3r8k721NBBBDw24BltWj6LUcRr47fRXwyfhUxGd87R2ZmkhQRJUmZad0AAMAB4ZWHGRiOQ0wAAAAASUVORK5CYII=", "small_progress_down_12.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAASUlEQVR4nO3TsQ0AIAgFUeK07L8ANlYmRiKK0dwbgH8NIgCARdaoqkXulF1BBBDwbICbOUXfMhRxdHwWkTI+ikgd7yOujAPAVypj2IzXNm3rKAAAAABJRU5ErkJggg==", "small_progress_down_2.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAZUlEQVR4nO3TsRHAIAiFYckqLMcCTAE7kyZlkgP0tHlfzcFf6BgAANAUDxGJmT3XqqDtAURE7j6Y+UzAKgg4HkCVYTNLfTlVTe8tBWQiKsdbAX8R1ePtgLeIzvFpZhbZdwEAAF9uJtIhkUjdI2QAAAAASUVORK5CYII=", "small_progress_down_3.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAY0lEQVR4nO3TsRGAMAiFYXAVlmMBpoCdsbFUD0juLHxfzcFfJEQAADCUF1XNlT3HrqD/BTAzRwSJyDcBuyCAO8PuXvpyZlbe2wqoRHSOjwLeIrrHxwF3EZPjy9w9q+8CAACenBwyIZEDsqEyAAAAAElFTkSuQmCC", "small_progress_down_4.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAZUlEQVR4nO3TsRHAIAiFYckqLMcCTAE7kyZlkgP0tHlfzcFf6BgAANAUDxGJmT3XqiAEbA8gInL3wcxnAlY5HkCVYTNLfTlVTe8tBWQiKsdbAX8R1ePtgLeIzvFpZhbZdwEAAF9uEZIhkXqGaygAAAAASUVORK5CYII=", "small_progress_down_5.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAY0lEQVR4nO3TsRGAMAiFYXAVlmMBpoCdsbFUD0juLHxfzcFfJEQAADCUF1XNlT3HriAE/C+AmTkiSES+CdiFO8PuXvpyZlbe2wqoRHSOjwLeIrrHxwF3EZPjy9w9q+8CAACenAbyIZHB/3DuAAAAAElFTkSuQmCC", "small_progress_down_6.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAYklEQVR4nO3TuxGAQAhFUbAVmqMBqoCeMTFUh49j9E7MwA12iQAAYCgvqpqbPcdXQQhAwO8BzMwRQSKyCuDOsLuXvpyZlfe2AioRneOjgLeI7vFxwF3E5Piau2f1XQAAwJMT/EMhkcxaPHgAAAAASUVORK5CYII=", "small_progress_down_7.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAWElEQVR4nO3TsQ3AMAgFUSfTsgBT/KFxk9KJALuJdK9GcIU9BgCgKR5mFjt77lNBBBDw24CrMiwp9eXcPb23FJCJqBxvBXxFVI+3A1YRnePbJEX2XQAA3kzT9x+ALnKLFAAAAABJRU5ErkJggg==", "small_progress_down_8.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAYklEQVR4nO3TwQ2AMAiF4YdxWBZgChZgW7zoTW2hXkzedybwJ00BIiJqypOq5sqe7asgBjDgtwHTclL1W+6zgyIiAODurwciQioBpeHLU4SZlfe1Au4iOseXuXuOnoSIiEYOSvtF/ts7jJ0AAAAASUVORK5CYII=", "small_progress_down_9.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAYUlEQVR4nO3TwQ2AMAiF4YdxWBZgChZgW7zoxWhCwYvJ+84t/GlSgIiImvKkqjmZs30VxAAG/DagLIum33IU0Vm+rxwWEQEAd39cFBGyGrB84XKPMLP2rDZ3z7fXICKiqgMeJmQU4tDjwAAAAABJRU5ErkJggg==", "small_progress_down_blocked.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAyElEQVR4nO2WPQ7CMAxGvyA2hi7cINyBKyH2nMJ71LNwFrgBCwOzmSolQsT5cQUSfmubvC9OnBYwDOPLuNJDZtaRuKJm3QDSHJthwyBDAYiIiShbYvTg6FFdOtUKRA8+7KemMWoBFvn1/sD5Vj7c6gF65SoBdnNAr1xEaqHowZfjVDx0q7XhSNlTxJswvcWWlkvL/jzR27gQgvs0x1AAIF+5JK8J0LQFrfIaqgNIe94jbwoAIJOnwl65yF98DbfSC1o/JYZh/CwvPKFzqCaN0ksAAAAASUVORK5CYII=", "small_progress_right_0.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAV0lEQVR4nO3UMQ4AIQhEUXbvzCk4tNtbGGDHmJj/emGcAjMAwA0iYnTfvqdDyAJ0Q0gDdEI8uwa7e2q2vIGqdAMrczvZ35ttaKCyXB6gulzmzyECABz3AfobF+8iA6BjAAAAAElFTkSuQmCC", "small_progress_right_1.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAaElEQVR4nO3WwQ3AMAgDQNJtGYApYGf676OyU6pKle8fcBCKYiYiIn+Qmb179vg6xFiA3RBwgO6GirMhFhOgquDCEQHVhifg7nBzBjyBO9exo7c3G15Ctvl4ALb5mCcPkYiILPCf8ZoT2ysjJGt6a84AAAAASUVORK5CYII=", "small_progress_right_10.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAbUlEQVR4nO3WwQ2AMAgFUDQOC7MwAOPiyaQXDUUqMfnvWlp+4FIiAAAo4O6evbt3hygLkA1RGiAjHMAfjHWqOjWFJROYCXFEC0Xk9szMos+sMa5jdgWlAZj5++ZXgLbmREStzQEAfm978Z8scQK321RS1TDyMwAAAABJRU5ErkJggg==", "small_progress_right_11.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAaUlEQVR4nO3WQQrAMAhE0WnpYfUsHsDj2lWhm4KIIoV525D4STYBiIioQUREde+5HdEWUI1oDahEXFMHZ7XfAACYWTo2fQOq+rnm7tljZsSLiIw8VSpgZfgTsDYcAFaHExH93jH0z0i7AR2iPV9nG4oDAAAAAElFTkSuQmCC", "small_progress_right_12.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAZklEQVR4nO3WQQrAMAgEwLX0sfoin2tPhV4K1hiksHON0UUIBCAiogYREdW7x3SItgDVEK0BKiFkW2ORVO/2DXx1ZgvN7PXM3dO1W8SDqpaf5HKAkeF3gLHhADA6nIjo92ThP9niAg2SO/vO/Cu4AAAAAElFTkSuQmCC", "small_progress_right_2.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAcElEQVR4nO3WwQ2AIBBE0Y+xE6qjAKqAnvHiyYMZcI2JmXdm2WFDCGBmZn/QWhurtdvXIcICrIaQA4xTdIg0EwCg9y6tr7VKe+9qgFIKADlntUQiT+DOdezq6SH4Es42Dw8w2zzMk4fIzMyS8Md41QGLhCeL1ft3BwAAAABJRU5ErkJggg==", "small_progress_right_3.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAc0lEQVR4nO3WwQ2AIAwF0GLcpNN1gE5Bd8aTxniwLdaYmP9OPQD9EEIgAgCAP+i9j9m5y9chygLMhggHGCeVIVomwF6bmTteVUNrr9EAInLUzByd5gqfwJ3rsUd3T1R8CbPNywNkm5d58hABAEBz/hev2wDf3yuHpk+uvQAAAABJRU5ErkJggg==", "small_progress_right_4.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAcUlEQVR4nO3WwQnAIAwF0Fi6SabLAJki7myvrYeQaGih/HcLqPmKiEQAAPAHZjZW5x5fhygLsBoiHGBMqkK0TIB73Xt3x6tqaO0zGkBEHjUzR6e6wifgmY89unui4kuYbV4eINu8zM5DBAAAzflbvOICJFkvgz3tMjIAAAAASUVORK5CYII=", "small_progress_right_5.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAcUlEQVR4nO3WwQ3AIAgFUGy6CdMxAFPAzvZuS4OWtEnz35GofI0xEgEAwB+YWV+du30doizAaoh0gH6hIkSbCTDW3D0cr6qptfdsABE51Zg5Oz2UPoE747Fnd09UfAlnm5cHmG1e5slDBAAALfhXvOYAWNQzf0Eco5EAAAAASUVORK5CYII=", "small_progress_right_6.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAcElEQVR4nO3VwQ3AIAgFUGy6CdMxgFPAzvbeYANK2qT570hUvsYoEQAA/IGqjtW5x9chygKshggHGBO7IVomgFc3M3d87z209hkNICJunZmjS7jCJ/DkfuzR3RMVX8Js8/IA2eZldh4iAABok2/+NRd9Xzd7thV2aQAAAABJRU5ErkJggg==", "small_progress_right_7.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAaUlEQVR4nO3W0QnAIAwEUC3dJNNlgEyRoe2vWFpiPFqQe7+aeCqIpRAR0Q7cvWVrj79DwAJkQ4QDtBcrIaAnkAlxRieq6uOYiETb3NR0ZWfcsZmF+8KvYGZxeIDZxWFWHiIiIqrDf+JzF9IyNxhpA9D0AAAAAElFTkSuQmCC", "small_progress_right_8.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAdklEQVR4nO3WSwrAIAwEUC09rB7AU8S9x53uSqG0xDilm3k78TdEEVMSERECAIjO3ZhBfg1gZqEqUCsQCeEOgBcrIT65AzMhdu/AWutj3xjDu8xNDs+8AIDe+9lurbnXpR/BzOb0ALOb05RSwi+hiIjkhf8kxQH8QDxpnzXwRAAAAABJRU5ErkJggg==", "small_progress_right_9.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAeElEQVR4nO3WQQrAIAwEwFj6WH2Ar9C7z92eCoXSEpMUKexcNXExIIoQEVEAALDWbqtDhAWwCg3QWpu+BXUAvPCE+GQEMyF27cZSyuPaGEPb5iaZKy/OMfTeRUSk1qruGz6CmcPDAEDO2fwYuS09nIjo95LjPxniAIKLQpYyx5/0AAAAAElFTkSuQmCC", "small_progress_right_blocked.png": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAzUlEQVR4nO2WuxHCMBBEVwwZgRM6ED3QEkOuKpRrXAu1QAckBMRHJI3QGP2FHdxLfd7V7d3IBhiGWRkRe0hEECJa4uqiJhkaVcI9NHbNDlvDSJCRcG3/JQGtNVnz03EqerfbCKz5/fnC9RFf7u4YCbqdp6/oLcNH4Hf+vmg3jlyyo1oSPswKvrmPUkoA6bukOoGYeQlVyxIuXJiO7R5oTGBpgVLb7pvnUDSC3uZFBxhhnsQfQXjF1mg0HWCUxupfw32q4FcH1T8ZDMNsjQ+C7npN9GjPrQAAAABJRU5ErkJggg=="};
    const galleryUrl = file => GALLERY_DATA[file] || (GALLERY_URL_BASE + file);

    function getUnusedChar() {
        const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789abcdefghijklmnopqrstuvwxyz";
        for (const c of chars) {
            if (!['M', 'S', 'm', 's', ' '].includes(c) && !customBrushes.find(b => b.char === c)) {
                return c;
            }
        }
        return '?';
    }

    function importFromGallery(url, filename) {
        const char = getUnusedChar();
        const img = new Image();
        img.crossOrigin = 'Anonymous';
        img.onload = () => {
            const canvas = document.createElement('canvas');
            canvas.width = img.width;
            canvas.height = img.height;
            const ctx = canvas.getContext('2d');
            ctx.drawImage(img, 0, 0);
            const base64 = canvas.toDataURL('image/png');

            addBrushObj(char, 'texture', base64, filename, 'dialo_gui:default', '', { width: img.width, height: img.height });
            document.getElementById('galleryModal').style.display = 'none';
            showInspector('component');
        };
        img.onerror = () => alert("Failed to load image from GitHub.");
        img.src = url;
    }

    function setupGalleryEvents() {
        const modal = document.getElementById('galleryModal');
        document.getElementById('closeGalleryBtn').onclick = () => modal.style.display = 'none';
        document.getElementById('onlineGalleryBtn').onclick = () => {
            const container = document.getElementById('galleryCategories');
            if (!container.children.length) {
                for (const [cat, files] of Object.entries(GALLERY_ITEMS)) {
                    const section = document.createElement('div');
                    section.style.marginBottom = '20px';
                    const title = document.createElement('h3');
                    title.textContent = cat;
                    title.style.margin = '0 0 10px 0';
                    title.style.color = '#ddd';
                    title.style.borderBottom = '1px solid #333';
                    title.style.paddingBottom = '4px';
                    section.appendChild(title);

                    const grid = document.createElement('div');
                    grid.style.display = 'flex';
                    grid.style.flexWrap = 'wrap';
                    grid.style.gap = '10px';

                    files.forEach(file => {
                        const item = document.createElement('div');
                        item.style.background = '#1a1c1b';
                        item.style.border = '1px solid #353a37';
                        item.style.borderRadius = '4px';
                        item.style.padding = '10px';
                        item.style.cursor = 'pointer';
                        item.style.display = 'flex';
                        item.style.flexDirection = 'column';
                        item.style.alignItems = 'center';
                        item.style.width = '80px';
                        item.style.transition = 'background 0.1s';
                        item.onmouseover = () => item.style.background = '#2a2c2b';
                        item.onmouseout = () => item.style.background = '#1a1c1b';

                        const img = document.createElement('img');
                        img.src = galleryUrl(file);
                        img.style.maxWidth = '60px';
                        img.style.maxHeight = '60px';
                        img.style.imageRendering = 'pixelated';
                        img.style.marginBottom = '5px';

                        const label = document.createElement('span');
                        label.textContent = file.replace('.png', '').replace('small_', '').replace('progress_', '');
                        label.style.fontSize = '10px';
                        label.style.textAlign = 'center';
                        label.style.wordBreak = 'break-all';
                        label.style.color = '#aaa';

                        item.appendChild(img);
                        item.appendChild(label);
                        item.onclick = () => importFromGallery(galleryUrl(file), file);

                        grid.appendChild(item);
                    });
                    section.appendChild(grid);
                    container.appendChild(section);
                }
            }
            modal.style.display = 'flex';
        };
    }

    function setupEvents() {
        setupGalleryEvents();
        document.querySelectorAll('.brush-btn').forEach(btn => {
            btn.addEventListener('click', (e) => {
                selectBrush(e.target.dataset.brush);
            });
        });

        setupContentEvents();
        renderTemplates();

        document.getElementById('widthInput').addEventListener('change', (e) => {
            let v = boundedInt(e.target.value, 1, MAX_COLUMNS, gridWidth);
            e.target.value = v;
            resizeGrid(v, gridHeight);
        });
        document.getElementById('heightInput').addEventListener('change', (e) => resizeGrid(gridWidth, boundedInt(e.target.value, 1, 50, gridHeight)));

        document.getElementById('globalRowHeight').addEventListener('change', (e) => {
            globalRowHeight = boundedInt(Math.round(Number(e.target.value) / 9) * 9, 9, 99, globalRowHeight);
            e.target.value = globalRowHeight;
            updateOutput();
        });

        const layerSelect = document.getElementById('layerSelect');
        if (layerSelect) {
            layerSelect.addEventListener('change', (e) => {
                currentLayerIndex = parseInt(e.target.value);
                renderLayerList();
                updateLayerInputs();
                updateCanvasSize();
                render();
            });
        }

        const layerNameInput = document.getElementById('layerNameInput');
        if (layerNameInput) {
            layerNameInput.addEventListener('change', (e) => {
                layers[currentLayerIndex].name = e.target.value;
                updateLayerDropdown();
                updateWorkspace();
                updateOutput();
            });
        }

        const applyLayerSizeEdit = (kind, target, commit) => {
            const layer = layers[currentLayerIndex];
            if (!layer || layer.locked) return;
            const raw = String(target.value ?? '').trim();
            if (!commit && raw === '') return;
            const currentVal = layer[kind];
            const val = boundedInt(raw, 1, 100, currentVal);
            const managed = Boolean(layer.bar || layer.row);
            const compact = Boolean(document.getElementById('layerCompactToggle')?.checked) && !layer.image && !managed;
            const square = Boolean(document.getElementById('layerSquareToggle')?.checked) && !managed;
            if (kind === 'renderW') {
                layer.renderW = val;
                if (compact) layer.cellW = val;
                if (square) { layer.renderH = val; if (compact) layer.cellH = val; }
            } else if (kind === 'renderH') {
                layer.renderH = val;
                if (compact) layer.cellH = val;
                if (square) { layer.renderW = val; if (compact) layer.cellW = val; }
            } else if (kind === 'cellW') {
                layer.cellW = val;
                if (compact) layer.renderW = val;
                if (square) { layer.cellH = val; if (compact) layer.renderH = val; }
            } else if (kind === 'cellH') {
                layer.cellH = val;
                if (compact) layer.renderH = val;
                if (square) { layer.cellW = val; if (compact) layer.renderW = val; }
            }
            const fieldMap = [
                ['layerCellWInput', 'cellW'],
                ['layerCellHInput', 'cellH'],
                ['layerWInput', 'renderW'],
                ['layerHInput', 'renderH']
            ];
            fieldMap.forEach(([id, prop]) => {
                const el = document.getElementById(id);
                if (!el) return;
                if (commit || el !== target) el.value = layer[prop];
            });
            syncLayerSizeUi(layer);
            renderLayerList();
            updateCanvasSize(true);
            render();
            if (commit) { updateOutput(); endHistoryEdit(); }
            else updateOutput('layer-metrics');
        };

        const bindLayerSizeInput = (id, kind) => {
            const el = document.getElementById(id);
            if (!el) return;
            el.addEventListener('input', (e) => applyLayerSizeEdit(kind, e.target, false));
            el.addEventListener('change', (e) => applyLayerSizeEdit(kind, e.target, true));
        };
        bindLayerSizeInput('layerCellWInput', 'cellW');
        bindLayerSizeInput('layerCellHInput', 'cellH');
        bindLayerSizeInput('layerWInput', 'renderW');
        bindLayerSizeInput('layerHInput', 'renderH');

        const applyCompactSnap = (targetW, targetH) => {
            const layer = layers[currentLayerIndex];
            if (!layer || layer.locked || layer.bar || layer.row || layer.image) return;
            const w = boundedInt(targetW, 1, 100, layer.renderW);
            const h = boundedInt(targetH, 1, 100, layer.renderH);
            layer.renderW = w;
            layer.renderH = h;
            layer.cellW = w;
            layer.cellH = h;
            const compactToggle = document.getElementById('layerCompactToggle');
            if (compactToggle) compactToggle.checked = true;
            lastSyncedLayerRef = layer;
            updateLayerInputs();
            renderLayerList();
            updateCanvasSize(true);
            render();
            updateOutput();
        };

        const layerCompactToggle = document.getElementById('layerCompactToggle');
        if (layerCompactToggle) {
            layerCompactToggle.addEventListener('change', (e) => {
                const layer = layers[currentLayerIndex];
                if (!layer || layer.locked || layer.bar || layer.row || layer.image) return;
                if (e.target.checked && (layer.cellW !== layer.renderW || layer.cellH !== layer.renderH)) {
                    applyCompactSnap(layer.renderW, layer.renderH);
                } else {
                    syncLayerSizeUi(layer);
                }
            });
        }

        const compactLayerBtn = document.getElementById('compactLayerBtn');
        if (compactLayerBtn) {
            compactLayerBtn.addEventListener('click', () => {
                const layer = layers[currentLayerIndex];
                if (layer) applyCompactSnap(layer.renderW, layer.renderH);
            });
        }

        LAYER_SIZE_PRESETS.forEach(size => {
            const btn = document.getElementById('layerPreset' + size);
            if (btn) btn.addEventListener('click', () => applyCompactSnap(size, size));
        });

        CANVAS_SIZE_PRESETS.forEach(([id, cols, rows]) => {
            const btn = document.getElementById(id);
            if (btn) btn.addEventListener('click', () => resizeGrid(cols, rows));
        });

        const iconSlotBtn = document.getElementById('layerPresetIconSlot');
        if (iconSlotBtn) {
            iconSlotBtn.addEventListener('click', () => {
                const layer = layers[currentLayerIndex];
                if (!layer || layer.locked || layer.bar || layer.row || layer.image) return;
                layer.cellW = 18; layer.cellH = 18;
                layer.renderW = 16; layer.renderH = 16;
                const compactToggle = document.getElementById('layerCompactToggle');
                if (compactToggle) compactToggle.checked = false;
                lastSyncedLayerRef = layer;
                updateLayerInputs();
                renderLayerList();
                updateCanvasSize(true);
                render();
                updateOutput();
            });
        }

        const matchBrushSizeBtn = document.getElementById('matchBrushSizeBtn');
        if (matchBrushSizeBtn) {
            matchBrushSizeBtn.addEventListener('click', () => {
                const brush = customBrushes.find(b => b.char === currentBrushRaw);
                if (brush && validTextureSize(brush.width) && validTextureSize(brush.height)) {
                    applyCompactSnap(brush.width, brush.height);
                }
            });
        }

        const applyLayerOffsetEdit = (axis, target, commit) => {
            const layer = layers[currentLayerIndex];
            if (!layer || layer.locked) return;
            const raw = String(target.value ?? '').trim();
            if (!commit && (raw === '' || raw === '-')) return;
            const value = Number(raw);
            if (!Number.isFinite(value)) return;
            layer[axis] = value;
            updateCanvasSize(true);
            render();
            if (commit) { updateOutput(); endHistoryEdit(); }
            else updateOutput('layer-offset');
        };
        const bindLayerOffsetInput = (id, axis) => {
            const el = document.getElementById(id);
            if (!el) return;
            el.addEventListener('input', (e) => applyLayerOffsetEdit(axis, e.target, false));
            el.addEventListener('change', (e) => applyLayerOffsetEdit(axis, e.target, true));
        };
        bindLayerOffsetInput('layerOffsetXInput', 'offsetX');
        bindLayerOffsetInput('layerOffsetYInput', 'offsetY');

        document.getElementById('addLayerBtn').addEventListener('click', () => {
            layers.push({ name: "Overlay " + layers.length, visible: true, locked: false, buttons: [], grid: createEmptyGrid(gridWidth, gridHeight), cellW: 18, cellH: 18, renderW: 18, renderH: 18, offsetX: 0, offsetY: 0 });
            currentLayerIndex = layers.length - 1;
            updateLayerDropdown();
            updateLayerInputs();
            updateCanvasSize();
            render();
            updateOutput();
            showInspector('grid');
        });

        document.getElementById('delLayerBtn').addEventListener('click', () => {
            if (layers.length <= 1) return alert("You must have at least one layer.");
            layers.splice(currentLayerIndex, 1);
            currentLayerIndex = Math.max(0, currentLayerIndex - 1);
            updateLayerDropdown();
            updateLayerInputs();
            updateCanvasSize();
            render();
            updateOutput();
        });

        document.getElementById('shiftUp').addEventListener('click', () => shiftLayer(0, -1));
        document.getElementById('shiftDown').addEventListener('click', () => shiftLayer(0, 1));
        document.getElementById('shiftLeft').addEventListener('click', () => shiftLayer(-1, 0));
        document.getElementById('shiftRight').addEventListener('click', () => shiftLayer(1, 0));

        document.getElementById('clearBtn').addEventListener('click', () => {
            layers[currentLayerIndex].grid = createEmptyGrid(gridWidth, gridHeight);
            render();
            updateOutput();
        });

        // Import explicitly so partially typed code never mutates the project.
        document.getElementById('importDslBtn').addEventListener('click', () => {
            projectEpoch++;
            isDrawing = false; labelDrag = null; itemBodyDrag = null; rectDrag = null;
            isImporting = true;

            let dsl = document.getElementById('code-output').value;
            try { dsl = importLabelLayers(dsl); }
            catch (error) { isImporting = false; setStatus(error.message); return; }
            if (!/\bgrid\s*\{/.test(dsl.replace(/"(?:\\.|[^"\\])*"/g, '""'))) {
                isImporting = false;
                setStatus('Paste a grid block generated by this editor.');
                return;
            }
            let newGlobalRowHeight = 18;
            let rhMatch = dsl.match(/rowHeight\s*=\s*(\d+)/);
            if (rhMatch) newGlobalRowHeight = parseInt(rhMatch[1]);

            importContent(dsl);
            let layerBlocks = [];
            let layerRegex = /^\s*(?:\/\/\s*Layer:\s*([^\n]*)\n\s*)?layer\s*\{((?:"(?:\\.|[^"\\])*"|[^"}])*)\}/gm;
            let match;
            while ((match = layerRegex.exec(dsl)) !== null) {
                let block = match[2];
                let layerName = match[1] ? match[1].trim() : "Layer " + layerBlocks.length;
                let layer = {
                    name: layerName,
                    offsetX: 0,
                    offsetY: 0,
                    cellW: 18,
                    cellH: newGlobalRowHeight,
                    renderW: 18,
                    renderH: 18,
                    grid: []
                };

                let oxMatch = block.match(/offsetX\s*=\s*([-\d.]+)/);
                if (oxMatch) layer.offsetX = parseFloat(oxMatch[1]);

                let oyMatch = block.match(/offsetY\s*=\s*([-\d.]+)/);
                if (oyMatch) layer.offsetY = parseFloat(oyMatch[1]);

                let cwMatch = block.match(/defaultCharWidth\s*=\s*(\d+)/);
                if (cwMatch) layer.cellW = parseInt(cwMatch[1]);

                let chMatch = block.match(/rowHeight\s*=\s*(\d+)/);
                if (chMatch) layer.cellH = parseInt(chMatch[1]);

                let rwMatch = block.match(/renderWidth\s*=\s*(\d+)/);
                if (rwMatch) layer.renderW = parseInt(rwMatch[1]);

                let rhMatch = block.match(/renderHeight\s*=\s*(\d+)/);
                if (rhMatch) layer.renderH = parseInt(rhMatch[1]);

                let structureRegex = /structure\(\s*((?:"(?:\\.|[^"\\])*"|[^")])*)\)/;
                let sMatch = block.match(structureRegex);
                let maxRowLength = 0;
                let rawRows = [];
                if (sMatch) {
                    let strBlock = sMatch[1];
                    let rowRegex = /"((?:\\.|[^"\\])*)"/g;
                    let rm;
                    while ((rm = rowRegex.exec(strBlock)) !== null) {
                        rawRows.push(decodeKotlin(rm[1]));
                        maxRowLength = Math.max(maxRowLength, rm[1].length);
                    }
                }
                layer.rawRows = rawRows;
                layerBlocks.push(layer);
            }

            if (layerBlocks.length === 0) {
                if (/\b(?:body|grid)\s*\{/.test(dsl)) {
                    layers.forEach(layer => { layer.grid = createEmptyGrid(gridWidth, gridHeight); });
                }
                isImporting = false; updateCanvasSize(); refresh(); return;
            }

            let maxCols = 1;
            let maxRows = 1;
            layerBlocks.forEach(l => {
                maxRows = Math.max(maxRows, l.rawRows.length);
                l.rawRows.forEach(r => maxCols = Math.max(maxCols, r.length));
            });

            maxCols = Math.min(Math.max(maxCols, 1), MAX_COLUMNS);
            maxRows = Math.min(Math.max(maxRows, 1), 50);

            let newLayers = layerBlocks.map(l => {
                let grid = createEmptyGrid(maxCols, maxRows);
                for (let y = 0; y < l.rawRows.length; y++) {
                    if (y >= maxRows) break;
                    let row = l.rawRows[y];
                    for (let x = 0; x < row.length; x++) {
                        if (x >= maxCols) break;
                        grid[y][x] = row[x];
                    }
                }
                l.grid = grid;
                return l;
            });

            layers = newLayers;
            gridWidth = maxCols;
            gridHeight = maxRows;
            globalRowHeight = newGlobalRowHeight;
            currentLayerIndex = 0;

            document.getElementById('widthInput').value = gridWidth;
            document.getElementById('heightInput').value = gridHeight;
            document.getElementById('globalRowHeight').value = globalRowHeight;

            updateLayerDropdown();
            updateLayerInputs();
            updateCanvasSize();
            render();
            renderLabelsList();
            renderCustomBrushesList(); renderButtonList(); renderItemDefs();
            isImporting = false;
            updateOutput();
            setStatus('DSL imported. Texture previews are preserved when brush IDs match.');
        });

        // Copy each export section independently so it can be pasted into the correct Kotlin scope.
        document.getElementById('exportDialogBtn').addEventListener('click', () => exportDialogFile());
        document.getElementById('exportUnifiedBundleBtn')?.addEventListener('click', () => exportUnifiedBundle());
        document.getElementById('downloadKotlinBtn')?.addEventListener('click', () => downloadKotlinFile());
        document.getElementById('sendLivePreviewBtn')?.addEventListener('click', () => sendLivePreviewToServer());
        async function copyExportTextarea(textareaId, buttonId, baseLabel) {
            const textarea = $(textareaId), btn = $(buttonId);
            if (!textarea.value.trim()) return setStatus('There is no code in this section to copy.');
            try {
                await navigator.clipboard.writeText(textarea.value);
                btn.classList.add('copied');
                const label = btn.querySelector('span');
                if (label) { label.dataset.originalText ||= label.textContent; label.textContent = 'Copied!'; }
                else { btn.dataset.originalText ||= btn.textContent; btn.textContent = 'Copied!'; }
                setTimeout(() => {
                    btn.classList.remove('copied');
                    const currentLabel = btn.querySelector('span');
                    if (currentLabel) currentLabel.textContent = currentLabel.dataset.originalText || baseLabel;
                    else btn.textContent = btn.dataset.originalText || baseLabel;
                }, 1500);
                setStatus(baseLabel + ' copied.');
            } catch {
                textarea.focus(); textarea.select();
                setStatus('Clipboard unavailable. The section is selected; copy it manually.');
            }
        }
        document.getElementById('copyBtn').addEventListener('click', () => copyExportTextarea('code-output', 'copyBtn', 'Copy dialog code'));
        document.getElementById('copyImportsBtn').addEventListener('click', () => copyExportTextarea('code-imports', 'copyImportsBtn', 'Copy imports'));
        document.getElementById('copyHelpersBtn').addEventListener('click', () => copyExportTextarea('code-helpers', 'copyHelpersBtn', 'Copy helpers'));

        const resolvedActiveBrush = (forceErase = false) => {
            if (forceErase || activeTool === 'erase') return ' ';
            const useAutotile = Boolean(document.getElementById('autotileToggle')?.checked);
            let brush = currentBrushRaw;
            const isCustom = customBrushes.some(b => b.char === brush) || itemDefs.some(d => d.char === brush);
            if (!useAutotile && brush !== ' ' && !isCustom) brush = brush.toLowerCase();
            return brush;
        };

        const cellCoordsForPoint = (layer, point, clamp = false) => {
            const maxCols = layerFittedCols(layer), maxRows = layerFittedRows(layer);
            const rawX = Math.floor((point.x - layer.offsetX) / layer.cellW);
            const rawY = Math.floor((point.y - layer.offsetY) / layer.cellH);
            if (clamp) {
                return {
                    x: Math.max(0, Math.min(maxCols - 1, rawX)),
                    y: Math.max(0, Math.min(maxRows - 1, rawY)),
                    maxCols, maxRows
                };
            }
            if (rawX < 0 || rawX >= maxCols || rawY < 0 || rawY >= maxRows) return null;
            return { x: rawX, y: rawY, maxCols, maxRows };
        };

        const floodFillLayer = (layer, startX, startY, replacement) => {
            if (!layer || layer.locked) return 0;
            const maxCols = layerFittedCols(layer), maxRows = layerFittedRows(layer);
            if (startX < 0 || startX >= maxCols || startY < 0 || startY >= maxRows) return 0;
            const target = layer.grid[startY]?.[startX] ?? ' ';
            if (target === replacement) return 0;
            const visited = new Uint8Array(maxCols * maxRows);
            const queue = [[startX, startY]];
            const filled = [];
            visited[startY * maxCols + startX] = 1;
            let maxX = startX, maxY = startY;
            while (queue.length) {
                const [cx, cy] = queue.pop();
                filled.push([cx, cy]);
                if (cx > maxX) maxX = cx;
                if (cy > maxY) maxY = cy;
                const neighbors = [[cx + 1, cy], [cx - 1, cy], [cx, cy + 1], [cx, cy - 1]];
                for (const [nx, ny] of neighbors) {
                    if (nx < 0 || nx >= maxCols || ny < 0 || ny >= maxRows) continue;
                    const idx = ny * maxCols + nx;
                    if (visited[idx]) continue;
                    if ((layer.grid[ny]?.[nx] ?? ' ') !== target) continue;
                    visited[idx] = 1;
                    queue.push([nx, ny]);
                }
            }
            if (replacement !== ' ') ensureLayerGridSize(layer, maxX + 1, maxY + 1);
            let changed = 0;
            for (const [cx, cy] of filled) {
                if (replacement !== ' ' || (cy < layerRows(layer) && cx < layerCols(layer))) {
                    layer.grid[cy][cx] = replacement;
                    changed++;
                }
            }
            return changed;
        };

        const pickCellFromLayer = (layer, x, y) => {
            if (!layer) return false;
            const cell = layer.grid[y]?.[x] ?? ' ';
            const prevTool = activeTool;
            activeTool = 'paint'; // ensure selectBrush activates paint/erase after eyedropper pick
            if (cell === ' ') {
                selectBrush(' ');
                setStatus('Picked empty cell (Eraser).');
                return true;
            }
            if (cell === 'm' || cell === 's') {
                const toggle = document.getElementById('autotileToggle');
                if (toggle) toggle.checked = false;
                selectBrush(cell.toUpperCase());
                setStatus(`Picked ${cell === 'm' ? 'Main Field' : 'Sub Field'} (isolated).`);
                return true;
            }
            if (cell === 'M' || cell === 'S') {
                const toggle = document.getElementById('autotileToggle');
                if (toggle) toggle.checked = true;
                selectBrush(cell);
                setStatus(`Picked ${cell === 'M' ? 'Main Field' : 'Sub Field'} (autotile).`);
                return true;
            }
            const custom = customBrushes.find(b => b.char === cell);
            if (custom) {
                selectBrush(cell);
                setStatus(`Picked texture “${custom.filename || custom.char}”.`);
                return true;
            }
            const def = itemDefs.find(d => d.char === cell);
            if (def) {
                selectBrush(cell);
                setStatus(`Picked item cell “${prettyItem(def.itemId)}”.`);
                return true;
            }
            activeTool = prevTool;
            syncToolButtons();
            setStatus(`Cell “${cell}” is not mapped to an active brush.`);
            return false;
        };

        const paint = (e) => {
            const point = canvasPoint(e), layer = layers[currentLayerIndex];
            const x = Math.floor((point.x - layer.offsetX) / layer.cellW);
            const y = Math.floor((point.y - layer.offsetY) / layer.cellH);

            if (layer.locked) return;
            const maxCols = layerFittedCols(layer);
            const maxRows = layerFittedRows(layer);
            if (x >= 0 && x < maxCols && y >= 0 && y < maxRows) {
                const brush = resolvedActiveBrush();

                const currentCell = layer.grid[y]?.[x] ?? ' ';
                if (currentCell !== brush) {
                    if (brush !== ' ' || (y < layerRows(layer) && x < layerCols(layer))) {
                        ensureLayerGridSize(layer, x + 1, y + 1);
                        layer.grid[y][x] = brush;
                    }
                    updateCanvasSize(); render();
                    updateOutput();
                }
            }
        };

        canvas.addEventListener('mousedown', (e) => {
            if (previewMode || e.button !== 0) return;
            const point = canvasPoint(e);

            if (activeTool === 'ruler') {
                const start = { x: Math.round(point.x), y: Math.round(point.y) };
                rulerMeasurement = null;
                rulerDrag = { start, end: { ...start }, grid: rulerGridSnapshot() };
                updateRulerControls();
                render();
                e.preventDefault(); return;
            }
            if (activeTool === 'button' || buttonTool) { startButtonGesture(e); return; }
            if (activeTool === 'text') {
                if (startLabelDrag(e)) return;
                if (labels.length >= 256) { setStatus('A project can contain up to 256 labels.'); return; }
                const label = { text: 'Text', x: boundedInt(point.x, 0, 1000, 8), y: boundedInt(point.y, 0, 4000, 8), size: 8, color: '#ffffff' };
                labels.push(label); const index = labels.length - 1; selectLabel(index);
                labelDrag = { index, resize: false, start: point, original: { ...label } };
                recordHistory(); updateCanvasSize(); render(); updateOutput(); e.preventDefault(); return;
            }
            if (activeTool === 'move') {
                const buttonHit = findButtonAt(point);
                if (buttonHit) {
                    currentLayerIndex = buttonHit.li; updateLayerDropdown(); updateLayerInputs();
                    selectedButton = buttonHit.btn; selectedLabel = -1; selectedItemBody = -1; labelMode = false; itemBodyMode = false;
                    buttonMoveDrag = { layer: buttonHit.layer, button: buttonHit.btn, start: point, original: { x: buttonHit.btn.x, y: buttonHit.btn.y } };
                    renderButtonList(); render(); showInspector('component'); e.preventDefault(); return;
                }
                if (startItemDrag(e) || startLabelDrag(e)) return;
                const layer = layers[currentLayerIndex];
                if (layer?.image || layer?.bar || layer?.row) {
                    const bx = layer.bar ? (layer.bar.segments - 1) * layer.cellW + layer.renderW : layer.row ? (layer.row.count - 1) * layer.cellW + layer.renderW : layer.renderW;
                    if (point.x >= layer.offsetX && point.y >= layer.offsetY && point.x <= layer.offsetX + bx && point.y <= layer.offsetY + layer.renderH && !layer.locked) {
                        imgDrag = { startClientX: e.clientX, startClientY: e.clientY, originalX: layer.offsetX, originalY: layer.offsetY, boxRelX: 0, boxRelY: 0, boxW: bx, boxH: layer.renderH, zoom: viewZoom || 1 };
                        canvas.classList.add('dragging');
                        e.preventDefault(); return;
                    }
                } else if (layer && !layer.locked) {
                    const bounds = layerVisualBounds(layer);
                    imgDrag = {
                        startClientX: e.clientX,
                        startClientY: e.clientY,
                        originalX: layer.offsetX,
                        originalY: layer.offsetY,
                        boxRelX: bounds ? bounds.x - layer.offsetX : 0,
                        boxRelY: bounds ? bounds.y - layer.offsetY : 0,
                        boxW: bounds ? bounds.w : layerFittedCols(layer) * layer.cellW,
                        boxH: bounds ? bounds.h : layerFittedRows(layer) * layer.cellH,
                        tileLayer: true,
                        zoom: viewZoom || 1
                    };
                    canvas.classList.add('dragging');
                    e.preventDefault(); return;
                }
                return;
            }
            if (activeTool === 'select') {
                if (startItemDrag(e) || startLabelDrag(e)) return;
                const hit = findButtonAt(point);
                if (hit) { currentLayerIndex = hit.li; updateLayerDropdown(); updateLayerInputs(); selectButton(hit.btn); return; }
                if (selectedLabel >= 0 || selectedItemBody >= 0 || selectedButton) {
                    selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
                    renderLabelsList(); renderItemsList(); renderButtonList(); render();
                }
                return;
            }
            if (activeTool === 'paint' || activeTool === 'erase') {
                const layer = layers[currentLayerIndex];
                if (layer?.locked) { setStatus('This layer is locked. Unlock it in Structure before painting.'); return; }
                selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
                isDrawing = true; paint(e);
            }
            if (activeTool === 'rect') {
                const layer = layers[currentLayerIndex];
                if (layer?.locked) { setStatus('This layer is locked. Unlock it in Structure before drawing.'); return; }
                const cell = cellCoordsForPoint(layer, point, false);
                if (!cell) return;
                selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
                rectDrag = { startX: cell.x, startY: cell.y, endX: cell.x, endY: cell.y, hollow: Boolean(e.shiftKey), brush: resolvedActiveBrush() };
                render();
                e.preventDefault(); return;
            }
            if (activeTool === 'fill') {
                const layer = layers[currentLayerIndex];
                if (layer?.locked) { setStatus('This layer is locked. Unlock it in Structure before filling.'); return; }
                const cell = cellCoordsForPoint(layer, point, false);
                if (!cell) return;
                selectedLabel = -1; selectedItemBody = -1; selectedButton = null; labelMode = false; itemBodyMode = false;
                const brush = resolvedActiveBrush();
                const count = floodFillLayer(layer, cell.x, cell.y, brush);
                if (count > 0) {
                    updateCanvasSize(); render(); updateOutput(); endHistoryEdit();
                    setStatus(`${brush === ' ' ? 'Cleared' : 'Filled'} ${count} cell${count === 1 ? '' : 's'}.`);
                }
                e.preventDefault(); return;
            }
            if (activeTool === 'eyedropper') {
                const layer = layers[currentLayerIndex];
                const cell = cellCoordsForPoint(layer, point, false);
                if (!cell) return;
                pickCellFromLayer(layer, cell.x, cell.y);
                e.preventDefault(); return;
            }
        });
        canvas.addEventListener('mousemove', (e) => { if(isDrawing && !labelDrag && !itemBodyDrag && (activeTool === 'paint' || activeTool === 'erase')) paint(e); });
        window.addEventListener('mousemove', e => {
            if (rectDrag) {
                const layer = layers[currentLayerIndex];
                if (layer) {
                    const cell = cellCoordsForPoint(layer, canvasPoint(e), true);
                    rectDrag.endX = cell.x;
                    rectDrag.endY = cell.y;
                    rectDrag.hollow = Boolean(e.shiftKey);
                    render();
                }
            }
            if (rulerDrag) {
                const point = canvasPoint(e);
                rulerDrag.end = {
                    x: Math.round(Math.max(canvasOriginX, Math.min(canvasOriginX + canvasLogicalWidth, point.x))),
                    y: Math.round(Math.max(canvasOriginY, Math.min(canvasOriginY + canvasLogicalHeight, point.y)))
                };
                render();
            }
            moveLabelDrag(e); moveItemDrag(e); moveButtonObject(e);
        });
        const finishGesture = () => {
            if (rectDrag) {
                const drag = rectDrag;
                rectDrag = null;
                const layer = layers[currentLayerIndex];
                if (layer && !layer.locked) {
                    const x0 = Math.min(drag.startX, drag.endX), x1 = Math.max(drag.startX, drag.endX);
                    const y0 = Math.min(drag.startY, drag.endY), y1 = Math.max(drag.startY, drag.endY);
                    const cols = x1 - x0 + 1, rows = y1 - y0 + 1;
                    if (drag.brush !== ' ') ensureLayerGridSize(layer, x1 + 1, y1 + 1);
                    let changed = 0;
                    for (let y = y0; y <= y1; y++) {
                        for (let x = x0; x <= x1; x++) {
                            if (drag.hollow && cols > 2 && rows > 2 && x > x0 && x < x1 && y > y0 && y < y1) continue;
                            const cur = layer.grid[y]?.[x] ?? ' ';
                            if (cur !== drag.brush && (drag.brush !== ' ' || (y < layerRows(layer) && x < layerCols(layer)))) {
                                layer.grid[y][x] = drag.brush;
                                changed++;
                            }
                        }
                    }
                    updateCanvasSize(); render();
                    if (changed > 0) {
                        updateOutput(); endHistoryEdit();
                        setStatus(`${drag.hollow ? 'Outlined' : (drag.brush === ' ' ? 'Erased' : 'Filled')} ${cols} × ${rows} (${changed} cell${changed === 1 ? '' : 's'}).`);
                    }
                } else {
                    render();
                }
                return;
            }
            if (rulerDrag) {
                rulerMeasurement = { start: { ...rulerDrag.start }, end: { ...rulerDrag.end }, grid: { ...rulerDrag.grid } };
                const dx = Math.abs(rulerMeasurement.end.x - rulerMeasurement.start.x);
                const dy = Math.abs(rulerMeasurement.end.y - rulerMeasurement.start.y);
                rulerDrag = null;
                updateRulerControls();
                render();
                const unit = $('rulerUnits')?.value === 'cells' ? 'cells' : 'px';
                setStatus(`Ruler measurement complete: ΔX ${unit === 'cells' ? Math.round(dx / rulerMeasurement.grid.cellW * 100) / 100 : dx} ${unit}, ΔY ${unit === 'cells' ? Math.round(dy / rulerMeasurement.grid.cellH * 100) / 100 : dy} ${unit}. Midpoint guides remain visible when you switch tools.`);
                return;
            }
            const changed = isDrawing || labelDrag || itemBodyDrag || buttonMoveDrag;
            if (buttonDrag) return;   // finished by finishButtonDrag()
            isDrawing = false; labelDrag = null; itemBodyDrag = null;
            if (buttonMoveDrag) { buttonMoveDrag = null; recordHistory(); }
            if (changed) { updateCanvasSize(); render(); updateOutput(); }
        };
        window.addEventListener('mouseup', finishGesture);
        window.addEventListener('blur', () => { finishGesture(); endHistoryEdit(); });
        canvas.addEventListener('mouseleave', () => {
            if (!isDrawing) return;
            isDrawing = false; updateCanvasSize(); render(); updateOutput();
        });
    }
