import json

from conftest import BLUE_ID, RED_ID

from leagueoftext.game import Game, format_clock, soul_type


def start(window):
    game = Game.start("m1", "g1", window, 2, {BLUE_ID: "T1", RED_ID: "GEN"})
    return game, game.drain_events()


def texts(events):
    return [e.text for e in events]


def test_start_notification_uses_team_codes(window):
    game, events = start(window)
    assert texts(events) == ["T1 vs GEN game 2 has just started!"]
    assert events[0].type == "game_start"
    assert events[0].playing_time == "00:00"


def test_bo1_has_no_game_number(window):
    game = Game.start("m1", "g1", window, 0)
    assert game.drain_events()[0].text == "T1 vs GEN has just started!"


def test_first_blood_double_kill_and_spree(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    game.update(make_frame("2026-11-14T08:05:05.000Z", blue=make_team(kills={1: 2})))
    game.update(make_frame("2026-11-14T08:05:09.000Z", blue=make_team(kills={1: 3})))
    events = game.drain_events()
    assert texts(events) == [
        "T1 Player1 got the first blood!\nT1 Player1 got a kill.",
        "T1 Player1 got a double kill.",
        "T1 Player1 got a triple kill.\nT1 Player1 is on a killing spree!",
    ]
    assert [e.type for e in events] == ["first_blood", "multikill", "multikill"]
    assert events[0].playing_time == "05:00"
    assert events[0].side == "blue"
    assert events[2].stats["blue"]["kills"] == 3


def test_multikill_window_expires_and_new_streak_starts(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    game.update(make_frame("2026-11-14T08:05:30.000Z", blue=make_team(kills={1: 2})))
    # El segon kill comença una nova ratxa: el tercer, 5 s després, és un doble kill.
    game.update(make_frame("2026-11-14T08:05:35.000Z", blue=make_team(kills={1: 3})))
    assert texts(game.drain_events())[1:] == [
        "T1 Player1 got a kill.",
        "T1 Player1 got a double kill.\nT1 Player1 is on a killing spree!",
    ]


def test_pentakill_uses_30_second_window(window, make_frame, make_team):
    game, _ = start(window)
    for second, kills in ((0, 1), (3, 2), (6, 3), (9, 4), (35, 5)):
        game.update(make_frame(f"2026-11-14T08:10:{second:02d}.000Z", blue=make_team(kills={2: kills})))
    assert "T1 Player2 got a PENTAKILL." in game.drain_events()[-1].text


def test_death_resets_spree(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    game.update(make_frame("2026-11-14T08:05:20.000Z", blue=make_team(kills={1: 2})))
    game.update(make_frame("2026-11-14T08:06:00.000Z", blue=make_team(kills={1: 2}, deaths={1: 1})))
    game.update(make_frame("2026-11-14T08:07:00.000Z", blue=make_team(kills={1: 3}, deaths={1: 1})))
    assert game.teams["blue"].participants[1].killing_spree == 1


def test_objectives(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:14:00.000Z", red=make_team(offset=5, towers=1)))
    game.update(make_frame("2026-11-14T08:15:00.000Z", red=make_team(offset=5, towers=1),
                           blue=make_team(towers=1, dragons=["ocean"])))
    game.update(make_frame("2026-11-14T08:25:00.000Z", red=make_team(offset=5, towers=1),
                           blue=make_team(towers=1, barons=1, inhibitors=1,
                                          dragons=["ocean", "fire", "ocean", "ocean"])))
    game.update(make_frame("2026-11-14T08:35:00.000Z", red=make_team(offset=5, towers=1),
                           blue=make_team(towers=1, barons=1, inhibitors=1,
                                          dragons=["ocean", "fire", "ocean", "ocean", "elder"])))
    assert texts(game.drain_events()) == [
        "GEN destroyed the first tower!",
        "T1 destroyed a tower.",
        "T1 killed an ocean dragon.",
        "T1 destroyed an inhibitor!",
        "T1 killed Baron Nashor!",
        "T1 killed a fire dragon.",
        "T1 killed an ocean dragon.",
        "T1 killed an ocean dragon.",
        "T1 got the ocean soul!",
        "T1 killed the Elder Dragon!",
    ]


def test_soul_type():
    assert soul_type([]) is None
    assert soul_type(["ocean", "infernal"]) is None
    # Amb 3 dracs, el tercer; amb 4, el quart (els dracs de després de transformar el mapa).
    assert soul_type(["ocean", "infernal", "cloud"]) == "cloud"
    assert soul_type(["ocean", "elder", "infernal", "cloud", "cloud"]) == "cloud"
    # Ordre no segur (diversos dracs en una lectura): l'element que es repeteix és el de l'ànima.
    assert soul_type(["cloud", "ocean", "ocean"]) == "ocean"
    assert soul_type(["infernal", "cloud", "ocean", "cloud"]) == "cloud"


def test_soul_point_and_soul(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:06:00.000Z", blue=make_team(dragons=["ocean"])))
    game.update(make_frame("2026-11-14T08:11:00.000Z", blue=make_team(dragons=["ocean"]),
                           red=make_team(offset=5, dragons=["infernal"])))
    game.update(make_frame("2026-11-14T08:16:00.000Z", blue=make_team(dragons=["ocean", "cloud"]),
                           red=make_team(offset=5, dragons=["infernal"])))
    game.update(make_frame("2026-11-14T08:21:00.000Z", blue=make_team(dragons=["ocean", "cloud", "cloud"]),
                           red=make_team(offset=5, dragons=["infernal"])))
    game.update(make_frame("2026-11-14T08:26:00.000Z", blue=make_team(dragons=["ocean", "cloud", "cloud", "cloud"]),
                           red=make_team(offset=5, dragons=["infernal"])))
    events = game.drain_events()
    assert texts(events) == [
        "T1 killed an ocean dragon.",
        "GEN killed an infernal dragon.",
        "T1 killed a cloud dragon.",
        "T1 killed a cloud dragon.",
        "T1 reached soul point (cloud soul).",
        "T1 killed a cloud dragon.",
        "T1 got the cloud soul!",
    ]
    assert [e.type for e in events][-3:] == ["soul_point", "dragon", "soul"]
    assert events[-3].side == "blue"


def test_third_and_fourth_dragon_in_one_read_only_announce_the_soul(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:16:00.000Z", blue=make_team(dragons=["ocean", "cloud"])))
    game.update(make_frame("2026-11-14T08:26:00.000Z", blue=make_team(dragons=["ocean", "cloud", "hextech", "hextech"])))
    assert [e.type for e in game.drain_events()] == ["dragon", "dragon", "dragon", "dragon", "soul"]


def test_pause_is_notified_once_and_clock_excludes_pause(window, make_frame):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:10:00.000Z"))
    game.update(make_frame("2026-11-14T08:10:10.000Z", state="paused"))
    game.update(make_frame("2026-11-14T08:11:00.000Z", state="paused"))
    game.update(make_frame("2026-11-14T08:12:10.000Z", state="paused"))
    game.update(make_frame("2026-11-14T08:13:10.000Z"))
    events = game.drain_events()
    assert texts(events) == ["The game has been paused!", "The game has been unpaused!\nTime paused: 03:00"]
    assert events[0].playing_time == "10:10"
    assert events[1].playing_time == "10:10"
    assert game.playing_seconds == 610


def test_old_frames_are_ignored(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    game.update(make_frame("2026-11-14T08:04:50.000Z"))
    game.update(make_frame("2026-11-14T08:05:10.000Z", blue=make_team(kills={1: 1})))
    assert len(game.drain_events()) == 1


def test_finish_and_unique_ids(window, make_frame):
    game, start_events = start(window)
    game.update(make_frame("2026-11-14T08:30:00.000Z", state="finished"))
    assert game.ended and game.winner is None
    game.finish(RED_ID)
    events = start_events + game.drain_events()
    assert events[-1].text == "GEN wins the game!"
    assert len({e.doc_id for e in events}) == len(events)


def test_guess_winner(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:30:00.000Z", state="finished",
                           red=make_team(offset=5, towers=9, inhibitors=2)))
    assert game.guess_winner() == RED_ID


def test_roundtrip_is_json_serializable(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    game.update(make_frame("2026-11-14T08:06:00.000Z", state="paused"))
    data = json.loads(json.dumps(game.to_dict()))
    restored = Game.from_dict(data)
    assert restored.is_paused
    assert restored.first_blood
    assert restored.teams["blue"].participants[1].multikill == 1
    restored.update(make_frame("2026-11-14T08:07:00.000Z", blue=make_team(kills={1: 2})))
    assert restored.drain_events()[0].text.startswith("The game has been unpaused!")


def test_push_texts(window):
    _, events = start(window)
    assert events[0].push_title() == "T1 vs GEN · 00:00"
    assert "T1 0 – 0 GEN" in events[0].push_body()


def test_format_clock():
    assert format_clock(0) == "00:00"
    assert format_clock(754) == "12:34"
    assert format_clock(3754) == "1:02:34"


def test_late_start_with_livestats_does_not_guess_first_blood_or_multikills(window, make_frame, make_team, deepcopy):
    late = deepcopy(window)
    late["frames"] = [make_frame("2026-11-14T08:06:00.000Z", blue=make_team(kills={1: 3}, towers=1),
                                 red=make_team(kills={6: 1}, deaths={6: 1}, offset=5))]
    game = Game.start("m1", "g1", late, 2, {BLUE_ID: "T1", RED_ID: "GEN"})
    assert texts(game.drain_events()) == [
        "T1 vs GEN game 2 has just started!",
        "T1 destroyed a tower.",  # el feed no diu qui va fer la primera torre
        "T1 Player1 got 3 kills.",  # ni l'ordre de les kills: res de primera sang ni de triple
        "GEN Player6 got a kill.",
    ]
    assert game.first_blood and game.first_tower
    assert game.teams["blue"].participants[1].killing_spree == 3
    assert game.teams["red"].participants[6].killing_spree == 0


# --------------------------------------------------------------------------- gràfic d'or


def test_gold_timeline_records_one_point_per_minute(window, make_frame, make_team):
    game, _ = start(window)
    assert game.gold_timeline == [{"seconds": 0, "blue": 2500, "red": 2500}]
    # Lectures cada 15 s: només la primera de cada minut nou afegeix un punt.
    for second, blue_gold in ((15, 2600), (45, 2700), (60, 2800), (75, 2900), (125, 3500)):
        ts = f"2026-11-14T08:{second // 60:02d}:{second % 60:02d}.000Z"
        game.update(make_frame(ts, blue=make_team(gold=blue_gold)))
    assert [(p["seconds"], p["blue"]) for p in game.gold_timeline] == [(0, 2500), (60, 2800), (125, 3500)]


def test_gold_timeline_skips_pauses_and_keeps_final_point(window, make_frame, make_team):
    game, _ = start(window)
    game.update(make_frame("2026-11-14T08:01:00.000Z", blue=make_team(gold=3000)))
    game.update(make_frame("2026-11-14T08:01:30.000Z", state="paused"))
    assert len(game.gold_timeline) == 2
    game.update(make_frame("2026-11-14T08:03:00.000Z", blue=make_team(gold=3100)))  # 01:30 de joc
    assert len(game.gold_timeline) == 2  # mateix minut que l'últim punt
    game.update(make_frame("2026-11-14T08:03:20.000Z", state="finished", red=make_team(offset=5, gold=9000)))
    assert game.gold_timeline[-1] == {"seconds": 110, "blue": 2500, "red": 9000}


def test_gold_timeline_late_start_and_roundtrip(window, make_frame, make_team):
    # GRID dona el temps de joc: el joc es veu per primer cop al minut 25 i el gràfic comença allà.
    late = make_frame("2026-11-14T08:25:00.000Z", blue=make_team(gold=40000), red=make_team(offset=5, gold=38000))
    window["frames"] = [{**late, "clockSeconds": 1500}]
    game = Game.start("m1", "g1", window, 1)
    assert game.gold_timeline == [{"seconds": 1500, "blue": 40000, "red": 38000}]
    restored = Game.from_dict(json.loads(json.dumps(game.to_dict())))
    assert restored.gold_timeline == game.gold_timeline


# --------------------------------------------------------------------------- objectius secundaris


def grid_team(offset=0, grubs=0, heralds=0, plates=0, baronPowerPlays=None, **kwargs):
    """Fotograma d'equip amb els camps que només dona GRID."""
    from conftest import team_frame

    frame = {**team_frame(offset=offset, **kwargs), "voidGrubs": grubs, "heralds": heralds, "turretPlates": plates}
    if baronPowerPlays is not None:
        frame["baronPowerPlays"] = baronPowerPlays
    return frame


def ts(seconds):
    return f"2026-11-14T08:{seconds // 60:02d}:{seconds % 60:02d}.000Z"


def test_voidgrubs_and_herald_notifications(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(360), blue=grid_team(grubs=2), red=grid_team(offset=5)))
    game.update(make_frame(ts(375), blue=grid_team(grubs=3), red=grid_team(offset=5)))
    game.update(make_frame(ts(840), blue=grid_team(grubs=3), red=grid_team(offset=5, heralds=1)))
    events = game.drain_events()
    assert texts(events) == [
        "T1 killed 2 Voidgrubs.",
        "T1 killed a Voidgrub (3 in total).",
        "GEN killed the Rift Herald!",
    ]
    assert [e.type for e in events] == ["voidgrubs", "voidgrubs", "herald"]
    assert events[1].stats["blue"]["voidGrubs"] == 3
    assert events[2].side == "red"


def test_plates_are_frozen_at_minute_14(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(600), blue=grid_team(plates=3), red=grid_team(offset=5, plates=1)))
    assert game.current_stats()["blue"]["plates"] == 3
    game.update(make_frame(ts(840), blue=grid_team(plates=4), red=grid_team(offset=5, plates=1)))
    # Després del minut 14 GRID compta trams de vida de les torres: el valor no canvia.
    game.update(make_frame(ts(900), blue=grid_team(plates=10, towers=1), red=grid_team(offset=5, plates=6)))
    stats = game.current_stats()
    assert (stats["blue"]["plates"], stats["red"]["plates"]) == (4, 1)
    restored = Game.from_dict(json.loads(json.dumps(game.to_dict())))
    assert restored.plates == {"blue": 4, "red": 1}


def test_plates_unknown_without_grid_or_after_late_start(window, make_frame, deepcopy):
    game, _ = start(window)  # livestats: sense comptadors de plaques ni larves
    game.update(make_frame(ts(300)))
    assert "plates" not in game.current_stats()["blue"]
    assert "voidGrubs" not in game.current_stats()["blue"]
    late = deepcopy(window)
    late["frames"] = [{**make_frame(ts(1500), blue=grid_team(plates=12), red=grid_team(offset=5)), "clockSeconds": 1500}]
    game = Game.start("m1", "g1", late, 1)
    assert "plates" not in game.current_stats()["blue"]


def test_baron_buff_is_shown_while_active(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(1500), blue=grid_team(barons=1), red=grid_team(offset=5)))
    baron = game.drain_events()[-1]
    assert baron.type == "baron"
    assert baron.stats["blue"]["baronBuffUntil"] == 1680  # la notificació del baró ja el porta
    game.update(make_frame(ts(1560), blue=grid_team(barons=1, kills={1: 1}), red=grid_team(offset=5)))
    kill = game.drain_events()[-1]
    assert kill.stats["blue"]["baronBuffUntil"] == 1680
    assert "baronBuffUntil" not in kill.stats["red"]
    game.update(make_frame(ts(1680), blue=grid_team(barons=1, kills={1: 2}), red=grid_team(offset=5)))
    assert "baronBuffUntil" not in game.drain_events()[-1].stats["blue"]  # ja s'ha acabat


def test_elder_buff_and_roundtrip(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(2000), red=grid_team(offset=5, dragons=["ocean", "elder"])))
    events = game.drain_events()
    assert texts(events)[-1] == "GEN killed the Elder Dragon!"
    assert events[-1].stats["red"]["elderBuffUntil"] == 2150
    restored = Game.from_dict(json.loads(json.dumps(game.to_dict())))
    assert restored.current_stats()["red"]["elderBuffUntil"] == 2150


def test_late_start_does_not_start_buffs(window, make_frame, deepcopy):
    late = deepcopy(window)
    late["frames"] = [{**make_frame(ts(1800), blue=grid_team(barons=1)), "clockSeconds": 1800}]
    game = Game.start("m1", "g1", late, 1)
    assert "baronBuffUntil" not in game.current_stats()["blue"]


def test_baron_power_play_is_shown_and_announced_when_the_buff_ends(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(1500), blue=grid_team(barons=1, baronPowerPlays=[0]), red=grid_team(offset=5)))
    assert game.drain_events()[-1].stats["blue"]["baronPowerPlay"] == 0
    game.update(make_frame(ts(1560), blue=grid_team(barons=1, baronPowerPlays=[1250], kills={1: 1}), red=grid_team(offset=5)))
    kill = game.drain_events()[-1]
    assert kill.stats["blue"]["baronPowerPlay"] == 1250  # el valor actual, sota el temps del buff
    assert "baronPowerPlay" not in kill.stats["red"]
    game.update(make_frame(ts(1680), blue=grid_team(barons=1, baronPowerPlays=[2400], kills={1: 1}), red=grid_team(offset=5)))
    events = game.drain_events()
    assert texts(events) == ["T1's Baron power play: +2,400 gold."]
    assert events[0].type == "baron_power_play" and events[0].side == "blue"
    assert "baronPowerPlay" not in events[0].stats["blue"]
    # Només una vegada, i el segon baró fa servir la seva entrada.
    game.update(make_frame(ts(1700), blue=grid_team(barons=1, baronPowerPlays=[2400], kills={1: 2}), red=grid_team(offset=5)))
    assert "power play" not in " ".join(texts(game.drain_events()))
    game.update(make_frame(ts(2100), blue=grid_team(barons=2, baronPowerPlays=[2400, 300]), red=grid_team(offset=5)))
    assert game.current_stats()["blue"]["baronPowerPlay"] == 300


def test_baron_power_play_is_announced_before_the_end_of_the_game(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(1500), blue=grid_team(barons=1, baronPowerPlays=[0]), red=grid_team(offset=5)))
    game.update(make_frame(ts(1590), blue=grid_team(barons=1, baronPowerPlays=[3100]), red=grid_team(offset=5)))
    game.drain_events()
    from conftest import BLUE_ID

    game.finish(BLUE_ID)
    assert texts(game.drain_events()) == ["T1's Baron power play: +3,100 gold.", "T1 wins the game!"]


def test_baron_power_play_without_grid_values_is_silent(window, make_frame):
    game, _ = start(window)
    game.update(make_frame(ts(1500), blue=grid_team(barons=1), red=grid_team(offset=5)))
    game.update(make_frame(ts(1700), blue=grid_team(barons=1), red=grid_team(offset=5)))
    assert "power play" not in " ".join(texts(game.drain_events()))
    assert game.buffs.get("blue") == {}


def _map(x=1000, alive=True):
    return {"bounds": {"minX": 0, "minY": -300, "maxX": 15000, "maxY": 14700},
            "structures": [{"id": "blue-nexus", "type": "nexus", "side": "blue", "x": 1572, "y": 1678,
                            "destroyed": False, "health": 5500, "maxHealth": 5500}],
            "monsters": [{"id": "baron", "x": 5007, "y": 10471, "alive": alive}],
            "players": [{"playerId": "p1", "side": "blue", "x": x, "y": 2000, "alive": True}]}


def test_map_is_saved_and_sent_with_each_notification(window, make_frame, make_team):
    window = dict(window, map=_map(x=500))
    game, events = start(window)
    assert game.map["players"][0]["x"] == 500
    assert events[0].map is None and "map" not in events[0].to_firestore()  # l'inici no porta mapa

    game.update_map(_map(x=4000, alive=False))
    game.update(make_frame("2026-11-14T08:05:00.000Z", blue=make_team(kills={1: 1})))
    event = game.drain_events()[0]
    assert event.to_firestore()["map"]["players"][0]["x"] == 4000
    assert event.map["monsters"][0]["alive"] is False

    game.update_map(None)  # una lectura sense posicions no esborra el mapa
    assert game.map["players"][0]["x"] == 4000


def test_map_roundtrip(window):
    game, _ = start(dict(window, map=_map()))
    data = json.loads(json.dumps(game.to_dict()))
    assert Game.from_dict(data).map == game.map
    assert Game.from_dict({**data, "map": None}).map is None
