import copy
import json

import pytest
from pydantic import ValidationError

from app import rules
from app.main import create_app
from app.model import Crop, LandType, Nutrient, Season, WaterSource, Zone
from app.settings import ROOT, Settings
from app.texts import LANGUAGES, TEXTS, choose_language

TEST_RULES = ROOT / "rules" / "test-rules.json"
VALID = json.loads(TEST_RULES.read_text(encoding="utf-8"))


def load(tmp_path, content, allow=True):
    path = tmp_path / "rules.json"
    path.write_text(content if isinstance(content, str) else json.dumps(content), encoding="utf-8")
    return rules.load(path, allow)


def test_the_service_refuses_to_start_with_test_rules_unless_allowed():
    with pytest.raises(rules.RulesNotAllowed, match="ALLOW_TEST_RULES"):
        create_app(Settings(allow_test_rules=False))


def test_real_rules_do_not_need_the_setting(tmp_path):
    real = json.loads(json.dumps(VALID).replace("C-90", "C-10"))
    assert load(tmp_path, {**real, "testData": False}, allow=False).testData is False


def test_s1_11_every_rule_names_its_source():
    for crop in rules.load(TEST_RULES, True).crops:
        claims = crop.claims
        assert claims.landTypes and claims.zones and claims.seasons and claims.waterSources
        for rule in ("ph", "rotation", "nutrients"):
            assert (getattr(crop, rule) is None) == (getattr(claims, rule) is None)


def _without(*path):
    def change(content):
        for part in path[:-1]:
            content = content[part]
        del content[path[-1]]

    return change


def _with(value, *path):
    def change(content):
        for part in path[:-1]:
            content = content[part]
        content[path[-1]] = value

    return change


@pytest.mark.parametrize(
    "change",
    [
        _without("version"),
        _without("testData"),
        _with([], "crops"),
        _with("RICE", "crops", 0, "code"),
        _with("MAIZE", "crops", 0, "code"),
        _without("crops", 0, "names", "ta"),
        _with(" ", "crops", 0, "names", "si"),
        _with([], "crops", 0, "zones"),
        _with(["DRY", "DRY"], "crops", 0, "zones"),
        _with(["MOON"], "crops", 0, "zones"),
        _with({"min": 7, "max": 5}, "crops", 0, "ph"),
        _with({"min": 5, "max": 15}, "crops", 0, "ph"),
        _with(0, "crops", 1, "rotation", "seasons"),
        _with({}, "crops", 0, "nutrients"),
        _with({"iron": {"lowBelow": 1}}, "crops", 0, "nutrients"),
        _without("crops", 0, "claims", "zones"),
        _without("crops", 0, "claims", "ph"),
        _without("crops", 1, "rotation"),
        _with("901", "crops", 0, "claims", "zones"),
        _with(False, "testData"),
        _with(1, "crops", 0, "surprise"),
    ],
)
def test_refuses_an_invalid_file(tmp_path, change):
    content = copy.deepcopy(VALID)
    change(content)
    with pytest.raises(ValidationError):
        load(tmp_path, content)


def test_refuses_a_file_that_is_not_json(tmp_path):
    with pytest.raises(ValidationError):
        load(tmp_path, "{")


def test_every_code_has_text_in_every_language():
    codes = {f"SUITS_{value}" for kind in (LandType, Zone, Season, WaterSource) for value in kind}
    codes |= {"PH_IN_RANGE", "PH_OUT_OF_RANGE", "PH_UNKNOWN", "PH_RULE_MISSING"}
    codes |= {"ROTATION_GOOD", "ROTATION_REPEATS", "ROTATION_NOT_CHECKED"}
    codes |= {f"LOW_{nutrient.name}" for nutrient in Nutrient}
    assert set(TEXTS) == codes
    for texts in TEXTS.values():
        assert tuple(texts) == LANGUAGES and all(text.strip() for text in texts.values())


def test_test_rules_cover_every_crop():
    assert [crop["code"] for crop in VALID["crops"]] == list(Crop)


@pytest.mark.parametrize(
    ("header", "language"),
    [
        (None, "en"),
        ("", "en"),
        ("si", "si"),
        ("ta-LK,en;q=0.5", "ta"),
        ("en;q=0.2, si;q=0.9", "si"),
        ("fr, ta;q=0.1", "ta"),
        ("fr", "en"),
        ("si;q=0", "en"),
        ("si;q=x", "en"),
        ("*", "en"),
    ],
)
def test_chooses_the_language(header, language):
    assert choose_language(header) == language
