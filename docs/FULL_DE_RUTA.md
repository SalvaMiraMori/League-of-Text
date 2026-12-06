# Full de ruta: noves funcionalitats amb GRID

Idees de funcionalitats que es poden fer amb les dades que ja dona l'API de GRID (Open Access), tant per al seguiment en directe com per a les partides acabades. Les consultes i els valors reals de GRID són a [`GRID_API.md`](GRID_API.md).

> **Estat (5/12/2026):** implementades la 1 (draft en directe), la 2 (taula de jugadors), la 3 (gràfic d'or), la 4 (objectius secundaris, 5/12/2026) i la part de jugadors de la 9 (resum de la partida). La resta són propostes (afegides el 4/12/2026: la 14 i la 15, subscripció a equips i competicions, i la 16, cronologia visual; el 5/12/2026, la [monetització](#monetització), que ha de ser sempre l'última tasca).

## Punt de partida

Ara mateix [`grid.py`](../backend/src/leagueoftext/grid.py) converteix cada lectura de Series State en un fotograma de `livestats` i només en conserva una part: kills, or, torres, inhibidors, barons i dracs per equip, i la cronologia d'esdeveniments. La consulta `SeriesDetail` ja porta molts més camps (draft, jugadors, objectes, objectius secundaris…) que es descarten. **La majoria de propostes no necessiten cap consulta nova a GRID**, només desar i mostrar dades que ja arriben.

Llegenda d'esforç: **baix** (camp ja a la consulta, només desar-lo i mostrar-lo) · **mitjà** (cal lògica nova o un canvi al model de Firestore) · **alt** (scripts per lots, càlculs agregats o pantalles noves).

## Partides en directe

| # | Funcionalitat | Dades de GRID | Esforç |
|---|---|---|---|
| 1 | Draft en directe ✅ | `draftActions`, `titleVersion` | Baix |
| 2 | Taula de jugadors ✅ | `players[]` (`GamePlayerStateLol`) | Baix |
| 3 | Gràfic de diferència d'or ✅ | `totalMoneyEarned` de cada equip | Mitjà |
| 4 | Objectius secundaris i «primers» ✅ | `objectives[]`, `completedFirst` | Baix |
| 5 | Ànima de drac | `dragonTypes` (ja desat) | Baix |
| 6 | Valor del baró | `baronPowerPlays[].value` | Baix |
| 7 | Mapa d'estructures | `structures[]` | Mitjà |
| 8 | Preferències de notificació | — (app) | Mitjà |

### 1. Draft en directe

`draftActions` dona els 20 bans i picks per ordre (`sequenceNumber`) i `titleVersion.name` el parxe.

- Pantalla de draft amb els bans i picks de cada equip, que es van omplint.
- Notificació «Draft complet: T1 juga Azir, Lee Sin…» abans que la partida es mogui.
- Mostrar el parxe al detall de la partida.

**Implementat (2/12/2026):**

- **Backend:** `grid.draft_from_game()` converteix `draftActions` en `draft{patch, complete, blue{teamId, bans[{champion, image}], picks[{champion, image, player, playerId, role}]}, red{…}, actions[…]}`. El jugador de cada pick es busca a `players[].character.id`. Es desa a `Games/{id}.draft` a cada lectura (en directe es va omplint).
- **Icones dels campions:** `image` és la icona de Data Dragon (`https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/LeeSin.png`). La versió és el parxe de GRID amb `.1`, i l'id del campió (que no sempre és el nom: `Wukong` → `MonkeyKing`) surt de `champion.json` d'aquella versió, baixat un cop per versió (`champions.py`). Si Data Dragon no respon, l'id es dedueix del nom amb una llista d'excepcions.
- **Ordre per posició:** els picks de cada equip surten com top, jungla, mid, ADC i suport (camp `role`), tant a l'app com a la notificació. GRID no dona la posició, així que es dedueix (`positions.py`):
  1. dels objectes del jugador en aquella partida: recompenses de missió («Top Lane Quest Reward», «Jungle…», «Mid…», «Support…»), objecte de suport (World Atlas… Celestial Opposition, Dream Maker…) i mascota del jungla;
  2. de la posició que ja se'n sabia d'altres partides (`Players/{idGRID}.role`, que el backend aprèn i desa sol);
  3. per eliminació (l'ADC no té recompensa pròpia: és el que queda).

  Els picks que no es poden situar ocupen les posicions lliures per ordre de pick, sense `role`. Durant el draft d'un equip que el backend no ha vist mai, l'ordre és el de pick fins que surten els objectes. Comprovat amb els 4 jocs de la final, també amb picks «flex» (Viper amb Ziggs i Taliyah d'ADC, Kiin amb Vayne i Aurora de top).
- **Notificació:** una sola, tipus `draft`, quan tots dos equips tenen els 5 picks i se sap qui juga cada campió (o, si GRID encara no ho diu, quan el rellotge de joc ja corre). Surt a 00:00, abans de «has just started» si arriben a la mateixa lectura, i sense la línia de marcador:
  `Draft complete! (patch 16.20)` / `GEN: Olaf (Kiin), Lee Sin (Canyon), Syndra (Chovy)…` / `BLG: …` / `Bans: GEN Nocturne, … · BLG Qiyana, …`
- **Partits importats:** `import_grid_series.py` també desa el draft (ordenat amb els objectes finals), afegeix la notificació a la cronologia i omple `Players` amb la posició de cada jugador. Cal tornar-lo a executar: així els partits ja importats tenen el draft i els jugadors de Worlds ja surten ordenats des del primer pick.
- **App:** targeta «Draft» al detall de la partida, sota el marcador (estat actual en directe, final si s'ha acabat): picks per posició amb la icona del campió (sense el nom), l'abreviatura (TOP, JGL, MID, ADC, SUP) i el jugador, bans com a icones en gris, parxe i «En curs» mentre no és complet. Tant el resum com el draft es compacten tocant-los (resum: or i barra d'or; draft: una fila d'icones per equip), i l'app ho recorda.
- **Per comprovar en directe:** no se sap si GRID marca el joc com a `started` durant la selecció de campions o quan carrega la partida. Si és el primer, `GameIsLive` crearà el joc (i enviarà «has just started») durant el draft.

### 2. Taula de jugadors

Per a cada jugador: `character.name`, kills/morts/assistències, `netWorth`, `inventory.items`, `damageDealt`, `visionScore`, `kdaRatio` i `killParticipation`.

- Taula semblant a la de la retransmissió: campió, KDA, or i objectes.
- Amb `alive`, jugadors morts en gris (aproximat: una lectura cada 15 s i 5 min de retard).
- **Limitació:** `roles` arriba buit. La posició ja es dedueix per al draft (`positions.py` i `Players/{id}.role`): es pot reaprofitar.

**Implementat (3/12/2026):**

- **Backend:** la consulta de Series State demana també `netWorth`, `alive`, `currentHealth`, `maxHealth`, `experiencePoints`, `visionScore`, `kdaRatio`, `killParticipation` i `unitKills`. `grid.players_from_game()` en fa `players{blue[…], red[…]}`, i `Game.update_players()` ordena cada equip per posició amb la mateixa lògica que el draft. Es desa a `Games/{id}.players` a cada lectura i **a cada notificació** (`Notifications/{seq}.players`, l'estat d'aquella lectura), excepte la del draft i la d'inici.
- **Per jugador:** `player`, `champion`, `image`, `role`, `kills`, `deaths`, `assists`, `level`, `gold` (`totalMoneyEarned`), `netWorth`, `items[{name, image}]`, `kda`, `killParticipation`, `visionScore`, `cs`, `alive`, `health`, `maxHealth` i `multikills{"2": n…}`.
- **CS:** `unitKills` del jugador, `minion` + `neutralMinion` (com al joc; els guards no compten). Surt a la comparació detallada (sense CS per minut). Comprovat amb la final: ADC 9,6-11,7 CS/min, mid i top 7-9, suports 27-78 en total; el CS dels junglers és gairebé tot `neutralMinion`.
- **Diferències (com a la retransmissió):** a la fila plegada hi ha el nom i, a sota, el K/M/A, i l'or total del jugador (en daurat) centrat verticalment i tocant al centre, tots dos en columnes d'amplada fixa i amb xifres monoespai perquè quedin alineats d'una fila a l'altra ; al mig, també centrada verticalment i sense el nom de la posició, la diferència d'or entre els dos jugadors en una pastilla amb una marca del color de l'equip que va davant, apuntant cap al seu costat. A la comparació detallada no hi ha etiquetes: els objectes van sols a la primera línia, i cada altre camp porta la seva icona als dos laterals de la línia, el valor de cada jugador al costat i, al mig, la mateixa diferència (nivell, or, or actual, CS, KDA, participació i visió); el valor del que va davant surt en negreta. Multikills i vida no tenen diferència.
- **Nivell:** GRID no el dona; es calcula amb l'experiència i la taula de LoL (`grid.level_from_xp`: 280 XP per al nivell 2, cada nivell 100 més que l'anterior, 18 360 per al 18).
- **Objectes:** les recompenses de missió de posició no són objectes de l'inventari i no es mostren; el talismà (Oracle Lens, Farsight Alteration…) va l'últim. La icona surt de Data Dragon: l'id es busca pel nom a `item.json` de la versió del parxe (`champions.item_icon_url`), preferint el de la Clau de la Invocadora. Si no hi és, l'app en mostra les inicials.
- **Sense dany:** `damageDealt` inclou el dany a monstres i estructures (els junglers en tenen més que ningú), de manera que no és comparable al «dany a campions» de la retransmissió.
- **App:** secció «Draft i jugadors» al detall de la partida, que junta el draft i els jugadors: una fila per posició amb el jugador blau a l'esquerra i el vermell a la dreta (icona del campió, nom i, quan GRID ja dona les estadístiques, el nivell, el K/M/A, l'or i la diferència d'or), i els bans a sota. Durant el draft, les files són els picks (amb buits) i no s'amplien; quan el joc carrega i tots els jugadors tenen campió, passen a les dades dels jugadors (`lineup()` a `Models.kt`). Tocant una fila amb estadístiques s'amplia amb la comparació dels dos jugadors: objectes, nivell, or total, CS, KDA, participació en kills i visió. **En directe** també l'or actual, les multikills i la vida, i els jugadors morts surten en gris; **en una partida acabada** això s'omet.
- **Detall de cada notificació:** en obrir una notificació de la cronologia surt una targeta tan ampla com la de detalls de la partida (16 dp de marge a cada costat, sense el sagnat del text de la notificació) i, sota les estadístiques, les mateixes files de jugadors que al resum, amb els jugadors en aquell moment, en format de directe. La de final de partida fa servir el format de partida acabada. Les notificacions del draft i de l'inici no es despleguen (tot seria 0), excepte l'avís d'inici tardà («… is already in progress (25:00).»), que porta les estadístiques d'aquell moment (`GameEvent.hasSummary`).
- **Partits importats:** `import_grid_series.py` desa els jugadors finals al joc i a la notificació de final. Cal tornar-lo a executar perquè els partits ja importats els tinguin.

### 3. Gràfic de diferència d'or

`UpdateGameState` ja llegeix l'estat 4 vegades per minut.

- Desar `moneyDifference` (o la diferència de `netWorth`) un cop per minut en un array, p. ex. `goldTimeline` a `Games/{id}`.
- Dibuixar la corba d'or amb marques als dracs, barons i torres de la cronologia.

**Implementat (4/12/2026):**

- **Backend:** `Game._record_gold()` desa un punt `{seconds, blue, red}` (or total de cada equip, el mateix `totalGold` que ja surt a les estadístiques) a `Game.gold_timeline` la primera vegada que es veu el joc i cada cop que comença un minut de joc nou (`GOLD_INTERVAL_S = 60`). Amb 4 lectures per minut, és la primera lectura de cada minut. Al final de la partida es desa sempre l'últim punt, perquè el gràfic arribi al nexe. No es desa res durant el draft ni les pauses (el rellotge no avança). Es desa a `Games/{id}.goldTimeline` (i a l'`engine`), uns 40 punts en una partida de 40 minuts. Es fa servir l'or total de cada equip i no `moneyDifference`: així funciona també amb l'API de LoL Esports, que no té aquest camp.
- **Inici tardà:** si `GameIsLive` veu el joc al minut 25, el gràfic comença allà (GRID no dona l'or dels minuts anteriors).
- **Notificacions:** no es desa res de nou. L'app retalla `goldTimeline` fins al temps de la notificació (`playingSeconds`) i hi afegeix l'or de la notificació com a últim punt (`goldCurve()` a `Models.kt`). Així el gràfic de cada notificació acaba exactament en aquell moment, i les notificacions ja desades també el tenen (si el joc té `goldTimeline`).
- **App:** `GoldDiffChart` (`GoldChart.kt`), un `Canvas` de Compose. Va just sota la fila «Or» de les estadístiques (`StatsBlock`), **en lloc de la barra blava i vermella** de proporció d'or, que només es manté quan no hi ha prou punts per dibuixar el gràfic:
  - **Fila de l'or (`GoldRow`):** com al marcador de la retransmissió, una icona de monedes a fora de cada xifra (a l'esquerra de l'or del blau i a la dreta del vermell) i, al mig, en comptes de l'etiqueta «Or» i la seva icona, la diferència en la mateixa pastilla que a la taula de jugadors (`Difference`, amb la marca del color de l'equip que va davant), però més gran: el número té la mateixa mida que l'or de cada equip (`textStyle` i `height` de `Difference`; la marca creix amb l'alçada). La icona (`GoldCoinsIcon`) és pròpia, dibuixada amb un `Canvas`: dues monedes apilades, no la de Riot (Data Dragon no la té), del mateix color que la resta d'icones de les estadístiques (`TextTertiary`). És la icona de tots els indicadors d'or: també l'or total i l'or actual de la comparació de jugadors (`LineIcon` a `PlayersSection.kt`, que abans feien servir una estrella i una guardiola). Les vores entre la cara i el gruix de cada moneda i entre les dues monedes es buiden amb `BlendMode.Clear` en una capa pròpia, perquè s'hi vegi el fons de la targeta.
  - La línia del zero al mig; per sobre, l'àrea i la línia en blau (va davant el blau), i per sota, en vermell. Escala simètrica arrodonida (múltiples d'1k fins a 5k, de 2k fins a 10k i de 5k a partir d'aquí; vegeu `goldScale`), amb el valor («+3k») a dalt i a baix i línies discontínues a la meitat.
  - Sense capçalera: les xifres d'or ja són a la fila de sobre. L'equip que va davant i per quant («Diferència d'or: GEN +2.3k», o «Igualat» per sota de 100) és la descripció d'accessibilitat.
  - Eix de temps amb una marca cada 5 minuts (partides curtes) o cada 10, i un punt a l'últim valor.
  - Les icones de les kills (també la primera sang i les multikills), els dracs, l'Elder, els barons, les torres i els inhibidors (les mateixes que a la cronologia), del color de l'equip (`goldMarkers()`). Les kills són més petites (10 dp, contra 14) i es dibuixen per sota, perquè els objectius destaquin (`GOLD_KILL_TYPES`): les del blau en una fila a sobre del gràfic, tocant la zona blava, i les del vermell en una fila a sota de l'eix de temps, tocant la vermella (`chartTop()` desplaça el gràfic cap avall quan hi ha marques).
  - **Bombolla en tocar una icona:** surt un `Popup` just a sobre de la icona (centrat i sense sortir de la pantalla) amb el minut, el text de la notificació («25:40 GEN killed Baron Nashor!») i, a sota, la diferència d'or en aquell moment («GEN +2.3k»), sense icona ni etiqueta i centrada respecte a la bombolla (`IntrinsicSize.Max`: la bombolla fa l'amplada de la línia més llarga). Els esdeveniments del mateix moment comparteixen una sola diferència d'or, sota el grup. Si hi ha icones solapades (p. ex. una torre i un inhibidor de la mateixa lectura) les mostra totes. La icona tocada queda marcada amb un cercle del color de l'equip, i la bombolla es tanca tocant fora o la mateixa icona. `GoldMarker` porta ara el text de la notificació (`text`), i la zona tàctil fa tota l'alçada de la fila i ±14 dp en horitzontal (`touchedMarkers()`).
  - **Dit sobre el gràfic:** en posar el dit a la zona de la corba surt una línia vertical, un punt a la corba i una bombolla a sobre del gràfic amb el temps de partida i la diferència d'or en aquell punt («18:30 GEN +1.2k»), interpolada entre els dos punts del minut (`goldDiffAt()`). Segueix el dit i desapareix en aixecar-lo. El gest és un `awaitEachGesture` propi: si el dit es mou en vertical, s'abandona perquè la pàgina es pugui desplaçar; si es mou en horitzontal, consumeix el moviment perquè no canviï de pestanya (`TabSwipe`) mentre es recorre el gràfic.
  - **Lliscament per canviar de pestanya:** si en aixecar el dit el lliscament horitzontal ha estat prou llarg (més de 96 dp) i ràpid (més de 1.000 dp/s, en el mateix sentit), canvia de pestanya com el lliscament normal: cap a l'esquerra, de Detalls a Cronologia; cap a la dreta, al revés (també des del gràfic d'una notificació). Els llindars són més alts que els de `TabSwipe` (64 dp i 600 dp/s) perquè recórrer el gràfic no canviï de pestanya sense voler. La velocitat es calcula amb un `VelocityTracker`, i el canvi el fa `onChartSwipe` a `MatchContent` amb `TabSwipe.select()` (amb la mateixa animació).
  - **Al resum de la partida**, 96 dp d'alçada. En directe, l'últim punt és l'or actual (`Games/{id}.stats`), de manera que s'actualitza sol amb cada lectura (el listener de Firestore ja hi és).
  - **Al detall de cada notificació**, una versió compacta (64 dp), fins a aquell moment i amb els objectius fets fins llavors.
  - Amb menys de 2 punts no es dibuixa i surt la barra d'abans: partits importats, partides de l'API antiga sense `goldTimeline` o notificacions a 00:00.
- **Dades de demostració:** el mock genera un punt per minut a partir de les seves estadístiques.
- **Tests:** `test_game.py` (un punt per minut, pauses, punt final, inici tardà i persistència) i `ParsingTest.kt` (`goldCurve`, `goldDiffAt`, `goldMarkers`, `goldDiffLabel` i la lectura de `goldTimeline`).

### 4. Objectius secundaris i «primers»

- Larves del Buit (`slayVoidGrub`), Herald (`slayRiftHerald`), plaques (`destroyTurretPlate…`) i crancs (`slayRiftScuttler…`): notificacions noves opcionals o un resum de la primera fase.
- `completedFirst` diu qui ha fet la primera torre, el primer drac i el primer baró: fila de distintius al detall.

**Implementat (5/12/2026):**

| Objectiu | Notificació | Resum de l'equip |
|---|---|---|
| Larves del Buit | Sí, amb la quantitat | Fila «Larves» |
| Primera torre | Sí (ja existia) | — |
| Herald | Sí | — |
| Plaques | — | Fila «Plaques» |
| Crancs | — | — |
| Baró | Sí (ja existia) | Indicador del buff mentre és actiu |
| Elder | Sí (ja existia) | Indicador del buff mentre és actiu |

- **Backend (`grid.py`):** el fotograma de cada equip porta `voidGrubs` (`slayVoidGrub`), `heralds` (`slayRiftHerald`) i `turretPlates` (suma de `destroyTurretPlateTop1`, `Mid1` i `Bot1`, `outer_turret_plates()`).
- **Larves i herald (`Game._team_events`):** quan puja el comptador surt una notificació, tipus `voidgrubs` («GEN killed 2 Voidgrubs.»; si l'equip ja en tenia, «GEN killed a Voidgrub (3 in total).») o `herald` («GEN killed the Rift Herald!»). Si les larves cauen en dues lectures, surten dues notificacions. `TeamStats.void_grubs` es desa a les estadístiques com a `voidGrubs` (només si la font el dona: amb l'API de LoL Esports no hi és i l'app no mostra la fila).
- **Plaques (`Game._update_plates`):** GRID compta 5 «plaques» a totes les torres, també les interiors, i continua comptant després del minut 14: són trams de vida, no plaques. Es fan servir només les de les torres exteriors i fins al minut 14 (`PLATES_END_S`); després el valor queda congelat (`Game.plates`, persistit). A les estadístiques, `plates`. Si el joc es veu per primer cop després del minut 14 (inici tardà, partits importats) no se saben i no es desen. La precisió és la de la lectura (uns 15 s).
- **Buff del baró i de l'Elder (`Game._start_buff`):** en veure el baró o l'Elder es desa fins quan dura el buff (`Game.buffs`, 180 s i 150 s des de la lectura, `BUFF_DURATIONS_S`) **abans** d'emetre la notificació, de manera que la mateixa notificació ja el porta. Mentre és actiu, `current_stats()` afegeix `baronBuffUntil` o `elderBuffUntil` (temps de joc en què s'acaba) a les estadístiques de l'equip, tant a `Games/{id}.stats` com a cada notificació. GRID no diu quan es perd el buff per morts: es compta sencer. A l'inici tardà no s'activa (no se sap quan es va fer l'objectiu).
- **App:** `TeamStats` llegeix `voidGrubs` i `plates` (nul·lables: la fila només surt si GRID els dona) i `baronBuffUntil` / `elderBuffUntil` (`baronBuffLeft()`, `elderBuffLeft()`). A `StatsBlock`, fila «Plaques» (icona de capes) sota les torres i «Larves» (icona d'insecte) sota els dracs. L'indicador del buff (`BuffBadge`) és una pastilla lila (baró) o cian (Elder) amb un rellotge i el temps que queda («2:15»), al costat del recompte de barons o de dracs de l'equip, cap al centre. Al detall de la partida es calcula amb el temps de joc actual (s'actualitza amb cada lectura) i no surt si la partida s'ha acabat; al detall de cada notificació, amb el temps de la notificació. Les notificacions de larves i herald tenen icona pròpia a la cronologia (`EventType.VOIDGRUBS`, `EventType.HERALD`).
- **Dades de demostració:** larves al minut 6, plaques fins al minut 14 i herald al 15:24. A la quarta partida de FNC contra G2 (en directe), FNC acaba de matar el baró i G2 l'Elder, de manera que en obrir-la es veuen els dos indicadors (paràmetre `buffs` de `Spec`, que es repeteix cada 6 minuts).
- **Tests:** `test_game.py` (notificacions de larves i herald, plaques congelades al minut 14, plaques desconegudes, buffs i persistència) i `ParsingTest.kt`.
- **Pendent:** la fila de distintius dels «primers» (primer drac, primer baró) no s'ha fet.

### 5. Ànima de drac

Amb els tipus de drac que ja es desen (`dragonTypes`) es pot calcular el punt d'ànima (3 dracs elementals d'un equip) i l'ànima aconseguida (4). Notificacions molt rellevants sense cap lectura més.

### 6. Valor del baró

`baronPowerPlays[].value` és l'or que l'equip ha guanyat amb cada baró. Quan s'acaba el buff: «El baró de GEN ha generat +2.400 d'or».

### 7. Mapa d'estructures

`structures[]` dona torres, inhibidors i nexe amb el propietari (`side`) i si estan destruïts: minimapa esquemàtic amb el que queda dret.

- **Cal comprovar-ho primer:** l'`id` de l'estructura és genèric. Per saber el carril de cada torre cal creuar-ho amb les plaques o amb `position` (provar-ho amb `worlds_final.json`).

### 8. Preferències de notificació

Amb tots els tipus nous, l'usuari hauria de poder triar al Perfil quins avisos vol (només resultats, objectius grossos, tot…). És feina de l'app, però sense això les notificacions noves farien massa soroll.

## Partides acabades

| # | Funcionalitat | Dades de GRID | Esforç |
|---|---|---|---|
| 9 | Resum de la partida i MVP | `players[]` final, `draftActions` | Baix |
| 10 | Estadístiques del torneig | Series State de totes les sèries | Alt |
| 11 | Classificació i quadre | Jerarquia de tornejos + resultats | Mitjà |
| 12 | Pàgines d'equip i cara a cara | `logoUrl`, `colorPrimary`, historial | Mitjà |
| 13 | Avís de qualitat de dades | `valid`, `productServiceLevels` | Baix |

### 9. Resum de la partida i MVP

- Taula de jugadors final amb objectes acabats i visió ✅ (vegeu el punt 2; sense el dany, per la limitació de `damageDealt`).
- MVP propi, p. ex. combinant KDA, participació en kills i percentatge del dany de l'equip.
- Draft de cada partida de la sèrie i costat triat per cada equip.

### 10. Estadístiques del torneig

Les 46 sèries de Worlds 2026 ja són completes a Series State. Es poden agregar amb un script per lots com [`import_grid_series.py`](../backend/scripts/import_grid_series.py).

- **Per equip:** percentatge de victòries, victòries amb el costat blau i amb el vermell, durada mitjana, freqüència de primera sang i primer drac, or per minut.
- **Per jugador:** KDA mitjà, campions jugats, participació en kills.
- **Per campió:** percentatge de picks, bans i victòries.

### 11. Classificació i quadre d'eliminatòries

Central Data dona la jerarquia del torneig (Play-Ins, Swiss, Knockouts). Amb els resultats es pot calcular la classificació de la fase suïssa (3-0, 2-1…) i dibuixar el quadre de les eliminatòries.

### 12. Pàgines d'equip i cara a cara

- Pàgina d'equip amb el logotip i els colors de GRID (`logoUrl`, `colorPrimary`), la plantilla i l'historial de partits.
- Balanç de dos equips (cara a cara) a la targeta de Pròxims.
- Fer servir els colors dels equips per pintar el detall del partit.

### 13. Avís de qualitat de dades

Si `valid` és `false` o `productServiceLevels` no és `FULL`, mostrar «dades incompletes» en comptes d'estadístiques errònies.

## Seguiment i subscripcions

Ara només es pot seguir partit a partit: cada partit és un *topic* de FCM (l'id del partit), l'app s'hi subscriu en tocar la campaneta i la llista es desa a `Users/{uid}.subscribedMatches` (o en local, sense compte). Les propostes següents permeten seguir un equip o una competició sencera i rebre els avisos de tots els seus partits sense haver-los d'anar marcant un per un.

| # | Funcionalitat | Dades | Esforç |
|---|---|---|---|
| 14 | Subscripció a equips | Ids d'equip de GRID (`teams[].baseInfo.id`) | Mitjà |
| 15 | Subscripció a competicions | Lliga de cada partit (`league`, `LEAGUES`) | Mitjà |

### 14. Subscripció a equips

- **App:** campaneta a la pàgina de l'equip (punt 12) i en tocar el logotip d'un equip al detall del partit. Els equips seguits es desen a `Users/{uid}.subscribedTeams` (o en local) i l'app se subscriu al *topic* `team-<idEquip>`.
- **Seguint:** mostra també els partits dels equips seguits, encara que no s'hagin marcat. Cal un camp `teamIds` a `Matches/{id}` per consultar-los amb `array-contains-any` (com a molt 30 equips per consulta).
- **Avís previ:** «T1 juga d'aquí a 1 hora». `GetScheduledMatches` ja programa una regla una hora abans de cada partit, que pot enviar l'avís als *topics* dels dos equips.

### 15. Subscripció a competicions

- **App:** opció de seguir una lliga (LCK, LEC, Worlds…) des de la fila de lligues (pulsació llarga) o des del Perfil. Es desen a `Users/{uid}.subscribedLeagues` i el *topic* és `league-<lliga>`.
- **Massa avisos:** una competició sencera són molts partits. Per defecte, seguir una lliga hauria d'enviar només l'inici i el resultat de cada partit, i deixar els esdeveniments de dins la partida per als partits i equips seguits. Lliga amb el punt 8 (preferències de notificació). Una manera de fer-ho són dos *topics* per lliga (`league-lck-results` i `league-lck-all`).
- **Fases:** més endavant es podria afinar per fase (`blockName`: Swiss, Knockouts…), p. ex. seguir només les eliminatòries de Worlds.

### Com enviar-ho sense duplicats

Si un usuari segueix un partit i també un dels equips, no ha de rebre cada avís dues vegades. En comptes d'enviar un missatge per *topic*, `messaging.py` pot enviar-ne un de sol amb una **condició de FCM**, que l'entrega un sol cop a cada dispositiu que compleixi alguna part:

```python
condition = (
    f"'{match_id}' in topics || 'team-{blue_id}' in topics"
    f" || 'team-{red_id}' in topics || 'league-{league}-all' in topics"
)
messaging.Message(condition=condition, data=data, ...)
```

- Una condició admet **com a molt 5 *topics***: partit + 2 equips + lliga en són 4. Els avisos d'inici i resultat poden fer servir una condició a part amb el *topic* `-results` de la lliga.
- Els noms de *topic* només admeten `[a-zA-Z0-9-_.~%]`: cal normalitzar el nom de la lliga.

### A tenir en compte

- **Ids d'equip:** els de GRID no són els de l'API de LoL Esports. Si es canvia `DATA_SOURCE`, les subscripcions a equips deixarien de funcionar; caldria una taula d'equivalències o desar també el codi de l'equip (`T1`, `GEN`).
- **Regles de Firestore:** `firestore.rules` només deixa escriure `subscribedMatches` i `updatedAt` a `Users/{uid}`. Cal afegir-hi `subscribedTeams` i `subscribedLeagues` (llistes amb un límit de mida).
- **Token nou:** `resubscribeAll()` ha de tornar a subscriure també els *topics* d'equips i lligues.

## Interfície

| # | Funcionalitat | Dades | Esforç |
|---|---|---|---|
| 16 | Cronologia visual (eix de temps vertical) | Notificacions ja desades (`type`, `side`, `playingSeconds`, `stats`, `players`) | Mitjà |

### 16. Cronologia visual

Ara la pestanya «Cronologia» del detall és una llista: cada fila té el temps de joc, una icona rodona del color de l'equip i el text de la notificació (`EventRow` a `MatchDetailScreen.kt`). Només els esdeveniments destacats van en negreta.

**Referència:** la barra de temps de les repeticions del client de LoL, però **en vertical**. Al client hi ha dues franges, una per equip, i cada kill és una ratlla fina del color de l'equip en el seu moment de la partida. Els objectius (dracs, herald, baró) són icones sobre la franja, i un indicador marca el moment actual. Les ratlles juntes es llegeixen soles com a baralles. En passar per sobre d'un punt surt una bombolla amb qui ha matat qui (campió ⚔ campió, o campió ⚔ torre) i el temps, p. ex. «8:29 / 15:24».

**Disseny en vertical:**

- **Eix de temps proporcional:** el temps va de dalt (00:00) a baix, amb una alçada fixa per minut (p. ex. 24 dp, de manera que una partida de 35 min fa uns 840 dp i es desplaça). Al mig hi ha un eix amb una marca cada 5 minuts. A diferència de la llista, la distància entre dos esdeveniments és el temps que ha passat: es veuen els moments tranquils i les baralles.
- **Dues franges:** el blau a l'esquerra de l'eix i el vermell a la dreta, cadascuna amb un fons fosc del seu color (com a la taula de jugadors).
  - Cada kill és una ratlla horitzontal fina a la franja de l'equip que l'ha fet.
  - Les torres, els inhibidors, els dracs (amb el color i la icona de l'element, de `dragonTypes`), l'Elder, el baró i el herald són icones més grans sobre la franja.
  - El draft, l'inici, les pauses i el final van centrats sobre l'eix.
- **Bombolla en tocar:** tocar una ratlla o una icona obre una bombolla al costat, amb una fila per esdeveniment: icona del campió que ha matat, espases i icona del campió mort (o de l'estructura o el monstre). A sota, «temps de l'esdeveniment / durada» (en directe, el rellotge actual en comptes de la durada). Si es toca una zona amb diverses ratlles juntes (p. ex. ±20 s), la bombolla mostra tota la baralla, com la de la captura amb tres files. Des de la bombolla es pot obrir el detall de la notificació que ja existeix (`EventStatsCard`: estadístiques i jugadors en aquell moment).
- **Indicador del moment actual:** en directe, una línia horitzontal al temps de joc actual que baixa a mesura que avança la partida. La vista la segueix mentre l'usuari no es desplaci. En una partida acabada, l'indicador és al final.
- **Corba d'or (amb el punt 3):** la diferència d'or es pot dibuixar com una línia que es desvia de l'eix cap a la franja de l'equip que va davant. Així el mateix gràfic explica qui guanyava a cada moment i per què.
- **Llista com a alternativa:** un botó per canviar entre l'eix i la llista actual, perquè el text de les notificacions continua sent útil, sobretot sense dades de jugadors.
- **Mode sense spoilers:** continua amagada fins que l'usuari la revela. La durada total i la icona del final revelen com acaba, així que no es mostren abans.

**D'on surten les dades:** tot ja és a les notificacions desades (`type`, `side`, `playingSeconds`, `stats` i, amb GRID, `players`). És feina de l'app. En Compose, un `Canvas` dins d'un contenidor amb desplaçament vertical (`verticalScroll`), amb `pointerInput` per saber quina ratlla s'ha tocat i un `Popup` per a la bombolla.

**A tenir en compte:**

- **Qui ha matat qui:** GRID no dona les kills una per una. S'obté comparant les kills i les morts de cada jugador entre dues notificacions (`Notifications/{seq}.players`). Si en una lectura de 15 s hi ha una sola kill, la parella és segura. Si n'hi ha diverses, se saben els que han matat i els que han mort, però no qui ha matat qui exactament. La bombolla les ha de mostrar com a grup («Rekkles, Viper ⚔ Canyon, Chovy»), sense inventar parelles.
- **Temps aproximat:** amb GRID, tot el que arriba a la mateixa lectura té el mateix temps. Les ratlles d'una lectura es poden separar uns píxels perquè es vegin totes.
- **Notificacions antigues:** les de l'API de LoL Esports o del model antic no tenen `players`. Les ratlles i les icones surten igualment, però la bombolla només pot mostrar el text de la notificació.
- **Sèries importades:** només tenen l'inici, el draft i el final, així que l'eix hi quedarà gairebé buit.

## Monetització

> **Sempre l'última tasca del full de ruta.** Les propostes noves s'afegeixen abans d'aquesta secció, i no té número perquè no quedi enmig.

| Funcionalitat | Dades | Esforç |
|---|---|---|
| Anuncis (AdMob) i subscripció mensual «Sense anuncis» (0,99 €) | — (app i backend) | Alt |

- **Anuncis:** bàner a les llistes de partits, mai a pantalla completa ni sobre el detall en directe. Consentiment GDPR (UMP SDK).
- **Subscripció:** Google Play Billing, verificada al backend (Lambda + Play Developer API + notificacions en temps real) i desada a `Users/{uid}.adFree`, que l'app no pot escriure.
- **Bloquejada fins tenir la llicència comercial de GRID** (Open Access és no comercial) i el producte registrat al Developer Portal de Riot. Sense apostes de cap mena.

Disseny complet a [`MODEL_DE_NEGOCI.md`](MODEL_DE_NEGOCI.md).

## Limitacions d'Open Access

- **Sense esdeveniments amb hora exacta:** no hi ha Series Events. El moment de cada kill o drac només es coneix amb la precisió de la lectura (uns 15 s) i amb 5 min de retard.
- **Sèries importades sense cronologia:** Series State només dona l'estat actual. Les sèries importades un cop acabades només tenen l'estat final, sense gràfic d'or ni cronologia. Això només existirà per a les partides que el backend segueixi en directe.
- **Monstres indistingibles:** `nonPlayerCharacters` té `respawnClock`, però els tipus són genèrics (`ATierNPC`, `STierNPC`…). Un comptador de «pròxim baró en X» no és fiable.
- **Sense retransmissions ni VOD:** `streams` arriba buit.
- **Sense posicions:** `players[].roles` arriba buit.

## Prioritat proposada

Totes tres són visibles i aprofiten dades que ja arriben:

1. **Draft i taula de jugadors (1, 2, 9):** ✅ fet (`Games/{id}.draft` i `Games/{id}.players`). Queda l'MVP de la 9.
2. **Gràfic d'or (3):** ✅ fet (`Games/{id}.goldTimeline`).
3. **Estadístiques de Worlds 2026 (10):** script per lots sobre les 46 sèries.

En últim lloc, sempre: **monetització** (anuncis i subscripció sense anuncis), quan hi hagi llicència comercial de GRID.
