# Kamera z telefonu

Jeden adres dla obu telefonów. Na pierwszym wybierz „Nadaję”, na drugim „Oglądam” i zeskanuj kod QR z pierwszego.

Obraz jest szyfrowany między telefonami (WebRTC). Do odnalezienia się telefonów służy publiczny serwer PeerJS, a do ustalenia adresów serwery STUN Cloudflare i Google. W sieciach, które blokują połączenie bezpośrednie, potrzebny jest przekaźnik TURN. Jego dane wpisuje się w telefonie-kamerze. Są w pamięci sparowanych telefonów i w kodzie QR, nigdy w tym repozytorium.

Strona nie nagrywa, nie przesyła dźwięku i nie wykrywa obiektów.

Biblioteki w `lib/`: PeerJS 1.5.5 i qrcode-generator 2.0.4 (MIT), jsQR 1.4.0 (Apache-2.0).
