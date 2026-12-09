"""Competicions: identificació, classificació, quadre, estadístiques i *topics* de notificació."""
from leagueoftext import competitions, grid, messaging
from leagueoftext.competitions import BRACKET, GROUPS, SWISS
from leagueoftext.match import Match, MatchTeam


def team(team_id, code=None):
    return {"id": team_id, "code": code or team_id.upper(), "name": (code or team_id).upper(), "image": ""}


def match(match_id, a, b, *, state="completed", winner=None, score=None, phase="Swiss", start="2026-10-23T17:00:00Z",
          best_of=1):
    if state == "completed" and winner is None:
        winner = a
    if score is None:
        score = {a: 0, b: 0}
        if winner:
            score[winner] = best_of // 2 + 1
    return {
        "esportsMatchId": match_id,
        "state": state,
        "startTime": start,
        "bestOf": best_of,
        "blockName": phase,
        "league": {"id": phase.lower(), "name": "Worlds", "slug": "worlds", "image": ""},
        "phase": {"id": phase.lower(), "name": phase},
        "competition": {"id": "worlds-2026", "name": "Worlds 2026"},
        "competitionId": "worlds-2026",
        "teams": [team(a), team(b)],
        "score": score,
        "winnerId": winner if state == "completed" else None,
    }


# --------------------------------------------------------------------------- identificació


def test_competition_from_grid_tournament_name():
    assert competitions.competition_for("Worlds", "2026-10-23T17:00:00Z", "Worlds - 2026 (Swiss: Swiss)") == {
        "id": "worlds-2026", "name": "Worlds 2026"}
    assert competitions.competition_for("LCK", "2027-01-15T08:00:00Z", "LCK - 2027 Split 1 (Regular Season: Week 1)") == {
        "id": "lck-2027-split-1", "name": "LCK 2027 Split 1"}


def test_competition_without_tournament_uses_league_and_year():
    assert competitions.competition_for("LEC", "2027-03-01T17:00:00Z") == {"id": "lec-2027", "name": "LEC 2027"}
    # El nom del torneig no és de la lliga: es fa servir la lliga.
    assert competitions.competition_for("MSI", "2027-06-01T00:00:00Z", "Something else")["id"] == "msi-2027"
    assert competitions.competition_for("", "") == {"id": "", "name": ""}


def test_ensure_competition_for_old_matches():
    doc = {"league": {"id": "831633", "name": "Worlds"}, "startTime": "2026-10-23T17:00:00Z", "blockName": "Swiss"}
    added = competitions.ensure_competition(doc)
    assert added["competitionId"] == "worlds-2026"
    assert added["phase"] == {"id": "831633", "name": "Swiss"}
    assert competitions.ensure_competition({**doc, **added}) == {}


def test_series_to_event_carries_competition_and_phase():
    series = {
        "id": "3012948",
        "startTimeScheduled": "2026-10-23T17:00:00Z",
        "format": {"nameShortened": "Bo1"},
        "tournament": {"id": "831633", "name": "Worlds - 2026 (Swiss: Swiss)", "nameShortened": "Swiss"},
        "teams": [],
    }
    event = grid.series_to_event(series, "unstarted", leagues=("Worlds",))
    assert event["competition"] == {"id": "worlds-2026", "name": "Worlds 2026"}
    assert event["phase"] == {"id": "831633", "name": "Swiss"}
    assert Match.from_event(event).competition_id == "worlds-2026"


# --------------------------------------------------------------------------- classificació


def test_swiss_standings_with_status_and_ties():
    matches = [
        match("1", "a", "b"), match("2", "a", "c"), match("3", "a", "d"),  # a: 3-0, classificat
        match("4", "b", "c"), match("5", "b", "d"),                          # b: 2-1
        match("6", "c", "d"),                                                # c: 1-2, d: 0-3
        match("7", "e", "f", state="scheduled"),
    ]
    rows = competitions.standings(matches, SWISS)
    assert [(r["id"], r["matchWins"], r["matchLosses"], r["rank"], r["status"]) for r in rows] == [
        ("a", 3, 0, 1, "qualified"),
        ("b", 2, 1, 2, None),
        ("c", 1, 2, 3, None),
        ("e", 0, 0, 4, None),
        ("f", 0, 0, 4, None),  # empatats: mateixa posició
        ("d", 0, 3, 6, "eliminated"),
    ]


def test_live_match_counts_games_but_not_the_result():
    rows = competitions.standings([match("1", "a", "b", state="live", score={"a": 1, "b": 0}, best_of=3)], GROUPS)
    a = next(r for r in rows if r["id"] == "a")
    assert (a["matchWins"], a["gameWins"]) == (0, 1)


def test_phase_format_from_name():
    assert competitions.phase_format("Swiss", []) == SWISS
    assert competitions.phase_format("Knockouts", []) == BRACKET
    assert competitions.phase_format("Playoffs", []) == BRACKET
    assert competitions.phase_format("Play-Ins", []) == GROUPS
    assert competitions.phase_format("Regular Season", []) == GROUPS


def test_bracket_rounds_by_time_even_with_tbd_teams():
    days = ["03", "04", "05", "06", "07", "08", "14"]
    pairs = [("tes", "ig"), ("gen", "lyon"), ("dk", "blg"), ("t1", "kc"), ("gen", "ig"), ("t1", "blg"), ("gen", "blg")]
    matches = [match(str(i), a, b, phase="Knockouts", start=f"2026-11-{d}T22:00:00Z", best_of=5)
               for i, ((a, b), d) in enumerate(zip(pairs, days))]
    matches[-1] = {**matches[-1], "state": "scheduled", "teams": [team("gen"), {"id": "", "code": "TBD", "name": "TBD"}],
                   "winnerId": None, "score": {}}
    rounds = competitions.bracket_rounds(matches)
    assert [(r["name"], len(r["matches"])) for r in rounds] == [("quarterfinals", 4), ("semifinals", 2), ("final", 1)]
    assert rounds[0]["matches"][0]["teams"][0]["wins"] == 3


def test_bracket_rounds_by_appearances_when_incomplete():
    matches = [match("1", "a", "b", phase="Playoffs", start="2026-01-01"), match("2", "c", "d", phase="Playoffs", start="2026-01-02"),
               match("3", "a", "c", phase="Playoffs", start="2026-01-03"), match("4", "e", "f", phase="Playoffs", start="2026-01-04")]
    rounds = competitions.bracket_rounds(matches)
    assert [len(r["matches"]) for r in rounds] == [3, 1]
    assert rounds[-1]["name"] == "final"


def test_current_phase():
    def phase(name, state):
        return {"id": name, "name": name, "state": state}

    assert competitions.current_phase([phase("a", "completed"), phase("b", "live"), phase("c", "upcoming")])["id"] == "b"
    assert competitions.current_phase([phase("a", "completed"), phase("b", "upcoming")])["id"] == "b"
    assert competitions.current_phase([phase("a", "completed"), phase("b", "completed")])["id"] == "b"
    assert competitions.current_phase([phase("a", "upcoming"), phase("b", "upcoming")])["id"] == "a"
    assert competitions.current_phase([]) is None


# --------------------------------------------------------------------------- estadístiques


def player(name, champion, kills, deaths, assists, role="mid", cs=300, gold=15000, kp=50.0):
    return {"playerId": f"p-{name}", "player": name, "champion": champion, "image": f"{champion}.png", "role": role,
            "kills": kills, "deaths": deaths, "assists": assists, "cs": cs, "gold": gold, "killParticipation": kp,
            "visionScore": 40.0}


def game(game_id, blue, red, winner, seconds=1800, firsts=None, blue_players=(), red_players=()):
    return {
        "esportsGameId": game_id, "state": "completed", "winnerId": winner, "blueTeamId": blue, "redTeamId": red,
        "playingSeconds": seconds,
        "stats": {"blue": {"kills": 20, "gold": 60000, "towers": 9, "dragons": 3, "barons": 1},
                  "red": {"kills": 10, "gold": 50000, "towers": 3, "dragons": 1, "barons": 0}},
        "players": {"blue": list(blue_players), "red": list(red_players)},
        "firsts": firsts or {},
    }


def test_team_and_player_stats():
    matches = [match("m1", "a", "b", best_of=3, winner="a", score={"a": 2, "b": 1})]
    games = {"m1": [
        game("g1", "a", "b", "a", firsts={"firstBlood": "blue", "firstDragon": "red"},
             blue_players=[player("Faker", "Azir", 5, 1, 7)], red_players=[player("Chovy", "Syndra", 1, 4, 2)]),
        game("g2", "b", "a", "b", seconds=2400, firsts={"firstBlood": "red"},
             blue_players=[player("Chovy", "Syndra", 6, 0, 3)], red_players=[player("Faker", "Azir", 0, 3, 1)]),
        game("g3", "a", "b", "a", seconds=1200,
             blue_players=[player("Faker", "Orianna", 4, 0, 4)], red_players=[player("Chovy", "Azir", 0, 2, 1)]),
        {"esportsGameId": "g4", "state": "unstarted"},
    ]}
    stats = competitions.team_stats(matches, games)
    a = stats["a"]
    assert (a["matches"], a["matchWins"], a["games"], a["wins"]) == (1, 1, 3, 2)
    assert (a["blueGames"], a["blueWins"], a["redGames"], a["redWins"]) == (2, 2, 1, 0)
    assert a["avgDuration"] == 1800
    assert a["killsPerGame"] == round((20 + 10 + 20) / 3, 1)
    assert a["goldPerMin"] == round((60000 + 50000 + 60000) / 90)
    # Primera sang: dues partides amb dades, totes dues de l'equip a.
    assert a["firstBlood"] == {"count": 2, "games": 2, "rate": 1.0}
    assert a["firstDragon"]["count"] == 0
    # Barons: a fa 1 per partida com a blau (g1 i g3) i 0 com a vermell (g2, on el blau b en fa 1).
    assert a["baronShare"] == {"count": 2, "total": 3, "rate": 0.667}
    faker = a["players"][0]
    assert (faker["name"], faker["games"], faker["wins"], faker["kills"], faker["deaths"], faker["assists"]) == (
        "Faker", 3, 2, 9, 4, 12)
    assert faker["kda"] == 5.25
    assert faker["csPerMin"] == round(900 / 90, 1)
    assert [(c["champion"], c["games"], c["wins"]) for c in faker["champions"]] == [("Azir", 2, 1), ("Orianna", 1, 1)]


def test_build_competition_document():
    matches = [
        match("1", "a", "b", phase="Play-Ins", start="2026-10-15T18:00:00Z"),
        match("2", "a", "c", phase="Swiss", start="2026-10-23T17:00:00Z"),
        match("3", "b", "c", phase="Swiss", start="2026-10-24T17:00:00Z", state="live", score={"b": 0, "c": 0}),
        match("4", "a", "b", phase="Knockouts", start="2026-11-03T22:00:00Z", state="scheduled"),
    ]
    doc, teams = competitions.build_competition({"id": "worlds-2026", "name": "Worlds 2026"}, matches, {})
    assert doc["name"] == "Worlds 2026"
    assert [p["name"] for p in doc["phases"]] == ["Play-Ins", "Swiss", "Knockouts"]
    assert [p["state"] for p in doc["phases"]] == ["completed", "live", "upcoming"]
    assert doc["currentPhaseId"] == "swiss"
    assert doc["state"] == "ongoing" and doc["live"] and doc["liveMatches"] == 1
    assert [t["id"] for t in doc["teams"]] == ["a", "b", "c"]
    assert set(teams) == {"a", "b", "c"}


# --------------------------------------------------------------------------- «primers» i notificacions


def test_team_firsts_from_grid():
    blue = {"objectives": [{"type": "slayDragon", "completionCount": 4, "completedFirst": False},
                           {"type": "destroyTower", "completionCount": 3, "completedFirst": True}],
            "players": [{"firstKill": False}]}
    red = {"objectives": [{"type": "slayDragon", "completionCount": 5, "completedFirst": True},
                          {"type": "slayBaron", "completionCount": 1, "completedFirst": True}],
           "players": [{"firstKill": True}]}
    assert grid.team_firsts(blue) == ["firstTower"]
    assert grid.team_firsts(red) == ["firstBlood", "firstDragon", "firstBaron"]


def test_match_topics_and_fcm_condition():
    m = Match("3012986", 5, [MatchTeam("47351", "GEN", "Gen.G"), MatchTeam("", "TBD", "TBD")], competition_id="worlds-2026")
    topics = messaging.match_topics(m)
    assert topics == ["3012986", "team-47351", "competition-worlds-2026"]
    assert messaging._target("3012986", topics) == {
        "condition": "'3012986' in topics || 'team-47351' in topics || 'competition-worlds-2026' in topics"}
    assert messaging._target("3012986", None) == {"topic": "3012986"}
    assert messaging.match_topics(None) == []


# --------------------------------------------------------------------------- doble eliminació


def worlds_play_in():
    """El Play-In de Worlds 2026 (GSL): C9-KC i FUR-MVK, KC-MVK (guanyadors), C9-FUR (perdedors),
    MVK-FUR (final de perdedors) i KC-MVK (partit de classificació)."""
    games = [("3012943", "c9", "kc", "kc", "15T18"), ("3012942", "fur", "mvk", "mvk", "15T23"),
             ("3012944", "kc", "mvk", "kc", "16T18"), ("3012945", "c9", "fur", "fur", "16T21"),
             ("3012946", "mvk", "fur", "mvk", "17T18"), ("3012947", "kc", "mvk", "kc", "18T18")]
    return [match(i, a, b, winner=w, phase="Play-Ins", start=f"2026-10-{t}:00:00Z", best_of=5) for i, a, b, w, t in games]


def test_play_in_is_detected_as_double_elimination():
    matches = worlds_play_in()
    assert competitions.is_double_elimination(matches)
    phase = competitions.build_phases(matches)[0]
    assert phase["format"] == competitions.DOUBLE_ELIMINATION
    rounds = [(r["section"], r["column"], [m["matchId"] for m in r["matches"]]) for r in phase["rounds"]]
    assert rounds == [
        ("upper", 1, ["3012943", "3012942"]),
        ("upper", 2, ["3012944"]),
        ("lower", 1, ["3012945"]),
        ("lower", 2, ["3012946"]),
        ("final", 3, ["3012947"]),
    ]
    status = {r["id"]: r["status"] for r in phase["standings"]}
    assert status == {"kc": "qualified", "mvk": "eliminated", "fur": "eliminated", "c9": "eliminated"}


def test_double_elimination_with_unknown_decider():
    matches = worlds_play_in()
    matches[-1] = {**matches[-1], "state": "scheduled", "winnerId": None, "score": {},
                   "teams": [team("kc"), {"id": "", "code": "TBD", "name": "TBD"}]}
    rounds = competitions.double_elimination_rounds(matches)
    assert rounds[-1]["section"] == "final" and rounds[-1]["column"] == 3


def test_round_robin_is_not_double_elimination():
    # Un 1-0 contra un 0-1 abans de l'últim partit: grups, no doble eliminació.
    matches = [match("1", "a", "b", phase="Groups", start="2026-01-01"), match("2", "c", "d", phase="Groups", start="2026-01-02"),
               match("3", "a", "d", phase="Groups", start="2026-01-03"), match("4", "b", "c", phase="Groups", start="2026-01-04")]
    assert not competitions.is_double_elimination(matches)
    assert competitions.build_phases(matches)[0]["format"] == GROUPS
    # Una sola jornada (ningú no ha tornat a jugar després de perdre): tampoc.
    assert not competitions.is_double_elimination(matches[:2])


# --------------------------------------------------------------------------- fase suïssa per rondes


def test_swiss_rounds_grouped_by_record():
    # 8 equips: ronda 1 (0-0), ronda 2 (1-0 i 0-1) i ronda 3 (2-0, 1-1 i 0-2).
    r1 = [match("1", "a", "b", winner="a", start="2026-10-23T17"), match("2", "c", "d", winner="c", start="2026-10-23T18"),
          match("3", "e", "f", winner="e", start="2026-10-23T19"), match("4", "g", "h", winner="g", start="2026-10-23T20")]
    r2 = [match("5", "a", "c", winner="a", start="2026-10-24T17"), match("6", "b", "d", winner="b", start="2026-10-24T18"),
          match("7", "e", "g", winner="g", start="2026-10-24T19"), match("8", "f", "h", winner="h", start="2026-10-24T20")]
    r3 = [match("9", "a", "g", state="scheduled", start="2026-10-25T17"),
          match("10", "c", "e", state="live", score={"c": 1, "e": 0}, start="2026-10-25T18"),
          match("11", "d", "f", state="scheduled", start="2026-10-25T19"),
          {**match("12", "b", "h", state="scheduled", start="2026-10-26T17"), "teams": [team("b"), {"id": "", "code": "TBD"}]}]
    rounds = competitions.swiss_rounds(r1 + r2 + r3)
    summary = [(r["column"], r["name"], [m["matchId"] for m in r["matches"]]) for r in rounds]
    assert summary == [
        (1, "0-0", ["1", "2", "3", "4"]),
        (2, "1-0", ["5", "7"]),
        (2, "0-1", ["6", "8"]),
        (3, "2-0", ["9"]),
        (3, "1-1", ["10"]),
        (3, "0-2", ["11"]),
        (4, "?", ["12"]),
    ]
    phase = competitions.build_phases(r1 + r2)[0]
    assert phase["format"] == SWISS and [r["section"] for r in phase["rounds"]] == ["swiss"] * 3


# --------------------------------------------------------------------------- properes competicions

TOURNAMENT = {
    "id": "10", "logoUrl": "https://cdn/lck", "startTime": "2027-01-14T00:00:00Z", "endTime": "2027-04-20T23:59:59Z",
    "phases": [
        {"id": "11", "name": "Groups", "startTime": "2027-01-14T00:00:00Z", "endTime": "2027-02-20T23:59:59Z"},
        {"id": "12", "name": "Playoffs", "startTime": "2027-02-25T00:00:00Z", "endTime": "2027-04-20T23:59:59Z"},
    ],
}


def test_upcoming_competition_document():
    from datetime import datetime, timezone

    now = datetime(2026, 12, 9, tzinfo=timezone.utc)
    doc = competitions.upcoming_competition({"id": "lck-2027", "name": "LCK 2027"},
                                            {"name": "LCK", "slug": "lck", "image": ""}, TOURNAMENT, now)
    assert doc["state"] == competitions.UPCOMING and doc["matches"] == 0 and doc["teams"] == []
    assert doc["league"]["image"] == "https://cdn/lck"  # el logotip del torneig
    assert doc["startTime"] == "2027-01-14T00:00:00Z" and doc["endTime"] == "2027-04-20T23:59:59Z"
    assert [(p["id"], p["format"], p["state"]) for p in doc["phases"]] == [
        ("11", competitions.GROUPS, competitions.UPCOMING), ("12", competitions.BRACKET, competitions.UPCOMING)]
    assert doc["currentPhaseId"] == "11" and doc["tournament"] == TOURNAMENT
    # Si la data d'inici ja ha passat però encara no hi ha partits, és en curs.
    later = datetime(2027, 1, 20, tzinfo=timezone.utc)
    assert competitions.upcoming_competition({"id": "lck-2027"}, {}, TOURNAMENT, later)["state"] == competitions.ONGOING


def test_build_competition_keeps_future_phases_of_the_tournament():
    from datetime import datetime, timezone

    match = {"esportsMatchId": "m1", "startTime": "2027-01-14T10:00:00Z", "state": "completed", "winnerId": "a",
             "score": {"a": 1, "b": 0}, "phase": {"id": "11", "name": "Groups"}, "league": {"name": "LCK", "image": ""},
             "teams": [{"id": "a", "code": "T1", "name": "T1"}, {"id": "b", "code": "GEN", "name": "Gen.G"}]}
    now = datetime(2027, 1, 15, tzinfo=timezone.utc)
    doc, _ = competitions.build_competition({"id": "lck-2027", "name": "LCK 2027"}, [match], {}, TOURNAMENT, now)
    assert [p["id"] for p in doc["phases"]] == ["11", "12"]
    assert doc["phases"][1]["matches"] == 0 and doc["phases"][1]["state"] == competitions.UPCOMING
    # Tots els partits publicats s'han jugat, però queden les eliminatòries.
    assert doc["state"] == competitions.ONGOING
    assert doc["endTime"] == "2027-04-20T23:59:59Z" and doc["league"]["image"] == "https://cdn/lck"
    assert doc["tournament"] == TOURNAMENT
    # Una fase buida que ja s'ha acabat segons GRID no s'afegeix.
    after = datetime(2027, 5, 1, tzinfo=timezone.utc)
    doc, _ = competitions.build_competition({"id": "lck-2027"}, [match], {}, TOURNAMENT, after)
    assert [p["id"] for p in doc["phases"]] == ["11"] and doc["state"] == competitions.COMPLETED
