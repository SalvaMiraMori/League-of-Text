"""Busca a GRID les properes competicions i les desa a ``Competitions`` (com fa ``GetScheduledMatches``).

Serveix per provar en local la part de competicions de la Lambda sense programar cap partit ni
crear regles d'EventBridge.

Per defecte fa una **simulació**: mostra què trobaria i no escriu res. Afegeix ``--apply`` per
escriure a Firestore.

Exemples (des de ``backend/``)::

    python scripts/upcoming_competitions.py                 # simulació (només cal la clau de GRID)
    python scripts/upcoming_competitions.py --days 365      # mira més endavant
    python scripts/upcoming_competitions.py --apply         # escriu a Firestore

La clau de GRID es llegeix del ``.env`` de l'arrel. Per a ``--apply`` calen també les credencials
de Firebase: ``GOOGLE_APPLICATION_CREDENTIALS`` amb la ruta al JSON del compte de servei.
"""
from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "backend" / "src"))
sys.path.insert(0, str(ROOT / "backend" / "scripts"))

from import_grid_series import load_env  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Properes competicions de GRID")
    parser.add_argument("--days", type=int, help="Dies endavant (per defecte COMPETITION_HORIZON_DAYS o 180)")
    parser.add_argument("--leagues", help="Lligues separades per comes (per defecte LEAGUES o les del backend)")
    parser.add_argument("--apply", action="store_true", help="Escriu a Firestore (si no, només simula)")
    args = parser.parse_args(argv)
    load_env()
    if args.days:
        os.environ["COMPETITION_HORIZON_DAYS"] = str(args.days)
    if args.leagues:
        os.environ["LEAGUES"] = args.leagues
    if not os.environ.get("GRID_API_KEY"):
        print("Falta GRID_API_KEY (variable d'entorn o .env a l'arrel del repositori).", file=sys.stderr)
        return 1

    from leagueoftext import config, grid  # després de llegir el .env

    print(f"Lligues: {', '.join(config.leagues())} · {config.competition_horizon_days()} dies endavant\n")
    found = grid.upcoming_competitions()
    if not found:
        print("GRID no té cap competició propera d'aquestes lligues.")
        return 0
    for info in found:
        t = info["tournament"]
        phases = ", ".join(f"{p['name'] or '—'} ({p['id']})" for p in t["phases"]) or "cap"
        print(f"  {info['competition']['id']:<22} {info['competition']['name']:<22} "
              f"{t['startTime'][:10]} → {t['endTime'][:10]}  torneig {t['id']}")
        print(f"  {'':<22} fases: {phases}")

    if not args.apply:
        print(f"\n{len(found)} competicions. Simulació: no s'ha escrit res. Afegeix --apply per escriure.")
        return 0

    from leagueoftext import store

    print()
    for info in found:
        competition_id = info["competition"]["id"]
        result = store.save_upcoming_competition(info)
        if result == store.COMPETITION_NEEDS_REFRESH:
            store.refresh_competition(competition_id)
            result = "recalculada (ja tenia partits)"
        print(f"  {competition_id}: {result}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
