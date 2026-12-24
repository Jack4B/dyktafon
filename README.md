# Dyktafon

Dyktafon na Androida w dwóch stylach do wyboru: wieża hi-fi z kaseciakiem albo „Jedna linia”, jasna lub ciemna. Transkrypcja i streszczenia działają w telefonie, bez chmury, i **nigdy nie ruszają same**: robisz je od ręki albo planujesz na noc, gdy telefon się ładuje.

![Biblioteka, kaseta, nagrywanie i plan](docs/ekrany.png)

![Styl „Jedna linia”](docs/jedna-linia.png)

Zbudowany pod Realme GT 7T (Dimensity 8400-Max, Mali-G720, 120 Hz). Działa na każdym 64-bitowym telefonie z Androidem 12 lub nowszym.

## Co robi

- **Nagrywa mało miejsca.** Opus od razu w trakcie nagrywania: ok. 11 MB na godzinę, z możliwością 7 lub 22 MB. Opcjonalnie pomija ciszę. Plik zapisuje się na bieżąco, więc awaria zabiera najwyżej ostatnią sekundę.
- **Porządkuje.** Pudełko to przedmiot, projekt albo obszar. Kaseta to temat. Na kasecie leży dowolnie wiele nagrań. Można je zaznaczać, przenosić, wyszukiwać i cofać usunięcie.
- **Obsługuje gesty.** Nagranie w lewo usuwa, w prawo przenosi; obie akcje zmienisz w ustawieniach. Kasetę w lewo usuwasz, w prawo przekładasz. Przeciągnięcie po fali przewija.
- **Zna stałe terminy.** Zajęcia, wykłady i spotkania co tydzień lub co dwa tygodnie. W ich czasie podpowiada właściwe pudełko i nazywa nagranie. Nagrywanie włączasz własnoręcznie.
- **Transkrybuje, kiedy chcesz.** „Teraz” albo „w nocy”: w wybranych godzinach, na ładowarce, z przerwą, gdy telefon się grzeje. Przerwana praca rusza od miejsca, w którym stanęła.
- **Tekst zsynchronizowany z dźwiękiem.** Dotknięcie słowa odtwarza od niego, przytrzymanie akapitu pozwala go poprawić.
- **Poprawia dźwięk.** Model ścisza szum w tle o 9 dB, a korektor wycina dudnienie, podbija mowę i wyrównuje głośność. Gotowe ustawienia albo pięć suwaków, zmiany słychać od razu. Oryginał zostaje i to z niego powstaje transkrypcja.
- **Streszcza.** Temat, kilka zdań i lista zadań. Model zajmuje 2,5 GB i pobiera się osobno, tylko jeśli chcesz.
- **Wczytuje z innych aplikacji.** Wskazujesz folder innego dyktafonu, a nagrania od razu trafiają na kasetę, z właściwą datą i bez powtórek. Na małe pliki zamieniają się potem w tle. Oryginały zostają na miejscu.
- **Nie zamyka danych.** Kopia całej biblioteki w ZIP-ie, eksport dźwięku i tekstu, import plików audio oraz archiwów oryginalnego Diktafonu.

## Technika

| Obszar | Rozwiązanie |
| --- | --- |
| Interfejs | Kotlin, Jetpack Compose, Navigation 3 |
| Dźwięk | AudioRecord, MediaCodec Opus, własny zapis Ogg, Media3 |
| Transkrypcja | sherpa-onnx, Parakeet TDT 0.6b dostrojony do polskiego (int8, przepis w `model`), Silero VAD, na procesorze |
| Odszumianie | sherpa-onnx, DPDFNet-2 48 kHz, w aplikacji (10 MB) |
| Streszczenia | LiteRT-LM, Gemma 4 E2B, na GPU lub procesorze |
| Dane | Room, DataStore, WorkManager |

Przy pierwszym streszczeniu aplikacja porównuje GPU z procesorem i sprawdza, czy GPU nie przekłamuje liczb. Wygrywa szybszy, który liczy poprawnie. NPU MediaTeka nie jest używane, bo nie ma dla tego układu gotowej wersji żadnego z tych modeli.

## Budowanie

Potrzebne są JDK 21 i Android SDK 37.2.

```
./gradlew :app:testDebugUnitTest   # testy i zrzuty ekranów w app/build/outputs/roborazzi
./gradlew :app:assembleRelease     # APK
```

Bez zmiennych `KEYSTORE_FILE`, `KEYSTORE_PASSWORD` i `KEY_ALIAS` APK podpisuje się kluczem debug. GitHub Actions czyta klucz z sekretów `KEYSTORE_BASE64` i `KEYSTORE_PASSWORD`, a tag `v…` tworzy wydanie.

Testy z telefonu lub emulatora: `./gradlew :app:connectedDebugAndroidTest` (w emulatorze dodaj `-Pabi=x86_64`).

## Podziękowania

Pomysł pochodzi z [Diktafonu](https://github.com/jaromiru/diktafon) Jaromíra Janischa (MIT). Kod tej wersji powstał od nowa. Licencje modeli, bibliotek i fontów są w katalogu `licenses`.
