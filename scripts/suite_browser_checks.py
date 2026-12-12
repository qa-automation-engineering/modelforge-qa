#!/usr/bin/env python3
"""Verify additive CausalQA navigation into the companion workspace on fresh local ports."""
import argparse,pathlib,subprocess,time,urllib.request,json,hashlib,re
from playwright.sync_api import sync_playwright,expect
ROOT=pathlib.Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--jar',type=pathlib.Path,required=True);p.add_argument('--out',type=pathlib.Path,required=True);p.add_argument('--browser');args=p.parse_args();out=args.out.resolve();out.mkdir(parents=True,exist_ok=False)
config=out/'trusted.json';config.write_text(json.dumps(dict(causalqaJar=str(args.jar.resolve()),jarSha256=hashlib.sha256(args.jar.read_bytes()).hexdigest(),variant='REFUND_SHORT')))
a=subprocess.Popen(['java','-Xmx512m','-jar',str(args.jar.resolve()),'serve','--store',str(out/'causal-evidence'),'--port','18780'],stdout=(out/'causal.log').open('w'),stderr=subprocess.STDOUT)
b=subprocess.Popen(['java','-Xmx512m','-jar',str(ROOT/'target/modelforge.jar'),'serve','--workspace',str(out/'workspace'),'--models',str(ROOT/'models'),'--port','18781','--config',str(config)],stdout=(out/'model.log').open('w'),stderr=subprocess.STDOUT)
try:
 for i in range(100):
  try:urllib.request.urlopen('http://127.0.0.1:18780/api/metadata',timeout=1);urllib.request.urlopen('http://127.0.0.1:18781/api/session',timeout=1);break
  except OSError:time.sleep(.1)
 with sync_playwright() as pw:
  options={'headless':True}
  if args.browser:options['executable_path']=args.browser
  browser=pw.chromium.launch(**options);page=browser.new_page();rows=[]
  for w,h in [(1366,768),(1920,1080)]:
   page.set_viewport_size(dict(width=w,height=h));page.goto('http://127.0.0.1:18780');expect(page.get_by_role('link',name='Models ↗')).to_be_visible();page.screenshot(path=str(out/f'causal-navigation-{w}.png'),full_page=True)
   with page.expect_popup() as popup:page.get_by_role('link',name='Exploration ↗').click()
   model=popup.value;model.set_viewport_size(dict(width=w,height=h));model.wait_for_load_state();expect(model.locator('#exploration-view')).to_be_visible();
   if w==1366:
    model.locator('#generate').click();expect(model.locator('#state')).to_have_text('COMPLETED',timeout=60000);model.locator('#execute').click();expect(model.locator('#state')).to_have_text('COMPLETED · APPLICATION GATE BLOCKED',timeout=180000);expect(model.locator('#remember')).to_be_enabled();model.locator('#remember').click();expect(model.locator('#state')).to_have_text('COMPLETED',timeout=180000);expect(model.locator('#entry')).to_be_visible();assert model.request.get('http://127.0.0.1:18781'+model.locator('#entry').get_attribute('href')).status==200
   model.screenshot(path=str(out/f'companion-exploration-{w}.png'),full_page=True);assert not model.evaluate('document.documentElement.scrollWidth>innerWidth')
   response=model.request.post('http://127.0.0.1:18781/api/cancel',headers={'Origin':'http://127.0.0.1:18780','Sec-Fetch-Site':'same-site'},data='{}');assert response.status==403
   rows.append(dict(width=w,height=h,navigation=True,crossPortMutationDenied=True,workspaceExecutionAndCorpus=w==1366));model.close()
  (out/'checks.json').write_text(json.dumps(dict(status='VERIFIED',navigation='Existing CausalQA React workspace to companion Models/Exploration',checks=rows)));print('SUITE_NAVIGATION_VERIFIED');browser.close()
finally:
 for process in [a,b]:process.terminate();process.wait(timeout=10)
