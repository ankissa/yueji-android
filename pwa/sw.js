'use strict';
// The build includes only public application files. Ledger reads never go through fetch.
const files = __FILES__;
const prefix = 'yueji:' + self.registration.scope + ':';
const cacheName = prefix + '__BUILD__';
const urls = new Set(files.map(file => new URL(file, self.registration.scope).href));
const index = new URL('index.html', self.registration.scope).href;
let cachePromise;
function openCache() {
  if (!cachePromise) cachePromise = caches.open(cacheName).catch(error => {
    cachePromise = undefined;
    throw error;
  });
  return cachePromise;
}

self.addEventListener('install', event => {
  // Keep the old version running until all its windows close.
  event.waitUntil(openCache().then(cache =>
    cache.addAll([...urls].map(url => new Request(url, {cache:'reload'})))));
});
self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) {
      if (key.startsWith(prefix) && key !== cacheName) await caches.delete(key);
    }
    await self.clients.claim();
  })());
});
self.addEventListener('fetch', event => {
  if (event.request.method !== 'GET') return;
  const url = new URL(event.request.url);
  url.search = '';
  const key = url.href === self.registration.scope ? index : url.href;
  if (!urls.has(key)) return;
  event.respondWith((async () => {
    const cache = await openCache();
    return (await cache.match(key)) || fetch(event.request);
  })());
});
