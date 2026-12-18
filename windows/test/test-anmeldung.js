// 3.2.49: Server lehnt AUTHENTICATE PLAIN ab (wie bei WEB.DE an einem Windows-Rechner gemeldet), nimmt aber LOGIN an.
// SimpleMail soll dann automatisch LOGIN versuchen (IMAP) bzw. AUTH LOGIN (SMTP), Leerzeichen am Passwortrand
// notfalls weglassen und bei falschem Passwort die versuchten Anmeldearten nennen. Dazu der Knopf „Passwort anzeigen“.
const { _electron } = require('playwright-core');
const net = require('net');
const fs = require('fs'); const path = require('path');
const APP = path.resolve(__dirname, '../app');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let fail = 0; const check = (name, ok) => { console.log(ok ? 'OK  ' : 'FAIL', name); if (!ok) fail++; };

const USER = 'ortie@web.example'; const PASS = 'Gehe1m!ß';
const log = { imap: [], smtp: [] };

// Mini-IMAP: wirbt mit AUTH=PLAIN, lehnt AUTHENTICATE immer ab, LOGIN klappt mit richtigem Passwort
const imapSrv = net.createServer((sock) => {
  sock.write('* OK [CAPABILITY IMAP4rev1 AUTH=PLAIN AUTH=LOGIN ID] Testserver bereit\r\n');
  let buf = '';
  let authed = false;
  sock.on('error', () => {});
  sock.on('data', (d) => {
    buf += d.toString('utf8');
    let i;
    while ((i = buf.indexOf('\r\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      const m = /^(\S+) (\S+)(?: (.*))?$/.exec(line);
      if (!m) { continue; }   // Antwort auf AUTHENTICATE-Rückfrage o. ä.
      const [, tag, cmdRaw, rest = ''] = m; const cmd = cmdRaw.toUpperCase();
      log.imap.push(cmd === 'LOGIN' ? 'LOGIN' : cmd === 'AUTHENTICATE' ? `AUTHENTICATE ${rest.split(' ')[0]}` : cmd);
      if (cmd === 'CAPABILITY') sock.write(`* CAPABILITY IMAP4rev1 ${authed ? '' : 'AUTH=PLAIN AUTH=LOGIN '}ID\r\n${tag} OK done\r\n`);
      else if (cmd === 'ID') sock.write(`* ID NIL\r\n${tag} OK done\r\n`);
      else if (cmd === 'AUTHENTICATE') sock.write(`${tag} NO authentication failed\r\n`);
      else if (cmd === 'LOGIN') {
        const parts = []; rest.replace(/"((?:[^"\\]|\\.)*)"|(\S+)/g, (_, q, a) => { parts.push(q !== undefined ? q.replace(/\\(.)/g, '$1') : a); return ''; });
        if (parts[0] === USER && parts[1] === PASS) { authed = true; sock.write(`${tag} OK [CAPABILITY IMAP4rev1 IDLE] logged in\r\n`); }
        else sock.write(`${tag} NO [AUTHENTICATIONFAILED] authentication failed\r\n`);
      } else if (cmd === 'LOGOUT') { sock.write(`* BYE\r\n${tag} OK bye\r\n`); sock.end(); }
      else if (cmd === 'LIST') sock.write(`* LIST (\\HasNoChildren) "/" INBOX\r\n${tag} OK done\r\n`);
      else if (cmd === 'SELECT' || cmd === 'EXAMINE') sock.write(`* 0 EXISTS\r\n* OK [UIDVALIDITY 1] x\r\n* OK [UIDNEXT 1] x\r\n${tag} OK [READ-WRITE] done\r\n`);
      else if (cmd === 'IDLE') sock.write('+ idling\r\n');
      else sock.write(`${tag} OK done\r\n`);
    }
  });
});

// Mini-SMTP: AUTH PLAIN → 535, AUTH LOGIN mit richtigem Passwort → 235
const smtpSrv = net.createServer((sock) => {
  sock.write('220 test ESMTP\r\n');
  let state = ''; let user = ''; let buf = ''; let inData = false;
  sock.on('error', () => {});
  sock.on('data', (d) => {
    buf += d.toString('utf8');
    let i;
    while ((i = buf.indexOf('\r\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      if (inData) { if (line === '.') { inData = false; log.smtp.push('DATA-ENDE'); sock.write('250 queued\r\n'); } continue; }
      if (state === 'user') { user = Buffer.from(line, 'base64').toString(); state = 'pass'; sock.write('334 UGFzc3dvcmQ6\r\n'); continue; }
      if (state === 'pass') {
        state = '';
        const ok = user === USER && Buffer.from(line, 'base64').toString() === PASS;
        log.smtp.push(ok ? 'AUTH LOGIN ok' : 'AUTH LOGIN falsch');
        sock.write(ok ? '235 ok\r\n' : '535 authentication failed\r\n'); continue;
      }
      const cmd = line.split(' ')[0].toUpperCase();
      if (cmd === 'EHLO') sock.write('250-test\r\n250-AUTH PLAIN LOGIN\r\n250 8BITMIME\r\n');
      else if (cmd === 'AUTH' && /^AUTH PLAIN/i.test(line)) { log.smtp.push('AUTH PLAIN'); sock.write('535 authentication failed\r\n'); }
      else if (cmd === 'AUTH' && /^AUTH LOGIN/i.test(line)) { state = 'user'; sock.write('334 VXNlcm5hbWU6\r\n'); }
      else if (cmd === 'DATA') { inData = true; sock.write('354 go\r\n'); }
      else if (cmd === 'QUIT') { sock.end('221 bye\r\n'); }
      else sock.write('250 ok\r\n');
    }
  });
});

(async () => {
  await new Promise((r) => imapSrv.listen(1145, '127.0.0.1', r));
  await new Promise((r) => smtpSrv.listen(2527, '127.0.0.1', r));
  const D = path.join(__dirname, 'data-anmeldung'); fs.rmSync(D, { recursive: true, force: true });
  const app = await _electron.launch({ executablePath: require('electron'), args: [APP, '--no-sandbox'], env: { ...process.env, SIMPLEMAIL_DATA: D } });
  const page = await app.firstWindow();
  page.on('pageerror', (e) => console.log('PAGEERROR', e.message));
  await page.waitForLoadState('domcontentloaded'); await sleep(1500);
  const acc = { displayName: 'Ortie', email: USER, username: USER, imapHost: '127.0.0.1', imapPort: 1145, smtpHost: '127.0.0.1', smtpPort: 2527 };
  const test = (pw) => page.evaluate(async ([a, p]) => { try { await api.call('accounts:test', a, p); return 'ok'; } catch (e) { return e.message || String(e); } }, [acc, pw]);

  log.imap = [];
  check('IMAP: richtiges Passwort klappt über LOGIN', (await test(PASS)) === 'ok');
  console.log('  ', log.imap.join(' → '));
  check('IMAP: zuerst AUTHENTICATE versucht, dann LOGIN', log.imap.includes('AUTHENTICATE PLAIN') && log.imap.includes('LOGIN'));
  log.imap = [];
  check('IMAP: zweiter Test nimmt gleich LOGIN', (await test(PASS)) === 'ok' && !log.imap.includes('AUTHENTICATE PLAIN'));
  check('IMAP: Leerzeichen am Rand werden notfalls weggelassen', (await test(`  ${PASS} `)) === 'ok');
  const bad = await test('falsch');
  console.log('   Meldung:', bad);
  check('IMAP: falsches Passwort → „Anmeldung abgelehnt“ mit versuchten Arten', /Anmeldung abgelehnt/.test(bad) && /versucht: .*LOGIN/.test(bad));

  // Konto speichern und senden: SMTP lehnt AUTH PLAIN ab, AUTH LOGIN klappt – Mail geht genau einmal raus
  const id = await page.evaluate(async ([a, p]) => (await api.call('accounts:save', a, p)).id, [acc, PASS]);
  await sleep(1500);
  log.smtp = [];
  const sent = await page.evaluate(async (accountId) => { try { await api.call('mail:send', { accountId, to: 'freund@web.example', subject: 'Anmeldetest', body: 'Hallo' }); return 'ok'; } catch (e) { return e.message || String(e); } }, id);
  console.log('   SMTP:', log.smtp.join(' → '), '|', sent);
  check('SMTP: Senden klappt über AUTH LOGIN', sent === 'ok' && log.smtp.includes('AUTH PLAIN') && log.smtp.includes('AUTH LOGIN ok'));
  check('SMTP: Mail genau einmal übertragen', log.smtp.filter((x) => x === 'DATA-ENDE').length === 1);

  // Knopf „Passwort anzeigen“
  await page.keyboard.press('Escape'); await sleep(300);
  await page.evaluate(() => { document.querySelectorAll('.overlay').forEach((o) => o.remove()); openSettings({ tab: 'accounts' }); });
  await sleep(800);
  const hasField = await page.locator('#f-pass').count();
  if (hasField) {
    await page.fill('#f-pass', 'abc ');
    await page.click('[data-x="pw-show"]');
    check('Passwort anzeigen: Feld zeigt Klartext', (await page.getAttribute('#f-pass', 'type')) === 'text');
    await page.screenshot({ path: path.join(__dirname, 'shot-anmeldung.png') });
    await page.click('[data-x="pw-show"]');
    check('Passwort verbergen: Feld wieder verdeckt', (await page.getAttribute('#f-pass', 'type')) === 'password');
  } else check('Kontoeinstellungen geöffnet', false);

  await app.close();
  imapSrv.close(); smtpSrv.close();
  console.log(fail ? `${fail} Fehler` : 'Alles OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
