// Run with: node --test tests/editor/GridEditor.test.cjs
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const html = fs.readFileSync(__dirname + '/../../tools/GridEditor.html', 'utf8');
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
const modularScripts = [...fs.readFileSync(__dirname + '/../../editor/index.html', 'utf8').matchAll(/<script src="(js\/[^"]+)"><\/script>/g)].map(m => __dirname + '/../../editor/' + m[1]);

function editor(options = {}) {
    const elements = new Map();
    const created = [];
    class Element {
        constructor() {
            this.value = ''; this.style = { setProperty(name, value) { this[name] = value; } }; this.dataset = {}; this.files = [];
            this.children = []; this.events = {};
            const classes = new Set();
            this.classList = { add: (...names) => names.forEach(n => classes.add(n)), remove: (...names) => names.forEach(n => classes.delete(n)),
                contains: name => classes.has(name), toggle(name, force) { const on = force ?? !classes.has(name); if (on) classes.add(name); else classes.delete(name); return on; } };
            this.clientLeft = this.clientTop = 1;
            this.clientWidth = 162; this.clientHeight = 108;
        }
        setAttribute(name, value) {
            this.attributes ??= {};
            this.attributes[name] = String(value);
            if (name === 'id') elements.set(String(value), this);
            if (['id', 'value', 'width', 'height', 'type'].includes(name)) this[name] = value;
            if (name.startsWith('data-')) this.dataset[name.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase())] = String(value);
        }
        getAttribute(name) { return this.attributes?.[name] ?? null; }
        removeAttribute(name) { if (this.attributes) delete this.attributes[name]; }
        querySelector(selector) { this.queries ??= new Map(); if (!this.queries.has(selector)) this.queries.set(selector, new Element()); return this.queries.get(selector); }
        querySelectorAll() { return []; }
        contains(node) { return this === node || this.children.some(child => child?.contains?.(node)); }
        closest() { return null; }
        before(...nodes) { this.parentElement?.append(...nodes); }
        after(...nodes) { this.parentElement?.append(...nodes); }
        remove() { if (this.parentElement) this.parentElement.children = this.parentElement.children.filter(child => child !== this); }
        replaceWith(...nodes) { this.before(...nodes); this.remove(); }
        showModal() { this.open = true; }
        close() { this.open = false; this.events.close?.(); }
        insertBefore(node, reference) { const index = this.children.indexOf(reference); this.children.splice(index < 0 ? this.children.length : index, 0, node); node.parentElement = this; }
        append(...children) { this.children.push(...children); children.forEach(child => { if (child instanceof Element) child.parentElement = this; }); }
        appendChild(child) { this.append(child); }
        replaceChildren(...children) { this.children = children; }
        addEventListener(name, fn) {
            // Keep every listener (the editor registers several window mouseup/mousemove/blur handlers).
            const listeners = (this.listeners ??= {})[name] ??= [];
            listeners.push(fn);
            this.events[name] = (...args) => { let result; for (const listener of [...listeners]) result = listener(...args); return result; };
        }
        focus() { this.focused = true; }
        click() { this.clicked = true; }
        getContext() {
            if (this.context) return this.context;
            const canvas = this;
            const pixels = () => {
                if (!canvas.pixels || canvas.pixels.length !== canvas.width * canvas.height * 4) canvas.pixels = new Uint8ClampedArray(canvas.width * canvas.height * 4);
                return canvas.pixels;
            };
            const methods = {
                fillRect(x, y, w, h) {
                    const data = pixels();
                    for (let yy = Math.max(0, y); yy < Math.min(canvas.height, y + h); yy++)
                        for (let xx = Math.max(0, x); xx < Math.min(canvas.width, x + w); xx++) data[(yy * canvas.width + xx) * 4 + 3] = 255;
                },
                stroke() { canvas.gridStrokes = (canvas.gridStrokes || 0) + 1; },
                strokeRect() { canvas.selectionStrokes = (canvas.selectionStrokes || 0) + 1; },
                drawImage(source, ...coordinates) {
                    const [x, y, w = source.width, h = source.height] = coordinates.length === 8 ? coordinates.slice(4) : coordinates;
                    (canvas.drawCalls ??= []).push({ source, x, y, w, h, alpha: canvas.context.globalAlpha ?? 1, smoothing: canvas.context.imageSmoothingEnabled });
                    if (!source.pixels) return;
                    const data = pixels();
                    for (let yy = 0; yy < h && y + yy < canvas.height; yy++) for (let xx = 0; xx < w && x + xx < canvas.width; xx++) {
                        const alpha = source.pixels[(Math.floor(yy * source.height / h) * source.width + Math.floor(xx * source.width / w)) * 4 + 3];
                        if (alpha) data[((y + yy) * canvas.width + x + xx) * 4 + 3] = alpha;
                    }
                },
                getImageData() { return { data: pixels() }; },
                measureText(text) { return { width: String(text).length * 6 }; }
            };
            return this.context = new Proxy(methods, { get: (obj, key) => key in obj ? obj[key] : (() => {}), set: (obj, key, value) => (obj[key] = value, true) });
        }
        toDataURL() { return 'data:image/png;base64,iVBORw0KGgo='; }
        getBoundingClientRect() { return { left: 0, top: 0 }; }
    }
    for (const match of html.matchAll(/id="([^"]+)"/g)) elements.set(match[1], new Element());
    elements.get('gridCanvas').parentElement = new Element();
    elements.get('autotileToggle').checked = true;
    const window = new Element();
    window.indexedDB = options.indexedDB;
    window.location = { pathname: '/tools/GridEditor.html' };
    const documentEvents = {};
    const documentSelectors = new Element();
    const context = vm.createContext({
        document: {
            body: new Element(), documentElement: new Element(),
            getElementById(id) { return elements.get(id) || null; },
            querySelector: selector => selector.startsWith('#') ? elements.get(selector.slice(1)) || null : documentSelectors.querySelector(selector),
            querySelectorAll: () => [], createElement: tag => { const element = new Element(); element.tagName = tag.toUpperCase(); created.push(element); return element; },
            addEventListener(name, fn) { documentEvents[name] = fn; }
        }, window, console, setTimeout: options.setTimeout || setTimeout, clearTimeout: options.clearTimeout || clearTimeout, URL, Blob, TextEncoder, atob,
        Image: class {
            set src(value) {
                this.source = value;
                const size = value.match(/base64,(\d+)x(\d+),/);
                this.naturalWidth = size ? Number(size[1]) : 18;
                this.naturalHeight = size ? Number(size[2]) : 18;
                if (this.onload) queueMicrotask(() => this.onload?.());
            }
        },
        FileReader: class {
            readAsDataURL(file) { setTimeout(() => { this.result = `data:image/png;base64,${file.width || 18}x${file.height || 18},${file.name}`; this.onload(); }, file.delay || 0); }
        },
        navigator: { clipboard: { writeText: async () => {} } },
        alert(message) { throw Error(message); }
    });
    if (process.env.DIALOGUI_EDITOR_SOURCE === 'modular') {
        for (const path of modularScripts) vm.runInContext(fs.readFileSync(path, 'utf8'), context, { filename: path });
    } else vm.runInContext(script, context);
    // Initialization normally waits for the two embedded atlas images.
    vm.runInContext('imgMain.onload = imgSub.onload = null; init()', context);
    // init() auto-fits the canvas to the viewport; pin the 200% zoom the geometry assertions are written against.
    if (!options.autoFit) vm.runInContext("$('zoomSelect').value = '2'; $('zoomSelect').onchange({ target: $('zoomSelect') })", context);
    // Projects are multi-screen (version 3); tests inspect the active screen's grid data.
    vm.runInContext('function screenOf(project) { return project.screens[project.active].data; }', context);
    return { run: code => vm.runInContext(code, context), elements, window, documentEvents, created };
}
/** Active screen data of a saved (version 3) project JSON string. */
function savedScreen(json) {
    const project = JSON.parse(json);
    return project.screens[project.active].data;
}

// Shared with the JVM importer tests: capture actual editor draw-layer geometry.
function importedJeiGeometry(e) {
    const project = JSON.parse(fs.readFileSync(__dirname + '/../../examples/editor/inventory_jei_live_source.json', 'utf8'));
    e.run(`loadProject(${JSON.stringify(project)})`);
    return JSON.parse(e.run(`JSON.stringify(drawLayers().map(layer => ({
        name: layer.name,
        cells: layer.grid.flatMap((row, y) => row.flatMap((char, x) => char === ' ' ? [] : [[
            layer.offsetX + x * layer.cellW + (layer.cellW - layer.renderW) / 2,
            layer.offsetY + y * layer.cellH + (layer.cellH - layer.renderH) / 2,
            layer.renderW, layer.renderH
        ]]))
    })))`));
}

test('uploaded Inventory + JEI geometry matches the shared runtime fixture', () => {
    const expected = JSON.parse(fs.readFileSync(__dirname + '/../fixtures/inventory_jei_geometry.json', 'utf8'));
    assert.deepEqual(importedJeiGeometry(editor()), expected);
});

test('uploaded labels match the shared runtime positions and native font advances', () => {
    const e = editor();
    importedJeiGeometry(e);
    const actual = JSON.parse(e.run(`JSON.stringify(labels.map(l => ({
        text: l.text, x: l.x + labelLayout(l).placed[0].x, y: l.y,
        width: labelLayout(l).placed.reduce((sum, p) => sum + p.g.advance, 0)
    })))`));
    const expected = JSON.parse(fs.readFileSync(__dirname + '/../fixtures/inventory_jei_labels.json', 'utf8'));
    assert.deepEqual(actual, expected);
});

test('JEI catalog embeds every bundled native image without remote assets', () => {
    const e = editor();
    const root = __dirname + '/../../src/main/resources/io/terslenk/dialoGui/item-assets/26.3/';
    const catalog = JSON.parse(fs.readFileSync(root + 'catalog.json', 'utf8'));
    const embedded = JSON.parse(e.run('JSON.stringify(BUNDLED_ITEM_ICONS)'));
    assert.equal(embedded.order.length, 1657);
    assert.equal(new Set(embedded.order).size, 1657);
    assert.deepEqual([...embedded.order].sort(), Object.keys(catalog.icons).sort());
    assert.deepEqual(embedded.order, JSON.parse(fs.readFileSync(root + 'editor-order.json', 'utf8')).items);
    assert.equal(embedded.order[0], 'minecraft:oak_log');
    for (const [id, icon] of Object.entries(catalog.icons)) {
        const [atlas, x, y] = embedded.icons[id];
        assert.deepEqual([x, y], [icon.x, icon.y]);
        assert.equal(embedded.atlases[atlas], 'data:image/png;base64,' + fs.readFileSync(root + icon.atlas).toString('base64'));
    }
});

test('JEI paging keeps creative order, clamps bounds and uses all search terms', () => {
    const e = editor();
    assert.equal(e.run('jeiPage().pages'), 15);
    assert.equal(e.run('jeiPage().items.length'), 112);
    assert.equal(e.run('jeiPage("", -20).page'), 0);
    assert.equal(e.run('jeiPage("", 1000).page'), 14);
    assert.equal(e.run('jeiPage("", 14).items.length'), 89);
    assert.equal(e.run('jeiPage("diamond sword").items.join()'), 'minecraft:diamond_sword');
    assert.equal(e.run('jeiPage("OAK DOOR").items.join()'), 'minecraft:oak_door,minecraft:oak_trapdoor,minecraft:dark_oak_door,minecraft:dark_oak_trapdoor,minecraft:pale_oak_door,minecraft:pale_oak_trapdoor');
    assert.equal(e.run('jeiPage("zzzzzzzzz").total'), 0);
    assert.equal(e.run('jeiPage("zzzzzzzzz").pages'), 1);
    assert.equal(e.run('JSON.stringify(Array.from({length:15}, (_, i) => jeiPage("", i).items).flat()) === JSON.stringify(BUNDLED_ITEM_ICONS.order)'), true);
});

test('JEI preset matches current library geometry instead of the old barrier layout', () => {
    const e = editor();
    const project = JSON.parse(e.run('JSON.stringify(makeJeiProject())'));
    assert.equal(project.itemDefs.length, 112);
    const [header, panel, footer, items] = project.layers;
    assert.deepEqual([header.offsetX, header.offsetY, header.cellH, header.buttons[0].h], [464, 0, 20, 1]);
    assert.deepEqual([panel.offsetY, footer.offsetY, items.offsetX, items.offsetY, items.cellH, items.renderH], [20, 280, 472, 24, 18, 16]);
    assert.equal(items.grid[0].filter(c => c !== ' ').length, 8);
    assert.equal(items.grid[13].filter(c => c !== ' ').length, 8);
    assert.equal(items.grid[14].filter(c => c !== ' ').length, 0);
    assert.equal(header.buttons[0].state, 'disabled');
    assert.equal(header.buttons[1].state, 'normal');
    assert.equal(project.labels[1].text, '1/15');
    assert.equal(project.itemDefs[0].itemId, 'minecraft:oak_log');
});

test('JEI preview arrows, clearing and empty results update the live page', () => {
    const e = editor();
    e.run('loadScreen(makeJeiProject())');
    assert.equal(e.run('previewMode'), true);
    assert.equal(e.run('actionAt({x:470,y:10})'), undefined);
    e.run('previewSubmit(actionAt({x:610,y:10}), false)');
    assert.equal(e.run('jeiState.page'), 1);
    assert.equal(e.run('labels[1].text'), '2/15');
    assert.equal(e.run('itemDefs[0].itemId === BUNDLED_ITEM_ICONS.order[112]'), true);
    e.run('previewSubmit(actionAt({x:470,y:10}), false)');
    assert.equal(e.run('jeiState.page'), 0);
    assert.equal(e.run('actionAt({x:610,y:40})'), undefined); // panel below Next is not clickable
    e.run('applyJeiPage("zzzzzzzzz", 0)');
    assert.equal(e.run('itemDefs.length'), 0);
    assert.equal(e.run('labels.some(l => l.text === "No matching items")'), true);
    e.run('previewSubmit(actionAt({x:615,y:290}), false)');
    assert.equal(e.run('jeiState.query'), '');
    assert.equal(e.run('itemDefs.length'), 112);
});

test('JEI full export delegates to the library and Edit creates a static snapshot', () => {
    const e = editor();
    e.run('loadScreen(makeJeiProject("diamond sword"))');
    const code = e.run('generateDsl().text');
    assert.match(code, /io\.terslenk\.dialoGui\.layout\.WidgetFonts\(8\)/);
    assert.match(code, /io\.terslenk\.dialoGui\.demo\.JeiDemoDialog\(/);
    assert.match(code, /\.prepareResources\(\)/);
    assert.match(code, /\.build\("diamond sword", 0\)/);
    assert.match(code, /allItemIds\(\)\.filter \{ icons\.icon\(it\) != null \}/);
    assert.doesNotMatch(code, /editorClick|handleAction/);
    e.run('setPreviewMode(false)');
    assert.equal(e.run('jeiState'), null);
    assert.match(e.run('generateDsl().text'), /\.buildDialog\(/);
    assert.equal(e.run('itemDefs[0].itemId'), 'minecraft:diamond_sword');
});

test('JEI live page survives project save/load and multiple-screen exports', () => {
    const e = editor();
    e.run('loadScreen(makeJeiProject("", 4)); const savedJei = JSON.stringify(projectData()); loadProject(JSON.parse(savedJei))');
    assert.equal(e.run('jeiState.page'), 4);
    assert.equal(e.run('labels[1].text'), '5/15');
    assert.match(e.run('generateAllDsl()'), /JeiDemoDialog/);
    assert.doesNotMatch(e.run('generateAllDsl()'), /^val dialog = /m);
});

test('JEI native drawing selects the bundled atlas cell and preserves square padding', async () => {
    const e = editor();
    assert.equal(e.run('drawNativeItem(ctx, "nova:unknown", 0, 0, 16, 16)'), false);
    e.run('drawNativeItem(ctx, "minecraft:oak_door", 0, 0, 16, 16)');
    await Promise.resolve();
    assert.equal(e.run('drawNativeItem(ctx, "minecraft:oak_door", 0, 0, 32, 16)'), true);
    const draw = e.elements.get('gridCanvas').drawCalls.at(-1);
    assert.deepEqual([draw.x, draw.y, draw.w, draw.h, draw.smoothing], [8, 0, 16, 16, false]);
    assert.match(draw.source.source, /^data:image\/png;base64,/);
});

// The mock atlas image callbacks can be disabled before their microtasks execute.
// A transaction-level IndexedDB double: writes become durable only on completion,
// and an abort leaves the previous record intact. Held writes exercise real races.
function localDatabase(initialRecord) {
    const state = { record: initialRecord, writes: [], pending: [], hold: false, failWrite: null, failRead: null, holdOpen: false, opens: [], created: false };
    state.indexedDB = {
        open() {
            const request = {};
            const db = {
                objectStoreNames: { contains: () => state.created },
                createObjectStore() { state.created = true; },
                close() { db.closed = true; },
                transaction(_, mode) {
                    if (db.closed) throw Error('Database closed');
                    const transaction = {};
                    transaction.objectStore = () => ({
                        get(key) {
                            const result = {};
                            queueMicrotask(() => {
                                if (state.failRead) { transaction.error = state.failRead; transaction.onabort?.(); return; }
                                state.lastKey = key;
                                result.result = structuredClone(state.record);
                                result.onsuccess?.(); transaction.oncomplete?.();
                            });
                            return result;
                        },
                        put(record, key) {
                            const result = {}, copy = structuredClone(record);
                            const complete = () => {
                                if (state.failWrite) { transaction.error = state.failWrite; transaction.onabort?.(); return; }
                                state.record = copy; state.writes.push(copy); state.lastKey = key;
                                result.result = key; result.onsuccess?.(); transaction.oncomplete?.();
                            };
                            if (state.hold) state.pending.push(complete); else queueMicrotask(complete);
                            return result;
                        }
                    });
                    return transaction;
                }
            };
            const completeOpen = () => {
                request.result = db;
                if (!state.created) request.onupgradeneeded?.();
                request.onsuccess?.();
            };
            if (state.holdOpen) state.opens.push(completeOpen); else queueMicrotask(completeOpen);
            return request;
        }
    };
    return state;
}
function manualTimers() {
    let next = 1;
    const tasks = new Map();
    return {
        tasks,
        setTimeout(fn, delay) { const id = next++; tasks.set(id, { fn, delay }); return id; },
        clearTimeout(id) { tasks.delete(id); },
        fire(delay) {
            for (const [id, task] of [...tasks]) if (task.delay === delay) { tasks.delete(id); task.fn(); }
        }
    };
}
async function savingEditor(db, timers = manualTimers()) {
    const e = editor({ indexedDB: db.indexedDB, ...timers });
    await e.run('autosave.startup');
    return { ...e, timers };
}

test('autosave debounces edits and saves only after the transaction completes', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    assert.equal(db.writes.length, 0); // Never overwrite recovery with the initial blank canvas.
    assert.equal(e.elements.get('autosaveStatus').textContent, 'Autosave ready');
    e.elements.get('addLabelBtn').onclick();
    for (const value of ['C', 'Ch', 'Chest']) {
        e.elements.get('labelText').value = value; e.elements.get('labelText').events.input();
    }
    assert.equal(e.timers.tasks.size, 1);
    assert.equal(db.writes.length, 0);
    db.hold = true;
    e.timers.fire(700);
    assert.equal(e.elements.get('autosaveStatus').textContent, 'Saving…');
    assert.equal(db.record, undefined);
    const saving = e.run('autosave.writing');
    db.pending.shift()(); await saving;
    assert.equal(db.writes.length, 1);
    assert.equal(savedScreen(db.record.project).labels[0].text, 'Chest');
    assert.equal(db.lastKey, '/tools/GridEditor.html');
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'saved');
    e.elements.get('previewModeBtn').onclick(); e.run('updateOutput()');
    await e.run('flushAutosave()');
    assert.equal(db.writes.length, 1);
});

test('startup offers recovery, preserves an opened project, and recovery is undoable', async () => {
    const db = localDatabase(), first = await savingEditor(db);
    first.elements.get('addLabelBtn').onclick();
    await first.run('flushAutosave()');
    const stored = db.record.project;
    db.holdOpen = true;
    const e = editor({ indexedDB: db.indexedDB, ...manualTimers() });
    e.run("const opened = JSON.parse(JSON.stringify(projectData())); screenOf(opened).layers[0].name = 'Opened JSON'; loadProject(opened)");
    db.opens.shift()(); await e.run('autosave.startup');
    assert.equal(e.elements.get('recoveryBanner').hidden, false);
    assert.equal(e.run('layers[0].name'), 'Opened JSON');
    assert.equal(e.run('labels.length'), 0);
    await e.run('flushAutosave()');
    assert.equal(db.record.project, stored);
    e.elements.get('restoreSessionBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Crafting');
    assert.equal(e.elements.get('recoveryBanner').hidden, true);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('layers[0].name'), 'Opened JSON');
    await e.run('flushAutosave()');
    assert.equal(savedScreen(db.record.project).layers[0].name, 'Opened JSON');
});

test('keeping the current blank project explicitly replaces a saved session', async () => {
    const db = localDatabase(), first = await savingEditor(db);
    first.elements.get('addLabelBtn').onclick(); await first.run('flushAutosave()');
    const e = await savingEditor(db);
    assert.equal(e.run('autosave.paused'), true);
    e.elements.get('keepCurrentSessionBtn').onclick();
    await e.run('flushAutosave()');
    assert.equal(savedScreen(db.record.project).labels.length, 0);
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'saved');
});

test('an undo during an in-flight save is persisted after the older transaction', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    e.elements.get('addLabelBtn').onclick(); await e.run('flushAutosave()');
    e.elements.get('labelText').value = 'New text'; e.elements.get('labelText').events.input();
    db.hold = true;
    const saving = e.run('flushAutosave()');
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Crafting');
    assert.equal(e.elements.get('autosaveStatus').textContent, 'Saving…');
    db.hold = false; db.pending.shift()();
    await saving;
    assert.equal(savedScreen(db.record.project).labels[0].text, 'Crafting');
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'saved');
});

test('a quota abort preserves the last save and Retry saves the latest design', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    e.elements.get('addLabelBtn').onclick(); await e.run('flushAutosave()');
    const original = db.record.project;
    db.failWrite = { name: 'QuotaExceededError', message: 'No space left' };
    e.elements.get('deleteLabelBtn').onclick(); await e.run('flushAutosave()');
    assert.equal(db.record.project, original);
    assert.equal(e.run('labels.length'), 0);
    assert.match(e.elements.get('autosaveStatus').textContent, /Storage full/);
    assert.equal(e.elements.get('retryAutosaveBtn').hidden, false);
    db.failWrite = null;
    await e.elements.get('retryAutosaveBtn').onclick();
    assert.equal(savedScreen(db.record.project).labels.length, 0);
    assert.equal(e.elements.get('retryAutosaveBtn').hidden, true);
});

test('unreadable saved data is not applied or overwritten without a choice', async () => {
    for (const project of ['{broken', JSON.stringify({ version: 2, layers: [] })]) {
        const record = { version: 1, savedAt: new Date().toISOString(), project };
        const db = localDatabase(record), e = await savingEditor(db);
        assert.equal(e.elements.get('restoreSessionBtn').disabled, true);
        e.elements.get('addLabelBtn').onclick();
        await e.run('flushAutosave()');
        assert.deepEqual(db.record, record);
        e.run('let recoveryDownload; downloadFile = bytes => { recoveryDownload = bytes; }');
        e.elements.get('downloadRecoveryBtn').onclick();
        assert.equal(e.run('recoveryDownload'), project);
        e.elements.get('keepCurrentSessionBtn').onclick(); await e.run('flushAutosave()');
        assert.equal(savedScreen(db.record.project).labels.length, 1);
    }
});

test('unavailable storage and read failures leave editing usable and can reconnect', async () => {
    const e = editor(); await e.run('autosave.startup');
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'error');
    e.elements.get('addLabelBtn').onclick();
    assert.equal(e.run('labels.length'), 1);
    const db = localDatabase(); db.failRead = Error('Read failed');
    e.window.indexedDB = db.indexedDB;
    await e.elements.get('retryAutosaveBtn').onclick();
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'error');
    db.failRead = null;
    await e.elements.get('retryAutosaveBtn').onclick();
    await e.run('flushAutosave()');
    assert.equal(savedScreen(db.record.project).labels.length, 1);
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'saved');
});

test('a stalled storage open times out and a late connection cannot erase current work', async () => {
    const db = localDatabase(); db.holdOpen = true;
    const timers = manualTimers(), e = editor({ indexedDB: db.indexedDB, ...timers });
    e.elements.get('addLabelBtn').onclick();
    timers.fire(5000); await e.run('autosave.startup');
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'error');
    db.opens.shift()();
    assert.equal(e.run('autosave.ready'), false);
    assert.equal(e.run('labels.length'), 1);
    assert.equal(db.writes.length, 0);
    db.holdOpen = false;
    await e.elements.get('retryAutosaveBtn').onclick();
    await e.run('flushAutosave()');
    assert.equal(savedScreen(db.record.project).labels.length, 1);
});

test('storage version changes close the old connection and allow safe reconnection', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    e.elements.get('addLabelBtn').onclick();
    e.run('autosave.db.onversionchange()');
    assert.equal(e.run('autosave.ready'), false);
    assert.equal(e.elements.get('autosaveStatus').dataset.state, 'error');
    await e.run('flushAutosave()');
    assert.equal(db.writes.length, 0);
    await e.elements.get('retryAutosaveBtn').onclick(); await e.run('flushAutosave()');
    assert.equal(savedScreen(db.record.project).labels.length, 1);
});

test('large embedded texture previews survive autosave and recovery', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    // Exceeds the size usually appropriate for string-based localStorage backups.
    e.run("addBrushObj('T', 'texture', 'data:image/png;base64,' + 'A'.repeat(6 * 1024 * 1024), 'large.png', 'example:icons', '\\ue000', {width: 18, height: 18})");
    await e.run('flushAutosave()');
    const restored = await savingEditor(db);
    restored.elements.get('restoreSessionBtn').onclick();
    assert.equal(restored.run('customBrushes[0].content.length'), 6 * 1024 * 1024 + 'data:image/png;base64,'.length);
    assert.equal(restored.run('customBrushes[0].glyph'), '\ue000');
    assert.equal(restored.elements.get('autosaveStatus').dataset.state, 'saved');
});

test('backgrounding flushes edits and leaving warns only while there are unsaved changes', async () => {
    const db = localDatabase(), e = await savingEditor(db);
    let warned = false;
    const event = { preventDefault() { warned = true; } };
    e.window.events.beforeunload(event);
    assert.equal(warned, false);
    e.elements.get('addLabelBtn').onclick(); db.hold = true;
    e.run("document.visibilityState = 'hidden'"); e.documentEvents.visibilitychange();
    assert.equal(db.pending.length, 1);
    e.window.events.beforeunload(event); assert.equal(warned, true);
    const saving = e.run('autosave.writing'); db.pending.shift()(); await saving;
    warned = false; e.window.events.beforeunload(event);
    assert.equal(warned, false);
});

test('a complete paint stroke is one undo step and redo restores every cell', () => {
    const e = editor(), canvas = e.elements.get('gridCanvas');
    const paint = (x, y) => ({ button: 0, clientX: x + 1, clientY: y + 1 });
    canvas.events.mousedown(paint(9, 9));
    canvas.events.mousemove(paint(27, 9));
    canvas.events.mousemove(paint(45, 9));
    assert.equal(e.run('editHistory.entries.length'), 1);
    e.window.events.mouseup();
    assert.equal(e.run('editHistory.entries.length'), 2);
    const painted = e.run('JSON.stringify(projectData())');
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('layers[0].grid.flat().every(c => c === " ")'), true);
    assert.equal(e.elements.get('undoBtn').disabled, true);
    assert.equal(e.elements.get('redoBtn').disabled, false);
    e.elements.get('redoBtn').onclick();
    assert.equal(e.run('JSON.stringify(projectData())'), painted);
    canvas.events.mousedown(paint(9, 27));
    canvas.events.mouseleave();
    assert.equal(e.run('editHistory.entries.length'), 3);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('JSON.stringify(projectData())'), painted);
});

test('label typing and dragging each form one undoable action', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    for (const value of ['C', 'Ch', 'Chest']) {
        e.elements.get('labelText').value = value;
        e.elements.get('labelText').events.input();
    }
    assert.equal(e.run('editHistory.entries.length'), 3);
    e.elements.get('labelText').events.blur();
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Crafting');
    e.elements.get('redoBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Chest');
    const event = (x, y) => ({ button: 0, clientX: x + 1, clientY: y + 1, preventDefault() {} });
    e.elements.get('gridCanvas').events.mousedown(event(10, 10));
    e.window.events.mousemove(event(20, 20));
    e.window.events.mousemove(event(30, 30));
    assert.equal(e.run('editHistory.entries.length'), 3);
    e.window.events.blur();
    assert.equal(e.run('editHistory.entries.length'), 4);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('labels[0].x'), 8);
    assert.equal(e.run('labels[0].y'), 8);
    e.elements.get('redoBtn').onclick();
    assert.equal(e.run('labels[0].x'), 28);
});

test('history preserves native field undo and branches only after an actual project edit', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    let prevented = false;
    const event = { key: 'z', ctrlKey: true, target: { tagName: 'INPUT' }, preventDefault() { prevented = true; } };
    e.window.events.keydown(event);
    assert.equal(prevented, false);
    assert.equal(e.run('labels.length'), 1);
    e.window.events.keydown({ ...event, target: { tagName: 'BODY' } });
    assert.equal(prevented, true);
    assert.equal(e.run('labels.length'), 0);
    e.elements.get('zoomSelect').onchange({ target: { value: '3' } });
    e.elements.get('previewModeBtn').onclick();
    e.run('updateOutput()');
    assert.equal(e.elements.get('redoBtn').disabled, false);
    e.window.events.keydown({ ...event, ctrlKey: false, metaKey: true, shiftKey: true, target: {} });
    assert.equal(e.run('labels.length'), 1);
    e.elements.get('undoBtn').onclick();
    e.elements.get('duplicateLayerBtn').onclick();
    assert.equal(e.elements.get('redoBtn').disabled, true);
    assert.equal(e.run('labels.length'), 0);
    assert.equal(e.run('layers.length'), 2);
});

test('undo restores removed layers, cleared cells, labels and grid dimensions', () => {
    const e = editor();
    e.elements.get('addLayerBtn').events.click();
    e.run("layers[1].grid[0][0] = 'M'; updateOutput()");
    e.elements.get('clearBtn').events.click();
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('layers[1].grid[0][0]'), 'M');
    e.elements.get('delLayerBtn').events.click();
    assert.equal(e.run('layers.length'), 1);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('layers.length'), 2);
    assert.equal(e.run('layers[1].grid[0][0]'), 'M');
    e.elements.get('addLabelBtn').onclick();
    e.elements.get('deleteLabelBtn').onclick();
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Crafting');
    e.run('resizeGrid(4, 3)');
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('gridWidth'), 9);
    assert.equal(e.run('gridHeight'), 6);
    assert.equal(e.elements.get('widthInput').value, 9);
});

test('project opening and DSL imports can be undone without losing the previous design', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    const original = e.run('JSON.stringify(projectData())');
    const historyLength = e.run('editHistory.entries.length');
    assert.throws(() => e.run('loadProject({version: 2})'), /Invalid/);
    assert.equal(e.run('editHistory.entries.length'), historyLength);
    e.run("const next = JSON.parse(JSON.stringify(projectData())); screenOf(next).labels[0].text = 'Imported'; loadProject(next)");
    assert.equal(e.run('editHistory.entries.length'), historyLength + 1);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('JSON.stringify(projectData())'), original);
    e.elements.get('code-output').value = 'not a grid';
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('JSON.stringify(projectData())'), original);
    e.elements.get('code-output').value = 'grid {\n layer {\n structure("M")\n }\n}';
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('gridWidth'), 1);
    assert.equal(e.run('labels.length'), 0);
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('JSON.stringify(projectData())'), original);
});

test('texture deletion undo restores its preview and placements; export does not mutate the project', async () => {
    const e = editor();
    e.run("addBrushObj('T', 'texture', 'data:image/png;base64,dGVzdA==', 'tile.png', 'example:icons', '\\ue000', {width: 18, height: 18}); layers[0].grid[0][0] = 'T'; updateOutput()");
    await Promise.resolve();
    const original = e.run('JSON.stringify(projectData())');
    e.elements.get('customBrushesList').children[0].children.at(-1).onclick({ stopPropagation() {} });
    e.elements.get('undoBtn').onclick();
    await Promise.resolve();
    assert.equal(e.run('JSON.stringify(projectData())'), original);
    assert.equal(e.run('layers[0].grid[0][0]'), 'T');
    assert.ok(e.run('customBrushes[0].imageObj'));
    const count = e.run('editHistory.entries.length');
    e.run('let exportedFiles; zipFiles = files => files; downloadFile = files => { exportedFiles = files; }; exportDialogFile(); updateOutput()');
    assert.equal(e.run('JSON.stringify(projectData())'), original);
    assert.equal(e.run('editHistory.entries.length'), count);
    assert.equal(e.run('JSON.parse(exportedFiles[0][1]).customBrushes[0].assignedUnicode'), String.fromCharCode(0xe154));
});

test('pending image imports cannot reappear after undo', async () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.elements.get('newBrushChar').value = 'T';
    e.elements.get('brushFont').value = 'example:icons';
    e.elements.get('brushGlyph').value = 'U+E000';
    e.elements.get('newBrushFile').files = [{ type: 'image/png', size: 100, name: 'slow.png', delay: 20 }];
    const pending = e.elements.get('addCustomBrushBtn').onclick();
    e.elements.get('undoBtn').onclick();
    await pending;
    assert.equal(e.run('labels.length'), 0);
    assert.equal(e.run('customBrushes.length'), 0);
    assert.equal(e.elements.get('redoBtn').disabled, false);
});

test('history retains at most 100 undo steps and bounds snapshot memory', () => {
    const e = editor();
    e.run("for (let n = 0; n < 110; n++) { layers[0].name = 'Layer ' + n; updateOutput(); }");
    assert.equal(e.run('editHistory.entries.length'), 101);
    assert.equal(e.run('editHistory.index'), 100);
    // Simulate large snapshot accounting without allocating large image strings.
    e.run('editHistory.bytes = HISTORY_BYTE_LIMIT + 1; layers[0].name = "Large snapshot"; updateOutput()');
    assert.ok(e.run('editHistory.entries.length < 101'));
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run('layers[0].name'), 'Layer 109');
});

test('inspector navigation and keyboard tabs expose the requested controls', () => {
    const e = editor();
    e.elements.get('projectSettingsBtn').onclick();
    assert.equal(e.elements.get('projectDialog').open, true);
    e.elements.get('closeProjectDialogBtn').onclick();
    assert.equal(e.elements.get('projectDialog').open, false);
    e.elements.get('exportWorkflowBtn').onclick();
    assert.equal(e.elements.get('exportDialog').open, true);
    assert.equal(e.elements.get('exportSubKotlin').hidden, false);
    e.elements.get('exportNavBundle').onclick();
    assert.equal(e.elements.get('exportSubBundle').hidden, false);
    assert.equal(e.elements.get('exportSubKotlin').hidden, true);
    e.elements.get('closeExportDialogBtn').onclick();
    assert.equal(e.elements.get('exportDialog').open, false);
    e.elements.get('componentTab').events.keydown({ key: 'ArrowRight', preventDefault() {} });
    assert.equal(e.elements.get('gridPane').hidden, false);
    assert.equal(e.elements.get('componentPane').hidden, true);
    assert.equal(e.elements.get('gridTab').ariaSelected, 'true');
    e.elements.get('gridTab').events.keydown({ key: 'ArrowRight', preventDefault() {} });
    assert.equal(e.elements.get('dialogPane').hidden, false);
    e.elements.get('dialogTab').events.keydown({ key: 'ArrowRight', preventDefault() {} });
    assert.equal(e.elements.get('componentPane').hidden, false);
    assert.equal(e.elements.get('componentTab').focused, true);
    assert.equal(e.elements.get('ctxRulerGroup').hidden, true);
    e.run("setEditorTool('ruler')");
    assert.equal(e.elements.get('ctxRulerGroup').hidden, false);
    e.run("setEditorTool('paint')");
    assert.equal(e.elements.get('ctxRulerGroup').hidden, true);
    e.elements.get('addLabelBtn').onclick();
    assert.equal(e.elements.get('labelEmpty').hidden, true);
    assert.equal(e.elements.get('selectionTitle').textContent, 'Text label');
});

test('layer navigation and duplication preserve independent cell data', () => {
    const e = editor();
    e.run("layers[0].grid[0][0] = 'M'");
    e.elements.get('duplicateLayerBtn').onclick();
    assert.equal(e.run('layers.length'), 2);
    assert.equal(e.run('currentLayerIndex'), 1);
    assert.equal(e.run('layers[1].grid[0][0]'), 'M');
    e.run("layers[1].grid[0][0] = 'S'");
    assert.equal(e.run('layers[0].grid[0][0]'), 'M');
    assert.equal(e.run('layers[1].name'), 'Default Layer copy');
    e.elements.get('layerList').children[0].onclick();
    assert.equal(e.run('currentLayerIndex'), 0);
    assert.equal(e.elements.get('gridPane').hidden, false);
    assert.equal(e.run('layers[currentLayerIndex].name'), 'Default Layer');
});

test('preview suppresses guides, selection handles and painting, then restores editing', () => {
    const e = editor();
    const canvas = e.elements.get('gridCanvas');
    const context = canvas.getContext('2d');
    let gridLines = 0, selections = 0;
    context.stroke = () => gridLines++;
    context.strokeRect = () => selections++;
    e.elements.get('addLabelBtn').onclick();
    assert.ok(selections > 0);
    gridLines = selections = 0;
    e.elements.get('previewModeBtn').onclick();
    assert.equal(gridLines, 0);
    assert.equal(selections, 0);
    assert.equal(e.elements.get('gridToggle').disabled, true);
    e.run("selectBrush('M')");
    canvas.events.mousedown({ button: 0, clientX: 100, clientY: 80 });
    assert.equal(e.run('layers[0].grid.flat().every(c => c === " ")'), true);
    e.elements.get('editModeBtn').onclick();
    assert.ok(gridLines > 0);
    canvas.events.mousedown({ button: 0, clientX: 100, clientY: 80 });
    assert.equal(e.run('layers[0].grid.flat().includes("M")'), true);
});

test('zoom maps screen coordinates to the same logical cell without changing export', () => {
    const e = editor();
    const original = e.elements.get('code-output').value;
    const canvas = e.elements.get('gridCanvas');
    e.elements.get('zoomSelect').onchange({ target: { value: '4' } });
    assert.equal(canvas.style.width, '650px');
    assert.equal(e.elements.get('code-output').value, original);
    canvas.clientWidth = 648; canvas.clientHeight = 432;
    canvas.events.mousedown({ button: 0, clientX: 163, clientY: 91 });
    assert.equal(e.run('layers[0].grid[1][2]'), 'M');
});

test('PNG export uses its own canvas without changing editor state or guides', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.elements.get('gridCanvas').toDataURL = () => { throw Error('Display canvas must not be used for export'); };
    const project = e.run('JSON.stringify(projectData())');
    const historyLength = e.run('editHistory.entries.length');
    const preview = e.run('createPreviewCanvas()');
    assert.equal(preview.width, 324); assert.equal(preview.height, 216);
    assert.equal(preview.gridStrokes || 0, 0);
    assert.equal(preview.selectionStrokes || 0, 0);
    e.elements.get('exportPngBtn').onclick();
    assert.equal(e.created.findLast(el => el.tagName === 'A').clicked, true);
    assert.equal(e.run('previewMode'), false);
    assert.equal(e.run('selectedLabel'), 0);
    assert.equal(e.run('editHistory.entries.length'), historyLength);
    assert.equal(e.run('JSON.stringify(projectData())'), project);
});

test('preview raster tracks zoom and device scale while PNG geometry stays at 2x', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run('labels[0].size = 10; refresh()');
    const project = e.run('JSON.stringify(projectData())');
    const canvas = e.elements.get('gridCanvas');
    for (const ratio of [1, 1.25, 1.5, 2]) for (const zoom of [1, 2, 3, 4]) {
        e.window.devicePixelRatio = ratio;
        e.elements.get('zoomSelect').onchange({ target: { value: String(zoom) } });
        assert.equal(canvas.width, Math.ceil(162 * zoom * ratio));
        assert.equal(canvas.height, Math.ceil(108 * zoom * ratio));
        const label = canvas.drawCalls.at(-1);
        assert.equal(label.x, 8 * zoom * ratio);
        assert.equal(label.w, 52 * zoom * ratio);
        const output = e.run('createPreviewCanvas()');
        assert.equal(output.width, 324); assert.equal(output.height, 216);
        assert.equal(output.drawCalls.at(-1).w, 104);
        assert.equal(output.drawCalls.at(-1).alpha, 1);
        assert.equal(e.run('JSON.stringify(projectData())'), project);
    }
    e.window.devicePixelRatio = 1.75; e.window.events.resize();
    assert.equal(canvas.width, 1134);
});

test('fractional DOM sizes and borders do not shift pointer coordinates across cell edges', () => {
    const e = editor(), canvas = e.elements.get('gridCanvas');
    e.run('layers[0].offsetX = -0.5; layers[0].grid[0][0] = "M"; refresh()');
    e.window.devicePixelRatio = 1.25;
    e.elements.get('zoomSelect').onchange({ target: { value: '3' } });
    const width = canvas.width / 1.25, height = canvas.height / 1.25;
    canvas.clientWidth = Math.round(width); canvas.clientHeight = Math.round(height);
    canvas.getBoundingClientRect = () => ({ left: 10.25, top: 20.5, width: width + 1.6, height: height + 1.6 });
    e.window.getComputedStyle = () => ({ borderLeftWidth: '0.8', borderRightWidth: '0.8', borderTopWidth: '0.8', borderBottomWidth: '0.8' });
    for (const x of [0, 17.999, 18.001, 71.25]) {
        const origin = e.run('canvasOriginX');
        const point = e.run(`canvasPoint({clientX: ${10.25 + .8 + (x - origin) * 3}, clientY: ${20.5 + .8 + 27 * 3}})`);
        assert.ok(Math.abs(point.x - x) < 1e-10);
        assert.ok(Math.abs(point.y - 27) < 1e-10);
    }
});

test('dialog bundles contain measured labels and the same texture runs as preview', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run("labels[0].size = 10; labels[0].y = 72; addBrushObj('T', 'texture', '', 'wide.png', 'example:icons', '\\ue000', {width: 48, height: 20}); layers[0].grid[0][0] = 'M'; layers[0].grid[0][1] = 'T'; layers[0].offsetX = -0.5; refresh()");
    const before = e.run('JSON.stringify(projectData())');
    e.run('let bundle; zipFiles = files => files; downloadFile = files => { bundle = files; }; exportDialogFile()');
    const data = JSON.parse(e.run('bundle[0][1]'));
    assert.equal(data.labels[0].w, 52); assert.equal(data.labels[0].h, 10);
    assert.equal(data.labels[0].advance, e.run('labelAdvance(labels[0])'));
    assert.equal(data.renderLayers.length, 2);
    assert.deepEqual(data.renderLayers.map(l => [l.renderW, l.renderH]), [[18, 18], [48, 20]]);
    assert.equal(data.renderLayers[1].offsetX, -0.5);
    assert.equal(e.run('JSON.stringify(projectData())'), before);
});

test('texture exports the mapped glyph and font and survives project and DSL round trips', () => {
    const e = editor();
    e.run(`addBrushObj('T', 'texture', 'data:image/png;base64,test', 'icon.png', 'example:icons', '\\ue010'); layers[0].grid[1][2] = 'T'; refresh();`);
    assert.match(e.elements.get('code-output').value, /Component.text\("\ue010"\).font\(Key.key\("example:icons"\)\)/);
    const original = e.run('JSON.stringify(projectData())');
    e.run('loadProject(JSON.parse(JSON.stringify(projectData())))');
    assert.equal(e.run('JSON.stringify(projectData())'), original);
    e.run('customBrushes = []');
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('customBrushes[0].glyph'), '\ue010');
    assert.equal(e.run('customBrushes[0].font'), 'example:icons');
    assert.equal(e.elements.get('copyBtn').disabled, false);
});

test('unmapped texture blocks copy; editing retains the preview; deletion clears placements', async () => {
    const e = editor();
    e.run(`addBrushObj('T', 'texture', 'data:image/png;base64,test', 'icon.png', 'example:icons', ''); layers[0].grid[0][0] = 'T'; refresh();`);
    assert.equal(e.elements.get('copyBtn').disabled, true);
    e.run('editBrush(customBrushes[0])');
    e.elements.get('brushGlyph').value = 'U+E000';
    await e.elements.get('addCustomBrushBtn').onclick();
    assert.equal(e.run('customBrushes[0].content'), 'data:image/png;base64,test');
    assert.equal(e.elements.get('copyBtn').disabled, false);
    e.elements.get('customBrushesList').children[0].children.at(-1).onclick({ stopPropagation() {} });
    assert.equal(e.run('customBrushes.length'), 0);
    assert.equal(e.run('layers[0].grid[0][0]'), ' ');
    assert.equal(e.run('currentBrushRaw'), 'M');
});

test('invalid project load leaves the current design intact', () => {
    const e = editor();
    e.run("layers[0].grid[0][0] = 'M'");
    const original = e.run('JSON.stringify(projectData())');
    assert.throws(() => e.run("const invalid = JSON.parse(JSON.stringify(projectData())); screenOf(invalid).layers[0].cellW = 0; loadProject(invalid)"), /Invalid dimensions or offset on layer/);
    assert.equal(e.run('JSON.stringify(projectData())'), original);
});

test('multiple image drops allocate unique IDs after asynchronous reads', async () => {
    const e = editor();
    e.window.events.drop({ preventDefault() {}, dataTransfer: { types: ['Files'], files: [
        { name: 'first', type: 'image/png', size: 10, delay: 20, width: 64, height: 32 },
        { name: 'second', type: 'image/png', size: 10, width: 12, height: 40 }
    ] } });
    await new Promise(resolve => setTimeout(resolve, 60));
    assert.equal(e.run('customBrushes.length'), 2);
    assert.equal(e.run('new Set(customBrushes.map(b => b.char)).size'), 2);
    assert.equal(e.run('customBrushes[0].filename'), 'first');
    assert.equal(e.run('customBrushes[1].filename'), 'second');
    assert.equal(e.run('customBrushes[0].width'), 64);
    assert.equal(e.run('customBrushes[0].height'), 32);
    assert.equal(e.run('customBrushes[1].width'), 12);
    assert.equal(e.run('customBrushes[1].height'), 40);
});

test('painting a CSS-scaled canvas targets the displayed cell', () => {
    const e = editor();
    const canvas = e.elements.get('gridCanvas');
    canvas.events.mousedown({ button: 0, clientX: 46, clientY: 28 });
    assert.equal(e.run('layers[0].grid[1][2]'), 'M');
    assert.equal(e.run('layers[0].grid[0][1]'), ' ');
});

test('label controls add, edit and delete an overlay without painting cells', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    assert.equal(e.run('labels[0].text'), 'Crafting');
    assert.equal(e.run('selectedLabel'), 0);
    e.elements.get('labelText').value = 'Inventory';
    e.elements.get('labelX').value = '20';
    e.elements.get('labelY').value = '36';
    e.elements.get('labelSize').value = '16';
    e.elements.get('labelText').events.input();
    assert.equal(e.run('labels[0].text'), 'Inventory');
    assert.equal(e.run('labels[0].size'), 16);
    assert.equal(e.run('layers.every(l => l.grid.flat().every(c => c === " "))'), true);
    assert.ok(e.elements.get('code-output').value.includes('dialo_gui:editor_labels'));
    assert.ok(!e.elements.get('code-output').value.includes('plainMessage'));
    e.elements.get('deleteLabelBtn').onclick();
    assert.equal(e.run('labels.length'), 0);
    assert.equal(e.elements.get('labelProperties').hidden, true);
});

test('dragging and corner resizing on a scaled canvas preserve the tiles underneath', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    const event = (x, y) => ({ button: 0, clientX: x + 1, clientY: y + 1, preventDefault() {} });
    const canvas = e.elements.get('gridCanvas');
    canvas.events.mousedown(event(10, 10));
    e.window.events.mousemove(event(30, 24));
    e.window.events.mouseup();
    assert.equal(e.run('labels[0].x'), 28);
    assert.equal(e.run('labels[0].y'), 22);
    const width = e.run('labelBounds(labels[0]).width');
    canvas.events.mousedown(event(28 + width, 30));
    e.window.events.mousemove(event(28 + width * 2, 38));
    e.window.events.mouseup();
    assert.equal(e.run('labels[0].size'), 16);
    assert.equal(e.run('layers[0].grid.flat().every(c => c === " ")'), true);
});

test('labels round-trip through project and DSL with literal text and remain separate from tile layers', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run(`labels[0].text = 'Price: $5 "sale" <b>literal</b>'; labels[0].x = 12; labels[0].y = 40; labels[0].size = 12; layers[0].grid[0][0] = 'M'; refresh();`);
    const original = e.run('JSON.stringify(labels)');
    e.run('loadProject(JSON.parse(JSON.stringify(projectData())))');
    assert.equal(e.run('JSON.stringify(labels)'), original);
    e.run('labels = []');
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('JSON.stringify(labels)'), original);
    assert.equal(e.run('layers.length'), 1);
    assert.equal(e.run('layers[0].grid[0][0]'), 'M');
    assert.equal(e.run('customBrushes.length'), 0);
    assert.equal(e.elements.get('labelsList').children[0].children[0].textContent, 'Price: $5 "sale" <b>literal</b>');
});

test('label font providers and measured advances match the bitmap, with Y encoded in ascent', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run('labels[0].y = 27; labels[0].size = 16; refresh()');
    const files = e.run('labelAssetFiles()');
    const font = JSON.parse(files.find(([path]) => path.endsWith('.json'))[1]);
    assert.equal(font.providers[0].ascent, 8 - 27);
    assert.equal(font.providers[0].height, 16);
    assert.equal(font.providers[0].chars[0], '\ue000');
    assert.ok(e.run('labelAdvance(labels[0]) > 1'));
    assert.ok(e.run('labelAdvance(labels[0]) <= labelBounds(labels[0]).width + 1'));
    assert.ok(e.elements.get('code-output').value.includes('measureWidth = { ' + e.run('labelAdvance(labels[0])') + 'f }'));
    assert.ok(e.elements.get('code-output').value.includes('ShadowColor.none()'));
});

test('downloaded ZIP stores valid CRCs and paths for its entries', async () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    const zip = Buffer.from(await e.run('zipFiles(labelAssetFiles())').arrayBuffer());
    let pos = 0, entries = 0;
    const { crc32 } = require('node:zlib');
    while (zip.readUInt32LE(pos) === 0x04034b50) {
        const length = zip.readUInt32LE(pos + 18), nameLength = zip.readUInt16LE(pos + 26);
        const name = zip.toString('utf8', pos + 30, pos + 30 + nameLength);
        const content = zip.subarray(pos + 30 + nameLength, pos + 30 + nameLength + length);
        assert.ok(name.startsWith('assets/dialo_gui/'));
        assert.equal(crc32(content), zip.readUInt32LE(pos + 14));
        pos += 30 + nameLength + length; entries++;
    }
    assert.equal(entries, 2);
    assert.equal(zip.readUInt32LE(pos), 0x02014b50);
    assert.equal(zip.readUInt32LE(zip.length - 22), 0x06054b50);
    assert.equal(zip.readUInt16LE(zip.length - 12), 2);
});

test('legacy placed text brushes migrate to independent labels', () => {
    const e = editor();
    e.run(`const legacy = JSON.parse(JSON.stringify(screenData())); legacy.version = 1; delete legacy.labels;
        legacy.textBodies = []; legacy.customBrushes = [{char: 'T', type: 'text', content: 'Crafting'}];
        legacy.layers[0].grid[1][2] = 'T'; loadProject(legacy);`);
    assert.equal(e.run('labels[0].text'), 'Crafting');
    assert.equal(e.run('labels[0].x'), 36);
    assert.equal(e.run('labels[0].y'), 18);
    assert.equal(e.run('customBrushes.length'), 0);
    assert.equal(e.run('layers[0].grid[1][2]'), ' ');
});

test('label-only DSL clears old tiles and expands the canvas for the imported position', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run('labels[0].y = 300; updateOutput(); labels = []; layers[0].grid[0][0] = "M"');
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('layers[0].grid[0][0]'), ' ');
    assert.equal(e.run('labels[0].y'), 300);
    assert.ok(e.elements.get('gridCanvas').height >= 616);
});

test('labels use vanilla glyph shapes and advances instead of the handmade alphabet', () => {
    const e = editor();
    assert.equal(e.run("labelBounds({text: 'Crafting', size: 8}).width"), 41);
    assert.equal(e.run("labelBounds({text: 'Inventory', size: 8}).width"), 50);
    assert.equal(e.run("labelBounds({text: 'i l', size: 8}).width"), 9);
    assert.equal(e.run("labelBounds({text: 'Crafting', size: 16}).width"), 82);
    assert.equal(e.run("JSON.stringify(labelGlyph('a').rows)"), '[0,0,14,16,30,17,30,0]');
    assert.equal(e.run("labelGlyph('g').rows[7]"), 15); // Descender on the eighth row.
});

test('label resize handles allow size 10 without snapping to multiples of eight', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    // The test canvas displays one screen pixel per GUI pixel.
    // Crafting is 41 × 8 at size 8; request a scale of 1.25×.
    const event = (x, y) => ({ button: 0, clientX: x + 1, clientY: y + 1, preventDefault() {} });
    e.elements.get('gridCanvas').events.mousedown(event(49, 16));
    e.window.events.mousemove(event(8 + 41 * 1.25, 8 + 8 * 1.25));
    e.window.events.mouseup();
    assert.equal(e.run('labels[0].size'), 10);
    assert.equal(e.run('labelBounds(labels[0]).width'), 52);
    assert.equal(e.run('labelBounds(labels[0]).height'), 10);
});

test('sizes 9 through 15 preserve square glyph pixels and pad instead of stretching', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    for (let size = 9; size <= 15; size++) {
        e.run(`labels[0].size = ${size}`);
        const bitmap = e.run('labelBitmap(labels[0])');
        const draw = bitmap.drawCalls[0], source = draw.source;
        const resolution = e.run('labelRasterScale(labels[0])');
        const scale = size / 8 * resolution;
        assert.equal(draw.w / source.width, scale);
        assert.equal(draw.h / source.height, scale);
        assert.ok(Number.isInteger(scale));
        // Every original pixel, including gaps, becomes the same square block.
        for (let y = 0; y < source.height; y++) for (let x = 0; x < source.width; x++) {
            const alpha = source.pixels[(y * source.width + x) * 4 + 3];
            for (let dy = 0; dy < scale; dy++) for (let dx = 0; dx < scale; dx++) {
                assert.equal(bitmap.pixels[((y * scale + dy) * bitmap.width + x * scale + dx) * 4 + 3], alpha);
            }
        }
        for (let x = draw.w; x < bitmap.width; x++) for (let y = 0; y < bitmap.height; y++) {
            assert.equal(bitmap.pixels[(y * bitmap.width + x) * 4 + 3], 0);
        }
    }
});

test('size 10 exports a high-resolution texture at the intended GUI size', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run('labels[0].size = 10; labels[0].y = 27; loadProject(JSON.parse(JSON.stringify(projectData()))); refresh()');
    assert.equal(e.run('labels[0].size'), 10);
    const bitmap = e.run('labelBitmap(labels[0])');
    assert.equal(bitmap.width, 208); // 52 GUI pixels, including 0.75px right padding.
    assert.equal(bitmap.height, 40);
    assert.equal(bitmap.drawCalls[0].w, 205); // Actual glyph run is 51.25 GUI pixels.
    const files = e.run('labelAssetFiles()');
    const font = JSON.parse(files.find(([path]) => path.endsWith('.json'))[1]);
    assert.equal(font.providers[0].height, 10);
    assert.equal(font.providers[0].ascent, 8 - 27);
    assert.ok(e.run('labelAdvance(labels[0]) <= labelBounds(labels[0]).width + 1'));
    const draw = e.elements.get('gridCanvas').drawCalls.findLast(c => c.source === bitmap);
    assert.equal(draw.w, 104);
    assert.equal(draw.h, 20);
});

test('accented Minecraft glyphs retain their baseline and full height in exported labels', () => {
    const e = editor();
    e.elements.get('addLabelBtn').onclick();
    e.run("labels[0].text = '\\u0130g'; labels[0].y = 12; updateOutput()");
    assert.equal(e.run("labelGlyph('\\u0130').top"), -3);
    assert.equal(e.run('labelLayout(labels[0]).top'), -3);
    assert.equal(e.run('labelBounds(labels[0]).height'), 12);
    assert.equal(e.run('labelBitmap(labels[0]).height'), 12);
    const font = JSON.parse(e.run('labelAssetFiles()').find(([path]) => path.endsWith('.json'))[1]);
    assert.equal(font.providers[0].height, 12);
    assert.ok(e.elements.get('code-output').value.includes('structure("L", "")'));
});

test('file import preserves native non-square dimensions in preview and export', async () => {
    const e = editor();
    e.elements.get('newBrushChar').value = 'T';
    e.elements.get('brushFont').value = 'example:icons';
    e.elements.get('brushGlyph').value = 'U+E000';
    e.elements.get('newBrushFile').files = [{ type: 'image/png', size: 100, name: 'wide.png', width: 64, height: 32 }];
    await e.elements.get('addCustomBrushBtn').onclick();
    await Promise.resolve();
    assert.equal(e.run('customBrushes[0].width'), 64);
    assert.equal(e.run('customBrushes[0].height'), 32);
    e.run("layers[0].grid[0][0] = 'T'; refresh()");
    const importedImage = e.run('customBrushes[0].imageObj');
    const draw = e.elements.get('gridCanvas').drawCalls.findLast(c => c.source === importedImage);
    assert.equal(draw.w, 128);
    assert.equal(draw.h, 64);
    assert.equal(e.run('canvasOriginX'), -23);
    assert.equal(e.run('canvasOriginY'), -7);
    assert.ok(e.elements.get('code-output').value.includes('renderWidth = 64'));
    assert.ok(e.elements.get('code-output').value.includes('renderHeight = 32'));
    assert.equal(e.run('layers[0].cellW'), 18);
});

test('custom sizes survive image loading, project reload and DSL round-trip', async () => {
    const e = editor();
    e.run("addBrushObj('T', 'texture', 'data:image/png;base64,64x32,wide.png', 'wide.png', 'example:icons', '\\ue000', {width: 32, height: 16}); layers[0].grid[1][1] = 'T'; refresh()");
    await Promise.resolve();
    e.run('loadProject(JSON.parse(JSON.stringify(projectData())))');
    await Promise.resolve();
    assert.equal(e.run('customBrushes[0].width'), 32);
    assert.equal(e.run('customBrushes[0].height'), 16);
    e.run('customBrushes = []');
    e.elements.get('importDslBtn').events.click();
    assert.equal(e.run('customBrushes[0].width'), 32);
    assert.equal(e.run('customBrushes[0].height'), 16);
});

test('replacing a brush image defaults to the replacement dimensions', async () => {
    const e = editor();
    e.run("addBrushObj('T', 'texture', 'data:image/png;base64,64x32,old.png', 'old.png', 'example:icons', '\\ue000', {width: 32, height: 16}); editBrush(customBrushes[0])");
    e.elements.get('newBrushFile').files = [{ name: 'tall.png', type: 'image/png', size: 100, width: 12, height: 40 }];
    e.elements.get('newBrushFile').onchange();
    await e.elements.get('addCustomBrushBtn').onclick();
    assert.equal(e.run('customBrushes[0].width'), 12);
    assert.equal(e.run('customBrushes[0].height'), 40);
});

test('mixed texture sizes export without resizing builtins or breaking autotile adjacency', () => {
    const e = editor();
    e.run("addBrushObj('T', 'texture', '', null, 'example:icons', '\\ue000', {width: 64, height: 32}); layers[0].grid[0][0] = 'M'; layers[0].grid[0][1] = 'T'; layers[0].grid[1][0] = 'M'; refresh()");
    assert.equal(e.run('drawLayers().length'), 2);
    assert.equal(e.run("calculateMask(drawLayers()[0].grid, 0, 0, 'M')"), 8);
    assert.equal(e.run('drawLayers()[0].renderW'), 18);
    assert.equal(e.run('drawLayers()[1].renderW'), 64);
    const out = e.elements.get('code-output').value;
    assert.ok(out.includes('renderWidth = 18'));
    assert.ok(out.includes('renderWidth = 64'));
});



test('compose screen copies visual layers without changing the source screen', () => {
    const e = editor();
    e.run("layers[0].grid[0][0] = 'M'; updateOutput(); addScreen(false)");
    const before = e.run('JSON.stringify(screens[0].data)');
    e.run('composeScreen(0, 24, -6)');
    assert.equal(e.run('layers.length'), 2);
    assert.equal(e.run('layers[1].offsetX'), 24);
    assert.equal(e.run('layers[1].offsetY'), -6);
    assert.equal(e.run("layers[1].grid[0][0]"), 'M');
    assert.equal(e.run('JSON.stringify(screens[0].data)'), before);
});

test('automatically generated brush glyphs and asset paths are deterministic', () => {
    const e = editor();
    e.run("addBrushObj('T','texture','data:image/png;base64,dGVzdA==','test.png',AUTO_BRUSH_FONT,autoBrushGlyph('T'),{width:18,height:18})");
    assert.equal(e.run("autoBrushGlyph('T').charCodeAt(0)"), 0xe154);
    const paths = e.run('assetPackFiles().map(([path]) => path)');
    assert.ok(paths.includes('assets/dialo_gui/textures/editor_brushes/brush_54.png'));
    assert.ok(paths.includes('assets/dialo_gui/font/editor_brushes.json'));
    const fontJson = e.run("assetPackFiles().find(([path]) => path.endsWith('editor_brushes.json'))[1]");
    const provider = JSON.parse(fontJson).providers[0];
    assert.equal(provider.chars[0], String.fromCharCode(0xe154));
});

test('named PNG assets keep IDs through token changes, replacement and project reload', () => {
    const e = editor();
    e.run("addBrushObj('T','texture','data:image/png;base64,dGVzdA==','Slot.png',AUTO_BRUSH_FONT,autoBrushGlyph('T'),{width:18,height:18})");
    assert.equal(e.run('customBrushes[0].assetId'), 'editor:slot');
    e.run("customBrushes[0].char='U'; layers[0].grid[0][0]='U'");
    assert.match(e.run('generateDsl().text'), /assets\.texture\("editor:slot"\)/);
    e.run("addBrushObj('U','texture','data:image/png;base64,dGVzdA==','replacement.png',AUTO_BRUSH_FONT,autoBrushGlyph('U'),{width:18,height:18}); loadProject(projectData())");
    assert.equal(e.run('customBrushes[0].assetId'), 'editor:slot');
    const manifest = JSON.parse(e.run("assetPackFiles().find(([p])=>p==='dialogui-assets.json')[1]"));
    assert.equal(manifest.assets[0].id, 'editor:slot');
    assert.equal(manifest.assets[0].file, 'assets/editor/textures/ui/slot.png');
    assert.ok(e.run("assetPackFiles().some(([p])=>p==='assets/editor/textures/ui/slot.png')"));
});

test('named assets reject duplicate and unsafe IDs without changing the active project', () => {
    const e = editor();
    e.run("addBrushObj('T','texture','data:image/png;base64,dGVzdA==','same.png',AUTO_BRUSH_FONT,autoBrushGlyph('T')); addBrushObj('U','texture','data:image/png;base64,dGVzdA==','same.png',AUTO_BRUSH_FONT,autoBrushGlyph('U'))");
    assert.equal(e.run('customBrushes[1].assetId'), 'editor:same_2');
    const before = e.run('JSON.stringify(projectData())');
    assert.throws(() => e.run("const dup=projectData(); dup.customBrushes[1].assetId=dup.customBrushes[0].assetId; loadProject(dup)"), /asset ID/);
    assert.throws(() => e.run("const unsafe=projectData(); unsafe.customBrushes[0].assetId='editor:../bad'; loadProject(unsafe)"), /asset ID/);
    assert.equal(e.run('JSON.stringify(projectData())'), before);
});

test('legacy paint tokens migrate once to stable asset IDs', () => {
    const e = editor();
    e.run("addBrushObj('T','texture','data:image/png;base64,dGVzdA==','old.png',AUTO_BRUSH_FONT,autoBrushGlyph('T')); const legacy=projectData(); delete legacy.customBrushes[0].assetId; loadProject(legacy)");
    assert.equal(e.run('customBrushes[0].assetId'), 'editor:legacy/54');
    e.run("customBrushes[0].char='U'; loadProject(projectData())");
    assert.equal(e.run('customBrushes[0].assetId'), 'editor:legacy/54');
});

test('real editor PNG bundle and generated Kotlin match the JVM integration fixture', async () => {
    const e = editor();
    const png = fs.readFileSync(__dirname + '/../../resourcepack/assets/dialo_gui/textures/inventory/item_slot.png').toString('base64');
    e.run(`layers.forEach(l=>l.grid=createEmptyGrid(gridWidth,gridHeight)); addBrushObj('T','texture','data:image/png;base64,${png}','slot.png',AUTO_BRUSH_FONT,autoBrushGlyph('T'),{width:18,height:18}); layers[0].grid[0][0]='T'; exportOptions.mode='grid'; refresh(); let namedBundle; downloadFile=bytes=>namedBundle=bytes; exportDialogFile()`);
    const bundle = Buffer.from(await e.run('namedBundle.arrayBuffer()'));
    const kotlin = 'package io.terslenk.dialoGui\n\nimport io.terslenk.dialoGui.assets.UiAssets\nimport io.terslenk.dialoGui.core.DialoGuiContext\nimport io.terslenk.dialoGui.layout.GridBuilder\nimport io.terslenk.dialoGui.layout.BuiltGrid\n\n// Generated by the editor integration fixture. Do not edit by hand.\ninternal fun generatedNamedAssetFixture(assets: UiAssets, context: DialoGuiContext): BuiltGrid {\n    fun grid(block: GridBuilder.() -> Unit) = GridBuilder(context).apply(block).build()\n    return run {\n' + e.run('generateDsl().dialogText').split('\n').map(line=>'        '+line).join('\n') + '\n    }\n}\n';
    const bundlePath = __dirname + '/../fixtures/named_assets.dialog';
    const kotlinPath = __dirname + '/../../src/test/kotlin/io/terslenk/dialoGui/GeneratedNamedAssetFixture.kt';
    if (process.env.DIALOGUI_UPDATE_ASSET_FIXTURE === '1') { fs.writeFileSync(bundlePath, bundle); fs.writeFileSync(kotlinPath, kotlin); }
    assert.deepEqual(bundle, fs.readFileSync(bundlePath));
    assert.equal(kotlin, fs.readFileSync(kotlinPath, 'utf8'));
});

test('spritesheet slicing produces independently paintable named PNGs and rejects partial cells', () => {
    const e = editor();
    e.run("addBrushObj('T','texture','data:image/png;base64,dGVzdA==','sheet.png',AUTO_BRUSH_FONT,autoBrushGlyph('T'),{width:36,height:18}); customBrushes[0].imageObj={width:36,height:18}; sliceTextureBrush(customBrushes[0],2,1)");
    assert.equal(e.run('customBrushes.length'), 3);
    assert.equal(e.run('customBrushes[1].assetId'), 'editor:sheet/sprite_0_0');
    assert.equal(e.run('customBrushes[2].width'), 18);
    assert.equal(e.run('new Set(customBrushes.map(b=>b.char)).size'), 3);
    assert.throws(() => e.run('sliceTextureBrush(customBrushes[0],5,1)'), /divide/);
    assert.throws(() => e.run('sliceTextureBrush(customBrushes[0],2,1)'), /already exist/);
    assert.equal(e.run('customBrushes.length'), 3);
});

test('panel visibility toggles do not leave the workspace in a hidden grid track', () => {
    const e = editor();
    const shell = () => e.run("document.querySelector('.app-shell')");
    assert.equal(shell().classList.contains('left-collapsed'), false);
    e.elements.get('toggleSidebarBtn').onclick();
    assert.equal(shell().classList.contains('left-collapsed'), true);
    assert.equal(e.elements.get('toggleSidebarBtn').textContent, 'Show tools');
    e.elements.get('toggleInspectorBtn').onclick();
    assert.equal(shell().classList.contains('right-collapsed'), true);
    e.elements.get('toggleSidebarBtn').onclick();
    assert.equal(shell().classList.contains('left-collapsed'), false);
    e.elements.get('toggleInspectorBtn').onclick();
    assert.equal(shell().classList.contains('right-collapsed'), false);
    const css = fs.readFileSync(__dirname + '/../../editor/styles/editor.css', 'utf8');
    const declarations = Object.fromEntries([...css.matchAll(/(\.app-shell(?:\.left-collapsed)?(?:\.right-collapsed)?)\s*\{\s*grid-template-columns:\s*([^;]+);/g)]
        .map(m => [m[1], m[2]]));
    for (const state of ['.app-shell.left-collapsed', '.app-shell.right-collapsed', '.app-shell.left-collapsed.right-collapsed']) {
        assert.ok(declarations[state], `missing layout for ${state}`);
        assert.ok(!/(?:^|\s)0(?:px)?(?:\s|$)/.test(declarations[state]), `${state} must not reserve a hidden zero-width track`);
    }
    assert.match(css, /\.app-shell\.left-collapsed \.inspector \{ grid-row: auto; \}/);
});

function studioFixture(e) {
    e.run(`
        layers.forEach(l=>l.grid=createEmptyGrid(gridWidth,gridHeight)); stashActive();
        const blank=studioClone(screens[0].data);
        screens=[{id:'s1',name:'Settings',externalId:'example:settings',data:studioClone(blank)},{id:'s2',name:'Counter component',externalId:'example:counter',data:studioClone(blank)}];
        activeScreen=0;
        const node=(kind,id,values={})=>({...studioDefaults(kind),id,...values});
        studioProject={version:1,components:[{id:'counter',name:'Counter',screenId:'s2'}],callbacks:[],
            variables:{s1:{volume:50,enabled:false,query:'',page:0,selected:''},s2:{count:0}},
            layouts:{s1:[node('component','left',{component:'counter',x:12,y:12}),node('component','right',{component:'counter',x:168,y:12}),
                node('toggle','enabled',{bind:'enabled',x:12,y:60}),node('range','volume',{bind:'volume',x:12,y:100}),
                node('items','catalog',{source:'catalog',bind:'selected',queryBind:'query',pageBind:'page',x:12,y:140,columns:8,rows:2,width:144,height:36})],
            s2:[node('button','count',{label:'Count',bind:'count',action:'increment',target:'count',x:0,y:0})]}};
        studioSelection=null;studioPreview={};validateStudio(studioProject);
    `);
}

test('linked component preview composes offsets and isolates instance state', () => {
    const e=editor();studioFixture(e);
    assert.deepEqual(JSON.parse(e.run(`JSON.stringify(studioResolved().filter(n=>n.id==='count').map(n=>[n.x,n.y,n.path]))`)),[[12,12,'s1/left/count'],[168,12,'s1/right/count']]);
    e.run(`studioPreviewAction(studioResolved().find(n=>n.path==='s1/left/count'))`);
    assert.deepEqual(JSON.parse(e.run(`JSON.stringify(studioResolved().filter(n=>n.id==='count').map(n=>n.vars.count))`)),[1,0]);
    assert.equal(e.run(`studioVars('s2').count`),0);
});

test('component cycles missing targets and invalid slider bindings are rejected without mutation', () => {
    const e=editor();studioFixture(e);const before=e.run('JSON.stringify(studioProject)');
    assert.throws(()=>e.run(`validateStudio({...studioProject,layouts:{...studioProject.layouts,s2:[{...studioDefaults('component'),component:'counter'}]}})`),/cyclic/);
    assert.throws(()=>e.run(`validateStudio({...studioProject,layouts:{s1:[{...studioDefaults('button'),action:'navigate',target:'missing'}]}})`),/destination/);
    assert.throws(()=>e.run(`validateStudio({...studioProject,layouts:{s1:[{...studioDefaults('range'),bind:'volume',step:0}]}})`),/slider/);
    assert.throws(()=>e.run(`validateStudio({...studioProject,layouts:{s1:[{...studioDefaults('button'),action:'callback',target:'save'}]}})`),/undeclared/);
    assert.equal(e.run('JSON.stringify(studioProject)'),before);
});

test('component model round trips with project and participates in undo redo', () => {
    const e=editor();studioFixture(e);e.run('initializeHistory();studioAdd("text");updateOutput()');
    assert.equal(e.run('studioNodes().length'),6);
    e.run('navigateHistory(-1)');assert.equal(e.run('studioNodes().length'),5);
    e.run('navigateHistory(1)');assert.equal(e.run('studioNodes().length'),6);
    const saved=e.run('JSON.stringify(projectData())');e.run(`loadProject(${saved})`);
    assert.equal(e.run('studioNodes().length'),6);
    assert.equal(e.run('studioProject.components[0].screenId'),'s2');
});

test('imported 17-layer project binds 41 live slots and 126 catalog positions without changing layers', async () => {
    const e=editor();const source=fs.readFileSync(__dirname+'/../../examples/editor/inventory_jei_live_source.json','utf8');e.run(`loadProject(${source}); let studioOriginalLayers=JSON.stringify(layers);studioBindInventoryJei()`);
    assert.equal(e.run('JSON.stringify(layers)===studioOriginalLayers'),true);
    assert.equal(e.run('layers.length'),17);
    assert.deepEqual(JSON.parse(e.run(`JSON.stringify(studioNodes().map(n=>[n.source,n.columns*n.rows]).sort())`)),[['armor',4],['catalog',126],['hotbar',9],['offhand',1],['storage',27]]);
    assert.equal(e.run('studioExportErrors().length'),0);
    const nodes=JSON.parse(e.run('JSON.stringify(studioNodes())'));
    assert.deepEqual(nodes.find(n=>n.source==='catalog').x,206);
    assert.equal(e.run(`studioItemPage({...studioNodes().find(n=>n.source==='storage'),vars:studioVars()}).items.every(id=>id===null)`),true);
    e.run(`studioNodes().forEach(n=>{const old=n.bind;n.id=n.source;n.bind='selected_'+n.source;studioVars()[n.bind]=studioVars()[old];delete studioVars()[old];});let inventoryStudioBundle;downloadFile=bytes=>inventoryStudioBundle=bytes;studioExport()`);
    const bundle=Buffer.from(await e.run('inventoryStudioBundle.arrayBuffer()'));
    const path=__dirname+'/../fixtures/component_inventory.dialog';
    if(process.env.DIALOGUI_UPDATE_STUDIO_FIXTURE==='1')fs.writeFileSync(path,bundle);
    assert.deepEqual(bundle,fs.readFileSync(path));

});

test('catalog preview filters and clamps pages while disabled actions preserve state', () => {
    const e=editor();studioFixture(e);
    e.run(`studioPreview.s1={query:'diamond',page:999};let catalogPreview=studioResolved().find(n=>n.id==='catalog');`);
    assert.equal(e.run(`studioItemPage(catalogPreview).items.every(id=>id.includes('diamond'))`),true);
    assert.equal(e.run(`studioItemPage(catalogPreview).page < studioItemPage(catalogPreview).pages`),true);
    e.run(`studioPreviewAction({...studioResolved().find(n=>n.id==='count'),enabled:false})`);
    assert.equal(e.run(`studioResolved().find(n=>n.id==='count').vars.count`),0);
});

test('linked export rejects unsupported legacy behavior instead of silently dropping it', () => {
    const e=editor();studioFixture(e);
    e.run(`labels.push({text:'Too large',x:0,y:0,size:12,color:'#ffffff',align:'left',maxW:100});`);
    assert.throws(()=>e.run('studioRuntimeDocument()'),/single-line 8px/);
});

test('linked project bundle and generated bootstrap compile fixture stay synchronized', async () => {
    const e=editor();studioFixture(e);
    e.run(`let studioBundle;downloadFile=bytes=>studioBundle=bytes;studioExport()`);
    const bundle=Buffer.from(await e.run('studioBundle.arrayBuffer()'));
    const document=e.run('JSON.stringify(studioRuntimeDocument(),null,2)')+'\n';
    const code=e.run('studioKotlin()');
    const imports=code.split('\n').filter(l=>l.startsWith('import ')).join('\n');
    const body=code.split('\n').filter(l=>!l.startsWith('import ')).map(l=>'    '+l).join('\n');
    const kotlin=`package io.terslenk.dialoGui\n\n${imports}\n\n// Generated by the component workspace fixture.\ninternal fun generatedStudioBootstrap(projectBundle: java.io.File, baseContext: io.terslenk.dialoGui.core.DialoGuiContext, tileAscent: Int, icons: io.terslenk.dialoGui.assets.IconProvider, plugin: org.bukkit.plugin.Plugin, catalogItemIds: List<String>, player: org.bukkit.entity.Player) {\n${body}\n}\n`;
    const bundlePath=__dirname+'/../fixtures/component_project.dialog',jsonPath=__dirname+'/../fixtures/component_project.json',kotlinPath=__dirname+'/../../src/test/kotlin/io/terslenk/dialoGui/GeneratedStudioBootstrap.kt';
    if(process.env.DIALOGUI_UPDATE_STUDIO_FIXTURE==='1'){fs.writeFileSync(bundlePath,bundle);fs.writeFileSync(jsonPath,document);fs.writeFileSync(kotlinPath,kotlin);}
    assert.equal(document,fs.readFileSync(__dirname+'/../../src/main/resources/dialo_gui/demo-layout/component_project.json','utf8'));
    assert.deepEqual(bundle,fs.readFileSync(bundlePath));assert.equal(document,fs.readFileSync(jsonPath,'utf8'));assert.equal(kotlin,fs.readFileSync(kotlinPath,'utf8'));
    e.run(`let reopenedStudioFile={name:'component.dialog',arrayBuffer:()=>studioBundle.arrayBuffer()}`);
    const reopened=await e.run('studioReadProjectFile(reopenedStudioFile)');
    assert.equal(reopened.studio.components[0].id,'counter');
    assert.equal(reopened.studio.layouts.s1.length,5);
});


test('screen duplication copies bindings and linked source deletion is blocked',()=>{
    const e=editor();studioFixture(e);e.run('addScreen(true)');
    assert.equal(e.run('studioNodes().length'),5);
    assert.equal(e.run('studioVars().volume'),50);
    e.run("switchScreen(1);deleteScreen();deleteScreen()");
    assert.equal(e.run('screens.length'),3);
    assert.doesNotThrow(()=>e.run('validateStudio(studioProject)'));
});


test('canonical inventory and JEI export as two reusable sources with identical global geometry',async()=>{
    const e=editor();const source=fs.readFileSync(__dirname+'/../../examples/editor/inventory_jei_live_source.json','utf8');
    e.run(`loadProject(${source});let originalStudioProject=studioClone(projectData());initializeHistory();studioComposeInventoryJei();updateOutput()`);
    assert.equal(e.run('studioProject.components.length'),2);
    assert.deepEqual(JSON.parse(e.run('JSON.stringify(studioNodes().map(n=>[n.id,n.x,n.y]))')),[['inventory',0,0],['jei',200,0]]);
    assert.deepEqual(JSON.parse(e.run('JSON.stringify(studioProject.components.map(c=>screens.find(s=>s.id===c.screenId).data.layers.length))')),[13,4]);
    assert.equal(e.run('studioResolved().find(n=>n.source==="catalog").x'),206);
    assert.equal(e.run('studioResolved().find(n=>n.source==="catalog").localX'),6);
    assert.equal(e.run(`studioProject.components.every(c=>{const src=screens.find(s=>s.id===c.screenId);const shift=c.name==='JEI'?200:0;return src.data.layers.every(l=>{const restored={...l,offsetX:l.offsetX+shift};const original=originalStudioProject.screens[0].data.layers.find(o=>o.name===l.name);return JSON.stringify(restored)===JSON.stringify(original);});})`),true);
    const composed=e.run('JSON.stringify(projectData())');e.run('navigateHistory(-1)');assert.equal(e.run('layers.length'),17);e.run('navigateHistory(1)');assert.equal(e.run('studioProject.components.length'),2);
    e.run(`loadProject(${composed});let linkedInventoryBundle;downloadFile=bytes=>linkedInventoryBundle=bytes;studioExport()`);
    const bundle=Buffer.from(await e.run('linkedInventoryBundle.arrayBuffer()'));
    const example=e.run('JSON.stringify(projectData(),null,2)')+'\n';
    const fixture=__dirname+'/../fixtures/component_inventory_linked.dialog';
    const resource=__dirname+'/../../src/main/resources/dialo_gui/demo-layout/component_inventory_linked.dialog';
    const examplePath=__dirname+'/../../examples/editor/inventory_jei_components.json';
    if(process.env.DIALOGUI_UPDATE_STUDIO_FIXTURE==='1'){fs.writeFileSync(fixture,bundle);fs.writeFileSync(resource,bundle);fs.writeFileSync(examplePath,example);}
    assert.deepEqual(bundle,fs.readFileSync(fixture));assert.deepEqual(bundle,fs.readFileSync(resource));assert.equal(example,fs.readFileSync(examplePath,'utf8'));
});

test('component preview applies runtime tint to RGB while preserving transparency',()=>{
    const e=editor();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify(Array.from(studioTintPixels(new Uint8ClampedArray([255,255,255,120,100,50,200,0]),0x8bdf9b)))')),[139,223,155,120,55,44,122,0]);
    assert.throws(()=>e.run("validateStudio({version:1,components:[],variables:{},callbacks:[],layouts:{[screens[0].id]:[{...studioDefaults('button'),width:600}]}})"),/shared control/);
});


test('preview clear and pagination follow renamed state bindings',()=>{
    const e=editor();studioFixture(e);
    e.run(`const catalog=studioNodes().find(n=>n.id==='catalog');catalog.queryBind='filter';catalog.pageBind='cursor';studioVars().filter='diamond';studioVars().cursor=999;`);
    e.run(`let next={...studioDefaults('button'),screenId:'s1',ownerPath:'s1',vars:studioVars(),action:'next',target:'cursor'};studioPreviewAction(next)`);
    assert.equal(e.run(`studioPreview.s1.cursor===studioItemPage({...studioNodes().find(n=>n.id==='catalog'),vars:studioPreview.s1}).pages-1`),true);
    e.run(`studioPreviewAction({...next,vars:studioPreview.s1,action:'clear',target:'filter'})`);
    assert.equal(e.run('studioPreview.s1.filter'),'');assert.equal(e.run('studioPreview.s1.cursor'),0);
});

test('compact grid mode keeps step equal to tile when shrinking and supports presets and link W/H', () => {
    const e = editor();
    assert.equal(e.elements.get('layerCompactToggle').checked, true);
    assert.equal(e.elements.get('layerSpacingBadge').dataset.state, 'compact');
    assert.equal(e.elements.get('compactLayerBtn').hidden, true);

    const wInput = e.elements.get('layerWInput');
    const hInput = e.elements.get('layerHInput');
    wInput.value = '12';
    wInput.events.change({ target: wInput });
    hInput.value = '12';
    hInput.events.change({ target: hInput });
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[0].cellW, layers[0].cellH, layers[0].renderW, layers[0].renderH])')), [12, 12, 12, 12]);
    assert.equal(e.run('canvasLogicalWidth'), 9 * 12);
    assert.equal(e.run('canvasLogicalHeight'), 6 * 12);
    assert.ok(e.elements.get('canvasInfo').textContent.includes('12×12 px'));

    e.elements.get('addLayerBtn').events.click();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].cellW, layers[1].cellH, layers[1].renderW, layers[1].renderH])')), [18, 18, 18, 18]);
    assert.equal(e.elements.get('layerCompactToggle').checked, true);

    e.elements.get('layerPreset12').events.click();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].cellW, layers[1].cellH, layers[1].renderW, layers[1].renderH])')), [12, 12, 12, 12]);
    assert.equal(e.elements.get('layerPreset12').classList.contains('active'), true);

    e.elements.get('layerSquareToggle').checked = true;
    wInput.value = '10';
    wInput.events.change({ target: wInput });
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].cellW, layers[1].cellH, layers[1].renderW, layers[1].renderH])')), [10, 10, 10, 10]);
});

test('spaced layers can be compacted in one click and custom brushes can match layer step size', () => {
    const e = editor();
    const compactToggle = e.elements.get('layerCompactToggle');
    compactToggle.checked = false;
    compactToggle.events.change({ target: compactToggle });

    const wInput = e.elements.get('layerWInput');
    const hInput = e.elements.get('layerHInput');
    wInput.value = '12';
    wInput.events.change({ target: wInput });
    hInput.value = '12';
    hInput.events.change({ target: hInput });
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[0].cellW, layers[0].cellH, layers[0].renderW, layers[0].renderH])')), [18, 18, 12, 12]);
    assert.equal(e.elements.get('layerSpacingBadge').dataset.state, 'spaced');
    assert.equal(e.elements.get('compactLayerBtn').hidden, false);
    assert.ok(e.elements.get('canvasInfo').textContent.includes('12×12 tile / 18×18 step'));

    e.elements.get('compactLayerBtn').events.click();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[0].cellW, layers[0].cellH, layers[0].renderW, layers[0].renderH])')), [12, 12, 12, 12]);
    assert.equal(e.elements.get('layerSpacingBadge').dataset.state, 'compact');
    assert.equal(e.elements.get('compactLayerBtn').hidden, true);
    assert.equal(compactToggle.checked, true);

    e.run(`addBrushObj('Q', 'texture', 'data:image/png;base64,14x14,slot.png', 'slot.png', '', '', { width: 14, height: 14 }); render();`);
    assert.equal(e.elements.get('matchBrushSizeBtn').hidden, false);
    e.elements.get('matchBrushSizeBtn').events.click();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[0].cellW, layers[0].cellH, layers[0].renderW, layers[0].renderH])')), [14, 14, 14, 14]);
    assert.equal(e.elements.get('matchBrushSizeBtn').hidden, true);
});

test('smaller layer grids automatically fit the largest layer area for painting, reload, and DSL export', () => {
    const e = editor();
    e.run('resizeGrid(10, 7)');
    e.elements.get('addLayerBtn').events.click();
    e.elements.get('layerPreset12').events.click();
    assert.equal(e.run('layerFittedCols(layers[1])'), 15);
    assert.equal(e.run('layerFittedRows(layers[1])'), 10);
    assert.ok(e.elements.get('canvasInfo').textContent.includes('15 × 10 cells · 12×12 px'));

    // Paint near the far bottom-right of the 180×126 canvas (cell 14, 9 on the 12×12 layer).
    const canvas = e.elements.get('gridCanvas');
    canvas.clientWidth = 360;
    canvas.clientHeight = 252;
    canvas.events.mousedown({ button: 0, clientX: 170 * 2 + 1, clientY: 110 * 2 + 1 });
    e.window.events.mouseup({});
    assert.equal(e.run('layers[1].grid[9][14]'), 'M');

    // Exported Kotlin DSL includes the tile at offset (168, 108).
    const dsl = e.elements.get('code-output').value;
    assert.ok(dsl.includes('offsetX = 168'));
    assert.ok(dsl.includes('offsetY = 108'));

    // Round-trip save/load preserves tiles beyond base gridWidth/gridHeight.
    const saved = e.run('JSON.stringify(projectData())');
    e.run(`loadProject(${saved})`);
    assert.equal(e.run('layers[1].grid[9][14]'), 'M');

    // 9×9 compact layer fits exact 2× subdivision (20×14) of 10×7 @ 18×18.
    e.run('currentLayerIndex = 1');
    e.elements.get('layerPreset9').events.click();
    assert.equal(e.run('layerFittedCols(layers[1])'), 20);
    assert.equal(e.run('layerFittedRows(layers[1])'), 14);
});

test('move tool drags normal tile layers with axis lock, center snap, arrow nudge, and presets', () => {
    const e = editor();
    e.elements.get('canvasPreset10x7').events.click();
    assert.equal(e.run('gridWidth'), 10);
    assert.equal(e.run('gridHeight'), 7);
    assert.equal(e.elements.get('canvasPixelSizeBadge').textContent, '180 × 126 px');

    e.elements.get('addLayerBtn').events.click();
    e.elements.get('layerPresetIconSlot').events.click();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].cellW, layers[1].cellH, layers[1].renderW, layers[1].renderH])')), [18, 18, 16, 16]);
    assert.equal(e.elements.get('layerCompactToggle').checked, false);

    // Paint a 2×2 compact 12×12 block (24×24 px) on layer 1, then drag it with Move tool.
    e.elements.get('layerPreset12').events.click();
    e.run("layers[1].grid[0][0] = 'S'; layers[1].grid[0][1] = 'S'; layers[1].grid[1][0] = 'S'; layers[1].grid[1][1] = 'S'; setEditorTool('move');");
    const canvas = e.elements.get('gridCanvas');
    canvas.events.mousedown({ button: 0, clientX: 20, clientY: 20, preventDefault() {} });
    // Zoom is 2x: dragging +40px in clientX, +10px in clientY with Shift locks horizontal (+20px X, 0px Y).
    e.window.events.mousemove({ clientX: 60, clientY: 30, shiftKey: true, altKey: true });
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].offsetX, layers[1].offsetY])')), [20, 0]);
    // Drag near exact center of 180×126 base panel (center of 24×24 box at (78, 51)): within 2px snaps to (78, 51).
    e.window.events.mousemove({ clientX: 20 + 77 * 2, clientY: 20 + 50 * 2, shiftKey: false, altKey: false });
    e.window.events.mouseup({});
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].offsetX, layers[1].offsetY])')), [78, 51]);

    // Arrow keys nudge active layer in Move tool (1px, or 9px with Shift) and undo restores previous position.
    e.window.events.keydown({ key: 'ArrowRight', shiftKey: false, target: {}, preventDefault() {} });
    e.window.events.keydown({ key: 'ArrowDown', shiftKey: true, target: {}, preventDefault() {} });
    e.window.events.keyup({ key: 'ArrowDown' });
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].offsetX, layers[1].offsetY])')), [79, 60]);
    e.elements.get('undoBtn').onclick();
    assert.deepEqual(JSON.parse(e.run('JSON.stringify([layers[1].offsetX, layers[1].offsetY])')), [78, 51]);
});

test('rect fill, hollow border, flood fill, and eyedropper tools work with single-step undo', () => {
    const e = editor();
    e.run('resizeGrid(8, 6); initializeHistory();');
    const canvas = e.elements.get('gridCanvas');
    canvas.clientWidth = canvas.width;
    canvas.clientHeight = canvas.height;
    const cellClient = (cx, cy) => ({ clientX: (cx * 18 + 9) * 2, clientY: (cy * 18 + 9) * 2 });

    // Keyboard shortcut G activates Rect tool; drag 4x4 hollow border with Shift.
    e.window.events.keydown({ key: 'g', target: {}, preventDefault() {} });
    assert.equal(e.run('activeTool'), 'rect');
    e.run("selectBrush('S')");
    assert.equal(e.run('activeTool'), 'rect'); // picking a brush keeps Rect tool active
    canvas.events.mousedown({ button: 0, shiftKey: true, ...cellClient(1, 1), preventDefault() {} });
    e.window.events.mousemove({ shiftKey: true, ...cellClient(4, 4) });
    assert.ok(e.run('rectDrag !== null && rectDrag.hollow === true'));
    e.window.events.mouseup({});
    assert.equal(e.run('rectDrag'), null);
    // Border cells are 'S', interior (2,2)-(3,3) remains ' '.
    assert.equal(e.run("layers[0].grid[1][1]"), 'S');
    assert.equal(e.run("layers[0].grid[4][4]"), 'S');
    assert.equal(e.run("layers[0].grid[2][2]"), ' ');
    assert.equal(e.run("layers[0].grid[3][3]"), ' ');
    // Single-step undo clears the entire 12-cell border, redo restores it.
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run("layers[0].grid[1][1]"), ' ');
    e.elements.get('redoBtn').onclick();
    assert.equal(e.run("layers[0].grid[1][1]"), 'S');

    // Keyboard shortcut F activates Flood Fill; fill inside the 2x2 hollow pocket with 'M'.
    e.window.events.keydown({ key: 'f', target: {}, preventDefault() {} });
    assert.equal(e.run('activeTool'), 'fill');
    e.run("selectBrush('M')");
    assert.equal(e.run('activeTool'), 'fill');
    canvas.events.mousedown({ button: 0, ...cellClient(2, 2), preventDefault() {} });
    assert.equal(e.run("layers[0].grid[2][2]"), 'M');
    assert.equal(e.run("layers[0].grid[3][3]"), 'M');
    assert.equal(e.run("layers[0].grid[0][0]"), ' '); // did not leak outside the border
    e.elements.get('undoBtn').onclick();
    assert.equal(e.run("layers[0].grid[2][2]"), ' ');
    e.elements.get('redoBtn').onclick();
    assert.equal(e.run("layers[0].grid[3][3]"), 'M');

    // Keyboard shortcut I activates Eyedropper; sample isolated 's', autotile 'M', and empty ' '.
    e.run("layers[0].grid[0][0] = 's';");
    e.window.events.keydown({ key: 'i', target: {}, preventDefault() {} });
    assert.equal(e.run('activeTool'), 'eyedropper');
    canvas.events.mousedown({ button: 0, ...cellClient(0, 0), preventDefault() {} });
    assert.equal(e.run('currentBrushRaw'), 'S');
    assert.equal(e.elements.get('autotileToggle').checked, false);
    assert.equal(e.run('activeTool'), 'paint');

    e.window.events.keydown({ key: 'i', target: {}, preventDefault() {} });
    canvas.events.mousedown({ button: 0, ...cellClient(2, 2), preventDefault() {} });
    assert.equal(e.run('currentBrushRaw'), 'M');
    assert.equal(e.elements.get('autotileToggle').checked, true);
    assert.equal(e.run('activeTool'), 'paint');

    e.window.events.keydown({ key: 'i', target: {}, preventDefault() {} });
    canvas.events.mousedown({ button: 0, ...cellClient(7, 5), preventDefault() {} });
    assert.equal(e.run('currentBrushRaw'), ' ');
    assert.equal(e.run('activeTool'), 'erase');
});

test('live preview bridge helper posts a valid .dialog ZIP to loopback and rejects remote hosts', async () => {
    const e = editor();
    e.run("layers[0].grid[0][0] = 'M';");

    // Rejects non-loopback remote hosts without calling fetch.
    const rejected = await e.run("sendLivePreviewToServer('https://example.com')");
    assert.equal(rejected.ok, false);
    assert.ok(e.elements.get('livePreviewStatus').textContent.includes('localhost'));

    // Posts valid ZIP bytes to loopback /preview and updates status on success.
    let capturedUrl = null, capturedMethod = null, capturedSize = 0, capturedMagic = 0;
    e.window.fetch = async (url, init) => {
        capturedUrl = url;
        capturedMethod = init.method;
        const raw = new Uint8Array(await init.body.arrayBuffer());
        capturedSize = raw.byteLength;
        capturedMagic = raw[0] | (raw[1] << 8);
        return {
            ok: true,
            status: 200,
            async json() { return { ok: true, screen: 'Screen 1', players: 1, assetsUpdated: false }; }
        };
    };
    const res = await e.run("sendLivePreviewToServer('http://127.0.0.1:41937')");
    assert.equal(res.ok, true);
    assert.equal(capturedUrl, 'http://127.0.0.1:41937/preview');
    assert.equal(capturedMethod, 'POST');
    assert.equal(capturedMagic, 0x4b50); // ZIP 'PK' signature
    assert.ok(capturedSize > 100);
    assert.ok(e.elements.get('livePreviewStatus').textContent.includes('1 player'));

    // Reports clear offline guidance when fetch throws.
    e.window.fetch = async () => { throw new Error('ECONNREFUSED'); };
    const offline = await e.run("sendLivePreviewToServer('http://127.0.0.1:41937')");
    assert.equal(offline.ok, false);
    assert.ok(e.elements.get('livePreviewStatus').textContent.includes('/devbridge'));
});

test('Pixel-Art Texture Studio draws custom textures, supports tools/symmetry/undo, updates brushes, and places image layers', () => {
    const e = editor();
    const pxCanvas = e.elements.get('pxCanvas');
    const pxClient = (x, y) => {
        const cell = e.run('pxState.cellPx');
        return { clientX: x * cell + 2, clientY: y * cell + 2 };
    };
    const px = (x, y) => Array.from(e.run(`pxGetPixel(${x}, ${y})`));

    // Open studio from the Textures panel
    e.run("setEditorTool('paint')");
    e.elements.get('openPixelStudioBtn').events.click();
    assert.equal(e.run('isPixelStudioOpen()'), true);
    assert.equal(e.elements.get('pixelStudioDialog').open, true);

    // Main-editor shortcuts are paused while Pixel Studio owns keyboard shortcuts
    e.window.events.keydown({ key: 'g', target: {}, preventDefault() {} });
    assert.equal(e.run('activeTool'), 'paint'); // main editor unchanged
    assert.equal(e.run('pxState.tool'), 'rect'); // studio tool switched to rect

    // Resize to 12x12, switch to Pencil, enable Mirror X, and plot a pixel
    e.run('pxResizeCanvas(12, 12)');
    assert.equal(e.run('pxState.width'), 12);
    assert.equal(e.run('pxState.height'), 12);
    e.elements.get('pxToolPencilBtn').events.click();
    e.elements.get('pxMirrorX').checked = true;
    e.elements.get('pxMirrorX').events.change({ target: e.elements.get('pxMirrorX') });
    e.run("pxSetColor('#ff5555', 255)");
    pxCanvas.events.mousedown({ button: 0, ...pxClient(1, 1), preventDefault() {} });
    e.window.events.mouseup({});
    assert.deepEqual(px(1, 1), [255, 85, 85, 255]);
    assert.deepEqual(px(10, 1), [255, 85, 85, 255]); // mirrored across 12px width

    // Disable Mirror X, draw a hollow 5x5 Rect (Shift), then flood-fill the interior
    e.elements.get('pxMirrorX').checked = false;
    e.elements.get('pxMirrorX').events.change({ target: e.elements.get('pxMirrorX') });
    e.elements.get('pxToolRectBtn').events.click();
    e.run("pxSetColor('#373737', 255)");
    pxCanvas.events.mousedown({ button: 0, shiftKey: true, ...pxClient(3, 3), preventDefault() {} });
    pxCanvas.events.mousemove({ shiftKey: true, ...pxClient(7, 7) });
    e.window.events.mouseup({});
    assert.deepEqual(px(3, 3), [55, 55, 55, 255]);
    assert.deepEqual(px(5, 5), [0, 0, 0, 0]); // hollow interior

    e.elements.get('pxToolFillBtn').events.click();
    e.run("pxSetColor('#78b7ff', 255)");
    pxCanvas.events.mousedown({ button: 0, ...pxClient(5, 5), preventDefault() {} });
    assert.deepEqual(px(5, 5), [120, 183, 255, 255]);
    assert.deepEqual(px(0, 0), [0, 0, 0, 0]); // did not leak outside

    // Undo / Redo inside Pixel Studio
    e.window.events.keydown({ key: 'z', ctrlKey: true, target: {}, preventDefault() {} });
    assert.deepEqual(px(5, 5), [0, 0, 0, 0]);
    e.window.events.keydown({ key: 'z', ctrlKey: true, shiftKey: true, target: {}, preventDefault() {} });
    assert.deepEqual(px(5, 5), [120, 183, 255, 255]);

    // Eyedropper samples filled pixel and empty pixel
    e.elements.get('pxToolPickerBtn').events.click();
    pxCanvas.events.mousedown({ button: 0, ...pxClient(1, 1), preventDefault() {} });
    assert.equal(e.run('pxState.color'), '#ff5555');
    assert.equal(e.run('pxState.tool'), 'pencil');
    e.elements.get('pxToolPickerBtn').events.click();
    pxCanvas.events.mousedown({ button: 0, ...pxClient(0, 0), preventDefault() {} });
    assert.equal(e.run('pxState.tool'), 'eraser');

    // Resize preserves existing top-left pixels
    e.run('pxResizeCanvas(16, 16)');
    assert.deepEqual(px(1, 1), [255, 85, 85, 255]);
    assert.deepEqual(px(5, 5), [120, 183, 255, 255]);

    // Save as a new Texture Brush
    e.elements.get('pxNameInput').value = 'my_gem_slot';
    e.elements.get('pxSaveBrushBtn').events.click();
    assert.equal(e.run('isPixelStudioOpen()'), false);
    assert.equal(e.run('customBrushes.length'), 1);
    const saved = e.run('customBrushes[0]');
    assert.equal(saved.filename, 'my_gem_slot.png');
    assert.equal(saved.width, 16);
    assert.equal(saved.height, 16);
    assert.ok(saved.content.startsWith('data:image/png;base64,'));
    assert.ok(saved.font && saved.glyph);
    // Included cleanly in resource pack output
    const packFiles = Array.from(e.run('assetPackFiles().map(f => f[0])'));
    assert.ok(packFiles.some(n => n.endsWith('.png') && n.includes('my_gem_slot')));

    // Editing the brush exposes the studio edit button and updates in-place keeping char & assetId
    e.run('editBrush(customBrushes[0])');
    assert.equal(e.elements.get('editBrushPixelsBtn').hidden, false);
    e.elements.get('editBrushPixelsBtn').events.click();
    assert.equal(e.run('isPixelStudioOpen()'), true);
    e.elements.get('pxTplSlotBtn').events.click();
    e.run('pxResizeCanvas(24, 24)');
    e.elements.get('pxSaveBrushBtn').events.click();
    assert.equal(e.run('customBrushes.length'), 1);
    assert.equal(e.run('customBrushes[0].char'), saved.char);
    assert.equal(e.run('customBrushes[0].assetId'), saved.assetId);
    assert.equal(e.run('customBrushes[0].width'), 24);
    assert.equal(e.run('customBrushes[0].height'), 24);

    // Draw & place as a free-positioned Image Layer
    const beforeLayers = e.run('layers.length');
    e.elements.get('drawImageLayerBtn').events.click();
    assert.equal(e.run('pxState.width'), 32);
    e.elements.get('pxTplPanelBtn').events.click();
    e.elements.get('pxNameInput').value = 'hero_banner';
    e.elements.get('pxSaveImageBtn').events.click();
    assert.equal(e.run('layers.length'), beforeLayers + 1);
    const imgLayer = e.run('layers[layers.length - 1]');
    assert.equal(imgLayer.image, true);
    assert.equal(imgLayer.renderW, 32);
    assert.equal(imgLayer.renderH, 32);
    assert.equal(e.run('activeTool'), 'move');
});

test('generateAllDsl emits the real io.terslenk.dialoGui.dialog.DialoGuiDialogs package', () => {
    const e = editor();
    e.run('addScreen(false)');
    const code = e.run('generateAllDsl()');
    assert.match(code, /io\.terslenk\.dialoGui\.dialog\.DialoGuiDialogs\.registerAll\(editorDialogs\)/);
    assert.match(code, /io\.terslenk\.dialoGui\.dialog\.DialoGuiDialogs\.open\(player, id\)/);
    assert.doesNotMatch(code, /io\.terslenk\.dialoGui\.DialoGuiDialogs/);
});

test('binding export mode generates a typed DialoGuiBundle wrapper across screens and callbacks', () => {
    const e = editor();
    e.run(`
        screens[0].name = 'Shop Menu';
        layers[0].grid[0][0] = 'M';
        layers[0].buttons.push({
            name: 'Buy Sword', x: 0, y: 0, w: 2, h: 1, state: 'normal',
            hover: newHover('custom', 'Buy Diamond Sword'),
            action: newAction('callback', 'buy_sword')
        });
        addScreen(false);
        screens[1].name = 'Confirm Purchase';
        dialogConfig.type = 'confirmation';
        dialogConfig.confirmation.yes.action = newAction('callback', 'confirm_buy');
        switchScreen(0, true);
        exportOptions.mode = 'binding';
        exportOptions.packageName = 'com.acme.shop.ui';
        exportOptions.className = 'ShopUi';
        exportOptions.resourcePath = '/dialogs/shop.dialog';
        updateOutput();
    `);
    const code = e.run('generateDsl().text');
    assert.match(code, /^package com\.acme\.shop\.ui/m);
    assert.match(code, /class ShopUi private constructor\(val bundle: DialoGuiBundle\)/);
    assert.match(code, /SHOP_MENU\("s1", "dialo_gui:screen_1"\)/);
    assert.match(code, /CONFIRM_PURCHASE\(/);
    assert.match(code, /fun onBuySword\(handler: \(BundleActionEvent\) -> Unit\) \{ bundle\.onAction\("buy_sword", handler\) \}/);
    assert.match(code, /fun onConfirmBuy\(handler: \(BundleActionEvent\) -> Unit\) \{ bundle\.onAction\("confirm_buy", handler\) \}/);
    assert.match(code, /const val DEFAULT_RESOURCE_PATH = "\/dialogs\/shop\.dialog"/);
    assert.match(code, /DialoGuiBundle\.fromResource\(ShopUi::class\.java, resourcePath, pack, plugin, icons, catalog, runtime\)/);
    let downloadedName = '', downloadedText = '';
    e.run(`downloadFile = (bytes, type, name) => { globalThis.__dl = { bytes, name }; }; downloadKotlinFile()`);
    downloadedName = e.run('globalThis.__dl.name');
    downloadedText = e.run('globalThis.__dl.bytes');
    assert.equal(downloadedName, 'ShopUi.kt');
    assert.equal(downloadedText, code);
});

test('standalone class export emits a self-contained DialoGuiPack class with LAYER_MAJOR and hitRegion', () => {
    const e = editor();
    e.run(`
        screens[0].name = 'Warp Menu';
        layers[0].grid[0][0] = 'M';
        layers[0].grid[0][1] = 'M';
        layers[0].buttons.push({
            name: 'Spawn', x: 0, y: 0, w: 2, h: 1, state: 'normal',
            hover: newHover('custom', 'Teleport to Spawn'),
            action: newAction('callback', 'warp_spawn')
        });
        exportOptions.mode = 'class';
        exportOptions.packageName = 'com.acme.warps';
        exportOptions.className = 'WarpMenuDialog';
        updateOutput();
    `);
    const code = e.run('generateDsl().text');
    assert.match(code, /^package com\.acme\.warps/m);
    assert.match(code, /class WarpMenuDialog\(/);
    assert.match(code, /private val pack: DialoGuiPack/);
    assert.match(code, /renderOrder = GridRenderOrder\.LAYER_MAJOR/);
    assert.match(code, /interactionMode = GridInteractionMode\.REGIONS/);
    assert.match(code, /autoTile\('M', pack\.mainFieldTileset\)/);
    assert.match(code, /hitRegion\("btn-spawn-0", 0, 0, 36, 18, priority = 50, enabled = true, click = editorClick\("warp_spawn"\)/);
    assert.match(code, /fun buildDialog\(\): Dialog = pack\.gui\.buildDialog\(/);
    assert.match(code, /fun open\(player: Player\)/);
    assert.doesNotMatch(code, /StyledTileset/);
    assert.doesNotMatch(code, /guiBuilder/);
});

test('unified .dialog bundle packages multi-screen project, editable editor-project.json, labels, and typed binding', async () => {
    const e = editor();
    e.run(`
        screens[0].name = 'Home';
        layers[0].grid[0][0] = 'M';
        labels.push({ text: 'Welcome', x: 10, y: 12, size: 8, color: '#ffffff', maxW: 0, align: 'left' });
        addScreen(false);
        screens[1].name = 'Settings';
        layers[0].grid[0][0] = 'S';
        labels.push({ text: 'Options', x: 10, y: 12, size: 8, color: '#ffffff', maxW: 0, align: 'left' });
        switchScreen(0, true);
        exportOptions.className = 'HomeMenuDialog';
        globalThis.__unified = buildUnifiedBundleBytes();
    `);
    const zipBuf = Buffer.from(await e.run('globalThis.__unified.arrayBuffer()'));
    const entries = new Map();
    for (let pos = 0; pos + 30 <= zipBuf.length && zipBuf.readUInt32LE(pos) === 0x04034b50;) {
        const size = zipBuf.readUInt32LE(pos + 18);
        const nameLen = zipBuf.readUInt16LE(pos + 26);
        const extraLen = zipBuf.readUInt16LE(pos + 28);
        const name = zipBuf.subarray(pos + 30, pos + 30 + nameLen).toString('utf8');
        const start = pos + 30 + nameLen + extraLen;
        entries.set(name, zipBuf.subarray(start, start + size));
        pos = start + size;
    }
    const names = [...entries.keys()];
    assert.ok(names.includes('editor-project.json'), 'missing editor-project.json');
    assert.ok(names.includes('screens.json'), 'missing screens.json');
    assert.ok(names.includes('dialog.json'), 'missing dialog.json');
    assert.ok(names.includes('HomeMenuDialog.kt'), 'missing typed Kotlin binding');
    const screensDoc = JSON.parse(entries.get('screens.json').toString('utf8'));
    assert.equal(screensDoc.screens.length, 2);
    assert.equal(screensDoc.screens[0].name, 'Home');
    assert.equal(screensDoc.screens[1].name, 'Settings');
    assert.ok(names.includes(`assets/dialo_gui/font/${screensDoc.screens[0].labelFont}.json`));
    assert.ok(names.includes(`assets/dialo_gui/font/${screensDoc.screens[1].labelFont}.json`));
    const reopened = await e.run(`studioReadProjectFile({ name: 'home.dialog', arrayBuffer: () => globalThis.__unified.arrayBuffer() })`);
    assert.equal(reopened.version, 3);
    assert.equal(reopened.screens.length, 2);
});
