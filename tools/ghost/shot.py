import sys, asyncio
from playwright.sync_api import sync_playwright
shots=[('d0',None,1.0,{'music':True}),('d1',None,2.6,{'music':True}),('d2',None,4.8,{'music':True}),('d3',None,7.0,{'music':True}),('d3b',None,6.6,{'music':True}),('d4',None,9.0,{'music':True}),('wakeE',None,1.2,{'spots':[4],'spotI':0,'ph':2,'phT':0,'hold':1e9,'ov':0,'alpha':0,'st':'LURK','x':.2,'z':-.2}),('lurkL','LURK',3.2,{'spots':[0],'spotI':0,'ph':0,'phT':0,'fixX':0}),('lurkR','LURK',3.2,{'spots':[1],'spotI':0,'ph':0,'phT':0}),('lurkT','LURK',3.2,{'spots':[2],'spotI':0,'ph':0,'phT':0}),('lurkB','LURK',3.2,{'spots':[3],'spotI':0,'ph':0,'phT':0,'fixX':0}),('rush','RUSH',.12,{'ov':1,'rushFrom':1,'rushRot':3.14,'lU':0.1,'lV':0.9}),('idle',None,3,{}),('boo','SCARE',.5,{}),('sleep','SLEEP',2.5,{}),('summon',None,2,{'summon':True}),('vanish','VANISH',1.8,{}),('lookL',None,1,{'lookX':-1,'lookY':.3,'lookT':9})]
with sync_playwright() as p:
    b=p.chromium.launch(args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'])
    pg=b.new_page(viewport={'width':760,'height':900})
    import http.server, threading, functools
    h=functools.partial(http.server.SimpleHTTPRequestHandler,directory='site')
    srv=http.server.ThreadingHTTPServer(('127.0.0.1',8123),h); threading.Thread(target=srv.serve_forever,daemon=True).start()
    msgs=[]; pg.on('console',lambda m:msgs.append(m.text)); pg.on('pageerror',lambda e:msgs.append(str(e)))
    pg.goto('http://127.0.0.1:8123/index.html?shot=1'); 
    try: pg.wait_for_function('window.ready===true',timeout=60000)
    except Exception as e: print('ERR',msgs); raise
    only=sys.argv[1:]
    for n,s,t,o in shots:
        if only and n not in only: continue
        pg.evaluate('([s,t,o])=>{location.hash="";return shoot(s,t,o)}',[s,t,o])
        pg.locator('#phone').screenshot(path=f'shot_{n}.png')
    print(msgs[:5]); b.close(); srv.shutdown()
