# Feedback Agent

Echo zbiera opinie o narzędziu podczas krótkiej rozmowy z asystentem AI. Poniższe zrzuty pokazują przykładową ankietę dla fikcyjnego systemu CRM Demo.

## Jak wygląda ankieta?

### 1. Ocena narzędzia

Użytkownik wybiera ocenę od 1 do 5. Jedno kliknięcie rozpoczyna rozmowę.

![Ekran oceny CRM Demo z pięcioma ikonami od „Bardzo źle” do „Świetnie”](docs/screenshots/rating.jpg)

### 2. Rozmowa z Echo

Po ocenie 4/5 użytkownik wspomina o braku zapisanych filtrów. Echo dopytuje, jak użytkownik korzystałby z tej funkcji.

![Rozmowa o wyszukiwaniu kontaktów i zapisywaniu filtrów w CRM Demo](docs/screenshots/conversation.jpg)

## Budowanie aplikacji

Jeden JAR dla Linux x64 i Windows x64. Spring Boot 4.2, Angular 22, Microsoft Copilot SDK 2.0.13.
Budowanie wymaga Maven 3.9, JDK 21 lub 25 oraz Node 24 z npm. Obraz działa na JDK 25.

```powershell
mvn clean package
docker build -t feedback-agent:poc .
```

Wynik znajduje się w `target/feedback-agent.jar`. Każde uruchomienie wymaga dokładnie jednego profilu.

## Klucze administratora

Wykonaj raz poza repozytorium w chronionym katalogu. Zachowaj kopię magazynu i hasła.
Nie używaj testowego magazynu z target. Nie umieszczaj pliku p12 ani hasła na klastrze.

```powershell
keytool -genkeypair -alias feedback -keyalg RSA -keysize 3072 -storetype PKCS12 -keystore feedback.p12 -validity 3650 -dname CN=Feedback
keytool -exportcert -alias feedback -keystore feedback.p12 -file public.crt
```

## Zbieranie opinii

Przygotuj jedno zgłoszenie Jira. Integracja zakłada REST v2, Bearer PAT i dodawanie załączników.
Skonfiguruj poświadczenia przez menedżer sekretów. Użyj osobnego konta do odczytu.
Konto kolektora musi odczytywać pola tego samego zgłoszenia, na które wysyła wyniki.
Ogranicz możliwość edycji instrukcji do osób zarządzających badaniem. Konfiguracja w application.yml
ma odpowiedniki w application.properties i zmiennych środowiska.

| Spring property | Zmienna | Domyślnie |
| --- | --- | --- |
| feedback.max-responses | FEEDBACK_MAX_RESPONSES | 8 |
| feedback.jira.system-name-field | JIRA_SYSTEM_NAME_FIELD | summary |
| feedback.jira.system-message-field | JIRA_SYSTEM_MESSAGE_FIELD | description |
| feedback.jira.initial-prompt-field | JIRA_INITIAL_PROMPT_FIELD | customfield_10001 |

Wskaż trzy różne identyfikatory pól REST, np. customfield_10234. Numer 10001 jest przykładowy.
Obsługiwane są wartości tekstowe i dokumenty ADF z akapitami. Brak lub puste pole blokuje start (HTTP 502).
Na otwarcie strony serwer pobiera dane podglądu. Przy ocenie 1–5 czyta ponownie wszystkie trzy
pola jednym żądaniem i zachowuje ustawienia na czas wywiadu. Zmiana nazwy pomiędzy wyświetleniem
a oceną wymaga odświeżenia strony. Frontend otrzymuje nazwę i limit. Instrukcje pozostają po stronie serwera.

Przykład treści w Jira dla fikcyjnego systemu CRM Demo

- summary — CRM Demo
- description — Prowadzisz wywiad UX po polsku o CRM Demo, który służy do obsługi kontaktów i szans sprzedaży. Zadaj jedno krótkie pytanie naraz. Nie proś o dane osobowe. Kiedy użytkownik chce zakończyć wywiad, podziękuj i dopisz [END] na końcu.
- customfield_10001 — Pracownik ocenił {{systemName}} na {{rating}}/5. Zapytaj o jeden powód oceny.

System message trafia bez zmian do SDK w trybie REPLACE. W tym polu umieść także wiedzę o produkcie.
W initial prompt aplikacja podmienia {{systemName}} i {{rating}}. Jeśli brakuje {{rating}},
dopisywana jest ocena w skali 1–5. Prompt trafia do modelu tylko w pierwszej turze.
Limit jest dodatnią liczbą odpowiedzi asystenta łącznie z odpowiedzią na ocenę.
W zaszyfrowanym JSON schemaVersion 2 liczba rating jest osobnym polem. Starsze rozmowy
pozostają czytelne i są pomijane przy obliczaniu średniej.

```powershell
$env:FEEDBACK_MAX_RESPONSES='8'
$env:JIRA_SYSTEM_NAME_FIELD='summary'
$env:JIRA_SYSTEM_MESSAGE_FIELD='description'
$env:JIRA_INITIAL_PROMPT_FIELD='customfield_10001'
$env:LLM_MODEL='gpt-5.6-luna'
$env:LLM_BASE_URL='https://api.openai.com/v1'
$env:JIRA_BASE_URL='https://jira.example.org'
$env:JIRA_ISSUE='FB-123'
$env:CERT_FILE='C:\secure\public.crt'
# Ustaw również LLM_API_KEY i JIRA_TOKEN w środowisku procesu.
java -jar target/feedback-agent.jar --spring.profiles.active=collector
```

Adres lokalny to http://localhost:8080/. Domyślny protokół modelu to responses.
Dla bramek Chat Completions ustaw LLM_WIRE_API=completions. Używaj zatwierdzonego
dostawcy i HTTPS dla ruchu firmowego. Model widzi jawne wypowiedzi i wiedzę produktową.
Nie zakładaj anonimowości bez sprawdzenia logów infrastruktury, retencji dostawcy i treści rozmów.
Token sesji jest losowany w przeglądarce i znika po odświeżeniu.
Rozmowa kończy się przyciskiem, sygnałem modelu, po osiągnięciu limitu lub po 15 minutach bezczynności.
Awaria modelu kończy rozmowę z oznaczeniem INTERRUPTED.

## OpenShift

Wypchnij obraz do firmowego rejestru i zastąp feedback-agent:poc w openshift.yaml.
Wybierz projekt z wewnętrznym routerem i ogranicz dostęp do sieci firmowej przed publikacją.
Sam Route nie uwierzytelnia pracowników. Wymagany Linux x64, zapisywalny /tmp z możliwością
uruchamiania runtime i dostęp do serwerów modelu oraz Jira. Plik settings.env zawiera
LLM_MODEL, LLM_BASE_URL, JIRA_BASE_URL, JIRA_ISSUE oraz opcjonalny LLM_WIRE_API i zmienne z tabeli.
Utwórz Secret feedback-access z kluczami LLM_API_KEY i JIRA_TOKEN w firmowym systemie sekretów.

```powershell
oc create configmap feedback-settings --from-env-file=settings.env
oc create configmap feedback-campaign --from-file=public.crt=C:\secure\public.crt
oc apply -f openshift.yaml
oc rollout status deployment/feedback-agent
oc get route feedback-agent
```

Jeden pod z Recreate. Zmiany zmiennych środowiska wymagają restartu. Treść pól Jira odświeża się przy każdym nowym wywiadzie. Odczekaj do końca rozmów.
Aktywne sesje i kolejka zapisów są ulotne. Runtime używa tymczasowego systemu plików w RAM.
Zapis używa RSA-OAEP SHA-256 i AES-256-GCM. Limit 30 dotyczy aktywnych wywiadów.
Po zamknięciu sesji zaszyfrowany pakiet trafia do kolejki z czterema równoległymi wysyłkami.
Każdy wywiad rezerwuje przy starcie jedno z 300 miejsc aż do potwierdzenia Jiry.
Po wyczerpaniu miejsc nowe wywiady dostają HTTP 503. Limit 30 aktywnych sesji zwraca HTTP 429.
Błąd wysyłki powoduje ponowienie po 30 s. Po błędzie lub 5 s bez potwierdzenia klient
dostaje zdarzenie queued. Zdarzenie saved oznacza potwierdzony zapis.
Przy utracie odpowiedzi Jira może
utworzyć duplikat. Przeglądarka wyników grupuje pliki po nazwie. Uprawnienia do dodawania
załączników należy ograniczyć, ponieważ klucz publiczny nie uwierzytelnia nadawcy.

## Odczyt lokalny

Ustaw JIRA_BASE_URL, JIRA_ISSUE i JIRA_TOKEN oraz KEYSTORE_FILE wskazujący feedback.p12.
Wstrzyknij KEYSTORE_PASSWORD do procesu. Nie przekazuj hasła jako argumentu polecenia.
Domyślny JIRA_DOWNLOAD_PATH to /rest/api/2/attachment/content/{id}.
Jeżeli instancja udostępnia załączniki przez inny adres, ustaw np.
`$env:JIRA_DOWNLOAD_PATH='/secure/attachment/{id}/{filename}'`. Przekierowania są wyłączone.

```powershell
java -jar target/feedback-agent.jar --spring.profiles.active=reviewer
```

Otwórz http://127.0.0.1:8090/. Wyniki są odszyfrowywane w pamięci na komputerze lokalnym.
Wyszukiwanie działa lokalnie. Brak automatycznej wysyłki wyników do AI. Po pracy zamknij kartę i proces.

## Testy

Maven sprawdza deszyfrowanie, losowość szyfrogramu, zmianę danych i błędny klucz.
tests/jira.py udostępnia tymczasowe API Jiry i Chat Completions na 127.0.0.1:18089.
Uruchom w tej samej przestrzeni sieciowej co testowy collector, z JIRA_ISSUE=TEST-1,
JIRA_BASE_URL=http://127.0.0.1:18089, LLM_BASE_URL=http://127.0.0.1:18089/v1,
LLM_MODEL=demo, LLM_WIRE_API=completions, fikcyjnymi tokenami i osobnym certyfikatem.
Uruchom python tests/load.py przy pustym collectorze. Test otwiera 30 sesji,
sprawdza HTTP 429 dla kolejnej, zapisuje wszystkie i ponownie zajmuje zwolnione miejsce.
