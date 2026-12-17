// 3.2.48: „Kein Spam“ direkt in der Phishing-Warnung (Mail im Posteingang, DMARC fehlgeschlagen)
const { _electron } = require('playwright-core');
const fs = require('fs'); const path = require('path');
const { ImapFlow } = require(path.resolve(__dirname, '../app/node_modules/imapflow'));
const APP = path.resolve(__dirname, '../app');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function launch(dir) {
  const app = await _electron.launch({ executablePath: require('electron'), args: [APP, '--no-sandbox'], env: { ...process.env, SIMPLEMAIL_DATA: dir } });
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
const mail = (from, name, subject, id, auth = true) => [`From: ${name} <${from}>`, 'To: ortie@test.local', `Subject: ${subject}`,
  'Date: Wed, 16 Dec 2026 10:00:00 +0100', `Message-ID: <${id}.${Date.now()}@x>`,
  ...(auth ? ['Authentication-Results: mx.test.local; spf=pass smtp.mailfrom=x; dkim=fail; dmarc=fail (p=none dis=none) header.from=' + from.split('@')[1]] : []),
  'MIME-Version: 1.0', 'Content-Type: text/plain; charset=utf-8', '', 'Sehr geehrter Herr Dworak, das neue Heft ist da.', ''].join('\r\n');
(async () => {
  await imap(async (c) => {
    await c.append('INBOX', mail('info@energieverbraucher.de', 'Bund der Energieverbraucher e.V.', 'Energiedepesche 4-2026', 'a'), []);
    await c.append('INBOX', mail('x@fremd.example', '"rechnung@stadtwerke.de"', 'Ihre Rechnung', 'b', false), []);
  });
  const D = path.join(__dirname, 'data-keinspam'); fs.rmSync(D, { recursive: true, force: true });
  let { app, page } = await launch(D);
  await page.evaluate(async (a) => { await api.call('accounts:save', a, 'geheim'); }, acc);
  await app.close();
  ({ app, page } = await launch(D));
  await page.keyboard.press('Escape');
  await page.waitForSelector('.row[data-key]', { timeout: 20000 });
  await page.evaluate(async () => { while (S.loading || S.pending) await new Promise((r) => setTimeout(r, 50)); });
  const open = async (subj) => { await page.locator('.row[data-key]', { hasText: subj }).first().click(); await sleep(1500); };

  await open('Energiedepesche');
  check('Rote Warnung (DMARC) im Posteingang', await page.locator('.danger-banner').count() === 1);
  check('… mit Knopf „Kein Spam“', await page.locator('.danger-banner [data-act="not-spam-here"]').count() === 1);
  await page.click('.danger-banner [data-act="not-spam-here"]'); await sleep(800);
  check('Nach „Kein Spam“: keine rote Warnung mehr', await page.locator('.danger-banner').count() === 0);
  check('… nur noch Hinweis zur Absenderprüfung', await page.locator('.auth-note').count() === 1);
  const st = await page.evaluate(() => api.call('settings:get'));
  check('Absender als vertrauenswürdig gespeichert (wird synchronisiert)', !!(st.trusted || {})['info@energieverbraucher.de'] && !st.trusted['info@energieverbraucher.de'].deleted);
  check('Mail bleibt im Posteingang', await page.locator('.row[data-key]', { hasText: 'Energiedepesche' }).count() === 1);
  await page.screenshot({ path: path.join(__dirname, 'shot-keinspam.png') });
  await page.click('.auth-note [data-act="warn-again"]'); await sleep(600);
  check('„Wieder warnen“ zeigt die rote Warnung wieder', await page.locator('.danger-banner').count() === 1);

  // Andere Warnung (falsche Adresse im Absendernamen): kein „Kein Spam“ in der Warnung (nur Spam)
  await open('Ihre Rechnung');
  const t = await page.locator('.danger-banner').innerText().catch(() => '');
  console.log('Warnung:', t.replace(/\s+/g, ' ').slice(0, 200));
  check('Falscher Absendername: Warnung da', /Absendername zeigt/.test(t));
  check('Falscher Absendername: kein „Kein Spam“-Knopf', await page.locator('.danger-banner [data-act="not-spam-here"]').count() === 0);

  check(`Version ${require('../app/package.json').version} (package.json = App)`, (await app.evaluate(({ app: a }) => a.getVersion())) === require('../app/package.json').version);
  await app.close();
  console.log(fail ? `FEHLER: ${fail}` : 'ALLE TESTS OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
