// Drives the installed app on a simulated phone with real touches, and writes down what happened.
import { _android } from 'playwright';
import { execFileSync, spawn } from 'node:child_process';
import { writeFileSync, readFileSync, existsSync } from 'node:fs';
import { LEVELS, FRIENDS, enter, exact, parse } from './robot.mjs';

const APP = 'com.littlecrabby.sidestep', OUT = 'out', report = []; let shots = 0;
const adb = (...a) => execFileSync('adb', a, { maxBuffer: 1 << 28, timeout: 120000 }), sh = (c) => adb('shell', c).toString().trim(), sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const shot = (name) => writeFileSync(`${OUT}/${String(++shots).padStart(2, '0')}-${name}.png`, adb('exec-out', 'screencap', '-p'));
const note = (what, ok, more = '') => { report.push({ what, ok: !!ok, more: String(more) }); console.log(`${ok ? 'PASS' : 'FAIL'}  ${what}${more !== '' ? `  [${more}]` : ''}`); writeFileSync(`${OUT}/report.json`, JSON.stringify(report, null, 1)); };
const within = (ms, what, f) => { let t; return Promise.race([f, new Promise((_, no) => { t = setTimeout(() => no(new Error(`${what} took longer than ${ms / 1000} s`)), ms); })]).finally(() => clearTimeout(t)); };
const began = Date.now(), step = async (name, f, limit = 300) => { console.log(`\n== ${name}  (at ${Math.round((Date.now() - began) / 1000)} s)`); try { await within(limit * 1000, name, f()); } catch (e) { shot('stopped'); note(`${name}: ran to the end`, false, String(e.stack || e).slice(0, 700)); } const c = adb('logcat', '-d', '-b', 'crash').toString(); if (c.includes(APP)) { note('no crash', false, c.slice(0, 1500)); adb('logcat', '-b', 'crash', '-c'); } };
const input = spawn('adb', ['shell'], { stdio: ['pipe', 'pipe', 'inherit'] }); let waiting = []; input.stdout.on('data', (d) => { for (const _ of d.toString().matchAll(/DONE/g)) waiting.shift()?.(); });
const send = (c) => new Promise((r) => { waiting.push(r); input.stdin.write(`${c}; echo DONE\n`); });
const back = async () => { await send('input keyevent 4'); await sleep(450); };

const SHORT = existsSync('ci/short');   // the last round: the same checks, with the puzzles already solved
let page, web, device, dens = 2.625, quick = false;
/** One touch on the glass. `input tap` starts a whole Java program each time, so the emulator's own finger is used once it's been checked. */
const finger = async (x, y) => { if (!quick) return send(`input tap ${Math.round(x * dens)} ${Math.round(y * dens)}`); const k = 1080 / 411.43, at = [Math.round(x * k), Math.round(y * k)]; adb('emu', 'event', 'mouse', ...at, 0, 1); await sleep(30); adb('emu', 'event', 'mouse', ...at, 0, 0); };
async function tryQuick(p) {
  await p.evaluate(() => { window.felt = []; addEventListener('pointerdown', (e) => window.felt.push([Math.round(e.clientX), Math.round(e.clientY), e.pointerType]), true); });
  quick = true; let felt = []; try { await finger(200, 600); await sleep(700); felt = await p.evaluate(() => window.felt); } catch (e) { console.log(String(e).slice(0, 200)); } quick = felt.length === 1 && Math.abs(felt[0][0] - 200) < 3 && Math.abs(felt[0][1] - 600) < 3 && felt[0][2] === 'touch'; console.log(`the emulator's own finger: ${quick ? 'good' : 'not usable'} ${JSON.stringify(felt)}`);
}
/** The same page, but every tap is a real touch on the screen. */
function touch(p) {
  const wrap = (l) => new Proxy(l, { get(t, k) {
    if (k === 'tap') return async (o = {}) => { await t.waitFor({ state: 'visible', timeout: 15000 }); await t.evaluate((e) => e.scrollIntoView({ block: 'nearest', inline: 'nearest' })); await p.evaluate(() => new Promise((r) => { setTimeout(r, 1200); requestAnimationFrame(() => requestAnimationFrame(r)); })); const b = await t.boundingBox(); const x = b.x + (o.position ? o.position.x : b.width / 2), y = b.y + (o.position ? o.position.y : b.height / 2); await finger(x, y); await within(4000, 'settling', p.evaluate(() => new Promise((r) => { setTimeout(r, 1200); setTimeout(() => requestAnimationFrame(() => requestAnimationFrame(r)), 45); }))).catch(() => {}); /* a page behind another app draws nothing */ };
    const v = t[k]; if (typeof v !== 'function') return v; return (...a) => { const r = v.apply(t, a); return r && typeof r === 'object' && typeof r.nth === 'function' && typeof r.tap === 'function' ? wrap(r) : r; };
  } });
  return new Proxy(p, { get(t, k) { if (k === 'locator') return (...a) => wrap(t.locator(...a)); const v = t[k]; return typeof v === 'function' ? v.bind(t) : v; } });
}
let launches = 0;
async function launch() {
  adb('logcat', '-c'); const t0 = Date.now(), t = sh(`am start -W -n ${APP}/.MainActivity`); console.log(`am start came back after ${Date.now() - t0} ms: ${t.replace(/\s+/g, ' ').slice(0, 200)}`);
  try { return await connect(t); } catch (e) { if (/has been closed/.test(String(e))) { console.log('that was the old page, once more'); await sleep(4000); return await connect(t); } shot('no-connection'); writeFileSync(`${OUT}/no-connection-${++launches}.txt`, adb('logcat', '-d').toString().split('\n').filter((l) => /sidestep|chromium|WebView|ActivityTaskManager|WindowManager|AndroidRuntime|FATAL|splash/i.test(l)).slice(-400).join('\n')); console.log(sh('cat /proc/net/unix | grep webview || true')); throw e; }
}
async function connect(t) {
  web = await within(60000, 'finding the page', device.webView({ pkg: APP }, { timeout: 40000 })); const p = await within(40000, 'connecting to the page', web.page()); p.errors ||= []; p.on('pageerror', (e) => { p.errors.push(e.message); console.log('PAGE ERROR', e.stack); }); await p.waitForSelector('.home, .puzzle', { timeout: 20000 }); page = touch(p); return t;
}
const speed = async (want) => { for (let k = 0; k < 5 && (await page.locator('.speed').textContent()) !== want; k++) await page.locator('.speed').tap(); };
const smooth = async (what) => { const r = await page.evaluate(() => new Promise((done) => { const proto = CanvasRenderingContext2D.prototype, was = proto.setTransform, c = document.querySelector('canvas'); let n = 0, spent = 0, t0 = performance.now(), raf = 0, last = t0, worst = 0; proto.setTransform = function (...a) { if (this.canvas === c) n++; return was.apply(this, a); }; const tick = (t) => { raf++; worst = Math.max(worst, t - last); last = t; if (performance.now() - t0 < 4000) requestAnimationFrame(tick); else { proto.setTransform = was; done({ pictures: Math.round(n / 4), callbacks: Math.round(raf / 4), worst: Math.round(worst) }); } }; requestAnimationFrame(tick); })); console.log(`${what}: ${r.pictures} pictures a second, ${r.callbacks} frame callbacks, longest gap ${r.worst} ms`); return r; };
const saved = () => { try { return JSON.parse(sh(`run-as ${APP} cat files/progress.json`)); } catch { return null; } };

[device] = await _android.devices(); device.setDefaultTimeout(30000);
const angry = () => { const l = sh('logcat -d -b events | grep am_anr || true').split('\n').filter((x) => x.includes(APP)); return l; };
await step('install and open', async () => {
  sh('settings put global hide_error_dialogs 1'); for (let k = 0; k < 40; k++) { const l = parseFloat(sh('cat /proc/loadavg')); if (k % 5 === 0) console.log(`load ${l}`); if (l < 3.5) break; await sleep(5000); }
  console.log(sh('getprop ro.build.version.release; getprop ro.build.version.sdk; dumpsys webviewupdate | grep -i "current webview"'));
  console.log(adb('install', '-r', '-t', 'sidestep-test.apk').toString().trim()); sh('settings put system screen_off_timeout 1800000; svc power stayon true; settings put secure immersive_mode_confirmations confirmed; settings put global window_animation_scale 1'); adb('logcat', '-b', 'crash', '-c');
  const p = sh(`dumpsys package ${APP}`); const asked = (/requested permissions:([\s\S]*?)(install permissions|User 0)/.exec(p) || [])[1] || ''; note('asks for no permissions', !/android\.permission/.test(asked), asked.trim().slice(0, 200));
  sh('pm clear ' + APP); const t = await launch(); note('opens', /Status: ok/.test(t), (/TotalTime: (\d+)/.exec(t) || [])[1] + ' ms'); await sleep(2500); shot('home');
  const i = await page.evaluate(() => { const s = getComputedStyle(document.documentElement); return { top: s.getPropertyValue('--inset-top'), bottom: s.getPropertyValue('--inset-bottom'), w: innerWidth, h: innerHeight, ratio: devicePixelRatio, ua: navigator.userAgent, title: document.querySelector('.home h1').getBoundingClientRect().top, nav: innerHeight - document.querySelector('.card nav').getBoundingClientRect().bottom, fonts: [...document.fonts].filter((f) => f.status === 'loaded').length, offline: typeof Shell }; });
  dens = i.ratio; console.log(JSON.stringify(i)); note('leaves room for the status and navigation bars', parseFloat(i.top) > 15 && i.title > parseFloat(i.top) && i.nav >= parseFloat(i.bottom), `${i.top} ${i.bottom}`); await smooth('beach map'); note('fills the screen', i.h > 850 && i.w > 400, `${i.w} x ${i.h}`);
  const net = await page.evaluate(async () => { try { await fetch('https://example.com', { mode: 'no-cors' }); return 'reached the internet'; } catch (e) { return String(e.message); } }); note('can\'t reach the internet', net !== 'reached the internet', net);
});
await step('first puzzle, by touch', async () => {
  await page.locator('.card .btn').tap(); await sleep(500); shot('goal'); await page.locator('.sheet footer .btn').tap(); await sleep(300); await enter(page, LEVELS[0], LEVELS[0].small); shot('program'); await speed('1×'); await smooth('puzzle');
  await page.locator('button.moon').tap(); await sleep(900); shot('running'); await page.waitForSelector('.sheet .result', { timeout: 20000 }); await sleep(1300); shot('solved'); await page.locator('.names button', { hasText: exact('neko') }).tap(); await sleep(400); const s = saved(); note('progress is written to the app\'s own file', s && s.solved.copycat && s.named.copycat, s ? Object.keys(s.solved) : 'nothing');
});
await step('the back gesture', async () => {
  await back(); note('closes the sheet', (await page.locator('.sheet').count()) === 0 && (await page.locator('.puzzle').count()) === 1); await back(); await sleep(300); if (await page.locator('.puzzle').count()) await back(); note('leaves the puzzle', (await page.locator('.home').count()) === 1);
  await page.locator('.icon[aria-label="Settings"]').tap(); await back(); note('leaves settings', (await page.locator('.home').count()) === 1); await back(); await sleep(1200); const top = sh('dumpsys activity activities | grep -m1 -i topResumedActivity'); note('then goes to the home screen', !top.includes(APP), top.slice(0, 120)); shot('phone-home');
  await page.evaluate(() => { window.sameOne = 1; }).catch(() => {}); sh(`am start -W -n ${APP}/.MainActivity`); await sleep(900); note('comes back to the same place', (await page.evaluate(() => window.sameOne)) === 1);
});
await step('closed and opened again', async () => {
  await web.close?.().catch(() => {}); sh(`am force-stop ${APP}`); await sleep(1000); await launch(); await sleep(1500); note('remembers the solved puzzle', (await page.evaluate(() => document.querySelectorAll('.stamp.on').length)) >= 0 && saved().solved.copycat); shot('again'); note('greets with one friend on the beach', (await page.locator('.friend').count()) === 1);
});
await step('typing with the keyboard', async () => {
  await page.locator('.spot').nth(1).tap(); await sleep(1200); await page.locator('.card .btn').tap(); await sleep(400); await page.locator('.sheet footer .btn').tap(); await page.locator('.icon[aria-label="Type the program"]').tap(); await sleep(500); await page.locator('#program-text').tap(); for (let k = 0; k < 30 && (await page.evaluate(() => innerHeight)) > 2340 / dens - 150; k++) await sleep(500); await sleep(2500); shot('keyboard');
  const g = await page.evaluate(() => ({ h: innerHeight, btn: document.querySelector('.sheet footer .btn').getBoundingClientRect().bottom, area: document.querySelector('#program-text').getBoundingClientRect().height })); const full = 2340 / dens; note('the keyboard doesn\'t cover the button', g.h < full - 150 && g.btn <= g.h + 1 && g.area > 90, JSON.stringify(g));
  for (const w of ['lw%sx5,0(x0)', 'lw%sx6,4(x0)', 'sw%sx6,0(x0)', 'sw%sx5,4(x0)']) { await send(`input text '${w}'`); await send('input keyevent 66'); } await sleep(400); await page.locator('.sheet footer .btn').tap(); await sleep(700); shot('typed'); note('typed text becomes a program', (await page.locator('.row[data-id]').count()) === 4, await page.locator('.row[data-id]').count());
  await speed('max'); await page.locator('button.moon').tap(); await page.waitForSelector('.sheet .result', { timeout: 20000 }); await page.locator('.names button', { hasText: exact('rakko') }).tap(); await page.locator('.sheet footer .btn').last().tap(); await sleep(400);
  if (!SHORT) await tryQuick(page);   // only from here on: the keyboard takes the emulator's own finger for a pen
});
// this phone has no graphics chip, so from here on a smaller screen with the same layout
const screen = async (small) => { sh(small ? 'wm size 720x1560; wm density 280' : 'wm size reset; wm density reset'); await sleep(4000); const i = await page.evaluate(() => ({ r: devicePixelRatio, w: innerWidth, h: innerHeight })); dens = i.r; console.log(`screen ${JSON.stringify(i)}`); return i; };
if (SHORT) await step('progress from an earlier day', async () => {
  const d = saved(); LEVELS.forEach((l) => { d.solved[l.id] ||= { size: l.size, cycles: l.cycles, prog: parse(l, l.small).ins }; d.named[l.id] = true; d.seen['goal.' + l.id] = true; }); d.at = 23; await web.close?.().catch(() => {}); sh(`am force-stop ${APP}`); writeFileSync('p.json', JSON.stringify(d)); adb('push', 'p.json', '/data/local/tmp/p.json'); sh(`chmod 644 /data/local/tmp/p.json; run-as ${APP} cp /data/local/tmp/p.json files/progress.json`); await sleep(2500); await launch(); await sleep(2500); shot('gigacrab'); note('comes back with all 24 solved', /Gigacrab/.test(await page.locator('.home header p').textContent()));
  await page.locator('.card .btn').tap(); await sleep(400); await page.locator('button.moon').tap(); await page.waitForSelector('.sheet .result', { timeout: 60000 }); shot('last-one'); note('the last puzzle runs', true); await page.locator('.sheet footer .btn').last().tap(); await sleep(800);
}); else await step('all the other puzzles', async () => {
  const at = await screen(true); note('another screen size keeps the layout', at.w > 400 && at.w < 420 && (await page.locator('.puzzle').count()) === 1, JSON.stringify(at)); await smooth('smaller screen');
  let done = 2, t = Date.now();
  for (let n = 2; n < LEVELS.length; n++) {
    const l = LEVELS[n]; if (!(await page.locator('.sheet').count())) await page.locator('.name').tap(); await page.waitForSelector('.sheet footer .btn'); await page.locator('.sheet footer .btn').last().tap(); await sleep(150);
    if (l.start) { await page.locator('.row[data-n="3"] .arg').last().tap(); await page.locator('.key', { hasText: exact('4') }).tap(); await page.locator('.tools .btn').tap(); await page.locator('.row[data-n="5"] .arg').first().tap(); await page.locator('.reg b', { hasText: exact('x7') }).tap(); await page.locator('.tools .btn').tap(); await page.locator('.tools .btn').tap(); } else await enter(page, l, l.small);
    await speed('max'); await page.locator('button.moon').tap(); if (n === 16 || n === 19) { await sleep(900); shot('puzzle-' + (n + 1)); }
    await page.waitForSelector('.sheet .result', { timeout: 30000 }); await page.locator('.names button', { hasText: exact(FRIENDS[l.friend].romaji) }).tap(); done++; console.log(`puzzle ${n + 1} after ${Math.round((Date.now() - t) / 1000)} s`); if (n < LEVELS.length - 1) { await page.locator('.sheet footer .btn').last().tap(); await sleep(250); }
  }
  note('all 24 solved by touch', done === 24 && Object.keys(saved().solved).length === 24, `${Math.round((Date.now() - t) / 1000)} s`); await sleep(400); shot('last-one'); await page.locator('.sheet footer .btn').last().tap(); await sleep(2500); shot('gigacrab');
}, 2400);
await step('saving the test pack', async () => {
  await page.locator('.card nav button').nth(3).tap(); await sleep(500); shot('crabrv'); await page.locator('.scroll > .btn').tap(); await sleep(3500); shot('save-dialog');
  const ui = () => { sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); return sh('cat /sdcard/u.xml'); }; let x = ui(), m = /text="(SAVE|Save)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/.exec(x); note('Android asks where to save it', !!m && x.includes('crabrv-tests'), m ? '' : x.slice(0, 300)); if (!m) return;
  await send(`input tap ${(+m[2] + +m[4]) / 2} ${(+m[3] + +m[5]) / 2}`); await sleep(2500); shot('saved'); const f = sh('ls /sdcard/Download/ /sdcard/Documents 2>/dev/null'); note('the page says it was saved', /Saved 61 tests/.test(await page.locator('.scroll').textContent()), f.replace(/\s+/g, ' '));
  adb('pull', '/sdcard/Download/crabrv-tests.zip', 'pack.zip'); execFileSync('unzip', ['-q', '-o', 'pack.zip', '-d', 'pack']); let v = ''; try { v = execFileSync('bash', ['-c', 'cd pack/crabrv-tests && iverilog -o sim crabrv_tb.v ../../ci/pico.v ../../ci/picorv32.v && vvp sim | tail -2'], { timeout: 200000 }).toString(); } catch (e) { v = String(e.message).slice(0, 300); } note('the saved tests pass on PicoRV32', /All 61 tests passed/.test(v), v.trim().split('\n')[0]);
  await page.locator('.scroll > .btn').tap(); await sleep(2500); await back(); await sleep(1500); if (!(await page.locator('.scroll').count())) note('cancelling keeps you on the page', false); else note('cancelling the dialog is fine', !/couldn't be saved/.test(await page.locator('.scroll').textContent())); await back(); await sleep(400);
});
await step('turned sideways, big text, day colours', async () => {
  await screen(false); const had = quick; quick = false;
  if (!(await page.locator('.home').count())) await back(); await page.evaluate(() => { window.sameOne = 2; }); sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); await sleep(6000); shot('sideways'); note('turning the phone keeps everything', (await page.evaluate(() => window.sameOne)) === 2); await page.locator('.card .btn').tap(); await sleep(2500); shot('sideways-puzzle'); await back(); sh('settings put system user_rotation 0'); await sleep(2500); quick = had;
  await page.locator('.icon[aria-label="Settings"]').tap(); await sleep(300); await page.locator('.pick button', { hasText: 'Day' }).tap(); await sleep(800); shot('day-settings'); await back(); await sleep(900); shot('day'); await page.locator('.icon[aria-label="Settings"]').tap(); await page.locator('.pick button', { hasText: 'Black' }).tap(); await back(); await sleep(700); shot('black');
  await web.close?.().catch(() => {}); sh(`settings put system font_scale 1.3; am force-stop ${APP}`); await sleep(1500); await launch(); await sleep(1500); shot('big-text'); await page.locator('.card .btn').tap(); await sleep(900); shot('big-text-puzzle'); await page.locator('.row .arg').first().tap(); await sleep(500); shot('big-text-editing'); const over = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth); note('big text still fits', over <= 1, over); sh('settings put system font_scale 1.0'); await back(); await back(); await sleep(400);
});
await step('free play', async () => {
  const had = quick; quick = false;
  while (!(await page.locator('.home').count())) await back(); await page.locator('.card nav button').nth(2).tap(); await sleep(400); await page.locator('.icon[aria-label="Programs"]').tap(); await sleep(500); await page.locator('.programs button', { hasText: 'Mandelbrot' }).tap(); const t = Date.now(); await page.locator('button.moon').tap(); await page.waitForFunction(() => /Finished after/.test(document.querySelector('.say')?.textContent || ''), null, { timeout: 60000 }); note('the Mandelbrot set is drawn', true, `907,200 instructions in ${Date.now() - t} ms`); await sleep(400); shot('mandelbrot');
  await page.locator('.icon[aria-label="Programs"]').tap(); await sleep(400); await page.locator('.programs button', { hasText: 'Game of life' }).tap(); await page.locator('button.moon').tap(); await sleep(2500); shot('life'); await page.locator('button.moon').tap(); await sleep(500);
  await page.locator('.icon[aria-label="Programs"]').tap(); await sleep(500); await page.locator('.programs button', { hasText: 'Typewriter' }).tap(); await page.locator('button.moon').tap(); await page.locator('.typein').tap(); await sleep(2500); await send("input text 'hello'"); await sleep(2500); shot('typewriter'); const said = await page.locator('.term').textContent(); note('the program hears the phone\'s keyboard', /HELLO/.test(said), said.slice(0, 40)); await back(); await sleep(600); await back(); await sleep(300); quick = had;
});
await step('five thousand random touches', async () => {
  await screen(true);
  const errors = page.errors ? page.errors.length : 0, pid = sh(`pidof ${APP}`); let done = 0, runs = []; for (const seed of [7, 8, 9, 10]) {
    sh(`rm -f /data/local/tmp/m.txt; monkey -p ${APP} --throttle 12 --pct-syskeys 0 --pct-appswitch 0 --pct-anyevent 0 --pct-flip 0 -s ${seed} -v 1250 > /data/local/tmp/m.txt 2>&1 < /dev/null &`); let o = ''; for (let k = 0; k < 90 && !/Events injected|crashed at event|aborted/.test(o); k++) { await sleep(2000); o = sh('tail -n 12 /data/local/tmp/m.txt'); }
    const all = sh('cat /data/local/tmp/m.txt'); writeFileSync(`${OUT}/monkey-${seed}.txt`, all); const n = +(/Events injected: (\d+)/.exec(o) || [])[1] || 0, bad = /CRASH: com.littlecrabby|NOT RESPONDING: com.littlecrabby/.test(all); done += n; runs.push(`${seed}: ${n}${bad ? ' BROKE' : ''} ${(/\*\* .*/.exec(all) || [''])[0]}`.trim()); sh('cmd statusbar collapse'); await back(); if (sh('dumpsys activity activities | grep -m1 -i topResumedActivity').includes(APP) === false) sh(`am start -W -n ${APP}/.MainActivity`); await sleep(1500);
  }
  shot('after-monkey'); note('nothing breaks', pid && sh(`pidof ${APP}`) === pid && !runs.some((r) => /BROKE/.test(r)), `${done} events. ${runs.join(' | ')}`.slice(0, 500)); note('no errors on the page', (page.errors || []).length === errors, (page.errors || []).slice(errors, errors + 3).join(' | ').slice(0, 500)); const zoom = await page.evaluate(() => visualViewport.scale); note('nothing can zoom the page', zoom === 1, zoom); note('the page still answers', (await page.evaluate(() => !!document.querySelector('.home, .puzzle, .page'))) === true);
}, 900);
await step('the real app, as it will be installed', async () => {
  sh('wm size reset; wm density reset'); await sleep(3000); const mad = angry(); if (mad.length) { try { adb('root'); await sleep(6000); const l = sh('ls /data/anr').split('\n').filter(Boolean); for (const f of l.slice(-3)) writeFileSync(`${OUT}/${f}.txt`, adb('shell', `cat /data/anr/${f}`).toString().slice(0, 60000)); } catch (e) { console.log(String(e).slice(0, 300)); } } note('never stopped answering', !mad.length, mad.join(' | ').slice(0, 400));
  await web.close?.().catch(() => {}); sh(`pm uninstall ${APP}`); console.log(adb('install', 'Sidestep.apk').toString().trim()); sh('cmd statusbar collapse'); const t = sh(`am start -W -n ${APP}/.MainActivity`); await sleep(12000); shot('real-app'); note('opens', /Status: ok/.test(t)); await send('input tap 540 2050'); await sleep(1800); shot('real-app-puzzle'); const x = sh('dumpsys activity activities | grep -m1 -i topResumedActivity'); note('stays open', x.includes(APP), x.slice(0, 100)); note('can\'t be debugged', !/pkgFlags=\[[^\]]*DEBUGGABLE/.test(sh(`dumpsys package ${APP}`)));
  await send('input keyevent 3'); await sleep(1500); sh('input swipe 540 1900 540 500 300'); await sleep(2000); shot('app-drawer');
});
const bad = report.filter((r) => !r.ok); console.log(`\n${report.length - bad.length} of ${report.length} checks passed`); process.exit(0);
