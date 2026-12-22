// Prüft 3.2.50: Internetseite aus dem Browser mailen
// – Lesezeichen „Seite mailen“ ruft simplemail://mail?url=…&title=…&text=… auf (Kaltstart und laufende App)
// – Betreff = Seitentitel, Text = Titel + Link (als echter Link) + markierter Text, nichts wird gesendet
// – Schema simplemail in der Registrierung (mit "--" vor %1), unsichere Links (javascript:, file:) werden ignoriert
// – Einstellungen: „Lesezeichen kopieren“ legt den Code in die Zwischenablage; der Code selbst erzeugt den richtigen Link
const { _electron } = require('playwright-core');
const { spawn } = require('child_process');
const fs = require('fs'); const path = require('path');
const APP = path.resolve(__dirname, '../app');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const D = '/tmp/smWeb'; const REG = '/tmp/smWeb.reg'; const EXT = '/tmp/smWeb-ext.log';
const baseEnv = () => ({ ...process.env, SIMPLEMAIL_DATA: D, SIMPLEMAIL_REG_FILE: REG, SIMPLEMAIL_EXTERNAL_LOG: EXT, SIMPLEMAIL_FAKE_DEFAULT: '0' });
async function launch(extra = []) {
  const app = await _electron.launch({ executablePath: require('electron'), args: [APP, '--no-sandbox', ...extra], env: baseEnv() });
  const page = await app.firstWindow();
  page.on('pageerror', (e) => console.log('PAGEERROR', e.message));
  await page.waitForLoadState('domcontentloaded'); await sleep(2000);
  return { app, page };
}
const acc = { displayName: 'Ortie', email: 'ortie@test.local', username: 'ortie@test.local', imapHost: '127.0.0.1', imapPort: 1143, smtpHost: '127.0.0.1', smtpPort: 2525 };
let fail = 0; const check = (name, ok) => { console.log(ok ? 'OK  ' : 'FAIL', name); if (!ok) fail++; };
const composeVals = (page) => page.evaluate(() => ({
  open: !!document.querySelector('.dialog.compose'),
  to: document.querySelector('#c-to') && document.querySelector('#c-to').value,
  subject: document.querySelector('#c-subject') && document.querySelector('#c-subject').value,
  body: document.querySelector('#c-body') && document.querySelector('#c-body').innerText,
  links: [...document.querySelectorAll('#c-body a[href]')].map((a) => a.getAttribute('href')),
}));
const closeCompose = async (page) => { await page.click('.dialog.compose [data-x="cancel"]'); await sleep(400);
  if (await page.$('.dialog.compose')) { const b = await page.$('#modal-root .primary, #modal-root .danger'); if (b) await b.click(); await sleep(300); } };
const link = (q) => `simplemail://mail?${q}`;
const enc = encodeURIComponent;
(async () => {
  for (const f of [D, REG, EXT]) fs.rmSync(f, { recursive: true, force: true });
  let { app, page } = await launch();
  await page.evaluate(async (a) => { await api.call('accounts:save', a, 'geheim'); }, acc);
  check(`Version ${require('../app/package.json').version} (package.json = App)`, (await app.evaluate(({ app: a }) => a.getVersion())) === require('../app/package.json').version);
  const reg = fs.existsSync(REG) ? fs.readFileSync(REG, 'utf8') : '';
  const exe = await app.evaluate(() => process.execPath);
  check('Schema simplemail registriert', reg.includes('[HKEY_CURRENT_USER\\Software\\Classes\\simplemail]') && /\[HKEY_CURRENT_USER\\Software\\Classes\\simplemail\]\r\n@="URL:SimpleMail Seite mailen"\r\n"URL Protocol"=""/.test(reg));
  check('simplemail-Befehl mit "--" vor %1', reg.includes(`[HKEY_CURRENT_USER\\Software\\Classes\\simplemail\\shell\\open\\command]\r\n@="\\"${exe.replace(/\\/g, '\\\\')}\\" -- \\"%1\\""`));
  check('mailto-Registrierung unverändert', /URLAssociations\]\r\n"mailto"="SimpleMail\.mailto"/.test(reg));
  await app.close();

  // 1) Kaltstart über das Lesezeichen (Browser ruft: exe -- "simplemail://mail?…")
  const url1 = 'https://www.tagesschau.de/inland/artikel-100.html?x=1&y=2';
  ({ app, page } = await launch(['--', link(`url=${enc(url1)}&title=${enc('Wetter: Schnee im März – „Ü“ & mehr')}&text=${enc('Morgen schneit es.\nZweite Zeile')}`)]));
  await page.waitForSelector('.dialog.compose', { timeout: 15000 }).catch(() => {});
  let v = await composeVals(page);
  check('Kaltstart öffnet Editor', v.open);
  check('An bleibt leer', v.to === '');
  check('Betreff = Seitentitel (Umlaute, &)', v.subject === 'Wetter: Schnee im März – „Ü“ & mehr');
  check('Text enthält Titel und Link', (v.body || '').includes('Wetter: Schnee im März') && (v.body || '').includes(url1));
  check('Link ist anklickbar (a href)', v.links.includes(url1));
  check('Markierter Text als Zitat', /„Morgen schneit es\.\s*\n\s*Zweite Zeile“/.test(v.body || ''));
  await page.screenshot({ path: path.join(__dirname, 'shot-seitemailen.png') });
  await closeCompose(page);

  // 2) App läuft, Browser startet zweite Instanz → Editor im laufenden Fenster; ohne Titel → Betreff = Rechnername
  const second = spawn(require('electron'), [APP, '--no-sandbox', '--', link(`url=${enc('https://example.org/seite')}`)], { env: baseEnv(), stdio: 'ignore' });
  const code = await new Promise((r) => { second.on('close', r); setTimeout(() => r('läuft noch'), 15000); });
  check('Zweite Instanz beendet sich sofort', code === 0);
  await page.waitForSelector('.dialog.compose', { timeout: 10000 }).catch(() => {});
  v = await composeVals(page);
  check('Laufende App: Editor offen', v.open);
  check('Ohne Titel: Betreff = example.org', v.subject === 'example.org');
  check('Ohne Titel: Link im Text', (v.body || '').includes('https://example.org/seite'));
  await closeCompose(page);

  // 3) Unsichere Links öffnen keinen Editor
  for (const bad of ['javascript:alert(1)', 'file:///C:/Windows/win.ini', 'ftp://x.example/a', '']) {
    const p2 = spawn(require('electron'), [APP, '--no-sandbox', '--', link(`url=${enc(bad)}&title=Böse`)], { env: baseEnv(), stdio: 'ignore' });
    await new Promise((r) => { p2.on('close', r); setTimeout(r, 15000); });
    await sleep(800);
    check(`Abgelehnt: url=${bad || '(leer)'}`, !(await composeVals(page)).open);
  }
  check('Nur ein Fenster', (await app.windows()).length === 1);
  check('Nichts gesendet/extern geöffnet', !fs.existsSync(EXT) || !fs.readFileSync(EXT, 'utf8').trim());

  // 4) Einstellungen: Lesezeichen kopieren
  await page.evaluate(() => openSettings({ tab: 'privacy' }));
  await page.waitForSelector('#p-webshare'); await sleep(500);
  fs.rmSync(REG, { force: true });
  await app.evaluate(({ clipboard }) => clipboard.writeText(''));
  await page.click('#p-webshare'); await sleep(800);
  const clip = await app.evaluate(({ clipboard }) => clipboard.readText());
  check('Lesezeichen in Zwischenablage', clip.startsWith('javascript:') && clip.includes('simplemail://mail?url='));
  check('Knopf meldet Schema erneut an', fs.existsSync(REG) && fs.readFileSync(REG, 'utf8').includes('Classes\\simplemail]'));
  const drag = await page.getAttribute('#p-webshare-drag', 'href');
  check('Zieh-Knopf trägt denselben Code', drag === clip);
  await page.click('#p-webshare-drag'); await sleep(500);
  check('Klick auf Zieh-Knopf navigiert nicht', (await page.evaluate(() => location.protocol)) === 'file:');
  await page.locator('#p-webshare').scrollIntoViewIfNeeded();
  await page.screenshot({ path: path.join(__dirname, 'shot-seitemailen-einstellungen.png') });
  await page.keyboard.press('Escape'); await sleep(300);

  // 5) Lesezeichen-Code in einer echten Seite ausführen → erzeugt den erwarteten Link
  const produced = await app.evaluate(async ({ BrowserWindow }, code) => {
    const w = new BrowserWindow({ show: false });
    await w.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent('<title>Rezept: Käsespätzle &amp; Co</title><p id=p>Viel Käse nehmen.</p>'));
    let out = null;
    w.webContents.on('will-navigate', (e, u) => { e.preventDefault(); out = u; });
    await w.webContents.executeJavaScript(`(function(){var r=document.createRange();r.selectNodeContents(document.getElementById('p'));getSelection().addRange(r);})();` +
      decodeURIComponent(code.replace(/^javascript:/, '')));
    await new Promise((r) => setTimeout(r, 500));
    w.destroy();
    return out;
  }, clip);
  let ok = false;
  try { const u = new URL(produced); ok = u.protocol === 'simplemail:' && u.searchParams.get('title') === 'Rezept: Käsespätzle & Co' && u.searchParams.get('text') === 'Viel Käse nehmen.' && /^data:text\/html/.test(u.searchParams.get('url')); } catch { /* ok bleibt false */ }
  check(`Lesezeichen erzeugt simplemail-Link (${String(produced).slice(0, 60)}…)`, ok);
  await app.close();
  console.log(fail ? `${fail} FEHLER` : 'ALLE OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
