"""Regió de cada equip (pestanya Equips de l'app, punt 12 del full de ruta).

GRID (Open Access) no diu de quina regió és un equip. Es dedueix així, per ordre:

1. **De les lligues regionals que juga:** si l'equip té algun partit d'una lliga regional (LCK,
   LPL, LEC…), la regió és la de la lliga del partit més recent. Quan Open Access afegeixi les
   lligues, les regions sortiran soles.
2. **D'una taula fixa** (:data:`TEAM_REGIONS`) amb els equips que ja han sortit a GRID (Worlds
   2026), per id de GRID i, si no, pel codi.
3. Si no, ``other`` («Altres regions» a l'app).

Els torneigs internacionals (Worlds, MSI, First Stand) no diuen la regió.
"""
from __future__ import annotations

import re
from typing import Iterable, Optional

#: Regions, en l'ordre en què surten a l'app.
REGIONS: tuple[tuple[str, str], ...] = (
    ("lck", "LCK"),
    ("lpl", "LPL"),
    ("lec", "LEC"),
    ("lcs", "LCS"),
    ("lcp", "LCP"),
    ("cblol", "CBLOL"),
)
OTHER = {"id": "other", "name": ""}
REGION_ORDER = {region_id: index for index, (region_id, _) in enumerate(REGIONS)}
_NAMES = dict(REGIONS)

#: Nom (o començament del nom) de la lliga regional → regió. Les lligues que s'han fusionat
#: (LTA, PCS, VCS, LJL) van a la regió on juguen ara.
LEAGUE_REGIONS: tuple[tuple[str, str], ...] = (
    ("LCK", "lck"),
    ("LPL", "lpl"),
    ("LEC", "lec"),
    ("LCS", "lcs"),
    ("LTA North", "lcs"),
    ("LTA South", "cblol"),
    ("CBLOL", "cblol"),
    ("LCP", "lcp"),
    ("PCS", "lcp"),
    ("VCS", "lcp"),
    ("LJL", "lcp"),
)

#: Equips coneguts (Worlds 2026), per id de GRID. Es pot ampliar quan n'arribin de nous.
TEAM_REGIONS: dict[str, str] = {
    # LCK
    "47558": "lck",  # GEN · Gen.G Esports
    "406": "lck",    # HLE · Hanwha Life Esports
    "47494": "lck",  # T1
    "48179": "lck",  # DK · Dplus KIA
    # LPL
    "356": "lpl",    # BLG · Bilibili Gaming
    "20483": "lpl",  # AL · Anyone's Legend
    "375": "lpl",    # TES · Top Esports
    "47472": "lpl",  # IG · Invictus Gaming
    # LEC
    "47380": "lec",  # G2 · G2 Esports
    "47619": "lec",  # MKOI · Movistar KOI
    "53165": "lec",  # KC · Karmine Corp
    # LCS
    "47351": "lcs",  # C9 · Cloud9 Kia
    "47363": "lcs",  # TLAW · Team Liquid Alienware
    "54198": "lcs",  # LYON
    # LCP
    "3946": "lcp",   # CFO · CTBC Flying Oyster
    "54305": "lcp",  # TSW · Team Secret Whales
    "52978": "lcp",  # MVK · MVK Esports
    # CBLOL
    "47389": "cblol",  # FUR · FURIA
    "47946": "cblol",  # LOS
}

#: Els mateixos per codi, per si GRID canvia l'id (o per a equips desats amb una altra font).
TEAM_CODE_REGIONS: dict[str, str] = {
    "GEN": "lck", "HLE": "lck", "T1": "lck", "DK": "lck", "KT": "lck", "NS": "lck", "BFX": "lck",
    "DRX": "lck", "KDF": "lck", "BRO": "lck", "LSB": "lck",
    "BLG": "lpl", "AL": "lpl", "TES": "lpl", "IG": "lpl", "JDG": "lpl", "WBG": "lpl", "NIP": "lpl",
    "LNG": "lpl", "EDG": "lpl", "RNG": "lpl",
    "G2": "lec", "MKOI": "lec", "KC": "lec", "FNC": "lec", "GX": "lec", "TH": "lec", "VIT": "lec",
    "MAD": "lec", "KOI": "lec", "BDS": "lec", "SK": "lec", "XL": "lec", "RGE": "lec",
    "C9": "lcs", "TLAW": "lcs", "TL": "lcs", "FLY": "lcs", "LYON": "lcs", "100": "lcs",
    "NRG": "lcs", "EG": "lcs", "DIG": "lcs",
    "CFO": "lcp", "TSW": "lcp", "MVK": "lcp", "PSG": "lcp", "GAM": "lcp", "SHG": "lcp",
    "FUR": "cblol", "LOS": "cblol", "PNG": "cblol", "VKS": "cblol", "RED": "cblol",
}


def region(region_id: str) -> dict:
    """``{"id", "name"}`` d'una regió (``other`` si no es coneix)."""
    if region_id in _NAMES:
        return {"id": region_id, "name": _NAMES[region_id]}
    return dict(OTHER)


def region_of_league(league_name: str) -> Optional[str]:
    """Regió d'una lliga regional pel nom (``"LCK 2027"`` → ``lck``). ``None`` si és internacional."""
    lowered = (league_name or "").strip().lower()
    for prefix, region_id in LEAGUE_REGIONS:
        if lowered == prefix.lower() or re.match(rf"{re.escape(prefix.lower())}\b", lowered):
            return region_id
    return None


def region_for(team: dict, matches: Iterable[dict] = ()) -> dict:
    """Regió d'un equip: la de la lliga regional del seu partit més recent, la de la taula o ``other``.

    ``team``: ``{"id", "code"}``. ``matches``: partits de l'equip (documents de ``Matches``).
    """
    for match in sorted(matches, key=lambda m: m.get("startTime", ""), reverse=True):
        found = region_of_league(((match.get("league") or {}).get("name")) or "")
        if found:
            return region(found)
    found = TEAM_REGIONS.get(str(team.get("id", ""))) or TEAM_CODE_REGIONS.get((team.get("code") or "").upper())
    return region(found) if found else dict(OTHER)
