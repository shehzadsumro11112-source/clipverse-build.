import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';
import { createApp } from './app.js';

// Firebase admin access to the ClipVerse project: the service-account JSON file (chmod 600) next to this file.
const saFile = process.env.FIREBASE_SERVICE_ACCOUNT_FILE || new URL('./service-account.json', import.meta.url).pathname;
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(saFile, 'utf8'))) });

const port = Number(process.env.PORT) || 3200;
createApp({ db: admin.firestore(), auth: admin.auth() }).listen(port, '127.0.0.1', () => {
  console.log(`clipverse-account on 127.0.0.1:${port}`);
});
