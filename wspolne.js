/* Wspólne dla kamery i podglądu: klucz parowania, sprawdzanie klucza, blokada wygaszania. */
const Wspolne = (() => {
  const losowy = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, "0")).join("");

  /* Telefon oglądający udowadnia, że ma klucz z linku. Sam klucz nigdy nie idzie przez sieć. */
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

  const odczytaj = () => {
    const m = location.hash.match(/^#p=(kam-[0-9a-f]{32})\.([0-9a-f]{64})$/);
    return m ? { id: m[1], klucz: m[2] } : null;
  };
  /* Połączenie bezpośrednie. Kamera może dołożyć przekaźnik, gdy sieć takie połączenie blokuje. */
  const PEER = { config: { iceServers: [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }], sdpSemantics: "unified-plan" } };
  const zPrzekaznikiem = (t) => !t ? PEER : { config: { ...PEER.config, iceServers: [...PEER.config.iceServers,
    { urls: [`turn:${t.adres}?transport=udp`, `turn:${t.adres}?transport=tcp`], username: t.login, credential: t.haslo }] } };
  /* Pyta przekaźnik, czy przyjmuje te dane. */
  function sprawdzPrzekaznik(t) {
    return new Promise((k) => {
      const pc = new RTCPeerConnection({ iceServers: zPrzekaznikiem(t).config.iceServers.slice(-1), iceTransportPolicy: "relay" });
      const koniec = (w) => { clearTimeout(l); pc.close(); k(w); }; const l = setTimeout(() => koniec(false), 10000);
      pc.onicecandidate = (e) => { if (e.candidate?.candidate.includes(" typ relay")) koniec(true); };
      pc.createDataChannel("test"); pc.createOffer().then((o) => pc.setLocalDescription(o)).catch(() => koniec(false));
    });
  }
  return { PEER, zPrzekaznikiem, sprawdzPrzekaznik, losowy, podpis, nieGas, odczytaj };
})();
