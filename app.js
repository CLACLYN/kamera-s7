/* Kamera dziadka — aplikacja-widok (PWA).
   Pokazuje obraz z kamery S7. Najpierw próbuje obrazu na żywo przez WebRTC (WHEP),
   a gdy się nie uda, przechodzi na prostszy strumień (MJPEG), a potem na odświeżane zdjęcia.
   Konfiguracja kamery siedzi w localStorage; nie wysyłamy jej nigdzie poza samą kamerę. */

const $ = (id) => document.getElementById(id);
const el = {
  kropka: $("stan-kropka"), info: $("info"), nakladTekst: $("naklad-tekst"),
  naklad: $("naklad"), spin: $("spin"), start: $("start"), pelny: $("pelny"),
  wideo: $("wideo"), mjpeg: $("mjpeg"), ramka: $("ramka"),
  dialog: $("dialog"), ustaw: $("ustaw"),
  link: $("link"), adres: $("adres"), haslo: $("haslo"),
  zdarzenia: $("zdarzenia"), lista: $("lista-zdarzen"),
};

const KLUCZ = "kamera-s7-konfig";
let konfig = null;        // {adres, haslo, ice:[...]}
let pc = null;            // RTCPeerConnection
let sesjaWhep = null;     // URL sesji WHEP do zamknięcia
let wakeLock = null;
let odtwarzam = false;
let ponowBlokada = false;
let timerZdarzen = null;

/* Nazwy wykrywanych obiektów po polsku i ikona. Reszta trafia jako „Ruch”. */
const SLOWNIK = {
  person: ["Osoba", "🧍"], people: ["Osoba", "🧍"], face: ["Osoba", "🧍"],
  car: ["Pojazd", "🚗"], truck: ["Pojazd", "🚚"], bus: ["Pojazd", "🚌"],
  motorcycle: ["Pojazd", "🏍️"], bicycle: ["Rower", "🚲"],
  dog: ["Zwierzę", "🐕"], cat: ["Zwierzę", "🐈"], bird: ["Zwierzę", "🐦"], animal: ["Zwierzę", "🐾"],
  motion: ["Ruch", "👀"], sound: ["Dźwięk", "🔊"],
};
function opisObiektu(etykieta) {
  const k = String(etykieta || "").toLowerCase();
  for (const klucz in SLOWNIK) if (k.includes(klucz)) return SLOWNIK[klucz];
  return ["Ruch", "👀"];
}
function czasHM(wartosc) {
  if (wartosc == null) return "";
  let d = typeof wartosc === "number" ? new Date(wartosc < 1e12 ? wartosc * 1000 : wartosc) : new Date(wartosc);
  if (isNaN(d)) return "";
  return d.toLocaleTimeString("pl-PL", { hour: "2-digit", minute: "2-digit" });
}

/* ---- stan na ekranie ---- */
function stan(rodzaj, tekst) {
  el.kropka.className = "kropka" + (rodzaj === "zywo" ? " na-zywo" : rodzaj === "blad" ? " blad" : "");
  if (tekst != null) el.info.textContent = tekst;
}
function naklad(tekst, ladowanie) {
  el.naklad.style.display = tekst ? "flex" : "none";
  el.nakladTekst.textContent = tekst || "";
  el.spin.style.display = ladowanie ? "block" : "none";
}
function pokazWideo() { el.wideo.style.display = "block"; el.mjpeg.style.display = "none"; naklad("", false); }
function pokazMjpeg() { el.mjpeg.style.display = "block"; el.wideo.style.display = "none"; naklad("", false); }

/* ---- konfiguracja ---- */
function wczytajKonfig() {
  try { konfig = JSON.parse(localStorage.getItem(KLUCZ) || "null"); } catch { konfig = null; }
}
function zapiszKonfig(k) { konfig = k; localStorage.setItem(KLUCZ, JSON.stringify(k)); }

/* Parowanie linkiem: ...#k=<base64 JSON {adres,haslo,ice}> */
function sprobujParowanieZlinku() {
  const h = location.hash || "";
  const m = h.match(/[#&]k=([^&]+)/);
  if (!m) return false;
  try {
    const dane = JSON.parse(decodeURIComponent(escape(atob(m[1].replace(/-/g, "+").replace(/_/g, "/")))));
    if (dane && dane.adres) {
      zapiszKonfig(dane);
      history.replaceState(null, "", location.pathname + location.search); // wyczyść link z paska
      return true;
    }
  } catch (e) { console.warn("Zły link parujący", e); }
  return false;
}

function bazowyAdres() {
  if (!konfig || !konfig.adres) return null;
  return konfig.adres.replace(/\/+$/, "");
}
/* Dla prostych strumieni (MJPEG/zdjęcie) wkładamy login do adresu, jeśli jest hasło. */
function zAutoryzacja(url) {
  if (!konfig || !konfig.haslo) return url;
  try { const u = new URL(url); u.username = "viewer"; u.password = konfig.haslo; return u.toString(); }
  catch { return url; }
}

/* ---- WebRTC / WHEP ---- */
async function polaczWhep(baza) {
  pc = new RTCPeerConnection({ iceServers: (konfig && konfig.ice) || [] });
  pc.addTransceiver("video", { direction: "recvonly" });
  pc.addTransceiver("audio", { direction: "recvonly" });
  pc.ontrack = (ev) => { el.wideo.srcObject = ev.streams[0]; };
  pc.onconnectionstatechange = () => {
    const s = pc && pc.connectionState;
    if (s === "connected") { pokazWideo(); stan("zywo", "Na żywo"); el.wideo.play().catch(() => {}); }
    if (s === "failed" || s === "disconnected" || s === "closed") przerwij(s === "failed");
  };

  const oferta = await pc.createOffer();
  await pc.setLocalDescription(oferta);

  const naglowki = { "Content-Type": "application/sdp" };
  if (konfig && konfig.haslo) naglowki["Authorization"] = "Basic " + btoa("viewer:" + konfig.haslo);

  const odp = await fetch(baza + "/whep", { method: "POST", headers: naglowki, body: oferta.sdp });
  if (!odp.ok) throw new Error("WHEP " + odp.status);
  sesjaWhep = odp.headers.get("Location");
  if (sesjaWhep && !/^https?:/i.test(sesjaWhep)) sesjaWhep = baza + sesjaWhep;
  const answer = await odp.text();
  await pc.setRemoteDescription({ type: "answer", sdp: answer });
}

/* ---- MJPEG / zdjęcia jako zapas ---- */
function polaczMjpeg(baza) {
  return new Promise((ok, zle) => {
    const url = zAutoryzacja(baza + "/stream") + "?t=" + Date.now();
    el.mjpeg.onload = () => { pokazMjpeg(); stan("zywo", "Na żywo (tryb zapasowy)"); ok(); };
    el.mjpeg.onerror = () => zle(new Error("MJPEG padł"));
    el.mjpeg.src = url;
  });
}
let timerZdjecia = null;
function polaczZdjecia(baza) {
  clearInterval(timerZdjecia);
  const odswiez = () => { el.mjpeg.src = zAutoryzacja(baza + "/snapshot") + "?t=" + Date.now(); };
  el.mjpeg.onload = () => { pokazMjpeg(); stan("zywo", "Obraz odświeżany co sekundę"); };
  el.mjpeg.onerror = () => { stan("blad", "Nie widzę kamery. Sprawdź, czy jest włączona."); };
  odswiez(); timerZdjecia = setInterval(odswiez, 1000);
}

/* ---- sterowanie ---- */
async function start() {
  const baza = bazowyAdres();
  if (!baza) { el.dialog.showModal(); return; }
  if (odtwarzam) return;
  odtwarzam = true;
  el.start.hidden = true; el.pelny.hidden = false;
  stan("", "Łączę…"); naklad("Łączę z kamerą…", true);
  trzymajEkran();
  startZdarzenia(baza);

  try { await polaczWhep(baza); return; }
  catch (e) { console.warn("WHEP nie wyszedł:", e.message); czyscPc(); }

  try { await polaczMjpeg(baza); return; }
  catch (e) { console.warn("MJPEG nie wyszedł:", e.message); }

  try { polaczZdjecia(baza); }
  catch (e) { stan("blad", "Nie udało się połączyć z kamerą."); naklad("Brak połączenia z kamerą.", false); }

  trzymajEkran();
}

function czyscPc() {
  if (pc) { try { pc.close(); } catch {} pc = null; }
  el.wideo.srcObject = null;
  if (sesjaWhep) { fetch(sesjaWhep, { method: "DELETE" }).catch(() => {}); sesjaWhep = null; }
}
function przerwij(blad) {
  czyscPc(); clearInterval(timerZdjecia); stopZdarzenia();
  odtwarzam = false;
  el.wideo.style.display = "none"; el.mjpeg.style.display = "none";
  el.start.hidden = false; el.pelny.hidden = true;
  if (blad) { stan("blad", "Połączenie zerwane. Spróbuję ponownie…"); ponowPoChwili(); }
  else stan("", "Zatrzymano.");
  naklad(blad ? "Łączę ponownie…" : "Dotknij przycisk Pokaż obraz, żeby zobaczyć kamerę.", blad);
}
function ponowPoChwili() {
  if (ponowBlokada) return; ponowBlokada = true;
  setTimeout(() => { ponowBlokada = false; if (!odtwarzam) start(); }, 3000);
}

/* Podtrzymanie ekranu, żeby telefon dziadka nie gasił obrazu. */
async function trzymajEkran() {
  try { if ("wakeLock" in navigator) wakeLock = await navigator.wakeLock.request("screen"); } catch {}
}
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "visible") { if (odtwarzam) trzymajEkran(); }
});

/* ---- zdarzenia z kamery (wykrywanie obiektów) ---- */
async function pobierzZdarzenia(baza) {
  const naglowki = {};
  if (konfig && konfig.haslo) naglowki["Authorization"] = "Basic " + btoa("viewer:" + konfig.haslo);
  const odp = await fetch(baza + "/api/detection/events?limit=6", { headers: naglowki });
  if (!odp.ok) throw new Error("zdarzenia " + odp.status);
  const dane = await odp.json();
  const tab = Array.isArray(dane) ? dane : (dane.events || dane.items || []);
  return tab.slice(0, 6).map((z) => ({
    etykieta: z.label ?? z.type ?? z.klasa ?? z.object ?? "",
    czas: z.time ?? z.ts ?? z.timestamp ?? z.at ?? null,
  }));
}
function rysujZdarzenia(lista) {
  if (!lista || !lista.length) { el.zdarzenia.hidden = true; return; }
  el.lista.innerHTML = "";
  for (const z of lista) {
    const [opis, ikona] = opisObiektu(z.etykieta);
    const li = document.createElement("li");
    li.innerHTML = `<span class="ikona">${ikona}</span><span>${opis}</span><span class="czas">${czasHM(z.czas)}</span>`;
    el.lista.appendChild(li);
  }
  el.zdarzenia.hidden = false;
}
function startZdarzenia(baza) {
  clearInterval(timerZdarzen);
  const tik = async () => {
    try { rysujZdarzenia(await pobierzZdarzenia(baza)); }
    catch (e) { el.zdarzenia.hidden = true; } // kamera bez wykrywania albo starsza wersja — po prostu nie pokazujemy
  };
  tik(); timerZdarzen = setInterval(tik, 5000);
}
function stopZdarzenia() { clearInterval(timerZdarzen); el.zdarzenia.hidden = true; }

/* Pełny ekran */
el.pelny.onclick = async () => {
  try {
    if (!document.fullscreenElement) { await el.ramka.requestFullscreen?.(); document.body.classList.add("pelny"); }
    else { await document.exitFullscreen?.(); document.body.classList.remove("pelny"); }
  } catch {
    // iPhone w Safari: pełny ekran strony bywa niedostępny — wtedy przynajmniej wideo
    try { el.wideo.webkitEnterFullscreen?.(); } catch {}
  }
};
document.addEventListener("fullscreenchange", () => {
  if (!document.fullscreenElement) document.body.classList.remove("pelny");
});

el.start.onclick = start;

/* Panel opiekuna */
el.ustaw.onclick = () => {
  if (konfig) { el.adres.value = konfig.adres || ""; el.haslo.value = konfig.haslo || ""; }
  el.dialog.showModal();
};
$("zamknij").onclick = () => el.dialog.close();
$("zapisz").onclick = () => {
  const link = el.link.value.trim();
  if (link) {
    try { location.hash = link.substring(link.indexOf("#")); if (sprobujParowanieZlinku()) { el.dialog.close(); odswiezPoKonfig(); return; } }
    catch {}
  }
  const adres = el.adres.value.trim();
  if (!adres) { el.adres.focus(); return; }
  zapiszKonfig({ adres, haslo: el.haslo.value, ice: (konfig && konfig.ice) || [] });
  el.dialog.close(); odswiezPoKonfig();
};
function odswiezPoKonfig() {
  przerwij(false);
  stan("", "Kamera zapisana. Dotknij przycisk Pokaż obraz.");
}

/* ---- start aplikacji ---- */
function init() {
  wczytajKonfig();
  const sparowano = sprobujParowanieZlinku();
  if (sparowano) wczytajKonfig();
  if (!konfig) {
    stan("", "Najpierw instalator wkleja link do kamery (⚙️ w prawym górnym rogu).");
    naklad("Kamera nie jest jeszcze ustawiona.", false);
  } else {
    stan("", "Gotowe. Dotknij przycisk Pokaż obraz na żywo.");
  }
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
}
init();
