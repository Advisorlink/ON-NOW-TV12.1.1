import asyncio
from playwright.async_api import async_playwright

async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch()
        for name, w, h in (('land', 844, 390), ('small', 667, 375), ('port', 390, 844)):
            ctx = await b.new_context(viewport={'width': w, 'height': h}, has_touch=True, is_mobile=True)
            page = await ctx.new_page()
            await page.add_init_script("localStorage.kName='Sam';window.sent=[];window.WebSocket=function(){const s={readyState:1,send:m=>sent.push(m),close(){}};setTimeout(()=>s.onopen&&s.onopen(),50);return s}")
            await page.goto('http://127.0.0.1:8765/pad.html')
            await page.wait_for_timeout(400)
            await page.evaluate("document.getElementById('fs').style.display='none';state({p:0,sys:'snes',game:'Super Mario World'})")
            await page.screenshot(path=f'/tmp/retrotest/pad-{name}.png')
            if name == 'land':
                hit = {}
                for t in ('pad-a', 'pad-b', 'pad-x', 'pad-y', 'pad-l', 'pad-r', 'pad-select', 'pad-start'):
                    await page.evaluate("sent.length=0"); bx = await page.locator(f'[data-testid={t}]').bounding_box()
                    await page.touchscreen.tap(bx['x'] + bx['width'] / 2, bx['y'] + bx['height'] / 2); hit[t] = await page.evaluate("sent.filter(m=>m.includes('\"b\"')).map(m=>JSON.parse(m).k+':'+JSON.parse(m).v).join(' ')")
                print(hit)
                await page.evaluate("state({p:1,sys:'nes',game:'Nova the Squirrel'})"); await page.screenshot(path='/tmp/retrotest/pad-nes.png')
            await ctx.close()
        await b.close()

asyncio.run(main())
