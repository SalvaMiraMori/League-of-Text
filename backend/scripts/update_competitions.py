"""Calcula la classificació i les estadístiques de les competicions (``Competitions/{id}``).

El backend ja les actualitza sol quan un partit comença o s'acaba un joc, i ``import_grid_series.py``
després d'importar. Aquest script serveix per a:

* els partits desats abans que existís la pestanya Competicions: els afegeix ``competition``,
  ``competitionId``, ``phase`` i ``teamIds`` (deduïts de la lliga, l'any i ``blockName``);
* tornar a calcular-ho tot (p. ex. després de canviar ``competitions.py``).

Per defecte fa una **simulació**: mostra què faria i no escriu res. Afegeix ``--apply`` per escriure.

Exemples (des de ``backend/``)::

    python scripts/update_competitions.py                          # simulació
    python scripts/update_competitions.py --apply                  # escriu a Firestore
    python scripts/update_competitions.py --competition worlds-2026 --apply

Necessita credencials de Firebase: ``GOOGLE_APPLICATION_CREDENTIALS`` amb la ruta al JSON del compte
de servei (o ``FIREBASE_CREDENTIALS_JSON``).

Per tenir les estadístiques de primera sang, primera torre, primer drac i primer baró dels partits
importats, cal tornar a executar abans ``import_grid_series.py --apply`` (desa ``firsts`` a cada joc).
"""
from __future__ import annotations

import argparse
import sys
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "backend" / "src"))
sys.path.insert(0, str(ROOT / "backend" / "scripts"))

from import_grid_series import load_env  # noqa: E402
from leagueoftext import competitions, store  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Classificació i estadístiques de les competicions")
    parser.add_argument("--competition", help="Només aquesta competició (id, p. ex. worlds-2026)")
    parser.add_argument("--apply", action="store_true", help="Escriu a Firestore (si no, només simula)")
    args = parser.parse_args(argv)
    load_env()

    by_competition: dict[str, list[dict]] = defaultdict(list)
    names: dict[str, str] = {}
    missing = []
    for snap in store.db().collection(store.MATCHES).stream():
        doc = snap.to_dict() or {}
        doc.setdefault("esportsMatchId", snap.id)
        added = competitions.ensure_competition(doc)
        if not doc.get("teamIds"):
            added["teamIds"] = competitions.team_ids(doc)
        if added.get("competitionId") or "teamIds" in added:
            missing.append((snap.reference, added))
        doc.update(added)
        competition_id = doc.get("competitionId")
        if not competition_id or (args.competition and competition_id != args.competition):
            continue
        by_competition[competition_id].append(doc)
        names.setdefault(competition_id, (doc.get("competition") or {}).get("name", competition_id))

    print(f"{len(missing)} partits sense competició o sense teamIds")
    for competition_id, matches in sorted(by_competition.items()):
        states = defaultdict(int)
        for match in matches:
            states[match.get("state", "?")] += 1
        phases = competitions.build_phases(matches)
        summary = ", ".join(f"{p['name'] or '—'} ({p['format']}, {p['matches']})" for p in phases)
        print(f"  {competition_id:<24} {names[competition_id]:<24} {len(matches):>3} partits {dict(states)}  fases: {summary}")

    if not args.apply:
        print("\nSimulació: no s'ha escrit res. Afegeix --apply per escriure.")
        return 0

    batch, count = store.db().batch(), 0
    for ref, added in missing:
        batch.set(ref, added, merge=True)
        count += 1
        if count == store.BATCH_LIMIT:
            batch.commit()
            batch, count = store.db().batch(), 0
    if count:
        batch.commit()
    print(f"\n{len(missing)} partits actualitzats")
    for competition_id in sorted(by_competition):
        store.refresh_competition(competition_id)
        print(f"  {competition_id}: classificació i estadístiques desades")
    return 0


if __name__ == "__main__":
    sys.exit(main())
