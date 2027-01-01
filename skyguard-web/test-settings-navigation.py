"""Offline settings smoke test. Run with Playwright and Chromium or BROWSER_CHANNEL=msedge."""
import os
from playwright.sync_api import sync_playwright
from pathlib import Path
with sync_playwright() as pw:
    b=pw.chromium.launch(channel=os.environ.get('BROWSER_CHANNEL'),headless=True)
    for minimum in [False,True]:
        p=b.new_page(viewport={'width':360,'height':780},service_workers='block')
        p.set_default_timeout(8000);p.set_default_navigation_timeout(50000)
        def local(route):
            name=route.request.url.split('?')[0].split('/')[-1] or 'index.html'
            f=Path(__file__).resolve().parent/name
            types = {'mjs':'text/javascript', 'js':'text/javascript', 'html':'text/html; charset=utf-8', 'css':'text/css'}
            if f.is_file():
                route.fulfill(body=f.read_bytes(),content_type=types.get(f.suffix[1:],'application/json'))
            else:route.abort()
        p.route('**/*',local)
        errors=[]
        p.on('pageerror',lambda e:errors.append(e.stack[:350]))
        if minimum:p.add_init_script("localStorage.setItem('skyobs-modules-v1','[]')")
        p.goto('https://skyobs.fly/',wait_until='domcontentloaded')
        try:
            if not minimum:
                p.locator('#demo').click()
                p.reload(wait_until='domcontentloaded')
            for tab in ['wallet','search','boards','flights']:
                p.locator('[data-tab-btn="'+tab+'"]').click()
                assert p.locator('body').get_attribute('data-tab')==tab,tab
            p.locator('#custom').click()
            for idx,dlg in [(1,'keys'),(2,'dataHub'),(3,'directory'),(0,'builder'),(1,'keys')]:
                p.locator('dialog[open] .settingsHubTabs button').nth(idx).click()
                p.locator('#'+dlg+'[open]').wait_for()
            assert p.locator('#apply').is_visible()!=minimum
            assert p.locator('#keyBackup').is_visible()
            if minimum:
                p.locator('#sourceChips button').click()
                p.locator('#builder[open]').wait_for()
            assert not errors, errors
        finally:
            p.close()
    b.close()
