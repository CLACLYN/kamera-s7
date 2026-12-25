/* Telefon oglądający. Łączy się sam po otwarciu linku i sam wznawia połączenie.
   „Na żywo” pokazuje tylko wtedy, gdy naprawdę przychodzą nowe klatki. */
const $ = (id) => document.getElementById(id);
const obraz = $("obraz");
let para = null, peer = null, proba = 0, start = 0, ostatniaKlatka = 0, ostatniCzas = -1, timer = null, dzwonila = false;

function stan(tekst, klasa = "") { if ($("stan").textContent !== tekst) $("stan").textContent = tekst; $("stan").className = "stan " + klasa; }
function ponow(tekst) {
  stan(tekst, "zle"); obraz.hidden = $("pelny").hidden = true;
  const p = peer; peer = null; p?.destroy(); obraz.srcObject = null;
  clearTimeout(timer); timer = setTimeout(polacz, Math.min(2000 * ++proba, 10000));
}
function polacz() {
  clearTimeout(timer); dzwonila = false; start = Date.now(); ostatniaKlatka = 0; ostatniCzas = -1;
  if (!proba) stan("Łączę z kamerą…");
  const p = peer = new Peer("wid-" + Wspolne.losowy(16), Wspolne.PEER);
  p.on("open", () => {
    const d = p.connect(para.id, { reliable: true });
    d.on("data", async (m) => {
      if (typeof m?.wyzwanie === "string") d.send({ podpis: await Wspolne.podpis(para.klucz, `${m.wyzwanie}|${para.id}|${p.id}`) });
    });
    d.on("close", () => { if (p === peer) ponow("Kamera się rozłączyła. Łączę ponownie…"); });
  });
  p.on("call", (c) => {
    if (c.peer !== para.id) return c.close();
    dzwonila = true; c.answer();
    c.on("stream", (s) => { if (p !== peer) return; obraz.srcObject = s; obraz.hidden = false; obraz.play().catch(() => {}); });
    c.on("close", () => { if (p === peer) ponow("Kamera się rozłączyła. Łączę ponownie…"); });
  });
  p.on("error", (e) => { if (p === peer) ponow(e.type === "peer-unavailable" ? "Nie znajduję kamery. Włącz ją na drugim telefonie. Próbuję dalej…" : "Brak połączenia. Próbuję dalej…"); });
}
setInterval(() => {
  if (!para || !peer || document.visibilityState !== "visible") return;
  Wspolne.nieGas();
  const t = Date.now();
  if (obraz.srcObject && obraz.videoWidth && obraz.currentTime !== ostatniCzas) {
    ostatniCzas = obraz.currentTime; ostatniaKlatka = t; proba = 0;
    $("pelny").hidden = false; return stan("Na żywo", "ok");
  }
  if (ostatniaKlatka && t - ostatniaKlatka > 12000) return ponow("Obraz się zatrzymał. Łączę ponownie…");
  if (ostatniaKlatka && t - ostatniaKlatka > 3000) return stan("Obraz się zatrzymał…", "zle");
  if (!ostatniaKlatka && t - start > 25000) ponow(dzwonila ? "Kamera odpowiada, ale ta sieć blokuje obraz. Włącz w telefonie-kamerze oglądanie spoza domu." : "Nie udało się połączyć. Próbuję dalej…");
}, 1000);
document.addEventListener("visibilitychange", () => {
  if (para && document.visibilityState === "visible") { proba = 0; const p = peer; peer = null; p?.destroy(); polacz(); }
});
$("pelny").onclick = () => { if (obraz.requestFullscreen) obraz.requestFullscreen().catch(() => {}); else obraz.webkitEnterFullscreen?.(); };
window.addEventListener("hashchange", () => location.reload());

/* Klucz zostaje w adresie, żeby ikona dodana do ekranu początkowego też go miała. */
para = Wspolne.odczytaj();
if (para) polacz();
else { stan("Ten telefon nie jest jeszcze połączony"); $("bez-pary").hidden = false; }
