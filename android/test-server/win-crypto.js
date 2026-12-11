// Gegenprobe: Ver-/Entschlüsselung exakt wie Windows main.js (encryptDoc/decryptDoc, Code wörtlich übernommen)
// Aufruf: node win-crypto.js enc|dec <passwort>  (Eingabe JSON über stdin, Ausgabe JSON auf stdout)
const crypto = require('crypto');
const KDF_ITER = 210000;
const pbkdf2Async = (pass, salt, iter) => new Promise((resolve, reject) => {
  crypto.pbkdf2(Buffer.from(pass, 'utf8'), salt, iter, 32, 'sha256', (err, key) => (err ? reject(err) : resolve(key)));
});
async function encryptDoc(doc, passphrase) {
  const salt = crypto.randomBytes(16);
  const nonce = crypto.randomBytes(12);
  const key = await pbkdf2Async(passphrase, salt, KDF_ITER);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, nonce);
  const ciphertext = Buffer.concat([cipher.update(JSON.stringify(doc), 'utf8'), cipher.final()]);
  return { simplemailEncrypted: 1, kdf: 'pbkdf2-sha256', iterations: KDF_ITER, salt: salt.toString('base64'),
    nonce: nonce.toString('base64'), ciphertext: ciphertext.toString('base64'), tag: cipher.getAuthTag().toString('base64') };
}
async function decryptDoc(env, passphrase) {
  if (!passphrase) throw new Error('Die Synchronisation ist verschlüsselt – bitte unter „Offline & Sync“ das Sync-Passwort eingeben.');
  const iter = Number(env.iterations || KDF_ITER);
  if (!Number.isInteger(iter) || iter < 100000 || iter > 5000000) throw new Error('Sync-Dokument ungültig (Schlüsselparameter).');
  try {
    const key = await pbkdf2Async(passphrase, Buffer.from(env.salt, 'base64'), iter);
    const d = crypto.createDecipheriv('aes-256-gcm', key, Buffer.from(env.nonce, 'base64'));
    d.setAuthTag(Buffer.from(env.tag, 'base64'));
    const plain = Buffer.concat([d.update(Buffer.from(env.ciphertext, 'base64')), d.final()]);
    return JSON.parse(plain.toString('utf8'));
  } catch {
    throw new Error('Sync-Passwort falsch – die Daten konnten nicht entschlüsselt werden.');
  }
}
let input = '';
process.stdin.on('data', (c) => { input += c; });
process.stdin.on('end', async () => {
  const [mode, pass] = process.argv.slice(2);
  try {
    const obj = JSON.parse(input);
    const out = mode === 'enc' ? await encryptDoc(obj, pass) : await decryptDoc(obj, pass);
    process.stdout.write(JSON.stringify(out));
  } catch (e) { process.stderr.write(e.message); process.exit(2); }
});
