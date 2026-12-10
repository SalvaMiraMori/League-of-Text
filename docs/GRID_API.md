# API de GRID (Riot Games Open Access): consultes per a Worlds

Guia pràctica per obtenir les dades de League of Legends de GRID, el proveïdor oficial de dades d'esports de Riot. De moment Open Access només té els partits de **Worlds 2026**; quan s'hi afegeixin lligues (LCK, LEC…) les mateixes consultes serveixen canviant el filtre de torneig.

Les consultes d'aquest document són també a [`backend/scripts/grid_explore.py`](../backend/scripts/grid_explore.py), que les executa i desa les respostes en JSON.

> **Estat (20/11/2026):** totes les consultes s'han executat amb la clau d'Open Access i funcionen per a LoL. Els valors reals que retorna GRID són a [Valors reals de LoL](#valors-reals-de-lol).

## Accés

| | |
|---|---|
| Documentació | https://docs.grid.gg/public/documentation (necessita JavaScript) |
| Autenticació | Capçalera `x-api-key: <clau>` a cada petició `POST` |
| Central Data (dades estàtiques) | `https://api-op.grid.gg/central-data/graphql` |
| Series State (estat de les sèries) | `https://api-op.grid.gg/live-data-feed/series-state/graphql` |
| GraphQL Playground | Pestanya «GQL Playground» de la documentació: s'hi enganxa la clau i es poden provar les consultes. El botó **Docs** mostra l'esquema sencer. |

Les URL amb `api-op` són les d'Open Access; les d'accés comercial són `api.grid.gg` i no funcionen amb la nostra clau.

**Què inclou Open Access:** Central Data i Series State. **No inclou** Series Events (WebSocket d'esdeveniments), File Download ni Stats Feed. Les dades en directe arriben amb **5 minuts de retard**.

### Límits

| API | Límit |
|---|---|
| Central Data | 20 peticions/minut |
| Series State | 180 peticions/minut en total i **6 per minut per sèrie** (una cada 10 s) |

Si es supera, l'API respon que cal esperar. `grid_explore.py` ja espaia les peticions.

**No es poden augmentar amb Open Access:** els límits més alts (Series State 1.200/minut i 75 per sèrie, Central Data 40/minut) són de l'accés comercial (Closed Platform). El backend fa 5 lectures per minut i sèrie durant una partida (segons 0, 12, 24, 36 i 48 de cada execució d'`UpdateGameState`, des del 9/12/2026; abans 4 cada 10 s, amb un forat de 30 s): igual d'espaiades i amb una petició de marge per sota del límit de 6 (vegeu [`FULL_DE_RUTA.md`](FULL_DE_RUTA.md#7-mapa-estructures-objectius-neutrals-i-jugadors)).

### On va la clau

Igual que la resta de credencials del projecte, **mai al repositori ni a l'app Android**:

- En local: fitxer `.env` a l'arrel del repositori (ja és al `.gitignore`) amb `GRID_API_KEY=...`, o variable d'entorn `GRID_API_KEY`.
- A AWS: secret de Secrets Manager (paràmetre `GridApiKeySecretArn` de la plantilla SAM), com la clau de Firebase. No es fa servir un paràmetre `NoEcho`: SAM no el desa a `samconfig.toml` i es perdria al desplegament següent.

L'app no ha de parlar mai directament amb GRID: llegeix de Firestore, com ara.

## Conceptes

| GRID | League of Text | Notes |
|---|---|---|
| **Title** | — | El joc. Cal l'id de League of Legends per filtrar. |
| **Tournament** | Lliga / torneig | Té jerarquia (`parent` / `children`): Worlds pot tenir fases com a fills. |
| **Series** | Partit (`Matches/{id}`) | Un enfrontament Bo1/Bo3/Bo5 entre dos equips. |
| **Game** | Partida (`Games/{id}`) | Cada partida d'una sèrie (`sequenceNumber` 1, 2, 3…). |
| **Team** / **Player** | Equip / jugador | Els ids són de GRID, diferents dels de l'API de LoL Esports. |

Central Data diu **quan i qui** juga (calendari, equips, format). Series State diu **què ha passat** (marcador, partides, estadístiques), tant en directe com un cop acabada la sèrie.

## 1. Trobar l'id de League of Legends

Central Data:

```graphql
query Titles {
  titles {
    id
    name
    nameShortened
  }
}
```

Apunta l'`id` de *League of Legends*: és el `titleId` de les consultes següents.

## 2. Trobar el torneig de Worlds

Central Data. El filtre de nom no distingeix majúscules:

```graphql
query Tournaments($name: String!, $after: String) {
  tournaments(
    first: 50
    after: $after
    filter: { name: { contains: $name } }
    orderDirection: ASC
  ) {
    totalCount
    pageInfo { hasNextPage endCursor }
    edges {
      node {
        id
        name
        nameShortened
        startDate
        endDate
        logoUrl
        titles { id name }
        parent { id name }
        children { id name }
      }
    }
  }
}
```

Variables: `{ "name": "World" }`.

Serveix per saber el nom exacte que fa servir GRID (p. ex. si és «World Championship 2026» o «Worlds 2026»), els ids i si les fases (Swiss, eliminatòries…) són tornejos fills.

## 3. Llistar les sèries de Worlds

Central Data. Equivalent a `GetScheduledMatches`:

```graphql
query TournamentSeries(
  $titleId: ID!
  $tournamentName: String!
  $from: String!
  $to: String!
  $after: String
) {
  allSeries(
    first: 50
    after: $after
    filter: {
      titleIds: { in: [$titleId] }
      types: [ESPORTS]
      tournament: { name: { contains: $tournamentName }, includeChildren: { equals: true } }
      startTimeScheduled: { gte: $from, lte: $to }
    }
    orderBy: StartTimeScheduled
    orderDirection: ASC
  ) {
    totalCount
    pageInfo { hasNextPage endCursor }
    edges {
      node {
        id
        startTimeScheduled
        updatedAt
        format { name nameShortened }
        tournament { id name nameShortened logoUrl parent { id name } }
        teams {
          scoreAdvantage
          baseInfo { id name nameShortened logoUrl colorPrimary colorSecondary }
        }
        streams { url }
        productServiceLevels { productName serviceLevel }
      }
    }
  }
}
```

Variables:

```json
{
  "titleId": "<id de LoL>",
  "tournamentName": "World",
  "from": "2026-09-01T00:00:00Z",
  "to": "2026-12-31T23:59:59Z"
}
```

- **Paginació:** com a màxim 50 resultats per pàgina. Si `hasNextPage` és `true`, torna a fer la consulta amb `after` = `endCursor`.
- **Filtre per ids:** un cop coneguts els ids del pas 2, és més precís filtrar per `tournament: { id: { in: ["<id>"] }, includeChildren: { equals: true } }` que pel nom.
- **Logotips i colors:** `logoUrl`, `colorPrimary` i `colorSecondary` dels equips poden substituir els logotips que ara es desen a Firestore.
- **Logotips de les lligues:** el backend demana també el `logoUrl` del torneig i del seu pare (`parent { id name logoUrl }`). Si tots dos són buits, fa servir el logotip de `getLeagues` de l'API de LoL Esports (`league_logos.py`).
- `productServiceLevels` indica si GRID té dades completes (`FULL`), parcials (`LIMITED`) o cap (`NONE`) de cada sèrie.
- No hi ha cap consulta que retorni «les sèries en directe ara». GRID recomana consultar Central Data cada 15–30 minuts buscant les sèries programades entre 4 hores abans i 1 hora després d'ara.

## 4. Marcador d'una sèrie

Series State. Lleugera, per a les llistes (Pròxims · En directe · Resultats) i per a `MatchIsLive` / `UpdateMatchState`:

```graphql
query SeriesResult($id: ID!) {
  seriesState(id: $id) {
    id
    version
    format
    started
    finished
    forfeited
    valid
    startedAt
    updatedAt
    duration
    teams { id name score won }
    games {
      id
      sequenceNumber
      started
      finished
      paused
      startedAt
      duration
      teams { id name side won }
    }
  }
}
```

Variables: `{ "id": "<id de la sèrie del pas 3>" }`.

- `started` / `finished` substitueixen la lògica actual per saber si un partit és `scheduled`, `live` o `completed`.
- `teams[].score` és el nombre de partides guanyades i `teams[].won` diu qui ha guanyat la sèrie. **Ja no cal endevinar el guanyador** a partir de l'últim fotograma, com fa ara `find_game_winner`.
- `games[].teams[].won` dona el guanyador de cada partida i `side` el costat (blau/vermell).
- `valid` és `false` si GRID ha detectat problemes amb les dades d'aquella sèrie.
- `duration` és una durada ISO 8601 (p. ex. `PT32M15S`).

## 5. Detall complet d'una sèrie

Series State. Per a la pantalla de detall i per a `UpdateGameState`:

```graphql
query SeriesDetail($id: ID!) {
  seriesState(id: $id) {
    id
    format
    started
    finished
    valid
    updatedAt
    teams {
      id
      name
      score
      won
      kills
      deaths
      players { id name kills deaths killAssistsGiven }
    }
    games {
      id
      sequenceNumber
      started
      finished
      paused
      startedAt
      duration
      titleVersion { name }
      clock { currentSeconds ticking }
      draftActions {
        sequenceNumber
        type
        drafter { id type }
        draftable { id type name }
      }
      structures { id type side teamId destroyed currentHealth maxHealth }
      nonPlayerCharacters { id type side alive respawnClock { currentSeconds } }
      teams {
        id
        name
        side
        won
        kills
        deaths
        netWorth
        firstKill
        structuresDestroyed
        objectives { id type completionCount completedFirst }
        unitKills { unitName count }
        multikills { numberOfKills count }
        ... on GameTeamStateLol {
          totalMoneyEarned
          moneyDifference
          experiencePoints
          damageDealt
          visionScore
          baronPowerPlays { id value }
        }
        players {
          id
          name
          participationStatus
          character { id name }
          kills
          deaths
          killAssistsGiven
          netWorth
          firstKill
          inventory { items { id name quantity } }
          multikills { numberOfKills count }
          ... on GamePlayerStateLol {
            roles { id }
            alive
            currentHealth
            maxHealth
            experiencePoints
            totalMoneyEarned
            damageDealt
            visionScore
            kdaRatio
            killParticipation
          }
        }
      }
    }
  }
}
```

L'API és la mateixa per a tots els jocs: els camps comuns (kills, morts, or…) es demanen directament i els propis de LoL van dins de `... on GameTeamStateLol` i `... on GamePlayerStateLol`. A nivell de sèrie no hi ha tipus propi de LoL, només els camps comuns. Treu els camps que no facis servir: la resposta serà més petita i més ràpida.

### Correspondència amb les notificacions de l'app

Open Access no té l'API d'esdeveniments, de manera que els esdeveniments es continuen generant **comparant dos estats consecutius**, com ara amb els fotogrames de `livestats`:

| Notificació actual | D'on surt a Series State |
|---|---|
| Primera sang | `games[].teams[].firstKill` (i `players[].firstKill` per saber qui) |
| Kills / marcador | `games[].teams[].kills` i `players[].kills` |
| Multikills | `multikills[]`: `numberOfKills` (2 = doble, 3 = triple…) i `count`. Quan un `count` puja, hi ha hagut una multikill. |
| Torres i inhibidors | `objectives[]`: `destroyTower`, `destroyFortifier` (i `structures[]` per saber quina estructura) |
| Dracs, baró, herald… | `objectives[]`: `slay…Drake`, `slayElderDragon`, `slayBaron`, `slayRiftHerald` |
| Pauses | `games[].paused` |
| Resultat de la partida | `games[].finished` + `games[].teams[].won` |
| Resultat del partit | `finished` + `teams[].won` / `teams[].score` |
| Temps de joc | `games[].clock.currentSeconds` |
| Or | `netWorth`, `totalMoneyEarned`, `moneyDifference` |

Els valors concrets de `type` (que no són a la documentació) són a la secció següent.

### Draft

`draftActions` dona els bans i picks per ordre (`sequenceNumber`). `drafter.id` és l'equip i `draftable.name` el campió. El campió de cada jugador també surt a `players[].character.name`.

- `sequenceNumber` arriba com a **text** (`"1"`…`"20"`): cal convertir-lo a número per ordenar.
- `draftable.id` és el mateix que `players[].character.id`: així es relaciona cada pick amb el jugador.
- Implementat a `grid.draft_from_game()`: es desa a `Games/{id}.draft` i genera la notificació `draft` (vegeu [`FULL_DE_RUTA.md`](FULL_DE_RUTA.md#1-draft-en-directe)).
- **Posicions:** `players[].roles` és buit, però els objectes la delaten: cada posició rep una recompensa de missió (`Top Lane Quest Reward`, també dins de `Unleashed Teleport (Top Lane Quest Reward)`; `Jungle Quest Reward`; `Mid Lane Quest Reward`; `Support Quest Reward`). L'ADC no en té cap als objectes. No tots els suports porten la recompensa, però sí l'objecte de suport (`Celestial Opposition`, `Dream Maker`, `Bloodsong`…). Lògica a `positions.py`.
- **Icones:** GRID no en dona. Surten de Data Dragon (`https://ddragon.leagueoflegends.com/cdn/<parxe>.1/img/champion/<id>.png`); l'id es busca per nom a `champion.json` de la mateixa versió (`champions.py`).

### Jugadors

Implementat a `grid.players_from_game()` i `Game.update_players()`: es desa a `Games/{id}.players` i a cada notificació (vegeu [`FULL_DE_RUTA.md`](FULL_DE_RUTA.md#2-taula-de-jugadors)). Camps que es fan servir de cada jugador:

| Camp | A l'app | Notes |
|---|---|---|
| `kills`, `deaths`, `killAssistsGiven` | K/M/A | |
| `totalMoneyEarned` | Or total | |
| `netWorth` | Or actual (només en directe) | Una mica menys que l'or total (14 000 contra 14 620) |
| `experiencePoints` | Nivell | GRID no dona el nivell: es calcula amb la taula de LoL (`level_from_xp`). L'experiència continua pujant passat el 18 (24 850). |
| `inventory.items[].name` | Objectes | Inclou el talismà i la recompensa de missió de posició, que no es mostra. Icones d'`item.json` de Data Dragon. |
| `unitKills` (`minion` + `neutralMinion`) | CS | Comprovat amb `grid_explore.py fields`: existeix a `GamePlayerStateLol`. Els `ward` no compten. |
| `kdaRatio` | KDA | (K + A) / M; amb 0 morts, K + A (Ruler 7/0/8 → 15,0) |
| `killParticipation` | Participació | Percentatge (0-100) amb decimals: 78.947… |
| `visionScore` | Visió | Amb decimals: 42.624… |
| `alive`, `currentHealth`, `maxHealth` | Viu/mort i vida (només en directe) | Al final de la partida, els de l'equip perdedor surten morts amb vida 0 |
| `respawnClock.currentSeconds` | Temps per reaparèixer (només en directe, si és mort) | `respawnIn` a Firestore; surt al costat del nivell a «Draft i jugadors» |
| `multikills[]` | Multikills (només en directe) | |
| `damageDealt` | — | **No es fa servir:** inclou monstres i estructures (Canyon 381k, Chovy 224k) |

## Valors reals de LoL

Extrets de les respostes reals de Worlds 2026 (`worlds_series.json` i la final, sèrie `3012986`, Gen.G 1-3 BLG). Cap d'aquests valors no és a la documentació de GRID.

### Tornejos de Worlds 2026

```
Worlds
└─ 831629  Worlds - 2026                  (15/10 → 15/11)
   ├─ 831630  Worlds - 2026 (Play-Ins)  →  831631  Worlds - 2026 (Play-Ins: Play-Ins)
   ├─ 831632  Worlds - 2026 (Swiss)     →  831633  Worlds - 2026 (Swiss: Swiss)
   └─ 831634  Worlds - 2026 (Knockouts) →  831635  Worlds - 2026 (Knockouts: Knockouts)
```

- Les sèries pengen del tercer nivell («X: X»). Amb `includeChildren` sobre `Worlds - 2026` surten les **46 sèries**: 6 de Play-Ins, 33 de la fase suïssa i 7 d'eliminatòries (20 Bo1, 13 Bo3, 13 Bo5).
- La fase es pot treure del nom del torneig (el text entre parèntesis) i fer-la servir com a `blockName`.
- Totes les sèries tenen `liveDataFeed: FULL`. `streams` és buit a totes: GRID no dona els enllaços de les retransmissions.
- Els equips porten `logoUrl` (CDN de GRID), `colorPrimary`, `colorSecondary` i `nameShortened` (p. ex. `C9`).
- El format és `Bo5` a Central Data i `best-of-5` a Series State.

### `objectives[].type` (per equip i partida)

| Valor | Què és | Notificació |
|---|---|---|
| `slayDragon` | Total de dracs, **inclòs l'Elder** | — (fer servir els específics) |
| `slayOceanDrake`, `slayCloudDrake`, `slayMountainDrake`, `slayHextechDrake`, `slayChemtechDrake` | Drac elemental de cada tipus. L'infernal no ha sortit a la final: probablement és `slayInfernalDrake`, però cal confirmar-ho amb una altra sèrie. | Drac |
| `slayElderDragon` | Drac ancestral | Drac (Elder) |
| `slayBaron` | Baró Nashor | Baró |
| `slayRiftHerald` | Herald | Herald |
| `slayVoidGrub` | Larves del Buit | Larves (amb la quantitat) i fila «Larves» del resum |
| `slayRiftScuttlerTop`, `slayRiftScuttlerBot` | Crancs del riu | — |
| `destroyTower` | Torre | Torre |
| `destroyFortifier` | **Inhibidor** | Inhibidor |
| `destroyNexus` | Nexe (`completionCount` 1 a l'equip guanyador) | Resultat |
| `destroyTurretPlateTop1`… `Mid3`, `Bot3` | Trams de vida de cada torre (carril + número de torre), 5 per torre. Només els de les torres exteriors (`…1`) fins al minut 14 són plaques reals: després continuen comptant (la final acaba amb 15 a cada equip) | Fila «Plaques» del resum (exteriors fins al minut 14) |
| `increaseLevel` | Pujades de nivell sumades de tot l'equip | — |

- `completionCount` és acumulatiu: quan puja entre dues lectures, ha passat l'esdeveniment.
- `completedFirst: true` marca que aquest equip ho ha fet primer (primer drac, primera torre, primer baró…).

### `structures[]`

- `type`: `tower`, `fortifier` (inhibidor) i `base` (nexe).
- `side` és el **propietari** de l'estructura (`blue` / `red`), no qui l'ha destruïda. `destroyed: true` + `side: red` vol dir que l'ha destruïda el blau.
- **L'`id` diu quina estructura és** (comprovat el 9/12/2026): `blue-turret-top-1` (exterior), `-top-2` (interior), `-top-3` (de l'inhibidor), `blue-turret-base-1` i `-base-2` (nexe), `blue-inhibitor-top|mid|bot`, `blue-nexus`; el mateix amb `red-`. 30 estructures per partida.
- `maxHealth`: torre exterior 5.000, interior 3.600, de l'inhibidor i del nexe 3.300, inhibidor 3.300, nexe 5.500. `currentHealth` és la vida en aquell moment.
- `position { x y }` (comprovat el 9/12/2026 amb `grid_explore.py map`): unitats del joc, origen a la base blava. `blue-turret-top-1` (981, 10441), `red-turret-top-1` (4318, 13875), `blue-nexus` (1572, 1678), `red-nexus` (13243, 13235).
- `respawnClock.currentSeconds`: un inhibidor destruït diu quan torna (280 s).

### Mapa i jugadors (camps per al minimapa)

Comprovat el 9/12/2026 amb `grid_explore.py map 3012986` (quarta partida de la final):

| Camp | Valor real |
|---|---|
| `games[].map` | `name: Summoner's Rift`, `bounds: min (0, −300), max (15000, 14700)` |
| `players[].position` | 10/10 jugadors. Els morts surten on han mort, no a la font |
| `nonPlayerCharacters[].position` | 14/15 (Atakhan sense posició quan no ha sortit). Cada monstre al seu fossat |
| `players[].respawnClock.currentSeconds` | Segons per reaparèixer si és mort (61, 11, 4…) |
| `players[].statusEffects[].name` | `Hand of Baron` als jugadors amb el buff del baró |
| `players[].abilities[]` | `{id: "aurora-r", ready: false}`: Q, W, E i R; sense encanteris d'invocador. Només `ready`: no hi ha temps de recàrrega |
| `players[].forwardPercentage` | Percentatge del temps al camp contrari (12-45) |

Implementat a `grid.map_from_game()` i `Game.update_map()`: es desa a `Games/{id}.map` i a cada notificació (vegeu [`FULL_DE_RUTA.md`](FULL_DE_RUTA.md#7-mapa-estructures-objectius-neutrals-i-jugadors)). `abilities`, `statusEffects` i `forwardPercentage` no es demanen al backend.

### Altres camps

| Camp | Valor real |
|---|---|
| `teams[].side` | `blue` / `red` (en minúscula) |
| `teams[].firstKill` | `true` a l'equip que ha fet la primera sang |
| `multikills[]` | `{numberOfKills: 2, count: 3}` = 3 dobles. Només hi surten les multikills que han passat. |
| `unitKills[].unitName` | `minion`, `neutralMinion`, `ward` (no inclou dracs ni baró: per a això, `objectives`) |
| `nonPlayerCharacters[].type` | `ATierNPC`, `BTierNPC`, `STierNPC` (genèrics) |
| `nonPlayerCharacters[].id` | **Diu quin monstre és:** `baron`, `riftHerald`, `elderDragon`, `infernalDrake`, `oceanDrake`, `cloudDrake`, `mountainDrake`, `hextechDrake`, `chemtechDrake`, `voidGrub1`-`3`, `riftScuttlerTop`, `riftScuttlerBot`, `thornboundAtakhan` |
| `nonPlayerCharacters[].respawnClock.currentSeconds` | Segons per tornar a sortir (al final del primer joc de la final: `baron` 243, `elderDragon` 177). 0 si és viu o no tornarà a sortir |
| `draftActions[]` | 20 per partida. `type`: `ban` / `pick`; `drafter.type`: `team` (l'`id` és el de l'equip); `draftable.type`: `character`, `name`: nom del campió |
| `players[].character.name` | Nom del campió (`Olaf`) |
| `players[].roles` | **Buit**: GRID no dona la posició (top, jungla…). Es dedueix dels objectes (vegeu [Draft](#draft)). |
| `players[].inventory.items[].name` | Noms d'objectes en anglès, en un ordre que no és el dels forats (el talismà pot sortir enmig) |
| `players[].damageDealt` | Dany total, **inclosos monstres i estructures** (els junglers en tenen més que ningú) |
| `players[].experiencePoints` | Experiència acumulada; no hi ha camp de nivell |
| `titleVersion.name` | Versió del joc (`16.20`) |
| `games[].duration` | ISO 8601 **amb decimals** (`PT38M55.481S`) |
| `games[].clock.currentSeconds` | Segons de joc (2336 en una partida de 38:55) |
| `baronPowerPlays[].value` | Diferència d'or aconseguida amb cada baró |

## Competicions futures

```powershell
python scripts/grid_explore.py upcoming            # pròxims 90 dies
python scripts/grid_explore.py upcoming --days 180 --out futurs.json
```

Llista tots els partits de LoL programats a GRID, de qualsevol torneig, agrupats per competició. Per a cada competició diu:

- **la lliga seguida** a què pertany segons el backend (`grid.league_for` i `LEAGUES`), o un avís si no és de cap: aquests partits `GetScheduledMatches` no els programarà;
- **el nom de la competició** que veuria l'app (`competitions.competition_for`, p. ex. «LCK 2027»);
- quins partits **ja programa el backend** (els dels 14 dies vinents).

Si surt una competició amb un nom que no comença pel de la lliga, o una de segona divisió classificada com a lliga principal (p. ex. un «LCK Challengers» marcat com a `LCK`), cal ajustar `league_for` abans que comenci.

## Properes competicions

`GetScheduledMatches` també desa a `Competitions/{id}` les competicions que GRID ja ha anunciat però que encara no tenen partits (o no dins dels 14 dies del calendari), perquè l'app les mostri a «Pròximes». Lògica a `grid.upcoming_competitions()`, `competitions.upcoming_competition()` i `store.save_upcoming_competition()`.

1. **Una consulta `tournaments` per lliga** de `LEAGUES` (filtre `name: { contains: "LCK" }`, la mateixa que el [pas 2](#2-trobar-el-torneig-de-worlds)): 6 peticions de Central Data cada 6 hores, com a molt 4 pàgines per lliga. Si una lliga falla (p. ex. per límit de peticions), es continua amb les altres.
2. **Filtres:** el torneig ha de ser de LoL (`titles`), el nom ha de començar pel de la lliga (`league_for`: «Road to MSI» no compta) i la competició no s'ha d'haver acabat ni començar més enllà de `COMPETITION_HORIZON_DAYS` (180 dies).
3. **Agrupació:** tots els nivells de l'arbre (`LCK - 2027`, `LCK - 2027 (Cup)`, `LCK - 2027 (Cup: Groups)`) donen la mateixa competició (`competition_for` treu el parèntesi → `lck-2027`), la mateixa que tindran després els partits. Els tornejos **sense fills són les fases**: el seu id és el `phase.id` que portaran els partits i el nom, `nameShortened`.
4. **Dates:** `startDate` i `endDate` (només el dia) es desen com a `…T00:00:00Z` i `…T23:59:59Z`.

Què es desa:

| La competició… | `Competitions/{id}` |
|---|---|
| no té cap partit desat | Document fet del torneig: nom, lliga amb el logotip de GRID, dates, `state: upcoming` (o `ongoing` si la data d'inici ja ha passat), fases buides (`matches: 0`, sense classificació) i `tournament`. Només s'escriu si ha canviat. |
| ja té partits | Només s'hi afegeix `tournament` (si ha canviat) i es recalcula amb `refresh_competition`, que hi afegeix les fases que encara no tenen partits (p. ex. les eliminatòries mentre es juga la fase suïssa), el logotip i la data final del torneig. Si s'han jugat tots els partits publicats però queden fases, la competició continua `ongoing`. |

`refresh_competition` conserva sempre el camp `tournament`, de manera que les fases futures no es perden quan comença o s'acaba un partit.

Per provar-ho en local sense la Lambda: `python scripts/upcoming_competitions.py` (simulació: mostra les competicions, les dates i les fases) i `--apply` per desar-les.

> **Pendent de comprovar** amb dades reals quan GRID publiqui les lligues de 2027: el format de `startDate` / `endDate` (s'accepten el dia sol o una data ISO completa) i que els noms dels tornejos de la LCK, la LEC… segueixin el patró de Worlds.

## Dades dels equips

Les pàgines d'equip (`Teams/{id}`) agafen el codi, el nom, el logotip i els colors del partit més recent de l'equip. Si GRID els canvia (un canvi de nom o de logotip a mitja temporada), sense res més no arribarien a la pàgina fins al pròxim partit. Per això `GetScheduledMatches` els demana a GRID cada 6 hores:

1. **Quins equips:** els ids de tots els documents de `Teams` (els àlies de l'API de LoL Esports no es demanen). Una sola lectura de Firestore, que només porta el camp `grid` (`store.stored_grid_teams()`).
2. **Consulta:** Central Data no té cap consulta de diversos equips per id, així que se'n demanen 25 per petició, cada un amb un àlies (`grid.get_teams()`):

   ```graphql
   query Teams {
     t0: team(id: "47558") { id name nameShortened logoUrl colorPrimary colorSecondary }
     t1: team(id: "356") { id name nameShortened logoUrl colorPrimary colorSecondary }
   }
   ```

   Amb uns 30 equips són 2 peticions. Si GRID no coneix algun id, es fan servir les dades dels altres (`graphql_partial()`); si falla una petició sencera, només se'n perden els seus equips.
3. **Què canvia:** es compara amb el camp `grid` desat i només es recalculen les pàgines dels equips que han canviat (`teams.grid_team_changed()`). Les dades de GRID tenen prioritat sobre les dels partits (`teams.apply_grid_team()`) i es desen a `grid`, perquè no es perdin quan la pàgina es recalcula en començar o acabar un partit.

Els partits no es tornen a escriure: els pròxims ja s'actualitzen sols des del calendari, i els acabats conserven el nom i el logotip que tenia l'equip quan es van jugar.

Per provar-ho en local: `python scripts/update_teams.py --grid` (simulació) i `--grid --apply`.

> **Pendent de comprovar** amb l'API real: que `team(id:)` existeix a Central Data amb aquests camps (els mateixos que `baseInfo` de les sèries) i com respon GRID a un id que no coneix (`null` o un error per a aquell camp; tots dos casos estan coberts).

## Primeres proves

Des de `backend/`, amb la clau al `.env`:

```bash
python scripts/grid_explore.py titles
python scripts/grid_explore.py tournaments --name World
python scripts/grid_explore.py series --title-id <id de LoL> --tournament World --out worlds_series.json
python scripts/grid_explore.py result <id d'una sèrie>
python scripts/grid_explore.py detail <id de la final> --out worlds_final.json
python scripts/grid_explore.py fields GamePlayerStateLol   # camps que es poden demanar d'un jugador
python scripts/grid_explore.py cs <id d'una sèrie>         # minions (CS) per jugador, si GRID els dona
```

Per al minimapa, `python scripts/grid_explore.py map <sèrie> --out mapa.json` demana els camps de l'esquema que encara no es fan servir: `position` de jugadors, estructures i monstres, `map.bounds`, `respawnClock` de jugadors i estructures, `abilities`, `statusEffects` i `forwardPercentage`, i diu quants arriben plens. Amb la final, arriben tots plens (vegeu [Mapa i jugadors](#mapa-i-jugadors-camps-per-al-minimapa)).

Comprovat el 20/11/2026: `series` retorna les 46 sèries de Worlds, Series State funciona per a LoL amb la clau d'Open Access i tots els camps de les consultes existeixen. Els únics que surten buits són `streams` i `players[].roles`.

Les respostes JSON (`worlds_series.json`, `worlds_final.json`) són dades de GRID: millor no pujar-les al repositori.

## Importar partits ja jugats

`backend/scripts/import_grid_series.py` llegeix l'estat final de cada sèrie i la desa a Firestore amb el mateix format que el backend en directe (`Matches`, `Games` i notificacions), sense enviar cap notificació push. Els partits surten a «Resultats» i al detall de l'app.

```powershell
cd backend
pip install -r requirements.txt
$env:GOOGLE_APPLICATION_CREDENTIALS = "C:\Users\salva\claus\firebase.json"
python scripts/import_grid_series.py            # simulació: mostra què importaria
python scripts/import_grid_series.py --apply    # escriu a Firestore
```

- Per defecte importa el torneig «Worlds - 2026» (`--tournament`, `--from`, `--to` per a uns altres; `--series <id>` per a sèries concretes).
- La clau de GRID es llegeix del `.env`. Es pot tornar a executar: els documents tenen els mateixos ids (`3012986`, `3012986-1`…).
- **Si GRID tarda a respondre:** l'script espera fins a 60 s cada resposta (el backend en directe, 20 s) i torna a provar cada sèrie un cop més al cap de 30 s. Si tot i així no respon, l'omet, continua amb les altres i al final mostra l'ordre per repetir només les que han fallat (`--series <id> …`).
- **Cronologia:** GRID només dona l'estat final, de manera que cada joc té l'inici i el final (amb la durada real) i les estadístiques finals (kills, or, torres, dracs, barons, inhibidors). No es reconstrueixen les kills ni els objectius un per un, perquè no se sap quan van passar.
- **Duplicats:** si a Firestore ja hi ha el mateix enfrontament amb un altre id (p. ex. desat per l'API de LoL Esports), l'script l'avisa. Amb `--delete-duplicates` esborra l'antic.
- Lògica a `backend/src/leagueoftext/backfill.py` (tests a `tests/test_backfill.py`).

## Integració al backend

Implementada a `backend/src/leagueoftext/grid.py` (versió 2.2). La font de dades es tria amb `DATA_SOURCE` (`grid` per defecte, o `lolesports`).

`grid.py` exposa les mateixes funcions que `lolesports.py` i retorna les dades amb la mateixa forma, així que `Match`, `Game`, Firestore i l'app no canvien:

| Lambda | Funció de `grid.py` | Consulta |
|---|---|---|
| `GetScheduledMatches` | `iter_schedule_events()` | `allSeries` (des de fa 1 dia fins a l'horitzó), cada 6 h |
| `GetScheduledMatches` | `upcoming_competitions()` | `tournaments` (una consulta per lliga de `LEAGUES`), cada 6 h: vegeu [Properes competicions](#properes-competicions) |
| `GetScheduledMatches` | `get_teams(ids)` | `team(id:)` de cada equip amb pàgina, 25 per petició, cada 6 h: vegeu [Dades dels equips](#dades-dels-equips) |
| `MatchIsLive` | `get_live_event(id)` | `seriesState`: `started` i no `finished`; després `series(id)` per als equips |
| `GameIsLive` | `get_game_window(id)` | `seriesState`: el joc amb aquest `sequenceNumber` ha començat |
| `UpdateGameState` | `get_game_window(id, previous_frame=…)` | `seriesState` 5 vegades per execució, cada 12 s (cap lectura passats 50 s) |
| `UpdateGameState` | `find_game_winner()` | `games[].teams[].won` (reaprofita l'última lectura) |

Decisions:

- **Ids de joc sintètics** `<sèrie>-<número>` (p. ex. `3012986-2`): GRID no dona els ids dels jocs fins que comencen, i `Match` els necessita des del calendari.
- **Lliga**: el nom del torneig ha de començar pel nom d'una lliga de `LEAGUES` («Worlds - 2026 (Swiss: Swiss)» → `Worlds`). La fase (`blockName`) és el `nameShortened` del torneig («Swiss», «Knockouts»).
- **Fotograma**: cada lectura es converteix en un fotograma de `livestats` (`towers` = `destroyTower`, `inhibitors` = `destroyFortifier`, `barons` = `slayBaron`, `dragons` a partir dels `slay…Drake`). Porta també `clockSeconds` (temps de joc de GRID) i els comptadors de multikills, que `Game` fa servir quan hi són.
- **Ordre dels dracs**: GRID només dona quants n'hi ha de cada tipus. Es conserva l'ordre dels ja coneguts i els nous s'afegeixen al final; si en una mateixa lectura n'apareixen dos de tipus diferents, s'ordenen per tipus.
- **Jugadors**: els `participantId` (1-5 blau, 6-10 vermell) surten d'ordenar els jugadors per id de GRID, perquè siguin estables entre lectures.

Diferències amb l'API de LoL Esports:

- **Retard de 5 minuts** a les dades en directe d'Open Access.
- **5 lectures per minut** com a molt (el límit és 6 per sèrie). Si en una lectura han passat diverses coses, es notifiquen totes de cop.
- **Inici tardà**: si `GameIsLive` veu el joc quan ja fa estona que ha començat, `Game.start` compara el primer fotograma amb un joc a zero i anuncia el que s'havia perdut. Les kills es donen totals per jugador; la primera sang i la primera torre només s'atribueixen si GRID diu qui les va fer (`firstKill`, `completedFirst`). Si s'havien perdut més de 5 esdeveniments, no s'envien un per un: l'avís d'inici diu «… is already in progress (25:00).» i porta les estadístiques.
- **Lligues**: de moment Open Access només té Worlds 2026. Quan s'afegeixin la LCK, la LEC… cal comprovar que els noms dels tornejos comencen pel de la lliga.

## Funcionalitats futures

Les propostes de funcionalitats noves que aprofiten aquestes dades (draft, taula de jugadors, gràfic d'or, estadístiques del torneig…) són a [`FULL_DE_RUTA.md`](FULL_DE_RUTA.md).

## Referències

- Documentació de l'API: https://docs.grid.gg/public/documentation/api-documentation/getting-started/overview
- Referència de Central Data: https://docs.grid.gg/public/documentation/api-reference/central-data-feeds/central-data-feed-api
- Referència de Series State: https://docs.grid.gg/public/documentation/api-reference/live-data-feed/api-reference-series-state-api
- Paginació, límits i errors: https://docs.grid.gg/public/documentation/api-reference/getting-started/graphql
- Endpoints d'Open Access: https://grid.helpjuice.com/3673199
- Límits per producte: https://grid.helpjuice.com/en_US/client-help/rate-limits-for-products
- Sèries en directe: https://grid.helpjuice.com/en_US/client-help/can-i-get-a-list-of-series-that-are-currently-live
