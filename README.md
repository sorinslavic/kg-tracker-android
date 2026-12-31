# KG Tracker — aplicație Android + widget interactiv

Widget de home screen cu datele de sănătate ale lui Sorin din Supabase:
kg + trend, kcal pe mese, proteine, somn, activitate pe ultimele 7 zile.
Butoanele chiar funcționează: `‹` / `›` schimbă ziua, `↻` reîmprospătează
imediat, `✳` deschide Claude.

**v2.0 — layout din HTML găzduit.** Designul widgetului e o pagină HTML
(`docs/index.html`, servită de GitHub Pages la
<https://sorinslavic.github.io/kg-tracker-android/>). Aplicația o descarcă,
îi injectează datele și o randează ca imagine în widget, cu zone invizibile
de tap pentru butoane. **O schimbare de layout = editezi `docs/index.html`,
push, gata** — widgetul o ia singur la următorul refresh, fără APK nou,
fără reinstalare, fără permisiuni. APK nou trebuie doar pentru
funcționalitate nouă, nu pentru design.

## Cum funcționează

```
Claude AI (logare mâncare/kg/somn) → Supabase → RPC widget_dump (45 zile brut) → aplicația → widget
```

- v2.6 — dump, logică în UI: aplicația cheamă
  `POST /rest/v1/rpc/widget_dump` cu `{p_cod}` și primește ultimele 45 de
  zile de rânduri brute (mese, greutate/somn, activități). Toată agregarea
  (grupări, delte 1/7/30, medii, somn ultimele 3 zile) se face în pagina
  HTML (`computeDashboard`), deci o statistică nouă = doar HTML, fără SQL.
  Navigarea ‹ › e instantă din cache-ul local al dump-ului. Dacă
  `widget_dump` lipsește sau eșuează, aplicația cade pe vechiul
  `widget_dashboard` per zi — nimic nu se rupe.
- Refresh automat la ~30 de minute (WorkManager), plus manual din widget.
- Ultimul răspuns bun e ținut în cache; dacă rețeaua pică, widgetul arată
  datele vechi marcate „date vechi”. Cache-ul din altă zi nu e arătat ca azi.
- Design (în `docs/index.html`): proporții kg 1/6, kcal 1/2, proteine+somn
  1/6, activități 1/6; 3 culori cu sens — portocaliu primar, verde = în
  limită, roșu = peste limită (proteinele sub 200 g sunt portocalii,
  niciodată roșii, pentru că 200 g e un minim). Teme light + dark, fără
  goluri moarte la orice dimensiune de widget.
- Pagina HTML nu conține credențiale: aplicația îi injectează doar dump-ul
  prin `render(payload)`. Dacă descărcarea paginii eșuează,
  se folosește ultima copie bună de pe telefon, apoi copia din APK
  (același fișier, inclus ca asset la build).
- Zonele de tap (fracțiuni din lățimea widgetului, rândul de header):
  dată/calendar [0, .48), `‹` [.48, .61), `›` [.61, .74), `↻` [.74, .87), `✳` [.87, 1]; restul
  deschide aplicația. Definite în `TapZones.kt`, sincronizate cu grila
  header-ului din HTML.
- Update din aplicație (v1.1): verifică GitHub Releases
  (`sorinslavic/kg-tracker-android`) la deschidere, cel mult o dată la 6 ore,
  plus buton manual „Verifică update”. Dacă există o versiune mai nouă cu APK
  atașat, o descarcă și pornește instalatorul (confirmarea rămâne la utilizator).
  Fără token în aplicație: funcționează neautentificat doar cât timp
  repo-ul/release-ul e public; cu repo privat API-ul răspunde 404 și
  verificarea arată discret „nicio versiune publică încă”.

## Securitate

- Cheia publishable și codul RPC se introduc în aplicație și rămân **doar pe
  telefon**, în `EncryptedSharedPreferences`. Nu sunt în cod, nu sunt în git.
- Cheia secretă (`sb_secret_…` / `service_role`) e respinsă explicit.
- În Supabase: RLS pornit, fără politici anon; RPC-ul e read-only,
  `security definer`, protejat cu un cod al cărui hash sha256 e singurul stocat.
  Cod greșit → răspuns `null` → mesaj clar în aplicație.
- Permisiuni Android: `INTERNET` + `REQUEST_INSTALL_PACKAGES` (doar pentru
  instalarea update-ului descărcat, cu confirmarea utilizatorului).

## Build

Necesită JDK 17 și Android SDK (platform 34, build-tools 34).

```bash
export JAVA_HOME=<jdk17>
export ANDROID_HOME=<android-sdk>
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

APK-ul iese în `app/build/outputs/apk/debug/app-debug.apk`.
Semnarea folosește un keystore local persistent (`debug.keystore`, în afara
git-ului), ca versiunile noi să se instaleze peste cele vechi.

## Instalare pe telefon

1. Copiază `KG-Tracker.apk` pe telefon și deschide-l (permite instalarea din
   fișiere/Muse când cere Android).
2. Deschide aplicația, introdu cheia publishable + codul RPC, apasă
   „Salvează și testează” — trebuie să vezi kg/kcal de azi.
3. „Adaugă widgetul” sau ține apăsat pe home screen → Widgeturi → KG Tracker.
   Mărește-l cât vrei; e gândit pentru widget înalt.
4. Opțional: pune linkul conversației tale Claude în aplicație, ca butonul
   `✳` să deschidă direct conversația de tracking.
