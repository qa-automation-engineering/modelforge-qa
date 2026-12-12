#!/usr/bin/env python3
"""Exercise the local workspace at both required desktop sizes."""
import argparse,json,pathlib,subprocess,time,urllib.request,re
from playwright.sync_api import sync_playwright,expect
ROOT=pathlib.Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--browser');p.add_argument('--out',type=pathlib.Path,required=True);args=p.parse_args();args.out.mkdir(parents=True,exist_ok=False)
server=subprocess.Popen(['java','-Xmx512m','-jar',str(ROOT/'target/modelforge.jar'),'serve','--workspace',str(args.out/'workspace'),'--models',str(ROOT/'models'),'--port','18782'],stdout=(args.out/'server.log').open('w'),stderr=subprocess.STDOUT)
try:
 for i in range(100):
  try:urllib.request.urlopen('http://127.0.0.1:18782/api/session',timeout=1);break
  except OSError:time.sleep(.1)
 with sync_playwright() as pw:
  options={'headless':True}
  if args.browser:options['executable_path']=args.browser
  browser=pw.chromium.launch(**options);page=browser.new_page();errors=[];page.on('pageerror',lambda e:errors.append(str(e)));checks=[]
  for w,h in [(1366,768),(1920,1080)]:
   page.set_viewport_size(dict(width=w,height=h));page.goto('http://127.0.0.1:18782');expect(page.locator("#model")).to_have_value(re.compile(r".+",re.S))
   page.locator('#model').fill('{');page.click('#validate');expect(page.locator("#validation")).to_have_text("INVALID");assert page.locator('#model-error').inner_text();page.click('#load');expect(page.locator('#model')).not_to_have_value('{');page.click('#validate');expect(page.locator("#validation")).to_have_text(re.compile(r"^VALID"));page.screenshot(path=str(args.out/f'models-{w}.png'),full_page=True)
   page.click('#exploration-tab');page.locator('#seed').fill('9223372036854775807');page.click('#generate');expect(page.locator("#state")).to_have_text("COMPLETED",timeout=60000);assert page.locator('#generated').inner_text()=='18';assert page.locator('#executed').inner_text()=='0';assert page.locator('#verified').inner_text()=='0';assert not page.evaluate('document.documentElement.scrollWidth>innerWidth');assert not page.locator('#report').is_hidden();report_url=page.locator('#report').get_attribute('href');report=page.request.get('http://127.0.0.1:18782'+report_url);assert report.status==200;
   with page.expect_popup() as popup:page.locator('#report').click()
   report_page=popup.value;report_page.wait_for_load_state();scenario=report_page.locator('a').filter(has_text='Scenario JSON').first;assert scenario.count()==1;link=scenario.get_attribute('href');from urllib.parse import urljoin;assert page.request.get(urljoin(report_page.url,link)).status==200;report_page.close();page.screenshot(path=str(args.out/f'exploration-{w}.png'),full_page=True)
   # A cross-origin mutation and missing nonce must fail closed.
   forbidden=page.request.post('http://127.0.0.1:18782/api/cancel',data='{}');assert forbidden.status==403
   page.bring_to_front();page.locator('#models-tab').focus();page.keyboard.press('Tab');assert page.evaluate('document.activeElement!==document.body');checks.append(dict(width=w,height=h,invalidModel=True,generation=True,int64Seed=True,plannedOnly=True,noHorizontalOverflow=True,nonceRejected=True,keyboardFocus=True))
  assert not errors,errors;browser.close();(args.out/'checks.json').write_text(json.dumps(dict(status='VERIFIED',checks=checks,pageErrors=errors),indent=2));print('BROWSER_CHECKS_VERIFIED')
finally:server.terminate();server.wait(timeout=10)
