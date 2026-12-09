"""Competicions: classificació de cada fase i estadístiques del torneig (punts 10 i 11 del full de ruta).

Una **competició** és una edició d'una lliga o torneig («Worlds 2026», «LCK 2027 Split 1») i té
diverses **fases** («Play-Ins», «Swiss», «Knockouts»). Cada partit en porta l'id
(``Matches/{id}.competitionId``) i la fase (``phase``), que es dedueixen del torneig de GRID:

* GRID anomena els tornejos ``"Worlds - 2026 (Swiss: Swiss)"``: la competició és el nom sense el
  parèntesi (``Worlds - 2026`` → «Worlds 2026», id ``worlds-2026``) i la fase, ``nameShortened``.
* Amb l'API de LoL Esports (o partits antics sense competició) es fa servir la lliga i l'any
  (``LCK`` + 2027 → «LCK 2027») i la fase és ``blockName``.

Les **properes competicions** (tornejos de GRID que encara no tenen cap partit, vegeu
:func:`grid.upcoming_competitions`) es desen igualment, amb les fases que ja anuncia GRID i sense
partits (:func:`upcoming_competition`). El camp ``tournament`` en guarda les dades de GRID, i quan
arriben els partits les fases que encara no en tenen continuen sortint com a «pròximes».

Tot aquest mòdul són funcions pures: reben els documents de Firestore (partits i jocs) i retornen
els documents que s'hi desen (vegeu :func:`store.refresh_competition`)::

    Competitions/{competitionId}
        name, league{name, slug, image}, startTime, endTime, state (upcoming | ongoing | completed),
        live, liveMatches, currentPhaseId, teams[{id, code, name, image}],
        tournament{id, logoUrl, startTime, endTime, phases[{id, name, startTime, endTime}]} (si ve de GRID),
        phases[{id, name, format (swiss | groups | bracket | double_elimination), state, startTime, endTime, matches,
                completedMatches, standings[...], rounds[{name, section, column, matches[...]}]}]
        Teams/{teamId}: estadístiques de l'equip i dels seus jugadors en tota la competició
"""
from __future__ import annotations

import re
from collections import Counter, defaultdict
from datetime import datetime, timezone
from typing import Iterable, Optional

UPCOMING = "upcoming"
ONGOING = "ongoing"
COMPLETED = "completed"
LIVE = "live"

SWISS = "swiss"
GROUPS = "groups"
BRACKET = "bracket"
#: Doble eliminació (p. ex. el Play-In de Worlds en format GSL): quadre de guanyadors, quadre de
#: perdedors i partit decisiu. Es dedueix dels resultats (vegeu :func:`is_double_elimination`).
DOUBLE_ELIMINATION = "double_elimination"

#: Seccions de les rondes d'un quadre.
UPPER = "upper"
LOWER = "lower"
FINAL = "final"
#: Grup d'una ronda de la fase suïssa (partits entre equips amb el mateix balanç, p. ex. «1-0»).
SWISS_GROUP = "swiss"

#: Victòries per classificar-se (i derrotes per quedar eliminat) en una fase suïssa (Worlds, MSI).
SWISS_TARGET = 3

#: Paraules del nom de la fase que indiquen eliminatòries (quadre).
_BRACKET_WORDS = ("knockout", "playoff", "play-off", "bracket", "final", "elimination", "eliminatòri")

#: «Primers» de cada partida que es compten a les estadístiques (vegeu :meth:`Game.firsts`).
FIRSTS = ("firstBlood", "firstTower", "firstDragon", "firstBaron")


# --------------------------------------------------------------------------- identificació


def slugify(text: str) -> str:
    """Id vàlid com a id de document i com a *topic* de FCM (``[a-zA-Z0-9-_.~%]``)."""
    return re.sub(r"[^a-z0-9]+", "-", (text or "").lower()).strip("-") or "competition"


def _root_name(tournament_name: str) -> str:
    """``"Worlds - 2026 (Swiss: Swiss)"`` → ``"Worlds 2026"``."""
    root = re.sub(r"\s*\(.*\)\s*$", "", tournament_name or "").strip()
    return re.sub(r"\s+-\s+", " ", root).strip()


def _year(start_time: str) -> str:
    match = re.match(r"(\d{4})", start_time or "")
    return match.group(1) if match else ""


def competition_for(league_name: str, start_time: str, tournament_name: str = "") -> dict:
    """``{"id", "name"}`` de la competició d'un partit.

    Si el nom del torneig de GRID comença pel de la lliga, la competició és el torneig arrel
    (``"Worlds - 2026 (Swiss: Swiss)"`` → «Worlds 2026»). Si no, la lliga i l'any del partit.
    """
    root = _root_name(tournament_name)
    league = (league_name or "").strip()
    if root and (not league or root.lower().startswith(league.lower())):
        name = root
    else:
        name = " ".join(part for part in (league or root, _year(start_time)) if part)
    if not (league or root):
        return {"id": "", "name": ""}  # sense lliga ni torneig no es pot saber
    return {"id": slugify(name), "name": name}


def phase_for(block_name: str, phase_id: str = "") -> dict:
    name = (block_name or "").strip()
    return {"id": str(phase_id or slugify(name or "main")), "name": name}


def ensure_competition(doc: dict) -> dict:
    """Afegeix ``competition``, ``competitionId`` i ``phase`` a un document de partit que no en té
    (partits desats abans d'aquesta funcionalitat). Retorna els camps afegits (buit si ja hi eren)."""
    if doc.get("competitionId"):
        return {}
    league = doc.get("league") or {}
    competition = competition_for(league.get("name", ""), doc.get("startTime", ""))
    if not competition["id"]:
        return {}
    return {
        "competition": competition,
        "competitionId": competition["id"],
        "phase": phase_for(doc.get("blockName", ""), league.get("id", "")),
    }


def team_ids(doc: dict) -> list[str]:
    return [str(t["id"]) for t in doc.get("teams") or [] if t.get("id") and (t.get("code") or "").upper() != "TBD"]


# --------------------------------------------------------------------------- fases i classificació


def phase_format(name: str, matches: list[dict]) -> str:
    lowered = (name or "").lower()
    if "swiss" in lowered or "suís" in lowered:
        return SWISS
    if any(word in lowered for word in _BRACKET_WORDS):
        return BRACKET
    return GROUPS


def _state_of(matches: list[dict]) -> str:
    states = {m.get("state") for m in matches}
    if LIVE in states:
        return LIVE
    if states <= {"scheduled"}:
        return UPCOMING
    if states <= {"completed"}:
        return COMPLETED
    return ONGOING


def _team_info(team: dict) -> dict:
    return {
        "id": str(team.get("id", "")),
        "code": team.get("code") or team.get("name") or "TBD",
        "name": team.get("name") or "TBD",
        "image": team.get("image") or "",
    }


def _score(match: dict, team_id: str) -> int:
    return int((match.get("score") or {}).get(team_id, 0))


def match_summary(match: dict) -> dict:
    return {
        "matchId": match.get("esportsMatchId") or match.get("id", ""),
        "startTime": match.get("startTime", ""),
        "state": match.get("state", "scheduled"),
        "bestOf": int(match.get("bestOf") or 1),
        "winnerId": match.get("winnerId"),
        "teams": [{**_team_info(t), "wins": _score(match, str(t.get("id", "")))} for t in match.get("teams") or []],
    }


def standings(matches: list[dict], fmt: str) -> list[dict]:
    """Classificació d'una fase a partir dels seus partits (els acabats compten com a resultat; els
    que es juguen ara, només per les partides ja guanyades)."""
    rows: dict[str, dict] = {}
    for match in matches:
        for team in match.get("teams") or []:
            info = _team_info(team)
            if not info["id"] or info["code"].upper() == "TBD":
                continue
            row = rows.setdefault(info["id"], {**info, "matchWins": 0, "matchLosses": 0, "gameWins": 0, "gameLosses": 0})
            if match.get("state") == "scheduled":
                continue
            opponents = [str(t.get("id", "")) for t in match.get("teams") or [] if str(t.get("id", "")) != info["id"]]
            row["gameWins"] += _score(match, info["id"])
            row["gameLosses"] += sum(_score(match, o) for o in opponents)
            if match.get("state") == "completed" and match.get("winnerId"):
                if match["winnerId"] == info["id"]:
                    row["matchWins"] += 1
                else:
                    row["matchLosses"] += 1
    ordered = sorted(
        rows.values(),
        key=lambda r: (-r["matchWins"], r["matchLosses"], -(r["gameWins"] - r["gameLosses"]), -r["gameWins"], r["code"]),
    )
    previous_key, rank = None, 0
    for index, row in enumerate(ordered, start=1):
        key = (row["matchWins"], row["matchLosses"], row["gameWins"] - row["gameLosses"])
        if key != previous_key:
            rank, previous_key = index, key
        row["rank"] = rank
        status = None
        if fmt == SWISS:
            if row["matchWins"] >= SWISS_TARGET:
                status = "qualified"
            elif row["matchLosses"] >= SWISS_TARGET:
                status = "eliminated"
        elif fmt == BRACKET and row["matchLosses"] > 0:
            status = "eliminated"
        elif fmt == DOUBLE_ELIMINATION and row["matchLosses"] >= 2:
            status = "eliminated"
        row["status"] = status
    if fmt == DOUBLE_ELIMINATION:
        # El guanyador del partit decisiu (l'últim, acabat) es classifica.
        last = matches[-1] if matches else {}
        if last.get("state") == "completed" and last.get("winnerId") and _is_decider(matches):
            for row in ordered:
                if row["id"] == last["winnerId"]:
                    row["status"] = "qualified"
    return ordered


#: Noms de les rondes d'un quadre comptant des del final (l'app els tradueix).
_ROUND_NAMES = ("final", "semifinals", "quarterfinals", "round_of_16", "round_of_32")


def bracket_rounds(matches: list[dict]) -> list[dict]:
    """Rondes d'una eliminatòria directa, en ordre: ``[{"name": "quarterfinals", "matches": [...]}, …]``.

    Si el nombre de partits és 2ⁿ − 1 (quadre complet, també amb rivals encara «TBD»), es reparteixen
    per ordre cronològic en rondes de mida 2ⁿ⁻¹, …, 2, 1. Si no, la ronda de cada partit és una més
    que la dels partits anteriors dels seus equips en aquesta fase.
    """
    ordered = sorted(matches, key=lambda m: (m.get("startTime", ""), m.get("esportsMatchId", "")))
    total = len(ordered)
    groups: list[list[dict]] = []
    if total and (total + 1) & total == 0:
        size = (total + 1) // 2
        start = 0
        while size >= 1:
            groups.append(ordered[start:start + size])
            start += size
            size //= 2
    else:
        played: Counter = Counter()
        by_round: dict[int, list[dict]] = defaultdict(list)
        for match in ordered:
            ids = team_ids(match)
            index = max((played[i] for i in ids), default=0)
            by_round[index].append(match)
            for team_id in ids:
                played[team_id] = index + 1
        groups = [by_round[i] for i in sorted(by_round)]
    rounds = []
    for index, group in enumerate(groups):
        from_end = len(groups) - 1 - index
        name = _ROUND_NAMES[from_end] if from_end < len(_ROUND_NAMES) else f"round_{index + 1}"
        rounds.append({"name": name, "section": UPPER, "column": index + 1, "matches": [match_summary(m) for m in group]})
    return rounds


def swiss_rounds(matches: list[dict]) -> list[dict]:
    """Rondes de la fase suïssa, com el quadre oficial: una columna per ronda i, a cada columna, els
    partits agrupats pel balanç amb què hi arribaven els equips (a la segona ronda, «1-0» i «0-1»).

    Cada grup és una «ronda» amb ``section = "swiss"``, ``column`` (la ronda, des d'1) i ``name`` (el
    balanç, ``"1-0"``), ordenats per ronda i, dins de cada ronda, de més a menys victòries. La ronda
    d'un partit és una més que els partits que ja han jugat els seus equips en aquesta fase. Els
    partits amb un rival encara desconegut van a la ronda següent a l'última, en un grup ``"?"``.
    """
    wins: Counter = Counter()
    losses: Counter = Counter()
    played: Counter = Counter()
    groups: dict[tuple[int, int, int], list[dict]] = defaultdict(list)
    pending: list[dict] = []
    for match in _ordered(matches):
        ids = team_ids(match)
        if len(ids) < 2:
            pending.append(match)
            continue
        round_number = max(played[t] for t in ids) + 1
        # Tots dos equips arriben amb el mateix balanç; si no (dades estranyes), el del millor.
        record = max(((wins[t], losses[t]) for t in ids), key=lambda r: (r[0], -r[1]))
        groups[(round_number, record[0], record[1])].append(match)
        for team_id in ids:
            played[team_id] = round_number
        if match.get("state") == "completed" and match.get("winnerId"):
            for team_id in ids:
                if team_id == match["winnerId"]:
                    wins[team_id] += 1
                else:
                    losses[team_id] += 1
    rounds = [
        {"name": f"{w}-{l}", "section": SWISS_GROUP, "column": number, "matches": [match_summary(m) for m in group]}
        for (number, w, l), group in sorted(groups.items(), key=lambda item: (item[0][0], -item[0][1], item[0][2]))
    ]
    if pending:
        column = max((r["column"] for r in rounds), default=0) + 1
        rounds.append({"name": "?", "section": SWISS_GROUP, "column": column, "matches": [match_summary(m) for m in pending]})
    return rounds


def _ordered(matches: list[dict]) -> list[dict]:
    return sorted(matches, key=lambda m: (m.get("startTime", ""), m.get("esportsMatchId", "")))


def _with_losses(matches: list[dict]):
    """Cada partit (per ordre) amb les derrotes que portava cada equip abans de jugar-lo."""
    losses: Counter = Counter()
    for match in _ordered(matches):
        ids = team_ids(match)
        yield match, ids, [losses[t] for t in ids]
        if match.get("state") == "completed" and match.get("winnerId"):
            for team_id in ids:
                if team_id != match["winnerId"]:
                    losses[team_id] += 1


def is_double_elimination(matches: list[dict]) -> bool:
    """Doble eliminació: algun equip torna a jugar després de perdre, ningú no juga amb dues
    derrotes, i un equip sense derrotes només s'enfronta a un amb una derrota a l'últim partit (el
    decisiu). Una lliga o uns grups ho incompleixen de seguida (un 1-0 contra un 0-1, o un 0-2 que
    continua jugant)."""
    ordered = list(_with_losses(matches))
    replay = False
    for index, (_, ids, losses) in enumerate(ordered):
        if len(ids) < 2:
            continue
        if max(losses) >= 2:
            return False
        if max(losses) == 1:
            replay = True
            if min(losses) == 0 and index != len(ordered) - 1:
                return False
    return replay


def _is_decider(matches: list[dict]) -> bool:
    """L'últim partit enfronta el guanyador del quadre de guanyadors i el del de perdedors."""
    ordered = list(_with_losses(matches))
    if not ordered:
        return False
    _, ids, losses = ordered[-1]
    return len(ids) == 2 and sorted(losses) == [0, 1]


def double_elimination_rounds(matches: list[dict]) -> list[dict]:
    """Rondes d'una doble eliminació, com al quadre oficial:

    * quadre de guanyadors (``upper``): partits entre equips sense cap derrota; la ronda és una més
      que les rondes que ja han jugat els seus equips en aquest quadre;
    * quadre de perdedors (``lower``): partits entre equips amb una derrota, igual;
    * partit decisiu (``final``): el guanyador del quadre de guanyadors contra el del de perdedors.

    ``column`` és la columna on es dibuixa: les rondes de cada quadre a la columna del seu número i
    el partit decisiu a la dreta de tot. Els partits amb rivals encara desconeguts van al decisiu si
    és l'últim partit de la fase, o a la ronda següent del quadre de perdedors.
    """
    upper: dict[int, list[dict]] = defaultdict(list)
    lower: dict[int, list[dict]] = defaultdict(list)
    finals: list[dict] = []
    pending: list[dict] = []
    upper_played: Counter = Counter()
    lower_played: Counter = Counter()
    ordered = list(_with_losses(matches))
    for index, (match, ids, losses) in enumerate(ordered):
        if len(ids) < 2:
            (finals if index == len(ordered) - 1 else pending).append(match)
            continue
        if max(losses) == 0:
            bracket, played = upper, upper_played
        elif min(losses) == 1:
            bracket, played = lower, lower_played
        else:
            finals.append(match)
            continue
        round_index = max(played[t] for t in ids)
        bracket[round_index].append(match)
        for team_id in ids:
            played[team_id] = round_index + 1
    if pending:
        lower[max(lower, default=-1) + 1].extend(pending)
    rounds = []
    for section, bracket in ((UPPER, upper), (LOWER, lower)):
        for number, round_index in enumerate(sorted(bracket), start=1):
            rounds.append({"name": f"{section}_{number}", "section": section, "column": number,
                           "matches": [match_summary(m) for m in bracket[round_index]]})
    if finals:
        column = max((r["column"] for r in rounds), default=0) + 1
        rounds.append({"name": "final", "section": FINAL, "column": column, "matches": [match_summary(m) for m in finals]})
    return rounds


def build_phases(matches: list[dict]) -> list[dict]:
    by_phase: dict[str, list[dict]] = defaultdict(list)
    names: dict[str, str] = {}
    for match in matches:
        phase = match.get("phase") or phase_for(match.get("blockName", ""), (match.get("league") or {}).get("id", ""))
        by_phase[phase["id"]].append(match)
        names.setdefault(phase["id"], phase.get("name") or match.get("blockName", ""))
    phases = []
    for phase_id, phase_matches in by_phase.items():
        phase_matches.sort(key=lambda m: m.get("startTime", ""))
        name = names[phase_id]
        fmt = phase_format(name, phase_matches)
        if fmt == GROUPS and is_double_elimination(phase_matches):
            fmt = DOUBLE_ELIMINATION
        rounds = (bracket_rounds(phase_matches) if fmt == BRACKET
                  else double_elimination_rounds(phase_matches) if fmt == DOUBLE_ELIMINATION
                  else swiss_rounds(phase_matches) if fmt == SWISS else [])
        phases.append(
            {
                "id": phase_id,
                "name": name,
                "format": fmt,
                "state": _state_of(phase_matches),
                "startTime": phase_matches[0].get("startTime", ""),
                "endTime": phase_matches[-1].get("startTime", ""),
                "matches": len(phase_matches),
                "completedMatches": sum(1 for m in phase_matches if m.get("state") == "completed"),
                "standings": standings(phase_matches, fmt),
                "rounds": rounds,
            }
        )
    phases.sort(key=lambda p: (p["startTime"], p["name"]))
    return phases


def current_phase(phases: list[dict]) -> Optional[dict]:
    """La fase que es mostra en obrir la competició: la que es juga ara; si no, la següent que ha de
    començar després d'una ja acabada; si no, l'última que ha començat (o la primera)."""
    if not phases:
        return None
    for phase in phases:
        if phase["state"] in (LIVE, ONGOING):
            return phase
    started = [p for p in phases if p["state"] == COMPLETED]
    upcoming = [p for p in phases if p["state"] == UPCOMING]
    if started and upcoming:
        return upcoming[0]
    return started[-1] if started else phases[0]


# --------------------------------------------------------------------------- estadístiques


def _ratio(part: float, total: float, digits: int = 3) -> float:
    return round(part / total, digits) if total else 0.0


def _rate(count: int, games: int) -> dict:
    return {"count": count, "games": games, "rate": _ratio(count, games)}


class _TeamAccumulator:
    def __init__(self, info: dict):
        self.info = info
        self.matches = self.match_wins = 0
        self.games = self.wins = 0
        self.side_games = {"blue": 0, "red": 0}
        self.side_wins = {"blue": 0, "red": 0}
        self.seconds = 0
        self.kills = self.deaths = self.gold = 0
        self.towers = self.dragons = self.barons = 0
        #: Barons del rival a les mateixes partides (per al percentatge de barons de l'equip).
        self.opponent_barons = 0
        self.firsts = Counter()
        self.firsts_games = 0
        self.players: dict[str, dict] = {}

    def add_player(self, player: dict, won: bool, minutes: float) -> None:
        key = player.get("playerId") or player.get("player") or ""
        if not key:
            return
        acc = self.players.setdefault(
            key,
            {"playerId": player.get("playerId", ""), "name": player.get("player", ""), "roles": Counter(),
             "games": 0, "wins": 0, "kills": 0, "deaths": 0, "assists": 0, "kp": 0.0, "cs": 0, "gold": 0,
             "vision": 0.0, "minutes": 0.0, "champions": {}},
        )
        acc["name"] = player.get("player") or acc["name"]
        if player.get("role"):
            acc["roles"][player["role"]] += 1
        acc["games"] += 1
        acc["wins"] += int(won)
        for field in ("kills", "deaths", "assists", "cs", "gold"):
            acc[field] += int(player.get(field) or 0)
        acc["kp"] += float(player.get("killParticipation") or 0)
        acc["vision"] += float(player.get("visionScore") or 0)
        acc["minutes"] += minutes
        champion = player.get("champion") or ""
        if champion:
            entry = acc["champions"].setdefault(champion, {"champion": champion, "image": player.get("image", ""), "games": 0, "wins": 0})
            entry["games"] += 1
            entry["wins"] += int(won)
            entry["image"] = entry["image"] or player.get("image", "")

    def to_doc(self) -> dict:
        games = self.games
        minutes = self.seconds / 60
        players = []
        for acc in self.players.values():
            champions = sorted(acc["champions"].values(), key=lambda c: (-c["games"], -c["wins"], c["champion"]))
            players.append(
                {
                    "playerId": acc["playerId"],
                    "name": acc["name"],
                    "role": acc["roles"].most_common(1)[0][0] if acc["roles"] else "",
                    "games": acc["games"],
                    "wins": acc["wins"],
                    "kills": acc["kills"],
                    "deaths": acc["deaths"],
                    "assists": acc["assists"],
                    "kda": round((acc["kills"] + acc["assists"]) / max(acc["deaths"], 1), 2),
                    "killParticipation": round(acc["kp"] / acc["games"], 1) if acc["games"] else 0.0,
                    "csPerMin": round(acc["cs"] / acc["minutes"], 1) if acc["minutes"] else 0.0,
                    "goldPerMin": round(acc["gold"] / acc["minutes"]) if acc["minutes"] else 0,
                    "visionScore": round(acc["vision"] / acc["games"], 1) if acc["games"] else 0.0,
                    "champions": champions,
                }
            )
        role_order = {"top": 0, "jungle": 1, "mid": 2, "bot": 3, "support": 4}
        players.sort(key=lambda p: (role_order.get(p["role"], 5), -p["games"], p["name"].lower()))
        return {
            **self.info,
            "matches": self.matches,
            "matchWins": self.match_wins,
            "games": games,
            "wins": self.wins,
            "winRate": _ratio(self.wins, games),
            "blueGames": self.side_games["blue"],
            "blueWins": self.side_wins["blue"],
            "redGames": self.side_games["red"],
            "redWins": self.side_wins["red"],
            "avgDuration": round(self.seconds / games) if games else 0,
            "killsPerGame": round(self.kills / games, 1) if games else 0.0,
            "deathsPerGame": round(self.deaths / games, 1) if games else 0.0,
            "goldPerMin": round(self.gold / minutes) if minutes else 0,
            "towersPerGame": round(self.towers / games, 1) if games else 0.0,
            "dragonsPerGame": round(self.dragons / games, 1) if games else 0.0,
            "baronsPerGame": round(self.barons / games, 1) if games else 0.0,
            # Percentatge dels barons de les seves partides que ha fet l'equip.
            "baronShare": {"count": self.barons, "total": self.barons + self.opponent_barons,
                           "rate": _ratio(self.barons, self.barons + self.opponent_barons)},
            **{key: _rate(self.firsts[key], self.firsts_games) for key in FIRSTS},
            "players": players,
        }


def _side_stats(game: dict, side: str) -> dict:
    return ((game.get("stats") or {}).get(side)) or {}


def team_stats(matches: list[dict], games_by_match: dict[str, list[dict]]) -> dict[str, dict]:
    """Estadístiques de cada equip (i dels seus jugadors) en les partides acabades de la competició."""
    teams: dict[str, _TeamAccumulator] = {}

    def accumulator(team: dict) -> Optional[_TeamAccumulator]:
        info = _team_info(team)
        if not info["id"] or info["code"].upper() == "TBD":
            return None
        return teams.setdefault(info["id"], _TeamAccumulator(info))

    for match in matches:
        match_id = match.get("esportsMatchId") or match.get("id", "")
        by_id = {}
        for team in match.get("teams") or []:
            acc = accumulator(team)
            if acc:
                by_id[acc.info["id"]] = acc
        if match.get("state") == "completed" and match.get("winnerId"):
            for team_id, acc in by_id.items():
                acc.matches += 1
                acc.match_wins += int(match["winnerId"] == team_id)
        for game in games_by_match.get(match_id, []):
            if game.get("state") != "completed" or not game.get("winnerId"):
                continue
            seconds = int(game.get("playingSeconds") or 0)
            firsts = game.get("firsts") or {}
            for side, other in (("blue", "red"), ("red", "blue")):
                acc = by_id.get(str(game.get(f"{side}TeamId") or ""))
                if acc is None:
                    continue
                won = game["winnerId"] == acc.info["id"]
                mine, theirs = _side_stats(game, side), _side_stats(game, other)
                acc.games += 1
                acc.wins += int(won)
                acc.side_games[side] += 1
                acc.side_wins[side] += int(won)
                acc.seconds += seconds
                acc.kills += int(mine.get("kills") or 0)
                acc.deaths += int(theirs.get("kills") or 0)
                acc.gold += int(mine.get("gold") or 0)
                acc.towers += int(mine.get("towers") or 0)
                acc.dragons += int(mine.get("dragons") or 0)
                acc.barons += int(mine.get("barons") or 0)
                acc.opponent_barons += int(theirs.get("barons") or 0)
                if firsts:
                    acc.firsts_games += 1
                    for key in FIRSTS:
                        acc.firsts[key] += int(firsts.get(key) == side)
                for player in ((game.get("players") or {}).get(side)) or []:
                    acc.add_player(player, won, seconds / 60)
    return {team_id: acc.to_doc() for team_id, acc in teams.items()}


# --------------------------------------------------------------------------- document de la competició


def _now_iso(now: Optional[datetime] = None) -> str:
    return (now or datetime.now(timezone.utc)).astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def empty_phase(phase: dict) -> dict:
    """Fase anunciada per GRID que encara no té cap partit."""
    name = phase.get("name") or ""
    return {
        "id": str(phase["id"]),
        "name": name,
        "format": phase_format(name, []),
        "state": UPCOMING,
        "startTime": phase.get("startTime") or "",
        "endTime": phase.get("endTime") or "",
        "matches": 0,
        "completedMatches": 0,
        "standings": [],
        "rounds": [],
    }


def merge_tournament_phases(phases: list[dict], tournament: Optional[dict], now: Optional[datetime] = None) -> list[dict]:
    """Afegeix a les fases dels partits les del torneig de GRID que encara no en tenen cap (p. ex.
    les eliminatòries mentre es juga la fase suïssa). Només les que no s'han acabat segons GRID: una
    fase buida del passat no ha de fer que la competició sembli inacabada."""
    known = {p["id"] for p in phases}
    now_iso = _now_iso(now)
    extra = [
        empty_phase(p) for p in (tournament or {}).get("phases") or []
        if str(p.get("id")) not in known and (p.get("endTime") or p.get("startTime") or "") >= now_iso
    ]
    if not extra:
        return phases
    return sorted(phases + extra, key=lambda p: (p["startTime"], p["name"]))


def upcoming_competition(competition: dict, league: dict, tournament: dict, now: Optional[datetime] = None) -> dict:
    """Document ``Competitions/{id}`` d'una competició que encara no té cap partit desat.

    Les dates i les fases surten del torneig de GRID (:func:`grid.upcoming_competitions`). És
    «upcoming» fins al dia que comença; si ja ha començat però no hi ha partits (GRID encara no els
    ha publicat), «ongoing».
    """
    phases = [empty_phase(p) for p in tournament.get("phases") or []]
    start = tournament.get("startTime") or ""
    return {
        "id": competition["id"],
        "name": competition.get("name") or competition["id"],
        "league": {"name": league.get("name", ""), "slug": league.get("slug", ""),
                   "image": league.get("image") or tournament.get("logoUrl") or ""},
        "startTime": start,
        "endTime": tournament.get("endTime") or start,
        "state": UPCOMING if not start or start > _now_iso(now) else ONGOING,
        "live": False,
        "liveMatches": 0,
        "matches": 0,
        "completedMatches": 0,
        "currentPhaseId": phases[0]["id"] if phases else None,
        "phases": phases,
        "teams": [],
        "tournament": tournament,
    }


def build_competition(competition: dict, matches: list[dict], games_by_match: dict[str, list[dict]],
                      tournament: Optional[dict] = None, now: Optional[datetime] = None) -> tuple[dict, dict[str, dict]]:
    """Document ``Competitions/{id}`` i documents ``Teams/{teamId}`` a partir dels partits.

    ``tournament`` (opcional) són les dades de GRID desades per :func:`upcoming_competition`: hi
    afegeix les fases que encara no tenen partits, el logotip i la data final del torneig.
    """
    matches = sorted(matches, key=lambda m: m.get("startTime", ""))
    phases = merge_tournament_phases(build_phases(matches), tournament, now)
    current = current_phase(phases)
    league = next((m.get("league") for m in matches if m.get("league")), {}) or {}
    image = next((m["league"]["image"] for m in matches if (m.get("league") or {}).get("image")), "")
    image = image or (tournament or {}).get("logoUrl", "")
    teams: dict[str, dict] = {}
    for match in matches:
        for team in match.get("teams") or []:
            info = _team_info(team)
            if info["id"] and info["code"].upper() != "TBD":
                teams[info["id"]] = info
    live_matches = sum(1 for m in matches if m.get("state") == LIVE)
    state = _state_of(matches)
    if state == COMPLETED and any(p["state"] == UPCOMING for p in phases):
        state = ONGOING  # s'han jugat tots els partits publicats, però queden fases per jugar
    start = matches[0].get("startTime", "") if matches else ""
    end = matches[-1].get("startTime", "") if matches else ""
    if tournament and state != COMPLETED:
        end = max(end, tournament.get("endTime") or "")  # el final anunciat, no el de l'últim partit publicat
    doc = {
        "id": competition["id"],
        "name": competition.get("name") or competition["id"],
        "league": {"name": league.get("name", ""), "slug": league.get("slug", ""), "image": image},
        "startTime": start,
        "endTime": end,
        "state": ONGOING if state == LIVE else state,
        "live": live_matches > 0,
        "liveMatches": live_matches,
        "matches": len(matches),
        "completedMatches": sum(1 for m in matches if m.get("state") == "completed"),
        "currentPhaseId": current["id"] if current else None,
        "phases": phases,
        "teams": sorted(teams.values(), key=lambda t: t["code"].lower()),
    }
    if tournament:
        doc["tournament"] = tournament
    return doc, team_stats(matches, games_by_match)


def competitions_of(matches: Iterable[dict]) -> dict[str, dict]:
    """``{competitionId: {"id", "name"}}`` dels partits donats."""
    found = {}
    for match in matches:
        competition = match.get("competition") or ensure_competition(match).get("competition")
        if competition:
            found.setdefault(competition["id"], competition)
    return found
