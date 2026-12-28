import json
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from uuid import uuid4
from zoneinfo import ZoneInfo

import pytest
from conftest import DROPPED, KEY, StandIn, make_token
from cryptography.hazmat.primitives.asymmetric import rsa

from app.auth import TokenChecker
from app.errors import ApiError

HISTORY = [{"season": "MAHA", "seasonYear": 2026, "crops": ["MAIZE"]}]
THIS_YEAR = datetime.now(ZoneInfo("Asia/Colombo")).year


def test_recommends_crops_with_reasons(api, query):
    field = api.new_field(HISTORY, {"ph": 6.5, "nitrogen": 5})
    response = api.create(field)
    assert response.status_code == 201
    result = response.json()
    assert result["fieldId"] == field
    assert (result["season"], result["seasonYear"]) == ("YALA", 2027)
    assert result["engine"] == {"type": "RULES", "version": "TEST-1", "testData": True}
    assert result["missingInputs"] == ["PHOSPHORUS", "POTASSIUM", "CROP_HISTORY"]
    maize = next(crop for crop in result["crops"] if crop["crop"] == "MAIZE")
    assert maize["suitability"] == "MEDIUM"  # S1-18: grown last season
    assert {
        "code": "ROTATION_REPEATS",
        "text": "Not advised straight after the crops grown recently",
    } in maize["reasons"]
    assert maize["advice"][0]["code"] == "LOW_NITROGEN"

    saved = query("SELECT * FROM recommendation.recommendation WHERE id = :id", id=result["id"])[0]
    assert str(saved.owner_id) == api.farmer
    assert "Private name" not in json.dumps(saved.inputs) and "boundary" not in saved.inputs["field"]
    assert "Not advised" not in json.dumps(saved.result), "text is added when read"


def test_s1_9_the_same_inputs_give_the_same_result(api):
    field = api.new_field(HISTORY, {"ph": 6.5})
    first, second = api.create(field).json(), api.create(field).json()
    assert first["id"] != second["id"]
    assert first["crops"] == second["crops"]


def test_s1_10_saved_results_are_read_in_any_language(api):
    field = api.new_field(HISTORY, {"ph": 6.5})
    api.create(field, language="si")
    texts = {}
    for language, name in {"en": "Maize", "si": "බඩ ඉරිඟු", "ta": "சோளம்"}.items():
        crops = api.list(field, language=language).json()["items"][0]["crops"]
        assert next(crop for crop in crops if crop["crop"] == "MAIZE")["name"] == name
        assert all(crop["reasons"] and all(reason["text"] for reason in crop["reasons"]) for crop in crops)
        texts[language] = crops[0]["reasons"][0]["text"]
    assert len(set(texts.values())) == 3


def test_an_old_result_keeps_what_it_was_based_on(api):
    field = api.new_field(HISTORY, {"ph": 6.5})
    before = api.create(field).json()
    api._fields.answers[field][1]["landType"] = "PADDY_LAND"
    after = api.create(field).json()
    assert {c["crop"] for c in before["crops"]} != {c["crop"] for c in after["crops"]}
    assert api.list(field).json() == {"items": [after, before], "total": 2}


def test_lists_in_pages(api):
    field = api.new_field()
    ids = [api.create(field).json()["id"] for _ in range(3)][::-1]
    assert [r["id"] for r in api.list(field, size=2).json()["items"]] == ids[:2]
    assert [r["id"] for r in api.list(field, size=2, page=1).json()["items"]] == ids[2:]
    assert api.list(field, page=10**30).json() == {"items": [], "total": 3}
    assert api.list(api.new_field()).json() == {"items": [], "total": 0}


def test_s1_7_another_farmers_field_is_not_found(api):
    field = api.new_field()
    api.create(field)
    stranger = str(uuid4())
    foreign = api.create(field, user=stranger)
    missing = api.create(str(uuid4()), user=stranger)
    assert foreign.status_code == missing.status_code == 404
    assert foreign.json()["message"] == missing.json()["message"]
    assert api.list(field, user=stranger).status_code == 404


def test_a_new_owner_does_not_see_the_results_of_the_previous_one(api):
    field = api.new_field()
    api.create(field)
    new_owner = str(uuid4())
    api._fields.answers[field] = (new_owner, api._fields.answers[field][1])
    assert api.list(field, user=new_owner).json() == {"items": [], "total": 0}


@pytest.mark.parametrize(
    ("changes", "name"),
    [
        ({"fieldId": None}, "fieldId"),
        ({"fieldId": "x"}, "fieldId"),
        ({"season": None}, "season"),
        ({"season": "SPRING"}, "season"),
        ({"seasonYear": None}, "seasonYear"),
        ({"seasonYear": "2027"}, "seasonYear"),
        ({"seasonYear": 2026.5}, "seasonYear"),
        ({"seasonYear": 2025}, "seasonYear"),
        ({"seasonYear": THIS_YEAR + 2}, "seasonYear"),
    ],
)
def test_explains_which_value_is_wrong(api, changes, name):
    body = {"fieldId": api.new_field(), "season": "YALA", "seasonYear": 2027, **changes}
    response = api.call("POST", json={key: value for key, value in body.items() if value is not None})
    assert response.status_code == 400
    assert [error["field"] for error in response.json()["errors"]] == [name]


@pytest.mark.parametrize("content", ["", "{", "[]", "null", "\ud83d".encode("utf-8", "surrogatepass")])
def test_refuses_a_broken_body(api, content):
    headers = {"Authorization": f"Bearer {make_token(api.farmer)}", "Content-Type": "application/json"}
    response = api.raw("POST", "/api/v1/recommendations", content=content, headers=headers)
    assert response.status_code == 400
    assert response.json()["status"] == 400


@pytest.mark.parametrize("query", [{"page": -1}, {"size": 0}, {"size": 101}, {"page": "x"}])
def test_refuses_a_wrong_page(api, query):
    response = api.list(api.new_field(), **query)
    assert response.status_code == 400
    assert response.json()["errors"][0]["field"] in query


@pytest.mark.parametrize(
    "changes",
    [
        {"exp": int(time.time()) - 120},
        {"exp": None},
        {"iss": "http://other.test"},
        {"aud": "other"},
        {"aud": None},
        {"cultivos_id": None},
        {"cultivos_id": "7"},
        {"cultivos_id": 7},
        {"key": rsa.generate_private_key(public_exponent=65537, key_size=2048)},
    ],
)
def test_refuses_a_bad_token(api, changes):
    token = make_token(api.farmer, **{"key": KEY, **changes})
    response = api.call("GET", token=token, params={"fieldId": str(uuid4())})
    assert response.status_code == 401


@pytest.mark.parametrize("problem", ["stopped", "error", "not JSON"])
def test_a_problem_with_the_keys_does_not_sign_the_farmer_out(settings, problem):
    keys = StandIn("")
    checker = TokenChecker(settings.model_copy(update={"jwt_keys_url": f"{keys.url}/jwks"}))
    token = make_token(uuid4())
    if problem == "stopped":
        keys.stop()
    elif problem == "error":
        keys.failures = [500]
    else:
        keys.broken = "<html>"
    with pytest.raises(ApiError) as raised:
        checker.check(token)
    assert raised.value.status == 503
    if problem != "stopped":
        keys.broken = None
        assert checker.check(token)
        keys.stop()


@pytest.mark.parametrize("header", [None, "Bearer", "Bearer nonsense", "Basic abc", "Bearer a.b.c"])
def test_refuses_a_missing_or_unreadable_token(api, header):
    headers = {"Authorization": header} if header else {}
    response = api.raw("GET", f"/api/v1/recommendations?fieldId={uuid4()}", headers=headers)
    assert response.status_code == 401
    assert response.json()["message"] == "Sign in again"


@pytest.mark.parametrize("name", ["_fields", "_histories"])
class TestAnotherServiceFails:
    """If the field or its crop history cannot be read, the response is 503 and nothing is saved."""

    def refuses(self, api, field):
        response = api.create(field)
        assert response.status_code == 503
        return response

    def test_stopped(self, api, name):
        field = api.new_field()
        service = getattr(api, name)
        service.stop()
        try:
            self.refuses(api, field)
        finally:
            service.start()
        assert api.list(field).json()["total"] == 0
        assert api.create(field).status_code == 201

    @pytest.mark.parametrize("failure", [503, DROPPED])
    def test_tries_once_more(self, api, name, failure):
        field = api.new_field()
        service = getattr(api, name)
        service.failures = [failure, failure]
        self.refuses(api, field)
        assert service.requests == 2
        service.failures = [failure]
        assert api.create(field).status_code == 201

    @pytest.mark.parametrize("status", [500, 401, 403, 429])
    def test_other_errors_are_not_repeated(self, api, name, status):
        service = getattr(api, name)
        field = api.new_field()
        service.failures = [status]
        self.refuses(api, field)
        assert service.requests == 1

    @pytest.mark.parametrize("answer", ["", "null", "not json", '{"id": 1}', '[{"season": "X"}]'])
    def test_an_unreadable_answer(self, api, name, answer):
        field = api.new_field()
        getattr(api, name).broken = answer
        self.refuses(api, field)

    def test_a_slow_answer_stops_after_three_seconds(self, api, name):
        field = api.new_field()
        getattr(api, name).delay = 5
        start = time.monotonic()
        self.refuses(api, field)
        assert 2.9 < time.monotonic() - start < 4.5


def test_health_is_public_and_other_paths_use_the_shared_error(api):
    assert api.raw("GET", "/health").json() == {"status": "UP"}
    for method, path, status in (
        ("GET", "/docs", 404),
        ("GET", "/openapi.json", 404),
        ("PUT", "/health", 405),
    ):
        response = api.raw(method, path)
        assert response.status_code == status
        assert response.json()["status"] == status and response.json()["errors"] == []


def test_handles_many_requests_at_once(api):
    field = api.new_field(HISTORY, {"ph": 6.5})
    with ThreadPoolExecutor(20) as pool:
        statuses = list(pool.map(lambda _: api.create(field).status_code, range(60)))
    assert statuses == [201] * 60
    assert api.list(field).json()["total"] == 60
