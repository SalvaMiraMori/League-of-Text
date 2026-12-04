"""Posició (top, jungla, mid, ADC, suport) de cada jugador, per ordenar el draft.

GRID no la dona (``players[].roles`` arriba buit), de manera que es dedueix:

1. **Dels objectes del jugador en aquesta partida.** Cada posició té la seva recompensa de missió
   («Top Lane Quest Reward», «Jungle Quest Reward», «Mid Lane Quest Reward», «Support Quest
   Reward»); el suport porta a més l'objecte de suport (World Atlas → … → Celestial Opposition,
   Dream Maker…) i el jungla la mascota (Gustwalker Hatchling…). Les recompenses arriben cap a la
   meitat de la partida; l'objecte de suport i la mascota, des del minut 0.
2. **De la posició coneguda del jugador** (``Players/{id}`` a Firestore), apresa d'altres
   partides. Serveix per ordenar el draft abans que el joc comenci.
3. **Per eliminació:** si només queda una posició lliure, és la del jugador que falta (l'ADC no
   té recompensa de missió pròpia als objectes).

Els picks que no es poden situar ocupen les posicions que queden lliures, per ordre de pick, i
porten ``role`` buit.
"""
from __future__ import annotations

import re
from typing import Iterable

TOP, JUNGLE, MID, BOT, SUPPORT = "top", "jungle", "mid", "bot", "support"
ROLES = (TOP, JUNGLE, MID, BOT, SUPPORT)

_QUEST = re.compile(r"\b(top|jungle|mid|bot|support)( lane)? quest reward\b", re.IGNORECASE)
SUPPORT_ITEMS = {
    "world atlas", "runic compass", "bounty of worlds", "celestial opposition", "solstice sleigh",
    "bloodsong", "dream maker", "zaz'zak's realmspike",
}
JUNGLE_ITEMS = {"gustwalker hatchling", "mosstomper seedling", "scorchclaw pup"}


def is_quest_reward(name: str) -> bool:
    """Recompensa de missió de posició (no és un objecte de l'inventari, sinó una millora)."""
    return bool(_QUEST.search(name or ""))


def role_from_items(items: Iterable[str]) -> str:
    """Posició segons els objectes (noms en anglès de GRID), o ``""`` si no se'n pot saber."""
    for name in items:
        match = _QUEST.search(name or "")
        if match:
            return match.group(1).lower()
    names = {(name or "").strip().lower() for name in items}
    if names & SUPPORT_ITEMS:
        return SUPPORT
    if names & JUNGLE_ITEMS:
        return JUNGLE
    return ""


def order_picks(picks: list[dict], known: dict[str, str] | None = None) -> list[dict]:
    """Picks d'un equip ordenats per posició (top, jungla, mid, ADC, suport), amb ``role``.

    Cada pick porta ``playerId`` i, si s'ha pogut deduir dels objectes, ``itemRole``. ``known``
    són les posicions conegudes de cada jugador (id de GRID → posició).
    """
    known = known or {}
    assigned: dict[str, int] = {}  # posició -> índex del pick
    # Primer els objectes d'aquesta partida (el més fiable), després el que ja se sabia.
    for source in ("item", "known"):
        for index, pick in enumerate(picks):
            if index in assigned.values():
                continue
            role = pick.get("itemRole") if source == "item" else known.get(pick.get("playerId") or "")
            if role in ROLES and role not in assigned:
                assigned[role] = index
    free_roles = [role for role in ROLES if role not in assigned]
    free_picks = [index for index in range(len(picks)) if index not in assigned.values()]
    if len(free_roles) == 1 and len(free_picks) == 1 and len(picks) == len(ROLES):
        assigned[free_roles[0]] = free_picks[0]
        free_roles, free_picks = [], []

    slots: list[dict | None] = [None] * max(len(ROLES), len(picks))
    for role, index in assigned.items():
        slots[ROLES.index(role)] = {**picks[index], "role": role}
    # Els que no se sap on van: a les posicions lliures, per ordre de pick.
    empty = iter(i for i, slot in enumerate(slots) if slot is None)
    for index in free_picks:
        slots[next(empty)] = {**picks[index], "role": ""}
    result = [slot for slot in slots if slot is not None]
    for pick in result:
        pick.pop("itemRole", None)
    return result
