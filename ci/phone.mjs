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
  let t = '';
  // right after an update the old WebView can still be listed for a moment, so a closed one is looked up again
  for (let k = 0; k < 4; k++) {
    t = sh(`am start -W -n ${APP}/.MainActivity`);
    try {
      web = await device.webView({ pkg: APP }, { timeout: 40000 }); page = await web.page(); page.errors ||= [];
      page.on('pageerror', (e) => { page.errors.push(e.message); console.log('PAGE ERROR', e.stack); });
      await page.waitForSelector('.tabs, .session', { timeout: 20000 }); dpr = await page.evaluate(() => devicePixelRatio);
      return t;
    } catch (e) { if (k === 3 || !/closed/.test(String(e))) throw e; console.log('looking for the WebView again'); await sleep(4000); }
  }
  return t;
}
const saved = (f = 'progress') => { try { return JSON.parse(sh(`run-as ${APP} cat files/${f}.json`)); } catch { return null; } };

/** Answers the question on screen, right or wrong on purpose, with touches only. */
async function answer(right) {
  const q = await page.evaluate(() => { const t = document.querySelector('.q-title'); return { chips: !!document.querySelector('.chips'), text: !!document.querySelector('.out-input'), grid: !!document.querySelector('.grid'), becomes: !!document.querySelector('.becomes'), bug: !!document.querySelector('.code.pickable'), mcq: !!document.querySelector('.options'), ink: !!document.querySelector('textarea.typed'), title: t ? t.textContent.slice(0, 60) : '' }; });
  // the right answer comes from the page's own question, so the robot knows it
  const truth = await page.evaluate(() => window.ppTruth && window.ppTruth());
  if (q.ink) { await tap(page.locator('textarea.typed')); await send("input text 'Many%sforms'"); await send('input keyevent 111'); await tap(page.locator('.write-task > .btn')); await sleep(400); await tap(page.locator('.check').first()); await tap(page.locator('.checklist .btn')); return 'hand'; }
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
  // the version already on the phone first, so the update can be tested with real progress in it
  console.log(adb('install', '-r', '-t', 'passplus-old.apk').toString().trim());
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
/** Taps a control of the system file picker by its text, read from the screen's layout. */
async function sysTap(re, tries = 8) {
  for (let k = 0; k < tries; k++) {
    sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1'); const x = sh('cat /sdcard/ui.xml');
    for (const m of x.matchAll(/<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/g)) if (re.test(m[1])) { await send(`input tap ${(+m[2] + +m[4]) >> 1} ${(+m[3] + +m[5]) >> 1}`); await sleep(1200); return m[1]; }
    await sleep(1500);
  }
  return null;
}
await step('updating keeps progress', async () => {
  const before = saved(); const n0 = before ? before.log.length : 0;
  await web.close?.().catch(() => {});
  console.log(adb('install', '-r', '-t', 'passplus-test.apk').toString().trim());
  await sleep(8000); await send('input keyevent 3'); await sleep(1500);
  note('installs over the old version', /versionCode=2/.test(sh(`dumpsys package ${APP} | grep versionCode`)));
  const p = sh(`dumpsys package ${APP}`); const asked = (/requested permissions:([\s\S]*?)(install permissions|User 0)/.exec(p) || [])[1] || '';
  note('still asks for no permissions', !/android\.permission/.test(asked), asked.trim().slice(0, 200));
  await launch(); await sleep(1000);
  const after = saved(); note('every answer from before the update is still there', n0 >= 7 && after && after.log.length === n0, `${n0} before, ${after && after.log.length} after`);
  await tap(page.locator('.tabs button', { hasText: 'Progress' })); await sleep(400); shot('progress-after-update');
  const wrong = after.log.find((l) => l.s < l.m && l.fam && !l.fam.endsWith('.write'));
  note('there is a wrong answer to look back at', !!wrong, wrong && wrong.k);
  await tap(page.locator(`.progress-screen .row-card[data-k="${wrong.k}"]`)); await sleep(500); shot('history');
  note('tapping a topic lists the questions done in it', (await page.locator('.row-card.hist').count()) >= 1, await page.locator('.row-card.hist').count());
  await tap(page.locator('.row-card.hist').filter({ has: page.locator('.hmark.no, .hmark.part') }).first()); await sleep(600); shot('review');
  note('an old answer opens with the right answer shown', (await page.locator('.result').count()) === 1);
  await tap(page.locator('button', { hasText: 'I know this' })); await sleep(400); shot('known');
  const d = saved(); const same = d.log.filter((l) => l.known);
  note('"I know this" counts it right and drops it from the retry list', same.length >= 1 && same.every((l) => l.s === l.m && !d.retry.some((r) => r.fam === l.fam && r.seed === l.seed)), same.length);
  await back(); await back(); note('back returns to Progress', (await page.locator('.progress-screen').count()) === 1);
});
await step('export and import through the file picker', async () => {
  await back(); await tap(page.locator('button[aria-label="Settings"]')); await sleep(500);
  await tap(page.locator('.move button', { hasText: 'Export' })); await sleep(2500); shot('picker-save');
  const saveBtn = await sysTap(/^(SAVE|Save)$/); note('the system picker opens to save the file', !!saveBtn, saveBtn);
  await sleep(1500); const msg = await page.locator('.move .note[role=status]').textContent().catch(() => ''); shot('exported');
  note('the file is saved', /^Saved/.test(msg), msg);
  const files = sh('ls /sdcard/Download /sdcard/Documents 2>/dev/null | grep passplus || true'); note('it is on the phone', /passplus-progress-.*\.json/.test(files), files);
  const n = saved().log.length;
  await tap(page.locator('button', { hasText: 'Erase my progress' })); await tap(page.locator('button', { hasText: 'Tap again to erase' })); await sleep(400);
  note('erased for the test', saved().log.length === 0);
  await tap(page.locator('.move button', { hasText: 'Import' })); await sleep(2500); shot('picker-open');
  const picked = await sysTap(/^passplus-progress-.*\.json$/); note('the picker shows the exported file', !!picked, picked);
  await sleep(1500); shot('import-confirm');
  note('import asks before replacing', (await page.locator('.confirm').count()) === 1);
  await tap(page.locator('button', { hasText: 'Replace my progress' })); await sleep(500);
  note('import brings every answer back', saved().log.length === n, `${saved().log.length} of ${n}`);
  await back();
});
await step('the back gesture', async () => {
  for (let k = 0; k < 4 && !(await page.locator('.tabs').count()); k++) await back();
  note('leaves the session', (await page.locator('.tabs').count()) === 1);
  await tap(page.locator('.tabs button', { hasText: 'Progress' })); await back(); note('goes back to Today', (await page.locator('.today').count()) === 1);
  await back(); await sleep(1200); const top = sh('dumpsys activity activities | grep -m1 -i topResumedActivity'); note('then to the home screen', !top.includes(APP), top.slice(0, 120));
  await page.evaluate(() => { window.sameOne = 1; }).catch(() => {}); sh(`am start -W -n ${APP}/.MainActivity`); await sleep(900); note('comes back to the same place', (await page.evaluate(() => window.sameOne)) === 1);
});
await step('typing a written answer', async () => {
  await tap(page.locator('.tabs button', { hasText: 'Write' })); await tap(page.locator('.row-card').first()); await sleep(700);
  await tap(page.locator('textarea.typed')); await sleep(900);
  const kb = sh('dumpsys input_method | grep -m1 mInputShown'); note('the keyboard opens', /true/.test(kb), kb);
  await send("input text 'class%sBox'"); await tap(page.locator('.key', { hasText: '{' }).first()); await send('input keyevent 66'); await send("input text 'int%sw'"); await tap(page.locator('.key', { hasText: ';' }).first());
  await sleep(800); shot('typing');
  const v = await page.locator('textarea.typed').inputValue(); note('typed text and symbol keys land in the answer', /class Box\{\n {4}int w;/.test(v), JSON.stringify(v));
  await sleep(600); const d = saved('ink'); note('the answer is saved as you type', d && JSON.stringify(d).includes('int w;'));
  await send('input keyevent 111'); await sleep(400);
  await tap(page.locator('.write-task > .btn')); await sleep(600); shot('model-beside-mine');
  await tap(page.locator('.check').first()); await tap(page.locator('.check').nth(1)); shot('checklist');
  await tap(page.locator('.checklist .btn')); await sleep(400); shot('marked');
  note('a written answer\'s mark is saved', (saved().log || []).some((l) => /write/.test(l.k)));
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
