# Kamera z telefonu

Jeden adres dla obu telefonów. Na pierwszym wybierz „Nadaję”, na drugim „Oglądam” i zeskanuj kod QR z pierwszego.

Obraz jest szyfrowany między telefonami (WebRTC). Do odnalezienia się telefonów służy publiczny serwer PeerJS, a do ustalenia adresów serwery STUN Cloudflare i Google. W sieciach, które blokują połączenie bezpośrednie, potrzebny jest przekaźnik TURN. Jego dane wpisuje się w telefonie-kamerze. Są w pamięci sparowanych telefonów i w kodzie QR, nigdy w tym repozytorium.

Na telefonie-kamerze z Androidem lepiej użyć aplikacji `kamera-domowa.apk`. To zwykła aplikacja Androida (bez przeglądarki w środku): nadaje przy zgaszonym ekranie i startuje po włączeniu telefonu. Kod jest w `android/`, budowanie: `android/zbuduj.sh`. Klucz podpisu nie może trafić do repozytorium. W `android/libs/`: WebRTC M92 (BSD) i ZXing core 3.4.1 (Apache-2.0).

Nic nie jest nagrywane. Dźwięk idzie tylko po włączeniu mikrofonu na telefonie-kamerze (w aplikacji na Androida i na stronie). Mówić można tylko przez aplikację na Androida i dopiero, gdy ktoś na nim na to pozwoli.

Biblioteki w `lib/`: PeerJS 1.5.5 i qrcode-generator 2.0.4 (MIT), jsQR 1.4.0 (Apache-2.0).
