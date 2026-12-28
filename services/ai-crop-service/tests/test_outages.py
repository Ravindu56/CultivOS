"""Deleted fields, and what happens when Kafka or the database is away."""

import json
import time
from uuid import uuid4

from conftest import wait_until

TOOLS = "/opt/kafka/bin"
SERVER = "--bootstrap-server localhost:9094"


def send(kafka, content: str, key="key"):
    line = f"{key}|{content}".replace("'", "")
    command = f"echo '{line}' | {TOOLS}/kafka-console-producer.sh {SERVER} --topic field.deleted "
    command += "--property parse.key=true --property key.separator='|'"
    result = kafka.exec(["sh", "-c", command])
    assert result.exit_code == 0, result.output


def deleted(field):
    return json.dumps(
        {"eventId": str(uuid4()), "fieldId": field, "version": 1, "occurredAt": "2026-01-01T00:00:00Z"}
    )


def is_deleted(query, field):
    return bool(query("SELECT 1 FROM recommendation.deleted_field WHERE field_id = :id", id=field))


def test_a_deleted_field_loses_its_recommendations(api, kafka, query):
    field, other = api.new_field(), api.new_field()
    api.create(field)
    api.create(other)
    event = deleted(field)
    send(kafka, event)
    wait_until(lambda: is_deleted(query, field))
    send(kafka, event)  # An event can arrive twice.

    assert api.list(field).json()["total"] == 0
    assert api.list(other).json()["total"] == 1
    # field-service still answers here, as if it had replied just before the deletion.
    assert api.create(field).status_code == 404
    assert api.list(field).json()["total"] == 0


def test_an_unreadable_event_is_set_aside(api, kafka, query):
    key = str(uuid4())
    send(kafka, "not json", key)
    field = api.new_field()
    send(kafka, deleted(field))
    wait_until(lambda: is_deleted(query, field))
    dead = kafka.exec(
        f"{TOOLS}/kafka-console-consumer.sh {SERVER} --topic field.deleted.dlt --from-beginning "
        "--timeout-ms 5000 --property print.key=true"
    ).output.decode()
    assert f"{key}\tnot json" in dead


def test_the_database_goes_away_and_comes_back(api, kafka, postgres, query):
    field = api.new_field()
    api.create(field)
    docker = postgres.get_wrapped_container()
    docker.pause()
    try:
        send(kafka, deleted(field))
        for attempt in (
            lambda: api.list(field),
            lambda: api.create(field),
            lambda: api.raw("GET", "/health"),
        ):
            start = time.monotonic()
            response = attempt()
            assert response.status_code == 503, response.text
            assert time.monotonic() - start < 7
    finally:
        docker.unpause()
    wait_until(lambda: is_deleted(query, field), 40)
    assert api.raw("GET", "/health").status_code == 200
    assert api.list(field).json()["total"] == 0
