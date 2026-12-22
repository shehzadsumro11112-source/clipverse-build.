import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';
import { createApp } from './app.js';
import { createScanner, firestoreStore, geminiCheck } from './copyright.js';

// Firebase admin access to the ClipVerse project: the service-account JSON file (chmod 600) next to this file.
const saFile = process.env.FIREBASE_SERVICE_ACCOUNT_FILE || new URL('./service-account.json', import.meta.url).pathname;
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(saFile, 'utf8'))) });
const db = admin.firestore();

// Copyright check: on when a Gemini key is set (CR_ENABLED=0 turns it off). One round per minute.
let scanner = null;
if (process.env.GEMINI_API_KEY && process.env.CR_ENABLED !== '0') {
  scanner = createScanner({
    store: firestoreStore(db, admin.firestore.FieldValue, admin.firestore.Timestamp),
    dataDir: new URL('./data', import.meta.url).pathname,
    check: geminiCheck(process.env),
  });
  let busy = false;
  const round = async () => {
    if (busy) return;
    busy = true;
    try { await scanner.tick(); } finally { busy = false; }
  };
  setTimeout(round, 10_000);
  setInterval(round, 60_000);
  console.log('copyright check: on');
} else {
  console.log('copyright check: off (no GEMINI_API_KEY)');
}

const port = Number(process.env.PORT) || 3200;
createApp({ db, auth: admin.auth(), scanner }).listen(port, '127.0.0.1', () => {
  console.log(`clipverse-account on 127.0.0.1:${port}`);
});
