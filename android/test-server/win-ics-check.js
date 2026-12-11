// Gegenprobe: liest Testfälle (JSON) von stdin und rechnet sie mit dem Windows-Code (win-ics.js = ics.js wörtlich)
const ics = require('./win-ics.js');
let input = '';
process.stdin.on('data', (d) => { input += d; });
process.stdin.on('end', () => {
  const cases = JSON.parse(input);
  const out = cases.map((c) => {
    if (c.request) {
      const q = c.request;
      const out = ics.buildRequest({ uid: q.uid, summary: q.summary, start: new Date(q.start).toISOString(), end: new Date(q.end).toISOString(),
        allDay: q.allDay, location: q.location, description: q.description, meetingUrl: q.meetingUrl }, q.organizer, q.attendees);
      return { request: out.split('\r\n').filter((l) => !l.startsWith('DTSTAMP:')).join('\r\n') };
    }
    if (c.texts) { const m = ics.findMeeting(...c.texts); return { meeting: m }; }
    const doc = ics.parseICS(c.ics);
    const ev = doc.events[0];
    const r = { method: doc.method, count: doc.events.length };
    if (ev) {
      r.event = {
        uid: ev.uid, summary: ev.summary, description: ev.description, location: ev.location, url: ev.url,
        status: ev.status, sequence: ev.sequence,
        start: ev.start ? Date.parse(ev.start) : null, end: ev.end ? Date.parse(ev.end) : null, allDay: ev.allDay,
        organizer: ev.organizer, attendees: ev.attendees, conference: ev.conference, recurrenceId: ev.recurrenceId,
        meeting: ev.meeting,
      };
      if (ev.organizer) {
        r.reply = ics.buildReply(ev, { email: c.me, name: c.meName || '' }, c.ps || 'ACCEPTED')
          .split('\r\n').filter((l) => !l.startsWith('DTSTAMP:')).join('\r\n');
      }
    }
    return r;
  });
  process.stdout.write(JSON.stringify(out));
});
