# Feedback Agent – testy po wydzieleniu kolejki, 15.12.2026

Jeden kontener kolektora, Docker Desktop Linux x64, JDK 25, obraz feedback-agent:queue 4fd084a5737b.
Limit z openshift.yaml wynosi 2 vCPU i 2 GiB. Requests pozostały na poziomie 500m i 1536 MiB.
Kontenery testowe pracowały bez swapu, /tmp miało limit 768 MiB w RAM. Generator i symulator
Jiry działały poza limitem kolektora. To pomiary lokalne. Inne kontenery i zadania hosta
mogły wpływać na opóźnienia. Nie testowano klastra ani firmowej Jiry.

## Wyniki

| Scenariusz | Przyjęte / planowane | Odpowiedzi | P50 / P95 (s) | Szczyt MiB | Od razu / ostatecznie |
| --- | --- | --- | --- | --- | --- |
| Luna, 30 × 3 tury | 30/30 | 90 | 2,859 / 4,819 | 706 | 29 / 30 |
| Symulator, 8 serii × 30 × 8 tur | 240/240 | 1920 | 0,103 / 0,799 | 746 | 218 / 240 |
| Wymuszone HTTP 503 z Jiry, 2 serie × 30 × 8 tur | 60/60 | 480 | 0,352 / 3,653 | 748 | 0 / 60 |
| Symulator, 3 serie × 30 × 8 tur, 2 vCPU | 90/90 | 720 | 0,308 / 2,548 | 760 | 89 / 90 |
| Symulator, 3 serie × 30 × 8 tur, 1 vCPU | 90/90 | 720 | 0,764 / 5,054 | 723 | 87 / 90 |

Przy limicie 2 vCPU i 2 GiB żadna próba nie osiągnęła limitu RAM. W próbie z OpenAI
średnie zużycie w fazie rozmów wyniosło ok. 0,69 vCPU (próbki co 250 ms).
Wariant 1 vCPU uruchomiono ponownie po zastąpieniu stałej przerwy 9 s sprawdzeniem gotowości.
Wszystkie liczby z tabeli dotyczą testów z gotową aplikacją. Różnice czasów między seriami
pokazują zmienność na współdzielonym komputerze, więc porównanie CPU ma charakter orientacyjny.
[Poprzednie pomiary](PERFORMANCE-before-queue.md) dotyczą wcześniejszego obrazu.

Odpowiedź mierzono od wysłania żądania do zdarzenia SSE answer. Percentyle liczone metodą nearest rank.
W każdej serii użyto 30 równoczesnych startów i sekundowej przerwy po zakończeniu tury całej grupy.
Przy symulacji sprawdzano osobno 31. start (HTTP 429). Te dodatkowe żądania wyłączono z liczby planowanych rozmów.
Szczyt obejmuje cały czas życia kontenera do końca pomiaru według cgroup v1 memory.max_usage_in_bytes.
Kolumna zapisów porównuje potwierdzenia przy zakończeniu wywiadu z liczbą unikalnych załączników po ponowieniach.

W długiej próbie przed zmianą przyjęto 237/240 rozmów. Po zmianie przyjęto 240/240.
Symulator nadal generował sporadyczne błędy transportowe (ResourceAccessException).
22 opinie wymagały ponowienia, 231 z 240 było już w Jira w chwili zakończenia ostatniej serii.
Podczas wymuszonej awarii wszystkie 60 opinii trafiło do kolejki. Po przywróceniu zapisu
jeden załącznik wymagał dodatkowego ponowienia, całość potwierdzono po ok. 60 s.
Wynik nie gwarantuje braku duplikatów po utracie odpowiedzi z prawdziwej Jiry.

## Koszt OpenAI

30 syntetycznych rozmów, po trzy odpowiedzi GPT-5.6 Luna. P95 pierwszego fragmentu 4,754 s.
Łącznie 90 zdarzeń response.completed. 39 018 tokenów wejścia, 0 odczytów i zapisów cache,
7087 tokenów wyjścia łącznie z rozumowaniem. Koszt według [cennika OpenAI](https://developers.openai.com/api/docs/models/gpt-5.6-luna)
wynosi (39 018 × 0,20 + 7087 × 1,20) / 1 000 000 = 0,016308 USD.
Średnio 0,0005436 USD za rozmowę. Przy [kursie NBP 4,15 PLN/USD z 14.12.2026](https://api.nbp.pl/api/exchangerates/rates/a/usd/2026-12-14/?format=json)
oznacza to 0,002256 zł za wywiad i ok. 2,26 zł za tysiąc podobnych wywiadów.
Kwoty obejmują tylko tokeny modelu według stawek standardowych. Dłuższy kontekst i większa liczba tur zmienią koszt.

## Powtórzenie

Wymagany Docker z cgroup v1, PowerShell 7, JAR i testowy certyfikat w target/test.crt.
Test -Live wykorzystuje płatne API i plik openai_token.txt z katalogu domowego.
Lokalny pośrednik wysyła żądania do api.openai.com i zapisuje tylko liczniki usage oraz pomiary.
Wyniki trafiają do target/perf-queue-* i są nadpisywane przez powtórzenie tej samej konfiguracji.

~~~powershell
mvn package
docker build -t feedback-agent:queue .
./tests/performance.ps1 -Series 8
./tests/performance.ps1 -Outage
./tests/performance.ps1 -Series 3
./tests/performance.ps1 -Cpu 1
./tests/performance.ps1 -Live
./tests/cost.ps1 -UsdPln 4.15
~~~

