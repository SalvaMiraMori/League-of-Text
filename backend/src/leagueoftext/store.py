"""Accés a Firestore.

Model de dades (una sola col·lecció amb un camp ``state``, en lloc de moure documents
entre ``ScheduledMatches``, ``LiveMatches`` i ``CompletedMatches``)::

    Matches/{matchId}
        headToHead{matches, wins{teamId: n}}: partits pròxims, enfrontaments anteriors (teams.head_to_head)
        state: scheduled | live | completed
        startTime, bestOf, league{...}, blockName, teams[...], score{teamId: wins}, winnerId
        engine: estat intern del backend (Match.to_dict)
        Games/{gameId}
            number, state: unstarted | inProgress | completed, winnerId
            blueTeamId, redTeamId, playingSeconds, paused, stats{blue{...}, red{...}}
            draft{patch, complete, blue{teamId, bans[{champion, image}], picks[{champion, image, player, role}]}, red{...}, actions[...]}
            players{blue[...], red[...]}: per posició, {playerId, player, champion, image, role, kills, deaths,
                assists, level, gold, netWorth, items[{name, image}], kda, killParticipation, visionScore, cs,
                alive, respawnIn, health, maxHealth, multikills{"2": n…}}   (només GRID)
            goldTimeline[{seconds, blue, red}]: or de cada equip un cop per minut (gràfic d'or)
            map{bounds{minX, minY, maxX, maxY}, structures[{id, type, side, x, y, destroyed, health, maxHealth,
                respawnIn?}], monsters[{id, x, y, alive, respawnIn?}], players[{playerId, side, x, y, alive,
                respawnIn?}]}: minimapa de l'última lectura, en unitats del joc   (només GRID)
            engine: estat intern del backend (Game.to_dict)
            Notifications/{seq}: type, text, playingTime, side, stats{...}, players{...}, map{...} (en aquell moment)

    Players/{gridPlayerId}: name, role (top | jungle | mid | bot | support)   (per ordenar el draft)

    Competitions/{competitionId}: classificació de cada fase i dades de la competició
        Teams/{teamId}: estadístiques de l'equip i dels seus jugadors   (vegeu competitions.py)

    Teams/{teamId}: pàgina de l'equip: dades, colors, regió, balanç, plantilla i competicions
        (vegeu teams.py). ``aliases``: els altres ids del mateix equip (p. ex. els de l'API de LoL
        Esports dels partits antics), que no tenen document propi. L'historial de partits són els ``Matches`` amb ``teamIds`` que el contenen.

    Users/{uid}: subscribedMatches[...], subscribedTeams[...], subscribedCompetitions[...]   (l'escriu l'app)

Cada partit porta també ``competition{id, name}``, ``competitionId``, ``phase{id, name}`` i
``teamIds`` (vegeu :func:`match_document_from_event`), i cada joc acabat, ``firsts`` (qui ha fet la
primera sang, la primera torre, el primer drac i el primer baró).
"""
from __future__ import annotations

import logging
from functools import lru_cache
from typing import Iterable, Optional

import firebase_admin
from firebase_admin import credentials, firestore

from . import competitions, config, teams
from .game import Game, GameEvent
from .match import Match, team_from_api

log = logging.getLogger(__name__)

MATCHES = "Matches"
GAMES = "Games"
NOTIFICATIONS = "Notifications"
PLAYERS = "Players"
COMPETITIONS = "Competitions"
TEAMS = "Teams"

#: Camps dels jocs que calen per a les estadístiques de la competició (sense el mapa ni l'engine).
GAME_STATS_FIELDS = [
    "esportsGameId", "state", "winnerId", "blueTeamId", "redTeamId", "playingSeconds", "stats", "players", "firsts",
]

SCHEDULED = "scheduled"
LIVE = "live"
COMPLETED = "completed"

BATCH_LIMIT = 450  # Firestore permet 500 operacions per lot


def ensure_app() -> None:
    if firebase_admin._apps:
        return
    info = config.firebase_credentials_info()
    cred = credentials.Certificate(info) if info else credentials.ApplicationDefault()
    firebase_admin.initialize_app(credential=cred)


@lru_cache(maxsize=1)
def db():
    ensure_app()
    return firestore.client()


def match_ref(match_id: str):
    return db().collection(MATCHES).document(match_id)


def game_ref(match_id: str, game_id: str):
    return match_ref(match_id).collection(GAMES).document(game_id)


# --------------------------------------------------------------------------- partits


def get_match(match_id: str) -> Optional[dict]:
    snapshot = match_ref(match_id).get()
    return snapshot.to_dict() if snapshot.exists else None


def match_document_from_event(event: dict) -> dict:
    """Camps visibles per l'app a partir d'un esdeveniment de l'API."""
    details = event.get("match") or {}
    league = event.get("league") or {}
    raw_teams = details.get("teams") or event.get("teams") or []
    teams = [team_from_api(t).to_dict() for t in raw_teams]
    for team, raw in zip(teams, raw_teams):
        team.pop("wins", None)
        # Colors de GRID (pàgina de l'equip): es conserven si l'esdeveniment els porta.
        for key in ("color", "colorSecondary"):
            if raw.get(key):
                team[key] = raw[key]
    best_of = int((details.get("strategy") or {}).get("count") or 1)
    competition = event.get("competition") or competitions.competition_for(league.get("name", ""), event["startTime"])
    phase = event.get("phase") or competitions.phase_for(event.get("blockName", ""), str(league.get("id", "")))
    return {
        "esportsMatchId": str(details.get("id") or event["id"]),
        "startTime": event["startTime"],
        "bestOf": best_of,
        "numberOfGames": best_of,
        "blockName": event.get("blockName", ""),
        "league": {
            "id": str(league.get("id", "")),
            "name": league.get("name", ""),
            "slug": league.get("slug", ""),
            "image": (league.get("image") or "").replace("http://", "https://"),
        },
        "teams": teams,
        # Competició, fase i ids dels equips: pestanya Competicions i pàgines d'equip de l'app.
        "competition": competition,
        "competitionId": competition["id"],
        "phase": phase,
        "teamIds": competitions.team_ids({"teams": teams}),
    }


def upsert_scheduled_match(event: dict) -> None:
    doc = match_document_from_event(event)
    match_id = doc["esportsMatchId"]
    batch = db().batch()
    batch.set(match_ref(match_id), {**doc, "state": SCHEDULED, "updatedAt": firestore.SERVER_TIMESTAMP}, merge=True)
    games = event.get("games") or (event.get("match") or {}).get("games") or []
    for game in games:
        batch.set(
            game_ref(match_id, str(game["id"])),
            {"esportsGameId": str(game["id"]), "number": int(game.get("number", 0)), "state": "unstarted"},
            merge=True,
        )
    batch.commit()


def mark_match_live(event: dict, match: Match) -> None:
    """Passa el partit a ``live`` i refresca els equips (abans quedaven com a "TBD")."""
    doc = match_document_from_event(event)
    match_ref(match.match_id).set(
        {
            **doc,
            "state": LIVE,
            "score": match.wins(),
            "engine": match.to_dict(),
            "updatedAt": firestore.SERVER_TIMESTAMP,
        },
        merge=True,
    )


def load_match(match_id: str) -> Optional[Match]:
    data = get_match(match_id)
    if not data or "engine" not in data:
        return None
    return Match.from_dict(data["engine"])


def save_match(match: Match, completed: bool = False) -> None:
    update = {
        "engine": match.to_dict(),
        "score": match.wins(),
        "winnerId": match.winner,
        "updatedAt": firestore.SERVER_TIMESTAMP,
    }
    if completed:
        update["state"] = COMPLETED
    match_ref(match.match_id).set(update, merge=True)


def delete_match(match_id: str) -> None:
    """Esborra un partit programat que ha desaparegut o s'ha ajornat (i els seus jocs)."""
    ref = match_ref(match_id)
    _delete_documents(doc.reference for doc in ref.collection(GAMES).stream())
    ref.delete()


def _delete_documents(refs: Iterable) -> None:
    batch, count = db().batch(), 0
    for ref in refs:
        batch.delete(ref)
        count += 1
        if count == BATCH_LIMIT:
            batch.commit()
            batch, count = db().batch(), 0
    if count:
        batch.commit()


# --------------------------------------------------------------------------- jocs


def load_game(match_id: str, game_id: str) -> Optional[Game]:
    snapshot = game_ref(match_id, game_id).get()
    data = snapshot.to_dict() if snapshot.exists else None
    if not data or "engine" not in data:
        return None
    return Game.from_dict(data["engine"])


def load_player_roles(player_ids: Iterable[str]) -> dict[str, str]:
    """Posicions conegudes (``Players/{id}.role``) dels jugadors donats."""
    refs = [db().collection(PLAYERS).document(str(pid)) for pid in player_ids if pid]
    if not refs:
        return {}
    roles = {}
    for snapshot in db().get_all(refs):
        role = (snapshot.to_dict() or {}).get("role") if snapshot.exists else None
        if role:
            roles[snapshot.id] = role
    return roles


def save_game(game: Game, events: list[GameEvent]) -> None:
    """Desa l'estat del joc i els esdeveniments nous en un sol lot."""
    state = "completed" if game.winner else "inProgress"
    ids = game.team_ids()
    batch = db().batch()
    batch.set(
        game_ref(game.match_id, game.game_id),
        {
            "esportsGameId": game.game_id,
            "state": state,
            "winnerId": game.winner,
            "blueTeamId": ids["blue"],
            "redTeamId": ids["red"],
            "blueTeam": game.teams["blue"].name,
            "redTeam": game.teams["red"].name,
            "playingSeconds": int(game.playing_seconds),
            "paused": game.is_paused,
            "stats": game.current_stats(),
            "draft": game.draft,
            "players": game.players,
            "goldTimeline": game.gold_timeline,
            "map": game.map,
            "firsts": game.firsts(),
            "engine": game.to_dict(),
            "updatedAt": firestore.SERVER_TIMESTAMP,
        },
        merge=True,
    )
    for player_id, player in game.new_roles.items():
        batch.set(
            db().collection(PLAYERS).document(player_id),
            {**player, "updatedAt": firestore.SERVER_TIMESTAMP},
            merge=True,
        )
    game.new_roles = {}
    notifications = game_ref(game.match_id, game.game_id).collection(NOTIFICATIONS)
    for event in events[:BATCH_LIMIT]:
        batch.set(notifications.document(event.doc_id), {**event.to_firestore(), "createdAt": firestore.SERVER_TIMESTAMP})
    batch.commit()
    if len(events) > BATCH_LIMIT:  # gairebé impossible, però sense perdre res
        for chunk_start in range(BATCH_LIMIT, len(events), BATCH_LIMIT):
            extra = db().batch()
            for event in events[chunk_start:chunk_start + BATCH_LIMIT]:
                extra.set(notifications.document(event.doc_id), event.to_firestore())
            extra.commit()


# --------------------------------------------------------------------------- competicions


def _where(query, field: str, op: str, value):
    try:
        from google.cloud.firestore_v1.base_query import FieldFilter

        return query.where(filter=FieldFilter(field, op, value))
    except ImportError:  # versions antigues de google-cloud-firestore
        return query.where(field, op, value)


def competition_matches(competition_id: str) -> list[dict]:
    query = _where(db().collection(MATCHES), "competitionId", "==", competition_id)
    return [{**(snap.to_dict() or {}), "esportsMatchId": (snap.to_dict() or {}).get("esportsMatchId") or snap.id}
            for snap in query.stream()]


def competition_games(match_id: str) -> list[dict]:
    games = match_ref(match_id).collection(GAMES).select(GAME_STATS_FIELDS)
    return [snap.to_dict() or {} for snap in games.stream()]


def refresh_competition(competition_id: str) -> Optional[dict]:
    """Torna a calcular la classificació i les estadístiques d'una competició i les desa.

    Llegeix tots els partits de la competició i els jocs dels que ja han començat (uns 180 documents
    per a un Worlds sencer). Es crida quan un partit comença o s'acaba un joc, i des de
    ``scripts/update_competitions.py``.
    """
    matches = competition_matches(competition_id)
    if not matches:
        return None
    games = {m["esportsMatchId"]: competition_games(m["esportsMatchId"]) for m in matches if m.get("state") != SCHEDULED}
    competition = next((m["competition"] for m in matches if m.get("competition")), {"id": competition_id})
    ref = db().collection(COMPETITIONS).document(competition_id)
    # Dades del torneig de GRID (properes competicions): fases sense partits, logotip i data final.
    snapshot = ref.get()
    tournament = (snapshot.to_dict() or {}).get("tournament") if snapshot.exists else None
    doc, teams = competitions.build_competition(competition, matches, games, tournament)

    existing = {snap.id for snap in ref.collection(TEAMS).select([]).stream()}
    batch, count = db().batch(), 0

    def add(operation) -> None:
        nonlocal batch, count
        operation(batch)
        count += 1
        if count == BATCH_LIMIT:
            batch.commit()
            batch, count = db().batch(), 0

    add(lambda b: b.set(ref, {**doc, "updatedAt": firestore.SERVER_TIMESTAMP}))
    for team_id, team in teams.items():
        add(lambda b, t=team_id, d=team: b.set(ref.collection(TEAMS).document(t), {**d, "updatedAt": firestore.SERVER_TIMESTAMP}))
    for team_id in existing - set(teams):
        add(lambda b, t=team_id: b.delete(ref.collection(TEAMS).document(t)))
    if count:
        batch.commit()
    log.info("Competició %s actualitzada: %d partits, %d equips", competition_id, len(matches), len(teams))
    return doc


def competition_has_matches(competition_id: str) -> bool:
    """Si hi ha algun partit desat d'aquesta competició (llegeix un sol document)."""
    query = _where(db().collection(MATCHES), "competitionId", "==", competition_id).select([]).limit(1)
    return any(True for _ in query.stream())


#: Resultats de :func:`save_upcoming_competition`.
COMPETITION_CREATED = "created"
COMPETITION_UPDATED = "updated"
COMPETITION_UNCHANGED = "unchanged"
#: La competició ja té partits: s'han desat les dades del torneig i cal recalcular-la (refresh_competition).
COMPETITION_NEEDS_REFRESH = "needs_refresh"


def save_upcoming_competition(info: dict) -> str:
    """Desa una competició de :func:`grid.upcoming_competitions` a ``Competitions/{id}``.

    * Si encara no té cap partit, el document surt del torneig (:func:`competitions.upcoming_competition`):
      dates, logotip i fases, sense classificació. Només s'escriu si ha canviat.
    * Si ja en té, el document el calcula :func:`refresh_competition` a partir dels partits: aquí
      només s'hi afegeix el camp ``tournament`` (si ha canviat) i es retorna ``needs_refresh``.
    """
    competition = info["competition"]
    tournament = info["tournament"]
    ref = db().collection(COMPETITIONS).document(competition["id"])
    snapshot = ref.get()
    existing = snapshot.to_dict() if snapshot.exists else None

    if competition_has_matches(competition["id"]):
        if existing and existing.get("tournament") == tournament:
            return COMPETITION_UNCHANGED
        ref.set({"tournament": tournament, "updatedAt": firestore.SERVER_TIMESTAMP}, merge=True)
        return COMPETITION_NEEDS_REFRESH

    doc = competitions.upcoming_competition(competition, info.get("league") or {}, tournament)
    if existing and all(existing.get(key) == value for key, value in doc.items()):
        return COMPETITION_UNCHANGED
    ref.set({**doc, "updatedAt": firestore.SERVER_TIMESTAMP})
    log.info("Propera competició %s desada (%d fases)", competition["id"], len(doc["phases"]))
    return COMPETITION_CREATED if existing is None else COMPETITION_UPDATED


def refresh_competition_of(match_id: str) -> None:
    """Actualitza la competició d'un partit i les pàgines dels seus dos equips (``Teams``).

    Un error aquí no ha d'aturar el seguiment del partit.
    """
    data = {}
    try:
        data = get_match(match_id) or {}
        competition_id = data.get("competitionId")
        if competition_id:
            refresh_competition(competition_id)
    except Exception:  # noqa: BLE001
        log.exception("No s'ha pogut actualitzar la competició del partit %s", match_id)
    try:
        refresh_teams(data.get("teamIds") or competitions.team_ids(data))
    except Exception:  # noqa: BLE001
        log.exception("No s'han pogut actualitzar els equips del partit %s", match_id)


# --------------------------------------------------------------------------- equips


def team_matches(team_ids) -> list[dict]:
    """Tots els partits d'un equip (un id o tots els seus ids): ``teamIds`` ``array-contains`` o
    ``array-contains-any`` (com a molt 30 ids per consulta). No cal cap índex compost."""
    ids = sorted({str(t) for t in ([team_ids] if isinstance(team_ids, str) else team_ids) if t})
    found: dict[str, dict] = {}
    for start in range(0, len(ids), 30):
        chunk = ids[start:start + 30]
        query = (_where(db().collection(MATCHES), "teamIds", "array_contains", chunk[0]) if len(chunk) == 1
                 else _where(db().collection(MATCHES), "teamIds", "array_contains_any", chunk))
        for snap in query.stream():
            doc = snap.to_dict() or {}
            found[snap.id] = {**doc, "esportsMatchId": doc.get("esportsMatchId") or snap.id}
    return list(found.values())


def team_games(match_id: str) -> list[dict]:
    games = match_ref(match_id).collection(GAMES).select(teams.GAME_FIELDS)
    return [snap.to_dict() or {} for snap in games.stream()]


def team_group(team_id: str) -> set[str]:
    """Tots els ids del mateix equip que ``team_id`` (vegeu :mod:`teams`): els de les pàgines
    d'equip ja desades amb el mateix codi (o que el tenen com a àlies)."""
    ids = {str(team_id)}
    info = teams.team_info(team_id, team_matches(team_id))
    collection = db().collection(TEAMS)
    queries = [_where(collection, "aliases", "array_contains", str(team_id))]
    if info:
        key = teams.team_key(info)
        for code in {key, *(old for old, new in teams.CODE_ALIASES.items() if new == key)}:
            queries.append(_where(collection, "code", "==", code))
    for query in queries:
        for snap in query.stream():
            ids.add(snap.id)
            ids.update(str(a) for a in (snap.to_dict() or {}).get("aliases") or [])
    return ids


def stored_grid_teams() -> dict[str, Optional[dict]]:
    """``{teamId: grid}`` de totes les pàgines d'equip desades (``grid`` és ``None`` si encara no
    s'han demanat a GRID). Una sola consulta que només llegeix aquest camp."""
    return {snap.id: (snap.to_dict() or {}).get("grid") for snap in db().collection(TEAMS).select(["grid"]).stream()}


def _stored_grid_team(team_id: str) -> Optional[dict]:
    snapshot = db().collection(TEAMS).document(team_id).get()
    return (snapshot.to_dict() or {}).get("grid") if snapshot.exists else None


def save_team_group(team_ids, grid_team: Optional[dict] = None) -> Optional[dict]:
    """Calcula i desa la pàgina d'un equip a partir de tots els seus ids; esborra els documents
    dels ids que han passat a ser àlies (equips duplicats). Retorna el document (o ``None``).

    ``grid_team`` són les dades noves de l'equip a GRID (:func:`grid.get_teams`); si no n'hi ha, es
    fan servir les que ja hi havia desades (``Teams/{id}.grid``), perquè no es perdin.

    També desa el cara a cara (``headToHead``) de cada partit pròxim de l'equip.

    Els equips sense plantilla (cap partida amb jugadors: p. ex. els que només surten als partits
    antics de l'API de LoL Esports, o els que encara no han jugat) no tenen pàgina: si en tenien
    una, s'esborra."""
    matches = team_matches(team_ids)
    games = {m["esportsMatchId"]: team_games(m["esportsMatchId"]) for m in matches if m.get("state") != SCHEDULED}
    if grid_team is None and any(teams._entry(m, team_ids) for m in matches):
        grid_team = _stored_grid_team(teams.primary_id(team_ids, matches))
    doc = teams.build_team(team_ids, matches, games, grid_team)
    collection = db().collection(TEAMS)
    batch = db().batch()
    # Cara a cara amb el rival de cada partit pròxim (targeta de Pròxims): només si ha canviat.
    current = {m["esportsMatchId"]: m.get("headToHead") for m in matches}
    for match_id, h2h in teams.head_to_head(team_ids, matches).items():
        if current.get(match_id) != h2h:
            batch.set(match_ref(match_id), {"headToHead": h2h}, merge=True)
    if doc is None or not teams.has_roster(doc):
        for team_id in sorted({str(t) for t in ([team_ids] if isinstance(team_ids, str) else team_ids) if t}):
            batch.delete(collection.document(team_id))
        batch.commit()
        return None
    batch.set(collection.document(doc["id"]), {**doc, "updatedAt": firestore.SERVER_TIMESTAMP})
    for alias in doc["aliases"]:
        batch.delete(collection.document(alias))
    batch.commit()
    return doc


def refresh_teams(team_ids: Iterable[str], grid_teams: Optional[dict[str, dict]] = None) -> int:
    """Torna a calcular les pàgines ``Teams/{teamId}`` dels equips donats i les desa.

    Cada id s'amplia amb els altres ids del mateix equip (:func:`team_group`) i es fa una sola
    pàgina per equip. Es crida quan comença o s'acaba un partit o un joc (:func:`refresh_competition_of`),
    des de ``GetScheduledMatches`` per als equips dels partits nous, i des de
    ``scripts/update_teams.py`` i ``import_grid_series.py --apply``. Retorna quantes n'ha desat.

    ``grid_teams`` (``{id: equip}``, de :func:`grid.get_teams`) són dades noves de GRID per a alguns
    d'aquests equips; els altres conserven les que ja tenien desades.
    """
    saved, done = 0, set()
    grid_teams = grid_teams or {}
    for team_id in sorted({str(t) for t in team_ids if t}):
        if team_id in done:
            continue
        group = team_group(team_id)
        done |= group
        grid_team = next((grid_teams[i] for i in sorted(group) if i in grid_teams), None)
        if save_team_group(group, grid_team) is not None:
            saved += 1
    if saved:
        log.info("Pàgines d'equip actualitzades: %d", saved)
    return saved

