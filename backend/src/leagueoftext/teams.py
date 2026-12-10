"""Pàgines d'equip (pestanya Equips de l'app, punt 12 del full de ruta).

Un document per equip, ``Teams/{teamId}`` (l'id de GRID), calculat a partir dels seus partits
(``Matches`` amb ``teamIds`` que el contenen) i dels jocs que ha jugat::

    Teams/{teamId}
        id, aliases[]                     ids del mateix equip a una altra font (vegeu més avall)
        code, name, image, color?, colorSecondary?
        region{id, name}                  lck | lpl | lec | lcs | lcp | cblol | other (vegeu regions.py)
        record{matches, matchWins, games, wins}     partits acabats de totes les competicions
        roster[{playerId, name, role, games, wins, current, champions[{champion, image, games}]}]
        rosterCompetition{id, name}       competició d'on surt la plantilla (la més recent amb partides)
        competitions[{id, name}]          de la més recent a la més antiga
        live                              té un partit en directe ara
        lastMatchTime, nextMatchTime      inici de l'últim partit jugat (o en directe) i del pròxim
        grid{id, code, name, image, color?, colorSecondary?}   dades actuals de l'equip a GRID (si n'hi ha)

GRID (Open Access) no dona la plantilla dels equips: és la dels jugadors que han jugat les seves
partides a la competició més recent, i ``current`` marca els cinc de l'última partida. L'historial de
partits no es desa aquí: l'app el llegeix de ``Matches`` (``teamIds`` ``array-contains``).

**Dades de GRID:** el codi, el nom, el logotip i els colors surten del partit més recent de l'equip.
``GetScheduledMatches`` també els demana a GRID (:func:`grid.get_teams`) i els desa a ``grid``: tenen
prioritat sobre els dels partits (:func:`apply_grid_team`), de manera que un canvi de nom o de
logotip arriba a la pàgina encara que l'equip no jugui.

**Un equip, diversos ids:** els partits antics (API de LoL Esports) tenen uns ids d'equip i els de
GRID uns altres. Els ids amb el mateix codi (:func:`team_key`, amb :data:`CODE_ALIASES` per als
canvis de nom) són el mateix equip: el document es desa amb l'id del partit més recent (el de GRID) i
els altres van a ``aliases``, perquè l'historial i el balanç els incloguin.

Funcions pures (sense Firestore), perquè es puguin provar soles; :func:`store.refresh_teams` les fa
servir.
"""
from __future__ import annotations

from collections import Counter
from typing import Iterable, Optional

from . import regions

#: Camps dels jocs que calen per a la plantilla (vegeu :func:`store.team_games`).
GAME_FIELDS = ["esportsGameId", "number", "state", "winnerId", "blueTeamId", "redTeamId", "players"]

ROLE_ORDER = {"top": 0, "jungle": 1, "mid": 2, "bot": 3, "support": 4}

#: Campions que es desen de cada jugador de la plantilla (els més jugats).
TOP_CHAMPIONS = 3

#: Camps de l'equip que poden venir de GRID (vegeu :func:`apply_grid_team`).
GRID_FIELDS = ("code", "name", "image", "color", "colorSecondary")

#: Codis antics → codi actual del mateix equip (canvis de nom).
CODE_ALIASES = {"TL": "TLAW", "KOI": "MKOI"}

SCHEDULED = "scheduled"
LIVE = "live"
COMPLETED = "completed"


def _match_id(match: dict) -> str:
    return str(match.get("esportsMatchId") or match.get("id") or "")


def _is_tbd(team: dict) -> bool:
    return not team.get("id") or (team.get("code") or "").upper() == "TBD"


def _ids(team_ids) -> frozenset[str]:
    """Un id o diversos (els d'un mateix equip) → conjunt d'ids."""
    if isinstance(team_ids, str):
        return frozenset([team_ids])
    return frozenset(str(t) for t in team_ids if t)


def _entry(match: dict, team_ids) -> Optional[dict]:
    ids = _ids(team_ids)
    return next((t for t in match.get("teams") or [] if str(t.get("id", "")) in ids), None)


def team_key(team: dict) -> str:
    """Clau per ajuntar els ids d'un mateix equip: el codi (``TL`` → ``TLAW``)."""
    code = (team.get("code") or team.get("name") or "").strip().upper()
    return CODE_ALIASES.get(code, code)


def team_groups(matches: Iterable[dict]) -> list[frozenset[str]]:
    """Ids dels equips dels partits, agrupats per equip (mateix :func:`team_key`)."""
    groups: dict[str, set[str]] = {}
    for match in matches:
        for team in match.get("teams") or []:
            if not _is_tbd(team):
                groups.setdefault(team_key(team), set()).add(str(team["id"]))
    return [frozenset(ids) for _, ids in sorted(groups.items())]


def primary_id(team_ids, matches: list[dict]) -> str:
    """L'id de l'equip al seu partit més recent (el de GRID, si n'hi ha)."""
    ids = _ids(team_ids)
    for match in sorted(matches, key=lambda m: m.get("startTime", ""), reverse=True):
        entry = _entry(match, ids)
        if entry:
            return str(entry["id"])
    return min(ids)


def team_info(team_id, matches: list[dict]) -> Optional[dict]:
    """Codi, nom, logotip i colors de l'equip, del seu partit més recent que els porta.

    Els colors poden faltar als partits desats abans que es demanessin a GRID: es fan servir els del
    partit més recent que en té.
    """
    entries = [e for m in sorted(matches, key=lambda m: m.get("startTime", ""), reverse=True)
               if (e := _entry(m, team_id)) and not _is_tbd(e)]
    if not entries:
        return None
    latest = entries[0]
    primary = str(latest["id"])
    info = {
        "id": primary,
        "code": (latest.get("code") or latest.get("name") or primary).strip(),
        "name": (latest.get("name") or latest.get("code") or primary).strip(),
        "image": latest.get("image") or next((e["image"] for e in entries if e.get("image")), ""),
    }
    for key in ("color", "colorSecondary"):
        value = next((e[key] for e in entries if e.get(key)), None)
        if value:
            info[key] = value
    return info


def apply_grid_team(info: dict, grid_team: Optional[dict]) -> dict:
    """Dades de l'equip amb les de GRID per sobre de les dels partits (només els camps que GRID dona).
    Només s'apliquen si són del mateix id (l'equip principal), no d'un àlies."""
    if not grid_team or str(grid_team.get("id", "")) != str(info.get("id", "")):
        return info
    return {**info, **{key: grid_team[key] for key in GRID_FIELDS if grid_team.get(key)}}


def grid_team_changed(stored: Optional[dict], current: dict) -> bool:
    """Si les dades de GRID d'un equip són diferents de les desades a ``Teams/{id}.grid``."""
    return {k: (stored or {}).get(k) for k in ("id", *GRID_FIELDS)} != {k: current.get(k) for k in ("id", *GRID_FIELDS)}


def team_record(team_id, matches: list[dict]) -> dict:
    """Balanç en partits i en partides dels partits acabats (totes les competicions)."""
    ids = _ids(team_id)
    record = {"matches": 0, "matchWins": 0, "games": 0, "wins": 0}
    for match in matches:
        if match.get("state") != COMPLETED or not match.get("winnerId"):
            continue
        score = match.get("score") or {}
        record["matches"] += 1
        record["matchWins"] += int(str(match["winnerId"]) in ids)
        for team in match.get("teams") or []:
            wins = int(score.get(str(team.get("id", "")), 0))
            record["games"] += wins
            if str(team.get("id", "")) in ids:
                record["wins"] += wins
    return record


def team_competitions(matches: list[dict]) -> list[dict]:
    """Competicions on ha jugat (o jugarà) l'equip, de la més recent a la més antiga."""
    latest: dict[str, tuple[str, dict]] = {}
    for match in matches:
        competition = match.get("competition") or {}
        competition_id = competition.get("id") or match.get("competitionId")
        if not competition_id:
            continue
        start = match.get("startTime", "")
        if competition_id not in latest or start > latest[competition_id][0]:
            latest[competition_id] = (start, {"id": competition_id, "name": competition.get("name") or competition_id})
    return [info for _, info in sorted(latest.values(), key=lambda item: item[0], reverse=True)]


def _played_games(team_id, matches: list[dict], games_by_match: dict[str, list[dict]]):
    """``(partit, joc, costat)`` de cada joc amb jugadors que ha jugat l'equip, per ordre cronològic."""
    ids = _ids(team_id)
    played = []
    for match in sorted(matches, key=lambda m: m.get("startTime", "")):
        games = sorted(games_by_match.get(_match_id(match), []), key=lambda g: int(g.get("number") or 0))
        for game in games:
            if game.get("state") not in ("completed", "inProgress"):
                continue
            side = "blue" if str(game.get("blueTeamId") or "") in ids else (
                "red" if str(game.get("redTeamId") or "") in ids else None)
            if side and ((game.get("players") or {}).get(side)):
                played.append((match, game, side))
    return played


def roster(team_id, matches: list[dict], games_by_match: dict[str, list[dict]]) -> tuple[list[dict], Optional[dict]]:
    """Plantilla de l'equip i la competició d'on surt.

    Són els jugadors que han jugat alguna partida de l'equip a la competició més recent on n'ha
    jugat; ``current`` marca els de l'última partida. Ordre: els de l'última partida per posició
    (top, jungla, mid, ADC, suport) i, després, la resta (suplents) per partides.
    """
    played = _played_games(team_id, matches, games_by_match)
    if not played:
        return [], None
    last_match, last_game, last_side = played[-1]
    competition = last_match.get("competition") or {}
    competition_id = competition.get("id") or last_match.get("competitionId")
    if competition_id:
        played = [p for p in played if ((p[0].get("competition") or {}).get("id") or p[0].get("competitionId")) == competition_id]
    current = {p.get("playerId") or (p.get("player") or "").strip() for p in last_game["players"][last_side]}

    players: dict[str, dict] = {}
    for _, game, side in played:
        won = bool(game.get("winnerId")) and str(game["winnerId"]) in _ids(team_id)
        for player in game["players"][side]:
            key = player.get("playerId") or (player.get("player") or "").strip()
            if not key:
                continue
            acc = players.setdefault(key, {"playerId": player.get("playerId", ""), "name": "", "roles": Counter(),
                                           "games": 0, "wins": 0, "champions": {}})
            acc["name"] = (player.get("player") or "").strip() or acc["name"]  # el nom més recent
            if player.get("role"):
                acc["roles"][player["role"]] += 1
            acc["games"] += 1
            acc["wins"] += int(won and game.get("state") == "completed")
            champion = player.get("champion") or ""
            if champion:
                entry = acc["champions"].setdefault(champion, {"champion": champion, "image": "", "games": 0})
                entry["games"] += 1
                entry["image"] = player.get("image") or entry["image"]

    result = []
    for key, acc in players.items():
        champions = sorted(acc["champions"].values(), key=lambda c: (-c["games"], c["champion"]))[:TOP_CHAMPIONS]
        result.append({
            "playerId": acc["playerId"],
            "name": acc["name"] or key,
            "role": acc["roles"].most_common(1)[0][0] if acc["roles"] else "",
            "games": acc["games"],
            "wins": acc["wins"],
            "current": key in current,
            "champions": champions,
        })
    result.sort(key=lambda p: (not p["current"], ROLE_ORDER.get(p["role"], 5), -p["games"], p["name"].lower()))
    info = {"id": competition_id, "name": competition.get("name") or competition_id} if competition_id else None
    return result, info


def build_team(team_id, matches: list[dict], games_by_match: dict[str, list[dict]],
               grid_team: Optional[dict] = None) -> Optional[dict]:
    """Document ``Teams/{teamId}`` d'un equip (un id o tots els seus ids). ``None`` si no surt a cap
    partit (amb nom). L'id del document és el del partit més recent; la resta van a ``aliases``.

    ``grid_team`` són les dades actuals de l'equip a GRID (:func:`grid.get_teams`): substitueixen el
    codi, el nom, el logotip i els colors dels partits, i es desen a ``grid``."""
    team_id = _ids(team_id)
    matches = [m for m in matches if _entry(m, team_id)]
    info = team_info(team_id, matches)
    if info is None:
        return None
    info = apply_grid_team(info, grid_team)
    aliases = sorted(team_id - {info["id"]})
    players, roster_competition = roster(team_id, matches, games_by_match)
    started = sorted((m.get("startTime", "") for m in matches if m.get("state") in (LIVE, COMPLETED)), reverse=True)
    upcoming = sorted(m.get("startTime", "") for m in matches if m.get("state") == SCHEDULED)
    doc = {
        **info,
        "aliases": aliases,
        "region": regions.region_for(info, matches),
        "record": team_record(team_id, matches),
        "roster": players,
        "rosterCompetition": roster_competition,
        "competitions": team_competitions(matches),
        "live": any(m.get("state") == LIVE for m in matches),
        "lastMatchTime": started[0] if started else None,
        "nextMatchTime": upcoming[0] if upcoming else None,
    }
    if grid_team and str(grid_team.get("id", "")) == info["id"]:
        doc["grid"] = grid_team
    return doc


def head_to_head(team_id, matches: list[dict]) -> dict[str, dict]:
    """Cara a cara de l'equip amb el rival de cadascun dels seus partits pròxims.

    Retorna ``{matchId: {"matches": n, "wins": {idEquip: v, idRival: v}}}`` per a cada partit
    ``scheduled`` amb rival conegut, amb els ids tal com surten en aquell partit. Compta els partits
    acabats entre tots dos, també els antics on algun dels dos tenia un altre id (el rival es
    reconeix pel codi, :func:`team_key`).
    """
    ids = _ids(team_id)
    record: dict[str, list[int]] = {}  # clau del rival -> [victòries de l'equip, del rival]
    for match in matches:
        if match.get("state") != COMPLETED or not match.get("winnerId"):
            continue
        mine = _entry(match, ids)
        other = next((t for t in match.get("teams") or [] if t is not mine and not _is_tbd(t)), None)
        if mine is None or other is None:
            continue
        wins = record.setdefault(team_key(other), [0, 0])
        winner = str(match["winnerId"])
        if winner in ids:
            wins[0] += 1
        elif winner == str(other.get("id", "")):
            wins[1] += 1
    result = {}
    for match in matches:
        if match.get("state") != SCHEDULED:
            continue
        mine = _entry(match, ids)
        other = next((t for t in match.get("teams") or [] if t is not mine and not _is_tbd(t)), None)
        if mine is None or other is None:
            continue
        mine_wins, other_wins = record.get(team_key(other), [0, 0])
        result[_match_id(match)] = {
            "matches": mine_wins + other_wins,
            "wins": {str(mine["id"]): mine_wins, str(other["id"]): other_wins},
        }
    return result


def has_roster(doc: Optional[dict]) -> bool:
    """Si l'equip té plantilla. Els que no en tenen no surten a la pestanya Equips."""
    return bool(doc and doc.get("roster"))


def team_ids_of(matches: Iterable[dict]) -> set[str]:
    """Ids dels equips (sense els «TBD») dels partits donats."""
    return {str(t["id"]) for m in matches for t in m.get("teams") or [] if not _is_tbd(t)}
