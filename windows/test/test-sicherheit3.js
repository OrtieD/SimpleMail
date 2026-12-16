// 3.2.47 (Sicherheitscheck Dezember 2026): erweiterte Liste gefährlicher Dateitypen (gleich auf Windows, Mac, Android)
// und „Zertifikat nicht prüfen“ wird bei einem per Sync neu angelegten Konto nicht übernommen
const { _electron } = require('playwright-core');
const fs = require('fs'); const path = require('path');
const { ImapFlow } = require(path.resolve(__dirname, '../app/node_modules/imapflow'));
const APP = path.resolve(__dirname, '../app');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function launch(dir) {
  const app = await _electron.launch({ executablePath: require('electron'), args: [APP, '--no-sandbox'],
    env: { ...process.env, SIMPLEMAIL_DATA: dir, SIMPLEMAIL_MOTW_TEST: '1' } });
  const page = await app.firstWindow();
  page.on('pageerror', (e) => console.log('PAGEERROR', e.message));
  await page.waitForLoadState('domcontentloaded'); await sleep(1500);
  return { app, page };
}
const acc = { displayName: 'ortie', email: 'ortie@test.local', username: 'ortie@test.local', imapHost: '127.0.0.1', imapPort: 1143, smtpHost: '127.0.0.1', smtpPort: 2525 };
let fail = 0; const check = (name, ok) => { console.log(ok ? 'OK  ' : 'FAIL', name); if (!ok) fail++; };
const imap = async (fn) => {
  const c = new ImapFlow({ host: '127.0.0.1', port: 1143, secure: false, auth: { user: 'ortie@test.local', pass: 'geheim' }, logger: false });
  await c.connect(); try { return await fn(c); } finally { await c.logout(); }
};
(async () => {
  const b64 = (s) => Buffer.from(s).toString('base64');
  const part = (name) => [`--B`, `Content-Type: application/octet-stream; name="${name}"`, `Content-Disposition: attachment; filename="${name}"`,
    'Content-Transfer-Encoding: base64', '', b64('fake'), ''];
  const names = ['zugang.rdp', 'sandbox.wsb', 'start.jnlp', 'profil.mobileconfig', 'hilfe.dll', 'daten.iqy', 'Archiv.zip', 'Foto.jpg'];
  const raw = ['From: Mallory <mallory@example.com>', 'To: ortie@test.local', 'Subject: Neue Dateitypen',
    'Date: Wed, 16 Dec 2026 08:00:00 +0100', `Message-ID: <sec3.${Date.now()}@x>`, 'MIME-Version: 1.0',
    'Content-Type: multipart/mixed; boundary="B"', '', '--B', 'Content-Type: text/plain; charset=utf-8', '', 'Siehe Anhang.', '',
    ...names.flatMap(part), '--B--', ''].join('\r\n');
  await imap((c) => c.append('INBOX', raw, []));

  const D = path.join(__dirname, 'data-sicherheit3'); fs.rmSync(D, { recursive: true, force: true });
  let { app, page } = await launch(D);
  await page.evaluate(async (a) => { await api.call('accounts:save', a, 'geheim'); }, acc);
  await app.close();
  ({ app, page } = await launch(D));
  await page.keyboard.press('Escape');
  await page.waitForSelector('.row[data-key]', { timeout: 20000 });
  await page.evaluate(async () => { while (S.loading || S.pending) await new Promise((r) => setTimeout(r, 50)); });
  await page.locator('.row[data-key]', { hasText: 'Neue Dateitypen' }).first().click();
  await page.waitForSelector('[data-act="att-open"]', { timeout: 15000 });
  const atts = await page.evaluate(() => S.bodies[S.selected].attachments.map((a) => ({ filename: a.filename, risk: a.risk })));
  console.log(JSON.stringify(atts.map((a) => [a.filename, a.risk])));
  const risk = (n) => (atts.find((a) => a.filename === n) || {}).risk;
  for (const n of ['zugang.rdp', 'sandbox.wsb', 'start.jnlp', 'profil.mobileconfig', 'hilfe.dll', 'daten.iqy']) check(`${n} → gesperrt`, risk(n) === 'blocked');
  check('Archiv.zip → Rückfrage', risk('Archiv.zip') === 'dangerous');
  check('Foto.jpg → unbedenklich', risk('Foto.jpg') === '');
  await page.keyboard.press('Escape');

  // Sync ohne Passwort: neues Konto vom anderen Gerät mit allowInvalidCerts → wird angelegt, aber mit Zertifikatsprüfung
  await page.evaluate(async () => { S.settings.sync = { enabled: true, accountEmail: 'ortie@test.local' }; await api.call('settings:set', S.settings); });
  await page.evaluate(() => api.call('sync:now'));
  const box = await imap(async (c) => (await c.list()).find((f) => f.name === 'SimpleMail-Sync').path);
  const doc = { format: 1, accounts: { 'zweit@test.local': { email: 'zweit@test.local', displayName: 'Zweit', username: 'zweit@test.local',
    imapHost: 'imap.zweit.example', imapPort: 993, smtpHost: 'smtp.zweit.example', smtpPort: 465, allowInvalidCerts: true, updatedAt: Date.now() + 1e6 } },
  snippets: {}, rules: {}, contacts: {}, snoozes: {}, trusted: {}, blocked: {}, prefs: {} };
  const syncRaw = ['From: ortie@test.local', 'To: ortie@test.local', 'Subject: SimpleMail Sync – bitte nicht löschen', 'MIME-Version: 1.0',
    'Content-Type: multipart/mixed; boundary="S"', '', '--S', 'Content-Type: text/plain', '', 'x', '', '--S',
    'Content-Type: application/json; name="simplemail-sync.json"', 'Content-Disposition: attachment; filename="simplemail-sync.json"', '',
    JSON.stringify(doc), '', '--S--', ''].join('\r\n');
  await imap((c) => c.append(box, syncRaw, ['\\Seen']));
  const sr = await page.evaluate(() => api.call('sync:now'));
  console.log('Sync:', JSON.stringify(sr));
  const accs = await page.evaluate(() => api.call('accounts:list'));
  const z = accs.find((a) => a.email === 'zweit@test.local');
  check('Konto aus Sync angelegt', !!z);
  check('… mit Zertifikatsprüfung (allowInvalidCerts aus)', !!z && !z.allowInvalidCerts);
  check('Eigenes Konto unverändert', !(accs.find((a) => a.email === 'ortie@test.local') || {}).allowInvalidCerts);

  check(`Version ${require('../app/package.json').version} (package.json = App)`, (await app.evaluate(({ app: a }) => a.getVersion())) === require('../app/package.json').version);
  check('Electron 45.7.0', (await app.evaluate(() => process.versions.electron)) === '45.7.0');
  await app.close();
  console.log(fail ? `FEHLER: ${fail}` : 'ALLE TESTS OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
