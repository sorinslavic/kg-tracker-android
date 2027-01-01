# KG Tracker: reguli pentru lucrul la widget

Pentru orice AI care modifică repo-ul. Detaliile tehnice (randare, zone de tap, build, securitate) sunt în `README.md`.

## Unde se schimbă ce

- **Design și statistici:** doar `docs/index.html`. E servit de GitHub Pages din `main`, iar widgetul îl ia singur la refresh. Fără APK nou.
- **Butoane, calendar, rețea:** codul Kotlin din `app/`. Cere APK nou.
- **Date:** funcția Supabase `widget_dump` (ultimele 45 de zile, rânduri brute). O statistică nouă se calculează în `computeDashboard`, nu în SQL. `widget_dashboard` e rezerva și nu se modifică.

## Reguli de design stabilite

- Două teme pereche: Grafit (dark) și Zăpadă (light). Culorile vin doar din variabilele CSS. Verifică ambele teme.
- Matrice de 7 zile, 5 rânduri: greutate, calorii, proteină, somn, mișcare. Nu mai încap zile sau rânduri; ce se adaugă înlocuiește ceva.
- Rândurile au **pictograme, fără etichete text**: flacără, pulpă de pui, lună, puls.
- **Greutate:** linie plină între cântăriri reale. În zilele fără cântar, puncte-puncte la ultima greutate cunoscută, fără punct plin.
- **Calorii:** bare sus/jos față de linia punctată a țintei. Verde sub țintă și până la +50 kcal (`TOL_KCAL`), roșu peste. Capete drepte, și la bara cu mesele de sus.
- **Proteină:** bare care cresc spre țintă, **fără linie punctată**, cu capete drepte și niciodată roșii. Nuanța arată apropierea de țintă: verde foarte deschis la 100 g, verde plin la 200 g.
- **Somn:** ceas de 12 ore, arc de la culcare la trezire, trecut corect peste miezul nopții. Cercul exterior gros arată cât a dormit, cercul interior subțire, gri, arată idealul 23:00–07:00. Capetele arcelor sunt **drepte**, fără hașură și fără nuanțe. Ceasul e verde când intervalul e acoperit, cu toleranța `IDEAL_TOL`.
- **Mișcare:** o pictogramă pe tip (alergat, înot, sală, mers, ski). Două activități într-o zi stau una sub alta.

## Date și securitate

- Repo-ul e **public**. Datele de exemplu din `docs/index.html` sunt inventate și rămân așa.
- Nu se pun în repo codul de acces, hash-ul lui sau chei Supabase. Cheia secret/service_role nu se folosește.
- Nu se schimbă tabelele, RLS-ul sau politicile pentru nevoile widgetului.

## Înainte de push

1. Deschide `docs/index.html` în browser la 313×528, dark și light.
2. Verifică și cazurile goale: zi fără mese, zi fără cântar, săptămână fără cântar, somn peste miezul nopții, două activități într-o zi.
3. Actualizează fișierul ăsta dacă s-a schimbat o regulă.
