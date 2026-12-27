// Drives the installed app on a simulated phone with real touches, and writes down what happened.
import { _android } from 'playwright';
import { execFileSync, spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
const APP = 'com.littlecrabby.driftwall', OUT = 'out', report = []; let shots = 0, page, web, device, dpr = 2.625;
const adb = (...a) => execFileSync('adb', a, { maxBuffer: 1 << 28, timeout: 120000 }), sh = (c) => adb('shell', c).toString().trim(), sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const shot = (name) => { try { writeFileSync(`${OUT}/${String(++shots).padStart(2, '0')}-${name}.png`, adb('exec-out', 'screencap', '-p')); } catch (e) { console.log('no screenshot', e.message); } };
const note = (what, ok, more = '') => { report.push(!!ok); console.log(`${ok ? 'PASS' : 'FAIL'}  ${what}${more !== '' ? `  [${more}]` : ''}`); };
const step = async (name, f) => {
  console.log(`\n== ${name}`);
  try { await f(); } catch (e) { shot('stopped'); note(`${name}: ran to the end`, false, String(e.stack || e).slice(0, 700)); }
  const c = adb('logcat', '-d', '-b', 'crash').toString(); if (c.includes(APP)) { note('no crash', false, c.slice(0, 1500)); adb('logcat', '-b', 'crash', '-c'); }
};
const input = spawn('adb', ['shell'], { stdio: ['pipe', 'pipe', 'inherit'] }), waiting = [];
input.stdout.on('data', (d) => { for (const _ of d.toString().matchAll(/DONE/g)) waiting.shift()?.(); });
const send = (c) => new Promise((r) => { waiting.push(r); input.stdin.write(`${c}; echo DONE\n`); }), back = async () => { await send('input keyevent 4'); await sleep(600); };
/** A real finger tap in the middle of an element. */
async function tap(loc) {
  await loc.waitFor({ state: 'visible', timeout: 15000 }); await loc.evaluate((e) => e.scrollIntoView({ block: 'center', inline: 'nearest' })); await sleep(250);
  const b = await loc.boundingBox(); await send(`input tap ${Math.round((b.x + b.width / 2) * dpr)} ${Math.round((b.y + b.height / 2) * dpr)}`); await sleep(350);
}
async function launch() {
  const t = sh(`am start -W -n ${APP}/.MainActivity`); web = await device.webView({ pkg: APP }, { timeout: 40000 }); page = await web.page(); page.errors ||= [];
  page.on('pageerror', (e) => { page.errors.push(e.message); console.log('PAGE ERROR', e.stack); });
  await page.waitForFunction(() => document.body.innerText.trim() || document.querySelector('canvas'), null, { timeout: 60000 }); dpr = await page.evaluate(() => devicePixelRatio); return t;
}
/** What Shell.keep(f, …) wrote. */
const saved = (f) => { try { return JSON.parse(sh(`run-as ${APP} cat files/${f}.json`)); } catch { return null; } };

[device] = await _android.devices(); device.setDefaultTimeout(30000);
await step('install and open', async () => {
  console.log(adb('install', '-r', '-t', 'driftwall-test.apk').toString().trim()); sh('settings put system screen_off_timeout 1800000; svc power stayon true; settings put global hide_error_dialogs 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0'); adb('logcat', '-b', 'crash', '-c');
  const asked = (/requested permissions:([\s\S]*?)(install permissions|User 0)/.exec(sh(`dumpsys package ${APP}`)) || [])[1] || ''; note('asks for the camera and nothing else', (asked.match(/android\.permission\.\w+/g) || []).join() === 'android.permission.CAMERA', asked.trim().slice(0, 200)); note('the camera is not allowed until asked for', !/android\.permission\.CAMERA: granted=true/.test(sh(`dumpsys package ${APP}`)));
  const t = await launch(); note('opens', /Status: ok/.test(t), (/TotalTime: (\d+)/.exec(t) || [])[1] + ' ms'); await sleep(1500); shot('first-screen');
  const net = await page.evaluate(async () => { try { await fetch('https://example.com', { mode: 'no-cors' }); return 'reached the internet'; } catch (e) { return String(e.message); } }); note("can't reach the internet", net !== 'reached the internet', net);
});
const get = (f, a) => page.evaluate(f, a), until = async (f, ms = 90000) => { try { await page.waitForFunction(f, null, { timeout: ms, polling: 400 }); return true; } catch { return false; } };
/** Taps until it takes. On a machine this slow, a quick tap can turn into a long press. */
const tapFor = async (loc, f) => { for (let i = 0; i < 4; i++) { await tap(loc); if (await until(f, 12000)) return true; } return false; };
const bubble = () => get(() => { const b = [...__app.act.values()].filter((b) => b.mode === 'in' && b.body > 0.8 && b.x > 70 && b.x < innerWidth - 70 && b.y > 150 && b.y < innerHeight - 260)[0]; return b && [b.x, b.y, b.id]; });
/** Presses a button on one of the phone's own dialogs. */
const press = async (ids) => { for (let i = 0; i < 20; i++) { let x = ''; try { sh('rm -f /sdcard/d.xml; uiautomator dump /sdcard/d.xml'); x = sh('cat /sdcard/d.xml'); } catch { /* the screen was busy */ } for (const id of ids) { const m = new RegExp(`resource-id="[^"]*${id}"[^>]*bounds="\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]"`).exec(x); if (m) { await send(`input tap ${(+m[1] + +m[3]) >> 1} ${(+m[2] + +m[4]) >> 1}`); await sleep(1500); return true; } } await sleep(1200); } return false; };
await step('the wall', async () => {
  note('3D drawing works', await get(() => !!__app.scene), await get(() => { const g = __app.scene?.gl, e = g?.getExtension('WEBGL_debug_renderer_info'); return e ? g.getParameter(e.UNMASKED_RENDERER_WEBGL) : ''; }));
  note('the wall fills with creatures', await until(() => [...__app.act.values()].filter((b) => b.body > 0.8).length > 12, 150000), await get(() => `${__app.act.size} bubbles, ${__app.shapes().have.size} shapes, ${__app.shapes().solo ? 'made on the page' : __app.shapes().workers.length + ' workers'}, ${innerWidth}x${innerHeight}`)); shot('wall');
  await get(() => { window.__ev = []; for (const k of ['pointerdown', 'pointermove', 'pointerup', 'pointercancel']) addEventListener(k, (e) => __ev.push(`${k.slice(7)}@${e.clientX | 0}`), true); window.__from = __app.V.pos; });
  let spun = false, tries = 0; while (!spun && tries < 5) { tries++; await send(`input swipe 900 1100 250 1120 ${300 + tries * 150}`); spun = await until(() => Math.abs(__app.V.pos - window.__from) > 60, 9000); } note('a swipe spins it', spun, `try ${tries}, ${await get(() => `${window.__from | 0} to ${__app.V.pos | 0}, saw ${__ev.slice(0, 14).join(' ')}`)}`);
  note('sorts by colour', await tapFor(page.locator('[data-sort=colour]'), () => __app.store.sort === 'colour')); await sleep(9000); shot('by-colour');
  await tapFor(page.locator('[data-sort=number]'), () => __app.store.sort === 'number'); await sleep(2500);
});
await step('meeting one', async () => {
  await until(() => [...__app.act.values()].filter((b) => b.mode === 'in' && b.body > 0.8).length > 12); const q = await bubble(); await send(`input tap ${Math.round(q[0] * dpr)} ${Math.round(q[1] * dpr)}`); note('a tap pops its bubble', await until(() => __app.stage.phase === 'out'), await get(() => __app.stage.s?.name)); await sleep(6000); shot('met');
  await tapFor(page.locator('.keep'), () => __app.store.kept.size === 1); await sleep(2500); note('keeping one is saved in the app', saved('driftwall')?.kept?.length === 1, JSON.stringify(saved('driftwall'))); await tap(page.locator('.hear')); await tap(page.locator('#turn .next')); note('the next one comes along', await until(() => __app.stage.phase === 'out')); await sleep(3000); shot('next');
  await back(); note('back goes to the wall', await until(() => !__app.stage.id)); await sleep(1500);
});
await step('filter and find', async () => {
  await tapFor(page.locator('#b-filter'), () => __app.ui.view === 'filter'); await sleep(900); await tapFor(page.locator('[data-air="6"]'), () => __app.order.length === 85); await sleep(1200); shot('filter'); note('the filter works', await get(() => __app.order.length === 85)); await back(); note('back closes the sheet', await until(() => __app.ui.view === 'dock'));
  await tapFor(page.locator('#b-find'), () => !document.querySelector('#find').hidden); await sleep(2500); shot('keyboard'); await page.locator('#q').fill('sleepy'); note('typing finds them', await until(() => __app.order.length > 0 && __app.order.length < 5), await get(() => __app.order.length)); await sleep(4000); shot('find'); await send('input keyevent 4'); await sleep(1200); await get(() => { if (!document.querySelector('#find').hidden) appBack(); }); await tapFor(page.locator('#b-filter'), () => __app.ui.view === 'filter'); await sleep(800); await tapFor(page.locator('.view.on .clear'), () => __app.order.length === 1024); await sleep(800); await back(); note('everyone comes back', await until(() => __app.order.length === 1024));
  await tapFor(page.locator('#b-more'), () => __app.ui.view === 'more'); await sleep(1500); shot('more'); await tapFor(page.locator('[data-go=about]'), () => __app.ui.view === 'about'); await sleep(2500); shot('about'); await back(); await back(); await sleep(600);
});
await step('the room view', async () => {
  await tap(page.locator('#b-see')); await until(() => document.querySelector('#b-see').getAttribute('aria-pressed') === 'true', 20000); await sleep(5000); shot('camera-question'); note('the phone asks first', await press(['permission_deny_button'])); await sleep(1500); shot('camera-refused'); note('saying no is fine', await get(() => document.querySelector('#toast').textContent.includes('camera') && document.querySelector('#b-see').getAttribute('aria-pressed') === 'false'));
  await tap(page.locator('#b-see')); await sleep(6000); note('it asks again', await press(['permission_allow_foreground_only_button', 'permission_allow_button'])); note('the room appears behind the wall', await until(() => __app.scene.see > 0.6), await get(() => { const v = document.querySelector('#cam'); return `${v.videoWidth}x${v.videoHeight}`; })); await sleep(3000); shot('room');
  sh('input keyevent 3'); await sleep(3000); note('the camera stops when you leave', await until(() => !document.querySelector('#cam').srcObject, 20000)); sh(`am start -n ${APP}/.MainActivity`); note('and comes back with you', await until(() => __app.scene.see > 0.6)); note('it turns off', await tapFor(page.locator('#b-see'), () => !document.querySelector('#cam').srcObject && __app.scene.see === 0));
});
await step('sideways, big text, closed and reopened', async () => {
  await page.evaluate(() => { window.sameOne = 1; }); sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); await sleep(9000); shot('sideways');
  note('turning the phone keeps everything', (await page.evaluate(() => window.sameOne)) === 1); { const q = await get(() => { const b = [...__app.act.values()].filter((b) => b.mode === 'in' && b.y > 90 && b.y < innerHeight - 150 && b.x > 100 && b.x < innerWidth - 150)[0]; return b && [b.x, b.y]; }); if (q) { const L = sh('dumpsys window displays | grep -o "cutout=[^ ]*" | head -1'); await send(`input tap ${Math.round(q[0] * dpr)} ${Math.round(q[1] * dpr)}`); await until(() => __app.stage.phase === 'out'); await sleep(4000); shot('sideways-met'); await get(() => { if (__app.stage.id) appBack(); }); void L; } } sh('settings put system user_rotation 0'); await sleep(1500);
  await web.close?.().catch(() => {}); sh(`settings put system font_scale 1.3; am force-stop ${APP}`); await sleep(1500); await launch(); await sleep(1500); shot('big-text');
  await until(() => [...__app.act.values()].filter((b) => b.body > 0.8).length > 8); { const q = await bubble(); if (q) { await send(`input tap ${Math.round(q[0] * dpr)} ${Math.round(q[1] * dpr)}`); await until(() => __app.stage.phase === 'out'); await sleep(3500); shot('big-text-met'); await get(() => appBack()); await sleep(1500); } } note('what was kept is still there', await get(() => __app.store.kept.size === 1)); note('big text still fits the screen', await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)); sh('settings put system font_scale 1.0');
});
await step('a thousand random touches', async () => {
  const o = execFileSync('adb', ['shell', `monkey -p ${APP} --throttle 60 --pct-syskeys 0 --pct-appswitch 0 --pct-anyevent 0 -s 11 -v 1000 2>&1 | tail -3`], { timeout: 600000 }).toString(); await sleep(2000); shot('after-monkey');
  note('nothing breaks', !/CRASH|ANR|aborted/i.test(o) && /Monkey finished/.test(o), o.replace(/\s+/g, ' ').slice(0, 200)); note('no page errors', !(page.errors || []).length, (page.errors || []).slice(0, 3).join(' | '));
});
console.log(`\n${report.filter(Boolean).length} of ${report.length} checks passed`); process.exit(0);
