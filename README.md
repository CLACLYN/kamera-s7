# Kamera z telefonu

- `kamera.html`: telefon, który nadaje obraz.
- `index.html`: telefon, który ogląda. Potrzebuje linku albo kodu QR z telefonu-kamery.

Obraz jest szyfrowany i idzie bezpośrednio między telefonami (WebRTC). Do odnalezienia się telefonów służy publiczny serwer PeerJS, a do ustalenia adresów serwery STUN Cloudflare i Google. W części sieci, zwłaszcza komórkowych, potrzebny jest przekaźnik TURN. Jego dane wpisuje się w telefonie-kamerze i zostają tylko tam. Strona nie nagrywa i nie wykrywa obiektów.

Biblioteki w `lib/`: PeerJS 1.5.5 i qrcode-generator 2.0.4, obie na licencji MIT.
