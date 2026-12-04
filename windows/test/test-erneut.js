// 3.2.46: „Erneut senden“ – gesendete/eigene Mail mit Empfängern, Betreff, Text und Anhängen neu öffnen und senden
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
const acc = { displayName: 'Ortie', email: 'ortie@test.local', username: 'ortie@test.local', imapHost: '127.0.0.1', imapPort: 1143, smtpHost: '127.0.0.1', smtpPort: 2525 };
let fail = 0; const check = (name, ok) => { console.log(ok ? 'OK  ' : 'FAIL', name); if (!ok) fail++; };
const imap = async (fn) => {
  const c = new ImapFlow({ host: '127.0.0.1', port: 1143, secure: false, auth: { user: 'ortie@test.local', pass: 'geheim' }, logger: false });
  await c.connect(); try { return await fn(c); } finally { await c.logout(); }
};
const mailsIn = (box) => imap(async (c) => {
  const out = []; let lock;
  try {
    lock = await c.getMailboxLock(box);
    for await (const m of c.fetch('1:*', { envelope: true, source: true })) {
      out.push({ subject: m.envelope.subject, to: (m.envelope.to || []).map((x) => x.address).join(','), cc: (m.envelope.cc || []).map((x) => x.address).join(','), source: m.source.toString() });
    }
  } catch { /* leer */ } finally { if (lock) lock.release(); }
  return out;
});
const visible = (page, sel) => page.evaluate((s) => { const e = document.querySelector(s); return !!e && e.offsetParent !== null; }, sel);
const B = 'XXgrenzeXX';
const sentMail = [
  'From: Ortie <ortie@test.local>', 'To: Freund <freund@web.example>', 'Cc: chef@web.example', 'Subject: Angebot Dachrinne',
  'Date: Tue, 01 Dec 2026 10:00:00 +0100', 'Message-ID: <angebot-1@test.local>', 'MIME-Version: 1.0',
  `Content-Type: multipart/mixed; boundary="${B}"`, '', `--${B}`, 'Content-Type: text/html; charset=utf-8', '',
  '<html><body><div style="font-family:Segoe UI">Hallo,<br>anbei das <b>Angebot</b>.<br><br>Gruß Ortie</div></body></html>',
  `--${B}`, 'Content-Type: application/pdf; name="angebot.pdf"', 'Content-Disposition: attachment; filename="angebot.pdf"', 'Content-Transfer-Encoding: base64', '',
  Buffer.from('%PDF-1.4 Testangebot').toString('base64'), `--${B}--`, ''].join('\r\n');
const foreignMail = ['From: Fremd <fremd@web.example>', 'To: ortie@test.local', 'Subject: Fremde Mail', 'Date: Tue, 01 Dec 2026 11:00:00 +0100',
  'Message-ID: <fremd-1@web.example>', 'Content-Type: text/plain; charset=utf-8', '', 'Hallo Ortie', ''].join('\r\n');

(async () => {
  await imap(async (c) => { await c.append('Sent', sentMail, ['\\Seen']); await c.append('INBOX', foreignMail, []); });
  const D = '/tmp/smR'; fs.rmSync(D, { recursive: true, force: true });
  let { app, page } = await launch(D);
  await page.evaluate(async (a) => { await api.call('accounts:save', a, 'geheim'); }, acc);
  await app.close();
  ({ app, page } = await launch(D));
  await page.keyboard.press('Escape');
  await page.waitForSelector('.row[data-key]', { timeout: 20000 });
  await sleep(1500);
  check(`Version ${require('../app/package.json').version} (package.json = App)`, (await app.evaluate(({ app: a }) => a.getVersion())) === require('../app/package.json').version);

  // 1) Fremde Mail im Posteingang: kein „Erneut senden“
  const keyF = await page.evaluate(() => { const m = visibleMessages().find((x) => x.subject === 'Fremde Mail'); return m ? keyOf(m) : null; });
  await page.click(`#list .row[data-key="${keyF}"]`);
  await sleep(1200);
  check('Fremde Mail: kein Knopf „Erneut senden“', !(await visible(page, '[data-act="resend"]')));

  // 2) Gesendet: Knopf vorhanden, Rechtsklick-Menü hat Eintrag
  await page.evaluate(() => { const el = [...document.querySelectorAll('.side-item')].find((x) => /^\s*Gesendet/.test(x.textContent)); if (el) el.click(); });
  await sleep(2500);
  const keyA = await page.evaluate(() => { const m = visibleMessages().find((x) => x.subject === 'Angebot Dachrinne'); return m ? keyOf(m) : null; });
  check('Gesendete Mail in „Gesendet“ sichtbar', !!keyA);
  await page.click(`#list .row[data-key="${keyA}"]`);
  await sleep(1500);
  check('Lesebereich zeigt „Erneut senden“', await visible(page, '[data-act="resend"]'));
  await page.click(`#list .row[data-key="${keyA}"]`, { button: 'right' });
  await sleep(300);
  check('Rechtsklick-Menü: „Erneut senden“', (await page.evaluate(() => document.querySelector('#menu').innerText)).includes('Erneut senden'));
  await page.keyboard.press('Escape'); await page.evaluate(() => hideMenu());

  // 3) Klick → Verfassen mit allem
  await page.click('[data-act="resend"]');
  await page.waitForSelector('.compose', { timeout: 5000 }).catch(() => {});
  await sleep(800);
  const form = await page.evaluate(() => ({
    to: $('#c-to').value, cc: $('#c-cc').value, subject: $('#c-subject').value,
    body: $('#c-body').innerText, bold: !!$('#c-body b'), files: $('#c-files').innerText,
  }));
  check('Empfänger übernommen', /freund@web\.example/.test(form.to));
  check('Cc übernommen', /chef@web\.example/.test(form.cc));
  check('Betreff unverändert (kein WG:/AW:)', form.subject === 'Angebot Dachrinne');
  check('Text + Formatierung übernommen', /anbei das Angebot/.test(form.body) && form.bold);
  check('Anhang übernommen', /angebot\.pdf/.test(form.files));
  await page.screenshot({ path: path.join(__dirname, 'shot-erneut.png') });

  // 4) Unverändert schließen → keine Nachfrage; Strg+Umschalt+D öffnet erneut
  await page.click('.compose [data-x="cancel"]');
  await sleep(400);
  check('Unverändert: Schließen ohne Nachfrage', !(await visible(page, '.compose')));
  await page.click(`#list .row[data-key="${keyA}"]`);
  await sleep(500);
  await page.keyboard.press('Control+Shift+D');
  await page.waitForSelector('.compose', { timeout: 5000 }).catch(() => {});
  await sleep(800);
  check('Strg+Umschalt+D öffnet „Erneut senden“', await visible(page, '.compose'));

  // 5) Senden → zweite Mail mit Anhang in „Sent“
  await page.click('.compose [data-x="send"]');
  await sleep(2500);
  const sent = (await mailsIn('Sent')).filter((m) => m.subject === 'Angebot Dachrinne');
  check('Erneut gesendet: 2× in „Sent“', sent.length === 2);
  const neu = sent.find((m) => !/angebot-1@test\.local/.test(m.source));
  check('Neue Mail mit neuer Message-ID, Empfänger und Anhang', !!neu && /freund@web\.example/.test(neu.to) && /chef@web\.example/.test(neu.cc) && /angebot\.pdf/.test(neu.source));

  // 6) Menü E-Mail → „Erneut senden“
  const menu = await app.evaluate(({ Menu }) => {
    const m = Menu.getApplicationMenu(); const out = [];
    const walk = (items) => { for (const it of items) { out.push(it.label); if (it.submenu) walk(it.submenu.items); } };
    if (m) walk(m.items); return out;
  });
  check('Menüeintrag „Erneut senden“', menu.includes('Erneut senden'));
  check('Keine Fehlermeldung', !(await page.evaluate(() => S.error)));
  await app.close();
  console.log(fail ? `${fail} FEHLER` : 'ALLES OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
