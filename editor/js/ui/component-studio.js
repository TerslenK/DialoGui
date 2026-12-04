const studioOriginalProjectData = projectData, studioOriginalLoad = loadProject, studioOriginalValidate = validateProjectFile;
projectData = function () { return { ...studioOriginalProjectData(), studio:studioClone(studioProject) }; };
validateProjectFile = function (data) {
    const validated=studioOriginalValidate(data);
    if (data.studio) validated.studio=validateStudio(data.studio, validated.screens || [], validated.customBrushes || []);
    return validated;
};
loadProject = function (data) {
    const previous=studioProject;
    const parsed=studioOriginalValidate(data);
    studioProject=validateStudio(data.studio, parsed.screens || [], parsed.customBrushes || []);
    try { studioOriginalLoad(data); } catch(error) { studioProject=previous; throw error; }
    studioSelection=null; studioPreview={}; studioRender();
};
function studioTry(action) {
    const before=studioClone(studioProject);
    try { action(); validateStudio(studioProject); updateOutput(); studioRender(); }
    catch(error) { studioProject=before; studioRender(); $('studioStatus').textContent=error.message; $('studioValidation').textContent=error.message; }
}
function studioOpen() { stashActive(); studioRender(); $('studioDialog').showModal(); }
function studioField(parent,label,value,change,options=null,type='text') {
    const row=el('label',{class:'studio-field'},el('span',{text:label}));
    const field=options ? el('select',{},options.map(option=>el('option',{value:typeof option==='string'?option:option.value,text:typeof option==='string'?option:option.text}))) : el('input',{type});
    if(type==='checkbox') field.checked=value; else field.value=value ?? '';
    field.onchange=()=>studioTry(()=>change(type==='checkbox'?field.checked:type==='number'?Number(field.value):field.value));
    row.append(field); parent.append(row); return field;
}
function studioRender() {
    if (!$('studioDialog')) return;
    const screen=screens[activeScreen];
    $('studioScreen').replaceChildren(...screens.map(s=>el('option',{value:s.id,text:s.name}))); $('studioScreen').value=screen.id;
    const library=(target,place)=>{
        target.replaceChildren(...studioProject.components.map(c=>{
            const b=el('button',{text:c.name,class:'studio-library-button',draggable:place});
            b.onclick=()=> place ? studioTry(()=>{const n=studioDefaults('component');n.component=c.id;studioNodes().push(n);studioSelection=n.id;}) : (switchScreen(screens.findIndex(s=>s.id===c.screenId)),studioRender());
            b.ondragstart=e=>e.dataTransfer.setData('text/plain','component:'+c.id); return b;
        }));
    };
    library($('studioLibrary'),false); library($('studioComponents'),true);
    $('studioObjects').replaceChildren(...studioNodes().map(n=>el('button',{class:'studio-object'+(studioSelection===n.id?' selected':''),text:`${n.visible?'':'Hidden · '}${n.label || n.kind} · z${n.z}`,onclick:()=>{studioSelection=n.id;studioRender();}})));
    const properties=$('studioProperties'); properties.replaceChildren();
    const node=studioNodes().find(n=>n.id===studioSelection);
    if(node) {
        studioField(properties,'Label',node.label,v=>node.label=v);
        for(const key of ['x','y','width','height','z']) studioField(properties,key,node[key],v=>node[key]=v,null,'number');
        for(const key of ['visible','enabled']) studioField(properties,key,node[key],v=>node[key]=v,null,'checkbox');
        studioField(properties,'Tooltip',node.tooltip,v=>node.tooltip=v);
        const states=['',...Object.keys(studioVars())];
        studioField(properties,'State binding',node.bind,v=>node.bind=v,states);
        studioField(properties,'Action',node.action,v=>{node.action=v;node.target=({increment:states.find(k=>typeof studioVars()[k]==='number'),toggle:states.find(k=>typeof studioVars()[k]==='boolean'),clear:states.find(k=>typeof studioVars()[k]==='string'),navigate:screens[0]?.id,callback:studioProject.callbacks[0],next:states.find(k=>typeof studioVars()[k]==='number'),previous:states.find(k=>typeof studioVars()[k]==='number'),search:states.find(k=>typeof studioVars()[k]==='string')})[v]||'';},['none','increment','toggle','clear','navigate','callback','next','previous','search','inspect']);
        studioField(properties,'Action target',node.target,v=>node.target=v,node.action==='navigate'?screens.map(s=>({value:s.id,text:s.name})):node.action==='callback'?['',...studioProject.callbacks]:states);
        const assets=[{value:'',text:'Default'} ,...customBrushes.filter(b=>b.type==='texture').map(b=>({value:brushAssetId(b),text:brushAssetId(b)}))];
        for(const key of ['asset','selectedAsset','disabledAsset']) studioField(properties,key,node[key],v=>node[key]=v,assets);
        if(node.kind==='component') {
            studioField(properties,'Source',node.component,v=>node.component=v,studioProject.components.map(c=>({value:c.id,text:c.name})));
            properties.append(el('button',{text:'Edit linked source',onclick:()=>{const c=studioProject.components.find(c=>c.id===node.component);switchScreen(screens.findIndex(s=>s.id===c.screenId));studioSelection=null;studioRender();}}));
        }
        if(node.kind==='range') for(const key of ['min','max','step']) studioField(properties,key,node[key],v=>node[key]=v,null,'number');
        if(node.kind==='select') studioField(properties,'Options (comma separated)',node.options.join(', '),v=>node.options=v.split(',').map(x=>x.trim()).filter(Boolean));
        if(node.kind==='items') {
            studioField(properties,'Data source',node.source,v=>node.source=v,['static','catalog','armor','offhand','storage','hotbar']);
            for(const key of ['columns','rows']) studioField(properties,key,node[key],v=>{node[key]=v;node.width=node.columns*18;node.height=node.rows*18;},null,'number');
            studioField(properties,'Item IDs (comma separated)',node.items.join(', '),v=>node.items=v.split(',').map(x=>x.trim()).filter(Boolean));
            studioField(properties,'Query state',node.queryBind,v=>node.queryBind=v,states); studioField(properties,'Page state',node.pageBind,v=>node.pageBind=v,states);
            studioField(properties,'Sprite rule',node.rule,v=>node.rule=v,['normal','selected','edge','neighbors','order']);
            for(const key of ['leftAsset','middleAsset','rightAsset']) studioField(properties,key,node[key],v=>node[key]=v,assets);
        }
        properties.append(el('button',{text:'Duplicate',onclick:()=>studioTry(()=>{const copy=studioClone(node);copy.id=studioId();copy.x+=12;copy.y+=12;studioNodes().push(copy);studioSelection=copy.id;})}),el('button',{text:'Delete object',class:'danger',onclick:()=>studioTry(()=>{studioProject.layouts[screen.id]=studioNodes().filter(n=>n.id!==node.id);studioSelection=null;})}));
    } else properties.append(el('p',{class:'hint',text:'Choose an object, or drag a control onto the canvas.'}));
    const vars=$('studioVariables'); vars.replaceChildren();
    Object.entries(studioVars()).forEach(([key,value])=>studioField(vars,key,value,v=>studioVars()[key]=v,null,typeof value==='boolean'?'checkbox':typeof value==='number'?'number':'text'));
    $('studioCallbacks').value=studioProject.callbacks.join(', ');
    try { validateStudio(studioProject);const errors=studioExportErrors();$('studioValidation').textContent=errors.length?errors.join('\n'):'Ready to export.\nNative fields use a separate form.\nCustom callbacks require declared plugin handlers.'; studioDraw(); studioNativeFields(); }
    catch(error) {$('studioValidation').textContent=error.message;}
}
function studioSourceLayers(data) {
    const backup=[layers,itemDefs,gridWidth,gridHeight];
    try { layers=data.layers;itemDefs=data.itemDefs;gridWidth=data.gridWidth;gridHeight=data.gridHeight;return drawLayers(); }
    finally {[layers,itemDefs,gridWidth,gridHeight]=backup;}
}
function studioDrawSource(g,entry) {
    const source=screens.find(s=>s.id===entry.screenId), data=entry.screenId===screens[activeScreen].id?screenData():source.data;
    const bound=new Set((studioProject.layouts[entry.screenId]||[]).map(n=>n.sourceLayer).filter(Boolean));
    for(const l of studioSourceLayers(data)) {
        if(!l.visible || bound.has(l.name))continue;
        l.grid.forEach((row,y)=>row.forEach((ch,x)=>{
            if(ch===' ')return;
            const px=entry.x+l.offsetX+x*l.cellW+(l.cellW-l.renderW)/2,py=entry.y+l.offsetY+y*l.cellH+(l.cellH-l.renderH)/2;
            const brush=customBrushes.find(b=>b.char===ch), item=data.itemDefs.find(i=>i.char===ch);
            if(brush?.imageObj)g.drawImage(brush.imageObj,px,py,l.renderW,l.renderH);
            else if(item)drawNativeItem(g,item.id,px,py,l.renderW,l.renderH);
            else if('MSms'.includes(ch)){const coords=MASK_TO_COORD[calculateMask(l.grid,x,y,ch)]||[2,5];g.drawImage(ch.toUpperCase()==='M'?imgMain:imgSub,coords[0]*TILE_SIZE,coords[1]*TILE_SIZE,TILE_SIZE,TILE_SIZE,px,py,l.renderW,l.renderH);}
        }));
    }
    const browser=(studioProject.layouts[entry.screenId]||[]).find(n=>n.source==='catalog');
    const page=browser?studioItemPage({...browser,vars:entry.vars}):null;
    for(const original of data.labels||[]){
        const l={...original};if(page&&/^\d+\/\d+$/.test(l.text))l.text=`${page.page+1}/${page.pages}`;
        if(browser&&l.text==='Search...')l.text=String(entry.vars[browser.queryBind]||'Search...');
        const bounds=labelBounds(l);g.drawImage(labelBitmap(l),entry.x+l.x,entry.y+l.y,bounds.width,bounds.height);
    }
}
function studioDraw() {
    const c=$('studioCanvas'),g=c.getContext('2d'), entries=studioResolved(), scale=2;
    c.width=Math.min(2200,Math.max(840,...entries.map(n=>(n.x+(n.width||360)+24)*scale)));
    c.height=Math.min(4200,Math.max(640,...entries.map(n=>(n.y+(n.height||320)+24)*scale)));
    g.clearRect(0,0,c.width,c.height);g.save();g.scale(scale,scale);g.imageSmoothingEnabled=false;
    const texture=(id,x,y,w,h,tint=0xffffff)=>{const b=customBrushes.find(b=>brushAssetId(b)===id);if(!b?.imageObj)return false;studioDrawTexture(g,studioTintImage(b.imageObj,tint),x,y,w,h);return true;};
    for(const n of entries) {
        if(n.kind==='source'){studioDrawSource(g,n);continue;}
        if(['range','text','select'].includes(n.kind)) continue;
        const selected=studioPreviewMode==='selected'||studioPreviewMode==='active'||Boolean(n.vars[n.bind])&&n.kind==='toggle';
        const disabled=!n.enabled||studioPreviewMode==='disabled';
        const asset=disabled?n.disabledAsset||n.asset:selected?n.selectedAsset||n.asset:n.asset;
        if(n.kind==='items') {
            const page=studioItemPage(n);
            for(let i=0;i<n.columns*n.rows;i++){
                const x=n.x+i%n.columns*18,y=n.y+Math.floor(i/n.columns)*18,id=page.items[i];
                const picked=n.vars[n.bind]===id || ['selected','active'].includes(studioPreviewMode);
                let sprite=disabled?n.disabledAsset||n.asset:picked?n.selectedAsset||n.asset:n.asset;
                if(n.rule==='edge'&&!picked) sprite=(i===0?n.leftAsset:i===page.items.length-1?n.rightAsset:n.middleAsset)||sprite;
                if(id && n.rule==='neighbors'&&!n.asset){
                    const occupancy=Array.from({length:n.rows},(_,r)=>Array.from({length:n.columns},(_,col)=>page.items[r*n.columns+col]?'M':' '));
                    const coords=MASK_TO_COORD[calculateMask(occupancy,i%n.columns,Math.floor(i/n.columns),'M')]||[2,5];
                    g.drawImage(imgMain,coords[0]*TILE_SIZE,coords[1]*TILE_SIZE,TILE_SIZE,TILE_SIZE,x,y,18,18);
                }
                const tint=picked?0x8bdf9b:n.rule==='order'&&i%2===1?0xa8c7ff:0xffffff;
                if(id)texture(sprite,x,y,18,18,tint);
                if(id){const icon=document.createElement('canvas');icon.width=icon.height=16;drawNativeItem(icon.getContext('2d'),id,0,0,16,16);g.drawImage(studioTintImage(icon,tint),x+1,y+1,16,16);}
                else if(page.bound){g.fillStyle='#8ebcb5';g.font='7px monospace';g.fillText('·',x+7,y+12);}
                if($('studioDebug').checked){g.strokeStyle='#8ebcb5';g.strokeRect(x,y,18,18);}
            }
            g.fillStyle='#bac4d2';g.font='7px monospace';g.fillText(page.bound?'Live player slots':`${page.page+1}/${page.pages}`,n.x,n.y+n.rows*18+9);
        } else if(n.kind!=='component') {
            const tint=disabled?0x666666:selected?0x8bdf9b:0xffffff;
            if(!texture(asset,n.x,n.y,n.width,n.height,tint)){
                const tile=document.createElement('canvas');tile.width=tile.height=TILE_SIZE;
                const coords=MASK_TO_COORD[0]||[2,5];tile.getContext('2d').drawImage(imgMain,coords[0]*TILE_SIZE,coords[1]*TILE_SIZE,TILE_SIZE,TILE_SIZE,0,0,TILE_SIZE,TILE_SIZE);
                studioDrawTexture(g,studioTintImage(tile,tint),n.x,n.y,n.width,n.height);
            }
            const label={text:n.label+(n.bind?': '+n.vars[n.bind]:''),size:8,color:disabled?'#999999':'#ffffff',align:'center',maxW:n.width-8,x:0,y:0};
            const bounds=labelBounds(label);g.drawImage(labelBitmap(label),n.x+4,n.y+Math.floor((n.height-8)/2),bounds.width,bounds.height);

        }
        if($('studioDebug').checked || studioSelection===n.id){g.strokeStyle=studioSelection===n.id?'#ffd36e':'#558c94';g.strokeRect(n.x,n.y,n.width,n.height);g.fillStyle='#c4dcdf';g.font='6px monospace';g.fillText(`z${n.z} · ${n.x},${n.y}`,n.x,n.y-2);}
    }
    g.restore();
    $('studioStatus').textContent=studioPreviewMode==='hovered'?'Hover shows tooltips; runtime hover skin changes are not supported.':'Drag objects to position them. Double-click to simulate an action. Native inputs are below.';
}
let studioDraftFields=[];
function studioNativeFields() {
    const target=$('studioNative');target.replaceChildren();studioDraftFields=[];
    for(const n of studioResolved()) {
        if(!['range','text','select'].includes(n.kind)&&!(n.kind==='items'&&n.source==='catalog'))continue;
        const bind=n.kind==='items'?n.queryBind:n.bind;
        const field=n.kind==='select'?el('select',{},n.options.map(v=>el('option',{value:v,text:v}))):el('input',{type:n.kind==='range'?'range':'text',min:n.min,max:n.max,step:n.step});
        field.value=n.vars[bind]??'';field.disabled=!n.enabled;
        const output=el('output',{text:String(field.value)});field.oninput=()=>output.textContent=field.value;
        target.append(el('label',{class:'studio-field'},el('span',{text:n.label+' · '+n.path}),field,output));
        studioDraftFields.push({node:n,bind,field});
        if(n.kind==='items') target.append(el('button',{text:'Previous',onclick:()=>{const v=studioPreview[n.ownerPath]||={...n.vars};v[n.pageBind]=Math.max(0,Number(v[n.pageBind])-1);studioRender();}}),el('button',{text:'Next',onclick:()=>{const v=studioPreview[n.ownerPath]||={...n.vars};v[n.pageBind]=Math.min(studioItemPage({...n,vars:v}).pages-1,Number(v[n.pageBind])+1);studioRender();}}));
    }
}
function studioExport() {
    validateStudio(studioProject);
    const doc=studioRuntimeDocument();
    const files=assetPackFiles().filter(([path])=>path!=='pack.mcmeta');
    files.push(['editor-project.json',JSON.stringify(projectData(),null,2)],['ui-project.json',JSON.stringify(doc,null,2)],['layout.kt',studioKotlin()],['README.txt','Open editor-project.json in GridEditor to continue editing. Runtime: EditorProjectRuntime.load(bundle,...). The legacy DialogParser cannot load this linked project. Use the generated layout.kt bootstrap. Register custom callbacks through onAction before open. Prepare resources before zipping fonts and named assets. Native inputs commit through a separate form.']);
    downloadFile(zipFiles(files),'application/zip','component-project.dialog');
}
$('studioOpen').onclick=studioOpen;$('studioLaunch').onclick=studioOpen;
$('studioClose').onclick=()=>$('studioDialog').close();
$('studioSource').onclick=()=>$('studioDialog').close();
$('studioMake').onclick=()=>studioTry(studioMakeComponent);
$('studioCompose').onclick=()=>studioTry(studioComposeInventoryJei);
$('studioBind').onclick=()=>studioTry(studioBindInventoryJei);
$('studioSave').onclick=()=>{try{studioExport();}catch(e){$('studioValidation').textContent=e.message;}};
$('studioScreen').onchange=()=>{switchScreen(screens.findIndex(s=>s.id===$('studioScreen').value));studioSelection=null;studioRender();};
$('studioState').onchange=()=>{studioPreviewMode=$('studioState').value;studioDraw();};
$('studioDebug').onchange=studioDraw;
$('studioResetPreview').onclick=()=>{studioPreview={};studioRender();};
$('studioApply').onclick=()=>{for(const {node,bind,field} of studioDraftFields){if(!node.enabled)continue;const v=studioPreview[node.ownerPath]||={...node.vars};v[bind]=node.kind==='range'?Number(field.value):field.value;if(node.kind==='items')v[node.pageBind]=0;}studioRender();};
$('studioVarAdd').onclick=()=>studioTry(()=>{const key=$('studioVarName').value.trim();if(!studioKey(key)||key in studioVars())throw Error('Use a new state name (letters, digits, _, -).');studioVars()[key]=({string:'',number:0,boolean:false})[$('studioVarType').value];});
$('studioCallbacks').onchange=()=>studioTry(()=>studioProject.callbacks=$('studioCallbacks').value.split(',').map(x=>x.trim()).filter(Boolean));
for(const kind of STUDIO_KINDS.filter(k=>k!=='component')){const b=el('button',{text:kind==='range'?'Native slider':kind,draggable:true,onclick:()=>studioTry(()=>studioAdd(kind))});b.ondragstart=e=>e.dataTransfer.setData('text/plain',kind);$('studioPalette').append(b);}
const studioPoint=e=>{const box=$('studioCanvas').getBoundingClientRect();return{x:Math.round((e.clientX-box.left)/2),y:Math.round((e.clientY-box.top)/2)};};
$('studioCanvas').ondragover=e=>e.preventDefault();
$('studioCanvas').ondrop=e=>{e.preventDefault();studioTry(()=>{const value=e.dataTransfer.getData('text/plain'),p=studioPoint(e);let n;if(value.startsWith('component:')){n=studioDefaults('component');n.component=value.substring(10);studioNodes().push(n);}else if(STUDIO_KINDS.includes(value))n=studioAdd(value);else return;n.x=p.x;n.y=p.y;studioSelection=n.id;});};
$('studioCanvas').onmousedown=e=>{const p=studioPoint(e);const n=[...studioNodes()].sort((a,b)=>b.z-a.z).find(n=>n.visible&&p.x>=n.x&&p.y>=n.y&&p.x<n.x+n.width&&p.y<n.y+n.height);if(n){studioSelection=n.id;studioDrag={id:n.id,x:n.x,y:n.y,start:p};studioRender();}};
$('studioCanvas').onmousemove=e=>{const p=studioPoint(e);if(studioDrag){const n=studioNodes().find(n=>n.id===studioDrag.id);if(n){n.x=Math.max(0,Math.min(1016-n.width,studioDrag.x+p.x-studioDrag.start.x));n.y=Math.max(0,Math.min(2048-n.height,studioDrag.y+p.y-studioDrag.start.y));studioDraw();}}else{const n=studioResolved().reverse().find(n=>n.kind!=='source'&&p.x>=n.x&&p.x<n.x+n.width&&p.y>=n.y&&p.y<n.y+n.height);$('studioCanvas').title=n?`${n.tooltip||n.label}\nLocal: ${n.localX}, ${n.localY} · Global: ${n.x}, ${n.y}\n${n.path}`:'';}};
window.addEventListener('mouseup',()=>{if(studioDrag){studioDrag=null;updateOutput();studioRender();}});
$('studioCanvas').ondblclick=e=>{const p=studioPoint(e),n=studioResolved().reverse().find(n=>n.kind!=='source'&&n.kind!=='component'&&p.x>=n.x&&p.x<n.x+n.width&&p.y>=n.y&&p.y<n.y+n.height);if(!n)return;if(n.kind==='items'&&n.enabled&&studioPreviewMode!=='disabled'){const i=Math.floor((p.y-n.y)/18)*n.columns+Math.floor((p.x-n.x)/18),id=studioItemPage(n).items[i];if(id)(studioPreview[n.ownerPath]||={...n.vars})[n.bind]=id;}else studioPreviewAction(n);studioRender();};
($('sideStructurePane')||$('layerList').parentElement)?.append($('studioStructure'));
studioRender();
$('loadProjectFile').accept='.json,.dialog';
$('loadProjectFile').onchange=async e=>{const file=e.target.files[0];if(!file)return;const epoch=projectEpoch;try{const data=await studioReadProjectFile(file);if(epoch!==projectEpoch)throw Error('Project changed during import; open it again.');loadProject(data);setStatus('Project opened.');}catch(error){setStatus(error.message);}e.target.value='';};
// Extend the initial history snapshot to include the component model without creating a fake edit.
if(editHistory.entries.length===1) initializeHistory();

function studioDrawTexture(g,image,x,y,width,height) {
    const sample=(i,source,target)=>source===target?i:target<source?(i<Math.floor(target/2)?i:i+source-target):(i<Math.floor(source/2)?i:i<=Math.floor(source/2)+target-source?Math.floor(source/2):i-target+source);
    const spans=(source,target)=>{const result=[];let i=0;while(i<target){const from=sample(i,source,target);let end=i+1;while(end<target&&sample(end,source,target)===from+(end-i))end++;result.push([from,i,end-i]);i=end;}return result;};
    for(const [sx,dx,w] of spans(image.naturalWidth||image.width,width))for(const [sy,dy,h] of spans(image.naturalHeight||image.height,height))g.drawImage(image,sx,sy,w,h,x+dx,y+dy,w,h);
}

// Keep the component graph valid when using the original screen controls.
const studioDeleteScreen=deleteScreen, studioAddScreen=addScreen;
deleteScreen=function(){
    const sid=screens[activeScreen].id;
    const definitions=studioProject.components.filter(c=>c.screenId===sid).map(c=>c.id);
    const referenced=Object.entries(studioProject.layouts).some(([owner,nodes])=>owner!==sid&&nodes.some(n=>n.kind==='component'&&definitions.includes(n.component)||n.action==='navigate'&&n.target===sid));
    if(referenced){setStatus('Remove linked instances and navigation actions before deleting their source screen.');return;}
    if(deleteArmed&&screens.length>1){delete studioProject.layouts[sid];delete studioProject.variables[sid];studioProject.components=studioProject.components.filter(c=>c.screenId!==sid);}
    studioDeleteScreen();studioRender();
};
addScreen=function(duplicate){
    const previous=screens[activeScreen].id;studioAddScreen(duplicate);
    if(duplicate){const sid=screens[activeScreen].id;studioProject.layouts[sid]=studioClone(studioNodes(previous));studioProject.variables[sid]=studioClone(studioVars(previous));updateOutput();}
    studioRender();
};
renderScreenTabs();

function studioTintPixels(pixels,tint) {
    const red=(tint>>>16)&255,green=(tint>>>8)&255,blue=tint&255;
    for(let i=0;i<pixels.length;i+=4){pixels[i]=Math.round(pixels[i]*red/255);pixels[i+1]=Math.round(pixels[i+1]*green/255);pixels[i+2]=Math.round(pixels[i+2]*blue/255);}
    return pixels;
}
function studioTintImage(image,tint) {
    if(tint===0xffffff)return image;
    const canvas=document.createElement('canvas');canvas.width=image.naturalWidth||image.width;canvas.height=image.naturalHeight||image.height;
    if(!canvas.width||!canvas.height)return image;
    const ctx=canvas.getContext('2d');ctx.drawImage(image,0,0);const pixels=ctx.getImageData(0,0,canvas.width,canvas.height);
    studioTintPixels(pixels.data,tint);ctx.putImageData(pixels,0,0);return canvas;
}
