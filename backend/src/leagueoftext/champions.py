"""Icones dels campions, de Data Dragon (el CDN públic de Riot).

L'adreça d'una icona és ``https://ddragon.leagueoflegends.com/cdn/<versió>/img/champion/<id>.png``:

* **Versió:** el parxe de GRID (``titleVersion.name``, p. ex. ``16.20``) amb ``.1`` al final.
  Si Data Dragon no la té (o GRID no dona el parxe), es fa servir l'última publicada.
* **Id:** no és el nom que dona GRID (``Lee Sin`` → ``LeeSin``, ``Wukong`` → ``MonkeyKing``,
  ``Nunu & Willump`` → ``Nunu``…). Es busca a ``champion.json`` de la mateixa versió, que relaciona
  cada nom amb el seu id. Es baixa un cop per versió i per execució de la Lambda.

Si Data Dragon no respon, l'id es dedueix del nom (sense espais, apòstrofs ni punts) amb una
petita llista d'excepcions, per no deixar el draft sense icones.

Els **objectes** van igual (``/img/item/<id>.png``), però l'id és un número que només surt
d'``item.json``: si Data Dragon no respon, o l'objecte no hi és, l'objecte es queda sense icona.
"""
from __future__ import annotations

import logging
import re

import requests

log = logging.getLogger(__name__)

DDRAGON = "https://ddragon.leagueoflegends.com"
TIMEOUT = (3, 10)

#: Noms que no es converteixen en l'id només traient espais i signes.
EXCEPTIONS = {
    "wukong": "MonkeyKing",
    "nunu & willump": "Nunu",
    "renata glasc": "Renata",
    "cho'gath": "Chogath",
    "kai'sa": "Kaisa",
    "kha'zix": "Khazix",
    "vel'koz": "Velkoz",
    "leblanc": "Leblanc",
    "bel'veth": "Belveth",
    "fiddlesticks": "Fiddlesticks",
}

_ids: dict[str, dict[str, str]] = {}  # versió -> {nom en minúscula: id}
_item_ids: dict[str, dict[str, str]] = {}  # versió -> {nom de l'objecte en minúscula: id}
_latest: list[str] = []


def _get_json(path: str):
    response = requests.get(f"{DDRAGON}{path}", timeout=TIMEOUT)
    response.raise_for_status()
    return response.json()


def latest_version() -> str | None:
    if not _latest:
        try:
            _latest.append(_get_json("/api/versions.json")[0])
        except (requests.RequestException, ValueError, IndexError) as exc:
            log.warning("No s'ha pogut llegir la versió de Data Dragon: %s", exc)
            return None
    return _latest[0]


def version_for(patch: str | None) -> str | None:
    """``16.20`` -> ``16.20.1``; sense parxe, l'última versió de Data Dragon."""
    if patch and re.fullmatch(r"\d+\.\d+", patch.strip()):
        return f"{patch.strip()}.1"
    if patch and re.fullmatch(r"\d+\.\d+\.\d+", patch.strip()):
        return patch.strip()
    return latest_version()


def champion_ids(version: str) -> dict[str, str]:
    """``{nom en minúscula: id}`` de ``champion.json``. Buit si no s'ha pogut baixar (no es desa)."""
    if version in _ids:
        return _ids[version]
    try:
        data = _get_json(f"/cdn/{version}/data/en_US/champion.json")["data"]
    except (requests.RequestException, ValueError, KeyError) as exc:
        log.warning("No s'han pogut llegir els campions de Data Dragon %s: %s", version, exc)
        return {}
    _ids[version] = {champion["name"].lower(): champion["id"] for champion in data.values()}
    return _ids[version]


def guess_id(name: str) -> str:
    """Id probable si no hi ha ``champion.json``: ``K'Sante`` -> ``KSante``, ``Dr. Mundo`` -> ``DrMundo``."""
    key = name.strip().lower()
    if key in EXCEPTIONS:
        return EXCEPTIONS[key]
    return "".join(part[:1].upper() + part[1:] for part in re.split(r"[^A-Za-z0-9]+", name) if part)


def icon_url(name: str, version: str | None) -> str:
    """Adreça de la icona del campió, o ``""`` si no hi ha nom o versió."""
    if not name or not version:
        return ""
    champion_id = champion_ids(version).get(name.strip().lower()) or guess_id(name)
    return f"{DDRAGON}/cdn/{version}/img/champion/{champion_id}.png"


def item_ids(version: str) -> dict[str, str]:
    """``{nom de l'objecte en minúscula: id}`` d'``item.json``. Buit si no s'ha pogut baixar.

    Alguns noms es repeteixen (versions d'altres mapes o modes): es prefereix el de la Clau
    de la Invocadora (mapa 11).
    """
    if version in _item_ids:
        return _item_ids[version]
    try:
        data = _get_json(f"/cdn/{version}/data/en_US/item.json")["data"]
    except (requests.RequestException, ValueError, KeyError) as exc:
        log.warning("No s'han pogut llegir els objectes de Data Dragon %s: %s", version, exc)
        return {}
    ids: dict[str, str] = {}
    rift: set[str] = set()
    for item_id, item in sorted(data.items(), key=lambda entry: int(entry[0]) if entry[0].isdigit() else 0):
        name = (item.get("name") or "").strip().lower()
        on_rift = bool((item.get("maps") or {}).get("11"))
        if not name or name in rift or (name in ids and not on_rift):
            continue
        ids[name] = item_id
        if on_rift:
            rift.add(name)
    _item_ids[version] = ids
    return ids


def item_icon_url(name: str, version: str | None) -> str:
    """Adreça de la icona de l'objecte, o ``""`` si no se sap quin és."""
    if not name or not version:
        return ""
    item_id = item_ids(version).get(name.strip().lower())
    return f"{DDRAGON}/cdn/{version}/img/item/{item_id}.png" if item_id else ""
