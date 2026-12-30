// 3.2.51: WEB.DE lehnte unter Windows wiederholt ab, Mac/Tablet gingen. Windows öffnet je Konto drei Verbindungen
// (Abruf, Hintergrund, Push), jede probierte alle Anmeldearten, bei jedem Abruf erneut → viele Fehlanmeldungen.
// Jetzt: Anmeldungen nacheinander, nach abgelehnter Runde Pause mit gleichem Passwort, Protokoll anmelde.log.
const { _electron } = require('playwright-core');
const net = require('net');
const fs = require('fs'); const path = require('path');
const APP = path.resolve(__dirname, '../app');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let fail = 0; const check = (name, ok) => { console.log(ok ? 'OK  ' : 'FAIL', name); if (!ok) fail++; };
const USER = 'ortie@web.example'; const PASS = 'Gehe1m!ß'; const WRONG = 'falsch';
let attempts = 0; let active = 0; let maxActive = 0; const ids = [];

const imapSrv = net.createServer((sock) => {
  sock.write('* OK [CAPABILITY IMAP4rev1 AUTH=PLAIN AUTH=LOGIN ID] Testserver bereit\r\n');
  let buf = ''; let authed = false; let pendingAuth = null;
  sock.on('error', () => {});
  sock.on('close', () => { if (authed) active--; });
  sock.on('data', (d) => {
    buf += d.toString('utf8');
    let i;
    while ((i = buf.indexOf('\r\n')) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      if (pendingAuth) {   // AUTHENTICATE PLAIN mit Rückfrage
        const p = Buffer.from(line, 'base64').toString('utf8').split('\0');
        const ok = p[1] === USER && p[2] === PASS;
        if (ok) { authed = true; active++; maxActive = Math.max(maxActive, active); }
        sock.write(ok ? `${pendingAuth} OK [CAPABILITY IMAP4rev1 IDLE] ok\r\n` : `${pendingAuth} NO authentication failed\r\n`);
        pendingAuth = null; continue;
      }
      const m = /^(\S+) (\S+)(?: (.*))?$/.exec(line);
      if (!m) continue;
      const [, tag, cmdRaw, rest = ''] = m; const cmd = cmdRaw.toUpperCase();
      if (cmd === 'CAPABILITY') sock.write(`* CAPABILITY IMAP4rev1 ${authed ? 'IDLE ' : 'AUTH=PLAIN AUTH=LOGIN '}ID\r\n${tag} OK done\r\n`);
      else if (cmd === 'ID') ids.push(rest), sock.write(`* ID NIL\r\n${tag} OK done\r\n`);
      else if (cmd === 'AUTHENTICATE') {
        attempts++;
        const [mech, init] = rest.split(' ');
        if (/PLAIN/i.test(mech) && init) {
          const p = Buffer.from(init, 'base64').toString('utf8').split('\0');
          const ok = p[1] === USER && p[2] === PASS;
          if (ok) { authed = true; active++; maxActive = Math.max(maxActive, active); }
          sock.write(ok ? `${tag} OK [CAPABILITY IMAP4rev1 IDLE] ok\r\n` : `${tag} NO authentication failed\r\n`);
        } else if (/PLAIN/i.test(mech)) { pendingAuth = tag; sock.write('+ \r\n'); }
        else sock.write(`${tag} NO authentication failed\r\n`);
      } else if (cmd === 'LOGIN') { attempts++; sock.write(`${tag} NO [AUTHENTICATIONFAILED] authentication failed\r\n`); }
      else if (cmd === 'LOGOUT') { sock.write(`* BYE\r\n${tag} OK bye\r\n`); sock.end(); }
      else if (cmd === 'LIST') sock.write(`* LIST (\\HasNoChildren) "/" INBOX\r\n${tag} OK done\r\n`);
      else if (cmd === 'SELECT' || cmd === 'EXAMINE') sock.write(`* 0 EXISTS\r\n* OK [UIDVALIDITY 1] x\r\n* OK [UIDNEXT 1] x\r\n${tag} OK [READ-WRITE] done\r\n`);
      else if (cmd === 'IDLE') sock.write('+ idling\r\n');
      else sock.write(`${tag} OK done\r\n`);
    }
  });
});

(async () => {
  await new Promise((r) => imapSrv.listen(1145, '127.0.0.1', r));
  const D = path.join(__dirname, 'data-anmeldung2'); fs.rmSync(D, { recursive: true, force: true });
  const app = await _electron.launch({ executablePath: require('electron'), args: [APP, '--no-sandbox'], env: { ...process.env, SIMPLEMAIL_DATA: D } });
  const page = await app.firstWindow();
  page.on('pageerror', (e) => console.log('PAGEERROR', e.message));
  await page.waitForLoadState('domcontentloaded'); await sleep(1500);
  const acc = { displayName: 'Ortie', email: USER, username: USER, imapHost: '127.0.0.1', imapPort: 1145, smtpHost: '127.0.0.1', smtpPort: 2527 };

  // 1. Richtiges Passwort: Abruf + Hintergrund + Push verbinden – Anmeldungen nacheinander
  const id = await page.evaluate(async ([a, p]) => (await api.call('accounts:save', a, p)).id, [acc, PASS]);
  await page.evaluate(async () => { S.accounts = await api.call('accounts:list'); await refresh(); });
  await page.evaluate(async (accountId) => { try { await api.call('mail:folders', accountId, true); } catch { /* egal */ } }, id);
  await sleep(2500);
  check(`Richtiges Passwort: verbunden (gleichzeitig angemeldet: ${maxActive})`, maxActive >= 2);
  const logFile = path.join(D, 'anmelde.log');
  let log = fs.existsSync(logFile) ? fs.readFileSync(logFile, 'utf8') : '';
  check('anmelde.log: erfolgreiche Anmeldungen mit Zweck', /OK .*Abruf/.test(log) && /OK .*Push/.test(log));

  console.log('   ID:', ids[0]);
  check('ID-Befehl: SimpleMail, ohne Betriebssystem/imapflow', ids.length > 0 && ids.every((x) => /SimpleMail/.test(x) && !/imapflow|Postal|"os"|linux|win32/i.test(x)));

  // 2. Falsches Passwort (wie bei abgelehnter Anmeldung): nur eine Runde, dann Pause
  attempts = 0;
  await page.evaluate(async ([a, p]) => { await api.call('accounts:save', a, p); }, [{ ...acc, id }, WRONG]);
  await sleep(1500);
  for (let k = 0; k < 4; k++) { await page.evaluate(async () => { await refresh(); while (S.loading || S.pending) await new Promise((r) => setTimeout(r, 50)); }); await sleep(700); }
  await page.evaluate(async (accountId) => { for (let k = 0; k < 3; k++) { try { await api.call('mail:folders', accountId, true); } catch { /* erwartet */ } } }, id);
  await sleep(1500);
  console.log('   Fehlanmeldungen beim Server:', attempts);
  check(`Abgelehnt: höchstens eine Runde Anmeldearten (${attempts} ≤ 3) trotz 4 Abrufen + Push + Hintergrund`, attempts > 0 && attempts <= 3);
  const err = await page.evaluate(() => S.error || '');
  console.log('   Meldung:', err);
  check('Meldung nennt die Pause', /keine weiteren Versuche/.test(err) || /Anmeldung abgelehnt/.test(err));
  log = fs.readFileSync(logFile, 'utf8');
  check('anmelde.log: Fehler mit Server-Antwort und Passwortlänge', /FEHLER .*Länge 6.*Server: .*authentication failed/.test(log));
  check('anmelde.log enthält kein Passwort', !log.includes(PASS) && !log.includes(WRONG));

  // 3. „Verbindung testen“ versucht trotz Pause sofort
  attempts = 0;
  const t = await page.evaluate(async ([a]) => { try { await api.call('accounts:test', a, ''); return 'ok'; } catch (e) { return e.message; } }, [{ ...acc, id }]);
  check('Verbindung testen fragt trotz Pause beim Server an', attempts >= 1 && t !== 'ok');

  // 4. Richtiges Passwort speichern → sofort wieder verbunden
  attempts = 0;
  await page.evaluate(async ([a, p]) => { await api.call('accounts:save', a, p); }, [{ ...acc, id }, PASS]);
  await sleep(1500);
  const ok = await page.evaluate(async (accountId) => { try { await api.call('mail:folders', accountId, true); return 'ok'; } catch (e) { return e.message; } }, id);
  check('Neues Passwort gespeichert: sofort wieder verbunden', ok === 'ok');

  await app.close();
  imapSrv.close();
  console.log(fail ? `${fail} Fehler` : 'Alles OK');
  process.exit(fail ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
