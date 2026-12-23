<div align="center">

# McModels

**Własne modele 3D i skórki postaci dla serwerów Paper — bez modów po stronie gracza.**

Gracz wybiera gotowy model z menu albo wgrywa własny z Blockbench przez stronę WWW.
Model chodzi, macha ręką, trzyma przedmioty, kuca, pływa i śpi jak zwykły gracz w Minecrafcie.

![Paper 26.4](https://img.shields.io/badge/Paper-26.4-2ad4ff?style=flat-square)
![Java 25](https://img.shields.io/badge/Java-25-7c5cff?style=flat-square)
![Blockbench](https://img.shields.io/badge/Blockbench-.bbmodel-1e93ff?style=flat-square)
![Bez modów](https://img.shields.io/badge/klient-vanilla-3fb950?style=flat-square)

<img src="docs/images/hero.png" alt="Rycerz i smok - dwa modele 3D graczy" width="860">

</div>

---

## Spis treści

- [Funkcje](#funkcje)
- [Galeria](#galeria)
- [Jak to wygląda w grze](#jak-to-wygląda-w-grze)
- [Instalacja](#instalacja)
- [Komendy i uprawnienia](#komendy-i-uprawnienia)
- [Konfiguracja](#konfiguracja)
- [Własne modele z Blockbench](#własne-modele-z-blockbench)
- [Wydajność](#wydajność)
- [Budowanie](#budowanie)
- [Ograniczenia](#ograniczenia)

## Funkcje

- 🧍 **Modele 3D zamiast postaci gracza** — każda część modelu to osobna encja `ItemDisplay`, sterowana przez serwer.
- 🎨 **Skórki 2D 64×64** wyświetlane jako model 3D (klasyczna i slim budowa ciała).
- 🗡️ **Przedmiot w dłoni** (główna i druga ręka) porusza się razem z ręką i zmienia się od razu po zmianie slotu, podniesieniu, wyrzuceniu czy zamianie rąk (F).
- 🛡️ **Zbroja na modelu** — noszona zbroja (skóra z kolorem farby, kolczuga, miedź, żelazo, złoto, diament, netheryt, skorupa żółwia) dopasowuje się do kształtu każdego modelu, także wgranego, razem z blaskiem zaklęć. Elytra składa się i rozkłada jak w grze, a dynia czy głowa moba siedzi na głowie modelu.
- 👊 **Zamach ręki** przy uderzeniu, kopaniu, stawianiu bloku i użyciu przedmiotu.
- 🎯 **Trafienia w to, co widać**: ciosy i pociski trafiają także w części modelu wystające poza zwykłą postać. Zwykła postać jest nadal na miejscu, więc działa też popychanie i normalne obrażenia.
- 🏃 **Kroki dopasowane do prędkości**: długość i tempo kroku wynikają z prawdziwego ruchu, a przy cofaniu model idzie tyłem.
- 🌬️ **Ogony, włosy, peleryny i szaliki** zostają w tyle przy biegu, obrocie i spadaniu.
- 💥 **Obrażenia i śmierć**: model błyska na czerwono i przewraca się jak postać w grze albo odgrywa własną animację.
- 🧘 **Pozy jak u gracza**: kucanie, pływanie, lot na elytrze, siedzenie w pojeździe, sen w łóżku, łuk, kusza, jedzenie i picie, tarcza, trójząb, luneta, róg.
- 🏷️ **Nick nad głową** z kolorem i prefiksem drużyny, przygaszony przy kucaniu, z obsługą ukrytych nicków i niewidzialności.
- 🐲 **19 szczegółowych modeli 3D**: 13 własnych (do 100 kostek każdy, cieniowane tekstury pixel-art) i 6 od autorów z Blockbench Workshop, w tym 7 mobów (creeper, zombie, szkielet, enderman, żelazny golem, blaze, bałwan), z animacjami i ruchomymi detalami: peleryny, ogony, szczęki, skrzydła.
- ✨ **Świecące części**: oczy, wizjery i płomienie mają pełną jasność także w nocy.
- 🎬 **Animacje z Blockbench** (`idle`, `walk`, `run`, `sneak`, `attack`, `jump`, `hurt`, `death`, `swim`, `fly`, `sit` i dowolne zapętlone, np. ogon czy skrzydła), z wyrażeniami Molang.
- 💃 **Emotki**: `/models emote <nazwa>` odtwarza gest lub taniec wybranego modelu, a ruch go przerywa.
- 🖼️ **Własne GUI menu** z paczki zasobów, jak na dużych serwerach: własne tło okna, karty, przyciski z ikonami, napisy w dowolnym miejscu, ramka zaznaczenia i własny styl dymków podpowiedzi. Gracze bez paczki widzą klasyczne menu ze skrzyni.
- 🌐 **Panel WWW** do wgrywania skórek i modeli prosto z przeglądarki, z jednorazowym linkiem z gry.
- 📦 **Paczka zasobów generowana automatycznie** i wysyłana graczom przez wbudowany serwer HTTP.
- 📁 **Folder `import/`** na modele i skórki serwerowe dostępne dla wszystkich graczy.
- ⚡ **Oszczędne pakiety**: aktualizacje tylko przy zmianie, ograniczony zasięg widoczności i pomijanie kopii, których nikt nie widzi.

## Galeria

Wbudowane modele 3D i skórki dostępne od razu po instalacji:

> Zrzuty ekranu zrobione z paczką zasobów [Faithful 64x](https://faithfulpack.net/) i shaderami
> [Complementary Reimagined](https://www.complementary.dev/) (Iris + Sodium). Plugin nie wymaga żadnych modów —
> modele działają tak samo na zwykłym kliencie, z shaderami i z dowolną paczką tekstur.

| Model | Detale i animacje |
|---|---|
| **Rycerz** | zbroja płytowa ze złotymi lamówkami, kolczuga, przyłbica, tabard z herbem, falująca peleryna i pióropusz |
| **Smok** | rogi, kryza, kolce na grzbiecie, otwierana szczęka, świecące oczy, dwuczłonowe skrzydła z błoną i czteroczłonowy ogon |
| **Robot bojowy** | zaokrąglony pancerz, świecący rdzeń i wizjer z ruchomym skanerem, antena, blaster w lewej ręce, płomienie z plecaka przy lataniu |
| **Kot Łasuch** | pręgi, pyszczek z wąsami, ruchome uszy, dzwoneczek na obroży, świecące oczy z pionowymi źrenicami i mruganiem, ogon z czterech członów |
| **Kosmonauta** | hełm ze złotym wizjerem, panel z przyciskami, butle tlenowe, świecące lampki i migająca antenka |
| **Cień** | ninja z kataną na plecach, powiewającą opaską, naramiennikiem, sakiewką z shurikenem i świecącymi oczami |

<img src="docs/images/gallery.png" alt="Galeria wbudowanych modeli i skórek" width="100%">

### Moby

Siedem modeli inspirowanych mobami z Minecrafta, z własnymi teksturami pixel-art i animacjami
(spoczynek, chód, atak, kucanie i zapętlone ruchy):

<img src="docs/images/mobs.png" alt="Modele mobów: creeper, zombie, szkielet, enderman, żelazny golem, blaze, bałwan" width="100%">

<img src="docs/images/mob_anims.png" alt="Animacje mobów w grze" width="100%">

| Model | Animacje |
|---|---|
| **Creeper** | wgłębiona twarz, palce u nóżek, cztery nogi chodzą na krzyż; przy ataku nadyma się, drży i sypie świecącymi iskrami |
| **Zombie** | podarta koszula i spodnie, ruchoma szczęka z zębami, wystająca kość, jeden but; ręce wyciągnięte, chwiejny chód |
| **Szkielet** | żebra z osobnych kości, kręgosłup, miednica, kołczan ze strzałami; klekocze żuchwą i rozgląda się na boki |
| **Enderman** | wysoki, smukły, członowane kończyny z palcami, świecące oczy i wirujące cząstki; w gniewie otwiera paszczę i drży |
| **Żelazny golem** | nitowany pancerz, pnącza i liście, krzaczaste brwi, nos; ciężki krok i cios obiema rękami z góry |
| **Blaze** | gniewna twarz z płonącymi ustami, korona płomieni, dymny rdzeń z żarem w szczelinach, trzy wirujące pierścienie prętów z rozżarzonymi końcami, iskry i dym; przy ataku miota kulą ognia |
| **Bałwan** | kule śniegu, dynia z rzeźbioną twarzą, w której pali się światło, szalik z frędzlami, patykowate ręce trzymają przedmioty |

Modele są opisane w [`tools/models3d.py`](tools/models3d.py) (narzędzia: [`tools/mm3d.py`](tools/mm3d.py) — materiały z cieniowaniem,
pakowanie tekstur, podgląd) i generowane skryptem [`tools/generate_assets.py`](tools/generate_assets.py), a ich pliki
`model.json` (w `src/main/resources/builtin/models/`) są też gotowym przykładem animacji z keyframe'ami i Molangiem.

### Modele z Blockbench Workshop

Sześć modeli innych autorów, przeniesionych do pluginu z dopasowaną zbroją, chwytem przedmiotów i pełnym zestawem animacji
(spoczynek, chód, bieg, kucanie, skok, ataki, obrażenia, śmierć, siedzenie, lot, gest w bezczynności):

<img src="docs/images/workshop.png" alt="Modele z Blockbench Workshop: postawa, chód, emotka, zbroja i miecz" width="100%">

| Model | Autor | Detale | Emotki |
|---|---|---|---|
| **Morghul, Bestia Otchłani** (`morghul`) | [nyxaris](https://blockbenchworkshop.com/model/nyxaris/morghul-bestia-otchlani) | łapa-młot i szpony, świecące kryształy, ogon z czterech członów | `promien`, `ryk`, `szal` |
| **Redstone Golem** (`redstone_golem`) | [polyjo](https://blockbenchworkshop.com/model/polyjo/redstone-golem-minecraft-dungeons) | świecące żyły redstone; ginąc, rozsypuje się na bloki | `rozsypka`, `bicie_w_piers`, `taniec` |
| **Runestone Warden** (`runestone`) | [yair](https://blockbenchworkshop.com/model/yair/runestone-warden-golem) | świecące runy i rdzeń, kiwające się pnącza | `moc`, `straznik`, `taniec` |
| **Hatsune Miku** (`miku`) | [tluaring](https://blockbenchworkshop.com/model/tluaring/hatsune-miku-retry-now) | falujące kucyki i wstążki, mruganie, trzy różne ataki | `taniec`, `spiew`, `por`, `machanie`, `serce`, `piruet` |
| **Frostmaw Yeti** (`yeti`) | [yair](https://blockbenchworkshop.com/model/yair/frostmaw-yeti-alpha) | chodzi na kłykciach, ruchoma szczęka, kryształy lodu | `ryk`, `siad`, `taniec` |
| **Święty Mikołaj** (`santa`) | [nyxaris](https://blockbenchworkshop.com/model/nyxaris/santa) | worek na plecach, trzęsący się brzuch, broda i czapka | `machanie`, `smiech`, `taniec`, `rzut_prezentem`, `prezent`, `drzemka`, `brawa`, `radosc`, `uklon`, `dreszcze` |

Modele są na licencji [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Autorzy, źródła i lista zmian: [`LICENCJE-MODELI.md`](LICENCJE-MODELI.md).
Hatsune Miku i Redstone Golem przedstawiają postacie firm Crypton Future Media i Mojang; licencja autora modelu nie obejmuje praw do samych postaci.

Pliki `.bbmodel` przerabia na format pluginu [`tools/workshop_models.py`](tools/workshop_models.py) (biblioteka: [`tools/workshop.py`](tools/workshop.py), podgląd bez gry: [`tools/workshop_preview.py`](tools/workshop_preview.py)).

Menu `/models` w grze i panel do wgrywania własnych plików:

<table>
<tr>
<td align="center" width="58%"><img src="docs/images/menu.png" alt="Własne GUI menu /models" width="100%"><br><sub>Własne GUI menu: wybór wyglądu i lista modeli z podpowiedzią</sub></td>
<td align="center"><img src="docs/images/panel.png" alt="Panel WWW do wgrywania" width="100%"><br><sub>Panel WWW (link z komendy <code>/models upload</code>)</sub></td>
</tr>
</table>

Menu nie potrzebuje modów. Tło, przyciski i napisy to znaki specjalnej czcionki z paczki zasobów, wpisane w tytuł okna
skrzyni i przesunięte znakami odstępu (ta sama technika co na serwerach typu Hypixel). Plugin składa tytuł na bieżąco,
więc ramka wybranego modelu, numer strony i nazwy aktualnego wyglądu zawsze się zgadzają. Gracz bez paczki zasobów
(albo przy `menu.custom-gui: false`) dostaje klasyczne menu ze skrzyni i szyb z tymi samymi funkcjami.
Tekstury GUI generuje [`tools/gui_assets.py`](tools/gui_assets.py).

## Jak to wygląda w grze

### Pozy

Model przyjmuje te same pozy co zwykła postać gracza:

<img src="docs/images/poses.png" alt="Pozy modelu: kucanie, pływanie, elytra, wózek, sen, łuk, kusza, jedzenie, picie, tarcza" width="100%">

### Zamach ręki

Zamach działa przy prawdziwych akcjach w grze, także przy stawianiu bloków i użyciu przedmiotu, które w Minecrafcie 26.x nie wywołują żadnego zdarzenia Bukkit:

<img src="docs/images/swing.png" alt="Sekwencja zamachu przy kopaniu i stawianiu bloku" width="80%">

### Przedmiot w dłoni

Inni gracze widzą przedmiot dokładnie w dłoni modelu, w punkcie chwytu z Blockbench. Właściciel w widoku F5 widzi przedmiot rysowany przez swoją grę przy dłoni zwykłej postaci, dlatego w jego widoku ręka z przedmiotem przesuwa się w to miejsce (dotyczy tylko modeli z rękami w nietypowym miejscu):

<img src="docs/images/held_items.png" alt="Przedmiot w dłoni modelu z szerokimi rękami" width="80%">

### Nick nad głową

<img src="docs/images/nametags.png" alt="Nick z drużyną, przy kucaniu i za ścianą" width="100%">

### Animacje z Blockbench

Przykładowy model [`examples/Postac_animacje.bbmodel`](examples/Postac_animacje.bbmodel) — każda animacja rusza inną część postaci:

<img src="docs/images/animations.png" alt="Animacje idle, walk, sneak, attack, swim, fly, sit" width="100%">

## Instalacja

1. Potrzebujesz serwera **Paper 26.4** (lub nowszego z tej linii) i **Javy 25**.
2. Wrzuć `McModels.jar` do folderu `plugins/` i uruchom serwer.
3. Otwórz port HTTP pluginu (domyślnie **8123**). Przez niego gracze pobierają paczkę zasobów i otwierają panel wgrywania.
4. Przy grze przez internet ustaw w `config.yml` publiczny adres w `web.public-url`, np. `https://modele.twoj-serwer.pl`.
5. Gracze dostają paczkę zasobów automatycznie po wejściu. Kto ją odrzuci, widzi zwykłe postacie.

## Komendy i uprawnienia

Komenda główna: `/models` (aliasy: `/model`, `/modele`, `/mcmodels`, `/mm`).

| Komenda | Opis | Uprawnienie |
|---|---|---|
| `/models` | Otwiera menu wyboru wyglądu | `mcmodels.use` |
| `/models list` | Lista dostępnych modeli i skórek | `mcmodels.use` |
| `/models use <id>` | Zakłada model lub skórkę | `mcmodels.use` |
| `/models emote [nazwa]` | Odtwarza emotkę założonego modelu, bez nazwy pokazuje listę | `mcmodels.use` |
| `/models off` | Wraca do zwykłej postaci | `mcmodels.use` |
| `/models upload` | Wysyła link do panelu wgrywania | `mcmodels.upload` |
| `/models info` | Stan pluginu: liczba modeli, aktywne modele, aktualizacje encji na sekundę, czas pracy na tick, odzyskane encje, serwer HTTP | — |
| `/models reload` | Przeładowuje konfigurację i katalog | `mcmodels.reload` |
| `/models import [scan]` | Raport importu / ponowne wczytanie folderu `import/` | `mcmodels.admin` |
| `/models set <gracz> <id\|none>` | Ustawia wygląd innemu graczowi | `mcmodels.admin` |
| `/models share <id>` / `unshare <id>` | Udostępnia model gracza wszystkim / cofa udostępnienie | `mcmodels.admin` |
| `/models delete <id>` | Usuwa model lub skórkę | `mcmodels.admin` |
| `/models reset <gracz>` | Zdejmuje wygląd graczowi | `mcmodels.admin` |

| Uprawnienie | Domyślnie | Opis |
|---|---|---|
| `mcmodels.use` | wszyscy | Menu i wybór wyglądu |
| `mcmodels.upload` | wszyscy | Wgrywanie własnych skórek i modeli |
| `mcmodels.reload` | OP | Przeładowanie konfiguracji |
| `mcmodels.admin` | OP | Zarządzanie modelami i folderem `import/` |

## Konfiguracja

Najważniejsze opcje `plugins/McModels/config.yml` (brakujące klucze dopisują się same po aktualizacji pluginu):

| Klucz | Domyślnie | Opis |
|---|---|---|
| `web.port` | `8123` | Port serwera HTTP (paczka zasobów i panel WWW) |
| `web.public-url` | puste | Publiczny adres panelu; puste = wykrycie adresu LAN |
| `web.max-upload-mb` | `12` | Maksymalny rozmiar wgrywanego pliku |
| `uploads.max-models-per-player` | `8` | Limit własnych modeli 3D gracza |
| `uploads.max-skins-per-player` | `12` | Limit własnych skórek gracza |
| `uploads.token-minutes` | `30` | Ważność linku do panelu |
| `player-model.scale` | `1.0` | Skala modeli w grze |
| `player-model.update-range` | `64` | Zasięg (w blokach), z jakiego inni widzą model |
| `player-model.send-pack-on-join` | `true` | Wysyłanie paczki zasobów po wejściu |
| `player-model.force-resource-pack` | `false` | Wymuszenie paczki zasobów |
| `player-model.nametags` | `true` | Nick nad głową modelu |
| `player-model.held-items` | `true` | Przedmioty w dłoniach modelu |
| `player-model.armor` | `true` | Noszona zbroja rysowana na modelu |
| `player-model.idle-sway` | `false` | Kołysanie rąk w spoczynku (bardziej „żywy” wygląd kosztem ok. 40 aktualizacji/s na stojący model) |
| `player-model.loose-parts` | `true` | Ogony, włosy, peleryny i szaliki reagują na ruch |
| `player-model.precise-hitboxes` | `true` | Ciosy i pociski trafiają w cały widoczny model; `false` = tylko w zwykłą postać |
| `player-model.camera-distance` | `true` | Dalsza kamera F5 przy dużych modelach |
| `menu.custom-gui` | `true` | Własne GUI menu z paczki zasobów (gracze bez paczki zawsze widzą klasyczne menu) |

## Własne modele z Blockbench

Modele można dodać na dwa sposoby:

- **Gracz** — przez panel WWW (`/models upload`). Model trafia do jego prywatnej listy; admin może go udostępnić wszystkim.
- **Serwer** — wrzuć plik `.bbmodel` (lub skórkę `.png` 64×64, `_slim.png` = budowa slim) do `plugins/McModels/import/` i wpisz `/models import scan`. Instrukcja jest też w `import/README.txt`.

### Przygotowanie modelu

- Pliki z Blockbench 4.x i 5.x.
- Format projektu: **Bedrock Entity**, **Modded Entity**, **Generic Model** lub **Java Block/Item**.
- Tekstury **osadzone w pliku** (PNG), maks. 512×512 px, do 8 tekstur.
- Postać patrzy w stronę **-Z**, stopy na wysokości **Y = 0**, ok. **32 px** wzrostu = wzrost gracza (1,8 bloku).
- Limity: 64 części, 400 kostek, plik do 12 MB.

### Nazwy grup (kości)

| Grupa | Po polsku | Zachowanie |
|---|---|---|
| `head` | `glowa` | Obraca się razem z głową gracza |
| `body` | `tulow`, `korpus` | Tułów, pochyla się przy kucaniu |
| `right_arm`, `left_arm` | `prawa_reka`, `lewa_reka` | Chód, zamach, łuk, jedzenie, tarcza… |
| `right_leg`, `left_leg` | `prawa_noga`, `lewa_noga` | Chód, siedzenie |
| `item_right`, `item_left` | `przedmiot_prawy`, `przedmiot_lewy` | Punkt chwytu przedmiotu (pusta grupa lub lokator w grupie ręki); bez niej przedmiot trafia na koniec ręki |

Pozostałe grupy podążają za rodzicem. Punkt obrotu (pivot) grupy to staw: bark, biodro, szyja.

Grupa, której nazwa zawiera `glow` (albo `swiec`, np. `oczy_glow`, `swiecace_oczy`), świeci: rysuje się w pełnej jasności także w nocy i w jaskini. Tak działają oczy smoka i endermana, wizjer robota czy płomienie blaze'a. Świecą też kostki z teksturą ustawioną w Blockbench na `emissive`.

Grupa z `ogon`/`tail`, `wlosy`/`hair`, `peleryna`/`cape`, `szalik`/`scarf`, `wstazka`/`ribbon` itp. w nazwie kołysze się sama przy ruchu. W pliku `model.json` siłę ustawia pole części `"sway"` (0 = wyłączone, 1 = zwykle, najwyżej 3).

### Animacje

Zakładka **Animate** w Blockbench: kanały `rotation`, `position`, `scale`, interpolacja `linear`, `catmullrom`, `step`, wartości liczbowe albo wyrażenia Molang (np. `math.sin(query.anim_time * 180) * 30`). Liczy się część nazwy po ostatniej kropce, np. `animation.smok.walk` → `walk`.

| Nazwa | Po polsku | Kiedy gra |
|---|---|---|
| `idle` | `spoczynek` | Gdy gracz stoi |
| `walk` | `chod` | Podczas chodzenia (tempo zależy od prędkości) |
| `run` | `bieg` | Podczas sprintu |
| `sneak` | `kucanie` | Podczas kucania |
| `sneak_walk` | `skradanie_chod` | Podczas chodzenia w kucki |
| `attack` | `atak` | Po uderzeniu (jednorazowo); `attack_1`, `attack_2`… to warianty |
| `jump` | `skok` | Przy skoku |
| `hurt` | `obrazenia` | Po otrzymaniu obrażeń |
| `death` | `smierc` | Po śmierci |
| `fidget` | `gest` | Co kilkanaście sekund, gdy gracz stoi |
| `emote_<nazwa>` | `emotka_<nazwa>` | Po komendzie `/models emote <nazwa>` |
| `swim` | `plywanie` | Podczas pływania |
| `fly` | `lot` | Podczas lotu na elytrze i w trybie kreatywnym |
| `sit` | `siedzenie` | W pojeździe |
| *dowolna z pętlą* | | Gra stale, np. ogon czy skrzydła |
| *dowolna jednorazowa* | | Emotka o tej nazwie |

Animacje nakładają się na animacje wbudowane. Jeśli animacja `walk`, `sneak`, `swim` itd. rusza głową, tułowiem, ręką lub nogą, wbudowany ruch tej części jest w tej sytuacji wyłączany.

## Wydajność

- Wszystkie części modelu jadą na jednej niewidocznej encji, więc przejście gracza to jeden pakiet ruchu, a części nie rozjeżdżają się przy opóźnieniach.
- Encje są aktualizowane **tylko przy zmianie**. Stojący model nie wysyła żadnych pakietów (przy `idle-sway: false`).
- Drobne, powolne zmiany są zbierane i wysyłane co 4 ticki z płynną interpolacją po stronie klienta.
- Inni gracze widzą model i dostają jego aktualizacje tylko w zasięgu `update-range`. Dalej widzą zwykłą postać.
- Kopie części, których nikt nie widzi, nie dostają pakietów.
- `/models info` pokazuje bieżącą liczbę aktualizacji encji na sekundę i średni czas pracy pluginu na tick.

## Budowanie

Wymagane: **JDK 25** i **Gradle 9.x**.

```bash
gradle build
```

Gotowy plik: `build/libs/McModels.jar`.

## Ograniczenia

- Na modelu nie widać ozdób zbroi (armor trims). Model z własnymi skrzydłami (smok) lata na nich zamiast na elytrze.
- W pierwszej osobie nie widać pustej ręki (gra nie rysuje jej niewidzialnej postaci); przedmioty w dłoni widać normalnie.
- Gracz musi przyjąć paczkę zasobów, żeby widzieć modele 3D.
- W widoku F5 właściciela przedmiot w dłoni rysuje jego własna gra; plugin dopasowuje do niego rękę modelu (patrz [Przedmiot w dłoni](#przedmiot-w-dłoni)). Tak samo dynia lub głowa moba stoi wtedy na wysokości głowy zwykłej postaci.
- Z shaderami (Iris, OptiFine) gra nie używa shadera z paczki pluginu, który chowa własny model gracza w widoku pierwszoosobowym. Model działa normalnie dla innych graczy i w F5, ale w pierwszej osobie kamera może zahaczać o wnętrze głowy modelu.
- Plugin korzysta z części wewnętrznego kodu serwera (przez refleksję) do ukrywania zwykłego ciała gracza i wykrywania zamachu po stronie serwera. Jeśli przyszła wersja Paper to zmieni, plugin zapisze ostrzeżenie w logu i będzie działał dalej bez tych funkcji.
