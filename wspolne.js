/* Wspólne dla obu ról: klucz parowania, przekaźnik, blokada wygaszania. */
const $ = (id) => document.getElementById(id);
const WERSJA = 20;
const Pamiec = {
  daj(k) { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } },
  zapisz(k, w) { try { w == null ? localStorage.removeItem(k) : localStorage.setItem(k, JSON.stringify(w)); } catch {} },
};
/* Czy strona działa w aplikacji na Androida, która nadaje także przy zgaszonym ekranie. */
const W_APLIKACJI = /KameraDomowa\//.test(navigator.userAgent);
const Wspolne = (() => {
  const losowy = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, "0")).join("");

  /* Telefon oglądający udowadnia, że ma klucz z kodu. Sam klucz nie idzie przez sieć. */
  async function podpis(klucz, tekst) {
    const e = new TextEncoder();
    const k = await crypto.subtle.importKey("raw", e.encode(klucz), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
    return [...new Uint8Array(await crypto.subtle.sign("HMAC", k, e.encode(tekst)))].map((b) => b.toString(16).padStart(2, "0")).join("");
  }

  let blokada = null;
  async function nieGas() {
    try {
      if (!navigator.wakeLock || document.visibilityState !== "visible" || (blokada && !blokada.released)) return;
      blokada = await navigator.wakeLock.request("screen");
    } catch {}
  }

  /* Przekaźnik: [adres, login, hasło] zapisane w kodzie QR, żeby drugi telefon miał je przed pierwszym połączeniem. */
  const adresOk = (a) => typeof a === "string" && /^[a-z0-9.-]+(:\d{1,5})?$/i.test(a);
  const przekaznikOk = (t) => !!t && adresOk(t.adres) && typeof t.login === "string" && typeof t.haslo === "string";
  const koduj = (t) => btoa(JSON.stringify([t.adres, t.login, t.haslo])).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  function dekoduj(s) {
    try { const [adres, login, haslo] = JSON.parse(atob(s.replace(/-/g, "+").replace(/_/g, "/"))); const t = { adres, login, haslo }; return przekaznikOk(t) ? t : null; }
    catch { return null; }
  }
  /* Odczytuje parę z adresu strony albo z zeskanowanego kodu. k = kamera, p = podgląd. */
  function odczytaj(tekst) {
    const m = String(tekst).match(/#([kp])=(kam-[0-9a-f]{32})\.([0-9a-f]{64})(?:\.([\w-]+))?$/);
    return m && { rola: m[1] === "k" ? "kamera" : "podglad", id: m[2], klucz: m[3], przekaznik: m[4] ? dekoduj(m[4]) : null };
  }
  const adres = (znak, p, t) => `#${znak}=${p.id}.${p.klucz}${t ? "." + koduj(t) : ""}`;

  const STUN = { urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] };
  const turn = (t) => ({ urls: [`turn:${t.adres}?transport=udp`, `turn:${t.adres}?transport=tcp`], username: t.login, credential: t.haslo });
  const opcje = (t, tylkoTurn) => ({ config: { ...(t && tylkoTurn ? { iceTransportPolicy: "relay" } : {}), iceServers: t ? [STUN, turn(t)] : [STUN], sdpSemantics: "unified-plan" } });
  /* Pyta przekaźnik, czy przyjmuje te dane w obecnej sieci. */
  function sprawdzPrzekaznik(t) {
    return new Promise((k) => {
      const pc = new RTCPeerConnection({ iceServers: [turn(t)], iceTransportPolicy: "relay" });
      const koniec = (w) => { clearTimeout(l); pc.close(); k(w); }; const l = setTimeout(() => koniec(false), 10000);
      pc.onicecandidate = (e) => { if (e.candidate?.candidate.includes(" typ relay")) koniec(true); };
      pc.createDataChannel("test"); pc.createOffer().then((o) => pc.setLocalDescription(o)).catch(() => koniec(false));
    });
  }
  return { losowy, podpis, nieGas, adresOk, przekaznikOk, odczytaj, adres, opcje, sprawdzPrzekaznik };
})();
