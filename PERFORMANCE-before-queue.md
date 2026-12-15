# Feedback Agent – pomiary 15.12.2026

Docker Desktop, Linux x64, obraz feedback-agent:manual bb6b0c18947b. Jeden kontener aplikacji, JDK 25, bez swapu, /tmp w RAM do 768 MiB. Generator, symulator Jira i symulator modelu działały poza limitem aplikacji. Każda seria obejmuje 30 jednoczesnych startów, kolejne tury zaczynają się sekundę po ostatniej odpowiedzi grupy. Treść syntetyczna. Lokalne serie używały prawdziwego SDK z krótką stałą odpowiedzią testową. W próbie Luna użyto OpenAI. Wszystkie próby z lokalną Jira, bez firmowego proxy i routera OpenShift.

| Model | CPU / GiB | Serie × tury | Przyjęte / planowane | Odpowiedzi | P50 / P95 odpowiedzi (s) | P95 pierwszej tury (s) | Szczyt MiB | Zapisy od razu / po obserwacji |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| gpt-5.6-luna | 2 / 3 | 1 × 3 | 30/30 | 90 | 2,635 / 4,829 | 5,097 | 860 | 30 / 30 |
| symulator | 2 / 3 | 3 × 8 | 90/90 | 720 | 0,094 / 0,990 | 1,859 | 925 | 89 / brak dalszej obserwacji |
| symulator | 2 / 3 | 8 × 8 | 237/240 | 1896 | 0,092 / 0,811 | 1,870 | 799 | 234 / 237 |
| symulator | 1 / 2 | 3 × 8 | 90/90 | 720 | 0,291 / 1,767 | 4,095 | 677 | 88 / 90 |

Czas do zdarzenia SSE answer, od wysłania żądania, bez końcowego zapisu. Percentyle nearest rank. Szczyt pamięci według cgroup v1 memory.max_usage_in_bytes, łącznie z pamięcią plikową. Dla Luny pierwszy fragment P95 4,787 s, kolejne tury P95 2,924 s, najdłuższa odpowiedź 5,168 s. Osobny zapis po trzech turach P95 0,373 s. Czas 14,985 s z przerwami. CPU 11,15 CPU-s, średnio ok. 0,74 rdzenia, chwilowo ok. 2 rdzeni. Limit CPU wymusił throttling w 26 ze 149 okresów pomiaru. Nie odnotowano błędów alokacji pamięci.

W każdym teście sprawdzano także odmowę 31. sesji. Te celowe żądania 429 wyłączono z tabeli. Dłuższy test miał dodatkowo trzy odmowy w ramach planowanych 240 startów. Trzy ResourceAccessException przy zapisie do symulatora pozostawiły zajęte miejsca do czasu automatycznego retry. Po 32 s dodatkowej obserwacji potwierdzono 237 unikalnych załączników. Pierwszej próby 3 × 8 przy 2 CPU nie przedłużono po błędzie, więc los jednego zapisu nie został potwierdzony.

## Wniosek

Pozostawić limit 2 vCPU. 2 GiB to rozsądny budżet do pilotażu, 3 GiB daje dodatkowy margines na dłuższe wypowiedzi i środowisko korporacyjne. Przy 1 vCPU wydłużył się czas pierwszej tury. Nie zmieniano manifestu. Pomiar nie obejmuje wielogodzinnej pracy, ekstremalnie długich treści, rzeczywistej Jiry ani 30 jednoczesnych wywiadów po 8 tur z płatnym modelem. Przed szerszym wdrożeniem sprawdzić zapis w firmowej Jira i rozważyć osobną ograniczoną kolejkę zaszyfrowanych pakietów.

## Powtórzenie

Wymagany Docker z cgroup v1, PowerShell 7, obraz feedback-agent:manual oraz publiczny certyfikat testowy target/test.crt. Polecenia z katalogu projektu. Test -Live korzysta z klucza OpenAI w pliku openai_token.txt użytkownika i nalicza opłaty. Wyniki w target/perf-* są nadpisywane przez powtórzenie tej samej konfiguracji.

~~~powershell
mvn package
docker build -t feedback-agent:manual .
./tests/performance.ps1 -Series 3
./tests/performance.ps1 -Series 8
./tests/performance.ps1 -Series 3 -Cpu 1 -RamGiB 2
./tests/performance.ps1 -Live
~~~
