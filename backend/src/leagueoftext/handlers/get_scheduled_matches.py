"""GetScheduledMatches: recorre el calendari i programa els partits de les properes setmanes.

S'executa periòdicament (p. ex. cada 6 hores, vegeu ``template.yaml``). Per a cada partit
de les lligues seguides que encara no ha començat:

* el desa (o l'actualitza, si han canviat l'hora o els equips) amb ``state = scheduled``;
* programa la regla ``MatchIsLiveScheduler-<id>`` una hora abans de l'inici, o crida
  directament ``MatchIsLiveScheduler`` si el partit és imminent.

Abans, busca les **properes competicions** de les lligues seguides (tornejos de GRID que encara no
s'han acabat i comencen en els pròxims ``COMPETITION_HORIZON_DAYS`` dies, per defecte 180) i les
desa a ``Competitions/{id}``, encara que no tinguin cap partit: així l'app les mostra com a
«pròximes» des que GRID les anuncia. Vegeu :func:`grid.upcoming_competitions`.

Al final, demana a GRID les dades actuals (codi, nom, logotip i colors) de tots els equips que tenen
pàgina (``Teams/{id}``) i recalcula les pàgines dels que han canviat, a més de les dels equips dels
partits nous o canviats. Vegeu :func:`grid.get_teams` i :func:`teams.apply_grid_team`.
"""
from __future__ import annotations

import logging
from datetime import timedelta

from .. import config, datasource, lolesports, store, teams
from ..scheduling import MATCH_IS_LIVE_SCHEDULER, Scheduler, is_soon, rule_name, utcnow

log = logging.getLogger()
log.setLevel(logging.INFO)


def _event_id(event: dict) -> str:
    return str((event.get("match") or {}).get("id") or event["id"])


def sync_upcoming_competitions(changed_competitions: set[str]) -> dict[str, int]:
    """Desa les properes competicions. Les que ja tenen partits s'afegeixen a ``changed_competitions``
    perquè es recalculin al final amb les dades noves del torneig. Retorna quantes n'hi ha de cada
    resultat de :func:`store.save_upcoming_competition`."""
    counts = {store.COMPETITION_CREATED: 0, store.COMPETITION_UPDATED: 0, store.COMPETITION_UNCHANGED: 0,
              store.COMPETITION_NEEDS_REFRESH: 0}
    try:
        upcoming = datasource.api().upcoming_competitions(now=utcnow())
    except Exception:  # noqa: BLE001 - el calendari de partits ha de continuar igualment
        log.exception("No s'han pogut llegir les properes competicions")
        return counts
    for info in upcoming:
        competition_id = info["competition"]["id"]
        try:
            result = store.save_upcoming_competition(info)
        except Exception:  # noqa: BLE001
            log.exception("No s'ha pogut desar la propera competició %s", competition_id)
            continue
        counts[result] += 1
        if result == store.COMPETITION_NEEDS_REFRESH:
            changed_competitions.add(competition_id)
    log.info("Properes competicions: %d trobades, %s", len(upcoming), counts)
    return counts


def sync_team_data(changed_teams: set[str]) -> dict[str, dict]:
    """Dades actuals a GRID dels equips amb pàgina. Retorna les que han canviat respecte de les
    desades (``Teams/{id}.grid``) i n'afegeix els ids a ``changed_teams`` perquè se'n recalculi la
    pàgina. Un error aquí no atura la resta de la Lambda."""
    try:
        stored = store.stored_grid_teams()
        current = datasource.api().get_teams(stored) if stored else {}
    except Exception:  # noqa: BLE001
        log.exception("No s'han pogut llegir les dades dels equips")
        return {}
    changed = {team_id: team for team_id, team in current.items() if teams.grid_team_changed(stored.get(team_id), team)}
    changed_teams.update(changed)
    log.info("Equips: %d amb pàgina, %d trobats a GRID, %d amb dades noves", len(stored), len(current), len(changed))
    return changed


def lambda_handler(event, context):
    scheduler = Scheduler.from_context(context)
    leagues = set(config.leagues())
    horizon = utcnow() + timedelta(days=config.schedule_horizon_days())
    watch_before = timedelta(minutes=config.watch_before_minutes())
    scheduled, updated, skipped = 0, 0, 0
    changed_competitions: set[str] = set()
    changed_teams: set[str] = set()
    competitions_found = sync_upcoming_competitions(changed_competitions)

    for api_event in datasource.api().iter_schedule_events("newer"):
        if api_event.get("type", "match") != "match":
            continue
        if (api_event.get("league") or {}).get("name") not in leagues:
            continue
        if api_event.get("state") != "unstarted":
            continue
        start = lolesports.parse_timestamp(api_event["startTime"])
        if start > horizon:
            continue

        match_id = _event_id(api_event)
        existing = store.get_match(match_id)
        if existing and existing.get("state") != store.SCHEDULED:
            skipped += 1
            continue

        new_doc = store.match_document_from_event(api_event)
        changed = existing is None or any(existing.get(k) != new_doc[k] for k in ("startTime", "teams", "bestOf", "competitionId"))
        if not changed:
            skipped += 1
            continue

        store.upsert_scheduled_match(api_event)
        if new_doc.get("competitionId"):
            changed_competitions.add(new_doc["competitionId"])
        changed_teams.update(new_doc.get("teamIds") or [])
        payload = {"matchId": match_id, "startTime": api_event["startTime"]}
        watch_at = start - watch_before
        if is_soon(watch_at):
            scheduler.invoke_async(MATCH_IS_LIVE_SCHEDULER, payload)
        else:
            # put_rule amb el mateix nom també serveix per reprogramar un partit ajornat.
            scheduler.schedule_once(
                rule_name(f"{MATCH_IS_LIVE_SCHEDULER}-{match_id}"), watch_at, MATCH_IS_LIVE_SCHEDULER, payload
            )
        if existing is None:
            scheduled += 1
        else:
            updated += 1

    # Les competicions noves surten a l'app (com a «pròximes») abans que comenci el primer partit.
    for competition_id in sorted(changed_competitions):
        try:
            store.refresh_competition(competition_id)
        except Exception:  # noqa: BLE001
            log.exception("No s'ha pogut actualitzar la competició %s", competition_id)
    # Pàgines dels equips dels partits nous o canviats (pestanya Equips: regió i pròxim partit) i
    # dels que han canviat de nom, logotip o colors a GRID.
    grid_teams = sync_team_data(changed_teams)
    teams_updated = 0
    if changed_teams:
        try:
            teams_updated = store.refresh_teams(changed_teams, grid_teams)
        except Exception:  # noqa: BLE001
            log.exception("No s'han pogut actualitzar els equips")
    log.info("Partits nous: %d, actualitzats: %d, sense canvis: %d", scheduled, updated, skipped)
    return {
        "scheduled": scheduled,
        "updated": updated,
        "skipped": skipped,
        "competitionsCreated": competitions_found[store.COMPETITION_CREATED],
        "competitionsUpdated": competitions_found[store.COMPETITION_UPDATED] + competitions_found[store.COMPETITION_NEEDS_REFRESH],
        "teamsUpdated": teams_updated,
        "teamsChangedInGrid": len(grid_teams),
    }
