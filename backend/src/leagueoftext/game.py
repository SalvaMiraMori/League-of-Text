"""Seguiment d'un joc a partir de les instantànies de ``livestats``.

La classe :class:`Game` no parla ni amb Firestore ni amb FCM: genera objectes
:class:`GameEvent` que el *handler* de la Lambda desa i envia. Així la lògica
es pot provar amb tests unitaris.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass, field
from datetime import datetime
from typing import Optional

from .lolesports import format_timestamp, parse_timestamp
from .positions import ROLES, order_picks

log = logging.getLogger(__name__)

BLUE = "blue"
RED = "red"
SIDES = (BLUE, RED)

MULTIKILL_NAMES = {1: "kill", 2: "double kill", 3: "triple kill", 4: "quadra kill", 5: "PENTAKILL"}
SPREE_MESSAGES = {
    3: "is on a killing spree!",
    4: "is on a rampage!",
    5: "is unstoppable!",
    6: "is dominating!",
    7: "is godlike!",
}
LEGENDARY = "is legendary!"
#: Esdeveniments que no porten l'estat dels jugadors: són d'abans que la partida es mogui.
NO_PLAYERS_EVENTS = ("draft", "game_start")
MULTIKILL_WINDOW_S = 10
PENTAKILL_WINDOW_S = 30
#: Si en veure el joc per primera vegada ja havien passat més esdeveniments que aquests, no
#: s'envien un per un: l'avís d'inici diu que el joc ja està en marxa (i porta les estadístiques).
CATCH_UP_MAX_EVENTS = 5
#: Cada quant es desa un punt del gràfic d'or (``Game.gold_timeline``): un per minut de joc.
GOLD_INTERVAL_S = 60
#: Les plaques de les torres exteriors cauen al minut 14: fins llavors, els comptadors de GRID són
#: plaques reals; després, trams de vida de la torre (vegeu :meth:`Game._update_plates`).
PLATES_END_S = 14 * 60
#: Durada dels buffs que es marquen al resum de l'equip mentre estan actius: Mà del Baró (3 min) i
#: Aspecte del Drac Ancestral (2:30). Es compten des de la lectura en què es veu l'objectiu.
BUFF_DURATIONS_S = {"baron": 180, "elder": 150}
#: Un buff del baró que s'ha acabat fa més d'aquests segons ja no s'anuncia (p. ex. un joc desat per
#: una versió anterior, que no avisava del valor del baró).
POWER_PLAY_GRACE_S = 120
#: Dracs elementals que calen per al punt d'ànima i per a l'ànima.
SOUL_POINT_DRAGONS = 3
SOUL_DRAGONS = 4
ELDER = "elder"


def draft_ready(draft: dict | None, playing_seconds: float = 0) -> bool:
    """El draft es pot anunciar: tots dos equips tenen els 5 picks i se sap qui juga cada campió.

    GRID assigna els campions als jugadors quan el joc carrega. Si el joc ja corre i encara no
    se sap, s'anuncia igualment (només amb els campions) perquè la notificació no es perdi.
    """
    if not draft or not draft.get("complete"):
        return False
    picks = [pick for side in SIDES for pick in (draft.get(side) or {}).get("picks", [])]
    return all(pick.get("player") for pick in picks) or playing_seconds > 0


def format_clock(seconds: float) -> str:
    """``754`` -> ``"12:34"``; ``3754`` -> ``"1:02:34"``."""
    total = max(0, int(seconds))
    hours, rest = divmod(total, 3600)
    minutes, secs = divmod(rest, 60)
    if hours:
        return f"{hours}:{minutes:02d}:{secs:02d}"
    return f"{minutes:02d}:{secs:02d}"


def _multikill_from_counts(previous: dict, current: dict) -> Optional[int]:
    """Multikill segons els comptadors de GRID (``{"2": dobles, "3": triples…}``).

    Retorna la multikill més alta que ha augmentat (1 si només hi ha kills soltes), o ``None``
    si el fotograma no porta comptadors (feed de LoL Esports: es calcula amb finestres de temps).
    """
    if "multikills" not in current:
        return None
    before = previous.get("multikills") or {}
    increased = [
        int(size) for size, count in (current.get("multikills") or {}).items() if int(count) > int(before.get(size, 0))
    ]
    return min(5, max(increased)) if increased else 1


def elemental_dragons(dragons: list[str]) -> list[str]:
    """Els dracs elementals d'un equip, per ordre (sense l'Elder)."""
    return [d for d in dragons if d != ELDER]


def soul_type(dragons: list[str]) -> Optional[str]:
    """Element de l'ànima que pot aconseguir (o ha aconseguit) l'equip, o ``None`` si encara no se sap.

    Al LoL, el tercer drac de la partida transforma el mapa i, a partir d'aquí, tots els dracs
    elementals són d'aquell element (el de l'ànima). El tercer drac d'un equip és, com a mínim,
    el tercer de la partida: amb 3 dracs, l'ànima és la del tercer, i amb 4, la del quart. Els
    dos primers dracs de la partida són d'elements diferents, de manera que si un element es
    repeteix és el de l'ànima: serveix quan l'ordre no és segur (diversos dracs en una lectura o
    inici tardà, vegeu :func:`grid.merge_dragons`).
    """
    elementals = elemental_dragons(dragons)
    if len(elementals) >= SOUL_DRAGONS:
        return elementals[SOUL_DRAGONS - 1]
    if len(elementals) < SOUL_POINT_DRAGONS:
        return None
    repeated = [d for d in elementals if elementals.count(d) > 1]
    return repeated[-1] if repeated else elementals[SOUL_POINT_DRAGONS - 1]


def _article(word: str) -> str:
    """«a» o «an» davant d'una paraula en anglès («an ocean dragon», «a cloud dragon»)."""
    return "an" if word[:1].lower() in "aeiou" else "a"


def _optional_int(value) -> Optional[int]:
    return None if value is None else int(value)


# --------------------------------------------------------------------------- models


@dataclass
class TeamStats:
    kills: int = 0
    gold: int = 0
    towers: int = 0
    inhibitors: int = 0
    barons: int = 0
    dragons: list[str] = field(default_factory=list)
    #: Larves del Buit i heralds (només GRID; ``None`` si la font no els dona).
    void_grubs: Optional[int] = None
    heralds: Optional[int] = None

    @classmethod
    def from_frame(cls, team_frame: dict) -> "TeamStats":
        participants = team_frame.get("participants", [])
        kills = team_frame.get("totalKills")
        if kills is None:
            kills = sum(p.get("kills", 0) for p in participants)
        return cls(
            kills=int(kills),
            gold=int(team_frame.get("totalGold", 0)),
            towers=int(team_frame.get("towers", 0)),
            inhibitors=int(team_frame.get("inhibitors", 0)),
            barons=int(team_frame.get("barons", 0)),
            dragons=list(team_frame.get("dragons", [])),
            void_grubs=_optional_int(team_frame.get("voidGrubs")),
            heralds=_optional_int(team_frame.get("heralds")),
        )

    def to_dict(self) -> dict:
        data = {
            "kills": self.kills,
            "gold": self.gold,
            "towers": self.towers,
            "inhibitors": self.inhibitors,
            "barons": self.barons,
            "dragons": len(self.dragons),
            "dragonTypes": list(self.dragons),
        }
        if self.void_grubs is not None:
            data["voidGrubs"] = self.void_grubs
        return data


@dataclass
class GameEvent:
    """Un esdeveniment del joc: es desa a Firestore i s'envia com a notificació push."""

    seq: int
    type: str
    text: str
    playing_seconds: int
    side: Optional[str]
    blue_team: str
    red_team: str
    stats: dict
    #: Estat de cada jugador en el moment de l'esdeveniment (vegeu :meth:`Game.update_players`).
    players: Optional[dict] = None
    #: Minimapa en el moment de l'esdeveniment (vegeu :meth:`Game.update_map`).
    map: Optional[dict] = None

    @property
    def playing_time(self) -> str:
        return format_clock(self.playing_seconds)

    @property
    def doc_id(self) -> str:
        # Identificador únic i ordenable. La versió anterior feia servir el temps de joc com a id
        # i dos esdeveniments en el mateix segon se sobreescrivien.
        return f"{self.seq:05d}"

    def to_firestore(self) -> dict:
        data = {
            "seq": self.seq,
            "type": self.type,
            "text": self.text,
            "playingTime": self.playing_time,
            "playingSeconds": self.playing_seconds,
            "side": self.side,
            "blueSideTeam": self.blue_team,
            "redSideTeam": self.red_team,
            "stats": self.stats,
        }
        if self.players:
            data["players"] = self.players
        if self.map:
            data["map"] = self.map
        return data

    def push_title(self) -> str:
        return f"{self.blue_team} vs {self.red_team} · {self.playing_time}"

    def push_body(self) -> str:
        if self.type == "draft":
            return self.text  # abans de començar: el marcador seria tot zeros
        blue, red = self.stats[BLUE], self.stats[RED]
        return (
            f"{self.text}\n"
            f"{self.blue_team} {blue['kills']} – {red['kills']} {self.red_team}  ·  "
            f"{blue['gold'] / 1000:.1f}k – {red['gold'] / 1000:.1f}k  ·  "
            f"T {blue['towers']}–{red['towers']}  ·  D {blue['dragons']}–{red['dragons']}"
        )


@dataclass
class Participant:
    participant_id: int
    summoner_name: str
    esports_player_id: str = ""
    champion_id: str = ""
    role: str = ""
    last_kill_at: Optional[datetime] = None
    multikill: int = 0
    killing_spree: int = 0

    @classmethod
    def from_metadata(cls, meta: dict) -> "Participant":
        return cls(
            participant_id=int(meta["participantId"]),
            summoner_name=meta.get("summonerName", f"Player {meta['participantId']}"),
            esports_player_id=str(meta.get("esportsPlayerId", "")),
            champion_id=meta.get("championId", ""),
            role=meta.get("role", ""),
        )

    @classmethod
    def from_dict(cls, data: dict) -> "Participant":
        last = data.get("lastKillAt")
        return cls(
            participant_id=int(data["participantId"]),
            summoner_name=data["summonerName"],
            esports_player_id=data.get("esportsPlayerId", ""),
            champion_id=data.get("championId", ""),
            role=data.get("role", ""),
            last_kill_at=parse_timestamp(last) if last else None,
            multikill=int(data.get("multikill", 0)),
            killing_spree=int(data.get("killingSpree", 0)),
        )

    def to_dict(self) -> dict:
        return {
            "participantId": self.participant_id,
            "summonerName": self.summoner_name,
            "esportsPlayerId": self.esports_player_id,
            "championId": self.champion_id,
            "role": self.role,
            "lastKillAt": self.last_kill_at.isoformat() if self.last_kill_at else None,
            "multikill": self.multikill,
            "killingSpree": self.killing_spree,
        }

    def register_counted_kills(self, count: int, multikill: int, at: datetime) -> None:
        """Com :meth:`register_kills`, però amb la multikill que ja indica la font (GRID)."""
        self.multikill = multikill
        self.last_kill_at = at
        self.killing_spree += count

    def register_kills(self, count: int, at: datetime) -> int:
        """Actualitza el comptador de multikill i retorna el valor resultant (1..5)."""
        window = PENTAKILL_WINDOW_S if self.multikill == 4 else MULTIKILL_WINDOW_S
        chained = (
            self.last_kill_at is not None
            and 0 < self.multikill < 5
            and (at - self.last_kill_at).total_seconds() <= window
        )
        self.multikill = min(5, self.multikill + count) if chained else min(5, count)
        self.last_kill_at = at
        self.killing_spree += count
        return self.multikill


@dataclass
class Team:
    esports_team_id: str
    name: str
    participants: dict[int, Participant]

    @classmethod
    def from_metadata(cls, meta: dict, codes: dict[str, str] | None = None) -> "Team":
        team_id = str(meta["esportsTeamId"])
        participants = {
            int(p["participantId"]): Participant.from_metadata(p) for p in meta.get("participantMetadata", [])
        }
        name = (codes or {}).get(team_id)
        if not name:
            # Els noms d'invocador del feed comencen pel codi de l'equip ("T1 Faker").
            first = next(iter(participants.values()), None)
            name = first.summoner_name.split()[0] if first else team_id
        return cls(team_id, name, participants)

    @classmethod
    def from_dict(cls, data: dict) -> "Team":
        participants = {int(k): Participant.from_dict(v) for k, v in data["participants"].items()}
        return cls(str(data["esportsTeamId"]), data["name"], participants)

    def to_dict(self) -> dict:
        return {
            "esportsTeamId": self.esports_team_id,
            "name": self.name,
            "participants": {str(k): v.to_dict() for k, v in self.participants.items()},
        }


# --------------------------------------------------------------------------- game


class Game:
    def __init__(
        self,
        match_id: str,
        game_id: str,
        game_number: int,
        teams: dict[str, Team],
        starting_time: datetime,
        last_frame: dict,
    ):
        self.match_id = match_id
        self.game_id = game_id
        self.game_number = game_number
        self.teams = teams
        self.starting_time = starting_time
        self.last_frame = last_frame
        self.paused_seconds = 0.0
        self.paused_since: Optional[datetime] = None
        self.playing_seconds = 0.0
        self.first_blood = False
        self.first_tower = False
        self.ended = False
        self.winner: Optional[str] = None
        self.winner_attempts = 0
        self.seq = 0
        self.pending: list[GameEvent] = []
        self.draft: Optional[dict] = None
        self.draft_notified = False
        #: Estadístiques de cada jugador (només GRID), per posició: ``{"blue": [...], "red": [...]}``.
        self.players: Optional[dict] = None
        #: Posició de cada jugador (id de GRID → ``top``/``jungle``/``mid``/``bot``/``support``):
        #: la coneguda d'altres partides i la que es dedueix dels objectes d'aquesta.
        self.player_roles: dict[str, str] = {}
        #: Posicions apreses en aquesta execució que encara no s'han desat a ``Players``.
        self.new_roles: dict[str, dict] = {}
        #: Or de cada equip un cop per minut de joc, per al gràfic d'or:
        #: ``[{"seconds": 60, "blue": 2650, "red": 2600}, ...]`` (vegeu :meth:`_record_gold`).
        self.gold_timeline: list[dict] = []
        #: Plaques de les torres exteriors que ha tirat cada equip (``{"blue": 3, "red": 1}``).
        #: Buit si no se sap: la font no les dona o el joc s'ha vist per primer cop després del minut 14.
        self.plates: dict[str, int] = {}
        #: Fins a quin temps de joc (segons) té cada equip el buff del baró o de l'Elder:
        #: ``{"blue": {"baron": 1620}}``. Vegeu :meth:`_start_buff` i :meth:`current_stats`.
        self.buffs: dict[str, dict[str, int]] = {}
        #: Minimapa de l'última lectura (només GRID): ``{"bounds": {...}, "structures": [...],
        #: "monsters": [...], "players": [...]}``. Vegeu :func:`grid.map_from_game`.
        self.map: Optional[dict] = None
        #: *Topics* de FCM als quals s'envien els avisos del joc: el del partit i, si se saben,
        #: els dels dos equips i el de la competició (vegeu :func:`messaging.match_topics`).
        #: Buit en els jocs desats abans que existissin: aleshores només el del partit.
        self.topics: list[str] = []

    # ------------------------------------------------------------------ creació / persistència

    @classmethod
    def start(
        cls,
        match_id: str,
        game_id: str,
        window: dict,
        game_number: int,
        team_codes: dict[str, str] | None = None,
        player_roles: dict[str, str] | None = None,
    ) -> "Game":
        """Crea el joc a partir de la primera finestra de ``livestats`` i genera l'avís d'inici.

        ``game_number`` és 0 per a partits al millor d'1 (no es mostra "game 1"). ``player_roles``
        són les posicions conegudes dels jugadors (per ordenar el draft des del primer moment).
        """
        metadata = window["gameMetadata"]
        first_frame = window["frames"][0]
        teams = {
            BLUE: Team.from_metadata(metadata["blueTeamMetadata"], team_codes),
            RED: Team.from_metadata(metadata["redTeamMetadata"], team_codes),
        }
        game = cls(match_id, game_id, game_number, teams, parse_timestamp(first_frame["rfc460Timestamp"]), first_frame)
        game.player_roles = dict(player_roles or {})
        game._set_draft(window.get("draft"))
        game.update_players(window.get("players"))
        game.update_map(window.get("map"))
        number = f"game {game_number} " if game_number > 0 else ""
        title = f"{teams[BLUE].name} vs {teams[RED].name} {number}"

        game._catch_up(first_frame)
        game._update_plates()
        game._record_gold()
        missed = game.drain_events()
        game.seq = 0
        game._announce_draft()  # el draft va abans que la partida
        if len(missed) > CATCH_UP_MAX_EVENTS:
            game._emit("game_start", f"{title}is already in progress ({format_clock(game.playing_seconds)}).")
            return game
        playing = game.playing_seconds
        game.playing_seconds = 0
        game._emit("game_start", f"{title}has just started!")
        game.playing_seconds = playing
        for event in missed:
            game.seq += 1
            event.seq = game.seq
            game.pending.append(event)
        return game

    @classmethod
    def from_dict(cls, data: dict) -> "Game":
        game = cls(
            match_id=data["esportsMatchId"],
            game_id=data["esportsGameId"],
            game_number=int(data["gameNumber"]),
            teams={side: Team.from_dict(data["teams"][side]) for side in SIDES},
            starting_time=parse_timestamp(data["startingTime"]),
            last_frame=data["lastFrame"],
        )
        game.paused_seconds = float(data.get("pausedSeconds", 0))
        game.paused_since = parse_timestamp(data["pausedSince"]) if data.get("pausedSince") else None
        game.playing_seconds = float(data.get("playingSeconds", 0))
        game.first_blood = bool(data.get("firstBlood"))
        game.first_tower = bool(data.get("firstTower"))
        game.ended = bool(data.get("ended"))
        game.winner = data.get("winner")
        game.winner_attempts = int(data.get("winnerAttempts", 0))
        game.seq = int(data.get("seq", 0))
        game.draft = data.get("draft")
        game.draft_notified = bool(data.get("draftNotified"))
        game.players = data.get("players")
        game.player_roles = dict(data.get("playerRoles") or {})
        game.gold_timeline = list(data.get("goldTimeline") or [])
        game.plates = {side: int(n) for side, n in (data.get("plates") or {}).items()}
        game.buffs = {side: {k: int(v) for k, v in (b or {}).items()} for side, b in (data.get("buffs") or {}).items()}
        game.map = data.get("map")
        game.topics = list(data.get("topics") or [])
        return game

    def to_dict(self) -> dict:
        return {
            "esportsMatchId": self.match_id,
            "esportsGameId": self.game_id,
            "gameNumber": self.game_number,
            "teams": {side: team.to_dict() for side, team in self.teams.items()},
            "startingTime": format_timestamp(self.starting_time),
            "lastFrame": self.last_frame,
            "pausedSeconds": self.paused_seconds,
            "pausedSince": self.paused_since.isoformat() if self.paused_since else None,
            "playingSeconds": self.playing_seconds,
            "firstBlood": self.first_blood,
            "firstTower": self.first_tower,
            "ended": self.ended,
            "winner": self.winner,
            "winnerAttempts": self.winner_attempts,
            "seq": self.seq,
            "draft": self.draft,
            "draftNotified": self.draft_notified,
            "players": self.players,
            "playerRoles": self.player_roles,
            "goldTimeline": self.gold_timeline,
            "plates": self.plates,
            "buffs": self.buffs,
            "map": self.map,
            "topics": self.topics,
        }

    @property
    def is_paused(self) -> bool:
        return self.paused_since is not None

    def team_ids(self) -> dict[str, str]:
        return {side: team.esports_team_id for side, team in self.teams.items()}

    def firsts(self) -> dict[str, str]:
        """Costat que ha fet cada «primer» de la partida: ``{"firstBlood": "red", "firstTower": "blue"…}``.

        Surt dels ``firsts`` de cada equip a l'últim fotograma (només GRID, vegeu
        :func:`grid.team_firsts`). Serveix per a les estadístiques del torneig (``competitions.py``).
        """
        result: dict[str, str] = {}
        for side in SIDES:
            for key in (self.last_frame.get(f"{side}Team") or {}).get("firsts") or []:
                result.setdefault(key, side)
        return result

    def side_of(self, team_id: str) -> Optional[str]:
        for side, team in self.teams.items():
            if team.esports_team_id == team_id:
                return side
        return None

    # ------------------------------------------------------------------ draft

    def update_draft(self, draft: dict | None, clock_seconds: float | None = None) -> None:
        """Desa el draft més recent (es va omplint) i l'anuncia un sol cop, quan és complet.

        ``clock_seconds`` és el temps de joc de la mateixa lectura: es crida abans de
        :meth:`update` perquè el draft surti abans que els esdeveniments d'aquella lectura.
        """
        if not draft:
            return
        self._set_draft(draft)
        self._announce_draft(clock_seconds)

    def _set_draft(self, draft: dict | None) -> None:
        """Desa el draft amb els picks de cada equip ordenats per posició (top → suport).

        Les posicions que es dedueixen dels objectes s'aprenen (``player_roles``) i es marquen
        per desar-les a ``Players`` (``new_roles``), perquè serveixin per a les partides següents.
        """
        if not draft:
            return
        draft = {**draft}
        for side in SIDES:
            team = {**(draft.get(side) or {})}
            picks = team.get("picks") or []
            from_items = [pick for pick in picks if pick.get("itemRole") in ROLES]
            for pick in from_items:
                self._learn_role(pick, pick["itemRole"])
            team["picks"] = order_picks(picks, self.player_roles)
            if len(from_items) >= len(ROLES) - 1:
                # Amb 4 posicions tretes dels objectes, la cinquena (l'ADC) és segura: també s'aprèn.
                for pick in team["picks"]:
                    if pick.get("role"):
                        self._learn_role(pick, pick["role"])
            draft[side] = team
        self.draft = draft

    def _learn_role(self, pick: dict, role: str) -> None:
        player_id = pick.get("playerId")
        if player_id and self.player_roles.get(player_id) != role:
            self.player_roles[player_id] = role
            self.new_roles[player_id] = {"name": pick.get("player") or "", "role": role}

    def _announce_draft(self, clock_seconds: float | None = None) -> None:
        playing = max(self.playing_seconds, float(clock_seconds or 0))
        if self.draft_notified or not draft_ready(self.draft, playing):
            return
        self.draft_notified = True
        playing = self.playing_seconds
        self.playing_seconds = 0  # el draft és d'abans de començar
        self._emit("draft", self.draft_text())
        self.playing_seconds = playing
        self.pending[-1].stats = {side: TeamStats().to_dict() for side in SIDES}

    def draft_text(self) -> str:
        """``Draft complete! (patch 16.20)`` + els picks de cada equip per posició (campió i jugador) + els bans."""
        draft = self.draft or {}
        patch = draft.get("patch")
        lines = [f"Draft complete! (patch {patch})" if patch else "Draft complete!"]
        for side in SIDES:
            picks = (draft.get(side) or {}).get("picks", [])
            text = ", ".join(f"{p['champion']} ({p['player']})" if p.get("player") else p["champion"] for p in picks)
            lines.append(f"{self.teams[side].name}: {text}")
        def ban_names(side: str) -> str:
            bans = (draft.get(side) or {}).get("bans", [])
            names = [b.get("champion", "") if isinstance(b, dict) else b for b in bans]
            return ", ".join(name for name in names if name) or "-"

        bans = " · ".join(f"{self.teams[side].name} {ban_names(side)}" for side in SIDES)
        lines.append(f"Bans: {bans}")
        return "\n".join(lines)

    # ------------------------------------------------------------------ jugadors

    def update_players(self, players: dict | None) -> None:
        """Desa l'estat més recent de cada jugador, ordenat per posició (top → suport).

        La posició és la mateixa que al draft: la dels objectes d'aquesta partida, la que es
        coneixia del jugador o, si no, per eliminació (vegeu :func:`positions.order_picks`).
        Es crida abans de :meth:`update` perquè els esdeveniments d'una lectura portin els
        jugadors d'aquella mateixa lectura.
        """
        if not players:
            return
        known = dict(self.player_roles)
        for side in SIDES:
            for pick in (self.draft or {}).get(side, {}).get("picks") or []:
                if pick.get("playerId") and pick.get("role"):
                    known[pick["playerId"]] = pick["role"]
        self.players = {side: order_picks(list(players.get(side) or []), known) for side in SIDES}

    def update_map(self, game_map: dict | None) -> None:
        """Desa el minimapa més recent (posicions d'estructures, monstres i jugadors).

        Com :meth:`update_players`, es crida abans de :meth:`update` perquè les notificacions
        d'una lectura portin el mapa d'aquella lectura. Una lectura sense posicions no esborra
        l'últim mapa conegut.
        """
        if game_map:
            self.map = game_map

    # ------------------------------------------------------------------ actualització

    def update(self, frame: dict) -> None:
        """Processa una instantània nova i acumula els esdeveniments a ``self.pending``."""
        if self.ended or frame == self.last_frame:
            return
        state = frame.get("gameState")
        now = parse_timestamp(frame["rfc460Timestamp"])
        clock = frame.get("clockSeconds")  # GRID dona el temps de joc; livestats no
        last = self.last_frame.get("rfc460Timestamp")
        if last and now <= parse_timestamp(last):
            # Les finestres del feed es poden solapar: un fotograma antic donaria diferències falses.
            return

        if state == "paused":
            if not self.is_paused:
                self.paused_since = now
                self._update_clock(now, clock)
                self.last_frame = frame
                self._emit("pause", "The game has been paused!")
            else:
                self.last_frame = frame
            return

        if self.is_paused:
            pause_length = now - self.paused_since
            self.paused_seconds += pause_length.total_seconds()
            self.paused_since = None
            self._update_clock(now, clock)
            self._emit("unpause", f"The game has been unpaused!\nTime paused: {format_clock(pause_length.total_seconds())}")

        previous = self.last_frame
        self.last_frame = frame
        self._update_clock(now, clock)

        if state in ("in_game", "finished") and previous.get("blueTeam") and frame.get("blueTeam"):
            for side in SIDES:
                key = f"{side}Team"
                self._team_events(side, TeamStats.from_frame(previous[key]), TeamStats.from_frame(frame[key]))
            for side in SIDES:
                key = f"{side}Team"
                self._participant_events(side, previous[key]["participants"], frame[key]["participants"], now)

        if state == "finished":
            self.ended = True
        self._end_baron_buffs()
        self._update_plates()
        self._record_gold(force=self.ended)

    def _update_clock(self, now: datetime, clock: float | None = None) -> None:
        if clock is not None:
            self.playing_seconds = max(0.0, float(clock))
            return
        self.playing_seconds = max(0.0, (now - self.starting_time).total_seconds() - self.paused_seconds)

    def _team_events(self, side: str, before: TeamStats, after: TeamStats, catch_up: bool = False) -> None:
        """Esdeveniments d'equip entre dos fotogrames.

        ``catch_up`` (inici tardà, :meth:`_catch_up`): els objectius poden ser de fa estona, de
        manera que el baró i l'Elder no activen el buff al resum.
        """
        name = self.teams[side].name
        new_grubs = (after.void_grubs or 0) - (before.void_grubs or 0)
        if new_grubs > 0:
            total = after.void_grubs or 0
            text = f"{name} killed a Voidgrub." if new_grubs == 1 else f"{name} killed {new_grubs} Voidgrubs."
            if total > new_grubs:
                text = f"{text[:-1]} ({total} in total)."
            self._emit("voidgrubs", text, side)
        for _ in range(max(0, (after.heralds or 0) - (before.heralds or 0))):
            self._emit("herald", f"{name} killed the Rift Herald!", side)
        for _ in range(max(0, after.towers - before.towers)):
            if not self.first_tower:
                self.first_tower = True
                self._emit("first_tower", f"{name} destroyed the first tower!", side)
            else:
                self._emit("tower", f"{name} destroyed a tower.", side)
        for _ in range(max(0, after.inhibitors - before.inhibitors)):
            self._emit("inhibitor", f"{name} destroyed an inhibitor!", side)
        for _ in range(max(0, after.barons - before.barons)):
            if not catch_up:
                self._start_buff(side, "baron")
            self._emit("baron", f"{name} killed Baron Nashor!", side)
        total_elementals = len(elemental_dragons(after.dragons))
        for index in range(len(before.dragons), len(after.dragons)):
            dragon = after.dragons[index]
            if dragon == ELDER:
                if not catch_up:
                    self._start_buff(side, "elder")
                self._emit("elder", f"{name} killed the Elder Dragon!", side)
                continue
            self._emit("dragon", f"{name} killed {_article(dragon)} {dragon} dragon.", side)
            so_far = after.dragons[: index + 1]
            elementals = len(elemental_dragons(so_far))
            # Punt d'ànima: el tercer drac elemental. Si el quart arriba a la mateixa lectura,
            # només s'anuncia l'ànima.
            if elementals == SOUL_POINT_DRAGONS and total_elementals == SOUL_POINT_DRAGONS:
                self._emit("soul_point", f"{name} reached soul point ({soul_type(after.dragons)} soul).", side)
            elif elementals == SOUL_DRAGONS:
                self._emit("soul", f"{name} got the {soul_type(so_far)} soul!", side)

    def _participant_events(self, side: str, before: list[dict], after: list[dict], now: datetime) -> None:
        previous_by_id = {int(p["participantId"]): p for p in before}
        for current in after:
            pid = int(current["participantId"])
            prev = previous_by_id.get(pid)
            participant = self.teams[side].participants.get(pid)
            if prev is None or participant is None:
                continue
            new_kills = int(current.get("kills", 0)) - int(prev.get("kills", 0))
            new_deaths = int(current.get("deaths", 0)) - int(prev.get("deaths", 0))

            if new_kills > 0:
                lines = []
                event_type = "kill"
                if not self.first_blood:
                    self.first_blood = True
                    event_type = "first_blood"
                    lines.append(f"{participant.summoner_name} got the first blood!")
                multikill = _multikill_from_counts(prev, current)
                if multikill is None:
                    multikill = participant.register_kills(new_kills, now)
                else:
                    participant.register_counted_kills(new_kills, multikill, now)
                if multikill > 1:
                    event_type = "multikill"
                lines.append(f"{participant.summoner_name} got a {MULTIKILL_NAMES[multikill]}.")
                spree = participant.killing_spree
                if spree >= 3:
                    lines.append(f"{participant.summoner_name} {SPREE_MESSAGES.get(spree, LEGENDARY)}")
                self._emit(event_type, "\n".join(lines), side)

            if new_deaths > 0:
                participant.killing_spree = 0
                participant.multikill = 0

    # ------------------------------------------------------------------ objectius secundaris

    def _start_buff(self, side: str, kind: str) -> None:
        """El buff del baró o de l'Elder comença ara (abans d'emetre la notificació, que ja el porta).

        GRID no diu quan s'acaba (es perd en morir): es compta la durada sencera del buff.
        """
        self.buffs.setdefault(side, {})[kind] = int(self.playing_seconds) + BUFF_DURATIONS_S[kind]

    def baron_power_play(self, side: str) -> Optional[int]:
        """Or que ha generat fins ara el baró actual de l'equip (``baronPowerPlays`` de GRID), o ``None``.

        És el valor del baró número ``barons`` del fotograma: mentre dura el buff no se'n pot fer
        un altre (reapareix al cap de 6 minuts). ``None`` si la font no el dona (LoL Esports) o si
        GRID encara no té l'entrada d'aquest baró.
        """
        team = self.last_frame.get(f"{side}Team") or {}
        values = team.get("baronPowerPlays")
        barons = int(team.get("barons", 0))
        if not values or barons <= 0 or barons > len(values):
            return None
        return int(values[barons - 1])

    def _end_baron_buffs(self) -> None:
        """Avisa del valor final del baró quan se n'acaba el buff (o la partida) i el treu de ``buffs``.

        GRID no diu quan es perd el buff per morts: s'avisa quan acaba la durada sencera, quan el
        valor ja és definitiu. Si el buff encara corria en acabar la partida, s'avisa abans del final.
        """
        for side in SIDES:
            until = (self.buffs.get(side) or {}).get("baron")
            if until is None or (until > self.playing_seconds and not self.ended):
                continue
            del self.buffs[side]["baron"]
            value = self.baron_power_play(side)
            if not value or self.playing_seconds - until > POWER_PLAY_GRACE_S:
                continue
            name = self.teams[side].name
            self._emit("baron_power_play", f"{name}'s Baron power play: {value:+,} gold.", side)

    def active_buffs(self, side: str) -> dict[str, int]:
        """Buffs actius d'un equip: tipus → temps de joc en què s'acaba."""
        return {kind: until for kind, until in (self.buffs.get(side) or {}).items() if until > self.playing_seconds}

    def _update_plates(self) -> None:
        """Plaques de cada equip: els comptadors de les torres exteriors fins al minut 14.

        Després del minut 14 ja no hi ha plaques i GRID continua comptant trams de vida de les
        torres: el valor es queda congelat. Si el joc es veu per primera vegada més tard, no se sap.
        """
        frame = self.last_frame
        teams = [frame.get(f"{side}Team") or {} for side in SIDES]
        if any("turretPlates" not in team for team in teams) or self.playing_seconds > PLATES_END_S:
            return
        self.plates = {side: int(team["turretPlates"]) for side, team in zip(SIDES, teams)}

    # ------------------------------------------------------------------ gràfic d'or

    def _record_gold(self, force: bool = False) -> None:
        """Afegeix un punt al gràfic d'or si ha començat un minut de joc nou des de l'últim.

        Amb 4 lectures per minut (GRID) o un fotograma cada 10 s (LoL Esports), n'hi ha prou amb
        un punt per minut: el document del joc creix poc (uns 40 punts en una partida de 40
        minuts) i l'app hi afegeix l'or actual com a últim punt. ``force`` desa el punt encara
        que no hagi passat el minut (al final de la partida, perquè el gràfic arribi fins al nexe).
        Durant el draft i les pauses no es desa res: no hi ha or o el rellotge està aturat.
        """
        frame = self.last_frame
        if frame.get("gameState") not in ("in_game", "finished"):
            return
        if not frame.get("blueTeam") or not frame.get("redTeam"):
            return
        seconds = int(self.playing_seconds)
        point = {
            "seconds": seconds,
            "blue": int(frame["blueTeam"].get("totalGold", 0)),
            "red": int(frame["redTeam"].get("totalGold", 0)),
        }
        last = self.gold_timeline[-1] if self.gold_timeline else None
        if last is None or seconds // GOLD_INTERVAL_S > int(last["seconds"]) // GOLD_INTERVAL_S:
            self.gold_timeline.append(point)
        elif force and seconds >= int(last["seconds"]) and point != last:
            if seconds == int(last["seconds"]):
                self.gold_timeline[-1] = point
            else:
                self.gold_timeline.append(point)

    # ------------------------------------------------------------------ inici tardà

    def _catch_up(self, frame: dict) -> None:
        """Esdeveniments que ja havien passat quan es veu el joc per primera vegada.

        Si ``GameIsLive`` troba el joc quan ja fa estona que ha començat (p. ex. una Lambda
        endarrerida), el primer fotograma ja porta kills, torres o dracs. Es comparen amb un
        joc a zero perquè no es perdin. Com que no se sap l'ordre en què han passat:

        * les kills s'anuncien totals per jugador ("got 3 kills"), sense ratxes;
        * la primera sang només s'atribueix si el fotograma diu qui l'ha feta (``firstKill``, GRID);
        * les multikills només surten si la font les compta (GRID).
        """
        if not frame.get("blueTeam") or not frame.get("redTeam"):
            return
        self._update_clock(parse_timestamp(frame["rfc460Timestamp"]), frame.get("clockSeconds"))
        towers = sum(int(frame[f"{side}Team"].get("towers", 0)) for side in SIDES)
        first_tower_side = next((side for side in SIDES if frame[f"{side}Team"].get("firstTower")), None)
        if towers and first_tower_side is None:
            self.first_tower = True  # no se sap qui l'ha feta: cap torre no s'anuncia com la primera
        for side in sorted(SIDES, key=lambda side: side != first_tower_side):
            self._team_events(side, TeamStats(), TeamStats.from_frame(frame[f"{side}Team"]), catch_up=True)

        participants = [(side, p) for side in SIDES for p in frame[f"{side}Team"].get("participants", [])]
        kills = sum(int(p.get("kills", 0)) for _, p in participants)
        first = next((int(p["participantId"]) for _, p in participants if p.get("firstKill")), None)
        # Primer qui va fer la primera sang, perquè el missatge surti abans.
        participants.sort(key=lambda sp: int(sp[1]["participantId"]) != first)
        for side, current in participants:
            participant = self.teams[side].participants.get(int(current["participantId"]))
            count = int(current.get("kills", 0))
            if participant is None:
                continue
            participant.killing_spree = count if int(current.get("deaths", 0)) == 0 else 0
            if count <= 0:
                continue
            name = participant.summoner_name
            lines, event_type = [], "kill"
            if participant.participant_id == first and not self.first_blood:
                self.first_blood = True
                event_type = "first_blood"
                lines.append(f"{name} got the first blood!")
            lines.append(f"{name} got a kill." if count == 1 else f"{name} got {count} kills.")
            best = max((int(k) for k, n in (current.get("multikills") or {}).items() if int(n) > 0), default=1)
            if best > 1:
                event_type = "multikill" if event_type == "kill" else event_type
                lines.append(f"{name} got a {MULTIKILL_NAMES[min(best, 5)]}.")
            self._emit(event_type, "\n".join(lines), side)
        if kills:
            self.first_blood = True  # les kills següents ja no poden ser la primera sang

        if frame.get("gameState") == "paused":
            self.paused_since = parse_timestamp(frame["rfc460Timestamp"])
            self._emit("pause", "The game has been paused!")
        elif frame.get("gameState") == "finished":
            self.ended = True

    # ------------------------------------------------------------------ final

    def finish(self, winner_team_id: str) -> None:
        self.ended = True
        self._end_baron_buffs()  # el valor del baró va abans del final
        self.winner = winner_team_id
        side = self.side_of(winner_team_id)
        name = self.teams[side].name if side else winner_team_id
        self._emit("game_end", f"{name} wins the game!", side)

    def guess_winner(self) -> Optional[str]:
        """Últim recurs si l'API no diu qui ha guanyat: l'equip amb més inhibidors, torres i kills."""
        frame = self.last_frame
        if not frame.get("blueTeam") or not frame.get("redTeam"):
            return None
        score = {}
        for side in SIDES:
            stats = TeamStats.from_frame(frame[f"{side}Team"])
            score[side] = (stats.inhibitors, stats.towers, stats.kills, stats.gold)
        if score[BLUE] == score[RED]:
            return None
        best = BLUE if score[BLUE] > score[RED] else RED
        return self.teams[best].esports_team_id

    # ------------------------------------------------------------------ esdeveniments

    def current_stats(self) -> dict:
        stats = {}
        for side in SIDES:
            team_frame = self.last_frame.get(f"{side}Team")
            stats[side] = (TeamStats.from_frame(team_frame) if team_frame else TeamStats()).to_dict()
            if side in self.plates:
                stats[side]["plates"] = self.plates[side]
            for kind, until in self.active_buffs(side).items():
                stats[side][f"{kind}BuffUntil"] = until
                if kind == "baron" and (value := self.baron_power_play(side)) is not None:
                    stats[side]["baronPowerPlay"] = value
        return stats

    def _emit(self, event_type: str, text: str, side: Optional[str] = None) -> None:
        self.seq += 1
        event = GameEvent(
            seq=self.seq,
            type=event_type,
            text=text,
            playing_seconds=int(self.playing_seconds),
            side=side,
            blue_team=self.teams[BLUE].name,
            red_team=self.teams[RED].name,
            stats=self.current_stats(),
            players=None if event_type in NO_PLAYERS_EVENTS else self.players,
            map=None if event_type in NO_PLAYERS_EVENTS else self.map,
        )
        log.info("[%s] %s %s", self.game_id, event.playing_time, text.replace("\n", " | "))
        self.pending.append(event)

    def drain_events(self) -> list[GameEvent]:
        events, self.pending = self.pending, []
        return events

