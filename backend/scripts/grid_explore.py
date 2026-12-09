"""Explorador de l'API de GRID (Riot Games Open Access) per a League of Text.

Executa les consultes de ``docs/GRID_API.md`` i desa les respostes en JSON, per veure
quines dades arriben realment abans de connectar-les al backend.

La clau es llegeix de la variable d'entorn ``GRID_API_KEY`` o, si no hi és, d'un fitxer
``.env`` a l'arrel del repositori (ignorat per git) amb una línia ``GRID_API_KEY=...``.

Exemples (des de ``backend/``)::

    python scripts/grid_explore.py titles
    python scripts/grid_explore.py tournaments --name World
    python scripts/grid_explore.py upcoming                     # partits futurs de LoL, per competició
    python scripts/grid_explore.py upcoming --days 180
    python scripts/grid_explore.py series --title-id <id de LoL> --tournament World
    python scripts/grid_explore.py result 2881666
    python scripts/grid_explore.py detail 2881666 --out worlds_final.json
    python scripts/grid_explore.py fields GamePlayerStateLol    # camps d'un tipus de Series State
    python scripts/grid_explore.py cs 3012986                   # minions (CS) per jugador, si GRID els dona
    python scripts/grid_explore.py map 3012986 --out mapa.json  # posicions i rellotges per al minimapa

Límits d'Open Access: Central Data 20 peticions/minut; Series State 180/minut en total i
6/minut per sèrie. L'script espera entre peticions per no passar-se'n.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import requests

CENTRAL_DATA_URL = "https://api-op.grid.gg/central-data/graphql"
SERIES_STATE_URL = "https://api-op.grid.gg/live-data-feed/series-state/graphql"
TIMEOUT = (5, 30)

# Pausa mínima entre peticions (segons) per respectar els límits d'Open Access.
MIN_INTERVAL = {CENTRAL_DATA_URL: 3.1, SERIES_STATE_URL: 0.4}

# --------------------------------------------------------------------------- consultes
# Central Data: dades estàtiques (títols, tornejos, equips, calendari).

TITLES = """
query Titles {
  titles {
    id
    name
    nameShortened
  }
}
"""

TOURNAMENTS = """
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
"""

SERIES = """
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
"""

# Tots els partits futurs de LoL, de qualsevol torneig (ordre ``upcoming``).
UPCOMING = """
query Upcoming($titleId: ID!, $from: String!, $to: String!, $after: String) {
  allSeries(
    first: 50
    after: $after
    filter: {
      titleIds: { in: [$titleId] }
      types: [ESPORTS]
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
        format { nameShortened }
        tournament { id name nameShortened parent { id name } }
        teams { baseInfo { id name nameShortened } }
      }
    }
  }
}
"""

# Series State: estat d'una sèrie (en directe o final).

SERIES_RESULT = """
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
"""

SERIES_DETAIL = """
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
"""

# Dades per al minimapa (punt 7 del full de ruta): coordenades de jugadors, estructures i
# monstres, límits del mapa, rellotges de reaparició, habilitats i efectes actius. Són camps
# de l'esquema que encara no s'han demanat mai: aquesta consulta serveix per veure si arriben
# plens a Open Access i en quina escala.
MAP_STATE = """
query MapState($id: ID!) {
  seriesState(id: $id) {
    id
    finished
    games {
      sequenceNumber
      finished
      clock { currentSeconds ticking }
      map { id name bounds { min { x y } max { x y } } }
      structures {
        id type side destroyed currentHealth maxHealth
        position { x y }
        respawnClock { currentSeconds ticking ticksBackwards }
      }
      nonPlayerCharacters {
        id type side alive
        position { x y }
        respawnClock { currentSeconds ticking ticksBackwards }
      }
      teams {
        side
        players {
          name
          character { name }
          position { x y }
          ... on GamePlayerStateLol {
            alive
            forwardPercentage
            respawnClock { currentSeconds ticking ticksBackwards }
            abilities { id name ready }
            statusEffects { id name quantity clock { currentSeconds } }
          }
        }
      }
    }
  }
}
"""

QUERIES = {
    "titles": TITLES,
    "tournaments": TOURNAMENTS,
    "series": SERIES,
    "upcoming": UPCOMING,
    "result": SERIES_RESULT,
    "detail": SERIES_DETAIL,
    "map": MAP_STATE,
}

# --------------------------------------------------------------------------- client


class GridError(RuntimeError):
    pass


def api_key() -> str:
    key = os.environ.get("GRID_API_KEY")
    if key:
        return key.strip()
    env_file = Path(__file__).resolve().parents[2] / ".env"
    if env_file.exists():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            name, sep, value = line.partition("=")
            if sep and name.strip() == "GRID_API_KEY":
                return value.strip().strip('"').strip("'")
    raise GridError("Falta GRID_API_KEY (variable d'entorn o fitxer .env a l'arrel del repositori).")


_last_call: dict[str, float] = {}


def graphql(url: str, query: str, variables: dict | None = None) -> dict:
    wait = MIN_INTERVAL[url] - (time.monotonic() - _last_call.get(url, 0.0))
    if wait > 0:
        time.sleep(wait)
    _last_call[url] = time.monotonic()

    response = requests.post(
        url,
        json={"query": query, "variables": variables or {}},
        headers={"x-api-key": api_key(), "Content-Type": "application/json"},
        timeout=TIMEOUT,
    )
    if response.status_code == 429:
        raise GridError("HTTP 429: s'ha superat el límit de peticions. Espera un minut i torna-hi.")
    try:
        body = response.json()
    except ValueError:
        raise GridError(f"HTTP {response.status_code}: resposta no JSON: {response.text[:300]}")
    if body.get("errors"):
        details = []
        for err in body["errors"]:
            ext = err.get("extensions") or {}
            details.append(f"{ext.get('errorType') or ext.get('code') or 'ERROR'}: {err.get('message')}")
        raise GridError(" | ".join(details))
    if response.status_code != 200:
        raise GridError(f"HTTP {response.status_code}")
    return body["data"]


def paginate(url: str, query: str, field: str, variables: dict, max_pages: int = 20) -> list[dict]:
    """Recorre totes les pàgines (50 resultats per pàgina) d'una connexió ``edges/pageInfo``."""
    nodes: list[dict] = []
    after = None
    for _ in range(max_pages):
        data = graphql(url, query, {**variables, "after": after})[field]
        nodes.extend(edge["node"] for edge in data["edges"])
        if not data["pageInfo"]["hasNextPage"]:
            break
        after = data["pageInfo"]["endCursor"]
    return nodes


# Esquema: camps d'un tipus (introspecció de GraphQL), per saber què es pot demanar.
TYPE_FIELDS = """
query TypeFields($name: String!) {
  __type(name: $name) {
    name
    fields { name type { name kind ofType { name kind ofType { name kind ofType { name kind } } } } }
  }
}
"""

# Minions per jugador. Si ``unitKills`` no existeix als jugadors, GRID respon amb un error de validació.
PLAYER_CS = """
query PlayerCs($id: ID!) {
  seriesState(id: $id) {
    id
    games {
      sequenceNumber
      clock { currentSeconds }
      teams {
        name
        unitKills { unitName count }
        players { name character { name } unitKills { unitName count } }
      }
    }
  }
}
"""


def _type_name(t: dict | None) -> str:
    """``[UnitKill!]!`` a partir de l'estructura niada de l'introspecció."""
    if not t:
        return "?"
    if t["kind"] == "NON_NULL":
        return _type_name(t.get("ofType")) + "!"
    if t["kind"] == "LIST":
        return f"[{_type_name(t.get('ofType'))}]"
    return t.get("name") or "?"


# --------------------------------------------------------------------------- partits futurs

LOL_TITLE_NAME = "league of legends"


def lol_title_id(explicit: str | None = None) -> str:
    """Id de LoL: ``--title-id``, la variable ``GRID_TITLE_ID`` o la consulta ``titles``."""
    configured = explicit or os.environ.get("GRID_TITLE_ID", "").strip()
    if configured:
        return configured
    for title in graphql(CENTRAL_DATA_URL, TITLES)["titles"]:
        if (title.get("name") or "").strip().lower() == LOL_TITLE_NAME:
            return str(title["id"])
    raise GridError("No s'ha trobat el títol League of Legends a GRID.")


def backend_rules():
    """``(league_for, competition_for, lligues seguides)`` del backend, o ``None`` si no es pot
    importar (p. ex. si falta alguna dependència). Així l'ordre ``upcoming`` aplica exactament
    les mateixes regles que ``GetScheduledMatches`` per decidir de quina lliga és cada partit."""
    sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
    try:
        from leagueoftext import config, grid as backend_grid
        from leagueoftext.competitions import competition_for
    except Exception:  # noqa: BLE001 - qualsevol error d'importació: es mostra sense aquesta informació
        return None
    return backend_grid.league_for, competition_for, config.leagues()


def root_tournament(name: str) -> str:
    """``"LCK - 2027 (Split 1: Regular Season)"`` → ``"LCK - 2027"``."""
    return re.sub(r"\s*\(.*\)\s*$", "", name or "").strip() or "(sense torneig)"


def upcoming_series(days: int, title_id: str | None = None, now: datetime | None = None) -> list[dict]:
    """Partits de LoL programats des d'ara fins d'aquí a ``days`` dies.

    A cada partit s'hi afegeix ``followedLeague`` (la lliga seguida a què pertany segons el backend,
    o ``None``) i ``competition`` (el nom de la competició que veuria l'app).
    """
    now = now or datetime.now(timezone.utc)
    variables = {
        "titleId": lol_title_id(title_id),
        "from": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "to": (now + timedelta(days=days)).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    series = paginate(CENTRAL_DATA_URL, UPCOMING, "allSeries", variables)
    rules = backend_rules()
    for item in series:
        tournament = item.get("tournament") or {}
        if rules is None:
            item["followedLeague"] = None
            item["competition"] = root_tournament(tournament.get("name"))
            continue
        league_for, competition_for, leagues = rules
        league = league_for(tournament, leagues)
        item["followedLeague"] = league
        item["competition"] = (
            competition_for(league, item["startTimeScheduled"], tournament.get("name", ""))["name"]
            if league
            else root_tournament(tournament.get("name"))
        )
    return series


def summarize_upcoming(data: list[dict], days: int, now: datetime | None = None) -> str:
    """Partits futurs agrupats per competició, amb la lliga seguida (o un avís si no ho és)."""
    if not data:
        return f"No hi ha cap partit de LoL programat a GRID en els pròxims {days} dies."
    now = now or datetime.now(timezone.utc)
    horizon = now + timedelta(days=14)
    groups: dict[str, list[dict]] = {}
    for item in data:
        groups.setdefault(item["competition"], []).append(item)

    lines = []
    for competition, items in groups.items():
        league = items[0]["followedLeague"]
        first, last = items[0]["startTimeScheduled"][:10], items[-1]["startTimeScheduled"][:10]
        status = (f"lliga seguida: {league}" if league
                  else "no és de cap lliga seguida (LEAGUES): el backend no el programarà")
        lines.append(f"\n{competition}  ·  {len(items)} partits  ·  {first} → {last}  ·  {status}")
        for item in items:
            when = datetime.strptime(item["startTimeScheduled"][:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc)
            teams = " vs ".join(
                (t.get("baseInfo") or {}).get("nameShortened") or (t.get("baseInfo") or {}).get("name") or "TBD"
                for t in item.get("teams") or []
            ) or "equips per decidir"
            phase = (item.get("tournament") or {}).get("nameShortened") or ""
            soon = "  ← el backend ja el programa" if league and when <= horizon else ""
            lines.append(f"  {item['id']:>8}  {when:%Y-%m-%d %H:%M} UTC  {(item.get('format') or {}).get('nameShortened', ''):<4}"
                         f"  {teams:<20} {phase}{soon}")
    followed = sum(1 for item in data if item["followedLeague"])
    lines.append(f"\n{len(data)} partits en {len(groups)} competicions ({followed} de lligues seguides)."
                 f" El backend programa els dels pròxims 14 dies.")
    return "\n".join(lines).lstrip("\n")


# --------------------------------------------------------------------------- ordres


def run(args: argparse.Namespace):
    if args.command == "titles":
        return graphql(CENTRAL_DATA_URL, TITLES)["titles"]
    if args.command == "tournaments":
        return paginate(CENTRAL_DATA_URL, TOURNAMENTS, "tournaments", {"name": args.name})
    if args.command == "series":
        return paginate(
            CENTRAL_DATA_URL,
            SERIES,
            "allSeries",
            {
                "titleId": args.title_id,
                "tournamentName": args.tournament,
                "from": args.date_from,
                "to": args.date_to,
            },
        )
    if args.command == "upcoming":
        return upcoming_series(args.days, args.title_id)
    if args.command == "fields":
        url = CENTRAL_DATA_URL if args.central else SERIES_STATE_URL
        return graphql(url, TYPE_FIELDS, {"name": args.type_name})["__type"]
    if args.command == "cs":
        return graphql(SERIES_STATE_URL, PLAYER_CS, {"id": args.series_id})["seriesState"]
    if args.command in ("result", "detail", "map"):
        return graphql(SERIES_STATE_URL, QUERIES[args.command], {"id": args.series_id})["seriesState"]
    raise GridError(f"Ordre desconeguda: {args.command}")


def summarize(command: str, data, days: int = 90) -> str:
    """Resum curt per pantalla; el JSON complet va a ``--out``."""
    if command == "titles":
        return "\n".join(f"{t['id']:>4}  {t['name']} ({t['nameShortened']})" for t in data)
    if command == "tournaments":
        return "\n".join(
            f"{t['id']:>8}  {t['name']}  [{t.get('startDate')} → {t.get('endDate')}]"
            + (f"  pare: {t['parent']['name']}" if t.get("parent") else "")
            for t in data
        )
    if command == "series":
        lines = []
        for s in data:
            teams = " vs ".join(p["baseInfo"].get("nameShortened") or p["baseInfo"]["name"] for p in s["teams"])
            lines.append(f"{s['id']:>8}  {s['startTimeScheduled']}  {s['format']['nameShortened']:<4}  {teams}  · {s['tournament']['name']}")
        return "\n".join(lines) + f"\n{len(data)} sèries"
    if command == "upcoming":
        return summarize_upcoming(data, days)
    if command == "fields":
        if not data:
            return "Aquest tipus no existeix a l'esquema."
        return "\n".join(f"  {f['name']}: {_type_name(f['type'])}" for f in data["fields"] or []) + f"\n{data['name']}"
    if command == "cs" and data:
        lines = []
        for game in data["games"]:
            minutes = ((game.get("clock") or {}).get("currentSeconds") or 0) / 60
            lines.append(f"Partida {game['sequenceNumber']} ({minutes:.0f} min)")
            for team in game["teams"]:
                for player in team["players"]:
                    kills = {u["unitName"]: u["count"] for u in player.get("unitKills") or []}
                    cs = kills.get("minion", 0) + kills.get("neutralMinion", 0)
                    per_min = f"{cs / minutes:.1f}/min" if minutes else ""
                    lines.append(f"  {team['name'][:12]:<12} {player['name']:<10} {(player.get('character') or {}).get('name', ''):<14}"
                                 f" CS {cs:>4} {per_min:>9}  {kills}")
        return "\n".join(lines)
    if command == "map" and data:
        return summarize_map(data)
    if data is None:
        return "Sense dades (la sèrie no existeix o la clau no hi té accés)."
    teams = " - ".join(f"{t['name']} {t['score']}" for t in data["teams"])
    state = "acabada" if data["finished"] else "en directe" if data["started"] else "no començada"
    return f"Sèrie {data['id']} ({data['format']}, {state}, valid={data['valid']}): {teams}, {len(data['games'])} partides"


def _xy(entity: dict) -> str:
    pos = entity.get("position")
    return f"({pos['x']:.0f}, {pos['y']:.0f})" if pos else "sense posició"


def _clock(entity: dict) -> str:
    clock = entity.get("respawnClock") or {}
    return f" torna en {clock['currentSeconds']} s" if clock.get("currentSeconds") else ""


def summarize_map(data: dict) -> str:
    """Resum de ``map``: quins camps arriben plens i un exemple de cada capa."""
    lines = []
    for game in data["games"]:
        seconds = (game.get("clock") or {}).get("currentSeconds") or 0
        bounds = (game.get("map") or {}).get("bounds")
        lines.append(f"Partida {game['sequenceNumber']} ({seconds // 60}:{seconds % 60:02d}"
                     f"{', acabada' if game['finished'] else ''})"
                     f"  mapa: {(game.get('map') or {}).get('name')}  límits: {bounds}")
        structures = game.get("structures") or []
        npcs = game.get("nonPlayerCharacters") or []
        players = [(t["side"], p) for t in game["teams"] for p in t["players"]]
        with_pos = lambda items: sum(1 for i in items if i.get("position"))
        lines.append(f"  Amb posició: estructures {with_pos(structures)}/{len(structures)},"
                     f" monstres {with_pos(npcs)}/{len(npcs)},"
                     f" jugadors {with_pos([p for _, p in players])}/{len(players)}")
        for s in structures:
            if s["id"].endswith(("top-1", "nexus")) or "inhibitor" in s["id"]:
                state = "destruïda" if s["destroyed"] else f"{s['currentHealth']}/{s['maxHealth']}"
                lines.append(f"    {s['id']:<20} {_xy(s):<16} {state}{_clock(s)}")
        for n in npcs:
            lines.append(f"    {n['id']:<20} {_xy(n):<16} {'viu' if n['alive'] else 'mort'}{_clock(n)}")
        for side, p in players:
            abilities = ", ".join(f"{a['name']}{'' if a['ready'] else ' (no)'}" for a in p.get("abilities") or [])
            effects = ", ".join(e["name"] for e in p.get("statusEffects") or [])
            lines.append(f"    {side:<4} {p['name']:<10} {(p.get('character') or {}).get('name', ''):<12} {_xy(p):<16}"
                         f" {'viu' if p.get('alive') else 'mort'}{_clock(p)}"
                         f"  endavant {p.get('forwardPercentage', 0):.0f}%"
                         + (f"  habilitats: {abilities}" if abilities else "")
                         + (f"  efectes: {effects}" if effects else ""))
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--out", help="Desa la resposta completa en aquest fitxer JSON")
    parser = argparse.ArgumentParser(description="Explorador de l'API de GRID (Open Access)")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("titles", parents=[common], help="Llista els títols (per trobar l'id de League of Legends)")

    p = sub.add_parser("tournaments", parents=[common], help="Cerca tornejos pel nom")
    p.add_argument("--name", default="World")

    p = sub.add_parser("upcoming", parents=[common], help="Partits futurs de LoL de tots els tornejos, per competició")
    p.add_argument("--days", type=int, default=90, help="Quants dies endavant (per defecte, 90)")
    p.add_argument("--title-id", help="Id de LoL (si no, GRID_TITLE_ID o es consulta a GRID)")

    p = sub.add_parser("series", parents=[common], help="Llista les sèries d'un torneig")
    p.add_argument("--title-id", required=True, help="Id de LoL obtingut amb 'titles'")
    p.add_argument("--tournament", default="World", help="Text que ha de contenir el nom del torneig")
    p.add_argument("--from", dest="date_from", default="2026-09-01T00:00:00Z")
    p.add_argument("--to", dest="date_to", default="2026-12-31T23:59:59Z")

    for name, text in (
        ("result", "Marcador i partides d'una sèrie"),
        ("detail", "Estat complet d'una sèrie"),
        ("map", "Dades del minimapa: posicions, rellotges de reaparició, habilitats i efectes"),
    ):
        p = sub.add_parser(name, parents=[common], help=text)
        p.add_argument("series_id")

    p = sub.add_parser("fields", parents=[common], help="Camps d'un tipus de l'esquema (per defecte, de Series State)")
    p.add_argument("type_name", nargs="?", default="GamePlayerStateLol")
    p.add_argument("--central", action="store_true", help="Busca el tipus a Central Data")

    p = sub.add_parser("cs", parents=[common], help="Minions (CS) de cada jugador d'una sèrie, si GRID els dona")
    p.add_argument("series_id")

    args = parser.parse_args(argv)
    try:
        data = run(args)
    except (GridError, requests.RequestException) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    print(summarize(args.command, data, getattr(args, "days", 90)))
    if args.out:
        Path(args.out).write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"Resposta completa desada a {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
