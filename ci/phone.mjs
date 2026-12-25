// Plays Wickwar on an emulated Android phone: alone, hosting for a browser over
// "Wi-Fi" (a forwarded port), and with a browser through the real internet relays.
// Expects: adb with one device, playwright, wickwar.apk, wickwar-test.apk, www/
import { _android as android, chromium } from 'playwright';
import { execFileSync } from 'node:child_process';
import http from 'node:http'; import dgram from 'node:dgram'; import fs from 'node:fs';

const PKG = 'app.wickwar', adb = (...a) => execFileSync('adb', a, { encoding: 'utf8', maxBuffer: 1 << 27, timeout: 180000 }), sh = (c) => adb('shell', c);
const wait = (ms) => new Promise((r) => setTimeout(r, ms)), log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const snap = (n) => fs.writeFileSync(`out/${n}.png`, execFileSync('adb', ['exec-out', 'screencap', '-p'], { maxBuffer: 1 << 27 }));
async function until(f, ms, what) { const t = Date.now(); for (;;) { let v; try { v = await f(); } catch { v = false; } if (v) return v; if (Date.now() - t > ms) throw new Error('timed out waiting for ' + what); await wait(150); } }
let failed = 0; const strays = new Set(); async function step(name, f) { const t = Date.now(); try { await f(); log('PASS', name, `(${((Date.now() - t) / 1000).toFixed(0)} s)`); } catch (e) { failed++; log('FAIL', name, '-', String(e.message).split('\n')[0]); try { snap('fail-' + name.replace(/\W+/g, '-').slice(0, 40)); } catch { /* no screen */ } } }
const need = (ok, what) => { if (!ok) throw new Error(what); };

const www = http.createServer((q, r) => { const p = q.url === '/' ? '/index.html' : q.url.split('?')[0]; fs.readFile('www' + p, (e, b) => { r.writeHead(e ? 404 : 200, { 'content-type': { js: 'text/javascript', html: 'text/html', css: 'text/css' }[p.split('.').pop()] || 'x/y' }); r.end(b); }); }).listen(8088);
const desk = await chromium.launch({ args: ['--disable-features=WebRtcHideLocalIpsWithMdns'] });
async function browserPlayer(name, url) { const c = await desk.newContext({ viewport: { width: 412, height: 892 } }); await c.addInitScript((n) => { if (!localStorage.getItem('wickwar.settings')) localStorage.setItem('wickwar.settings', JSON.stringify({ name: n, speed: 0 })); }, name); const p = await c.newPage(); p.on('pageerror', (e) => log(`[${name}] page error`, e.message)); await p.goto(url); await wait(400); return p; }
const ready = () => { const c = wickwar.game?.client, d = wickwar.screen?.debug; return !!d && c.myTurn && d.view.turn === c.state.turn && !!document.querySelector('.acts'); };
const turn = (p) => p.evaluate(async () => { const d = wickwar.screen.debug, c = wickwar.game.client; for (const a of [...wickwar.think(c.state, 2)]) { if (a[0] === 'e' || c.state.over) break; d.act(a); await new Promise((r) => setTimeout(r, 4)); } const at = c.turnAt; if (!c.state.over) d.endTurn(); if (!c.state.over && c.turnAt === at) d.endTurn(); }).catch((e) => { if (!/garbage collected/.test(e.message)) throw e; log('(the debugging tool lost track of a call; carrying on)'); });
const state = (p) => p.evaluate(() => ({ n: wickwar.game.client.log.length, over: wickwar.game.client.state?.over, round: wickwar.game.client.state?.round, status: wickwar.game.status, rtt: wickwar.game.client.link?.rtt }));
async function playOn(ps, { turns = 1e9, ms = 400000 } = {}) { const t = Date.now(); let n = 0; while (n < turns) { if (Date.now() - t > ms) throw new Error('the game stalled at ' + JSON.stringify(await Promise.all(ps.map(state)))); if ((await Promise.all(ps.map(state))).every((s) => s.over)) break; for (const p of ps) if (await p.evaluate(ready)) { await turn(p); n++; } await wait(20); } return n; }
const pids = () => sh('ps -A -o PID,NAME').split('\n').filter((l) => /wickwar|webview.*sandboxed/.test(l)).map((l) => l.trim().split(/\s+/)[0]);
const cpu = () => pids().reduce((s, p) => { try { const f = sh(`cat /proc/${p}/stat`).split(') ')[1].split(' '); return s + +f[11] + +f[12]; } catch { return s; } }, 0) / 100;
const frames = () => +(sh(`dumpsys gfxinfo ${PKG}`).match(/Total frames rendered: (\d+)/)?.[1] || 0);

log('Android', sh('getprop ro.build.version.release').trim(), 'API', sh('getprop ro.build.version.sdk').trim(), '| WebView', (sh('dumpsys webviewupdate').match(/Current WebView package.*/) || ['?'])[0]);
let device, page;
async function openApp() { sh(`am start -W -n ${PKG}/.MainActivity`); const wv = await device.webView({ pkg: PKG }, { timeout: 40000 }); page = await wv.page(); await until(() => page.evaluate(() => !!window.wickwar?.screen), 20000, 'the page'); return page; }

await step('the release app installs and starts', async () => { log(adb('install', '-r', 'wickwar.apk').trim().split('\n').pop()); sh('logcat -c'); const s = sh(`am start -W -n ${PKG}/.MainActivity`); log(s.match(/TotalTime: \d+/)?.[0], 'ms'); const t = Date.now(); await until(() => { snap('01-release-home'); return fs.statSync('out/01-release-home.png').size > 90000; }, 45000, 'the title screen to be drawn'); log('title screen drawn', Date.now() - t, 'ms after that'); need(!/FATAL EXCEPTION/.test(sh('logcat -d')), 'it crashed'); need(sh('dumpsys activity activities').includes('app.wickwar/.MainActivity'), 'not in front'); adb('uninstall', PKG); });
await step('the test twin installs and its page can reach the phone', async () => {
  adb('install', '-r', 'wickwar-test.apk'); sh(`pm grant ${PKG} android.permission.POST_NOTIFICATIONS`); sh('logcat -c'); [device] = await android.devices(); await openApp();
  const v = await page.evaluate(() => ({ bridge: Object.keys(WickwarNative).length || typeof WickwarNative.hostStart, info: WickwarNative.info(), top: getComputedStyle(document.documentElement).getPropertyValue('--st'), bottom: getComputedStyle(document.documentElement).getPropertyValue('--sb'), secure: isSecureContext, dpr: devicePixelRatio, w: innerWidth, h: innerHeight, rtc: typeof RTCPeerConnection, ua: navigator.userAgent.match(/Chrome\/[\d.]+/)?.[0] })); log(JSON.stringify(v)); need(parseFloat(v.top) > 0, 'no inset for the status bar');
});
await step('a whole solo game', async () => {
  await page.getByText('New game').click(); await wait(700); snap('02-setup'); await page.getByText('Strike a match').click(); await until(() => page.evaluate(ready), 15000, 'my turn'); await wait(1500); snap('03-first-turn');
  await playOn([page], { turns: 6 }); await until(() => page.evaluate(ready).then(async (r) => r || (await state(page)).over), 15000, 'my turn'); await wait(1500); snap('04-midgame');
  const think = await page.evaluate(() => { const t = performance.now(); for (let i = 0; i < 5; i++) [...wickwar.think(wickwar.game.client.state, 3)]; return ((performance.now() - t) / 5).toFixed(1); }); log('one computer turn takes', think, 'ms to work out');
  const f0 = frames(), c0 = cpu(), w0 = await page.evaluate(() => wickwar.screen.board.frames); await wait(15000); log('idle for 15 s: app frames', frames() - f0, '| board drawings', (await page.evaluate(() => wickwar.screen.board.frames)) - w0, '| processor', (((cpu() - c0) / 15) * 100).toFixed(1) + '% of one core');
  await playOn([page]); await wait(2500); snap('05-result');
});
await step('the back button opens the menu and does not quit', async () => { sh('input keyevent BACK'); await wait(600); sh('input keyevent BACK'); await wait(500); need(sh('dumpsys activity activities').match(/(topResumedActivity|mResumedActivity|ResumedActivity).*wickwar/), 'the app is no longer in front'); await page.evaluate(() => wickwar.quitGame()); });
await step('hosting on Wi-Fi: a browser with no app joins and plays a full game', async () => {
  adb('forward', 'tcp:47800', 'tcp:47800'); await page.evaluate(() => localStorage.setItem('wickwar.settings', JSON.stringify({ name: 'Phone', speed: 0 }))); await page.reload(); await wait(1200);
  await page.getByText('Play with friends').click(); await wait(400); await page.getByText('Host a game').click(); const g = await until(() => page.evaluate(() => wickwar.game?.opener?.hub?.ws.readyState === 1 && { lan: wickwar.game.opener.lan, address: wickwar.game.opener.address, code: wickwar.game.code }), 15000, 'the phone server'); log('serving at', g.address, 'port', g.lan.port); await wait(2500); snap('06-lobby');
  const apk = await fetch('http://127.0.0.1:47800/wickwar.apk'); need((await apk.arrayBuffer()).byteLength === fs.statSync('wickwar-test.apk').size, 'the shared app is not intact');
  const b = await browserPlayer('Browser', 'http://127.0.0.1:47800/'); await until(() => page.evaluate(() => wickwar.game.client.room.seats.some((s) => s.name === 'Browser')), 15000, 'the browser to sit down'); await page.getByText('Start the game').click(); await until(() => b.evaluate(() => !!wickwar.screen.debug), 10000, 'the game'); need((await state(b)).status === 'lan', 'not on Wi-Fi but ' + (await state(b)).status);
  await playOn([page, b]); const [x, y] = [await state(page), await state(b)]; need(x.over && x.over === y.over && x.n === y.n, 'the two screens disagree'); await b.evaluate(() => wickwar.game.client.ping()); await wait(300); log('same result on both,', x.n, 'actions, reply time', (await state(b)).rtt, 'ms'); await b.context().close();
});
await step('rooms are found nearby', async () => {
  adb('emu', 'redir', 'add', 'udp:47799:47799'); const s = dgram.createSocket('udp4'); let got = ''; s.on('message', (m) => { got = m.toString(); }); for (let i = 0; i < 5 && !got; i++) { s.send('WICKWAR?', 47799, '127.0.0.1'); await wait(500); } s.close(); log('answer:', got.slice(0, 160)); need(got.startsWith('WICKWAR!{'), 'no answer');
  await page.evaluate(() => { window.heard = []; const old = window.onWickwar; window.onWickwar = (t, d) => { if (t === 'found') heard.push(d); old(t, d); }; WickwarNative.scan(''); }); await wait(2500); log('the phone hears itself:', JSON.stringify(await page.evaluate(() => heard))); await page.evaluate(() => wickwar.quitGame());
});
let guest;
await step('over the real internet: meet through public relays, then talk directly', async () => {
  await page.evaluate(() => localStorage.setItem('wickwar.setup', JSON.stringify({ size: 'M', dawn: 30, timer: 45 }))); await page.getByText('Play with friends').click(); await wait(400); await page.getByText('Host a game').click(); await until(() => page.evaluate(() => wickwar.game?.opener?.room?.ready), 25000, 'any public relay'); await wait(6000);
  log('relays reached from the phone:', JSON.stringify(await page.evaluate(() => wickwar.game.opener.room.brokers.map((b) => [b.url, !!b.mq?.ready])))); const code = await page.evaluate(() => wickwar.game.code);
  guest = await browserPlayer('Far', 'http://localhost:8088/'); await guest.getByText('Play with friends').click(); await guest.locator('input.code').fill(code); const t = Date.now(); await guest.locator('.btn', { hasText: /^Join$/ }).click(); await until(() => page.evaluate(() => wickwar.game.client.room.seats.some((s) => s.name === 'Far')), 30000, 'the far player'); log('seated after', Date.now() - t, 'ms');
  await until(async () => (await state(guest)).status === 'direct', 25000, 'a direct line').then(() => log('direct after', Date.now() - t, 'ms'), (e) => log('no direct line here, playing through the relay:', e.message)); await guest.evaluate(() => wickwar.game.client.ping()); await wait(1200); const s = await state(guest); log('connection', s.status, 'reply time', s.rtt, 'ms'); snap('07-lobby-internet');
  await page.getByText('Start the game').click(); await until(() => guest.evaluate(() => !!wickwar.screen.debug), 10000, 'the game'); await playOn([page, guest], { turns: 6 });
});
await step('the hosting phone goes in a pocket: the game goes on', async () => {
  sh('input keyevent HOME'); await wait(1000); sh('input keyevent SLEEP'); log('background service:', /GameService/.test(sh(`dumpsys activity services ${PKG}`)) && /isForeground=true/.test(sh(`dumpsys activity services ${PKG}`)));
  const a = await state(guest), t = Date.now(); let turns = 0; while (Date.now() - t < 150000) { if (await guest.evaluate(ready)) { await turn(guest); turns++; } await wait(300); }
  const b = await state(guest); log('in 150 s asleep:', turns, 'guest turns, from action', a.n, 'to', b.n, 'round', a.round, 'to', b.round, '| guest sees', b.status); const n = sh('dumpsys notification --noredact'); log('"Your turn" notification:', /Your turn/.test(n) && n.includes(PKG)); need(b.round > a.round, 'the game stopped');
  sh('input keyevent WAKEUP'); sh('wm dismiss-keyguard'); await wait(800); sh(`am start -n ${PKG}/.MainActivity`); await wait(2500); await playOn([page, guest], { turns: 2 }); snap('08-back-from-pocket'); need((await state(page)).n === (await state(guest)).n, 'out of step');
});
await step('the hosting phone quits: the far player takes over and the phone comes back as a guest', async () => {
  sh(`am force-stop ${PKG}`); const t = Date.now(); await wait(1500); await until(async () => (await guest.evaluate(() => wickwar.game.stranded)) === true || (await state(guest)).status === 'hosting', 70000, 'the guest to notice'); log('noticed after', Date.now() - t, 'ms'); if ((await state(guest)).status !== 'hosting') await guest.getByText('Carry on here').click(); await until(async () => (await state(guest)).status === 'hosting', 5000, 'the guest to host');
  await openApp(); await wait(1000); snap('09-home-rejoin'); await page.getByText(/Rejoin room/).click(); await until(async () => ['relay', 'direct'].includes((await state(page)).status), 45000, 'the phone to get back in'); await playOn([page, guest], { turns: 4 }); need((await state(page)).n === (await state(guest)).n, 'out of step'); log('phone is now', JSON.stringify(await state(page)));
});
await step('landscape, the invite sheet and sending the app', async () => {
  sh('settings put system accelerometer_rotation 0'); sh('settings put system user_rotation 1'); await wait(2500); snap('10-landscape'); sh('settings put system user_rotation 0'); await wait(1500); await page.evaluate(() => WickwarNative.share('Join my Wickwar game! Room code: ABC234')); await wait(2500); snap('11-share'); sh('input keyevent BACK'); await wait(800); await page.evaluate(() => WickwarNative.shareApp()); await wait(3000); snap('12-send-app'); sh('input keyevent BACK'); await wait(500);
  await page.evaluate(() => wickwar.quitGame()); await wait(500); sh(`am start -a android.intent.action.VIEW -d wickwar://join/ABC234 ${PKG}`); await wait(1500); need((await page.evaluate(() => document.querySelector('input.code')?.value)) === 'ABC234', 'the invitation link was not opened');
});
const lc = sh('logcat -d'); fs.writeFileSync('out/logcat.txt', lc.split('\n').filter((l) => /wickwar|Wickwar|AndroidRuntime|chromium|cr_/.test(l)).slice(-1500).join('\n')); log('crashes in the log:', (lc.match(/FATAL EXCEPTION/g) || []).length); log(failed ? `${failed} step(s) failed` : 'everything passed');
await desk.close(); www.close(); process.exit(0);
