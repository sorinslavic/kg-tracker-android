# KG Tracker: reguli pentru lucrul la widget

Pentru orice AI care modifică repo-ul. Detaliile tehnice (randare, zone de tap, build, securitate) sunt în `README.md`.

## Unde se schimbă ce

- **Design și statistici:** doar `docs/index.html`. E servit de GitHub Pages din `main`, iar widgetul îl ia singur la refresh. Fără APK nou.
- **Butoane, calendar, rețea:** codul Kotlin din `app/`. Cere APK nou.
- **Date:** funcția Supabase `widget_dump` (ultimele 45 de zile, rânduri brute). O statistică nouă se calculează în `computeDashboard`, nu în SQL. `widget_dashboard` e rezerva și nu se modifică. Pentru „tot”, `widget_istoric` (SQL-ul e în `sql/`) dă un rând pe zi de la start; dacă lipsește, „tot” arată doar cele 45 de zile.

## Reguli de design stabilite

- Două teme pereche: Grafit (dark) și Zăpadă (light). Culorile vin doar din variabilele CSS. Verifică ambele teme.
- Tabelul are 5 rânduri: greutate, calorii, proteină, somn, mișcare. Nu mai încap rânduri; ce se adaugă înlocuiește ceva.
- **Comutator 7d / 30d / tot**: un singur buton discret, cât coloana pictogramelor, în colțul din stânga sus al tabelului, fără să acopere zilele. Fiecare tap trece la următoarea vedere. Zona de tap (`TapZones.kt`) e mult mai mare decât desenul: butonul trebuie să rămână între 33% și 50% din înălțime. Aplicația trimite `range`; fără el (APK sub 2.11) pagina arată 7 zile, fără comutator.
- **30:** o coloană pe zi, media perioadei în stânga, sub pictogramă. **Tot:** o coloană la 7 zile (14 după un an), cu medii și linia verde punctată la `tinta_kg`. Ziua de azi, neterminată, nu intră în medii.
- În 30 și tot, somnul e o bară de la culcare la trezire peste banda gri 23:00–07:00, iar mișcarea are un rând pe sport.
- Rândurile au **pictograme, fără etichete text**: flacără, pulpă de pui, lună, puls.
- **Greutate:** linie plină între cântăriri reale. În zilele fără cântar, puncte-puncte la ultima greutate cunoscută, fără punct plin.
- **Calorii:** bare sus/jos față de linia punctată a țintei. Verde sub țintă și până la +50 kcal (`TOL_KCAL`), roșu peste. Capete drepte, și la bara cu mesele de sus.
- **Proteină:** bare care cresc spre țintă, **fără linie punctată**, cu capete drepte și niciodată roșii. Nuanța arată apropierea de țintă: stinsă spre fundal la 100 g, verde plin la 200 g.
- **Somn (7 zile):** ceas de 12 ore, arc de la culcare la trezire, trecut corect peste miezul nopții. Cercul exterior gros arată cât a dormit, cercul interior subțire, gri, arată idealul 23:00–07:00. Capetele arcelor sunt **drepte**, fără hașură și fără nuanțe. Ceasul e verde când intervalul e acoperit, cu toleranța `IDEAL_TOL`.
- **Mișcare (7 zile):** o pictogramă pe tip (alergat, înot, sală, mers, ski). Două activități într-o zi stau una sub alta.

## APK nou

1. Crește `versionCode` și `versionName` în `app/build.gradle.kts`.
2. GitHub Actions (`.github/workflows/apk.yml`) rulează testele și build-ul la fiecare push care atinge aplicația.
3. După merge în `main`, APK-ul semnat cu cheia de până acum se publică drept Release `vX.Y`, cu fișierul `KG-Tracker.apk`, iar aplicația îl găsește singură. Îl face Muse local sau GitHub (Actions → APK → Run workflow), dacă există secretul `KEYSTORE_BASE64`. Cheia nu se pune niciodată în repo.

## Date și securitate

- Repo-ul e **public**. Datele de exemplu din `docs/index.html` sunt inventate și rămân așa.
- Nu se pun în repo codul de acces, hash-ul lui sau chei Supabase. Cheia secret/service_role nu se folosește.
- Nu se schimbă tabelele, RLS-ul sau politicile pentru nevoile widgetului.

## Înainte de push

1. Deschide `docs/index.html` în browser la 313×528, dark și light.
2. Verifică vederile `?v=7`, `?v=30`, `?v=tot` și cazurile goale: zi fără mese, zi fără cântar, săptămână fără cântar, somn peste miezul nopții, două activități într-o zi.
3. Crește `KG_HTML_VERSION` din `docs/index.html` la fiecare schimbare a paginii.
4. Actualizează fișierul ăsta dacă s-a schimbat o regulă.
