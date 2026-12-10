# Full de ruta: noves funcionalitats amb GRID

Idees de funcionalitats que es poden fer amb les dades que ja dona l'API de GRID (Open Access), tant per al seguiment en directe com per a les partides acabades. Les consultes i els valors reals de GRID són a [`GRID_API.md`](GRID_API.md).

> **Estat (10/12/2026):** implementades la 1 (draft en directe), la 2 (taula de jugadors), la 3 (gràfic d'or), la 4 (objectius secundaris, 5/12/2026), la 5 (ànima de drac, 9/12/2026), la 6 (valor del baró, 9/12/2026), la 8 (preferències de notificació, 9/12/2026), la 9 (resum de la partida, donada per feta el 9/12/2026), la 10 i la 11 (estadístiques, classificació i quadre, pestanya Competicions, 9/12/2026), la 12 (pestanya Equips per regió amb la pàgina de cada equip i cara a cara a la targeta dels partits pròxims, 10/12/2026; els colors al detall del partit es descarten) i la 14 i la 15 (seguir equips i competicions, 9/12/2026). La resta són propostes (afegides el 4/12/2026: la 14 i la 15, subscripció a equips i competicions, i la 16, cronologia visual; el 5/12/2026, la [monetització](#monetització), que ha de ser sempre l'última tasca; el 9/12/2026, la 17 i la 18, widgets de pròxims partits i de partits en directe, i la 7 ampliada amb els objectius neutrals i la posició dels jugadors). La 7 (mapa) està investigada i implementada (9/12/2026): backend, partits importats i targeta «Mapa» a l'app; queden el buff del baró amb «Hand of Baron» i la comprovació en directe.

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
| 5 | Ànima de drac ✅ | `dragonTypes` (ja desat) | Baix |
| 6 | Valor del baró ✅ | `baronPowerPlays[].value` | Baix |
| 7 | Mapa: estructures, objectius neutrals i jugadors ✅ | `structures[]`, `nonPlayerCharacters[]`, `position` dels jugadors | Alt |
| 8 | Preferències de notificació ✅ | — (app) | Mitjà |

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
- **Per jugador:** `player`, `champion`, `image`, `role`, `kills`, `deaths`, `assists`, `level`, `gold` (`totalMoneyEarned`), `netWorth`, `items[{name, image}]`, `kda`, `killParticipation`, `visionScore`, `cs`, `alive`, `respawnIn` (des del 9/12/2026, vegeu el punt 7), `health`, `maxHealth` i `multikills{"2": n…}`.
- **CS:** `unitKills` del jugador, `minion` + `neutralMinion` (com al joc; els guards no compten). Surt a la comparació detallada (sense CS per minut). Comprovat amb la final: ADC 9,6-11,7 CS/min, mid i top 7-9, suports 27-78 en total; el CS dels junglers és gairebé tot `neutralMinion`.
- **Diferències (com a la retransmissió):** a la fila plegada hi ha el nom i, a sota, el K/M/A, i l'or total del jugador (en daurat) centrat verticalment i tocant al centre, tots dos en columnes d'amplada fixa i amb xifres monoespai perquè quedin alineats d'una fila a l'altra ; al mig, també centrada verticalment i sense el nom de la posició, la diferència d'or entre els dos jugadors en una pastilla amb una marca del color de l'equip que va davant, apuntant cap al seu costat. A la comparació detallada no hi ha etiquetes: els objectes van sols a la primera línia, i cada altre camp porta la seva icona als dos laterals de la línia, el valor de cada jugador al costat i, al mig, la mateixa diferència (nivell, or, or actual, CS, KDA, participació i visió); el valor del que va davant surt en negreta. Multikills i vida no tenen diferència.
- **Nivell:** GRID no el dona; es calcula amb l'experiència i la taula de LoL (`grid.level_from_xp`: 280 XP per al nivell 2, cada nivell 100 més que l'anterior, 18 360 per al 18).
- **Objectes:** les recompenses de missió de posició no són objectes de l'inventari i no es mostren; el talismà (Oracle Lens, Farsight Alteration…) va l'últim. La icona surt de Data Dragon: l'id es busca pel nom a `item.json` de la versió del parxe (`champions.item_icon_url`), preferint el de la Clau de la Invocadora. Si no hi és, l'app en mostra les inicials.
- **Sense dany:** `damageDealt` inclou el dany a monstres i estructures (els junglers en tenen més que ningú), de manera que no és comparable al «dany a campions» de la retransmissió.
- **App:** secció «Draft i jugadors» al detall de la partida, que junta el draft i els jugadors: una fila per posició amb el jugador blau a l'esquerra i el vermell a la dreta (icona del campió, nom i, quan GRID ja dona les estadístiques, el nivell, el K/M/A, l'or i la diferència d'or), i els bans a sota. Durant el draft, les files són els picks (amb buits) i no s'amplien; quan el joc carrega i tots els jugadors tenen campió, passen a les dades dels jugadors (`lineup()` a `Models.kt`). Tocant una fila amb estadístiques s'amplia amb la comparació dels dos jugadors: objectes, nivell, or total, CS, KDA, participació en kills i visió. **En directe** també l'or actual (a la mateixa línia que l'or total, més petit i en gris cap al centre; la diferència és només la de l'or total, 9/12/2026), les multikills i la vida, i els jugadors morts surten en gris; **en una partida acabada** això s'omet.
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

**Implementat (9/12/2026):**

- **Element de l'ànima (`game.soul_type`):** al LoL, el tercer drac de la partida transforma el mapa i, a partir d'aquí, tots els dracs elementals són d'aquell element. El tercer drac d'un equip és com a mínim el tercer de la partida, de manera que amb 3 dracs l'ànima és la del tercer i amb 4, la del quart. Quan l'ordre no és segur (diversos dracs en una lectura, que `merge_dragons` ordena per `DRAGON_ORDER`, o inici tardà), es fa servir l'element que es repeteix: els dos primers dracs de la partida són sempre diferents.
- **Notificació nova `soul_point`:** en arribar al tercer drac elemental, «GEN reached soul point (cloud soul).» (després de la del drac). Si el tercer i el quart arriben a la mateixa lectura, només surt l'ànima. Amb 3-3, tots dos equips tenen la seva. La de l'ànima (`soul`, «GEN got the cloud soul!») ja existia; ara fa servir la mateixa funció.
- **Text dels dracs:** «killed **an** ocean dragon», «**an** infernal dragon» (abans sempre «a»).
- **App, fila de dracs (`Dragons.kt`):** en lloc del número, una icona per drac de cada equip, en l'ordre en què els ha fet (el primer a la vora: el blau a l'esquerra, el vermell a la dreta). Només els dracs elementals: l'Elder no hi surt (al principi hi era, al final de la llista); el seu buff sí, a la pastilla. Al mig, la diferència de dracs elementals. Les icones són les de Riot: les del minimapa del joc (`dragon_infernal.png`, `dragon_ocean.png`… i `dragon_elder.png`), del mirall dels fitxers del client de CommunityDragon (`raw.communitydragon.org/latest/game/assets/ux/minimap/icons`, `DragonKind.iconUrl` i `RiotIcons`), perquè Data Dragon no en té. Es carreguen amb Coil (`DragonImage`) i, mentre no han arribat o si fallen, surt el símbol de l'element (flama, gota, núvol, muntanya, llamp, matràs, i les espurnes de l'Elder) dins un cercle del color de l'element (`RiotColors.Infernal`, `Ocean`…). Tocant-ne una surt el nom («Drac de l'oceà», `NamedIcon`).
- **Ànima ressaltada, en una sola línia:** quan un equip té l'ànima (4 dracs elementals), el fons dels seus dracs es ressalta amb una pastilla del color de l'element de l'ànima (`TeamStats.soulType`, el quart drac elemental: després del tercer drac de la partida tots són d'aquell element). El punt d'ànima (3 dracs) no es marca: es veu comptant les icones, i les notificacions ja n'avisen. Si l'espai és just (pantalla estreta o la targeta d'una notificació), les icones s'encongeixen fins que hi caben, com a mínim a 12 dp (`fittedDragonSize`, amb `BoxWithConstraints`). Hi va haver una primera versió amb una segona línia (`SoulRow`) per a l'ànima i el buff, que s'ha tret.
- **Buffs del baró i de l'Elder sota els noms dels equips (`BuffsRow`):** les pastilles del temps de buff ja no van a les files de barons i dracs, sinó en una línia sota els noms dels equips, a la capçalera de la targeta de la partida (només mentre es juga) i a la de cada notificació (el temps que quedava en aquell moment): les del blau a l'esquerra i les del vermell a la dreta. La línia no ocupa lloc si cap equip té cap buff. Cada pastilla porta la icona de Riot del monstre (`baron.png`, `dragon_elder.png`) en lloc del rellotge, i el temps («2:15»). `StatsBlock` ja no rep `seconds` ni `showBuffs`, i `DragonsRow` ja no reserva espai per al buff.
- **Icones de Riot de la resta d'objectius (`RiotIcons.kt`):** de la mateixa carpeta del minimapa, `baron.png`, `grub.png` (larves), `riftherald.png`, `tower.png`, `inhibitor.png` i `nexus.png`, a més de `dragon.png` per a la fila de dracs. Surten a les icones dels laterals de les files d'estadístiques dels equips (torres, dracs, larves, barons, inhibidors), a la cronologia (també el herald i, al final de la partida, el nexe) i al gràfic d'or (baró, torres i inhibidors). `eventIconUrl()` dona la icona de cada notificació, i `RiotIcon` la carrega amb Coil amb la icona de Material d'abans com a alternativa (mentre no arriba o si falla). Les kills tampoc no en tenen al minimapa, però sí a l'historial de partides del client (`plugins/rcp-fe-lol-match-history/global/default`): `kills.png`, les espases creuades (`RiotIcons.KILLS`). Com que no porta el marge transparent de les del minimapa, es dibuixa al 72 % de la mida perquè quedi igual que el baró, l'Elder o les torres (`RiotIcons.scale`). Allà també hi ha `icon_gold.png` i `icon_minions.png`, però són molt petites (1,3 KiB i 2 KiB, uns 16 px) i es veurien borroses ampliades: l'or i el CS fan servir les icones pròpies (les monedes de `GoldCoinsIcon` i la de Material del CS), que són vectorials.
- **Kills i icones pròpies amb l'estil de Riot:** la icona de les kills (abans una diana) és ara la de les espases creuades de Riot a la fila de kills, a la cronologia i al KDA de la comparació de jugadors. Com a alternativa i al gràfic d'or (on es pinta del color de l'equip), unes espases creuades pròpies (`CrossedSwords`, un `ImageVector`). Les icones que no tenen equivalent de Riot (plaques, nivell, participació, visió, multikills, vida, i les alternatives mentre les de Riot no arriben) es pinten amb el daurat de les icones del client (`RiotColors.IconGold`, #C8AA6E) en lloc del gris d'abans, perquè lliguin amb les de Riot.
- **Alineació en columnes:** a totes les files d'estadístiques (resum dels equips, fila de l'or, fila de dracs i comparació de jugadors), la icona va en una columna d'amplada fixa (`IconSlot`, 20 dp, o 18 dp a les targetes de les notificacions) amb la icona centrada, de manera que les icones de mides diferents (les de Riot, les de Material, les monedes) queden en columna i els valors comencen tots al mateix lloc; la fila de l'or abans deixava 5 dp i la resta 8. Els números fan servir xifres d'amplada fixa (`tnum`, `TextStyle.tabular()`) perquè quedin alineats dígit a dígit d'una fila a l'altra.
- **Model (`Models.kt`):** `TeamStats.dragonTypes` (de `stats.dragonTypes`, que el backend ja desava a cada notificació), `elementalDragons` i `soulType`. Les notificacions antigues sense `dragonTypes` mostren el número com abans (`hasDragonTypes`).
- **Cronologia i gràfic d'or:** els dracs, el punt d'ànima, l'ànima i l'Elder porten la icona de Riot del seu drac en lloc de la flama genèrica (`markerDragon()`, que treu l'element del text amb `dragonKindFromText()`). A la cronologia va sobre el cercle del color de l'equip; al gràfic d'or es dibuixa en color amb un cercle suau del color de l'equip al darrere (`rememberAsyncImagePainter` amb mida fixa, perquè el painter no es dibuixa fins que la imatge ha arribat). Si no ha arribat, el símbol de l'element del color de l'equip (`markerIcon()`). `EventType.SOUL_POINT` (també deduït del text «soul point») va en negreta.
- **Dades de demostració:** dracs amb tipus (els tres primers diferents i, després, tots de l'element de l'ànima), punt d'ànima i Elder a `dragonTypes`. L'Elder només surt quan un equip ja té l'ànima, també a la partida amb els buffs forçats (FNC contra G2 en directe): allà G2 fa els quatre dracs (l'ànima al minut 23) i l'Elder del minut 26 ja és després de l'ànima.
- **Tests:** `test_game.py` (`soul_type`, punt d'ànima i ànima, tercer i quart drac a la mateixa lectura), `test_grid.py` i `ParsingTest.kt` (lectura de `dragonTypes`, tipus `soul_point`, `dragonKindFromText`).
- **Per comprovar en directe:** que GRID no faci servir altres noms per a algun element (els tipus surten de `slay<Element>Drake`); un tipus desconegut surt amb la icona genèrica del drac (`dragon.png`). Les icones depenen de CommunityDragon (`latest`): si algun dia canvien de lloc, surten els símbols de Material.

### 6. Valor del baró

`baronPowerPlays[].value` és l'or que l'equip ha guanyat amb cada baró. Quan s'acaba el buff: «El baró de GEN ha generat +2.400 d'or».

**Implementat (9/12/2026):**

- **Dades de GRID:** una entrada per baró de l'equip (`baronPowerPlay-0`, `-1`…) amb la diferència d'or aconseguida mentre té el buff. Comprovat amb la final de Worlds: de 370 a 6.818 d'or (el primer joc, tres barons de GEN: 1.874, 2.985 i 6.818).
- **Backend:** la consulta de Series State demana `baronPowerPlays { id value }` (dins de `GameTeamStateLol`). `grid.baron_power_plays()` els ordena pel número de l'id i el fotograma de l'equip porta `baronPowerPlays: [1874, 2985…]`. `Game.baron_power_play(side)` és el valor del baró actual (l'entrada número `barons`; mentre dura el buff no se'n pot fer un altre). Mentre el buff és actiu, `current_stats()` afegeix `baronPowerPlay` a les estadístiques de l'equip (al joc i a cada notificació), al costat de `baronBuffUntil`.
- **Notificació nova `baron_power_play`:** quan s'acaba la durada del buff (180 s, `Game._end_baron_buffs`), «GEN's Baron power play: +2,400 gold.», i el baró es treu de `Game.buffs` perquè només surti un cop. Si la partida s'acaba amb el buff actiu, surt abans de «… wins the game!» (també des de `finish()`). No surt si GRID no dona el valor (API de LoL Esports), si és 0, ni per a un buff acabat fa més de 2 minuts (`POWER_PLAY_GRACE_S`, jocs desats per la versió anterior). Com el buff, compta la durada sencera: GRID no diu quan es perd per morts, però aleshores el valor ja és definitiu.
- **App:** `TeamStats.baronPowerPlay` (nul·lable). A la pastilla del buff del baró (`BuffBadge`, sota els noms dels equips), al costat del temps que queda, el valor en daurat i més petit («+1.2k», `powerPlayLabel()`, amb signe i el format curt de `goldDiffLabel`); amb el valor, la pastilla passa de càpsula a cantonades de 8 dp. Les pastilles del vermell van en mirall (`end`): or, temps i icona, amb la icona a la dreta. Si un equip té tots dos buffs, van en vertical, una sota l'altra (primer el baró i després l'Elder), alineades a l'esquerra (blau) o a la dreta (vermell): `BuffsRow` fa servir una `Column` per equip. També ho diu la descripció d'accessibilitat. `EventType.BARON_POWER_PLAY` (deduït també del text «power play»), amb la icona del baró a la cronologia; no va en negreta ni surt al gràfic d'or.
- **Dades de demostració:** cada baró té un valor final (800-5.000) que creix durant els 3 minuts del buff, i en acabar surt la notificació (o abans del final de la partida).
- **Tests:** `test_game.py` (valor a les estadístiques, notificació en acabar el buff i un sol cop, segon baró, abans del final, sense dades de GRID), `test_grid.py` (`baron_power_plays`) i `ParsingTest.kt` (`baronPowerPlay`, `powerPlayLabel`, tipus `baron_power_play`).

### 7. Mapa: estructures, objectius neutrals i jugadors

Un minimapa de la Clau de la Invocadora al detall de la partida amb tres capes: les estructures que queden dretes, els objectius neutrals i on és cada jugador.

**Investigació (9/12/2026):** s'han revisat l'esquema de Series State (documentació de GRID) i les respostes ja desades de la final (`worlds_final.json`). La consulta per comprovar-ho en directe és `grid_explore.py map <sèrie>` (vegeu més avall).

#### Què dona GRID (segur, comprovat a `worlds_final.json`)

- **Estructures amb nom, no genèriques:** l'`id` diu el costat, el carril i el nivell: `blue-turret-top-1` (exterior), `-top-2` (interior), `-top-3` (de l'inhibidor), `blue-turret-base-1` i `-base-2` (les dues del nexe), `blue-inhibitor-top|mid|bot` i `blue-nexus`. En total 30 (22 torres, 6 inhibidors, 2 nexes). Porten `destroyed`, `currentHealth` i `maxHealth` (torre exterior 5.000, interior 3.600, de l'inhibidor 3.300; inhibidor 3.300, nexe 5.500). **La capa d'estructures es pot dibuixar ja, sense coordenades de GRID:** n'hi ha prou amb una taula fixa de posicions per id i, a més, es pot mostrar la vida de cada torre (barra de vida o plaques).
- **Monstres amb nom:** els `nonPlayerCharacters` tenen `id` propis: `baron`, `riftHerald`, `elderDragon`, `infernalDrake`, `oceanDrake`, `cloudDrake`, `mountainDrake`, `hextechDrake`, `chemtechDrake`, `voidGrub1`-`3`, `riftScuttlerTop`, `riftScuttlerBot` i `thornboundAtakhan` (Atakhan). Els `type` (`ATierNPC`, `STierNPC`…) sí que són genèrics, però l'`id` ja diu quin monstre és. **La limitació «monstres indistingibles» no era certa.**
- **Compte enrere de reaparició:** `respawnClock.currentSeconds` funciona: al final del primer joc, `baron` torna en 243 s i `elderDragon` en 177 s. Els que no tornen a sortir (el herald quan ja no torna, les larves, dracs elementals després de l'ànima) surten morts amb 0. **«Baró en 4:03», «Elder en 2:57» són fiables**, i també quin drac elemental és el pròxim (el que no és mort amb 0 o el que té el rellotge en marxa).

#### Camps nous: comprovat amb `grid_explore.py map` (9/12/2026, quarta partida de la final)

Open Access omple tots els camps de l'esquema que no s'havien demanat mai:

| Camp | Resultat | Per a què |
|---|---|---|
| `position { x y }` | 30/30 estructures, 14/15 monstres (Atakhan no: no va sortir en aquella partida), 10/10 jugadors | Les tres capes del mapa |
| `map { name bounds }` | `Summoner's Rift`, `min (0, −300)`, `max (15000, 14700)` | Escala: **unitats del joc**, origen a la base blava (nexe blau a (1572, 1678), vermell a (13243, 13235)) |
| `respawnClock` dels jugadors | Segons per reaparèixer (Kiin, 61 s) | Jugadors morts en gris amb el compte enrere |
| `respawnClock` de les estructures | Inhibidor destruït: torna en 280 s | Compte enrere dels inhibidors, sense haver-lo de comptar |
| `statusEffects[] { name quantity clock }` | `Hand of Baron` als 5 jugadors amb el buff | Buff del baró **real i per jugador** (els morts el perden), en lloc dels 180 s fixos de `Game._start_buff` |
| `abilities[] { name ready }` | `aurora-q`… `aurora-r`, cadascuna amb `ready` | **No es fa servir:** només diu si cada habilitat està disponible, sense temps de recàrrega, i un indicador de la R així no aporta prou (descartat el 9/12/2026). Tampoc hi ha encanteris d'invocador |
| `forwardPercentage` | 12-45 % | Estadística de pressió (temps al camp contrari) |

- **Conversió a píxels:** `px = (x − min.x) / (max.x − min.x) × amplada` i `py = (1 − (y − min.y) / (max.y − min.y)) × alçada`, amb els `bounds` de GRID (si no hi són, `0…15000` i `−300…14700`).
- **Jugadors morts:** la posició és on han mort, no la font (Canyon, mort al fossat del baró, surt a (5012, 10883)). Al mapa, en gris al lloc on han mort amb el temps de reaparició.
- **Monstres:** la posició és la del seu fossat (també quan són morts). Cada drac elemental té un punt lleugerament diferent, però tots són al fossat del drac.
- **Encara per veure en directe:** que les posicions s'actualitzin a cada lectura (la prova és d'una sèrie acabada), quin nom té l'efecte de l'Elder i si `statusEffects.clock` porta el temps que queda.

#### Disseny proposat

- **Imatge:** el minimapa de Data Dragon (`img/map/map11.png`) o el de CommunityDragon (més nítid). A sobre, un `Canvas` de Compose amb les capes, amb la conversió de coordenades de dalt.
- **Estructures:** icones de Riot del minimapa que ja fa servir l'app (`tower.png`, `inhibitor.png`, `nexus.png`), del color del propietari; destruïdes, apagades. Inhibidor destruït amb el compte enrere de reaparició.
- **Monstres:** icona del baró / herald / Atakhan al fossat de dalt, del drac (amb l'element del pròxim) o l'Elder al de baix, larves i crancs. Viu: encès; mort: en gris amb «2:40».
- **Jugadors:** icona del campió amb vora del color de l'equip. Morts, en gris al lloc on han mort amb el temps de reaparició.
- **On va:** targeta plegable «Mapa» al resum de la partida, sota les estadístiques. En una partida acabada no surt al resum (canviat el 9/12/2026; abans hi sortia l'estat final sense jugadors). Al detall de cada notificació, el mapa en aquell moment.
- **Moviment:** les posicions arriben cada 10-15 s; els jugadors s'animen d'una posició a la següent (`animateOffsetAsState`) perquè no «saltin». No és el moviment real, i va 5 minuts per darrere.

#### Dades al backend

- **Consulta:** afegir a `SERIES_STATE` de `grid.py` `position` (jugadors, estructures, NPC), `respawnClock` (jugadors i estructures), `map { bounds }` i `statusEffects { name clock }` dels jugadors. Són uns 55 parells de coordenades per lectura: la resposta creix poc.
- **Buff del baró:** amb `Hand of Baron` se sap quins jugadors el tenen i quan s'acaba de debò. `baronBuffUntil` podria passar a ser l'últim moment en què algun jugador de l'equip el porta.
- **`Games/{id}.map`:** l'estat actual (estructures vives i vida, monstres amb `alive` i `respawnIn`, jugadors amb `x`, `y`, `alive`, `respawnIn`), sobreescrit a cada lectura. L'app ja escolta el document del joc.
- **Notificacions:** cada notificació porta les posicions dels 10 jugadors i els monstres morts d'aquella lectura (`Notifications/{seq}.map`, menys d'1 KiB).
- **Repetició (amb el punt 16):** si es vol arrossegar l'eix de temps i veure on era cadascú, una entrada per lectura a `Games/{id}/Frames` (unes 200-240 en una partida de 40 min), mai al document del joc.

#### Consultes per minut a GRID

- **Límits d'Open Access:** Series State, 180 peticions/minut en total i **6 per minut per sèrie**; Central Data, 20/minut. Els límits més alts (1.200 i 75 per sèrie) són només de l'accés comercial (Closed Platform): **amb Open Access no es poden augmentar**.
- **Ara:** durant una partida, `UpdateGameState` fa 4 lectures per minut (als segons 0, 10, 20 i 30 de cada execució, `POLLS_PER_RUN = 4`, `POLL_INTERVAL_S = 10`) i cap altra Lambda consulta aquella sèrie. És a dir, forats de 10, 10, 10 i **30 s**. El límit total no preocupa: 180/minut dona per a 45 sèries alhora a 4/minut.
- **Recomanació: no cal més quota, però sí repartir-la millor.** Per al mapa el que fa mal és el forat de 30 s. Passar a **5 lectures cada 12 s** (0, 12, 24, 36, 48) deixa totes les lectures igual d'espaiades i encara guarda una petició de marge per sota del límit de 6 (reintents de `Retry`, o dues execucions que se solapen si EventBridge en retarda una). 6 lectures (cada 10 s) arribaria al límit i qualsevol reintent donaria un HTTP 429.
- **Canvis que caldria fer:** `POLLS_PER_RUN = 5`, `POLL_INTERVAL_S = 12`, el `Timeout` de la Lambda de 50 a 59 s, i tallar el bucle si ja han passat ~50 s des de l'inici (perquè una resposta lenta de GRID no faci que l'execució se solapi amb la següent). `Game._record_gold()` no canvia (un punt per minut).
- **Si en el futur hi ha accés comercial:** amb 75 per sèrie es podria llegir cada segon, però llavors seria millor Series Events (WebSocket), que dona cada esdeveniment amb hora exacta.

#### Limitacions

- **No és un minimapa en directe:** una lectura cada 12-15 s i 5 minuts de retard.
- **Posicions en directe:** confirmades en una sèrie acabada; falta veure-les canviar lectura a lectura.
- **Ubicació dels jugadors morts (pendent, issue a GitHub):** GRID dona la posició on han mort. De moment l'app no els dibuixa al mapa (el temps de reaparició surt a la seva fila de «Draft i jugadors»). Cal comprovar en directe què dona GRID mentre són morts i decidir si es mostren on han mort, a la font o no es mostren.
- **Mode sense spoilers:** el mapa revela qui va guanyant (torres i inhibidors), així que s'amaga com la resta de detalls.

#### Implementat (9/12/2026)

Els tres primers passos de l'ordre d'implementació, a la branca `mapa` (feta a partir de `valor-del-baro`).

- **Consulta (`grid.py`):** `SERIES_STATE_QUERY` demana ara `map { bounds }`, `structures` (amb `position` i `respawnClock`), `nonPlayerCharacters` (`id`, `alive`, `position`, `respawnClock`) i, per a cada jugador, `position` i `respawnClock` (dins de `GamePlayerStateLol`).
- **`grid.map_from_game()`:** converteix la lectura en `map{bounds{minX, minY, maxX, maxY}, structures[{id, type, side, x, y, destroyed, health, maxHealth, respawnIn?}], monsters[{id, x, y, alive, respawnIn?}], players[{playerId, side, x, y, alive, respawnIn?}]}`. Coordenades enteres en unitats del joc; `type` és `tower`, `inhibitor` o `nexus` (el `fortifier` i el `base` de GRID); `respawnIn` només si és més de 0. Els que no tenen posició (Atakhan quan no ha sortit) no hi són, i si cap element en té, `None`. Sense `bounds` (o amb uns d'impossibles), els de la Clau de la Invocadora (`DEFAULT_MAP_BOUNDS`). Els jugadors només porten l'id: el campió surt de `players`, que ja és al mateix document. `game_to_window()` l'afegeix a la finestra com a `map`.
- **`Game.update_map()`:** es crida a cada lectura abans de `update()` (com `update_players()`), de manera que les notificacions d'una lectura porten el mapa d'aquella lectura. Una lectura sense posicions no esborra l'últim mapa. Es desa a `Games/{id}.map`, a l'`engine` (per recuperar-lo a l'execució següent) i a cada notificació (`Notifications/{seq}.map`), excepte la del draft i la d'inici (`NO_PLAYERS_EVENTS`). Uns 4 KiB per notificació.
- **5 lectures cada 12 s:** `POLLS_PER_RUN = 5` i `POLL_INTERVAL_S = 12` (0, 12, 24, 36 i 48 s). `_poll_grid()` no comença cap lectura més tard de `POLL_BUDGET_S = 50` s des de l'inici de l'execució (si GRID ha tardat a respondre, la que falta la fa el minut següent), i la Lambda `UpdateGameState` té ara un `Timeout` de 59 s (abans, el de 50 s per defecte). La consulta del guanyador reaprofita l'última lectura (`STATE_CACHE_S`).
- **Partits importats:** no ha calgut tocar `import_grid_series.py`: fa servir la mateixa consulta i `Game.start()`, que ja desa el mapa. El joc té l'estat final (estructures i monstres) i la notificació de final de partida el porta. Cal tornar-lo a executar perquè els partits ja importats el tinguin.
- **App, model (`Models.kt`):** `GameMap` (`MapBounds`, `MapStructure`, `MapMonster`, `MapPlayer`) a `Game.map` i a `GameEvent.map`, i `PlayerStats.playerId` (per relacionar cada jugador amb la seva posició). `MapBounds.fraction()` passa de coordenades del joc a la posició a la imatge (0-1; la `y` del joc creix cap amunt). `GameMap.visibleMonsters()` tria un monstre per fossat: al del baró, les larves mentre en queda alguna, el herald o el baró si són vius i, si no n'hi ha cap de viu, el que torna a sortir (primer el baró) amb el compte enrere; al del drac, l'Elder o el drac elemental viu i, si no, el que té el rellotge en marxa (el pròxim drac). Atakhan i els crancs, si són vius o han de tornar. Els que ja no tornaran no surten. `FirestoreParsers.gameMap()` llegeix el camp.
- **App, targeta «Mapa» (`MapSection.kt`):** secció plegable (tocant la capçalera) al resum de la partida, sota «Draft i jugadors», i al detall de cada notificació (més petita). La imatge és el minimapa de Data Dragon (`img/map/map11.png`) de la mateixa versió que les icones dels campions. A sobre:
  - **Estructures:** les icones de Riot del minimapa (`tower.png`, `inhibitor.png`, `nexus.png`) dins un cercle del color del propietari; les caigudes, apagades. L'inhibidor caigut porta a sota el temps que falta perquè torni («4:40»).
  - **Monstres:** els de `visibleMonsters()`, amb les icones de Riot: baró, herald i larves (`baron.png`, `riftherald.png`, `grub.png`, del minimapa), el drac de l'element o l'Elder (`DragonImage`) i el cranc (`crab_circle_0.png`, de `characters/sru_crab/hud`: el minimapa no en té). Atakhan, amb una icona de Material: el minimapa en té dues (`atakhan_v.png` i `atakhan_r.png`, una per forma) i GRID (`thornboundAtakhan`) no diu quina és. Els que no són vius, en gris amb el compte enrere. Les larves porten el nombre de vives.
  - **Jugadors:** la icona del campió amb una vora del color de l'equip. Llisquen d'una posició a la següent en 10 s (`PLAYER_MOVE_MILLIS`, una mica menys que el temps entre lectures). **Els morts no surten al mapa** (9/12/2026): GRID dona la posició on han mort i encara s'ha de decidir on mostrar-los (vegeu les limitacions). En reaparèixer, tornen a sortir sense lliscar des d'on van morir.
  - **Temps de reaparició a «Draft i jugadors»:** el backend afegeix a cada jugador `respawnIn` (segons, de `respawnClock`; 0 si és viu) i, en directe, la fila d'un jugador mort mostra el temps que li falta («0:23», en vermell) sobre la icona del campió, a l'altra cantonada de baix que el nivell (`ChampionWithLevel`).
  - **Bombolla en tocar una icona (`NamedIcon`):** «Torre (dalt)», «Inhibidor destruït (mig) · torna en 4:40», «Baró Nashor · torna en 2:40», «Canyon · Lee Sin».
  - **Partida acabada:** l'estat final sense jugadors. A la notificació de final de partida, igual.
- **Dades de demostració:** el mock genera un mapa coherent amb la seva cronologia: estructures caigudes segons les torres i els inhibidors de cada equip (exterior, interior i de l'inhibidor de cada carril), monstres segons quan s'han matat i jugadors anant i venint pel seu carril (el vermell en mirall). Les posicions de les estructures són les de GRID.
- **Tests:** `test_grid.py` (`map_from_game`, límits per defecte, sense posicions, camps de la consulta), `test_game.py` (mapa al joc i a les notificacions, una lectura sense posicions no l'esborra, persistència), `test_handlers_flow.py` (el mapa arriba al joc i a la notificació en el flux complet; el límit de temps de les lectures), `test_backfill.py` (mapa final dels partits importats) i `ParsingTest.kt` (lectura del camp, `fraction`, `visibleMonsters`, `structureLane`, `ddragonVersion`).
- **Sense compilar:** l'app no s'ha pogut compilar a l'entorn on s'ha fet (sense SDK d'Android): cal compilar-la i passar els tests a Android Studio.

#### Pròxim pas

4. **Buff del baró amb `Hand of Baron`** (opcional, millora el punt 6).
5. **En directe:** comprovar-ho amb el Loopfeed d'Open Access (sèries de prova en bucle) o al pròxim torneig: que les posicions canviïn a cada lectura i com queda el moviment.

### 8. Preferències de notificació

Amb tots els tipus nous, l'usuari hauria de poder triar al Perfil quins avisos vol (només resultats, objectius grossos, tot…). És feina de l'app, però sense això les notificacions noves farien massa soroll.

**Implementat (9/12/2026):**

- **Només a l'app, sense canvis al backend:** `messaging.py` ja envia cada avís com a missatge de **dades** amb el camp `type` (`match` per als avisos del partit i el tipus de `GameEvent` per a la resta), i els missatges de dades sempre passen per `LiveEventMessagingService.onMessageReceived`, també amb l'app tancada. Allà, després de l'interruptor general, `shouldNotify(type, categories)` descarta els que l'usuari no vol. El backend continua enviant-ho tot al *topic* del partit. Filtrar al servidor (un *topic* per grup) estalviaria missatges, però multiplicaria les subscripcions per 9 i, amb els punts 14 i 15, les condicions de FCM passarien del límit de 5 *topics*.
- **Grups (`NotificationCategory`, `NotificationPreferences.kt`):**

  | Grup | Tipus de `type` |
  |---|---|
  | Resultats | `match` (inici de la sèrie, marcador i guanyador), `game_start`, `game_end` |
  | Draft | `draft` |
  | Primera sang i multikills | `first_blood`, `multikill` |
  | Totes les kills | `kill` |
  | Baró i Drac Ancestral | `baron`, `baron_power_play`, `elder` |
  | Dracs i ànima | `dragon`, `soul_point`, `soul` |
  | Torres i inhibidors | `first_tower`, `tower`, `inhibitor` |
  | Larves i Herald | `voidgrubs`, `herald` |
  | Pauses | `pause`, `unpause` |

- **Nivells (`NotificationLevel`):** **Només resultats** (Resultats), **Moments clau** (Resultats, Draft, Primera sang i multikills, Baró i Elder, Dracs i ànima: sense les kills normals, les torres, les larves ni les pauses, que són la major part del soroll) i **Tot** (per defecte, com abans). Si l'usuari toca els grups un per un i la combinació no és cap nivell, és **Personalitzat**.
- **Tipus desconeguts:** un `type` que l'app no coneix (un tipus nou d'un backend més nou, o un missatge sense `type`) només es mostra amb tots els grups activats. Qui ha triat «Només resultats» no rep avisos nous sense haver-ho demanat.
- **Desat (`SettingsRepository`):** al dispositiu, com la resta de preferències. Es desa el nivell (`notification_level`) i, només si és personalitzat, la llista de grups (`notification_categories`). Així, si en una versió nova s'afegeix un grup, els nivells predefinits l'inclouen sols. No es desa a Firestore: les preferències són del dispositiu (un mòbil i una tauleta poden tenir nivells diferents).
- **App (Perfil):** sota l'interruptor «Notificacions», mentre està activat, una fila «Quins avisos» amb el nivell actual en daurat i una fletxa. En tocar-la s'obre un full inferior (`NotificationTypesSheet`, `ModalBottomSheet`) amb els tres nivells (botons d'opció amb una descripció de què inclou cadascun) i, a sota, «Personalitza» amb un interruptor per grup, amb la mateixa icona que a la cronologia (la de Riot quan n'hi ha: nexe, kills, baró, drac, torre i larva) i un exemple del que inclou. Si la combinació és personalitzada, al costat de «Personalitza» surt la pastilla «Personalitzat».
- **Només afecta les notificacions push:** la cronologia del detall del partit continua mostrant tots els esdeveniments.
- **Tests:** `NotificationPreferencesTest.kt` (cada tipus del backend és en un sol grup, els nivells, els tipus desconeguts i el nivell que correspon a cada combinació).
- **Amb els punts 14 i 15:** els grups serviran igual per als avisos d'equips i lligues. La proposta de seguir una lliga «només amb resultats» es pot fer amb un nivell per subscripció en lloc d'un de global.

## Partides acabades

| # | Funcionalitat | Dades de GRID | Esforç |
|---|---|---|---|
| 9 | Resum de la partida i MVP ✅ | `players[]` final, `draftActions` | Baix |
| 10 | Estadístiques del torneig ✅ | Series State de totes les sèries | Alt |
| 11 | Classificació i quadre ✅ | Jerarquia de tornejos + resultats | Mitjà |
| 12 | Pàgines d'equip i cara a cara ✅ | `logoUrl`, `colorPrimary`, historial | Mitjà |
| 13 | Avís de qualitat de dades | `valid`, `productServiceLevels` | Baix |

### 9. Resum de la partida i MVP

- Taula de jugadors final amb objectes acabats i visió ✅ (vegeu el punt 2; sense el dany, per la limitació de `damageDealt`).
- MVP propi, p. ex. combinant KDA, participació en kills i percentatge del dany de l'equip.
- Draft de cada partida de la sèrie i costat triat per cada equip.

**Donat per fet (9/12/2026):** la taula de jugadors final (punt 2) i el draft de cada partida (punt 1, a la secció «Draft i jugadors» de cada partida, amb el costat de cada equip) ja cobreixen el resum. L'MVP propi no s'ha fet i queda fora d'aquest punt.

### 10. Estadístiques del torneig

Les 46 sèries de Worlds 2026 ja són completes a Series State. Es poden agregar amb un script per lots com [`import_grid_series.py`](../backend/scripts/import_grid_series.py).

- **Per equip:** percentatge de victòries, victòries amb el costat blau i amb el vermell, durada mitjana, freqüència de primera sang i primer drac, or per minut.
- **Per jugador:** KDA mitjà, campions jugats, participació en kills.
- **Per campió:** percentatge de picks, bans i victòries.

**Implementat (9/12/2026), juntament amb la 11, a la pestanya Competicions:**

- **Competició i fase de cada partit:** `competitions.competition_for()` treu la competició del nom del torneig de GRID (`"Worlds - 2026 (Swiss: Swiss)"` → «Worlds 2026», id `worlds-2026`); sense torneig (API de LoL Esports, partits antics), la lliga i l'any. La fase és el `nameShortened` del torneig (id: el del torneig de GRID). `series_to_event` les posa a l'esdeveniment i `store.match_document_from_event` les desa a cada partit (`competition{id, name}`, `competitionId`, `phase{id, name}`), amb els ids dels equips (`teamIds`).
- **«Primers» de cada partida:** `grid.team_firsts()` llegeix `completedFirst` de `destroyTower`, `slayDragon` (compta tots els dracs, de manera que és el primer drac) i `slayBaron`, i `firstKill` dels jugadors. El fotograma de cada equip porta `firsts` i `Game.firsts()` en fa `{"firstBlood": "red", "firstTower": "blue"…}`, que es desa a `Games/{id}.firsts`. Comprovat amb la final de Worlds (primera sang de Knight al primer joc, primera torre i primer drac de BLG).
- **Agregació (`competitions.py`, funcions pures):** a partir dels partits i dels jocs, `build_competition()` dona el document `Competitions/{id}` i un document per equip a `Competitions/{id}/Teams/{teamId}`:
  - **Per equip:** partits i partides jugats i guanyats, % de victòries, victòries amb el costat blau i amb el vermell, durada mitjana, kills i morts per partida, or per minut, torres, dracs i barons per partida, i primera sang, primera torre, primer drac i primer baró (`{count, games, rate}`, sobre les partides que tenen `firsts`).
  - **Per jugador** (dins del document de l'equip): partides, victòries, K/M/A totals, KDA, participació en kills mitjana, CS i or per minut, visió per partida, posició més habitual i els campions jugats amb partides i victòries.
- **Quan es calcula:** `store.refresh_competition()` llegeix tots els partits de la competició i, dels que han començat, els jocs (només els camps necessaris, `select`), i ho desa en lots; esborra els equips que ja no hi són. Es crida des d'`UpdateMatchState` (en començar el partit, a cada partida acabada i en acabar el partit; el `Timeout` passa a 120 s), des de `GetScheduledMatches` per a les competicions amb partits nous o canviats (així surten com a «pròximes»), i des d'`import_grid_series.py --apply`. Un error aquí només es registra: no atura el seguiment del partit.
- **`scripts/update_competitions.py`:** afegeix `competition`, `competitionId`, `phase` i `teamIds` als partits que no en tenen i recalcula totes les competicions (o una amb `--competition`). Simulació per defecte, `--apply` per escriure.
- **App:** pestanya **Equips** de la competició (abans «Estadístiques», amb un rànquing per xips; canviat el 9/12/2026): una taula (`TeamsTable`; el resum de partides jugades, durada mitjana i victòries del costat blau que hi havia a sobre es va treure el mateix dia) amb tots els equips de la competició (també els que encara no han jugat, `teamRows`), per ordre alfabètic per defecte. Columnes: V-D, % de victòries, or/min, kills, morts, durada, torres, dracs, barons, primera sang, primera torre i primer drac (aquests tres, si GRID els ha donat) i **% de barons** (`TeamMetric`). El % de barons (`baronShare` del backend: `{count, total, rate}`) és la part dels barons de les partides de l'equip que ha fet ell (2 de 3 → 67%); substitueix la columna de primer baró (canviat el 9/12/2026), que es continua calculant i surt a la pàgina de l'equip. Sense cap baró a les seves partides, «–». Tocant una capçalera s'ordena per aquella columna (del millor al pitjor segons `higherIsBetter`; un altre toc, al revés) i «Equip» torna a l'ordre alfabètic (`TeamSort`); els equips sense partides van al final. La columna de l'equip és fixa i les estadístiques es desplacen en horitzontal juntes; la columna triada es ressalta i porta una fletxa amb el sentit de l'ordre al costat del nom. Totes les capçaleres van en una sola línia: cada columna fa com a mínim 68 dp i, si el nom no hi cap, s'eixampla fins al que ocupa el nom en negreta més la fletxa (`columnWidths`, amb `rememberTextMeasurer`); sense fletxa, el nom va centrat a la columna, i a la columna activa el nom i la fletxa es centren junts. Els «primers» es diuen sencers («Primera sang», «First blood»…), sense abreujar. Amb els resultats amagats, la taula només mostra els equips. Tocant un equip s'obre la seva pàgina amb una graella d'estadístiques i una targeta per jugador (posició, partides, KDA, K/M/A mitjans, participació, CS/min, or/min, visió i els campions amb el balanç). Amb «Amaga els resultats», s'amaga fins que es revela.
- **Tests:** `test_competitions.py` (identificació, classificació, quadre, fase actual, estadístiques, `team_firsts`, *topics*) i `CompetitionsTest.kt` (lectura dels documents, rànquing, noms dels *topics*).
- **Pendent:** estadístiques per campió (picks, bans i victòries; els bans ja són al draft de cada joc) i l'MVP.

### 11. Classificació i quadre d'eliminatòries

Central Data dona la jerarquia del torneig (Play-Ins, Swiss, Knockouts). Amb els resultats es pot calcular la classificació de la fase suïssa (3-0, 2-1…) i dibuixar el quadre de les eliminatòries.

**Implementat (9/12/2026):**

- **Fases (`competitions.build_phases`):** una per `phase.id`, per ordre cronològic, amb l'estat (`upcoming`, `ongoing`, `live`, `completed`), el nombre de partits i de partits acabats, i el format, que es dedueix del nom: `swiss` («Swiss»), `bracket` («Knockouts», «Playoffs», «Final»…) o `groups` (la resta: lliga regular, Play-Ins).
- **Classificació (`standings`):** balanç en partits i en partides de cada equip; els partits en directe només compten les partides ja guanyades. Ordre: victòries, derrotes, diferència de partides; els empatats comparteixen posició. A la fase suïssa, `qualified` amb 3 victòries i `eliminated` amb 3 derrotes (`SWISS_TARGET`).
- **Quadre (`bracket_rounds`):** si una fase d'eliminatòries té 2ⁿ − 1 partits (també amb rivals encara «TBD»), es reparteixen per ordre cronològic en rondes de 2ⁿ⁻¹, …, 2 i 1 partit; si no, la ronda de cada partit és una més que la dels partits anteriors dels seus equips. Noms des del final: `final`, `semifinals`, `quarterfinals`, `round_of_16`…
- **Fase suïssa per rondes (afegit el 9/12/2026):** `swiss_rounds()` dona un grup per ronda i balanç (`section = "swiss"`, `column` = la ronda, `name` = el balanç amb què hi arribaven els equips, p. ex. `"1-0"`), ordenats de més a menys victòries. La ronda d'un partit és una més que els partits que ja han jugat els seus equips a la fase; els partits amb un rival encara desconegut van a la ronda següent, al grup `"?"`. A l'app (`SwissRounds`), una columna per ronda («Ronda 1»…«Ronda 5»), separades 32 dp, i cada grup en un requadre propi (`SwissGroup`) amb una capçalera (balanç i nombre de partits) i les targetes dels partits a sota. La vora i la capçalera porten el color del que s'hi juga: verd si el guanyador es classifica (2 victòries), vermell si el perdedor queda eliminat (2 derrotes), daurat a 2-2, i gris a la resta. La taula de la classificació va sota el quadre.
- **Doble eliminació (afegit el 9/12/2026):** el Play-In de Worlds 2026 és un GSL de 4 equips (dos partits inicials, partit de guanyadors, partit de perdedors, final de perdedors i partit de classificació), que abans sortia com a taula. `is_double_elimination()` el reconeix pels resultats: algun equip torna a jugar després de perdre, ningú no juga amb dues derrotes i un equip sense derrotes només s'enfronta a un amb una derrota a l'últim partit (una lliga o uns grups ho incompleixen de seguida). La fase passa al format `double_elimination` i `double_elimination_rounds()` en fa les rondes amb `section` (`upper`, `lower`, `final`) i `column`: cada quadre a la columna del número de ronda i el partit decisiu a la dreta. A la classificació, eliminats amb 2 derrotes i classificat el guanyador del partit decisiu. A l'app (`DoubleBracket`), com el quadre oficial: «Ronda 1», «Ronda 2»…, quadre de guanyadors a dalt, «Quadre de perdedors» a sota i el decisiu centrat entre tots dos. Les rondes de l'eliminatòria directa també porten `section` i `column`.
- **Fase actual (`current_phase`):** la que es juga ara; si no, la pròxima que comença després d'una d'acabada; si no, l'última.
- **App, pestanya Competicions** (nova a la barra inferior, entre Esports i Seguint): llista de competicions en curs (amb «EN DIRECTE» o «EN CURS»), pròximes i acabades, amb la fase actual i les dates. Dins d'una competició, capçalera (logotip, dates, estat, partits jugats) i dues pestanyes que es poden canviar lliscant (al principi n'hi havia tres; «Partits» es va treure el 9/12/2026, perquè els partits ja surten al quadre):
  - **Classificació:** xips amb les fases (la seleccionada amb vora daurada; un punt a la que es juga ara) i la taula (#, equip, V-D, partides), amb una línia daurada sota els classificats de la suïssa. Les eliminatòries surten com a quadre: una columna per ronda que es desplaça en horitzontal, i cada partit a l'altura dels dos d'on surten els seus equips.
  - Els partits de la fase surten al quadre (suïssa i eliminatòries) o, a les lligues i grups, sota la taula (en directe, pròxims i jugats, amb la mateixa targeta i campaneta que a Esports).
  - **Equips:** vegeu el punt 10.
- **Mode sense spoilers:** la classificació (quan ja hi ha resultats), el quadre i les estadístiques s'amaguen amb una targeta «Mostra els resultats», i els marcadors de les targetes dels partits, com a la resta de l'app.
- **Dades (`CompetitionRepository`):** escolta `Competitions` (llista), `Competitions/{id}`, `Competitions/{id}/Teams` i els partits amb `competitionId` (sense `orderBy`, perquè no calgui cap índex compost). Regles de Firestore: lectura pública de `Competitions`.

### 12. Pàgines d'equip i cara a cara

- Pàgina d'equip amb el logotip i els colors de GRID (`logoUrl`, `colorPrimary`), la plantilla i l'historial de partits.
- Balanç de dos equips (cara a cara) a la targeta de Pròxims.
- Fer servir els colors dels equips per pintar el detall del partit.

**Implementat (10/12/2026): pestanya Equips, pàgina de l'equip i cara a cara.** Els colors al detall del partit es descarten: el detall pinta cada equip segons el costat (blau o vermell) on juga cada partida, i amb el color de l'equip es perdria.

- **Cara a cara:** `teams.head_to_head()` compta, per a cada partit pròxim (`scheduled`) d'un equip, els partits acabats contra el mateix rival (reconegut pel codi, `team_key`, de manera que també compten els partits antics amb els ids de l'API de LoL Esports) i les victòries de cadascun. `store.save_team_group()` el desa a `Matches/{id}.headToHead{matches, wins{teamId: n}}` (només si ha canviat), de manera que s'actualitza quan es programa el partit, quan acaba qualsevol partit dels dos equips i amb `update_teams.py --apply`. A l'app, `Match.headToHead` (`HeadToHead`) i, a la targeta del partit pròxim (`MatchCard`), sota el format: «Cara a cara: GEN 2-1 BLG», «Primer enfrontament» o, amb el mode sense spoilers, «Cara a cara: toca per veure'l» (revela com el marcador). Tests: `test_teams.py` i `TeamsTest.kt`.

- **Què no dona GRID:** les consultes que ja es fan a Open Access no porten ni la regió ni la plantilla dels equips. Es dedueixen de les dades que ja hi ha (vegeu «Per comprovar» per a la plantilla).
- **Colors (`grid.py`):** `SERIES_FIELDS` demana també `colorPrimary` i `colorSecondary` dels equips. `series_to_event` els posa a cada equip com a `color` i `colorSecondary` (només si GRID els dona) i `store.match_document_from_event` els conserva a `Matches/{id}.teams[]`. Els partits ja desats no en tenen fins que es tornen a importar (`import_grid_series.py --apply`).
- **Regió (`regions.py`):** per ordre, (1) la lliga regional del partit més recent de l'equip (LCK, LPL, LEC, LCS, LCP, CBLOL; també els noms antics com «LTA North» → LCS o «PCS» → LCP), de manera que quan Open Access afegeixi lligues les regions sortiran soles; (2) una taula fixa amb els 19 equips de Worlds 2026 per id de GRID (`TEAM_REGIONS`) i, si l'id no hi és, pel codi (`TEAM_CODE_REGIONS`); (3) `other`. Els torneigs internacionals (Worlds, MSI, First Stand) no compten.
- **`Teams/{teamId}` (`teams.py`, funcions pures):** `build_team()` dona `id`, `code`, `name`, `image`, `color`, `colorSecondary` (del partit més recent que els porta), `region{id, name}`, `record{matches, matchWins, games, wins}` (partits acabats de totes les competicions, amb el marcador de cada partit), `roster`, `rosterCompetition{id, name}`, `competitions[{id, name}]` (de la més recent a l'antiga), `live`, `lastMatchTime` i `nextMatchTime`.
- **Plantilla:** els jugadors de les partides de l'equip (`Games/{id}.players` del seu costat) a la **competició més recent** on ha jugat. Per jugador: `playerId`, `name` (el més recent), `role` (la posició més habitual), `games`, `wins`, `current` (ha jugat l'última partida) i els tres campions més jugats. Ordre: els titulars per posició (top, jungla, mid, ADC, suport) i després els suplents per partides. Un equip que encara no ha jugat no té plantilla.
- **Quan es calcula (`store.refresh_teams`):** per equip, una consulta dels seus partits (`teamIds` `array-contains`, sense índex compost) i els jocs dels que han començat (només `teams.GAME_FIELDS`). `refresh_competition_of` (des d'`UpdateMatchState`: inici del partit, cada joc acabat i final) actualitza també els dos equips del partit; `GetScheduledMatches`, els equips dels partits nous o canviats (camp `teamsUpdated` del resultat); `import_grid_series.py --apply`, els equips importats. Un error aquí només es registra.
- **Equips duplicats (afegit el 10/12/2026):** la primera simulació de `update_teams.py` va donar 48 equips, amb GEN, HLE, T1, DK, C9, G2 i BLG dues vegades: els partits antics de l'API de LoL Esports tenen uns altres ids (`100205573495116443`…), sense colors ni jugadors. Ara els ids amb el mateix codi són el mateix equip (`teams.team_key`, amb `CODE_ALIASES` per als canvis de nom: `TL` → `TLAW`, `KOI` → `MKOI`): `team_groups()` els agrupa, el document es desa amb l'id del partit més recent (el de GRID, `primary_id`) i els altres van a `aliases`. El balanç, les competicions i l'historial inclouen els partits de tots els ids; la plantilla continua sortint de la competició més recent. `store.team_group(id)` troba els ids d'un equip (pàgines desades amb el mateix codi o que el tenen com a àlies), `save_team_group()` desa la pàgina i esborra els documents dels àlies, i `team_matches()` fa servir `array-contains-any` (com a molt 30 ids). A l'app, `TeamProfile.aliases` i `ids`: els partits s'escolten amb `whereArrayContainsAny`, i un id antic (p. ex. des de la pàgina de l'equip d'una competició antiga, o un equip seguit amb l'id antic) obre la pàgina que el té com a àlies. També s'han afegit a la taula de codis de `regions.py` els equips dels Worlds antics (MAD, KOI, BDS, SK, XL, NRG, LNG, DRX, KDF, BRO, LSB…), que sortien a «Altres regions», i els noms es desen sense espais als extrems («Loki »). **Equips sense plantilla:** no es desen (`teams.has_roster`; `save_team_group` esborra la pàgina si ja hi era) i l'app tampoc no els mostra a la llista: són els que només surten als partits antics, sense jugadors, o els que encara no han jugat cap partida.
- **`scripts/update_teams.py`:** crea o recalcula totes les pàgines (o les d'un equip amb `--team`). Simulació per defecte (regió, balanç, color i titulars de cada equip), `--apply` per escriure.
- **Regles de Firestore:** lectura pública de `Teams/{teamId}`.
- **Cinc pestanyes (10/12/2026):** per separar la informació, la pàgina de l'equip té ara **Plantilla** (estadístiques dels jugadors), **Estadístiques** (de l'equip), **Detalls**, **Competicions** i **Partits** (`ProfileTab`, amb el text de cada pestanya). Un desplegable de competició (`CompetitionDropdown`, abans uns xips) surt a la Plantilla, a les Estadístiques i als Partits (filtrats per `competitionId`) i comparteix la competició triada; amb una sola competició només en mostra el nom.
- **Estadístiques dels jugadors a la pàgina de l'equip (10/12/2026):** la pestanya Plantilla mostra les targetes de jugador de la pàgina de l'equip a la competició (`PlayerCard`, ara `internal` i amb «Titular» / «Suplent»), llegides de `Competitions/{id}/Teams` (`CompetitionRepository.teams`, buscant l'equip per tots els seus ids). Xips amb les competicions de l'equip (`CompetitionChips`; per defecte, la de la plantilla). Amb els resultats amagats, les files de la plantilla sense victòries i la targeta «Mostra els resultats». Si la competició no té estadístiques dels jugadors (partits antics), la plantilla d'abans o un avís. A sobre dels jugadors, també les **estadístiques de l'equip** a la mateixa competició (`TeamStatsCard`, ara `internal`), amagades amb el mode sense spoilers.
- **Seguint dins del Perfil (10/12/2026):** la pestanya Seguint ja no és a la barra inferior (Esports, Competicions, Equips i Perfil): s'obre des d'una fila «Seguint» del Perfil, amb una barra amb el botó enrere (`FollowingRoute(onBack = …)`).
- **App, pestanya Equips** (nova a la barra inferior, entre Competicions i Seguint; `TeamsScreen.kt`): tots els equips agrupats per regió (`groupByRegion`, en l'ordre de `Region`: LCK, LPL, LEC, LCS, LCP, CBLOL i «Altres regions»), per ordre alfabètic dins de cada regió, amb xips a dalt per filtrar-ne una («Totes» per defecte; només surten les regions amb equips). Cada fila: franja amb el color de l'equip, logotip, codi (i campaneta si se segueix), nom i, a la dreta, «EN DIRECTE» o la data del pròxim partit.
- **App, pàgina de l'equip** (`TeamProfileScreen.kt`, ruta `team/{teamId}`): barra amb el botó **Segueix**, capçalera amb un degradat del color de l'equip, logotip, codi, regió, «EN DIRECTE» si juga ara i el balanç total. Dues pestanyes que es poden canviar lliscant, primer la plantilla i després els partits (canviat el 10/12/2026; al principi l'ordre era l'invers):
  - **Partits:** tots els partits de l'equip (`TeamRepository.matches`, `Matches` amb `whereArrayContains("teamIds", id)`), separats en en directe, pròxims i jugats, amb `MatchCard` (campaneta, marcador amagat amb el mode sense spoilers). La pestanya porta un punt vermell si n'hi ha un en directe.
  - **Plantilla:** els jugadors (posició, nom, «Titular» / «Suplent» si n'hi ha de suplents, partides i, amb els resultats visibles, victòries, i els campions més jugats); els detalls (nom, abreviatura, regió, colors, balanç total, pròxim i últim partit) i les competicions de l'equip, que obren la pàgina de l'equip dins de la competició (estadístiques).
  - Si el backend encara no ha calculat `Teams/{id}`, la pàgina s'obre igualment amb les dades del partit més recent (`fallbackProfile`) i els partits.
- **Enllaços:** des de Seguint, els equips seguits obren aquesta pàgina (abans, la de la competició, i no s'obrien si l'equip no sortia a cap competició; `followedTeams` fa servir ara també `Teams` per al nom i el logotip). La pàgina de l'equip dins d'una competició té l'enllaç «Pàgina de l'equip» (si s'hi ha arribat des de la pàgina de l'equip, hi torna enrere en lloc d'apilar-ne una altra). Des del 10/12/2026, tocar un equip en una competició (classificació, quadre o taula d'equips) obre directament la pàgina de l'equip; les estadístiques a la competició s'obren des de la seva llista de competicions.
- **Tests:** `test_teams.py` (regions, informació, balanç, competicions, plantilla, document, `refresh_teams` i `refresh_competition_of`), `test_grid.py` (colors), `test_handlers_flow.py` (equips de `GetScheduledMatches`) i `TeamsTest.kt` (lectura de `Teams`, agrupació per regió, colors, `fallbackProfile`, `followedTeams`).
- **Per comprovar:** la taula de regions (`regions.py`) s'ha fet a mà a partir dels equips de Worlds 2026; si algun equip és d'una altra regió, n'hi ha prou de canviar-la i executar `update_teams.py --apply`. Caldria mirar amb `grid_explore.py fields --central Player` si Central Data dona els jugadors de cada equip amb Open Access: llavors la plantilla podria sortir de GRID (també amb els jugadors que encara no han jugat). No s'ha pogut provar perquè l'entorn on s'ha fet no arriba a GRID.
- **Sense compilar:** l'app no s'ha pogut compilar a l'entorn on s'ha fet (sense SDK d'Android): cal compilar-la i passar els tests a Android Studio.

### 13. Avís de qualitat de dades

Si `valid` és `false` o `productServiceLevels` no és `FULL`, mostrar «dades incompletes» en comptes d'estadístiques errònies.

## Seguiment i subscripcions

Ara només es pot seguir partit a partit: cada partit és un *topic* de FCM (l'id del partit), l'app s'hi subscriu en tocar la campaneta i la llista es desa a `Users/{uid}.subscribedMatches` (o en local, sense compte). Les propostes següents permeten seguir un equip o una competició sencera i rebre els avisos de tots els seus partits sense haver-los d'anar marcant un per un.

| # | Funcionalitat | Dades | Esforç |
|---|---|---|---|
| 14 | Subscripció a equips ✅ | Ids d'equip de GRID (`teams[].baseInfo.id`) | Mitjà |
| 15 | Subscripció a competicions ✅ | Lliga de cada partit (`league`, `LEAGUES`) | Mitjà |

**Implementat (9/12/2026), la 14 i la 15:**

- **App:** botó **Segueix / Seguint** (campaneta i text, daurat quan se segueix) a la barra superior de la pantalla d'una competició i de la de l'equip (dins de la competició). `SubscriptionRepository` té ara tres llistes amb la mateixa lògica (en local i, amb sessió, a `Users/{uid}`): partits (`subscribedMatches`, *topic* = id del partit), equips (`subscribedTeams`, `team-<id>`) i competicions (`subscribedCompetitions`, `competition-<id>`). En iniciar sessió s'uneixen totes tres amb les del compte, i amb un token nou es tornen a subscriure tots els *topics*. A la llista de competicions, una campaneta al costat del nom de les seguides.
- **Backend (`messaging.py`):** `match_topics(match)` dona el *topic* del partit, els dels dos equips (si no són «TBD») i el de la competició (`Match.competition_id`, desat a l'`engine` del partit). Cada avís s'envia **un sol cop** amb una condició de FCM (`'3012986' in topics || 'team-47351' in topics || …`, com a molt 5 *topics*); si només hi ha el del partit, amb `topic=` com abans. Els avisos de la partida fan servir `Game.topics`, que `GameIsLive` omple en crear el joc (així `UpdateGameState` no ha de llegir el partit cada minut); els jocs anteriors només tenen el del partit.
- **Totes les notificacions:** com demanava la funcionalitat, seguir un equip o una competició envia tots els avisos dels seus partits (no només l'inici i el resultat). Les preferències del Perfil (punt 8) els filtren igual que els dels partits seguits.
- **Regles de Firestore:** `Users/{uid}` admet `subscribedTeams` (com a molt 200) i `subscribedCompetitions` (100), opcionals.
- **Pestanya Seguint (afegit el 9/12/2026):** tres blocs per ordre, **Competicions**, **Equips** i **Partits** (aquest amb els apartats d'abans: en directe, pròximament i resultats). Les competicions fan servir la mateixa fila que la pestanya Competicions i obren la competició. Cada equip mostra el logotip, el codi, el nom i la competició on s'obre la seva pàgina (`followedTeams()`: la que té un partit en directe, si no una en curs, si no la més recent), i una campaneta per deixar-lo de seguir; si encara no surt a cap competició, ho diu i no s'obre. Estirar per refrescar també refresca les competicions.
- **Partits dels equips i competicions seguits a Seguint (afegit el 9/12/2026):** el bloc **Partits** mostra els partits seguits amb la campaneta i també els que juga un equip seguit o són d'una competició seguida (`isFollowedMatch()`: l'id del partit, `competitionId` o els ids dels equips, sense els «TBD»). Es filtren les llistes que l'app ja escolta (en directe, els 150 pròxims i els 60 últims resultats), sense cap consulta nova. La campaneta de cada targeta continua indicant només si el partit se segueix directament; les notificacions arriben igualment pel *topic* de l'equip o de la competició.
- **Pendent:** l'avís previ («T1 juga d'aquí a 1 hora»). La pàgina d'equip fora d'una competició ja existeix (punt 12, 10/12/2026): els equips seguits l'obren des de Seguint.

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
| 17 | Widget de pròxims partits | Partits `scheduled` seguits (i dels equips i lligues seguits, punts 14 i 15) | Mitjà |
| 18 | Widget de partits en directe | Partits `live` seguits i missatges de FCM | Mitjà |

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

### 17. Widget de pròxims partits

Un widget per a la pantalla d'inici amb els propers partits que l'usuari segueix, sense haver d'obrir l'app.

- **Aspecte:** fons fosc arrodonit com l'app, una capçalera («★ Seguint», o el nom de l'equip o la lliga) amb la icona de l'app, i una graella de targetes. Cada targeta té el logotip d'un equip a cada costat i, al mig, el dia («ds. 12 des.») i l'hora («18:30»), en l'idioma i la zona horària del mòbil.
- **Mides:** s'adapta a la mida que triï l'usuari (1 partit en petit, 2 en una fila, 4 en una graella de 2×2).
- **D'on surten els partits:** en una primera versió, els partits seguits (`subscribedMatches`) que encara no han començat. Amb els punts 14 i 15, també els dels equips i les lligues seguits. En afegir el widget, una pantalla de configuració permet triar la font: «Tots els que segueixo», un equip concret («Equip favorit») o una lliga.
- **En tocar:** una targeta obre el detall del partit (com les notificacions). La capçalera obre la pantalla Seguint.
- **Sense partits:** «No segueixes cap partit pròxim» i un botó per obrir Esports.

### 18. Widget de partits en directe

Un segon widget amb els partits seguits que s'estan jugant ara.

- **Contingut de cada partit:** logotips i codis dels equips, el marcador de la sèrie (1-0), la partida que es juga («Partida 2»), el rellotge de joc, les kills, la diferència d'or i l'últim esdeveniment («BLG ha matat el baró»). Si n'hi ha diversos alhora, en surt una llista.
- **Rellotge:** amb un `Chronometer` (que Glance permet amb `AndroidRemoteViews`), el rellotge corre sol sense actualitzar el widget cada segon. La base és «ara − temps de joc» i s'atura quan la partida està en pausa. Igualment, el temps mostrat va 5 minuts per darrere del directe, com totes les dades d'Open Access.
- **Sense partits en directe:** el widget mostra el pròxim partit seguit («Pròxim: T1 vs GEN, 18:30»), de manera que mai no queda buit.
- **Mode sense spoilers:** si està activat, el widget no mostra el marcador, les kills ni l'or, només que el partit està en directe.
- **En tocar:** obre el detall del partit, a la partida que s'està jugant.

### Com fer-los (17 i 18)

- **Jetpack Glance** (`androidx.glance:glance-appwidget`): els widgets s'escriuen amb una API semblant a Compose, amb `SizeMode.Responsive` per a les mides. Cal afegir la dependència al catàleg de versions i registrar els receptors a l'`AndroidManifest.xml`.
- **Actualització:** un widget no pot tenir listeners de Firestore oberts.
  - **Pròxims:** un `PeriodicWorkRequest` de WorkManager (com a molt cada 15 minuts, el mínim d'Android) llegeix els partits i desa el resultat a l'estat del widget. També s'actualitza quan l'usuari segueix o deixa de seguir un partit (`SubscriptionRepository`).
  - **Directe:** s'actualitza amb cada missatge de FCM que ja arriba a `LiveEventMessagingService` per als partits seguits. No cal cap consulta: n'hi ha prou que el backend afegeixi a les dades del missatge (`messaging.py`) el marcador, les kills, l'or, el temps de joc i si està en pausa.
- **Logotips:** Glance necessita imatges com a `Bitmap`. El worker baixa els logotips amb Coil i els desa en una memòria cau local perquè el widget no depengui de la xarxa.
- **Sense compte:** els partits seguits es desen en local quan no s'ha iniciat sessió (`SubscriptionRepository`), així que el widget ha de funcionar igualment.
- **Bateria:** en directe, una actualització per esdeveniment (com a molt unes quantes per minut) és poc. Fora del directe, el widget de pròxims no cal que s'actualitzi més d'unes poques vegades l'hora.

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
- **~~Monstres indistingibles~~ (corregit el 9/12/2026):** els `type` dels `nonPlayerCharacters` són genèrics, però l'`id` diu quin monstre és (`baron`, `elderDragon`, `oceanDrake`…) i `respawnClock` funciona: el compte enrere «pròxim baró» és fiable (punt 7).
- **6 lectures per minut i sèrie:** el límit de Series State per sèrie no es pot augmentar amb Open Access (vegeu el punt 7).
- **Sense retransmissions ni VOD:** `streams` arriba buit.
- **Sense rol:** `players[].roles` arriba buit (no se sap qui és top, jungla…; es dedueix amb `positions.py`).

## Prioritat proposada

Totes tres són visibles i aprofiten dades que ja arriben:

1. **Draft i taula de jugadors (1, 2, 9):** ✅ fet (`Games/{id}.draft` i `Games/{id}.players`).
2. **Gràfic d'or (3):** ✅ fet (`Games/{id}.goldTimeline`).
3. **Estadístiques de Worlds 2026 (10):** ✅ fet (`Competitions/{id}`, pestanya Competicions).

En últim lloc, sempre: **monetització** (anuncis i subscripció sense anuncis), quan hi hagi llicència comercial de GRID.
