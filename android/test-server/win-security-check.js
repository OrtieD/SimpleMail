// Gegenprobe: liest Testfälle (JSON) von stdin und rechnet sie mit dem Windows-Code (win-security.js = security.js wörtlich)
const sec = require('./win-security.js');
let input = '';
process.stdin.on('data', (d) => { input += d; });
process.stdin.on('end', () => {
  const cases = JSON.parse(input);
  const out = cases.map((c) => {
    const headerLines = [];
    if (c.auth) headerLines.push({ key: 'authentication-results', line: `Authentication-Results: ${c.auth}` });
    if (c.unsub) headerLines.push({ key: 'list-unsubscribe', line: `List-Unsubscribe: ${c.unsub}` });
    if (c.unsubPost) headerLines.push({ key: 'list-unsubscribe-post', line: `List-Unsubscribe-Post: ${c.unsubPost}` });
    const a = sec.analyze({ fromName: c.fromName, fromAddress: c.fromAddress, html: c.html || '', headerLines });
    const headers = {};
    if (c.auth) headers['authentication-results'] = c.auth;
    if (c.spamFlag) headers['x-spam-flag'] = c.spamFlag;
    if (c.spamStatus) headers['x-spam-status'] = c.spamStatus;
    const s = sec.spamScore({ fromName: c.fromName, fromAddress: c.fromAddress, subject: c.subject || '', headers });
    return {
      warnings: a.warnings, unsubscribe: a.unsubscribe, score: s.score, reasons: s.reasons,
      authFailed: sec.authFailed(headers),
      tracker: (c.urls || []).map((u) => sec.isTrackerUrl(u)),
      clean: (c.urls || []).map((u) => sec.cleanLinkUrl(u)),
    };
  });
  process.stdout.write(JSON.stringify(out));
});
