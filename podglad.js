/* Telefon oglądający. Łączy się sam i sam wznawia. „Na żywo” tylko wtedy, gdy naprawdę przychodzą nowe klatki. */
const Podglad = (() => {
  const obraz = $("p-obraz");
  let para = null, peer = null, proba = 0, od = 0, klatka = 0, ile = 0, rozmowa = null, dane = null, slad = {}, timer = null, etap = "", skan = null, slucham = false, umie = null, mowa = null;

  function stan(tekst, klasa = "") { if ($("p-stan").textContent !== tekst) $("p-stan").textContent = tekst; $("p-stan").className = "stan " + klasa; }
  function rada(tekst) { $("p-rada").textContent = tekst || ""; $("p-rada").hidden = !tekst; }
  function rozlacz() { clearTimeout(timer); koniecMowy(); umie = null; const p = peer; peer = null; p?.destroy(); obraz.srcObject = null; obraz.hidden = $("pelny").hidden = $("p-ikony").hidden = true; }
  /* Trzy ikony pod obrazem. Szara działa dopiero, gdy ktoś pozwoli na to w telefonie-kamerze. */
  function ikona(id, znak, opis, tak, jest) {
    $(id).firstChild.textContent = znak; $(id).lastChild.textContent = `${opis}: ${tak ? "TAK" : "NIE"}`;
    $(id).setAttribute("aria-pressed", tak); $(id).classList.toggle("niema", !jest);
  }
  const maDzwiek = () => !!obraz.srcObject?.getAudioTracks().length;
  function ikony() {
    $("p-obiektyw").classList.toggle("niema", !umie);
    ikona("p-dzwiek", obraz.muted ? "🔇" : "🔊", "Słyszę", !obraz.muted, maDzwiek());
    ikona("p-mow", "🎤", "Mówię", !!mowa?.gra, umie?.glos === "tak"); if (mowa && !mowa.gra) $("p-mow").lastChild.textContent = "Łączę…";
    $("p-mow").hidden = umie?.glos === "brak";
    $("p-ikony").hidden = obraz.hidden;
  }
  const STARA = `Telefon-kamera ma starą aplikację. Otwórz na nim w przeglądarce ${(location.host + location.pathname).replace(/index\.html$/, "")}a i zrób to, co tam napisane. Potem te przyciski zadziałają.`;
  let podpowiedzDo = null;
  function podpowiedz(tekst) { clearTimeout(podpowiedzDo); $("p-podpowiedz").textContent = tekst; $("p-podpowiedz").hidden = !tekst; if (tekst) podpowiedzDo = setTimeout(() => podpowiedz(""), 9000); }
  /* iPhone pozwala włączyć dźwięk dopiero po dotknięciu. Gdy po ponownym połączeniu odmówi, obraz gra dalej bez dźwięku. */
  function graj() {
    obraz.muted = !(slucham && maDzwiek()); ikony();
    obraz.play().catch(() => { if (!obraz.muted) { obraz.muted = true; ikony(); obraz.play().catch(() => {}); } });
  }
  /* Mówienie to osobne połączenie. Mikrofon działa tylko od dotknięcia do dotknięcia. */
  function koniecMowy() {
    const m = mowa; if (!m) return; mowa = null; clearTimeout(m.limit);
    m.dzwiek?.getTracks().forEach((t) => t.stop()); try { m.rozmowa?.close(); } catch {} try { if (dane?.open) dane.send({ polecenie: "koniec-mowy" }); } catch {}
    if (obraz.srcObject) graj();
  }
  async function mow() {
    if (mowa) return koniecMowy();
    if (umie?.glos !== "tak") return podpowiedz(umie?.glos ? "Na telefonie-kamerze włącz ikonę 🔊 „Mogą mówić”." : STARA);
    const m = (mowa = {}), p = peer; ikony();
    try { m.dzwiek = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }, video: false }); }
    catch { if (mowa === m) { mowa = null; ikony(); } return podpowiedz("Brak zgody na mikrofon. Pozwól na niego w ustawieniach przeglądarki."); }
    if (mowa !== m || p !== peer) return m.dzwiek.getTracks().forEach((t) => t.stop());
    const c = (m.rozmowa = p.call(para.id, m.dzwiek));
    m.limit = setTimeout(() => { if (mowa === m && !m.gra) { koniecMowy(); podpowiedz("Nie udało się połączyć głosu. Spróbuj jeszcze raz."); } }, 15000);
    c.on("iceStateChanged", (s) => { if (mowa !== m) return; if (s === "connected" || s === "completed") { m.gra = true; ikony(); } else if (s === "failed") koniecMowy(); });
    c.on("close", () => { if (mowa === m) koniecMowy(); }); c.on("error", () => { if (mowa === m) koniecMowy(); });
    if (obraz.srcObject) graj();
  }
  function ponow(tekst) { stan(tekst, "zle"); rozlacz(); timer = setTimeout(polacz, Math.min(2000 * ++proba, 10000)); }

  /* Co widać w ostatniej próbie: czy kamera odpowiedziała i która strona ma dostęp do przekaźnika. */
  function podejrzyj() {
    try {
      const pc = (rozmowa || dane)?.peerConnection; if (!pc?.localDescription) return;
      const zdalny = pc.remoteDescription?.sdp || "";
      slad = { odpowiedz: slad.odpowiedz || !!zdalny, ja: slad.ja || / typ relay/.test(pc.localDescription.sdp), kamera: slad.kamera || / typ relay/.test(zdalny) };
    } catch {}
  }
  function szczegoly(w) {
    $("p-szczegoly").replaceChildren(...(w || []).map(([ok, t]) => Object.assign(document.createElement("div"), { textContent: (ok ? "✅ " : "❌ ") + t })));
    $("p-szczegoly").hidden = !w;
  }
  function przycisk(ponownie) { $("skanuj").textContent = ponownie ? "Zeskanuj kod jeszcze raz" : "Połącz z inną kamerą"; $("skanuj").className = ponownie ? "" : "lekki"; }
  function wyjasnij() {
    const s = slad, w = [[true, "Internet w tym telefonie"], [s.odpowiedz, "Kamera odpowiada"]];
    if (s.odpowiedz) w.push([!!para.przekaznik, "Dane przekaźnika w tym telefonie"], [s.ja, "Ten telefon łączy się z przekaźnikiem"], [s.kamera, "Kamera łączy się z przekaźnikiem"]);
    szczegoly(w); przycisk(s.odpowiedz);
    rada(!s.odpowiedz ? "Kamera jest widoczna, ale nie odpowiada. Zamknij aplikację na telefonie-kamerze i otwórz ją ponownie."
      : !para.przekaznik ? "Kamera działa. Ten telefon ma stary kod, który nie zawiera danych przekaźnika. Dotknij niebieskiego przycisku i zeskanuj kod z kamery."
      : !s.kamera ? "Problem jest w telefonie-kamerze. Sprawdź tam „Oglądanie spoza domu”, a potem zeskanuj kod jeszcze raz."
      : !s.ja ? "Kamera działa, ale ten telefon nie łączy się z przekaźnikiem. Zeskanuj kod z kamery jeszcze raz."
      : "Oba telefony widzą przekaźnik, ale obraz przez niego nie przechodzi.");
  }
  function polacz() {
    clearTimeout(timer); od = Date.now(); klatka = 0; ile = 0; rozmowa = dane = null; slad = {}; etap = "internet";
    if (!proba) stan("Łączę z kamerą…");
    const p = peer = new Peer("wid-" + Wspolne.losowy(16), Wspolne.opcje(para.przekaznik, proba % 2 === 1));
    p.on("open", () => {
      etap = "kamera";
      const d = dane = p.connect(para.id, { reliable: true });
      d.on("data", async (m) => {
        if (typeof m?.wyzwanie === "string") d.send({ podpis: await Wspolne.podpis(para.klucz, `${m.wyzwanie}|${para.id}|${p.id}`) });
        if (m?.umie === "obiektyw" && p === peer) { umie = m; ikony(); }
        if (Wspolne.przekaznikOk(m?.przekaznik) && p === peer) zapisz({ ...para, przekaznik: m.przekaznik });
      });
      d.on("error", () => {});
      d.on("close", () => { if (p === peer) { if (!klatka && etap === "kamera") wyjasnij(); ponow(klatka ? "Kamera się rozłączyła. Łączę ponownie…" : "Kamera nie przyjęła połączenia. Próbuję dalej…"); } });
    });
    p.on("call", (c) => {
      if (c.peer !== para.id) return c.close();
      etap = "obraz"; rozmowa = c; c.answer();
      c.on("stream", (s) => { if (p !== peer) return; obraz.srcObject = s; obraz.hidden = false; graj(); });
      c.on("close", () => { if (p === peer) ponow("Kamera się rozłączyła. Łączę ponownie…"); });
    });
    p.on("error", (e) => {
      if (p !== peer) return;
      if (e.type === "peer-unavailable") { szczegoly([[true, "Internet w tym telefonie"], [false, "Kamera nadaje"]]); rada("Sprawdź, czy telefon-kamera jest włączony, ma internet i działa na nim aplikacja „Nadaję”."); ponow("Kamera nie nadaje. Próbuję dalej…"); }
      else ponow("Brak połączenia. Próbuję dalej…");
    });
  }
  /* Zegar filmu biegnie nawet przy zamrożonym obrazie, dlatego liczymy klatki, które naprawdę przyszły. */
  async function klatki() {
    try { let n = 0; for (const s of (await rozmowa.peerConnection.getStats()).values()) if (s.type === "inbound-rtp" && s.kind === "video") n += s.framesDecoded || 0; return n; }
    catch { return 0; }
  }
  async function pilnuj() {
    if (!para || !peer || document.visibilityState !== "visible") return;
    Wspolne.nieGas(); const p = peer, n = rozmowa ? await klatki() : 0, t = Date.now();
    if (p !== peer) return;
    if (obraz.srcObject && obraz.videoWidth && !obraz.paused && n > ile) {
      ile = n; klatka = t; proba = 0; rada(umie || t - od < 8000 ? "" : STARA); szczegoly(); przycisk(false); $("pelny").hidden = false; return stan("Na żywo", "ok");
    }
    if (klatka && t - klatka > 12000) return ponow("Obraz się zatrzymał. Łączę ponownie…");
    if (klatka && t - klatka > 3000) return stan("Obraz się zatrzymał…", "zle");
    if (!klatka) podejrzyj();
    if (!klatka && t - od > 25000) {
      if (etap === "internet") { rada("Sprawdź internet w tym telefonie."); return ponow("Brak internetu. Próbuję dalej…"); }
      wyjasnij(); ponow("Sieć blokuje połączenie z kamerą. Próbuję dalej…");
    }
  }
  function zapisz(p) {
    para = { id: p.id, klucz: p.klucz, przekaznik: p.przekaznik || null };
    Pamiec.zapisz("podglad-para", para); App.ustawAdres(Wspolne.adres("p", para, para.przekaznik));
    przycisk(false);
  }

  /* Skaner działa w aplikacji, więc klucz trafia od razu do pamięci tej ikony. */
  async function skanuj() {
    if (skan) return; const s = (skan = { stop: false });
    const wideo = $("skaner-obraz"), info = $("skaner-info"); rozlacz(); 
    $("ekran-podglad").hidden = true; $("skaner").hidden = false; info.textContent = "Uruchamiam aparat…";
    try { s.strumien = await navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: "environment", width: { ideal: 1280 }, height: { ideal: 720 } } }); }
    catch { info.textContent = "Brak dostępu do aparatu. Pozwól na aparat i spróbuj ponownie."; return; }
    if (s.stop) return s.strumien.getTracks().forEach((t) => t.stop());
    wideo.srcObject = s.strumien; wideo.play().catch(() => {}); info.textContent = "Kod widać na telefonie, który nadaje.";
    const c = document.createElement("canvas"), x = c.getContext("2d", { willReadFrequently: true });
    while (!s.stop) {
      if (wideo.videoWidth) {
        const k = Math.min(1, 800 / Math.max(wideo.videoWidth, wideo.videoHeight));
        c.width = Math.round(wideo.videoWidth * k); c.height = Math.round(wideo.videoHeight * k); x.drawImage(wideo, 0, 0, c.width, c.height);
        const w = jsQR(x.getImageData(0, 0, c.width, c.height).data, c.width, c.height, { inversionAttempts: "dontInvert" });
        if (w?.data) {
          const z = Wspolne.odczytaj(w.data);
          /* Kod po ponownej instalacji kamery nie ma przekaźnika. Wystarczy, że zna go ten telefon, więc go nie gubimy. */
          if (z?.rola === "podglad") { zapisz({ ...z, przekaznik: z.przekaznik || para?.przekaznik }); koniecSkanu(); return; }
          info.textContent = "To nie jest kod z tej aplikacji. Zeskanuj kod z ekranu „Nadaję”.";
        }
      }
      await new Promise((k) => setTimeout(k, 120));
    }
  }
  function koniecSkanu() {
    if (skan) { skan.stop = true; skan.strumien?.getTracks().forEach((t) => t.stop()); skan = null; }
    $("skaner-obraz").srcObject = null; $("skaner").hidden = true; $("ekran-podglad").hidden = false; rada(""); szczegoly();
    proba = 0; para ? polacz() : pusty();
  }
  function pusty() { stan("Nie połączono jeszcze z kamerą"); }

  function start() {
    $("p-dzwiek").onclick = () => { if (!maDzwiek()) return podpowiedz(!umie ? STARA : "Na telefonie-kamerze włącz ikonę 🎤 „Słyszą mnie”."); slucham = obraz.muted; graj(); };
    $("p-mow").onclick = mow;
    $("p-obiektyw").onclick = () => { if (!umie) return podpowiedz(STARA); if (!dane?.open) return; dane.send({ polecenie: "obiektyw" }); $("p-obiektyw").disabled = true; setTimeout(() => ($("p-obiektyw").disabled = false), 3000); };
    $("skanuj").onclick = skanuj; $("skaner-stop").onclick = koniecSkanu;
    $("pelny").onclick = () => { if (obraz.requestFullscreen) obraz.requestFullscreen().catch(() => {}); else obraz.webkitEnterFullscreen?.(); };
    document.addEventListener("visibilitychange", () => { if (para && !skan && document.visibilityState === "visible") { proba = 0; rozlacz(); polacz(); } });
    setInterval(pilnuj, 1000);
    const z = Pamiec.daj("podglad-para");
    if (z?.id && z?.klucz) { zapisz(z); polacz(); } else pusty();
  }
  return { start };
})();
