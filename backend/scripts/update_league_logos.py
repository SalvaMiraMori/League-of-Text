"""Omple el logotip de la lliga (``league.image``) dels partits i les competicions que no en tenen.

Fins a la versió 2.2, els partits de GRID es desaven sense logotip de la lliga i l'app mostrava les
inicials. Ara el backend el desa sol (vegeu ``league_logos.py``); aquest script completa els documents
ja desats. Per a cada lliga, el logotip surt, per ordre, de:

1. el torneig de GRID del partit (``league.id``), o del seu pare;
2. ``getLeagues`` de l'API de LoL Esports (cal ``LOLESPORTS_API_KEY``);
3. un altre document de Firestore de la mateixa lliga que ja en tingui (p. ex. els partits antics de
   l'API de LoL Esports).

Les competicions no porten l'id del torneig: agafen primer el logotip dels seus partits
(``competitionId``), també el que l'script acaba de trobar per a ells.

Per defecte fa una **simulació**: mostra què faria i no escriu res. Afegeix ``--apply`` per escriure.

Exemples (des de ``backend/``)::

    python scripts/update_league_logos.py            # simulació
    python scripts/update_league_logos.py --apply    # escriu a Firestore

Necessita credencials de Firebase (``GOOGLE_APPLICATION_CREDENTIALS``) i, opcionalment, les claus de
GRID i de LoL Esports al ``.env``.
"""
from __future__ import annotations

import argparse
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "backend" / "src"))
sys.path.insert(0, str(ROOT / "backend" / "scripts"))

from import_grid_series import load_env  # noqa: E402
from leagueoftext import league_logos, store  # noqa: E402

TOURNAMENT_QUERY = """
query Tournament($id: ID!) {
  tournament(id: $id) { id logoUrl parent { id logoUrl parent { id logoUrl } } }
}
"""


def grid_tournament_logo(tournament_id: str, cache: dict[str, str]) -> str:
    """Logotip del torneig de GRID o del primer avantpassat que en tingui. Buit si no n'hi ha."""
    if not tournament_id or not tournament_id.isdigit():
        return ""  # els partits de l'API de LoL Esports porten un altre id
    if tournament_id not in cache:
        from leagueoftext import grid

        try:
            node = grid.graphql(grid.CENTRAL_DATA_URL, TOURNAMENT_QUERY, {"id": tournament_id}).get("tournament") or {}
        except Exception as error:  # noqa: BLE001
            print(f"  GRID no ha respost pel torneig {tournament_id}: {error}")
            node = {}
        logo = ""
        while node and not logo:
            logo, node = node.get("logoUrl") or "", node.get("parent") or {}
        cache[tournament_id] = logo
    return cache[tournament_id]


def league_key(league: dict) -> str:
    return league_logos.normalize(league.get("slug") or league.get("name") or "")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Logotips de les lligues dels partits i competicions")
    parser.add_argument("--apply", action="store_true", help="Escriu a Firestore (si no, només simula)")
    args = parser.parse_args(argv)
    load_env()

    docs = []  # (referència, col·lecció, lliga, id de la competició)
    known: dict[str, str] = {}  # logotips que ja hi ha a Firestore, per lliga
    by_competition: dict[str, str] = {}  # logotip dels partits de cada competició
    # Primer els partits: les competicions fan servir el logotip dels seus partits.
    for collection in (store.MATCHES, store.COMPETITIONS):
        for snap in store.db().collection(collection).select(["league", "competitionId"]).stream():
            data = snap.to_dict() or {}
            league = data.get("league") or {}
            competition_id = snap.id if collection == store.COMPETITIONS else data.get("competitionId") or ""
            if league.get("image"):
                known.setdefault(league_key(league), league["image"])
                if collection == store.MATCHES and competition_id:
                    by_competition.setdefault(competition_id, league["image"])
            elif league_key(league):
                docs.append((snap.reference, collection, league, competition_id))

    official = league_logos.official_logos()
    print(f"{len(docs)} documents sense logotip · {len(official)} logotips de LoL Esports · "
          f"{len(known)} lligues amb logotip a Firestore")

    grid_cache: dict[str, str] = {}
    updates, missing, sources = [], Counter(), Counter()
    for ref, collection, league, competition_id in docs:
        key = league_key(league)
        logo, source = "", ""
        if collection == store.COMPETITIONS:
            logo, source = by_competition.get(competition_id, ""), "els seus partits"
        if not logo:
            logo, source = grid_tournament_logo(str(league.get("id") or ""), grid_cache), "GRID"
        if not logo:
            logo, source = official.get(key) or official.get(league_logos.normalize(league.get("name", ""))) or "", "LoL Esports"
        if not logo:
            logo, source = known.get(key, ""), "Firestore"
        if logo:
            logo = league_logos.https(logo)
            updates.append((ref, logo))
            known.setdefault(key, logo)
            if collection == store.MATCHES and competition_id:
                by_competition.setdefault(competition_id, logo)
            sources[(collection, league.get("name", key), source)] += 1
        else:
            missing[(collection, league.get("name", key))] += 1

    for (collection, name, source), count in sorted(sources.items()):
        print(f"  {collection:<13} {name:<14} {count:>4}  ← {source}")
    for (collection, name), count in sorted(missing.items()):
        print(f"  {collection:<13} {name:<14} {count:>4}  sense logotip enlloc")

    if not args.apply:
        print("\nSimulació: no s'ha escrit res. Afegeix --apply per escriure.")
        return 0

    batch, pending = store.db().batch(), 0
    for ref, logo in updates:
        batch.update(ref, {"league.image": logo})
        pending += 1
        if pending == 400:
            batch.commit()
            batch, pending = store.db().batch(), 0
    if pending:
        batch.commit()
    print(f"\n{len(updates)} documents actualitzats.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
