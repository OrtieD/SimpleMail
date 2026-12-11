#!/bin/bash
# Startet einen frischen hoodiecrow-Testserver (IMAP 1143 / SMTP 2525) und führt alle Tests aus.
set -u
cd "$(dirname "$0")"
[ -d test-server/node_modules ] || (cd test-server && npm install --silent)
[ -f test-server/server.pid ] && kill "$(cat test-server/server.pid)" 2>/dev/null
node test-server/server.js > test-server/server.log 2>&1 &
echo $! > test-server/server.pid
sleep 1
./gradlew --no-daemon testDebugUnitTest "$@"
rc=$?
kill "$(cat test-server/server.pid)" 2>/dev/null; rm -f test-server/server.pid
exit $rc
