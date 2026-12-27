/* Telefon-kamera. Obraz idzie tylko do telefonów, które mają klucz z kodu QR. Dźwięk tylko po włączeniu mikrofonu tutaj. Bez nagrywania. */
const Kamera = (() => {
  const MAKS = 4, widzowie = new Map();
  let para, strumien = null, peer = null, wlaczona = false, przod = false, timer = null, zajeta = false, ukrytaOd = 0, przekaznik = null, turnOk = null, mikrofon = false, ostatniaZmiana = 0;

  function ustawPare(p) { para = p; Pamiec.zapisz("kamera-para", p); App.ustawAdres(Wspolne.adres("k", p, przekaznik)); }
  function nowaPara() {
    if (para?.id) Pamiec.zapisz("kamera-odlaczone", [...(Pamiec.daj("kamera-odlaczone") || []), para.id].slice(-50));
    ustawPare({ id: "kam-" + Wspolne.losowy(16), klucz: Wspolne.losowy(32) });
  }
  const link = () => location.origin + location.pathname + Wspolne.adres("p", para, przekaznik);
  function stan(tekst, klasa = "") { $("k-stan").textContent = tekst; $("k-stan").className = "stan " + klasa; }
  function pokazStan() {
    if (!wlaczona) return;
    if (strumien?.getVideoTracks()[0]?.readyState !== "live") return stan("Obraz z aparatu przerwany", "zle");
    if (!peer?.open) return zajeta ? stan("Ta kamera działa już w innym oknie lub ikonie. Zamknij tamto, a ta włączy się sama.", "zle") : stan("Łączę z internetem…");
    const n = [...widzowie.values()].filter((w) => w.pc?.connectionState === "connected").length;
    stan(n ? `Nadaję. Ogląda: ${n}` : "Nadaję. Nikt jeszcze nie ogląda", "ok");
  }
  function pokazKod() {
    const q = qrcode(0, "L"); q.addData(link()); q.make();
    $("qr").innerHTML = q.createSvgTag({ cellSize: 4, margin: 8, scalable: true });
    pokazPrzekaznik();
  }

  /* Zapisane dane mogły przestać działać, np. po „Refresh Credentials”, dlatego sprawdzamy je za każdym razem. */
  function pokazPrzekaznik() { $("zewn-stan").textContent = "Oglądanie spoza domu: " + (!przekaznik ? "❌ niewłączone" : turnOk == null ? "sprawdzam…" : turnOk ? "✅ działa" : "❌ dane nie działają, wpisz je ponownie"); }
  async function sprawdzTurn() {
    if (!przekaznik || !wlaczona || document.visibilityState !== "visible") return;
    const t = przekaznik, w = await Wspolne.sprawdzPrzekaznik(t); if (t !== przekaznik) return;
    turnOk = w; pokazPrzekaznik(); if (!w) $("zewn").open = true;
  }

  let wToku = null;
  const aparat = () => (wToku ||= otworzAparat().finally(() => (wToku = null)));
  async function otworzAparat() {
    const wez = (audio) => navigator.mediaDevices.getUserMedia({
      audio: audio && { echoCancellation: false, noiseSuppression: true, autoGainControl: true },
      video: { facingMode: przod ? "user" : "environment", width: { ideal: 1280 }, height: { ideal: 720 }, frameRate: { ideal: 15, max: 24 } },
    });
    /* Gdy mikrofon jest zajęty albo bez zgody, kamera działa dalej bez dźwięku. */
    const nowy = mikrofon ? await wez(true).catch(() => wez(false)) : await wez(false);
    const stary = strumien; strumien = nowy;
    const tor = nowy.getVideoTracks()[0];
    tor.addEventListener("ended", () => { pokazStan(); if (wlaczona) setTimeout(wznowAparat, 1500); });
    $("k-obraz").srcObject = nowy; $("k-obraz").play().catch(() => {});
    for (const w of widzowie.values()) w.pc?.getSenders().forEach((s) => {
      const t = s.track && nowy.getTracks().find((n) => n.kind === s.track.kind); if (t) s.replaceTrack(t).catch(() => {});
    });
    stary?.getTracks().forEach((t) => t.stop());
  }
  const maMikrofon = () => strumien?.getAudioTracks()[0]?.readyState === "live";
  function pokazMikrofon() {
    const tak = maMikrofon(); $("k-mikrofon").setAttribute("aria-pressed", tak); $("k-mikrofon").lastChild.textContent = "Słyszą mnie: " + (tak ? "TAK" : "NIE");
  }
  /* Telefony oglądające łączą się potem same od nowa, już z dźwiękiem albo bez. */
  async function przelaczMikrofon() {
    const b = $("k-mikrofon"), chce = !maMikrofon(); b.disabled = true; mikrofon = chce; $("k-mik-info").hidden = true;
    try { strumien?.getTracks().forEach((t) => t.stop()); await aparat(); } catch {}
    if (chce && !maMikrofon()) { mikrofon = false; $("k-mik-info").hidden = false; }
    Pamiec.zapisz("kamera-mikrofon", mikrofon || null);
    odlaczWszystkich(); b.disabled = false; pokazMikrofon(); pokazStan();
  }
  async function obroc() {
    przod = !przod;
    try { strumien?.getTracks().forEach((t) => t.stop()); await aparat(); } catch { przod = !przod; await aparat().catch(() => {}); }
    pokazMikrofon(); pokazStan();
  }
  async function wznowAparat() {
    if (!wlaczona || document.visibilityState !== "visible" || strumien?.getVideoTracks()[0]?.readyState === "live") return;
    try { await aparat(); } catch {}
    pokazMikrofon(); pokazStan();
  }

  function odlacz(id) {
    const w = widzowie.get(id); if (!w) return;
    widzowie.delete(id); clearTimeout(w.limit);
    try { w.rozmowa?.close(); } catch {} try { w.dane.close(); } catch {}
    pokazStan();
  }
  const odlaczWszystkich = () => [...widzowie.keys()].forEach(odlacz);
  function przyjmij(dane) {
    if (widzowie.size >= MAKS || widzowie.has(dane.peer)) { dane.close(); return; }
    const w = { dane, rozmowa: null, pc: null }; widzowie.set(dane.peer, w);
    const wyzwanie = Wspolne.losowy(16);
    w.limit = setTimeout(() => odlacz(dane.peer), 30000);
    dane.on("open", () => dane.send({ wyzwanie }));
    dane.on("data", async (d) => {
      /* Polecenia przyjmujemy tylko od telefonu, który udowodnił, że ma klucz. */
      if (w.rozmowa) { if (d?.polecenie === "obiektyw" && Date.now() - ostatniaZmiana > 2000) { ostatniaZmiana = Date.now(); obroc(); } return; }
      if (typeof d?.podpis !== "string") return;
      const dobry = await Wspolne.podpis(para.klucz, `${wyzwanie}|${para.id}|${dane.peer}`);
      if (d.podpis !== dobry) return odlacz(dane.peer);
      if (w.rozmowa || !widzowie.has(dane.peer)) return;
      clearTimeout(w.limit);
      if (przekaznik) dane.send({ przekaznik });
      dane.send({ umie: "obiektyw", dzwiek: maMikrofon() ? "tak" : "nie", glos: "brak" });
      w.rozmowa = peer.call(dane.peer, strumien);
      w.pc = w.rozmowa.peerConnection;
      w.pc.addEventListener("connectionstatechange", () => { pokazStan(); if (["failed", "closed"].includes(w.pc.connectionState)) odlacz(dane.peer); });
      w.rozmowa.on("close", () => odlacz(dane.peer)); w.rozmowa.on("error", () => odlacz(dane.peer));
    });
    dane.on("close", () => odlacz(dane.peer)); dane.on("error", () => odlacz(dane.peer));
  }

  function polacz() {
    clearTimeout(timer); if (!wlaczona) return;
    const p = peer = new Peer(para.id, Wspolne.opcje(przekaznik));
    p.on("open", () => { zajeta = false; pokazStan(); });
    p.on("connection", przyjmij);
    p.on("call", (c) => c.close());
    p.on("disconnected", () => { pokazStan(); if (p === peer && !p.destroyed) setTimeout(() => { if (p === peer && !p.destroyed && p.disconnected) p.reconnect(); }, 3000); });
    p.on("error", (e) => {
      if (p !== peer || e.type === "peer-unavailable" || e.type === "webrtc") return;
      zajeta = e.type === "unavailable-id"; pokazStan(); clearTimeout(timer);
      timer = setTimeout(() => { if (p === peer && !p.open) { p.destroy(); polacz(); } }, 5000);
    });
  }
  function odNowa() { odlaczWszystkich(); peer?.destroy(); pokazKod(); polacz(); pokazStan(); }

  async function wlacz() {
    if (wlaczona) return;
    $("wlacz").disabled = true; stan("Włączam aparat…");
    try { await aparat(); }
    catch (e) {
      $("wlacz").disabled = false;
      if (W_APLIKACJI) setTimeout(wlacz, 10000);
      return stan(e.name === "NotAllowedError" ? "Brak zgody na aparat. Dotknij przycisku i wybierz Pozwól." : "Aparat się nie włączył. Zamknij inne aplikacje używające aparatu.", "zle");
    }
    wlaczona = true; $("wlacz").hidden = true; $("k-obraz").hidden = $("k-reszta").hidden = false;
    Pamiec.zapisz("kamera-startuj", true);
    pokazKod(); polacz(); pokazMikrofon(); pokazStan(); Wspolne.nieGas(); sprawdzTurn();
  }

  function wylacz() {
    wlaczona = false; clearTimeout(timer); odlaczWszystkich();
    const p = peer; peer = null; p?.destroy();
    strumien?.getTracks().forEach((t) => t.stop()); strumien = null; $("k-obraz").srcObject = null;
    Pamiec.zapisz("kamera-startuj", null);
    $("wlacz").disabled = false; $("wlacz").hidden = false; $("k-obraz").hidden = $("k-reszta").hidden = true;
  }
  /* Ta sama para i przekaźnik trafiają do aplikacji, więc telefon oglądający nie musi nic skanować. */
  function przenies() {
    const h = Wspolne.adres("k", para, przekaznik);
    wylacz(); stan("Kamera przeniesiona do aplikacji. Tę stronę możesz zamknąć.");
    location.href = "kameras7://przenies?" + h.slice(1);
  }

  async function zapiszPrzekaznik(e) {
    e.preventDefault();
    const t = { adres: $("t-adres").value.trim().replace(/^turns?:/i, ""), login: $("t-login").value.trim(), haslo: $("t-haslo").value.trim() }, info = (x) => ($("t-wynik").textContent = x);
    if (!Wspolne.adresOk(t.adres)) return info("Adres serwera wygląda na niepełny.");
    $("t-zapisz").disabled = true; info("Sprawdzam…");
    const dobry = await Wspolne.sprawdzPrzekaznik(t); $("t-zapisz").disabled = false;
    if (!dobry) return info("Przekaźnik nie przyjął tych danych. Sprawdź adres, nazwę i hasło.");
    przekaznik = t; turnOk = true; Pamiec.zapisz("kamera-przekaznik", t); ustawPare(para); $("t-haslo").value = "";
    info("Działa i jest zapisane. Teraz zeskanuj kod QR drugim telefonem jeszcze raz."); odNowa();
  }

  function start() {
    const p = Pamiec.daj("kamera-przekaznik"); przekaznik = Wspolne.przekaznikOk(p) ? p : null;
    mikrofon = Pamiec.daj("kamera-mikrofon") === true;
    const z = Pamiec.daj("kamera-para"); z?.id && z?.klucz ? ustawPare(z) : nowaPara();
    $("k-android").hidden = W_APLIKACJI || !/Android/.test(navigator.userAgent);
    $("przenies").onclick = przenies;
    if (W_APLIKACJI) $("k-rada").textContent = "Możesz zgasić ekran, kamera dalej nadaje. Po ponownym włączeniu telefonu uruchomi się sama. Zostaw telefon pod ładowarką.";
    $("wlacz").onclick = wlacz; $("zewn-form").onsubmit = zapiszPrzekaznik;
    $("obroc").onclick = obroc; $("k-mikrofon").onclick = przelaczMikrofon;
    $("wyslij").onclick = async () => {
      if (window.Aplikacja) return window.Aplikacja.udostepnij(link());
      try { if (navigator.share) await navigator.share({ title: "Podgląd kamery", url: link() }); else { await navigator.clipboard.writeText(link()); $("wyslij").textContent = "Link skopiowany"; } } catch {}
    };
    $("nowy").onclick = () => { if (confirm("Wszystkie telefony stracą podgląd i będą musiały zeskanować nowy kod. Odłączyć?")) { odlaczWszystkich(); nowaPara(); odNowa(); } };
    document.addEventListener("visibilitychange", () => {
      if (document.visibilityState !== "visible") { ukrytaOd = Date.now(); return; }
      if (!wlaczona) return;
      Wspolne.nieGas(); wznowAparat();
      /* Po uśpieniu telefonu połączenie bywa martwe, choć wygląda na otwarte. */
      if (ukrytaOd && Date.now() - ukrytaOd > 3000) { odlaczWszystkich(); peer?.destroy(); polacz(); pokazStan(); }
      ukrytaOd = 0;
    });
    /* Inna aplikacja mogła zabrać aparat, dlatego próbujemy go odzyskać do skutku. */
    setInterval(() => { pokazStan(); wznowAparat(); if (wlaczona) Wspolne.nieGas(); }, 5000);
    setInterval(sprawdzTurn, 300000);
    if (W_APLIKACJI || Pamiec.daj("kamera-startuj")) wlacz();
  }
  /* Aplikacja pyta o to co pół minuty i w razie kłopotów uruchamia kamerę od nowa. */
  function zyje() { const t = strumien?.getVideoTracks()[0]; return wlaczona && t?.readyState === "live" && !t.muted; }
  return { start, link, zyje, get peer() { return peer; } };
})();
