# Full de ruta: noves funcionalitats amb GRID

Idees de funcionalitats que es poden fer amb les dades que ja dona l'API de GRID (Open Access), tant per al seguiment en directe com per a les partides acabades. Les consultes i els valors reals de GRID són a [`GRID_API.md`](GRID_API.md).

> **Estat (2/12/2026):** implementada la 1 (draft en directe). La resta són propostes.

## Punt de partida

Ara mateix [`grid.py`](../backend/src/leagueoftext/grid.py) converteix cada lectura de Series State en un fotograma de `livestats` i només en conserva una part: kills, or, torres, inhibidors, barons i dracs per equip, i la cronologia d'esdeveniments. La consulta `SeriesDetail` ja porta molts més camps (draft, jugadors, objectes, objectius secundaris…) que es descarten. **La majoria de propostes no necessiten cap consulta nova a GRID**, només desar i mostrar dades que ja arriben.

Llegenda d'esforç: **baix** (camp ja a la consulta, només desar-lo i mostrar-lo) · **mitjà** (cal lògica nova o un canvi al model de Firestore) · **alt** (scripts per lots, càlculs agregats o pantalles noves).

## Partides en directe

| # | Funcionalitat | Dades de GRID | Esforç |
|---|---|---|---|
| 1 | Draft en directe ✅ | `draftActions`, `titleVersion` | Baix |
| 2 | Taula de jugadors | `players[]` (`GamePlayerStateLol`) | Baix |
| 3 | Gràfic de diferència d'or | `moneyDifference`, `netWorth` | Mitjà |
| 4 | Objectius secundaris i «primers» | `objectives[]`, `completedFirst` | Baix |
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

### 3. Gràfic de diferència d'or

`UpdateGameState` ja llegeix l'estat 4 vegades per minut.

- Desar `moneyDifference` (o la diferència de `netWorth`) un cop per minut en un array, p. ex. `goldTimeline` a `Games/{id}`.
- Dibuixar la corba d'or amb marques als dracs, barons i torres de la cronologia.

### 4. Objectius secundaris i «primers»

- Larves del Buit (`slayVoidGrub`), Herald (`slayRiftHerald`), plaques (`destroyTurretPlate…`) i crancs (`slayRiftScuttler…`): notificacions noves opcionals o un resum de la primera fase.
- `completedFirst` diu qui ha fet la primera torre, el primer drac i el primer baró: fila de distintius al detall.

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

- Taula de jugadors final amb objectes acabats, dany i visió.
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

## Limitacions d'Open Access

- **Sense esdeveniments amb hora exacta:** no hi ha Series Events. El moment de cada kill o drac només es coneix amb la precisió de la lectura (uns 15 s) i amb 5 min de retard.
- **Sèries importades sense cronologia:** Series State només dona l'estat actual. Les sèries importades un cop acabades només tenen l'estat final, sense gràfic d'or ni cronologia. Això només existirà per a les partides que el backend segueixi en directe.
- **Monstres indistingibles:** `nonPlayerCharacters` té `respawnClock`, però els tipus són genèrics (`ATierNPC`, `STierNPC`…). Un comptador de «pròxim baró en X» no és fiable.
- **Sense retransmissions ni VOD:** `streams` arriba buit.
- **Sense posicions:** `players[].roles` arriba buit.

## Prioritat proposada

Totes tres són visibles i aprofiten dades que ja arriben:

1. **Draft i taula de jugadors (1, 2, 9):** ampliar el que `grid.py` desa a `Games/{id}` (p. ex. `draft` i `players`) i mostrar-ho al detall.
2. **Gràfic d'or (3):** desar un punt per minut a `UpdateGameState`.
3. **Estadístiques de Worlds 2026 (10):** script per lots sobre les 46 sèries.
