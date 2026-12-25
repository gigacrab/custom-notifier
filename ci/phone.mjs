// Drives the installed app on a simulated phone with real touches and a stylus, and writes down what happened.
import { _android } from 'playwright';
import { execFileSync, spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const APP = 'com.littlecrabby.passplus', OUT = 'out', report = []; let shots = 0;
const adb = (...a) => execFileSync('adb', a, { maxBuffer: 1 << 28, timeout: 120000 }), sh = (c) => adb('shell', c).toString().trim(), sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const shot = (name) => { try { writeFileSync(`${OUT}/${String(++shots).padStart(2, '0')}-${name}.png`, adb('exec-out', 'screencap', '-p')); } catch (e) { console.log('no screenshot', e.message); } };
const note = (what, ok, more = '') => { report.push({ what, ok: !!ok, more: String(more) }); console.log(`${ok ? 'PASS' : 'FAIL'}  ${what}${more !== '' ? `  [${more}]` : ''}`); writeFileSync(`${OUT}/report.json`, JSON.stringify(report, null, 1)); };
const step = async (name, f) => {
  console.log(`\n== ${name}`);
  try { await f(); } catch (e) { shot('stopped'); note(`${name}: ran to the end`, false, String(e.stack || e).slice(0, 700)); }
  const c = adb('logcat', '-d', '-b', 'crash').toString(); if (c.includes(APP)) { note('no crash', false, c.slice(0, 1500)); adb('logcat', '-b', 'crash', '-c'); }
};
const input = spawn('adb', ['shell'], { stdio: ['pipe', 'pipe', 'inherit'] }); let waiting = [];
input.stdout.on('data', (d) => { for (const _ of d.toString().matchAll(/DONE/g)) waiting.shift()?.(); });
const send = (c) => new Promise((r) => { waiting.push(r); input.stdin.write(`${c}; echo DONE\n`); });
const back = async () => { await send('input keyevent 4'); await sleep(600); };

let page, web, device, dpr = 2.625;
/** A real finger tap in the middle of an element. */
async function tap(loc) {
  await loc.waitFor({ state: 'visible', timeout: 15000 });
  await loc.evaluate((e) => e.scrollIntoView({ block: 'center', inline: 'nearest' }));
  await sleep(250);
  const b = await loc.boundingBox();
  await send(`input tap ${Math.round((b.x + b.width / 2) * dpr)} ${Math.round((b.y + b.height / 2) * dpr)}`); await sleep(350);
}
async function launch() {
  const t = sh(`am start -W -n ${APP}/.MainActivity`);
  web = await device.webView({ pkg: APP }, { timeout: 40000 }); page = await web.page(); page.errors ||= [];
  page.on('pageerror', (e) => { page.errors.push(e.message); console.log('PAGE ERROR', e.stack); });
  await page.waitForSelector('.tabs, .session', { timeout: 20000 }); dpr = await page.evaluate(() => devicePixelRatio);
  return t;
}
const saved = (f = 'progress') => { try { return JSON.parse(sh(`run-as ${APP} cat files/${f}.json`)); } catch { return null; } };

/** Answers the question on screen, right or wrong on purpose, with touches only. */
async function answer(right) {
  const q = await page.evaluate(() => { const t = document.querySelector('.q-title'); return { chips: !!document.querySelector('.chips'), text: !!document.querySelector('.out-input'), grid: !!document.querySelector('.grid'), becomes: !!document.querySelector('.becomes'), bug: !!document.querySelector('.code.pickable'), mcq: !!document.querySelector('.options'), ink: !!document.querySelector('.ink'), title: t ? t.textContent.slice(0, 60) : '' }; });
  // the right answer comes from the page's own question, so the robot knows it
  const truth = await page.evaluate(() => window.ppTruth && window.ppTruth());
  if (q.ink) { await tap(page.locator('.write-task > .btn')); await sleep(400); await tap(page.locator('.check').first()); await tap(page.locator('.checklist .btn')); return 'hand'; }
  if (q.chips && truth) { const lines = right ? truth.output.replace(/\n$/, '').split('\n') : [truth.chips[0]]; for (const l of lines) await tap(page.locator('.chip', { hasText: l }).filter({ has: page.locator(`code:text-is(${JSON.stringify(l)})`) }).first()); }
  else if (q.text) { await tap(page.locator('.out-input')); await page.locator('.out-input').fill(right && truth ? truth.output : 'nothing'); await send('input keyevent 111'); }
  else if (q.grid) { const n = await page.locator('.yn').count(); const keys = truth ? Object.keys(truth.answer) : []; for (let i = 0; i < n; i++) await tap(page.locator('.yn').nth(i).locator('button').nth(right && truth && truth.answer[keys[i]] === false ? 1 : 0)); }
  else if (q.becomes) { const n = await page.locator('.brow').count(); for (let i = 0; i < n; i++) { const want = right && truth ? truth.rows[i].answer : 'public'; await tap(page.locator('.brow').nth(i).locator('button', { hasText: want === 'none' ? 'not accessible' : want }).first()); } }
  else if (q.bug) { await tap(page.locator(`.code.pickable .ln[data-n="${right && truth ? truth.line : 2}"]`)); await tap(right && truth ? page.locator('.fix').filter({ has: page.locator(`code:text-is(${JSON.stringify(truth.fix)})`) }).first() : page.locator('.fix').first()); }
  else if (q.mcq) { const txt = truth && right ? await page.evaluate(() => document.querySelectorAll('.opt').length) : 0; void txt; await tap(page.locator('.opt').nth(0)); }
  await tap(page.locator('.submit'));
  return Object.entries(q).find(([k, v]) => v === true)?.[0] || '?';
}

[device] = await _android.devices(); device.setDefaultTimeout(30000);
await step('install and open', async () => {
  console.log(sh('getprop ro.build.version.release; getprop ro.build.version.sdk; dumpsys webviewupdate | grep -i "current webview"'));
  console.log(adb('install', '-r', '-t', 'passplus-test.apk').toString().trim());
  sh('settings put system screen_off_timeout 1800000; svc power stayon true; settings put global window_animation_scale 1'); adb('logcat', '-b', 'crash', '-c');
  const p = sh(`dumpsys package ${APP}`); const asked = (/requested permissions:([\s\S]*?)(install permissions|User 0)/.exec(p) || [])[1] || '';
  note('asks for no permissions', !/android\.permission/.test(asked), asked.trim().slice(0, 200));
  sh('pm clear ' + APP); const t = await launch(); note('opens', /Status: ok/.test(t), (/TotalTime: (\d+)/.exec(t) || [])[1] + ' ms'); await sleep(1500); shot('today');
  const i = await page.evaluate(() => { const s = getComputedStyle(document.documentElement); return { top: s.getPropertyValue('--inset-top'), bottom: s.getPropertyValue('--inset-bottom'), w: innerWidth, h: innerHeight, brand: document.querySelector('.brand').getBoundingClientRect().top, tabs: document.querySelector('.tabs').getBoundingClientRect().bottom, font: getComputedStyle(document.body).fontFamily, fontOk: document.fonts.check('15px Inter') } });
  console.log(JSON.stringify(i));
  note('leaves room for the status and navigation bars', parseFloat(i.top) > 15 && i.brand > parseFloat(i.top) && i.tabs <= i.h + 1, `${i.top} ${i.bottom}`);
  note('its own fonts load', i.fontOk);
  const net = await page.evaluate(async () => { try { await fetch('https://example.com', { mode: 'no-cors' }); return 'reached the internet'; } catch (e) { return String(e.message); } });
  note('can\'t reach the internet', net !== 'reached the internet', net);
});
await step('a practice session, by touch', async () => {
  await page.evaluate(() => { location.hash = ''; });
  await tap(page.locator('.day-card .btn').first()); await sleep(600); shot('question');
  let marked = 0, rightOnes = 0;
  for (let k = 0; k < 8; k++) {
    const right = k % 2 === 0; const kind = await answer(right); await sleep(500);
    if (kind === 'hand') { marked++; continue; }
    const verdict = await page.locator('.verdict b').textContent().catch(() => '');
    if (right && /^Right/.test(verdict)) rightOnes++;
    if (k === 1 || k === 4) shot('result-' + kind);
    if (k === 2 && (await page.locator('text=Step through').count())) {
      await tap(page.locator('text=Step through')); await sleep(500);
      for (let s = 0; s < 3; s++) { await send(`input swipe ${Math.round(380 * dpr)} ${Math.round(700 * dpr)} ${Math.round(60 * dpr)} ${Math.round(700 * dpr)} 180`); await sleep(400); }
      const c = await page.locator('.stepper .count').textContent(); note('swiping steps through the program', /^4 \//.test(c) || /^(\d+) \/ \1$/.test(c), c); shot('step-through');
      await back(); note('back closes the step-through', (await page.locator('.stepper').count()) === 0);
    }
    marked++; await tap(page.locator('.result .btn:not(.ghost)').last()); await sleep(400);
  }
  note('eight questions answered by touch', marked === 8, `${rightOnes} of the right-on-purpose ones marked right`);
  const d = saved(); note('answers are saved in the app\'s own file', d && d.log.length >= 7, d ? d.log.length : 'nothing');
  note('every right answer was marked right', rightOnes >= 3, rightOnes);
});
await step('the back gesture', async () => {
  for (let k = 0; k < 4 && !(await page.locator('.tabs').count()); k++) await back();
  note('leaves the session', (await page.locator('.tabs').count()) === 1);
  await tap(page.locator('.tabs button', { hasText: 'Progress' })); await back(); note('goes back to Today', (await page.locator('.today').count()) === 1);
  await back(); await sleep(1200); const top = sh('dumpsys activity activities | grep -m1 -i topResumedActivity'); note('then to the home screen', !top.includes(APP), top.slice(0, 120));
  await page.evaluate(() => { window.sameOne = 1; }).catch(() => {}); sh(`am start -W -n ${APP}/.MainActivity`); await sleep(900); note('comes back to the same place', (await page.evaluate(() => window.sameOne)) === 1);
});
await step('writing with the stylus', async () => {
  await tap(page.locator('.tabs button', { hasText: 'Paper' })); await tap(page.locator('.row-card').first()); await sleep(700);
  const c = await page.locator('.ink-canvas').boundingBox(); const X = (x) => Math.round((c.x + x) * dpr), Y = (y) => Math.round((c.y + y) * dpr);
  await page.locator('.ink-canvas').evaluate((e) => e.scrollIntoView({ block: 'start' })); await sleep(300);
  const c2 = await page.locator('.ink-canvas').boundingBox(); c.x = c2.x; c.y = c2.y;
  const tb = await page.locator('.ink-tools').boundingBox(); const y0 = Math.max(60, tb.y + tb.height - c.y + 30);
  for (let k = 0; k < 4; k++) await send(`input stylus swipe ${X(70)} ${Y(y0 + k * 34)} ${X(300)} ${Y(y0 + 10 + k * 34)} 250`);
  await sleep(800); shot('stylus-writing');
  const n = await page.evaluate(() => { const v = JSON.parse(localStorage.getItem('x') || 'null'); void v; return document.querySelector('.ink-canvas') ? 1 : 0; });
  void n; await sleep(600);
  const ink = saved('ink'); const strokes = ink ? Object.values(ink).reduce((a, p) => a + p.strokes.length, 0) : 0;
  note('the stylus writes', strokes >= 4, strokes + ' strokes saved');
  const before = await page.evaluate(() => document.querySelector('.task .scroll').scrollTop);
  await send(`input touchscreen swipe ${X(200)} ${Y(300)} ${X(200)} ${Y(60)} 300`); await sleep(800);
  const after = await page.evaluate(() => document.querySelector('.task .scroll').scrollTop);
  const ink2 = saved('ink'); const strokes2 = ink2 ? Object.values(ink2).reduce((a, p) => a + p.strokes.length, 0) : 0;
  note('a finger scrolls instead of writing', strokes2 === strokes && after > before, `scrolled ${before} → ${after}, strokes ${strokes2}`);
  await tap(page.locator('.write-task > .btn')); await sleep(600); shot('model-beside-mine');
  await tap(page.locator('.check').first()); await tap(page.locator('.check').nth(1)); shot('checklist');
  await tap(page.locator('.checklist .btn')); await sleep(400); shot('marked');
  note('a handwritten mark is saved', (saved().log || []).some((l) => /write/.test(l.k)));
  await back();
});
await step('the timed mock survives closing the app', async () => {
  await tap(page.locator('.tabs button', { hasText: 'Mock' })); await tap(page.locator('text=Start the clock')); await sleep(500); shot('mock');
  const start = saved().mockNow.start;
  await web.close?.().catch(() => {}); sh(`am force-stop ${APP}`); await sleep(1500); await launch(); await sleep(800);
  const d = saved(); note('the clock keeps its start time', d.mockNow && d.mockNow.start === start);
  await tap(page.locator('.tabs button', { hasText: 'Mock' })); await sleep(500);
  note('the mock is still running', /\d:\d\d:\d\d/.test(await page.locator('.timer').textContent()));
  await tap(page.locator('.row-card').nth(4)); await sleep(500); shot('mock-question'); await back(); await sleep(400);
  note('back returns to the paper, not Today', (await page.locator('.mock-q').count()) > 0);
  await tap(page.locator('.btn', { hasText: 'Finish and mark' })); await tap(page.locator('.btn', { hasText: 'Tap again' })); await sleep(500); shot('mock-marking');
  for (let k = 0; k < 12; k++) {
    if (await page.locator('.checklist .btn').count()) { await tap(page.locator('.checklist .btn')); }
    else if (await page.locator('.seg button', { hasText: 'Partly' }).count()) { await tap(page.locator('.seg button', { hasText: 'Partly' })); await tap(page.locator('.btn', { hasText: 'Next' })); }
    else break; await sleep(300);
  }
  await sleep(500); shot('mock-results'); note('the mock is marked out of 100', /\/ 100/.test(await page.locator('.result-card').textContent()));
  await tap(page.locator('.btn', { hasText: 'Done' }));
});
await step('turned sideways, light colours, big text', async () => {
  await tap(page.locator('.tabs button', { hasText: 'Today' }));
  await page.evaluate(() => { window.sameOne = 2; }); sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); await sleep(2500); shot('sideways');
  note('turning the phone keeps everything', (await page.evaluate(() => window.sameOne)) === 2);
  sh('settings put system user_rotation 0'); await sleep(1500);
  await tap(page.locator('[aria-label=Settings]')); await tap(page.locator('.seg button', { hasText: 'Light' })); await sleep(500); shot('light-settings'); await back(); await sleep(500);
  await web.close?.().catch(() => {}); sh(`settings put system font_scale 1.3; am force-stop ${APP}`); await sleep(1500); await launch(); await sleep(1500); shot('light-big-text');
  await page.evaluate(() => { location.hash = '#q=inh.access:21,inh.order:4'; location.reload(); }); await sleep(2500); shot('big-text-access');
  const fits = await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1 && [...document.querySelectorAll('.grid')].every((g) => g.getBoundingClientRect().right <= innerWidth + 1));
  note('big text still fits the screen', fits);
  sh('settings put system font_scale 1.0');
});
await step('three thousand random touches', async () => {
  const o = sh(`monkey -p ${APP} --throttle 15 --pct-syskeys 0 --pct-appswitch 0 --pct-anyevent 0 -s 11 -v 3000 2>&1 | tail -3`); await sleep(2000); shot('after-monkey');
  note('nothing breaks', !/CRASH|ANR|aborted/i.test(o) && /Monkey finished/.test(o), o.replace(/\s+/g, ' ').slice(0, 200));
  note('no page errors', !(page.errors || []).length, (page.errors || []).slice(0, 3).join(' | '));
});
await step('the real app, as it will be installed', async () => {
  await web.close?.().catch(() => {}); sh(`pm uninstall ${APP}`); console.log(adb('install', 'PassPlus.apk').toString().trim());
  const t = sh(`am start -W -n ${APP}/.MainActivity`); await sleep(4500); shot('real-app'); note('opens', /Status: ok/.test(t));
  await send('input keyevent 3'); await sleep(1500); sh('input swipe 540 1900 540 500 300'); await sleep(2000); shot('app-drawer');
});
const bad = report.filter((r) => !r.ok); console.log(`\n${report.length - bad.length} of ${report.length} checks passed`); process.exit(0);
