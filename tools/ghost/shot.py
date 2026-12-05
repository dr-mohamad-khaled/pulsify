import sys, asyncio
from playwright.sync_api import sync_playwright
shots=[('idle',None,3,{}),('boo','SCARE',.5,{}),('sleep','SLEEP',2.5,{}),('summon',None,2,{'summon':True}),('vanish','VANISH',1.8,{}),('lookL',None,1,{'lookX':-1,'lookY':.3,'lookT':9})]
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
