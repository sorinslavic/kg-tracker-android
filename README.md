# KG Tracker — aplicație Android + widget interactiv

Widget de home screen cu datele de sănătate ale lui Sorin din Supabase.
Sus: kcal rămase, mesele zilei, proteine. Jos: matrice pe ultimele 7 zile —
trend de greutate, calorii față de țintă, proteine, somn, mișcare.
Butoanele chiar funcționează: tap pe dată deschide calendarul de alegere a
zilei, `‹` / `›` schimbă ziua, `↻` reîmprospătează imediat, `✳` deschide
Claude. Headerul arată ziua în cuvânt lung + data („Joi · 31 dec”), cu
butoanele alăturate la dreapta.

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
  zile de rânduri brute (mese, greutate/somn, activități; somnul include
  `ora_culcare`/`ora_trezire` ca text `HH:MM`, pentru fața de ceas). Toată
  agregarea (grupări pe mese, delte 1/7/30, seria de 7 zile pentru matrice)
  se face în pagina HTML (`computeDashboard`), deci o statistică nouă =
  doar HTML, fără SQL. Navigarea ‹ › e instantă din cache-ul local al
  dump-ului. Dacă `widget_dump` lipsește sau eșuează, aplicația cade pe
  vechiul `widget_dashboard` per zi — nimic nu se rupe.
- Perioadă (v2.11): comutatorul 7 | 30 | tot din colțul tabelului. 30 de zile
  ies din dump. „Tot” folosește `widget_istoric` (`sql/widget_istoric.sql`), un
  rând pe zi de la start, ținut în cache și împrospătat la 12 ore sau la
  fiecare refresh cât timp vederea e deschisă.
- Calendar (v2.9): tap pe dată deschide în aplicație un calendar al lunii,
  cu kcal per zi și punct la zilele cu activitate, din dump-ul cache-uit
  (45 de zile înapoi). Tap pe zi → widgetul sare acolo, instant din cache.
- Refresh automat la ~30 de minute (WorkManager), plus manual din widget.
- Ultimul răspuns bun e ținut în cache; dacă rețeaua pică, widgetul arată
  datele vechi marcate „date vechi”. Cache-ul din altă zi nu e arătat ca azi.
- Design (în `docs/index.html`), matrice 7 zile:
  - Sus: kcal **rămase** mare (roșu „+X peste” la depășire), proteine
    „173 g din 200”, bară subțire segmentată pe mese + kcal per masă.
  - Rânduri cu pictograme, fără etichete text: greutate, calorii, proteină,
    somn, mișcare. Regulile de design sunt în `CLAUDE.md`.
  - Teme pereche cu variabile CSS exacte: dark **4 Grafit**
    (`--bg #121212`, `--card #1d1d1f`, mese `#ffe08a/#ffb03a/#ff7a2f/#d0506a`,
    proteină `#e8e8ed`) și light **6 Zăpadă** (`--bg #edf2f9`, card alb,
    proteină `#109a8c`, accent `#2f6fe0`). Toate culorile derivă din
    variabile; verde/roșu doar cu sens (în/peste limită).
- Pagina HTML nu conține credențiale: aplicația îi injectează doar dump-ul
  prin `render(payload)`. Dacă descărcarea paginii eșuează,
  se folosește ultima copie bună de pe telefon, apoi copia din APK
  (același fișier, inclus ca asset la build).
- Randare: pagina e randată offscreen la rezoluția reală a widgetului și
  livrată ca felii orizontale de bitmap (fiecare sub limita Binder), cu
  suprapunere de câțiva pixeli duplicați între felii și fundalul layoutului
  nativ aliniat la temă — altfel rostul de 1px dintre felii se vede ca o
  dungă. Randările goale/solide sunt respinse, imaginea bună anterioară e
  păstrată.
- Zonele de tap (v2.13, hitbox-uri native mult mai mari decât butoanele
  vizuale): header pe 14,5% din înălțime, dată/calendar [0, .40), `‹` [.40, .55),
  `›` [.55, .70), `↻` [.70, .85), `✳` [.85, 1]; comutatorul 7d/30d/tot x [0, .45),
  y [33%, 50%); restul deschide aplicația. Definite în `TapZones.kt`,
  sincronizate cu grila header-ului din HTML. **Lecție:** zonele de tap trebuie să fie clase
  suportate de RemoteViews (aici `TextView` gol) — un `View` simplu face
  launcherul să refuze tot widgetul („Couldn't add widget”).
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

### Build pe GitHub

`.github/workflows/apk.yml` face testele și build-ul la push. Opțional,
pornit manual (Actions → APK → Run workflow), publică APK-ul semnat ca Release. Secretul `KEYSTORE_BASE64` (Settings →
Secrets and variables → Actions) este `debug.keystore` codat base64:

```bash
base64 -w0 debug.keystore
```

Release-ul se oprește singur dacă semnătura diferă de a versiunii publicate.

## Instalare pe telefon

1. Copiază `KG-Tracker.apk` pe telefon și deschide-l (permite instalarea din
   fișiere/Muse când cere Android).
2. Deschide aplicația, introdu cheia publishable + codul RPC, apasă
   „Salvează și testează” — trebuie să vezi kg/kcal de azi.
3. „Adaugă widgetul” sau ține apăsat pe home screen → Widgeturi → KG Tracker.
   Mărește-l cât vrei; e gândit pentru widget înalt.
4. Opțional: pune linkul conversației tale Claude în aplicație, ca butonul
   `✳` să deschidă direct conversația de tracking.
