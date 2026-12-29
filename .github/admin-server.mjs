// the admin part of ClipVerse's own server on the test computer, with Google's emulators of the login and the database (nothing real is touched)
import { createRequire } from 'node:module'; import { pathToFileURL } from 'node:url'; import path from 'node:path';
process.env.FIRESTORE_EMULATOR_HOST = '127.0.0.1:8080'; process.env.FIREBASE_AUTH_EMULATOR_HOST = '127.0.0.1:9099';
const D = path.resolve('server-add/account-server'); const need = createRequire(D + '/x.js'); const load = f => import(pathToFileURL(path.join(D, f)).href);
const admin = need('firebase-admin'); admin.initializeApp({ projectId: process.argv[2] }); const db = admin.firestore();
const { createApp } = await load('app.js'); const { createAdmin } = await load('admin.js');
const adminTools = createAdmin({ db, auth: admin.auth(), FieldValue: admin.firestore.FieldValue, dir: '/tmp/admin-data' });
createApp({ db, auth: admin.auth(), env: {}, adminTools }).listen(3200, '0.0.0.0', () => console.log('admin server is on'));
