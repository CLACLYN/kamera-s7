/* Telefon-kamera. Obraz idzie bezpośrednio do telefonów, które mają klucz z linku. Bez dźwięku i bez nagrywania. */
const $ = (id) => document.getElementById(id);
const MAKS = 4;
let para, strumien = null, peer = null, wlaczona = false, przod = false, timer = null, zajeta = false, ukrytaOd = 0, przekaznik = null;
const widzowie = new Map();

function wczytajPare() {
  /* Ikona na iPhonie ma inną pamięć niż Safari, dlatego klucz jest też w adresie strony.
     Dzięki temu kamera z ikony jest tą samą kamerą i dawne linki nadal działają. */
  let odlaczone = [];
  try { para = JSON.parse(localStorage.getItem("kamera-para")); odlaczone = JSON.parse(localStorage.getItem("kamera-odlaczone")) || []; } catch {}
  const zAdresu = Wspolne.odczytaj();
  if (zAdresu && !odlaczone.includes(zAdresu.id)) para = zAdresu;
  if (!para || !para.id || !para.klucz) nowaPara(); else zapiszPare();
}
function zapiszPare() {
  try { localStorage.setItem("kamera-para", JSON.stringify(para)); } catch {}
  location.replace(`#p=${para.id}.${para.klucz}`);
}
function nowaPara() {
  try {
    const o = JSON.parse(localStorage.getItem("kamera-odlaczone")) || [];
    if (para?.id) localStorage.setItem("kamera-odlaczone", JSON.stringify([...o, para.id].slice(-50)));
  } catch {}
  para = { id: "kam-" + Wspolne.losowy(16), klucz: Wspolne.losowy(32) };
  zapiszPare();
}
const link = () => new URL("./", location.href).href.split("#")[0] + `#p=${para.id}.${para.klucz}`;
function stan(tekst, klasa = "") { $("stan").textContent = tekst; $("stan").className = "stan " + klasa; }
function pokazStan() {
  if (!wlaczona) return;
  if (!strumien || strumien.getVideoTracks()[0]?.readyState !== "live") return stan("Obraz z aparatu przerwany", "zle");
  if (!peer || !peer.open) return stan(zajeta ? "Ta kamera działa już w innym oknie lub ikonie. Zamknij tamto, a ta włączy się sama." : "Łączę z internetem…", zajeta ? "zle" : "");
  const n = [...widzowie.values()].filter((w) => w.pc?.connectionState === "connected").length;
  stan(n ? `Nadaje. Ogląda: ${n}` : "Gotowa. Nikt jeszcze nie ogląda", "ok");
}
function pokazKod() {
  const q = qrcode(0, "M"); q.addData(link()); q.make();
  $("qr").innerHTML = q.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
}

async function aparat() {
  const nowy = await navigator.mediaDevices.getUserMedia({
    audio: false,
    video: { facingMode: przod ? "user" : "environment", width: { ideal: 1280 }, height: { ideal: 720 }, frameRate: { ideal: 15, max: 24 } },
  });
  const stary = strumien; strumien = nowy;
  const tor = nowy.getVideoTracks()[0];
  tor.addEventListener("ended", () => { pokazStan(); if (wlaczona) setTimeout(wznowAparat, 1500); });
  $("obraz").srcObject = nowy;
  for (const w of widzowie.values()) w.pc?.getSenders().forEach((s) => s.track?.kind === "video" && s.replaceTrack(tor));
  stary?.getTracks().forEach((t) => t.stop());
}
async function wznowAparat() {
  if (!wlaczona || document.visibilityState !== "visible") return;
  if (strumien?.getVideoTracks()[0]?.readyState === "live") return;
  try { await aparat(); } catch {}
  pokazStan();
}

function odlacz(id) {
  const w = widzowie.get(id); if (!w) return;
  widzowie.delete(id); clearTimeout(w.limit);
  try { w.rozmowa?.close(); } catch {} try { w.dane.close(); } catch {}
  pokazStan();
}
function przyjmij(dane) {
  if (widzowie.size >= MAKS || widzowie.has(dane.peer)) { dane.close(); return; }
  const w = { dane, rozmowa: null, pc: null }; widzowie.set(dane.peer, w);
  const wyzwanie = Wspolne.losowy(16);
  w.limit = setTimeout(() => odlacz(dane.peer), 15000);
  dane.on("open", () => dane.send({ wyzwanie }));
  dane.on("data", async (d) => {
    if (w.rozmowa || typeof d?.podpis !== "string") return;
    const dobry = await Wspolne.podpis(para.klucz, `${wyzwanie}|${para.id}|${dane.peer}`);
    if (d.podpis !== dobry) return odlacz(dane.peer);
    if (w.rozmowa || !widzowie.has(dane.peer)) return;
    clearTimeout(w.limit);
    w.rozmowa = peer.call(dane.peer, strumien);
    w.pc = w.rozmowa.peerConnection;
    w.pc.addEventListener("connectionstatechange", () => {
      pokazStan(); if (["failed", "closed"].includes(w.pc.connectionState)) odlacz(dane.peer);
    });
    w.rozmowa.on("close", () => odlacz(dane.peer)); w.rozmowa.on("error", () => odlacz(dane.peer));
  });
  dane.on("close", () => odlacz(dane.peer)); dane.on("error", () => odlacz(dane.peer));
}

function polacz() {
  clearTimeout(timer); if (!wlaczona) return;
  const p = peer = new Peer(para.id, Wspolne.zPrzekaznikiem(przekaznik));
  p.on("open", () => { zajeta = false; pokazStan(); });
  p.on("connection", przyjmij);
  p.on("call", (c) => c.close());
  p.on("disconnected", () => { pokazStan(); if (p === peer && !p.destroyed) setTimeout(() => { if (p === peer && !p.destroyed && p.disconnected) p.reconnect(); }, 3000); });
  p.on("error", (e) => {
    if (p !== peer || e.type === "peer-unavailable" || e.type === "webrtc") return;
    zajeta = e.type === "unavailable-id";
    pokazStan();
    clearTimeout(timer);
    timer = setTimeout(() => { if (p === peer && !p.open) { p.destroy(); polacz(); } }, 5000);
  });
}

$("wlacz").onclick = async () => {
  $("wlacz").disabled = true; stan("Włączam aparat…");
  try { await aparat(); }
  catch (e) {
    $("wlacz").disabled = false;
    return stan(e.name === "NotAllowedError" ? "Brak zgody na aparat. Dotknij ponownie i wybierz Pozwól." : "Aparat się nie włączył. Zamknij inne aplikacje używające aparatu.", "zle");
  }
  wlaczona = true; $("wlacz").hidden = true;
  for (const id of ["obraz", "parowanie", "zewnatrz", "obroc", "nowy", "uwaga"]) $(id).hidden = false;
  pokazKod(); polacz(); pokazStan(); Wspolne.nieGas();
};
$("obroc").onclick = async () => {
  przod = !przod;
  try { strumien?.getTracks().forEach((t) => t.stop()); await aparat(); } catch { przod = !przod; await aparat().catch(() => {}); }
  pokazStan();
};
$("wyslij").onclick = async () => {
  try {
    if (navigator.share) await navigator.share({ title: "Podgląd kamery", url: link() });
    else { await navigator.clipboard.writeText(link()); $("wyslij").textContent = "Link skopiowany"; }
  } catch {}
};
function pokazPrzekaznik() { $("zewn-stan").textContent = "Oglądanie spoza domu: " + (przekaznik ? "włączone" : "niewłączone"); }
$("zewn-form").onsubmit = async (e) => {
  e.preventDefault();
  const t = { adres: $("t-adres").value.trim().replace(/^turns?:/i, ""), login: $("t-login").value.trim(), haslo: $("t-haslo").value.trim() };
  if (!/^[a-z0-9.-]+(:\d{1,5})?$/i.test(t.adres)) { $("t-wynik").textContent = "Adres serwera wygląda na niepełny."; return; }
  $("t-zapisz").disabled = true; $("t-wynik").textContent = "Sprawdzam…";
  const dobry = await Wspolne.sprawdzPrzekaznik(t); $("t-zapisz").disabled = false;
  if (!dobry) { $("t-wynik").textContent = "Przekaźnik nie przyjął tych danych. Sprawdź adres, nazwę i hasło."; return; }
  przekaznik = t; try { localStorage.setItem("kamera-przekaznik", JSON.stringify(t)); } catch {}
  $("t-haslo").value = ""; $("t-wynik").textContent = "Działa i jest zapisane."; pokazPrzekaznik();
  for (const id of [...widzowie.keys()]) odlacz(id);
  peer?.destroy(); polacz(); pokazStan();
};
$("nowy").onclick = () => {
  if (!confirm("Wszystkie dotychczasowe linki przestaną działać, a ikonę kamery trzeba będzie dodać od nowa. Zrobić nowy link?")) return;
  for (const id of [...widzowie.keys()]) odlacz(id);
  peer?.destroy(); nowaPara(); pokazKod(); polacz(); pokazStan();
};
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState !== "visible") { ukrytaOd = Date.now(); return; }
  if (!wlaczona) return;
  Wspolne.nieGas(); wznowAparat();
  /* Po uśpieniu telefonu połączenie bywa martwe, choć wygląda na otwarte. Robimy je od nowa. */
  if (ukrytaOd && Date.now() - ukrytaOd > 3000) {
    for (const id of [...widzowie.keys()]) odlacz(id);
    peer?.destroy(); polacz(); pokazStan();
  }
  ukrytaOd = 0;
});
setInterval(() => { pokazStan(); if (wlaczona) Wspolne.nieGas(); }, 5000);
try { przekaznik = JSON.parse(localStorage.getItem("kamera-przekaznik")); } catch {}
pokazPrzekaznik();
wczytajPare();
