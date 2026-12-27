/* Jedna aplikacja, dwie role. Ikona na iPhonie ma własną pamięć, dlatego rola i klucz są też w adresie. */
const App = {};
(() => {
  const ikona = navigator.standalone === true || matchMedia("(display-mode: standalone)").matches;
  const uzyte = Pamiec.daj("uzyte-adresy") || [];
  App.ustawAdres = (h) => {
    if (!uzyte.includes(h)) { uzyte.push(h); Pamiec.zapisz("uzyte-adresy", uzyte.slice(-60)); }
    if (location.hash !== h) history.replaceState(null, "", h);
  };
  App.zmienRole = () => { Pamiec.zapisz("rola", null); location.replace(location.pathname + "?start"); };

  const h = location.hash, z = Wspolne.odczytaj(h);
  let rola = localStorage.getItem("rola")?.replace(/"/g, "") || "";
  /* Ikona zawsze otwiera się z adresem z dnia dodania. Gdy go już użyła, ważniejsze jest to, co zapisano później. */
  if (z && !(ikona && uzyte.includes(h))) {
    rola = z.rola;
    if (rola === "kamera") { if (!(Pamiec.daj("kamera-odlaczone") || []).includes(z.id)) { Pamiec.zapisz("kamera-para", { id: z.id, klucz: z.klucz }); if (z.przekaznik) Pamiec.zapisz("kamera-przekaznik", z.przekaznik); } }
    else {
      /* Stary link do tej samej kamery nie może skasować zapisanych już danych przekaźnika. */
      const s = Pamiec.daj("podglad-para"), ta = s?.id === z.id && s?.klucz === z.klucz;
      Pamiec.zapisz("podglad-para", { id: z.id, klucz: z.klucz, przekaznik: z.przekaznik || (ta ? s.przekaznik : null) });
    }
  }
  if (W_APLIKACJI) { rola = "kamera"; document.querySelectorAll(".zmien").forEach((b) => (b.hidden = true)); }
  function uruchom(r) {
    rola = r; Pamiec.zapisz("rola", r);
    $("ekran-start").hidden = true; $("ekran-" + r).hidden = false;
    const n = r === "kamera" ? "Nadaję" : "Oglądam";
    document.title = n; $("nazwa-ikony").content = n; $("ikona").href = `ikony/${r}-180.png`;
    r === "kamera" ? Kamera.start() : Podglad.start();
  }
  $("wybierz-kamera").onclick = () => uruchom("kamera");
  $("wybierz-podglad").onclick = () => uruchom("podglad");
  document.querySelectorAll(".zmien").forEach((b) => (b.onclick = App.zmienRole));
  /* Ikona na iPhonie potrafi długo trzymać starą stronę. Gdy na serwerze jest nowsza, strona sama się odświeża. */
  async function nowsza() {
    try {
      const { web } = await (await fetch("strona.json?t=" + Date.now(), { cache: "no-store" })).json();
      if (!(web > WERSJA) || sessionStorage.getItem("odswiezone") === String(web)) return;
      sessionStorage.setItem("odswiezone", web); await fetch(location.pathname, { cache: "reload" }); location.reload();
    } catch {}
  }
  document.querySelectorAll(".wersja").forEach((e) => (e.textContent = "Wersja strony " + WERSJA));
  nowsza(); document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") nowsza(); });
  addEventListener("hashchange", () => location.reload());
  if (rola === "kamera" || rola === "podglad") uruchom(rola); else $("ekran-start").hidden = false;
})();
