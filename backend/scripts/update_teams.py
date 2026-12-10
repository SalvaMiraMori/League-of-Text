"""Calcula les pàgines d'equip (``Teams/{teamId}``, pestanya Equips de l'app).

El backend ja les actualitza soles quan es programa, comença o s'acaba un partit dels equips, i
``import_grid_series.py --apply`` després d'importar. Aquest script serveix per crear-les la primera
vegada (equips de partits desats abans d'aquesta funcionalitat) o per tornar-les a calcular totes
(p. ex. després de canviar ``teams.py`` o la taula de regions de ``regions.py``).

Els equips sense plantilla (cap partida amb jugadors, com els que només surten als partits antics de
l'API de LoL Esports) no es desen, i s'esborren si ja hi eren.

Els ids amb el mateix codi (els de l'API de LoL Esports dels partits antics i els de GRID) s'ajunten
en una sola pàgina, amb l'id del partit més recent; els documents dels altres ids s'esborren.

Per defecte fa una **simulació**: mostra cada equip amb la regió, el balanç i la plantilla, i no
escriu res. Afegeix ``--apply`` per escriure.

Exemples (des de ``backend/``)::

    python scripts/update_teams.py                     # simulació
    python scripts/update_teams.py --apply             # escriu a Firestore
    python scripts/update_teams.py --team 47558 --apply
    python scripts/update_teams.py --grid              # amb el nom, el logotip i els colors actuals de GRID

Necessita credencials de Firebase: ``GOOGLE_APPLICATION_CREDENTIALS`` amb la ruta al JSON del compte
de servei (o ``FIREBASE_CREDENTIALS_JSON``). Els partits han de tenir ``teamIds``: si n'hi ha
d'antics que no en tenen, executa abans ``update_competitions.py --apply``.

Els colors dels equips (``colorPrimary`` de GRID) només hi són als partits desats o importats des que
es demanen: per tenir-los als de Worlds 2026, torna a executar ``import_grid_series.py --apply``.
Amb ``--grid``, el codi, el nom, el logotip i els colors es demanen a GRID (com fa ``GetScheduledMatches``)
i es desen a ``Teams/{id}.grid``; cal la clau de GRID al ``.env``. Sense ``--grid`` es conserven els
que ja hi havia desats.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "backend" / "src"))
sys.path.insert(0, str(ROOT / "backend" / "scripts"))

from import_grid_series import load_env  # noqa: E402
from leagueoftext import grid, store, teams  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Pàgines d'equip (Teams/{teamId})")
    parser.add_argument("--team", action="append", help="Només aquest equip (id de GRID); es pot repetir")
    parser.add_argument("--grid", action="store_true", help="Demana a GRID el nom, el logotip i els colors actuals")
    parser.add_argument("--apply", action="store_true", help="Escriu a Firestore (si no, només simula)")
    args = parser.parse_args(argv)
    load_env()

    all_matches = []
    for snap in store.db().collection(store.MATCHES).stream():
        doc = snap.to_dict() or {}
        doc.setdefault("esportsMatchId", snap.id)
        all_matches.append(doc)
    # Els ids amb el mateix codi són el mateix equip (p. ex. els de l'API de LoL Esports i els de GRID).
    groups = [g for g in teams.team_groups(all_matches) if not args.team or g & set(args.team)]

    grid_teams = {}
    if args.grid:
        grid_teams = grid.get_teams(teams.primary_id(g, all_matches) for g in groups)
        print(f"Dades de GRID de {len(grid_teams)} equips")
    stored = store.stored_grid_teams()

    def grid_team(group):
        primary = teams.primary_id(group, all_matches)
        return grid_teams.get(primary) or stored.get(primary)

    print(f"{len(groups)} equips")
    skipped = []
    for group in groups:
        matches = [m for m in all_matches if group & set(teams.team_ids_of([m]))]
        games = {m["esportsMatchId"]: store.team_games(m["esportsMatchId"]) for m in matches if m.get("state") != store.SCHEDULED}
        doc = teams.build_team(group, matches, games, grid_team(group))
        if not teams.has_roster(doc):
            # Sense plantilla (només partits antics o encara no ha jugat): no surt a la pestanya Equips.
            skipped.append((doc or {}).get("code") or min(group))
            continue
        record = doc["record"]
        lineup = ", ".join(p["name"] for p in doc["roster"] if p["current"]) or "—"
        aliases = f" (+{len(doc['aliases'])} ids)" if doc["aliases"] else ""
        print(f"  {doc['id']:>18} {doc['code']:<6} {doc['region']['id']:<6} {record['matchWins']}-{record['matches'] - record['matchWins']}"
              f"  {len(matches):>3} partits{aliases:<10}  color {doc.get('color', '—'):<8}  plantilla: {lineup}")

    if skipped:
        print(f"\nSense plantilla, no es desen (i s'esborren si hi eren): {', '.join(sorted(skipped))}")

    if not args.apply:
        print("\nSimulació: no s'ha escrit res. Afegeix --apply per escriure.")
        return 0
    saved = sum(1 for group in groups if store.save_team_group(group, grid_team(group)) is not None)
    print(f"\n{saved} pàgines d'equip desades (els duplicats s'han esborrat)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
