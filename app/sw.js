// Offline shell: cache the app files, network-first so updates land immediately.
const CACHE = 'railwaytime-v5';
const SHELL = ['./', './index.html', './manifest.webmanifest', './icon.svg', './theme.js', './art.js', './pixel.css', './fonts/jersey15-latin.woff2', './vendor/capacitor.js', './fonts/fonts.css', './fonts/pressstart2p-latin.woff2', './fonts/inter-latin.woff2'];
self.addEventListener('install', e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL))); self.skipWaiting(); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k))))); self.clients.claim(); });
self.addEventListener('fetch', e => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== location.origin) return;
  e.respondWith(fetch(e.request).then(r => { if (r.ok){ const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); } return r; }).catch(() => caches.match(e.request)));
});
// Tapping an alarm/timer notification focuses the open clock.
self.addEventListener('notificationclick', e => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: 'window' }).then(cs => cs.length ? cs[0].focus() : self.clients.openWindow('./')));
});
