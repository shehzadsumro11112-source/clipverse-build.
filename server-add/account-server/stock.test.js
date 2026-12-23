import test from 'node:test';
import assert from 'node:assert/strict';
import { createStock } from './stock.js';

const res = (body, status = 200) => ({ ok: status < 400, status, json: async () => body });

test('stock: Pixabay when the key is set (photos and videos)', async () => {
  const urls = [];
  const s = createStock({ env: { PIXABAY_API_KEY: 'k1' }, doFetch: async u => { urls.push(u); return res(u.includes('/videos/')
    ? { hits: [{ id: 5, duration: 9, user: 'a', videos: { medium: { url: 'https://v/m.mp4', size: 10, width: 1280, height: 720, thumbnail: 'https://v/t.jpg' } } }] }
    : { hits: [{ id: 7, previewURL: 'https://p/s.jpg', largeImageURL: 'https://p/l.jpg', imageWidth: 10, imageHeight: 20 }] }); } });
  const v = await s.search('video', 'city');
  assert.equal(v.items[0].url, 'https://v/m.mp4'); assert.equal(v.items[0].sec, 9);
  const p = await s.search('photo', 'city');
  assert.equal(p.items[0].url, 'https://p/l.jpg');
  assert.ok(urls[0].includes('key=k1'));
  await s.search('photo', 'city');
  assert.equal(urls.length, 2, 'second search comes from the cache');
});

test('stock: no key -> Openverse photos, videos say what is missing', async () => {
  const s = createStock({ env: {}, doFetch: async u => { assert.ok(u.includes('license=cc0,by,pdm')); return res({ results: [{ id: 'x', url: 'https://o/1.jpg', thumbnail: 'https://o/t', creator: 'me' }] }); } });
  const p = await s.search('photo', 'sea');
  assert.equal(p.items[0].source, 'Openverse');
  await assert.rejects(s.search('video', 'sea'), e => e.status === 503 && /Pixabay/.test(e.message));
});
