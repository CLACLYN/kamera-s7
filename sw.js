/* Service worker: pozwala dodać aplikację na ekran i otwierać ją bez sieci.
   Buforujemy tylko samą aplikację (ekran), nigdy obrazu z kamery. */
const WERSJA = "kamera-s7-v1";
const PLIKI = [
  "./", "index.html", "app.js", "manifest.webmanifest",
  "ikony/ikona-180.png", "ikony/ikona-192.png", "ikony/ikona-512.png"
];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(WERSJA).then((c) => c.addAll(PLIKI)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", (e) => {
  e.waitUntil(
    caches.keys().then((k) => Promise.all(k.filter((n) => n !== WERSJA).map((n) => caches.delete(n))))
      .then(() => self.clients.claim())
  );
});
self.addEventListener("fetch", (e) => {
  const u = new URL(e.request.url);
  // Tylko pliki aplikacji z tego samego źródła. Ruch do kamery (whep/stream/snapshot) omijamy.
  if (e.request.method !== "GET" || u.origin !== location.origin) return;
  if (/\/(whep|stream|snapshot)/.test(u.pathname)) return;
  e.respondWith(caches.match(e.request).then((r) => r || fetch(e.request)));
});
