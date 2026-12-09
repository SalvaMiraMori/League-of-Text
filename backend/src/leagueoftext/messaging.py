"""Notificacions push per *topic* de Firebase Cloud Messaging.

Cada partit és un *topic* (l'id del partit), i també ho són cada equip (``team-<id>``) i cada
competició (``competition-<id>``). L'app se subscriu al del partit, l'equip o la competició que
segueix l'usuari. Cada avís s'envia **un sol cop** amb una condició de FCM
(``'3012986' in topics || 'team-47351' in topics || …``): un dispositiu que segueix el partit i
també un dels equips el rep una sola vegada.

S'envien missatges de dades perquè l'app decideixi com mostrar-los (i pugui obrir directament el
partit en tocar la notificació).
"""
from __future__ import annotations

import logging
import re
import time

from firebase_admin import messaging

from . import store

log = logging.getLogger(__name__)

MAX_ATTEMPTS = 3

#: Una condició de FCM admet com a molt 5 *topics* (partit + 2 equips + competició = 4).
MAX_CONDITION_TOPICS = 5

_TOPIC_CHARS = re.compile(r"[^a-zA-Z0-9\-_.~%]")


def team_topic(team_id: str) -> str:
    return "team-" + _TOPIC_CHARS.sub("_", str(team_id))


def competition_topic(competition_id: str) -> str:
    return "competition-" + _TOPIC_CHARS.sub("_", str(competition_id))


def match_topics(match) -> list[str]:
    """*Topics* que han de rebre els avisos d'un partit: el partit, els seus equips i la competició."""
    if match is None:
        return []
    topics = [str(match.match_id)]
    topics += [team_topic(t.id) for t in match.teams if t.id and t.code.upper() != "TBD"]
    if match.competition_id:
        topics.append(competition_topic(match.competition_id))
    return list(dict.fromkeys(topics))[:MAX_CONDITION_TOPICS]


def _target(match_id: str, topics: list[str] | None) -> dict:
    """``topic=`` si només hi ha el del partit; si no, ``condition=`` amb tots."""
    names = list(dict.fromkeys([str(match_id), *(topics or [])]))[:MAX_CONDITION_TOPICS]
    if len(names) == 1:
        return {"topic": names[0]}
    return {"condition": " || ".join(f"'{name}' in topics" for name in names)}


def send(
    match_id: str,
    title: str,
    body: str,
    *,
    game_id: str | None = None,
    event_type: str = "match",
    topics: list[str] | None = None,
) -> bool:
    store.ensure_app()
    data = {"matchId": match_id, "title": title, "text": body, "type": event_type}
    if game_id:
        data["gameId"] = game_id
    message = messaging.Message(
        data=data,
        android=messaging.AndroidConfig(priority="high", ttl=600),
        **_target(match_id, topics),
    )
    for attempt in range(1, MAX_ATTEMPTS + 1):
        try:
            message_id = messaging.send(message)
            log.info("Notificació enviada (%s): %s", message_id, title)
            return True
        except Exception as exc:  # noqa: BLE001 - firebase-admin llança diversos tipus
            log.warning("Error enviant la notificació (intent %d/%d): %s", attempt, MAX_ATTEMPTS, exc)
            time.sleep(attempt)
    return False


def send_game_events(events, match_id: str, game_id: str, topics: list[str] | None = None) -> None:
    """Envia tots els esdeveniments d'una execució en una sola crida (``send_each``)."""
    if not events:
        return
    store.ensure_app()
    target = _target(match_id, topics)
    messages = [
        messaging.Message(
            **target,
            data={
                "matchId": match_id,
                "gameId": game_id,
                "title": event.push_title(),
                "text": event.push_body(),
                "type": event.type,
            },
            android=messaging.AndroidConfig(priority="high", ttl=600),
        )
        for event in events
    ]
    for chunk_start in range(0, len(messages), 500):
        chunk = messages[chunk_start:chunk_start + 500]
        try:
            response = messaging.send_each(chunk)
        except Exception as exc:  # noqa: BLE001
            log.warning("send_each ha fallat (%s); s'envien d'un en un", exc)
            for message in chunk:
                send(match_id, message.data["title"], message.data["text"], game_id=game_id,
                     event_type=message.data["type"], topics=topics)
            continue
        if response.failure_count:
            log.warning("%d notificacions no s'han pogut enviar", response.failure_count)
