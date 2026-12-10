"""Client de l'API oficial de GRID (Riot Games Open Access).

* Central Data (``/central-data/graphql``): calendari, equips (nom, logotip i colors) i tornejos
  (properes competicions).
* Series State (``/live-data-feed/series-state/graphql``): estat d'una sèrie, en directe o final.

Totes dues són GraphQL i necessiten la capçalera ``x-api-key`` (variable ``GRID_API_KEY``).

Aquest mòdul exposa les **mateixes funcions que** :mod:`leagueoftext.lolesports` i retorna les
dades amb la mateixa forma (esdeveniments del calendari, finestres de ``livestats``…). Així
la resta del backend (``Match``, ``Game``, Firestore, l'app) no canvia. Vegeu ``docs/GRID_API.md``.

Diferències amb l'API de LoL Esports:

* GRID no dona els ids dels jocs abans que comencin. Es fan servir ids sintètics
  ``<sèrie>-<número>`` (p. ex. ``3012986-2``), coneguts des del calendari.
* No hi ha finestres de temps: cada petició retorna l'estat actual sencer. :func:`get_game_window`
  el converteix en una finestra d'un sol fotograma.
* Open Access té 5 minuts de retard i un límit de 6 peticions per minut per sèrie.
"""
from __future__ import annotations

import logging
import re
import time
from datetime import datetime, timedelta, timezone
from functools import lru_cache
from typing import Iterator, Optional

import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

from . import champions, competitions, config, league_logos
from .positions import is_quest_reward, role_from_items
from .lolesports import format_timestamp, format_window_time, next_window_start, parse_timestamp  # noqa: F401

log = logging.getLogger(__name__)

CENTRAL_DATA_URL = "https://api-op.grid.gg/central-data/graphql"
SERIES_STATE_URL = "https://api-op.grid.gg/live-data-feed/series-state/graphql"
TIMEOUT = (5, 20)
PAGE_SIZE = 50
MAX_PAGES = 20
LOL_TITLE_NAME = "league of legends"

#: Quantes vegades llegeix l'estat ``UpdateGameState`` a cada execució (una per minut) i cada
#: quants segons: 5 lectures igual d'espaiades (0, 12, 24, 36 i 48 s), sense el forat de 30 s
#: de les 4 lectures cada 10 s d'abans. El límit d'Open Access és de 6 per minut i sèrie: queda
#: una petició de marge per als reintents i per si dues execucions se solapen. La consulta del
#: guanyador reaprofita l'última lectura (``STATE_CACHE_S``).
POLLS_PER_RUN = 5
POLL_INTERVAL_S = 12
#: Una execució no comença cap lectura més tard d'aquests segons des del seu inici, perquè una
#: resposta lenta de GRID no faci que se solapi amb l'execució del minut següent.
POLL_BUDGET_S = 50

#: Una lectura de Series State es reaprofita durant aquests segons (p. ex. per saber el
#: guanyador just després d'haver vist que el joc ha acabat), per estalviar peticions.
STATE_CACHE_S = 5

_session: Optional[requests.Session] = None
_state_cache: dict[tuple[str, str], tuple[float, dict | None]] = {}


class GridError(RuntimeError):
    pass


# --------------------------------------------------------------------------- consultes

TITLES_QUERY = """
query Titles {
  titles { id name }
}
"""

SERIES_FIELDS = """
  id
  startTimeScheduled
  format { nameShortened }
  tournament { id name nameShortened logoUrl parent { id name logoUrl } }
  teams { baseInfo { id name nameShortened logoUrl colorPrimary colorSecondary } }
"""

ALL_SERIES_QUERY = """
query Schedule($titleId: ID!, $from: String!, $to: String!, $after: String) {
  allSeries(
    first: %d
    after: $after
    filter: { titleIds: { in: [$titleId] }, types: [ESPORTS], startTimeScheduled: { gte: $from, lte: $to } }
    orderBy: StartTimeScheduled
    orderDirection: ASC
  ) {
    pageInfo { hasNextPage endCursor }
    edges { node { %s } }
  }
}
""" % (PAGE_SIZE, SERIES_FIELDS)

SERIES_QUERY = """
query Series($id: ID!) {
  series(id: $id) { %s }
}
""" % SERIES_FIELDS

#: Tornejos pel nom (el filtre no distingeix majúscules). Una consulta per lliga seguida.
TOURNAMENTS_QUERY = """
query Tournaments($name: String!, $after: String) {
  tournaments(first: %d, after: $after, filter: { name: { contains: $name } }, orderDirection: ASC) {
    pageInfo { hasNextPage endCursor }
    edges {
      node {
        id
        name
        nameShortened
        startDate
        endDate
        logoUrl
        titles { id }
        parent { id name }
        children { id }
      }
    }
  }
}
""" % PAGE_SIZE

TEAM_FIELDS = "id name nameShortened logoUrl colorPrimary colorSecondary"

#: Equips per petició a :func:`get_teams` (cada un és un camp ``team(id:)`` amb un àlies).
TEAMS_PER_REQUEST = 25

#: Pàgines de tornejos per lliga com a molt (50 per pàgina). Central Data permet 20 peticions/minut.
TOURNAMENT_PAGES = 4

SERIES_STATE_QUERY = """
query SeriesState($id: ID!) {
  seriesState(id: $id) {
    id
    started
    finished
    valid
    updatedAt
    teams { id name score won }
    games {
      id
      sequenceNumber
      started
      finished
      paused
      startedAt
      clock { currentSeconds }
      titleVersion { name }
      map { bounds { min { x y } max { x y } } }
      structures {
        id
        type
        side
        destroyed
        currentHealth
        maxHealth
        position { x y }
        respawnClock { currentSeconds }
      }
      nonPlayerCharacters {
        id
        alive
        position { x y }
        respawnClock { currentSeconds }
      }
      draftActions {
        sequenceNumber
        type
        drafter { id }
        draftable { id name }
      }
      teams {
        id
        name
        side
        won
        kills
        deaths
        objectives { type completionCount completedFirst }
        ... on GameTeamStateLol { totalMoneyEarned baronPowerPlays { id value } }
        players {
          id
          name
          character { id name }
          inventory { items { name } }
          kills
          deaths
          killAssistsGiven
          netWorth
          firstKill
          multikills { numberOfKills count }
          ... on GamePlayerStateLol {
            totalMoneyEarned
            alive
            currentHealth
            maxHealth
            experiencePoints
            visionScore
            kdaRatio
            killParticipation
            unitKills { unitName count }
            position { x y }
            respawnClock { currentSeconds }
          }
        }
      }
    }
  }
}
"""

# --------------------------------------------------------------------------- client HTTP


def _get_session() -> requests.Session:
    global _session
    if _session is None:
        retry = Retry(
            total=3,
            backoff_factor=0.5,
            status_forcelist=(500, 502, 503, 504),
            allowed_methods=("POST",),  # són consultes de lectura: es poden repetir
            raise_on_status=False,
        )
        session = requests.Session()
        session.mount("https://", HTTPAdapter(max_retries=retry, pool_connections=2, pool_maxsize=4))
        _session = session
    return _session


def _post(url: str, query: str, variables: dict | None = None) -> tuple[int, dict]:
    response = _get_session().post(
        url,
        json={"query": query, "variables": variables or {}},
        headers={"x-api-key": config.grid_api_key()},
        timeout=TIMEOUT,
    )
    if response.status_code == 429:
        raise GridError("GRID: límit de peticions superat (HTTP 429)")
    try:
        return response.status_code, response.json()
    except ValueError:
        raise GridError(f"GRID: HTTP {response.status_code} sense JSON")


def _errors(body: dict) -> str:
    return "; ".join(
        f"{(e.get('extensions') or {}).get('errorType', 'ERROR')}: {e.get('message')}" for e in body.get("errors") or []
    )


def graphql(url: str, query: str, variables: dict | None = None) -> dict:
    status, body = _post(url, query, variables)
    if body.get("errors"):
        raise GridError(f"GRID: {_errors(body)}")
    if status != 200:
        raise GridError(f"GRID: HTTP {status}")
    return body.get("data") or {}


def graphql_partial(url: str, query: str, variables: dict | None = None) -> dict:
    """Com :func:`graphql`, però si només fallen alguns camps (p. ex. un equip que GRID no coneix)
    retorna la resta: els que han fallat surten a ``None``. Només falla si no hi ha cap dada."""
    status, body = _post(url, query, variables)
    data = body.get("data")
    if body.get("errors"):
        if not data:
            raise GridError(f"GRID: {_errors(body)}")
        log.warning("GRID ha retornat dades parcials: %s", _errors(body))
    elif status != 200:
        raise GridError(f"GRID: HTTP {status}")
    return data or {}


@lru_cache(maxsize=1)
def lol_title_id() -> str:
    """Id de League of Legends a GRID (variable ``GRID_TITLE_ID`` o consulta a ``titles``)."""
    configured = config.grid_title_id()
    if configured:
        return configured
    for title in graphql(CENTRAL_DATA_URL, TITLES_QUERY).get("titles", []):
        if (title.get("name") or "").strip().lower() == LOL_TITLE_NAME:
            return str(title["id"])
    raise GridError("GRID: no s'ha trobat el títol League of Legends")


# --------------------------------------------------------------------------- ids de joc


def game_id_for(series_id: str, number: int) -> str:
    return f"{series_id}-{number}"


def split_game_id(game_id: str) -> tuple[str, int]:
    series_id, _, number = str(game_id).rpartition("-")
    if not series_id or not number.isdigit():
        raise ValueError(f"Id de joc de GRID no vàlid: {game_id}")
    return series_id, int(number)


# --------------------------------------------------------------------------- calendari


def best_of(series: dict) -> int:
    """``Bo5`` -> 5. Si el format és desconegut, 1."""
    match = re.search(r"(\d+)", ((series.get("format") or {}).get("nameShortened") or ""))
    return int(match.group(1)) if match else 1


def league_for(tournament: dict, leagues: tuple[str, ...] | None = None) -> str | None:
    """Lliga seguida a què pertany un torneig de GRID.

    GRID anomena els tornejos ``"Worlds - 2026 (Swiss: Swiss)"``: es mira si el nom (o el del
    torneig pare) comença pel nom d'una de les lligues de ``config.leagues()``.
    """
    names = [tournament.get("name") or "", ((tournament.get("parent") or {}).get("name") or "")]
    for league in leagues or config.leagues():
        prefix = league.strip().lower()
        for name in names:
            lowered = name.strip().lower()
            if lowered == prefix or re.match(rf"{re.escape(prefix)}\b", lowered):
                return league
    return None


def league_slug(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")


def series_to_event(series: dict, state: str, leagues: tuple[str, ...] | None = None) -> dict:
    """Converteix una sèrie de Central Data en un esdeveniment amb la forma de ``all/schedule``."""
    series_id = str(series["id"])
    count = best_of(series)
    tournament = series.get("tournament") or {}
    league = league_for(tournament, leagues) or tournament.get("name", "")
    teams = []
    for participant in series.get("teams") or []:
        info = participant.get("baseInfo") or {}
        team = {
            "id": str(info.get("id", "")),
            "code": info.get("nameShortened") or info.get("name") or "TBD",
            "name": info.get("name") or "TBD",
            "image": info.get("logoUrl") or "",
        }
        # Colors de l'equip (pàgina de l'equip, punt 12): només si GRID els dona.
        for key, field in (("color", "colorPrimary"), ("colorSecondary", "colorSecondary")):
            if info.get(field):
                team[key] = info[field]
        teams.append(team)
    start_time = format_timestamp(parse_timestamp(series["startTimeScheduled"]))
    block_name = tournament.get("nameShortened") or ""
    tournament_name = tournament.get("name") or ((tournament.get("parent") or {}).get("name") or "")
    return {
        "id": series_id,
        "type": "match",
        "state": state,
        "startTime": start_time,
        "blockName": block_name,
        # Competició (edició del torneig) i fase: vegeu competitions.py.
        "competition": competitions.competition_for(league, start_time, tournament_name),
        "phase": competitions.phase_for(block_name, str(tournament.get("id", ""))),
        # Logotip: el del torneig (o el del seu pare) a GRID i, si no n'hi ha, el de LoL Esports.
        "league": {"id": str(tournament.get("id", "")), "name": league, "slug": league_slug(league),
                   "image": league_logos.logo_for(league, tournament.get("logoUrl") or "",
                                                  (tournament.get("parent") or {}).get("logoUrl") or "")},
        "match": {
            "id": series_id,
            "strategy": {"type": "bestOf", "count": count},
            "teams": teams,
            "games": [{"id": game_id_for(series_id, n), "number": n} for n in range(1, count + 1)],
        },
    }


def iter_series(start: datetime, end: datetime) -> Iterator[dict]:
    """Sèries de LoL de Central Data (en brut) programades entre ``start`` i ``end``."""
    variables = {"titleId": lol_title_id(), "from": format_timestamp(start), "to": format_timestamp(end)}
    after = None
    for _ in range(MAX_PAGES):
        data = graphql(CENTRAL_DATA_URL, ALL_SERIES_QUERY, {**variables, "after": after})["allSeries"]
        for edge in data["edges"]:
            yield edge["node"]
        if not data["pageInfo"]["hasNextPage"]:
            return
        after = data["pageInfo"]["endCursor"]
    log.warning("S'ha arribat al límit de %d pàgines del calendari de GRID", MAX_PAGES)


def iter_schedule_events(direction: str = "newer", now: datetime | None = None) -> Iterator[dict]:
    """Sèries de LoL des de fa un dia fins a l'horitzó de ``config.schedule_horizon_days()``.

    ``direction`` s'accepta per compatibilitat amb :mod:`lolesports` (només es fa servir ``newer``).
    Les que encara no han arribat a l'hora d'inici surten com a ``unstarted``.
    """
    now = now or datetime.now(timezone.utc)
    end = now + timedelta(days=config.schedule_horizon_days())
    for series in iter_series(now - timedelta(days=1), end):
        started = parse_timestamp(series["startTimeScheduled"]) <= now
        yield series_to_event(series, "inProgress" if started else "unstarted")


# --------------------------------------------------------------------------- equips


def team_from_grid(info: dict) -> dict:
    """Equip de Central Data → els camps que es desen dels equips (com a :func:`series_to_event`)."""
    team = {
        "id": str(info.get("id", "")),
        "code": (info.get("nameShortened") or info.get("name") or "").strip(),
        "name": (info.get("name") or info.get("nameShortened") or "").strip(),
        "image": info.get("logoUrl") or "",
    }
    for key, field in (("color", "colorPrimary"), ("colorSecondary", "colorSecondary")):
        if info.get(field):
            team[key] = info[field]
    return team


def get_teams(team_ids) -> dict[str, dict]:
    """Dades actuals dels equips a GRID: ``{id: {"id", "code", "name", "image", "color"?, "colorSecondary"?}}``.

    Central Data no té cap consulta de diversos equips per id: es demanen ``TEAMS_PER_REQUEST`` per
    petició, cada un amb un àlies (``t0: team(id: "47558") {…}``). Els ids que GRID no coneix (p. ex.
    els de l'API de LoL Esports dels partits antics) no hi surten. Si una petició falla, se'n perden
    només els seus equips.
    """
    ids = sorted({str(t) for t in team_ids if t and str(t).isdigit()})
    found: dict[str, dict] = {}
    for start in range(0, len(ids), TEAMS_PER_REQUEST):
        chunk = ids[start:start + TEAMS_PER_REQUEST]
        fields = "\n".join(f'  t{i}: team(id: "{team_id}") {{ {TEAM_FIELDS} }}' for i, team_id in enumerate(chunk))
        try:
            data = graphql_partial(CENTRAL_DATA_URL, f"query Teams {{\n{fields}\n}}")
        except GridError as error:
            log.warning("No s'han pogut llegir %d equips de GRID: %s", len(chunk), error)
            continue
        for i, team_id in enumerate(chunk):
            info = data.get(f"t{i}")
            if info and (info.get("name") or info.get("nameShortened")):
                found[team_id] = {**team_from_grid(info), "id": team_id}
    return found


# --------------------------------------------------------------------------- properes competicions


def tournament_timestamp(value: str | None, end: bool = False) -> str:
    """Data d'un torneig (``2026-10-15`` o amb hora) en el format dels partits (``…T00:00:00Z``).

    Si només hi ha el dia, l'inici és a les 00:00 i el final a les 23:59:59 (UTC).
    """
    value = (value or "").strip()
    if not value:
        return ""
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
        return f"{value}T23:59:59Z" if end else f"{value}T00:00:00Z"
    try:
        return format_timestamp(parse_timestamp(value))
    except ValueError:
        log.warning("Data de torneig de GRID no vàlida: %s", value)
        return ""


def iter_tournaments(name: str) -> Iterator[dict]:
    """Tornejos de Central Data (en brut) que contenen ``name`` al nom."""
    after = None
    for _ in range(TOURNAMENT_PAGES):
        data = graphql(CENTRAL_DATA_URL, TOURNAMENTS_QUERY, {"name": name, "after": after})["tournaments"]
        for edge in data["edges"]:
            yield edge["node"]
        if not data["pageInfo"]["hasNextPage"]:
            return
        after = data["pageInfo"]["endCursor"]
    log.warning("S'ha arribat al límit de %d pàgines de tornejos de GRID per a %s", TOURNAMENT_PAGES, name)


def upcoming_competitions(now: datetime | None = None, leagues: tuple[str, ...] | None = None) -> list[dict]:
    """Competicions de les lligues seguides que encara no s'han acabat i comencen abans de
    ``config.competition_horizon_days()``, encara que GRID no en tingui cap sèrie.

    GRID organitza cada edició en un arbre de tornejos (``Worlds - 2026`` → ``Worlds - 2026 (Swiss)``
    → ``Worlds - 2026 (Swiss: Swiss)``). Tots els nivells donen la mateixa competició
    (:func:`competitions.competition_for` treu el parèntesi) i els tornejos sense fills són les fases,
    amb el mateix id que porten després els partits (``Matches/{id}.phase.id``). Retorna::

        [{"competition": {"id", "name"}, "league": {"name", "slug", "image"},
          "tournament": {"id", "logoUrl", "startTime", "endTime", "phases": [{"id", "name", "startTime", "endTime"}]}}]
    """
    now = now or datetime.now(timezone.utc)
    horizon = now + timedelta(days=config.competition_horizon_days())
    title_id = lol_title_id()
    groups: dict[str, dict] = {}
    for league in leagues or config.leagues():
        try:
            tournaments = list(iter_tournaments(league))
        except GridError as error:
            # Una lliga que falla (p. ex. límit de peticions) no ha d'aturar les altres.
            log.warning("No s'han pogut llegir els tornejos de %s: %s", league, error)
            continue
        for tournament in tournaments:
            titles = {str(t.get("id")) for t in tournament.get("titles") or [] if t.get("id")}
            if titles and title_id not in titles:
                continue
            # «contains» també troba noms com «Road to MSI»: el nom ha de començar per la lliga.
            if league_for(tournament, (league,)) is None:
                continue
            start = tournament_timestamp(tournament.get("startDate"))
            competition = competitions.competition_for(league, start, tournament.get("name") or "")
            if not competition["id"]:
                continue
            entry = groups.setdefault(competition["id"], {"competition": competition, "league": league, "tournaments": {}})
            entry["tournaments"][str(tournament["id"])] = tournament

    found = []
    for entry in groups.values():
        tournaments = list(entry["tournaments"].values())
        starts = [s for s in (tournament_timestamp(t.get("startDate")) for t in tournaments) if s]
        ends = [e for e in (tournament_timestamp(t.get("endDate"), end=True) for t in tournaments) if e]
        if not starts:
            continue  # sense dates no se sap si és propera
        start, end = min(starts), max(ends) if ends else max(starts)
        if parse_timestamp(end) < now or parse_timestamp(start) > horizon:
            continue
        root = next((t for t in tournaments if not t.get("parent")), None) or min(tournaments, key=lambda t: len(t.get("name") or ""))
        phases = [
            {
                "id": str(t["id"]),
                "name": t.get("nameShortened") or t.get("name") or "",
                "startTime": tournament_timestamp(t.get("startDate")),
                "endTime": tournament_timestamp(t.get("endDate"), end=True),
            }
            for t in tournaments
            if not t.get("children")
        ]
        phases.sort(key=lambda p: (p["startTime"] or start, p["name"]))
        league = entry["league"]
        logo = league_logos.logo_for(league, root.get("logoUrl") or "",
                                     *(t.get("logoUrl") or "" for t in tournaments))
        found.append(
            {
                "competition": entry["competition"],
                "league": {"name": league, "slug": league_slug(league), "image": logo},
                "tournament": {
                    "id": str(root["id"]),
                    "logoUrl": logo,
                    "startTime": start,
                    "endTime": end,
                    "phases": phases,
                },
            }
        )
    found.sort(key=lambda c: (c["tournament"]["startTime"], c["competition"]["id"]))
    return found


# --------------------------------------------------------------------------- estat de la sèrie


def get_series_state(series_id: str, max_age: float = 0) -> dict | None:
    """``seriesState`` d'una sèrie, o ``None`` si GRID encara no en té."""
    key = (SERIES_STATE_URL, str(series_id))
    cached = _state_cache.get(key)
    if max_age and cached and time.monotonic() - cached[0] <= max_age:
        return cached[1]
    state = graphql(SERIES_STATE_URL, SERIES_STATE_QUERY, {"id": str(series_id)}).get("seriesState")
    _state_cache[key] = (time.monotonic(), state)
    return state


def get_live_event(match_id: str) -> dict | None:
    """L'esdeveniment del partit si ja ha començat i no ha acabat (amb ``state = inProgress``)."""
    try:
        state = get_series_state(match_id)
    except (GridError, requests.RequestException) as exc:
        log.warning("No s'ha pogut llegir l'estat de la sèrie %s: %s", match_id, exc)
        return None
    if not state or not state.get("started") or state.get("finished"):
        return None
    series = graphql(CENTRAL_DATA_URL, SERIES_QUERY, {"id": str(match_id)}).get("series")
    return series_to_event(series, "inProgress") if series else None


def get_live_events() -> list[dict]:
    """GRID no té cap consulta de «partits en directe»: fes servir :func:`get_live_event`."""
    raise NotImplementedError("GRID no té llista de partits en directe; fes servir get_live_event(match_id)")


def get_event_details(match_id: str) -> dict | None:
    try:
        series = graphql(CENTRAL_DATA_URL, SERIES_QUERY, {"id": str(match_id)}).get("series")
    except (GridError, requests.RequestException) as exc:
        log.warning("No s'han pogut obtenir els detalls de la sèrie %s: %s", match_id, exc)
        return None
    return series_to_event(series, "unstarted") if series else None


# --------------------------------------------------------------------------- jocs


def _find_game(state: dict | None, number: int) -> dict | None:
    for game in (state or {}).get("games") or []:
        if int(game.get("sequenceNumber", 0)) == number:
            return game
    return None


def _objective_counts(team: dict) -> dict[str, int]:
    return {o["type"]: int(o.get("completionCount", 0)) for o in team.get("objectives") or []}


#: ``slayOceanDrake`` -> ``ocean``; ``slayElderDragon`` -> ``elder`` (com al feed de LoL Esports).
_DRAKE = re.compile(r"^slay(\w+)Drake$")
DRAGON_ORDER = ("infernal", "ocean", "cloud", "mountain", "hextech", "chemtech")


def dragon_counts(objectives: dict[str, int]) -> dict[str, int]:
    counts: dict[str, int] = {}
    for kind, count in objectives.items():
        match = _DRAKE.match(kind)
        if match and count:
            counts[match.group(1).lower()] = count
    if objectives.get("slayElderDragon"):
        counts["elder"] = objectives["slayElderDragon"]
    return counts


def merge_dragons(previous: list[str], counts: dict[str, int]) -> list[str]:
    """Llista ordenada de dracs: conserva l'ordre ja conegut i afegeix al final els nous.

    GRID només dona quants dracs de cada tipus porta l'equip, però ``Game`` necessita la llista
    en ordre (per anunciar el drac nou i detectar l'ànima, el quart drac elemental).
    """
    result = list(previous)
    known = {kind: result.count(kind) for kind in set(result)}
    for kind in (*DRAGON_ORDER, *sorted(k for k in counts if k not in DRAGON_ORDER and k != "elder"), "elder"):
        result.extend([kind] * max(0, counts.get(kind, 0) - known.get(kind, 0)))
    return result


def _ordered_players(team: dict) -> list[dict]:
    # Ordre estable entre lectures: els participantId (1-5 i 6-10) depenen d'aquest ordre.
    return sorted(team.get("players") or [], key=lambda p: str(p.get("id", "")))


#: Plaques de les torres exteriors (``destroyTurretPlateTop1``, ``…Mid1``, ``…Bot1``). GRID també
#: compta «plaques» a les torres interiors (són trams de vida, no plaques reals): no es fan servir.
_OUTER_PLATE = re.compile(r"^destroyTurretPlate(Top|Mid|Bot)1$")


def outer_turret_plates(objectives: dict[str, int]) -> int:
    """Plaques de les torres exteriors que ha tirat l'equip segons els comptadors de GRID."""
    return sum(count for kind, count in objectives.items() if _OUTER_PLATE.match(kind))


def baron_power_plays(team: dict) -> list[int]:
    """Or que ha generat cada baró de l'equip (``baronPowerPlays[].value``), per ordre de baró.

    GRID dona una entrada per baró (``baronPowerPlay-0``, ``-1``…) amb la diferència d'or que ha
    aconseguit l'equip mentre té el buff. El valor creix mentre dura el buff i queda fix quan s'acaba.
    """

    def index(entry: dict) -> int:
        match = re.search(r"(\d+)$", str(entry.get("id", "")))
        return int(match.group(1)) if match else 0

    entries = sorted(team.get("baronPowerPlays") or [], key=index)
    return [int(entry.get("value") or 0) for entry in entries]


#: Objectius de GRID amb ``completedFirst`` que interessen per a les estadístiques del torneig:
#: ``slayDragon`` compta tots els dracs (també l'Elder), de manera que el primer és el primer drac.
FIRST_OBJECTIVES = {"destroyTower": "firstTower", "slayDragon": "firstDragon", "slayBaron": "firstBaron"}


def team_firsts(team: dict) -> list[str]:
    """«Primers» que ha fet l'equip: ``firstBlood`` (``firstKill`` d'algun jugador), ``firstTower``,
    ``firstDragon`` i ``firstBaron`` (``completedFirst`` de l'objectiu)."""
    firsts = [
        FIRST_OBJECTIVES[o["type"]]
        for o in team.get("objectives") or []
        if o.get("type") in FIRST_OBJECTIVES and o.get("completedFirst") and int(o.get("completionCount") or 0) > 0
    ]
    if any(p.get("firstKill") for p in team.get("players") or []):
        firsts.insert(0, "firstBlood")
    return firsts


def _team_frame(team: dict, previous: dict | None, offset: int) -> dict:
    objectives = _objective_counts(team)
    firsts = team_firsts(team)
    first_tower = "firstTower" in firsts
    participants = []
    for index, player in enumerate(_ordered_players(team), start=1 + offset):
        participants.append(
            {
                "participantId": index,
                "esportsPlayerId": str(player.get("id", "")),
                "kills": int(player.get("kills", 0)),
                "deaths": int(player.get("deaths", 0)),
                "assists": int(player.get("killAssistsGiven", 0)),
                "totalGold": int(player.get("totalMoneyEarned", 0)),
                "firstKill": bool(player.get("firstKill")),
                "multikills": {
                    str(m["numberOfKills"]): int(m.get("count", 0)) for m in player.get("multikills") or []
                },
            }
        )
    return {
        "esportsTeamId": str(team.get("id", "")),
        "totalGold": int(team.get("totalMoneyEarned", 0)),
        "totalKills": int(team.get("kills", 0)),
        "towers": objectives.get("destroyTower", 0),
        "firstTower": first_tower,
        "firsts": firsts,
        "inhibitors": objectives.get("destroyFortifier", 0),
        "barons": objectives.get("slayBaron", 0),
        # Objectius secundaris (no són a livestats): vegeu Game._team_events i Game._update_plates.
        "voidGrubs": objectives.get("slayVoidGrub", 0),
        "heralds": objectives.get("slayRiftHerald", 0),
        "turretPlates": outer_turret_plates(objectives),
        "baronPowerPlays": baron_power_plays(team),
        "dragons": merge_dragons((previous or {}).get("dragons", []), dragon_counts(objectives)),
        "participants": participants,
    }


def _team_metadata(team: dict, offset: int) -> dict:
    return {
        "esportsTeamId": str(team.get("id", "")),
        "participantMetadata": [
            {
                "participantId": index,
                "summonerName": player.get("name") or f"Player {index}",
                "esportsPlayerId": str(player.get("id", "")),
                "championId": (player.get("character") or {}).get("name", ""),
                "role": "",
            }
            for index, player in enumerate(_ordered_players(team), start=1 + offset)
        ],
    }


#: Picks de cada equip que té un draft complet.
DRAFT_PICKS_PER_TEAM = 5


def draft_from_game(game: dict, blue: dict, red: dict) -> dict | None:
    """Draft del joc (bans i picks de cada equip, en ordre) a partir de ``draftActions``.

    Retorna ``None`` si GRID encara no en dona cap acció. El jugador de cada pick es busca a
    ``players[].character`` (pel mateix id de campió); mentre el joc no ha carregat pot faltar.
    Els picks surten en ordre de draft, amb ``itemRole`` (posició segons els objectes, vegeu
    :mod:`positions`): :meth:`Game.update_draft` els ordena per posició. Cada pick i cada ban porta
    ``image``, la icona del campió a Data Dragon (vegeu :mod:`champions`).
    """
    actions = sorted(game.get("draftActions") or [], key=lambda a: int(a.get("sequenceNumber") or 0))
    if not actions:
        return None
    side_of = {str(blue.get("id", "")): "blue", str(red.get("id", "")): "red"}
    players: dict[str, dict] = {}
    for team in (blue, red):
        for player in team.get("players") or []:
            character = player.get("character") or {}
            for key in (character.get("id"), character.get("name")):
                if key:
                    players[str(key)] = player
    patch = (game.get("titleVersion") or {}).get("name") or ""
    version = champions.version_for(patch)
    teams = {
        side: {"teamId": str(team.get("id", "")), "bans": [], "picks": []}
        for side, team in (("blue", blue), ("red", red))
    }
    order = []
    for action in actions:
        side = side_of.get(str((action.get("drafter") or {}).get("id", "")))
        kind = action.get("type")
        if side is None or kind not in ("ban", "pick"):
            continue
        draftable = action.get("draftable") or {}
        champion = draftable.get("name") or ""
        order.append({"seq": int(action.get("sequenceNumber") or 0), "type": kind, "side": side, "champion": champion})
        image = champions.icon_url(champion, version)
        if kind == "ban":
            teams[side]["bans"].append({"champion": champion, "image": image})
            continue
        player = players.get(str(draftable.get("id") or "")) or players.get(champion) or {}
        items = [item.get("name") or "" for item in (player.get("inventory") or {}).get("items") or []]
        teams[side]["picks"].append(
            {
                "champion": champion,
                "image": image,
                "player": player.get("name") or "",
                "playerId": str(player.get("id") or ""),
                "itemRole": role_from_items(items),
            }
        )
    return {
        "patch": patch,
        "complete": all(len(teams[side]["picks"]) >= DRAFT_PICKS_PER_TEAM for side in teams),
        "blue": teams["blue"],
        "red": teams["red"],
        "actions": order,
    }


#: Experiència total per arribar a cada nivell (de l'1 al 18): cada nivell costa 100 més que l'anterior.
LEVEL_XP = [0]
for _level in range(2, 19):
    LEVEL_XP.append(LEVEL_XP[-1] + 180 + 100 * (_level - 1))
del _level


def level_from_xp(xp: float | int | None) -> int:
    """Nivell del campió segons l'experiència acumulada (GRID no dona el nivell): ``280`` -> 2."""
    total = float(xp or 0)
    return sum(1 for needed in LEVEL_XP if total >= needed)


def _number(value, digits: int = 1) -> float:
    try:
        return round(float(value or 0), digits)
    except (TypeError, ValueError):
        return 0.0


#: Talismans (el setè forat de l'inventari): GRID els barreja amb la resta i van al final.
TRINKETS = {"stealth ward", "warding totem", "oracle lens", "farsight alteration"}


def players_from_game(game: dict, blue: dict, red: dict) -> dict | None:
    """Estadístiques de cada jugador del joc, per a la secció «Jugadors» de l'app.

    Retorna ``{"blue": [...], "red": [...]}`` (``None`` si GRID encara no dona jugadors). Cada
    jugador porta ``itemRole`` (posició segons els objectes): :meth:`Game.update_players` els
    ordena per posició. Les recompenses de missió no són objectes de l'inventari: no es mostren;
    el talismà va l'últim.
    """
    if not (blue.get("players") or red.get("players")):
        return None
    version = champions.version_for((game.get("titleVersion") or {}).get("name") or "")
    result = {}
    for side, team in (("blue", blue), ("red", red)):
        players = []
        for player in _ordered_players(team):
            champion = (player.get("character") or {}).get("name") or ""
            names = [item.get("name") or "" for item in (player.get("inventory") or {}).get("items") or []]
            units = {u.get("unitName"): int(u.get("count") or 0) for u in player.get("unitKills") or []}
            cs = units.get("minion", 0) + units.get("neutralMinion", 0)  # com al joc: minions i monstres
            shown = sorted(
                (name for name in names if name and not is_quest_reward(name)),
                key=lambda name: name.strip().lower() in TRINKETS,
            )
            players.append(
                {
                    "playerId": str(player.get("id") or ""),
                    "player": player.get("name") or "",
                    "champion": champion,
                    "image": champions.icon_url(champion, version),
                    "itemRole": role_from_items(names),
                    "kills": int(player.get("kills") or 0),
                    "deaths": int(player.get("deaths") or 0),
                    "assists": int(player.get("killAssistsGiven") or 0),
                    "level": level_from_xp(player.get("experiencePoints")),
                    "gold": int(player.get("totalMoneyEarned") or 0),
                    "netWorth": int(player.get("netWorth") or 0),
                    "items": [{"name": name, "image": champions.item_icon_url(name, version)} for name in shown],
                    "kda": _number(player.get("kdaRatio"), 2),
                    "killParticipation": _number(player.get("killParticipation")),
                    "visionScore": _number(player.get("visionScore")),
                    "cs": cs,
                    "alive": player.get("alive") is not False,
                    # Segons que falten perquè reaparegui (0 si és viu): surt al costat del nivell.
                    "respawnIn": _respawn_in(player) if player.get("alive") is False else 0,
                    "health": int(player.get("currentHealth") or 0),
                    "maxHealth": int(player.get("maxHealth") or 0),
                    "multikills": {
                        str(m["numberOfKills"]): int(m.get("count") or 0)
                        for m in player.get("multikills") or []
                        if m.get("numberOfKills") and int(m.get("count") or 0) > 0
                    },
                }
            )
        result[side] = players
    return result


#: Límits del mapa quan GRID no els dona (``map.bounds`` de la Clau de la Invocadora, comprovats
#: amb la final de Worlds 2026): unitats del joc, origen a la base blava.
DEFAULT_MAP_BOUNDS = {"minX": 0.0, "minY": -300.0, "maxX": 15000.0, "maxY": 14700.0}

#: Tipus d'estructura de GRID → nom a Firestore (el mateix de les icones de l'app).
STRUCTURE_TYPES = {"tower": "tower", "fortifier": "inhibitor", "base": "nexus"}


def _xy(entity: dict) -> tuple[int, int] | None:
    position = entity.get("position") or {}
    try:
        return int(round(float(position["x"]))), int(round(float(position["y"])))
    except (KeyError, TypeError, ValueError):
        return None


def _respawn_in(entity: dict) -> int:
    return max(0, int(((entity.get("respawnClock") or {}).get("currentSeconds")) or 0))


def map_bounds(game: dict) -> dict:
    bounds = (game.get("map") or {}).get("bounds") or {}
    low, high = bounds.get("min") or {}, bounds.get("max") or {}
    try:
        result = {"minX": float(low["x"]), "minY": float(low["y"]), "maxX": float(high["x"]), "maxY": float(high["y"])}
    except (KeyError, TypeError, ValueError):
        return dict(DEFAULT_MAP_BOUNDS)
    if result["maxX"] <= result["minX"] or result["maxY"] <= result["minY"]:
        return dict(DEFAULT_MAP_BOUNDS)
    return result


def map_from_game(game: dict, blue: dict, red: dict) -> dict | None:
    """Estat del minimapa: estructures, monstres i jugadors amb la seva posició.

    Retorna ``None`` si GRID no dona cap posició (p. ex. una resposta d'abans d'afegir-les a la
    consulta). Les coordenades són enteres, en unitats del joc. Els jugadors porten només el seu
    id: l'app hi posa el campió a partir de ``players`` (el mateix document o notificació).
    Els que no tenen posició (Atakhan quan no ha sortit) no s'hi posen.
    """
    structures = []
    for structure in game.get("structures") or []:
        xy = _xy(structure)
        if xy is None:
            continue
        item = {
            "id": structure.get("id") or "",
            "type": STRUCTURE_TYPES.get((structure.get("type") or "").lower(), "tower"),
            "side": (structure.get("side") or "").lower(),
            "x": xy[0],
            "y": xy[1],
            "destroyed": bool(structure.get("destroyed")),
            "health": int(structure.get("currentHealth") or 0),
            "maxHealth": int(structure.get("maxHealth") or 0),
        }
        if respawn := _respawn_in(structure):
            item["respawnIn"] = respawn
        structures.append(item)

    monsters = []
    for npc in game.get("nonPlayerCharacters") or []:
        xy = _xy(npc)
        if xy is None:
            continue
        item = {"id": npc.get("id") or "", "x": xy[0], "y": xy[1], "alive": bool(npc.get("alive"))}
        if respawn := _respawn_in(npc):
            item["respawnIn"] = respawn
        monsters.append(item)

    players = []
    for side, team in (("blue", blue), ("red", red)):
        for player in _ordered_players(team):
            xy = _xy(player)
            if xy is None:
                continue
            item = {
                "playerId": str(player.get("id") or ""),
                "side": side,
                "x": xy[0],
                "y": xy[1],
                "alive": player.get("alive") is not False,
            }
            if respawn := _respawn_in(player):
                item["respawnIn"] = respawn
            players.append(item)

    if not (structures or monsters or players):
        return None
    return {"bounds": map_bounds(game), "structures": structures, "monsters": monsters, "players": players}


def game_to_window(state: dict, game: dict, previous_frame: dict | None = None) -> dict:
    """Converteix un joc de Series State en una finestra de ``livestats`` d'un sol fotograma."""
    sides = {(t.get("side") or "").lower(): t for t in game.get("teams") or []}
    blue, red = sides.get("blue"), sides.get("red")
    if blue is None or red is None:
        teams = game.get("teams") or []
        if len(teams) != 2:
            raise GridError(f"GRID: el joc {game.get('id')} no té dos equips")
        blue, red = teams
    if game.get("finished"):
        game_state = "finished"
    elif game.get("paused"):
        game_state = "paused"
    else:
        game_state = "in_game"
    previous_frame = previous_frame or {}
    frame = {
        # El rellotge de GRID dona el temps de joc real (sense pauses ni el retard d'Open Access).
        "rfc460Timestamp": state.get("updatedAt") or format_window_time(datetime.now(timezone.utc)),
        "clockSeconds": int(((game.get("clock") or {}).get("currentSeconds")) or 0),
        "gameState": game_state,
        "blueTeam": _team_frame(blue, previous_frame.get("blueTeam"), 0),
        "redTeam": _team_frame(red, previous_frame.get("redTeam"), 5),
    }
    return {
        "esportsGameId": game_id_for(str(state.get("id", "")), int(game.get("sequenceNumber", 0))),
        "gridGameId": game.get("id"),
        "gameMetadata": {"blueTeamMetadata": _team_metadata(blue, 0), "redTeamMetadata": _team_metadata(red, 5)},
        # No forma part de livestats: només GRID dona el draft (vegeu Game.update_draft).
        "draft": draft_from_game(game, blue, red),
        # Tampoc: estadístiques de cada jugador (vegeu Game.update_players).
        "players": players_from_game(game, blue, red),
        # Tampoc: posicions per al minimapa (vegeu Game.update_map).
        "map": map_from_game(game, blue, red),
        "frames": [frame],
    }


def get_game_window(
    game_id: str, starting_time: datetime | None = None, previous_frame: dict | None = None
) -> dict | None:
    """Estat actual del joc com a finestra de ``livestats``. ``None`` si encara no ha començat.

    ``starting_time`` s'ignora (GRID no té finestres de temps); ``previous_frame`` és l'últim
    fotograma processat i serveix per mantenir l'ordre dels dracs.
    """
    series_id, number = split_game_id(game_id)
    try:
        state = get_series_state(series_id)
    except (GridError, requests.RequestException) as exc:
        log.warning("Error llegint l'estat de la sèrie %s: %s", series_id, exc)
        return None
    game = _find_game(state, number)
    if game is None or not game.get("started"):
        return None
    return game_to_window(state, game, previous_frame)


def find_game_winner(match_id: str, game_id: str, known_wins: dict[str, int] | None = None) -> str | None:
    """Equip guanyador d'un joc acabat segons GRID (``won``), o ``None`` si encara no es coneix."""
    series_id, number = split_game_id(game_id)
    try:
        state = get_series_state(series_id, max_age=STATE_CACHE_S)
    except (GridError, requests.RequestException) as exc:
        log.warning("No s'ha pogut consultar el guanyador de %s: %s", game_id, exc)
        return None
    game = _find_game(state, number)
    if not game or not game.get("finished"):
        return None
    winner = next((t for t in game.get("teams") or [] if t.get("won")), None)
    return str(winner["id"]) if winner else None
