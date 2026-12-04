    const setStatus = message => { $('editorStatus').textContent = message; };
    const boundedInt = (value, min, max, fallback) => Number.isFinite(Number(value)) && value !== ''
        ? Math.max(min, Math.min(max, Math.round(Number(value)))) : fallback;
    const validFont = value => /^[a-z0-9_.-]+:[a-z0-9/._-]+$/.test(value);
    const validBrushChar = value => typeof value === 'string' && /^[A-Za-z0-9!@#%^&*()_+=$?-]$/.test(value) && !'MSms'.includes(value);
    // Item cells may also use Private Use Area glyphs, so a full JEI page (112 icons) fits.
    const validItemChar = value => validBrushChar(value) || (typeof value === 'string' && /^[\uE000-\uF8FF]$/.test(value));

    function kotlinString(value) {
        return '"' + value.replace(/[\\"$\u0000-\u001f\u007f-\u009f\u2028\u2029]/g, c => {
            const escapes = { '\\': '\\\\', '"': '\\"', '$': '\\$', '\n': '\\n', '\r': '\\r', '\t': '\\t' };
            return escapes[c] || '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0');
        }) + '"';
    }
    function kotlinChar(value) { return "'" + value.replace(/\\/g, '\\\\').replace(/'/g, "\\'") + "'"; }
    function decodeKotlin(value) {
        return value.replace(/\\(u[0-9a-fA-F]{4}|[\\"'$nrtb])/g, (_, escape) => {
            if (escape[0] === 'u') return String.fromCharCode(parseInt(escape.slice(1), 16));
            return ({ n: '\n', r: '\r', t: '\t', b: '\b' })[escape] ?? escape;
        });
    }
    function actionButton(label, action, title = label) {
        const button = document.createElement('button');
        button.className = 'del-brush-btn'; button.textContent = label; button.title = title;
        button.onclick = action;
        return button;
    }
    function refresh() { updateCanvasSize(); render(); renderLayerList(); renderItemsList(); renderLabelsList(); renderCustomBrushesList(); renderItemDefs(); renderButtonList(); renderDialogFrame(); updateOutput(); }
    function selectBrush(char) {
        openInsertGroup('insertBrushGroup');
        if (activeTool !== 'rect' && activeTool !== 'fill') {
            activeTool = char === ' ' ? 'erase' : 'paint';
        }
        syncToolButtons();
        creatingTexture = false;
        currentBrushRaw = char;
        selectedLabel = -1; labelMode = false; selectedItemBody = -1; itemBodyMode = false;
        buttonTool = false; selectedButton = null; buttonDrag = null;
        renderLabelsList(); renderItemsList(); render();
        document.querySelectorAll('.brushes .brush-btn').forEach(button => button.classList.toggle('active', button.dataset.brush === char));
        renderCustomBrushesList(); renderItemDefs(); renderButtonList();
        showInspector('component');
    }
    // Asset glyph allocation is deterministic: importing assets in another order never changes a brush's font glyph.
    const AUTO_BRUSH_FONT = 'dialo_gui:editor_brushes';
    const autoBrushGlyph = char => String.fromCharCode(0xe100 + char.charCodeAt(0));
    const validAssetId = id => typeof id === 'string' && id.length <= 180 && /^[a-z0-9_-]+:[a-z0-9_-]+(?:\/[a-z0-9_-]+)*$/.test(id);
    const brushAssetId = b => b.assetId || `editor:legacy/${b.char.charCodeAt(0).toString(16)}`;
    function nextAssetId(filename = 'texture') {
        const stem = String(filename || 'texture').replace(/\.[^.]+$/, '').toLowerCase().replace(/[^a-z0-9_-]+/g, '_').slice(0, 100) || 'texture';
        const base = `editor:${stem}`, used = new Set(customBrushes.map(brushAssetId));
        let id = base;
        for (let n = 2; used.has(id); n++) id = `${base}_${n}`;
        return id;
    }
    const namedBrush = b => b && b.content?.startsWith('data:image/png;base64,') && (!b.font || b.font === AUTO_BRUSH_FONT);
    async function normalizeImageToPng(file) {
        const read = await readImage(file);
        const image = await new Promise((resolve, reject) => {
            const img = new Image(); img.onload = () => resolve(img);
            img.onerror = () => reject(new Error('Cannot decode ' + file.name)); img.src = read.content;
        });
        if (read.width > 8192 || read.height > 8192 || read.width * read.height > 16777216) throw new Error('Image exceeds the 8192px / 16 megapixel limit.');
        const canvas = document.createElement('canvas'); canvas.width = read.width; canvas.height = read.height;
        canvas.getContext('2d').drawImage(image, 0, 0);
        return { content: canvas.toDataURL('image/png'), width: read.width, height: read.height };
    }
    async function importAssetFiles(files) {
        if (!files.length) return;
        const epoch = projectEpoch;
        let added = 0, errors = [];
        for (const file of files) {
            try {
                if (epoch !== projectEpoch) throw new Error('The project changed during import.');
                const image = await normalizeImageToPng(file);
                if (epoch !== projectEpoch) throw new Error('The project changed during import.');
                const char = nextBrushChar();
                if (!char) throw new Error('No free grid tokens remain (maximum 58 custom textures).');
                const brush = { char, assetId:nextAssetId(file.name), type:'texture', content:image.content, filename:file.name,
                    font:AUTO_BRUSH_FONT, glyph:autoBrushGlyph(char), width:image.width, height:image.height, imageObj:null };
                customBrushes.push(brush); loadBrushImage(brush); added++;
            } catch (e) { errors.push(file.name + ': ' + e.message); }
        }
        refresh();
        setStatus(`Imported ${added} image(s).` + (errors.length ? ' Skipped: ' + errors.join('; ') : ' Select a thumbnail to paint.'));
    }
    function assetPackFiles() {
        const files = [], providers = [], assets = [], ids = new Set();
        for (const b of customBrushes) {
            if (b.type !== 'texture' || !b.content) continue;
            if (!b.content.startsWith('data:image/png;base64,')) throw new Error('Brush ' + b.char + ' must be a PNG. Re-import it using Import images.');
            const binary = atob(b.content.split(',')[1]);
            const id = brushAssetId(b);
            if (!validAssetId(id) || ids.has(id)) throw new Error('Invalid or duplicate asset ID: ' + id);
            ids.add(id);
            // Legacy font files remain for old .dialog readers. The runtime registry uses
            // this ID/path mapping and allocates its own glyphs, independent of paint tokens.
            const file = `assets/${id.split(':')[0]}/textures/ui/${id.split(':')[1]}.png`;
            files.push([file, Uint8Array.from(binary, c => c.charCodeAt(0))]);
            assets.push({id, file, kind:'texture', width:b.width || 18, height:b.height || 18, ascent:Math.min(8,b.height || 18)});
            files.push([`assets/dialo_gui/textures/editor_brushes/brush_${b.char.charCodeAt(0).toString(16)}.png`, Uint8Array.from(binary, c => c.charCodeAt(0))]);
            const h = b.height || 18;
            providers.push({type:'bitmap', file:`dialo_gui:editor_brushes/brush_${b.char.charCodeAt(0).toString(16)}.png`, height:h,
                ascent:Math.min(8,h), chars:[b.font === AUTO_BRUSH_FONT && b.glyph ? b.glyph : autoBrushGlyph(b.char)]});
        }
        files.push(['assets/dialo_gui/font/editor_brushes.json', JSON.stringify({providers}, null, 2)]);
        files.push(['dialogui-assets.json', JSON.stringify({version:1, assets}, null, 2)]);
        return files;
    }
    function sliceTextureBrush(b, columns, rows) {
        if (!b?.imageObj || !Number.isInteger(columns) || !Number.isInteger(rows) || columns < 1 || rows < 1 || columns * rows > 58)
            throw new Error('Select a loaded texture and choose 1–58 slices.');
        const source = b.imageObj, sw = source.naturalWidth || source.width, sh = source.naturalHeight || source.height;
        if (sw % columns || sh % rows || (b.width || sw) % columns || (b.height || sh) % rows)
            throw new Error('Rows and columns must divide both the image and its display dimensions evenly.');
        const used = new Set([...customBrushes.map(b => b.char), ...itemDefs.map(d => d.char)]);
        layers.forEach(l => l.grid.flat().forEach(c => used.add(c)));
        const tokens = [...'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'].filter(c => validBrushChar(c) && !used.has(c));
        if (tokens.length < columns * rows) throw new Error('Not enough free paint tokens for these slices.');
        const ids = new Set(customBrushes.map(brushAssetId)), slices = [];
        for (let y = 0; y < rows; y++) for (let x = 0; x < columns; x++) {
            const assetId = `${brushAssetId(b)}/sprite_${y}_${x}`;
            if (!validAssetId(assetId) || ids.has(assetId)) throw new Error('Slices with these asset IDs already exist.');
            const canvas = document.createElement('canvas'); canvas.width = sw / columns; canvas.height = sh / rows;
            canvas.getContext('2d').drawImage(source, x * canvas.width, y * canvas.height, canvas.width, canvas.height, 0, 0, canvas.width, canvas.height);
            const char = tokens[slices.length];
            slices.push({char, assetId, type:'texture', content:canvas.toDataURL('image/png'), filename:assetId,
                width:(b.width || sw)/columns, height:(b.height || sh)/rows, font:AUTO_BRUSH_FONT, glyph:autoBrushGlyph(char), imageObj:null});
        }
        customBrushes.push(...slices); slices.forEach(loadBrushImage); refresh();
        setStatus(`Created ${slices.length} sprite thumbnails. Select a thumbnail to paint it.`);
    }
    function nextBrushChar() {
        const used = new Set([...customBrushes.map(b => b.char), ...itemDefs.map(d => d.char)]);
        layers.forEach(l => l.grid.flat().forEach(c => used.add(c)));
        return [...'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'].find(c => validBrushChar(c) && !used.has(c));
    }

    function resetBrushForm() {
        editingBrush = null;
        $('newBrushChar').disabled = false; $('newBrushChar').value = nextBrushChar() || '';
        $('brushAssetId').value = ''; $('brushAssetId').disabled = false;
        $('newBrushFile').value = ''; $('brushWidth').value = ''; $('brushHeight').value = ''; $('brushFont').value = ''; $('brushGlyph').value = '';
        $('addCustomBrushBtn').textContent = '+ Add Brush'; $('cancelBrushBtn').hidden = true;
        if ($('editBrushPixelsBtn')) $('editBrushPixelsBtn').hidden = true;
    }
    function editBrush(b) {
        editingBrush = b.char;
        $('brushAssetId').value = brushAssetId(b); $('brushAssetId').disabled = true;
        $('newBrushChar').value = b.char; $('newBrushChar').disabled = true;
        $('newBrushFile').value = ''; $('brushWidth').value = b.width ?? ''; $('brushHeight').value = b.height ?? '';
        $('brushFont').value = b.font || ''; $('brushGlyph').value = b.glyph || '';
        $('addCustomBrushBtn').textContent = 'Save Brush'; $('cancelBrushBtn').hidden = false;
        if ($('editBrushPixelsBtn')) $('editBrushPixelsBtn').hidden = b.type !== 'texture';
        selectBrush(b.char);
    }
    function parseGlyph(value) {
        const match = value.match(/^(?:U\+|\\u)([0-9a-f]{4,6})$/i);
        const code = match ? parseInt(match[1], 16) : value.codePointAt(0);
        if (!Number.isInteger(code) || code > 0x10ffff || (code >= 0xd800 && code <= 0xdfff)) return '';
        const glyph = String.fromCodePoint(code);
        return (match || [...value].length === 1) && !/\s|[\u0000-\u001f\u007f]/u.test(glyph) ? glyph : '';
    }
    async function readImage(file) {
        if (!file || !file.type.startsWith('image/')) throw new Error('Choose an image file.');
        if (file.size > 10 * 1024 * 1024) throw new Error('Choose an image smaller than 10 MB.');
        const source = await new Promise((resolve, reject) => {
            const reader = new FileReader(); reader.onload = () => resolve(reader.result);
            reader.onerror = () => reject(new Error('Could not read image.'));
            reader.readAsDataURL(file);
        });
        const dimensions = await new Promise((resolve, reject) => {
            const image = new Image(); image.onload = () => resolve({ width: image.naturalWidth, height: image.naturalHeight });
            image.onerror = () => reject(new Error('The selected image could not be decoded.'));
            image.src = source;
        });
        return { content: source, ...dimensions };
    }

    const validTextureSize = value => Number.isInteger(value) && value >= 1 && value <= 8192;
    function textureSize(brush, layer) {
        // Image layers are standalone artwork: Tile W/H on the layer must scale the image,
        // rather than being shadowed by the brush's original pixel dimensions.
        if (layer?.image) return { width: layer.renderW, height: layer.renderH };
        // On ordinary layers, preserve each texture brush's own configured dimensions.
        return { width: brush?.width ?? layer.renderW, height: brush?.height ?? layer.renderH };
    }
    // Keep connected tiles together for autotiling, then draw custom textures above them.
    // Runs preserve the overlap order among differently sized textures.
    function drawLayers() {
        const result = [];
        for (const [sourceLayerIndex, layer] of layers.entries()) {
            if (!layer.visible) continue;
            const base = { ...layer, sourceLayerIndex, grid: layer.grid.map(row => row.map(c => isCellBrush(c) ? ' ' : c)) };
            if (base.grid.some(row => row.some(c => c !== ' '))) result.push(base);
            let run = null;
            layer.grid.forEach((row, y) => row.forEach((char, x) => {
                const brush = findCellBrush(char);
                if (!brush) return;
                const size = textureSize(brush, layer);
                if (!run || run.renderW !== size.width || run.renderH !== size.height) {
                    run = { ...layer, sourceLayerIndex, renderW: size.width, renderH: size.height, grid: createEmptyGrid(layerCols(layer), layerRows(layer)) };
                    result.push(run);
                }
                run.grid[y][x] = char;
            }));
        }
        return result;
    }

    // BEGIN MINECRAFT DEFAULT FONT
    // Extracted from minecraft-26.3-client.jar; original glyph artwork by Mojang.
    // Entries: [cursor advance, top relative to ASCII, pixel row bitmasks].
    // Regenerate/check with tools/extract_minecraft_font.py and a local client JAR.
