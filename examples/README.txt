Postac_animacje.bbmodel - przykladowy model testowy McModels z animacjami Blockbench
o standardowych nazwach (kazda wyraznie rusza inna czesc postaci, by latwo bylo to zobaczyc):
  idle   - glowa przechylona w bok, gdy gracz stoi (znika przy chodzeniu)
  walk   - prawa reka odchylona w bok podczas chodzenia
  sneak  - lewa reka odchylona w bok podczas kucania
  attack - glowa obraca sie na chwile po uderzeniu (animacja jednorazowa)
  swim   - nogi rozstawione podczas plywania
  fly    - rece rozlozone podczas lotu na elytrze
  sit    - rece uniesione w pojezdzie (np. wozek)
Aby sprawdzic: skopiuj plik do serwer/plugins/McModels/import/, wpisz /models import scan,
potem /models set <gracz> srv_postac_animacje.
