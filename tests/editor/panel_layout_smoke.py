from playwright.sync_api import sync_playwright
from pathlib import Path
# Optional browser-level regression test; requires Python Playwright and Chromium.
html=(Path(__file__).resolve().parents[2] / 'tools/GridEditor.html').read_text(encoding='utf-8')
with sync_playwright() as p:
    browser=p.chromium.launch(headless=True,executable_path='/usr/bin/chromium',args=['--no-sandbox','--disable-dev-shm-usage'])
    for w,h in [(1440,900),(900,620),(700,850),(420,760)]:
        page=browser.new_page(viewport={'width':w,'height':h})
        errors=[];page.on('pageerror',lambda e:errors.append(str(e)))
        page.set_content(html,wait_until='load',timeout=60000)
        state=page.evaluate('''() => {const el=document.querySelector('.app-shell');return [el.classList.contains('left-collapsed'),el.classList.contains('right-collapsed')]}''')
        assert state==[False,False],(w,'unexpected initial state',state)
        def assert_workspace(label):
            values=page.evaluate('''() => {
                let workspace=document.querySelector('.workspace').getBoundingClientRect();
                let shell=document.querySelector('.app-shell').getBoundingClientRect();
                let sidebar=document.querySelector('.sidebar').getBoundingClientRect();
                let inspector=document.querySelector('.inspector').getBoundingClientRect();
                return {width:workspace.width,x:workspace.x,y:workspace.y,right:workspace.right,shellWidth:shell.width,
                    sidebarWidth:sidebar.width,inspectorWidth:inspector.width,inspectorX:inspector.x,inspectorY:inspector.y,
                    toolText:document.getElementById('toggleSidebarBtn').textContent}
            }''')
            assert values['width']>100,(w,label,values)
            assert values['x']>=-1 and values['right']<=max(w,values['shellWidth'])+1,(w,label,values)
            assert not errors,(w,label,errors)
            return values
        a=assert_workspace('initial')
        page.locator('#toggleSidebarBtn').evaluate('(b)=>b.click()')
        x=assert_workspace('hide tools')
        assert x['sidebarWidth']==0 and x['toolText']=='Show tools',(w,x)
        if w<=760: assert x['inspectorY']>=x['y']+1,(w,'inspector not below workspace',x)
        page.locator('#toggleInspectorBtn').evaluate('(b)=>b.click()')
        y=assert_workspace('hide both')
        assert y['inspectorWidth']==0,(w,y)
        page.locator('#toggleSidebarBtn').evaluate('(b)=>b.click()')
        z=assert_workspace('only inspector hidden')
        assert z['sidebarWidth']>0 and z['inspectorWidth']==0,(w,z)
        page.locator('#toggleInspectorBtn').evaluate('(b)=>b.click()')
        v=assert_workspace('restored')
        assert v['sidebarWidth']>0 and v['inspectorWidth']>0,(w,v)
        print(f'{w}px PASS: initial={a["width"]:.0f}px, hide tools={x["width"]:.0f}px, both hidden={y["width"]:.0f}px, restore={v["width"]:.0f}px')
        page.close()
    browser.close()
