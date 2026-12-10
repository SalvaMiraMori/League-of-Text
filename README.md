# League of Text

**Follow the biggest *League of Legends* esports leagues live.** An Android app and a serverless AWS backend that track LCK, LEC, LCS, Worlds, MSI and First Stand matches and send a push notification for every in-game event: first blood, dragons, towers, barons, inhibitors and the final result.

<p align="center">
  <img src="docs/img/demo.gif" width="260" alt="Live matches, match detail with timeline and calendar">
</p>

<p align="center"><b>▶ <a href="docs/img/demo.mp4">Watch the full demo (2 min)</a></b></p>

| Live | Match detail | Timeline | Calendar | Following |
|:---:|:---:|:---:|:---:|:---:|
| <img src="docs/img/live.png" width="160" alt="Live matches"> | <img src="docs/img/match-live.png" width="160" alt="Live match detail"> | <img src="docs/img/match-timeline.png" width="160" alt="Event timeline"> | <img src="docs/img/calendar-month.png" width="160" alt="Monthly calendar"> | <img src="docs/img/following.png" width="160" alt="Followed matches"> |

**Stack:** Kotlin · Jetpack Compose · Material 3 · Firebase (Auth, Firestore, Cloud Messaging) · Python 3.12 · AWS Lambda · Amazon EventBridge · AWS SAM · GRID esports API

**Highlights**

- **Event-driven backend:** six Lambdas that schedule each other with EventBridge rules, which only run while a match is live.
- **Real-time app:** Firestore listeners with an offline cache, pull to refresh, a spoiler-free mode and a monthly/weekly/daily calendar.
- **Notifications** grouped per match, with a choice of which alerts to get (results only, key moments, everything or per category); the app is available in Catalan, Spanish and English.
- **Tested** with pytest, including the whole match flow with in-memory test doubles.
- Started as my Bachelor's thesis (University of Barcelona, 2023) and rebuilt in 2026: bugs fixed, new architecture and no credentials in the code. See the [list of changes](docs/CANVIS.md).

**Download:** the latest APK is on the [Releases page](https://github.com/SalvaMiraMori/League-of-Text/releases).

<sub>The Upcoming and Live screenshots use the app's built-in demo data (`leagueoftext.mockData`); Results show real Worlds 2026 data.</sub>

---

Aplicació Android per seguir en temps real els partits de les grans lligues de *League of Legends* (LCK, LEC, LCS, Mundial, MSI i First Stand). Mostra els partits programats, en directe i acabats, i envia una notificació push de cada esdeveniment dels partits que segueixes: primera sang, multikills, torres, dracs, punt d'ànima i ànima, barons (i l'or que ha generat cadascun), inhibidors, pauses i resultat.

La interfície s'inspira en l'app **Riot Mobile**: fons fosc, títols grans, fila de lligues, pestanyes amb subratllat daurat, targetes de partit amb el marcador amagat (ull) i, al detall, el selector de partides 1-5.

> Versió neta del Treball de Fi de Grau (Facultat de Matemàtiques i Informàtica, Universitat de Barcelona, 2022-2023), amb errors corregits, optimitzacions i sense cap credencial al codi. Els canvis respecte de la versió original estan detallats a [`docs/CANVIS.md`](docs/CANVIS.md).

## Estat actual

*Desembre de 2026 · versió 2.2*

**Fet i funcionant**

- **Backend complet:** les sis Lambdes, la plantilla d'AWS SAM, el model de dades unificat a `Matches` i la generació d'esdeveniments (primera sang, multikills, torres, dracs, punt d'ànima i ànima, barons i el seu valor en or, inhibidors, larves del Buit, herald, pauses i resultat). Tot amb tests de pytest, inclòs el flux sencer amb dobles en memòria.
- **App Android:** pantalles Esports (Pròxims · En directe · Resultats, amb filtre per una o diverses lligues i, opcionalment, vista de calendari mensual, setmanal o diària que s'activa al Perfil), detall del partit amb selector de partides i cronologia, Seguint i Perfil. Inici de sessió amb Google, seguiment de partits sense compte, notificacions push agrupades per partit i traducció al català, castellà i anglès.
- **Estirar per refrescar** a Esports, Seguint i al detall del partit: força una lectura al servidor i reinicia els listeners que havien fallat sense esperar el reintent.
- **Pestanya inicial i En directe:** en obrir l'app es mostra la primera pestanya que tingui partits (En directe > Pròxims > Resultats). A En directe només hi ha les targetes dels partits, sense calendari ni dies plegables.
- **Dades de demostració:** amb `leagueoftext.mockData=true` a `android/gradle.properties` (només en compilacions de debug), Pròxims i En directe mostren partits inventats amb hores relatives al moment d'obrir l'app. Les partides en directe avancen soles: el rellotge corre i hi apareixen esdeveniments nous. A la quarta partida de FNC contra G2, FNC té el buff del baró i G2 el de l'Elder, per veure'n els indicadors. Resultats continua llegint Firestore. Vegeu `data/MockMatchRepository.kt`.
- **Fila de lligues fixa:** LCK, LEC, LCS, Mundial, MSI i First Stand surten sempre, encara que la pestanya no en tingui partits, i conserven el logotip un cop vist.
- **Logotips de les competicions:** cada partit i competició es desa amb el logotip de la seva lliga (fila de lligues, targetes dels partits i pestanya Competicions). Surt del torneig de GRID (`logoUrl` del torneig o del seu pare) i, si GRID no en dona, del logotip oficial de l'API de LoL Esports (`getLeagues`, que es demana com a molt cada 6 hores i només si hi ha `LOLESPORTS_API_KEY`). Si no se'n troba cap, l'app continua mostrant les inicials. Lògica a `league_logos.py`; `scripts/update_league_logos.py` omple els partits i les competicions ja desats.
- **Migració del model antic** (`backend/scripts/migrate_legacy_collections.py`): reconstrueix el marcador i el guanyador dels partits acabats (el backend antic no desava l'última victòria), descarta els partits obsolets, estalvia quota de Firestore i es pot reprendre. L'opció `--scores-only` corregeix només els marcadors de partits ja migrats.
- **Compilació actualitzada:** Kotlin 2.4.21, AGP 9.5.3 i Gradle 9.9.2, amb el dimoni de Gradle sobre JDK 25.
- **Dades oficials de GRID:** el backend llegeix els partits de l'API oficial de GRID (Riot Games Open Access) per defecte, amb l'API de LoL Esports com a alternativa (`DATA_SOURCE`). Vegeu [`docs/GRID_API.md`](docs/GRID_API.md).
- **Draft i jugadors (GRID):** al detall de la partida, una sola secció amb una fila per posició i els dos equips cara a cara, i els bans a sota. Durant la selecció de campions es va omplint amb els picks (i arriba una notificació quan el draft és complet); quan la partida carrega, cada fila mostra també el nivell, el K/M/A, l'or i, al mig, la diferència d'or marcada cap al jugador que va davant (com a la retransmissió). Tocant-la s'amplia la comparació, amb la diferència a cada camp: objectes, or, CS, KDA, participació en kills i visió, i en directe també l'or actual (a la mateixa línia que l'or total, sense diferència), les multikills i la vida (els morts surten en gris). El detall de cada notificació mostra els jugadors en aquell moment.
- **Resum dels equips:** les files d'estadístiques dels equips (kills, torres, plaques, dracs, larves, barons i inhibidors) segueixen el format de la comparació de jugadors: sense el nom de l'estadística, amb la icona als dos laterals, el valor de cada equip al costat de la seva icona (en negreta el de l'equip que va davant i en gris el de l'altre) i, al mig, la diferència en la mateixa pastilla marcada cap a l'equip que va davant. Les icones i els números queden alineats en columnes (icona en una columna d'amplada fixa i xifres d'amplada fixa), també a la comparació de jugadors. Igual al resum del detall de la partida i a les targetes de les notificacions de la cronologia.
- **Nom de les icones:** tocant una icona sense etiqueta (les de les estadístiques dels equips, l'or, els camps de la comparació de jugadors i els objectes) surt una bombolla amb el seu nom just a sobre. Només n'hi ha una d'oberta: tocant una altra icona, es tanca l'anterior i surt la nova amb el mateix toc. Es tanca tocant fora, tornant a tocar la icona o sola al cap de 2,5 s.
- **Fila de l'or i gràfic d'or:** la fila de l'or de les estadístiques imita el marcador de la retransmissió (icona de monedes a fora de cada xifra i, al mig, la diferència en la mateixa pastilla que a la taula de jugadors). Al detall de la partida, just sota la fila de l'or (on abans hi havia la barra blava i vermella), la diferència d'or entre els dos equips minut a minut (per sobre del zero en blau, per sota en vermell), amb les icones de les kills, dracs, barons, torres i inhibidors de cada equip: les del blau a sobre del gràfic i les del vermell a sota (tocant-ne una surt una bombolla amb el minut, què ha passat i la diferència d'or en aquell moment). Mantenint el dit sobre el gràfic surt el temps de partida i la diferència d'or del punt on és el dit, que el segueix fins que s'aixeca. Un lliscament llarg i ràpid sobre el gràfic canvia de pestanya (Detalls ↔ Cronologia). En directe s'actualitza sol amb cada lectura del backend; el detall de cada notificació en mostra el gràfic fins a aquell moment. Funciona amb GRID i amb l'API de LoL Esports, però només per a les partides seguides en directe (les importades no tenen l'evolució de l'or).
- **Dracs i ànima:** la fila de dracs del resum mostra, en lloc del número, una icona per cada drac que ha fet cada equip (les del minimapa del joc, de Riot: infernal, oceà, núvol, muntanya, hextech i tecnoquímic; l'Elder no hi surt), en l'ordre en què els ha fet; tocant-ne una surt el nom. Quan un equip té l'ànima (4 dracs), el fons dels seus dracs es ressalta amb el color de l'element de l'ànima. Si l'espai és just, les icones s'encongeixen. Notificació nova quan un equip arriba al punt d'ànima («GEN reached soul point (cloud soul).»). A la cronologia i al gràfic d'or, els dracs i l'Elder també porten la seva icona de Riot.
- **Icones de Riot:** els objectius fan servir les icones del minimapa del joc (de CommunityDragon): baró, larves, herald, torres, inhibidors i nexe, a les files d'estadístiques dels equips, a la cronologia i al gràfic d'or. Les kills (espases creuades) fan servir la de l'historial de partides del client; l'or i el CS, icones pròpies vectorials (les de Riot són massa petites). Si no es poden baixar, surten les icones pròpies. Les que no tenen equivalent de Riot (plaques, nivell, visió…) es pinten amb el daurat de les icones del client perquè lliguin amb les de Riot.
- **Objectius secundaris (GRID):** notificacions noves quan un equip mata larves del Buit (amb quantes: «GEN killed 2 Voidgrubs.», «… (3 in total).») i el herald; la primera torre ja tenia la seva. Al resum de cada equip hi ha dues files noves, **Plaques** (plaques de les torres exteriors fins al minut 14) i **Larves**. Quan un equip mata el baró o l'Elder, sota el nom de l'equip (a la capçalera de la partida) surt una pastilla lila (baró) o cian (Elder) amb la icona de Riot del monstre i el temps de buff que queda (3:00 i 2:30), mentre està actiu. A la cronologia, el resum de cada notificació emesa mentre un equip tenia el buff el mostra igual, amb el temps que quedava en aquell moment.
- **Valor del baró (GRID):** a la pastilla del buff del baró, al costat del temps que queda, surt en daurat l'or que l'equip ha guanyat amb aquell baró fins ara («+1.2k», el *Baron power play* de GRID), que s'actualitza amb cada lectura. Quan s'acaba el buff (o la partida, si s'acaba abans) arriba una notificació amb el valor final: «GEN's Baron power play: +2,400 gold.». Si un equip té tots dos buffs, les pastilles van una sota l'altra (primer el baró i després l'Elder); les del vermell, en mirall, alineades a la dreta i amb la icona a la dreta.
- **Minimapa (GRID):** al resum de la partida, una secció plegable «Mapa» amb el minimapa de la Clau de la Invocadora: les torres, els inhibidors i els nexes del color de cada equip (apagats si han caigut, i els inhibidors amb el temps que falta perquè tornin), els monstres de cada fossat (larves, herald, baró, el pròxim drac o l'Elder, Atakhan i els crancs), en gris i amb el compte enrere si no són vius, i la icona del campió de cada jugador viu on és, amb una vora del color de l'equip (els morts no hi surten; a la secció «Draft i jugadors», sobre la icona del campió i al costat del nivell, surt el temps que els falta per reaparèixer). Els jugadors llisquen d'una posició a la següent entre lectures. Tocant una icona, el seu nom. En una partida acabada el mapa no surt al resum; al detall de cada notificació, el mapa d'aquell moment. Per tenir el mapa més al dia, el backend llegeix GRID 5 vegades per minut (una cada 12 s) en lloc de 4.
- **Preferències de notificació:** al Perfil, sota l'interruptor de notificacions, «Quins avisos» obre un full on es tria entre **Només resultats** (inici i final de cada partida i resultat del partit), **Moments clau** (també el draft, la primera sang, les multikills, el baró, l'Elder i els dracs) i **Tot** (per defecte), o es personalitza grup a grup: resultats, draft, primera sang i multikills, totes les kills, baró i Elder, dracs i ànima, torres i inhibidors, larves i herald, i pauses. El filtre es fa a l'app amb el tipus de cada missatge, sense canvis al backend, i només afecta les notificacions push (la cronologia ho continua mostrant tot).
- **Competicions (punts 10 i 11 del full de ruta):** pestanya nova **Competicions** a la barra inferior, amb totes les competicions (Worlds 2026, LCK 2027…) agrupades en **En curs** (amb «EN DIRECTE» si s'hi juga un partit ara), **Pròximes** i **Acabades**. Dins d'una competició, dues pestanyes i una fila amb les fases (la que es juga ara, marcada i triada per defecte):
  - **Classificació** de la fase: taula amb la posició, el balanç en partits (V-D) i en partides; a la fase suïssa, els classificats (3 victòries) en verd i els eliminats (3 derrotes) en gris. A la fase suïssa, a sobre de la taula, el quadre per rondes com l'oficial: una columna per ronda amb els partits agrupats pel balanç dels equips (a la segona ronda, «1-0» i «0-1»). Cada grup va en un requadre amb el balanç i el nombre de partits: verd si el guanyador es classifica, vermell si el perdedor queda eliminat i daurat si es decideixen totes dues coses (2-2). Les eliminatòries es mostren com un **quadre** per rondes (quarts, semifinals, final), que es desplaça en horitzontal, amb el guanyador de cada partit ressaltat. Les fases de doble eliminació (com el Play-In de Worlds) surten com el quadre oficial: quadre de guanyadors a dalt, quadre de perdedors a sota i el partit decisiu a la dreta.
  - Els partits no tenen pestanya pròpia: surten al quadre de la fase suïssa i de les eliminatòries (tocant-ne un s'obre) i, a les lligues i grups, sota la taula (en directe, pròxims i jugats, amb la campaneta de cada partit).
  - **Equips:** una **taula** amb tots els equips, per ordre alfabètic, i les seves estadístiques: balanç de partides, % de victòries, or per minut, kills i morts per partida, durada, torres, dracs i barons per partida, primera sang, primera torre i primer drac, i el % de barons (la part dels barons de les seves partides que ha fet l'equip). Tocant la capçalera d'una columna s'ordena per aquella estadística (del millor al pitjor; un altre toc, al revés) i tocant «Equip» es torna a l'ordre alfabètic. La columna de l'equip queda fixa i la resta es desplaça en horitzontal. Tocant un equip (aquí, a la classificació o al quadre) s'obre la seva pàgina de la pestanya Equips.
  - **Estadístiques de l'equip** a la competició (s'obren des de la llista de competicions de la pàgina de l'equip): balanç, estadístiques (victòries amb cada costat, durada, or per minut, kills i morts, objectius i «primers») i **estadístiques de cada jugador** (partides, KDA, K/M/A mitjans, participació en kills, CS i or per minut, visió i els campions que ha jugat amb el seu balanç), i els partits de l'equip.
  - Amb «Amaga els resultats» activat, la classificació, el quadre i les estadístiques de la taula d'equips s'amaguen fins que es toca «Mostra els resultats» (la llista d'equips es continua veient).
  - El backend ho calcula tot (`competitions.py`) i ho desa a `Competitions/{id}` cada cop que un partit comença o s'acaba una partida; les properes competicions surten a «Pròximes» des que GRID les anuncia, encara sense partits, amb les dates i les fases; `scripts/update_competitions.py` ho recalcula i completa els partits antics.
- **Seguir equips i competicions (punts 14 i 15):** botó **Segueix** a la pantalla d'una competició i a la d'un equip. Es reben les notificacions de tots els partits de les competicions i dels equips seguits (també sense compte; amb sessió iniciada es desen a `Users/{uid}.subscribedTeams` i `subscribedCompetitions`). Cada avís arriba **un sol cop** encara que se segueixi el partit i també l'equip o la competició: el backend l'envia amb una condició de FCM sobre els *topics* del partit, dels dos equips (`team-<id>`) i de la competició (`competition-<id>`).
- **Cara a cara (punt 12):** la targeta de cada partit pròxim diu el balanç dels dos equips en els seus enfrontaments anteriors («Cara a cara: GEN 2-1 BLG») o «Primer enfrontament». Amb «Amaga els resultats», «Cara a cara: toca per veure'l» fins que es toca. Compta també els partits antics (API de LoL Esports). El calcula el backend (`teams.head_to_head`) i el desa a `Matches/{id}.headToHead` quan es calculen les pàgines dels equips.
- **Seguint** (dins del Perfil: fila «Seguint» sota el compte; ja no és a la barra inferior, que queda amb Esports, Competicions, Equips i Perfil): tres blocs per ordre: **Competicions** (les seguides, que obren la competició), **Equips** (logotip, nom i la competició on juguen, amb la campaneta per deixar-los de seguir; tocant-los s'obre la pàgina de l'equip) i **Partits** (en directe, pròximament i resultats): els seguits amb la campaneta i també els dels equips i les competicions seguits.
- **Equips (punt 12 del full de ruta):** pestanya nova **Equips** a la barra inferior, entre Competicions i Perfil, amb tots els equips **classificats per regió** (LCK, LPL, LEC, LCS, LCP, CBLOL i, al final, «Altres regions») i uns xips a dalt per veure'n només una. Cada fila porta una franja amb el color de l'equip, el logotip, el codi i el nom, i a la dreta «EN DIRECTE» si juga ara o la data del pròxim partit; la campaneta si se segueix. Tocant-ne un s'obre la **pàgina de l'equip**:
  - Capçalera amb un degradat del color de l'equip (`colorPrimary` de GRID), el logotip, el codi, la regió i el balanç total en partits i partides (amagat amb «Amaga els resultats»), i el botó **Segueix**.
  - Cinc pestanyes: **Plantilla**, **Estadístiques**, **Detalls**, **Competicions** i **Partits**. A **Estadístiques**, les de l'equip a la competició (victòries, durada, costat blau i vermell, or per minut, kills i morts, torres, dracs i barons, i els «primers»); a **Detalls**, el nom, l'abreviatura, la regió, els colors, el balanç total i el pròxim i l'últim partit; a **Competicions**, les competicions on ha jugat (obren les seves estadístiques en aquella competició).
  - Pestanya **Plantilla** (la primera): les **estadístiques de cada jugador** a la competició (les que hi havia a la pàgina de l'equip de la competició: partides i victòries, KDA, K/M/A mitjans, participació en kills, CS i or per minut, visió i els campions amb el seu balanç), amb «Titular» (han jugat l'última partida) o «Suplent»; un desplegable a dalt («Competició») permet triar de quina competició es veuen les dades (per defecte, la més recent). Amb «Amaga els resultats», només els noms i les partides fins que es mostren. Si una competició no en té, la plantilla amb les partides i els campions més jugats. El mateix desplegable surt a Estadístiques i a Partits (que mostra només els partits d'aquella competició), i la competició triada és la mateixa a totes tres pestanyes. La pàgina de l'equip dins d'una competició té un enllaç a aquesta pàgina.
  - Pestanya **Partits**: l'historial de totes les competicions, separat en **En directe**, **Pròxims partits** i **Partits jugats** (el més recent primer), amb la mateixa targeta i campaneta que a Esports.
  - GRID (Open Access) no dona ni la regió ni la plantilla dels equips: la regió surt de la lliga regional que juga l'equip (quan n'hi hagi a GRID) o d'una taula amb els equips de Worlds 2026 (`regions.py`), i la plantilla, dels jugadors de les seves partides a la competició més recent. Els partits antics (API de LoL Esports) tenen uns altres ids d'equip: els ids amb el mateix codi s'ajunten en una sola pàgina (amb l'id de GRID i els altres com a `aliases`), de manera que l'historial i el balanç inclouen també els partits antics. El backend ho calcula (`teams.py`) i ho desa a `Teams/{teamId}` quan es programa, comença o s'acaba un partit de l'equip; a més, cada 6 hores demana a GRID el nom, el logotip i els colors actuals de tots els equips amb pàgina i recalcula les dels que han canviat; `scripts/update_teams.py` les crea o recalcula totes i esborra els duplicats. Els equips sense plantilla (els que només surten als partits antics, sense jugadors) no surten a la pestanya.

**Pendent**

- Revocar i regenerar les credencials que encara són a l'historial del repositori antic (vegeu [`docs/CANVIS.md`](docs/CANVIS.md)).
- Fer el desplegament definitiu del backend amb les credencials noves i comprovar-lo durant una jornada de competició real (amb GRID, quan Open Access hi afegeixi lligues; ara només té Worlds 2026).
- Afegir tests de la interfície de l'app (ara només hi ha tests unitaris de lectura de dades i de lligues).
- Més funcionalitats amb les dades de GRID (estadístiques per campió, MVP, i els colors dels equips al detall del partit (descartat de moment: caldria saber qui juga a cada costat)), una cronologia en forma d'eix de temps vertical, widgets per a la pantalla d'inici (pròxims partits i partits en directe) i, en últim lloc, la monetització (anuncis amb AdMob i una subscripció de 0,99 €/mes per treure'ls; vegeu [`docs/MODEL_DE_NEGOCI.md`](docs/MODEL_DE_NEGOCI.md)): vegeu el [full de ruta](docs/FULL_DE_RUTA.md).

## Arquitectura

```mermaid
flowchart LR
    API[GRID Open Access<br/>o API LoL Esports]
    subgraph AWS[AWS Lambda + EventBridge]
        A[GetScheduledMatches<br/>cada 6 h] --> B[MatchIsLiveScheduler]
        B --> C[MatchIsLive<br/>cada minut]
        C --> D[UpdateMatchState]
        D --> E[GameIsLive<br/>cada minut]
        E --> F[UpdateGameState<br/>cada minut]
        F --> D
    end
    API --> AWS
    AWS --> FS[(Firestore)]
    AWS --> FCM[Firebase Cloud Messaging]
    FS --> APP[App Android]
    FCM --> APP
```

| Lambda | Què fa |
|---|---|
| `GetScheduledMatches` | Recorre el calendari, desa els partits de les dues setmanes vinents (`state = scheduled`) i programa una regla *one-shot* una hora abans de cadascun. Si un partit canvia d'hora o d'equips, l'actualitza i el reprograma. També busca a GRID les properes competicions de les lligues seguides (tornejos que comencen els 180 dies vinents) i les desa a `Competitions` encara que no tinguin partits. Al final, demana a GRID les dades actuals (codi, nom, logotip i colors) dels equips amb pàgina i recalcula les pàgines dels que han canviat i les dels equips dels partits nous. |
| `MatchIsLiveScheduler` | Esborra la regla *one-shot* i afegeix el partit a la regla `MatchIsLive`. |
| `MatchIsLive` | Comprova cada minut si el partit ha començat; quan comença, el passa a `live` i invoca `UpdateMatchState`. Si al cap de 6 h no ha començat, deixa de vigilar-lo. |
| `UpdateMatchState` | Compta les victòries, envia el marcador i programa la partida següent, o tanca el partit (`completed`). Després recalcula la classificació i les estadístiques de la competició. |
| `GameIsLive` | Espera que hi hagi dades en directe de la partida i la crea. |
| `UpdateGameState` | Llegeix l'estat de la partida (GRID: 5 lectures per minut, una cada 12 s; LoL Esports: instantànies de 10 s), genera els esdeveniments, els desa i els envia. |

## Estructura del repositori

```
android/                 App Android (Kotlin, Jetpack Compose, Material 3)
  app/src/main/java/com/leagueoftext/app/
    data/                Models, lectura de Firestore, repositoris (partits, subscripcions, sessió, preferències)
    notifications/       Recepció de FCM i notificacions agrupades per partit
    ui/                  Pantalles: Esports, Competicions (classificació, estadístiques, equip), Equips (per regió i pàgina de l'equip), detall del partit, Seguint, Perfil; tema i components
backend/                 Backend en Python per a AWS Lambda
  src/leagueoftext/      Codi compartit (API, lògica de partit i de joc, Firestore, FCM, EventBridge)
    handlers/            Un mòdul per Lambda
  tests/                 Tests amb pytest (lògica i flux complet amb dobles en memòria)
  template.yaml          Plantilla d'AWS SAM (6 Lambdes, capa de dependències i rol IAM)
  scripts/               Migració del model antic, explorador de GRID, importació de partits ja jugats i càlcul de les competicions i dels equips
firebase/                Regles de seguretat i índexs de Firestore
docs/                    Documentació addicional
```

## Model de dades (Firestore)

| Ruta | Contingut |
|---|---|
| `Matches/{matchId}` | `headToHead` (als partits pròxims: enfrontaments anteriors i victòries de cada equip), `state` (`scheduled` · `live` · `completed`), `startTime`, `bestOf`, `league`, `blockName`, `teams` (amb GRID, també els colors de cada equip: `color` i `colorSecondary`), `score`, `winnerId`, `competition` / `competitionId`, `phase` i `teamIds` |
| `Matches/{matchId}/Games/{gameId}` | `number`, `state`, `winnerId`, equips, temps de joc, estadístiques en directe (`stats.blue`, `stats.red`; amb GRID, també `voidGrubs`, `plates` i, mentre dura el buff, `baronBuffUntil` / `elderBuffUntil` i l'or del baró, `baronPowerPlay`) i, amb GRID, el draft (`draft`) i els jugadors per posició (`players.blue`, `players.red`); `goldTimeline` (or de cada equip un cop per minut, per al gràfic d'or) i, en acabar, `firsts` (qui ha fet la primera sang, la primera torre, el primer drac i el primer baró) |
| `…/Games/{gameId}/Notifications/{seq}` | `type`, `text`, `playingTime`, `side`, i estadístiques i jugadors en aquell moment |
| `Players/{gridPlayerId}` | `name` i `role` (posició apresa dels objectes, per ordenar el draft i els jugadors) |
| `Competitions/{competitionId}` | Nom, dates, estat (`upcoming` · `ongoing` · `completed`), `live`, fase actual i, per a cada fase, el format (`swiss` · `groups` · `bracket`), la classificació (`standings`) i el quadre (`rounds`). Ho calcula el backend. Les competicions que surten de GRID porten `tournament` (id, logotip, dates i fases anunciades): les fases que encara no tenen partits hi surten buides i `upcoming` |
| `Competitions/{competitionId}/Teams/{teamId}` | Estadístiques de l'equip a la competició i de cadascun dels seus jugadors (`players`, amb els campions jugats) |
| `Teams/{teamId}` | Pàgina de l'equip: `aliases` (els altres ids del mateix equip, p. ex. els de l'API de LoL Esports), codi, nom, logotip, colors, regió (`region.id`: `lck` · `lpl` · `lec` · `lcs` · `lcp` · `cblol` · `other`), balanç total (`record`), plantilla (`roster`, amb `current` per als de l'última partida i els campions més jugats) i la competició d'on surt (`rosterCompetition`), competicions on ha jugat, `live` i les dates de l'últim i del pròxim partit, i `grid` (les dades actuals de l'equip a GRID, que tenen prioritat sobre les dels partits). Ho calcula el backend; l'historial de partits són els `Matches` amb `teamIds` que el contenen |
| `Users/{uid}` | `subscribedMatches`, `subscribedTeams` i `subscribedCompetitions` (només el pot llegir i escriure el mateix usuari) |

Si tens dades del model antic (`ScheduledMatches`, `LiveMatches`, `CompletedMatches`), copia-les amb `backend/scripts/migrate_legacy_collections.py` (per defecte fa una simulació; afegeix `--apply` per escriure). Si es talla, es pot tornar a executar i continua on era. L'app també sap llegir les notificacions antigues.

## Credencials

**Cap credencial no és al repositori** (el `.gitignore` les exclou). Cal proporcionar-les així:

| Credencial | On va | Com s'obté |
|---|---|---|
| `google-services.json` | `android/app/` | Consola de Firebase → Configuració del projecte → App Android. Per iniciar sessió amb Google ha d'incloure un client OAuth de tipus web (s'hi afegeix sol en activar el proveïdor Google a Authentication). |
| Clau del compte de servei de Firebase | AWS Secrets Manager (`FirebaseCredentialsSecretArn`) o, en local, `GOOGLE_APPLICATION_CREDENTIALS` | Consola de Firebase → Comptes de servei → Genera una clau privada |
| Clau de l'API de GRID | AWS Secrets Manager (`GridApiKeySecretArn`); en local, `GRID_API_KEY` al `.env` de l'arrel | Compte de Riot Games Open Access a grid.gg |
| Clau de l'API de LoL Esports (obligatòria amb `DATA_SOURCE=lolesports`; amb GRID, opcional, per als logotips de les lligues) | Paràmetre `LolEsportsApiKey` (variable `LOLESPORTS_API_KEY`) | Valor de la capçalera `x-api-key` de `esports-api.lolesports.com` |

## Posada en marxa

### App Android

1. Obre la carpeta `android/` amb una versió recent d'Android Studio que admeti AGP 9.5. Gradle descarrega sol el JDK 25 per al dimoni (`gradle/gradle-daemon-jvm.properties`).
2. Copia el teu `google-services.json` a `android/app/`.
3. A Firebase, afegeix l'empremta SHA-1 del teu certificat de debug (`./gradlew signingReport`) i activa Google a Authentication.
4. Executa la configuració `app`.

Sense `google-services.json` l'app compila igualment i mostra una pantalla que explica què falta.

Per veure l'app amb partits a Pròxims i En directe sense backend (captures, vídeos, proves de la interfície), posa `leagueoftext.mockData=true` a `android/gradle.properties`, sincronitza Gradle i executa la configuració de debug.

L'`applicationId` continua sent `com.example.tfg_salva` perquè el `google-services.json` del projecte original segueixi funcionant. Si registres una app nova a Firebase, canvia'l a `android/app/build.gradle.kts`.

### Firestore

```bash
cd firebase
firebase deploy --only firestore:rules,firestore:indexes
```

### Backend

Tests:

```bash
cd backend
python -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt
pytest
```

Desplegament amb AWS SAM:

```bash
cd backend
aws secretsmanager create-secret --name league-of-text/firebase --secret-string file://clau-firebase.json
aws secretsmanager create-secret --name league-of-text/grid --secret-string "<clau de GRID>"
sam build
sam deploy --guided   # demana GridApiKeySecretArn i FirebaseCredentialsSecretArn (DataSource per defecte: grid)
```

La plantilla crea les sis Lambdes (Python 3.12, x86_64), la capa amb `firebase-admin` i `requests`, el rol IAM i l'execució periòdica de `GetScheduledMatches`. Les altres regles d'EventBridge les creen i les desactiven les mateixes Lambdes, de manera que només s'executen mentre hi ha partits actius.

Variables opcionals: `DATA_SOURCE` (`grid` o `lolesports`, per defecte `grid`), `GRID_TITLE_ID` (si no, es consulta), `LEAGUES` (lligues separades per comes), `SCHEDULE_HORIZON_DAYS` (14), `COMPETITION_HORIZON_DAYS` (180, dies endavant que es busquen properes competicions), `WATCH_BEFORE_MINUTES` (60).

Per explorar l'API de GRID sense desplegar res: `python backend/scripts/grid_explore.py --help`. Amb `fields` es veuen els camps que es poden demanar d'un tipus (p. ex. `GamePlayerStateLol`), amb `cs <sèrie>`, els minions de cada jugador, amb `map <sèrie>`, les dades per al minimapa (posicions, rellotges de reaparició, habilitats i efectes actius de cada jugador), i amb `upcoming`, tots els partits futurs de LoL agrupats per competició, amb la lliga seguida a què pertanyen segons el backend i quins ja programa (els dels 14 dies vinents). Serveix per veure si GRID ha publicat competicions noves i si el backend les reconeixerà.

Per veure quines properes competicions trobaria `GetScheduledMatches` a GRID: `python backend/scripts/upcoming_competitions.py` (simulació, no escriu res); amb `--apply` les desa a `Competitions` sense programar cap partit.

Per importar a Firestore partits que ja s'han jugat (p. ex. el Mundial 2026): `python backend/scripts/import_grid_series.py` (simulació) i després amb `--apply`. Si GRID no respon a temps amb alguna sèrie, l'script la torna a provar, continua amb la resta i al final diu com repetir les que han fallat. Vegeu [`docs/GRID_API.md`](docs/GRID_API.md#importar-partits-ja-jugats). En acabar, l'script també calcula la classificació i les estadístiques de les competicions importades.

Per crear les pàgines dels equips (pestanya Equips) dels partits que ja hi havia a Firestore: `python backend/scripts/update_teams.py` (simulació, mostra la regió, el balanç i la plantilla de cada equip) i després amb `--apply`. Amb `--grid`, el nom, el logotip i els colors es demanen a GRID (com fa `GetScheduledMatches`). Els colors dels equips només hi són als partits desats des que es demanen a GRID: per tenir-los al Mundial 2026, torna a executar abans `import_grid_series.py --apply` (que ja actualitza els equips en acabar).

Per posar el logotip de la lliga als partits i a les competicions desats abans que el backend el desés: `python backend/scripts/update_league_logos.py` (simulació) i després amb `--apply`. Fa servir el torneig de GRID, l'API de LoL Esports (si hi ha `LOLESPORTS_API_KEY` al `.env`) i, si no, el logotip d'un altre partit de la mateixa lliga.

Per calcular les competicions dels partits que ja hi havia a Firestore (i afegir-los `competitionId`, `phase` i `teamIds`): `python backend/scripts/update_competitions.py` (simulació) i després amb `--apply`. Per tenir les estadístiques de primera sang, primera torre, primer drac i primer baró del Mundial 2026, torna a executar abans `import_grid_series.py --apply`.

## Tecnologies

- **App:** Kotlin 2.4.21, Jetpack Compose (BOM 2026.09.00, Compose 1.12, Material 3), Navigation Compose, ViewModel + StateFlow, Coil, Firebase Auth (Google amb Credential Manager), Firestore (memòria cau persistent) i Cloud Messaging. Interfície 100% Compose, sense layouts XML. `minSdk` 24, `compileSdk`/`targetSdk` 37. Idiomes: català, castellà i anglès.
- **Compilació:** Gradle 9.9.2 (dimoni sobre JDK 25), Android Gradle Plugin 9.5.3 amb Kotlin integrat (sense el plugin `kotlin-android`), catàleg de versions a `android/gradle/libs.versions.toml`.
- **Backend:** Python 3.12, `requests`, `firebase-admin`, `boto3`, AWS Lambda, Amazon EventBridge, AWS SAM. Dades: API GraphQL de GRID (Open Access) o API de LoL Esports.

## Limitacions conegudes

- **GRID (Open Access):** les dades en directe arriben amb 5 minuts de retard, el límit és de 6 lectures per minut per sèrie i de moment només hi ha Worlds 2026. No dona la posició (top, jungla…) dels jugadors, la regió ni la plantilla dels equips, ni els enllaços de les retransmissions.
- L'API de LoL Esports (alternativa) no és oficial ni està documentada i pot canviar sense avís.
- Els textos de les notificacions es generen al backend en anglès (la terminologia del joc és en anglès).
- Amb l'API de LoL Esports, si no diu qui ha guanyat una partida al cap d'uns minuts, el backend l'estima a partir de l'últim fotograma (inhibidors, torres, kills i or). GRID sempre indica el guanyador.

## Autor

Salva Mira Mori · Universitat de Barcelona
