"""Logotips de les lligues i competicions (LCK, LEC, Worlds…).

GRID dona un ``logoUrl`` a cada torneig, però sovint ve buit (sobretot als tornejos de les fases,
«Worlds - 2026 (Swiss: Swiss)», que són els dels partits). Quan no n'hi ha, es fa servir el logotip
oficial de l'API de LoL Esports (``getLeagues``), que en té un per a cada lliga.

* :func:`logo_for` tria el logotip: el de GRID si n'hi ha i, si no, el de ``getLeagues``.
* ``getLeagues`` es demana com a molt un cop cada ``CACHE_S`` segons per contenidor de Lambda.
  Si falla, o si no hi ha ``LOLESPORTS_API_KEY``, no hi ha logotip de reserva (l'app mostra les
  inicials, com abans) i no es torna a provar fins al cap de ``RETRY_S`` segons.
"""
from __future__ import annotations

import logging
import os
import re
import time

log = logging.getLogger(__name__)

#: Cada quant es tornen a demanar els logotips a ``getLeagues`` (s).
CACHE_S = 6 * 3600
#: Si ``getLeagues`` falla, quant s'espera a tornar-ho a provar (s).
RETRY_S = 10 * 60

_cache: tuple[float, dict[str, str]] | None = None


def normalize(value: str) -> str:
    """Clau per comparar noms i slugs: «First Stand», «first-stand» i «first_stand» → ``first_stand``."""
    return re.sub(r"[^a-z0-9]+", "_", (value or "").lower()).strip("_")


def https(url: str) -> str:
    return (url or "").replace("http://", "https://")


def logos_from_leagues(leagues: list[dict]) -> dict[str, str]:
    """``getLeagues`` → ``{clau: url}``, amb el slug i el nom de cada lliga com a claus."""
    found: dict[str, str] = {}
    for league in leagues or []:
        image = https(league.get("image") or "")
        if not image:
            continue
        for key in (league.get("slug"), league.get("name")):
            if key and normalize(key) not in found:
                found[normalize(key)] = image
    return found


def official_logos(now: float | None = None) -> dict[str, str]:
    """Logotips de ``getLeagues`` (amb memòria cau). Buit si no es poden obtenir."""
    global _cache
    now = time.time() if now is None else now
    if _cache is not None and now < _cache[0]:
        return _cache[1]
    if not os.environ.get("LOLESPORTS_API_KEY"):
        logos: dict[str, str] = {}
        expires = now + CACHE_S
    else:
        from . import lolesports

        try:
            logos = logos_from_leagues(lolesports.get_leagues())
            expires = now + CACHE_S
        except Exception as error:  # noqa: BLE001 - sense logotip, l'app mostra les inicials
            log.warning("No s'han pogut llegir els logotips de les lligues: %s", error)
            logos, expires = {}, now + RETRY_S
    _cache = (expires, logos)
    return logos


def logo_for(league: str, *grid_logos: str) -> str:
    """Logotip de la lliga ``league`` (nom o slug): el primer de ``grid_logos`` que no sigui buit
    o, si no n'hi ha cap, el de ``getLeagues``. Cadena buida si no se'n coneix cap."""
    for url in grid_logos:
        if url:
            return https(url)
    return official_logos().get(normalize(league), "") if league else ""


def clear_cache() -> None:
    global _cache
    _cache = None
