// Linked component/state model. Source screens stay editable in the original layer workspace.
let studioProject = { version: 1, components: [], layouts: {}, variables: {}, callbacks: [] };
let studioSelection = null, studioPreview = {}, studioPreviewMode = 'normal', studioDrag = null;
const STUDIO_KINDS = ['component', 'button', 'toggle', 'range', 'text', 'select', 'items'];
const studioClone = value => JSON.parse(JSON.stringify(value));
const studioId = () => 'n' + Math.random().toString(36).slice(2, 10);
const studioKey = value => /^[A-Za-z][A-Za-z0-9_-]{0,63}$/.test(value);
function studioNodes(id = screens[activeScreen].id) { return studioProject.layouts[id] ||= []; }
function studioVars(id = screens[activeScreen].id) { return studioProject.variables[id] ||= {}; }
function studioDefaults(kind) {
    const id = studioId();
    return { id, kind, x: 12, y: 12, width: kind === 'items' ? 144 : 132, height: kind === 'items' ? 36 : 28,
        z: 0, visible: true, enabled: true, label: ({ button: 'Button', toggle: 'Enabled', range: 'Volume', text: 'Search', select: 'Mode', items: 'Items' })[kind] || 'Component',
        tooltip: '', bind: '', action: 'none', target: '', component: '', asset: '', selectedAsset: '', disabledAsset: '',
        leftAsset: '', middleAsset: '', rightAsset: '', rule: 'normal', min: 0, max: 100, step: 5,
        options: ['quiet', 'normal', 'loud'], source: 'static', columns: 8, rows: 2,
        items: ['minecraft:diamond', 'minecraft:emerald', 'minecraft:gold_ingot'], queryBind: 'query', pageBind: 'page' };
}
function validateStudio(value, projectScreens = screens, brushes = customBrushes) {
    const data = studioClone(value || { version: 1, components: [], layouts: {}, variables: {}, callbacks: [] });
    const fail = message => { throw Error('Components: ' + message); };
    if (data.version !== 1 || !Array.isArray(data.components) || !data.layouts || !data.variables || !Array.isArray(data.callbacks)) fail('invalid project model');
    if (data.components.length > 64 || data.callbacks.length > 128) fail('too many definitions');
    const screenIds = new Set(projectScreens.map(s => s.id)), assets = new Set(brushes.filter(b => b.type === 'texture').map(b => b.assetId));
    const components = new Map();
    for (const c of data.components) {
        if (typeof c.name !== 'string' || !c.name.trim()) fail('component needs a name');
        if (!studioKey(c.id) || components.has(c.id) || !screenIds.has(c.screenId)) fail('invalid or duplicate component ' + c.id);
        components.set(c.id, c.screenId);
    }
    if (new Set(data.callbacks).size !== data.callbacks.length || data.callbacks.some(id => !studioKey(id))) fail('invalid callback IDs');
    for (const [sid, vars] of Object.entries(data.variables)) {
        if (!screenIds.has(sid) || !vars || Array.isArray(vars) || Object.keys(vars).length > 128) fail('invalid state owner');
        for (const [key, value] of Object.entries(vars)) if (!studioKey(key) || !['string','number','boolean'].includes(typeof value) || typeof value === 'number' && !Number.isFinite(value)) fail('invalid state ' + key);
    }
    for (const [sid, nodes] of Object.entries(data.layouts)) {
        if (!screenIds.has(sid) || !Array.isArray(nodes) || nodes.length > 256) fail('invalid screen layout');
        const ids = new Set(), vars = data.variables[sid] || {};
        for (const n of nodes) {
            if (!studioKey(n.id) || ids.has(n.id) || !STUDIO_KINDS.includes(n.kind)) fail('invalid or duplicate node ID');
            ids.add(n.id);
            if (![n.x,n.y,n.width,n.height,n.z].every(Number.isFinite) || ![n.x,n.y,n.width,n.height,n.z].every(Number.isInteger) || n.x < 0 || n.y < 0 || n.x + n.width > 1016 || n.y + n.height > 2048 || n.width < 12 || n.height < 16 || Math.abs(n.z) > 1000) fail('invalid bounds on ' + n.id);
            if (typeof n.visible !== 'boolean' || typeof n.enabled !== 'boolean' || typeof n.label !== 'string' || typeof n.tooltip !== 'string') fail('invalid flags/label');
            for (const key of ['asset','selectedAsset','disabledAsset','leftAsset','middleAsset','rightAsset']) if (n[key] && !assets.has(n[key])) fail('unknown asset ' + n[key]);
            if (!['normal','selected','edge','neighbors','order'].includes(n.rule)) fail('unknown sprite rule');
            if (['button','toggle'].includes(n.kind) && (n.width>512||n.height>128||!n.label.trim()&&!n.tooltip.trim())) fail('button bounds/label do not fit the shared control API');
            if (n.kind === 'component' && !components.has(n.component)) fail('missing component ' + n.component);
            if (n.bind && !(n.bind in vars)) fail('missing state ' + n.bind);
            if (['toggle','range','text','select'].includes(n.kind)) {
                const type = n.kind === 'toggle' ? 'boolean' : n.kind === 'range' ? 'number' : 'string';
                if (!n.bind || typeof vars[n.bind] !== type) fail(n.kind + ' needs ' + type + ' state');
            }
            if (n.kind === 'range' && (![n.min,n.max,n.step].every(Number.isFinite) || n.min >= n.max || n.step <= 0 || n.step > n.max-n.min || vars[n.bind] < n.min || vars[n.bind] > n.max || Math.abs((vars[n.bind]-n.min)/n.step-Math.round((vars[n.bind]-n.min)/n.step)) > .0001)) fail('invalid slider range/initial value');
            if (n.kind === 'select' && (!Array.isArray(n.options) || !n.options.length || new Set(n.options).size !== n.options.length || n.options.some(x => typeof x !== 'string' || !x) || !n.options.includes(vars[n.bind]))) fail('invalid select options');
            if (!['none','increment','toggle','clear','navigate','callback','next','previous','search','inspect'].includes(n.action)) fail('unknown action');
            if (['increment','next','previous'].includes(n.action) && typeof vars[n.target] !== 'number') fail('action needs numeric state');
            if (n.action === 'toggle' && typeof vars[n.target] !== 'boolean') fail('action needs Boolean state');
            if (['clear','search'].includes(n.action) && typeof vars[n.target] !== 'string') fail('action needs text state');
            if (n.action === 'navigate' && !screenIds.has(n.target)) fail('unknown destination screen');
            if (n.action === 'inspect' && (n.kind!=='items'||n.source!=='catalog')) fail('inspection requires catalog items');
            if (n.action === 'callback' && !data.callbacks.includes(n.target)) fail('undeclared callback ' + n.target);
            if (n.kind === 'items') {
                if (!Number.isInteger(n.columns) || !Number.isInteger(n.rows) || n.columns < 1 || n.rows < 1 || n.columns*n.rows > 256) fail('invalid slot grid');
                if (n.width!==n.columns*18 || n.height!==n.rows*18) fail('item bounds must match the 18px slot grid');
                if (({armor:4,offhand:1,storage:27,hotbar:9}[n.source]||0)>n.columns*n.rows) fail('inventory binding needs more slots');
                if (!['static','catalog','armor','offhand','storage','hotbar'].includes(n.source)) fail('unknown item source');
                if (!Array.isArray(n.items) || n.items.length > 4096 || n.items.some(id => !/^[a-z0-9_.-]+:[a-z0-9/._-]+$/.test(id))) fail('invalid item IDs');
                if (n.source === 'catalog' && (typeof vars[n.queryBind] !== 'string' || typeof vars[n.pageBind] !== 'number')) fail('catalog needs query and page state');
            }
        }
    }
    let visits = 0;
    const visit = (sid, path) => {
        if (++visits > 4096 || path.includes(sid) || path.length > 32) fail('cyclic/deep or excessively expanded component nesting');
        for (const node of data.layouts[sid] || []) if (node.kind === 'component') visit(components.get(node.component), [...path,sid]);
    };
    for (const sid of screenIds) visit(sid, []);
    return data;
}
function studioAdd(kind) {
    const n = studioDefaults(kind), vars = studioVars();
    if (kind === 'component') { n.component = studioProject.components.find(c => c.screenId !== screens[activeScreen].id)?.id || ''; if (!n.component) throw Error('Make another screen reusable first.'); }
    if (['toggle','range','text','select'].includes(kind)) { n.bind = kind + '_' + n.id; vars[n.bind] = ({toggle:false,range:50,text:'',select:'normal'})[kind]; }
    if (kind === 'items') { vars.query ??= ''; vars.page ??= 0; n.bind = 'selected_' + n.id; vars[n.bind] = ''; }
    studioNodes().push(n); studioSelection = n.id; return n;
}
function studioMakeComponent() {
    const screen = screens[activeScreen];
    let component = studioProject.components.find(c => c.screenId === screen.id);
    if (!component) { component = { id: 'component_' + studioId(), screenId: screen.id, name: screen.name }; studioProject.components.push(component); }
    return component;
}
function studioResolved(rootId = screens[activeScreen].id, preview = studioPreview) {
    const project = validateStudio(studioProject), result = [];
    const walk = (sid, path, x, y, z) => {
        const vars = { ...(project.variables[sid] || {}), ...(preview[path] || {}) };
        result.push({ kind: 'source', screenId: sid, path, x, y, z, vars });
        for (const n of project.layouts[sid] || []) {
            if (!n.visible) continue;
            const instance = { ...n, localX:n.x, localY:n.y, x:x+n.x, y:y+n.y, z:z+n.z, path:path+'/'+n.id, ownerPath:path, screenId:sid, vars };
            if (n.kind === 'component') {
                result.push(instance);
                walk(project.components.find(c => c.id === n.component).screenId, instance.path, instance.x, instance.y, instance.z);
            } else result.push(instance);
        }
    };
    walk(rootId, rootId, 0, 0, 0);
    return result.sort((a,b) => a.z-b.z);
}
function studioPreviewAction(node) {
    if (!node.enabled || studioPreviewMode === 'disabled') return;
    const vars = studioPreview[node.ownerPath] ||= { ...node.vars };
    if (node.kind === 'toggle') vars[node.bind] = !vars[node.bind];
    else if (node.action === 'increment') vars[node.target]++;
    else if (['next','previous'].includes(node.action)) {
        const browser=studioNodes(node.screenId).find(n=>n.source==='catalog'&&n.pageBind===node.target);
        const page=browser?studioItemPage({...browser,vars}):null,delta=node.action==='next'?1:-1;
        vars[node.target]=page?Math.max(0,Math.min(page.pages-1,page.page+delta)):Math.max(0,Number(vars[node.target])+delta);
    }
    else if (node.action === 'toggle') vars[node.target] = !vars[node.target];
    else if (node.action === 'clear') { vars[node.target] = ''; studioNodes(node.screenId).filter(n=>n.source==='catalog'&&n.queryBind===node.target).forEach(n=>vars[n.pageBind]=0); }
    else if (node.action === 'navigate') switchScreen(screens.findIndex(s => s.id === node.target));
    return vars;
}
function studioItemPage(node) {
    let items = node.source === 'catalog' ? BUNDLED_ITEM_ICONS.order : node.items;
    if (['armor','offhand','storage','hotbar'].includes(node.source)) return { items: Array(node.columns*node.rows).fill(null), page:0, pages:1, bound:true };
    const query = String(node.vars[node.queryBind] || '').toLowerCase().trim().split(/\s+/).filter(Boolean);
    if (node.source === 'catalog') items = items.filter(id => query.every(word => id.toLowerCase().includes(word)));
    const size = node.columns*node.rows, pages = Math.max(1,Math.ceil(items.length/size));
    const page = Math.max(0,Math.min(pages-1,Math.floor(Number(node.vars[node.pageBind])||0)));
    return { items:items.slice(page*size,(page+1)*size), page, pages, bound:false };
}
function studioBindInventoryJei() {
    const mapping = { 'Armor Items':'armor', 'Offhand Item':'offhand', 'Inventory Items':'storage', 'Hotbar Items':'hotbar', 'JEI items':'catalog' };
    for (const layer of layers) {
        const suffix = Object.keys(mapping).find(key => layer.name.endsWith(key)); if (!suffix) continue;
        const cells = []; layer.grid.forEach((row,y) => row.forEach((ch,x) => { if(ch !== ' ') cells.push({x,y}); }));
        if (!cells.length || studioNodes().some(n => n.sourceLayer === layer.name)) continue;
        const minX=Math.min(...cells.map(c=>c.x)), minY=Math.min(...cells.map(c=>c.y));
        const n=studioAdd('items'); n.source=mapping[suffix]; n.sourceLayer=layer.name; n.label=layer.name;
        n.x=layer.offsetX+minX*layer.cellW; n.y=layer.offsetY+minY*layer.cellH;
        n.columns=Math.max(...cells.map(c=>c.x))-minX+1; n.rows=Math.max(...cells.map(c=>c.y))-minY+1;
        n.width=n.columns*18; n.height=n.rows*18;
        if(n.source==='catalog')n.action='inspect';
    }
    return validateStudio(studioProject);
}
// Split the canonical source into two linked definitions without flattening or moving global geometry.
function studioComposeInventoryJei() {
    stashActive();
    const project=studioClone(projectData()), root=project.screens[project.active], source=root.data;
    const inventory=source.layers.filter(l=>l.name.startsWith('Inventory / ')), jei=source.layers.filter(l=>l.name.startsWith('JEI / '));
    if(source.layers.length!==17||inventory.length!==13||jei.length!==4)throw Error('Open the original 17-layer Inventory + JEI source to compose it.');
    if(project.screens.length>62)throw Error('Two source screens need room in the project (maximum 64).');
    const existing=project.studio.layouts[root.id]||[];
    if(existing.some(n=>!n.sourceLayer))throw Error('Compose before adding unrelated controls to the original screen.');
    const unique=base=>{let id=base,i=2;while(project.screens.some(s=>s.id===id))id=base+'_'+i++;return id;};
    const components=[];
    for(const [kind,sourceLayers,origin,width] of [['inventory',inventory,0,200],['jei',jei,200,160]]) {
        const id=unique(root.id.slice(0,12)+(kind==='inventory'?'_inv':'_jei'));
        const data=studioClone(source);data.layers=studioClone(sourceLayers);
        data.layers.forEach(l=>l.offsetX-=origin);
        data.labels=studioClone(source.labels.filter(l=>kind==='inventory'?l.x<200:l.x>=200));data.labels.forEach(l=>l.x-=origin);
        data.itemBodies=[];data.dialog={...data.dialog,inputs:[]};
        const title=kind==='inventory'?'Inventory':'JEI';
        let externalId='dialo_gui:'+id;while(project.screens.some(s=>s.externalId===externalId))externalId+='_copy';
        project.screens.push({id,name:title,externalId,data});
        const componentId='component_'+id;
        project.studio.components.push({id:componentId,screenId:id,name:title});
        const vars=project.studio.variables[id]={query:'',page:0};
        const nodes=project.studio.layouts[id]=[];
        const mapping={'Armor Items':'armor','Offhand Item':'offhand','Inventory Items':'storage','Hotbar Items':'hotbar','JEI items':'catalog'};
        for(const layer of data.layers){
            const suffix=Object.keys(mapping).find(k=>layer.name.endsWith(k));if(!suffix)continue;
            const old=existing.find(n=>n.sourceLayer===layer.name);
            const cells=[];layer.grid.forEach((row,y)=>row.forEach((ch,x)=>{if(ch!==' ')cells.push({x,y});}));
            if(!cells.length)continue;
            const minX=Math.min(...cells.map(c=>c.x)),minY=Math.min(...cells.map(c=>c.y)),sourceName=mapping[suffix];
            const n=old?studioClone(old):{...studioDefaults('items'),id:'live_'+sourceName,source:sourceName,sourceLayer:layer.name,label:layer.name,bind:'selected_'+sourceName};
            if(old)n.x-=origin;else {n.x=layer.offsetX+minX*layer.cellW;n.y=layer.offsetY+minY*layer.cellH;n.columns=Math.max(...cells.map(c=>c.x))-minX+1;n.rows=Math.max(...cells.map(c=>c.y))-minY+1;n.width=n.columns*18;n.height=n.rows*18;if(sourceName==='catalog')n.action='inspect';}
            Object.assign(vars,project.studio.variables[root.id]||{});vars[n.bind]??='';nodes.push(n);
        }
        components.push({...studioDefaults('component'),id:kind,component:componentId,label:title,x:origin,y:0,width,height:300});
    }
    const blank=studioClone(source.layers[0]);blank.name='Composition';blank.buttons=[];blank.grid=blank.grid.map(row=>row.map(()=>' '));
    root.data={...source,layers:[blank],labels:[],itemBodies:[]};
    project.studio.layouts[root.id]=components;project.studio.variables[root.id]={};
    validateProjectFile(project);loadProject(project);
    return projectData();
}
function studioRuntimeDocument() {
    stashActive(); validateStudio(studioProject);
    const errors=studioExportErrors(); if(errors.length)throw Error(errors.join('\n'));
    return { version:1, studio:studioClone(studioProject), active:screens[activeScreen].id,
        brushes:brushList(), screens:screens.map(s => ({ id:s.id,name:s.name,data:{...studioClone(s.data),renderLayers:studioSourceLayers(s.data).map(l=>({...l,buttons:[]}))} })) };
}
function studioExportErrors() {
    const errors=[];
    for(const screen of screens){
        const data=screen.id===screens[activeScreen].id?screenData():screen.data;
        if(data.labels.some(l=>l.interactive?.enabled))errors.push(screen.name+': migrate interactive labels to component buttons.');
        if(data.itemBodies?.length)errors.push(screen.name+': native item bodies cannot be nested; use Items controls.');
        if(data.dialog?.inputs?.length)errors.push(screen.name+': migrate native fields to component controls before linked export.');
        if(data.labels.some(l=>l.size!==8||l.text.includes('\n')||l.spans?.length))errors.push(screen.name+': linked runtime labels currently require plain single-line 8px text.');
        const bound=new Set((studioProject.layouts[screen.id]||[]).map(n=>n.sourceLayer));
        for(const layer of data.layers){
            const used=new Set(layer.grid.flat());
            if(!bound.has(layer.name)&&data.itemDefs.some(d=>used.has(d.char)))errors.push(screen.name+' / '+layer.name+': bind this item layer before linked export.');
            for(const button of layer.buttons||[]){const a=button.action;if(a?.type==='callback'&&!['jei_prev','jei_next','jei_search','jei_clear'].includes(a.key)&&!studioProject.callbacks.includes(a.key))errors.push('Declare callback '+a.key);if(a&& !['none','callback'].includes(a.type))errors.push(screen.name+': replace legacy '+a.type+' button with a component action.');}
        }
    }
    return [...new Set(errors)];
}
async function studioReadProjectFile(file) {
    if(!file.name.toLowerCase().endsWith('.dialog'))return JSON.parse(await file.text());
    const bytes=new Uint8Array(await file.arrayBuffer());if(bytes.length>64*1024*1024)throw Error('Project bundle is too large.');
    const data=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);let offset=0;
    while(offset+30<=bytes.length&&data.getUint32(offset,true)===0x04034b50){
        const flags=data.getUint16(offset+6,true),method=data.getUint16(offset+8,true),size=data.getUint32(offset+18,true),nameLength=data.getUint16(offset+26,true),extraLength=data.getUint16(offset+28,true);
        const start=offset+30+nameLength+extraLength,end=start+size;if(end>bytes.length||flags&8)throw Error('Unsupported or truncated bundle. Extract editor-project.json and open it.');
        const name=String.fromCharCode(...bytes.slice(offset+30,offset+30+nameLength));
        if(name==='editor-project.json'){if(method!==0)throw Error('Compressed project entry: extract editor-project.json first.');return JSON.parse(await new Blob([bytes.slice(start,end)]).text());}
        offset=end;
    }
    throw Error('This bundle has no editable linked project. Open its original JSON project.');
}
function studioKotlin() {
    return `import io.terslenk.dialoGui.editor.EditorProjectRuntime\nimport io.terslenk.dialoGui.assets.UiAssets\nimport io.terslenk.dialoGui.core.DialoGui\nimport io.terslenk.dialoGui.layout.WidgetFonts\n\n// Load assets before constructing the asset-aware DialoGui context.\nval assets = UiAssets.fromBundle(projectBundle.toPath())\nval gui = DialoGui(assets.context(baseContext))\nval fonts = WidgetFonts(tileAscent)\nval project = EditorProjectRuntime.load(projectBundle, gui, assets, fonts, icons, plugin, catalogItemIds)\n// Build all variants before writing fonts/assets into your resource pack.\nproject.prepareResources()\n// After the player accepts that pack:\nproject.open(player, ${kotlinString(screens[activeScreen].id)})\n// Custom callback IDs are declared in the project and supplied through project.onAction.\n`;
}
