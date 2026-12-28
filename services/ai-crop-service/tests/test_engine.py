import itertools

import pytest

from app import rules
from app.engine import recommend
from app.model import Field, Inputs, LandType, PastSeason, Season, Soil, Suitability, WaterSource, Zone
from app.settings import ROOT

RULES = rules.load(ROOT / "rules" / "test-rules.json", True)


def run(season="YALA", year=2027, history=(), soil=None, rules=RULES, **field):
    values = {"version": 0, "landType": "HIGHLAND", "climaticZone": "DRY", "waterSource": "RAIN", **field}
    if soil is not None:
        values["latestSoil"] = Soil(testedOn="2026-01-01", **soil)
    past = [PastSeason(season=s, seasonYear=y, crops=crops) for s, y, crops in history]
    return recommend(rules, Inputs(season=season, seasonYear=year, field=Field(**values), cropHistory=past))


def crop(result, code):
    return next((item for item in result.crops if item.crop == code), None)


GOOD_HISTORY = [("MAHA", 2026, ["OTHER"]), ("YALA", 2026, ["NOT_CULTIVATED"])]


def test_removes_crops_that_do_not_fit_the_field_or_season():
    assert [c.crop for c in run().crops] == ["MAIZE", "GREEN_GRAM", "COWPEA", "GROUNDNUT", "TOMATO", "SESAME"]
    assert crop(run(season="MAHA"), "SESAME") is None
    assert crop(run(climaticZone="INTERMEDIATE"), "SESAME") is None
    assert crop(run(landType="PADDY_LAND"), "SESAME") is None
    assert crop(run(waterSource="MAJOR_SCHEME"), "SESAME") is None


def test_says_so_when_nothing_suits():
    only_sesame = RULES.model_copy(update={"crops": [c for c in RULES.crops if c.code == "SESAME"]})
    field = Field(version=0, landType="PADDY_LAND", climaticZone="WET", waterSource="RAIN")
    result = recommend(only_sesame, Inputs(season="MAHA", seasonYear=2026, field=field, cropHistory=[]))
    assert result.crops == []


@pytest.mark.parametrize(
    ("ph", "history", "suitability", "ph_reason", "rotation_reason"),
    [
        (6.0, ["OTHER"], "HIGH", "PH_IN_RANGE", "ROTATION_GOOD"),
        (5.5, ["OTHER"], "HIGH", "PH_IN_RANGE", "ROTATION_GOOD"),
        (7.5, ["OTHER"], "HIGH", "PH_IN_RANGE", "ROTATION_GOOD"),
        (5.49, ["OTHER"], "MEDIUM", "PH_OUT_OF_RANGE", "ROTATION_GOOD"),
        (7.51, ["OTHER"], "MEDIUM", "PH_OUT_OF_RANGE", "ROTATION_GOOD"),
        (6.0, ["MAIZE", "OTHER"], "MEDIUM", "PH_IN_RANGE", "ROTATION_REPEATS"),
        (9.0, ["MAIZE"], "LOW", "PH_OUT_OF_RANGE", "ROTATION_REPEATS"),
        (None, ["OTHER"], "MEDIUM", "PH_UNKNOWN", "ROTATION_GOOD"),
        (None, ["MAIZE"], "MEDIUM", "PH_UNKNOWN", "ROTATION_REPEATS"),
        (6.0, None, "HIGH", "PH_IN_RANGE", "ROTATION_NOT_CHECKED"),
    ],
)
def test_rates_ph_and_rotation(ph, history, suitability, ph_reason, rotation_reason):
    past = [] if history is None else [("MAHA", 2026, history)]
    maize = crop(run(soil={"ph": ph, "nitrogen": 50}, history=past), "MAIZE")
    assert maize.suitability == suitability
    assert ph_reason in maize.reasons
    assert rotation_reason in maize.reasons


def test_s1_8_without_soil_values_nothing_is_high():
    result = run(history=GOOD_HISTORY)
    assert result.crops
    assert Suitability.HIGH not in {c.suitability for c in result.crops}
    assert result.missingInputs == ["PH", "NITROGEN", "PHOSPHORUS", "POTASSIUM"]


def test_a_crop_without_a_ph_rule_is_medium_at_most():
    tomato = crop(run(soil={"ph": 6}, history=GOOD_HISTORY), "TOMATO")
    assert tomato.suitability == "MEDIUM"
    assert "PH_RULE_MISSING" in tomato.reasons


@pytest.mark.parametrize(
    ("season", "year", "history", "reason"),
    [
        # Groundnut looks back two seasons. Maha starts after Yala in the same year.
        ("YALA", 2027, [("MAHA", 2026, ["OTHER"]), ("YALA", 2026, ["GROUNDNUT"])], "ROTATION_REPEATS"),
        ("YALA", 2027, [("MAHA", 2026, ["GROUNDNUT"])], "ROTATION_REPEATS"),
        ("YALA", 2027, [("MAHA", 2026, ["OTHER"])], "ROTATION_NOT_CHECKED"),
        ("YALA", 2027, [*GOOD_HISTORY, ("MAHA", 2025, ["GROUNDNUT"])], "ROTATION_GOOD"),
        ("MAHA", 2026, [("YALA", 2026, ["OTHER"]), ("MAHA", 2025, ["GROUNDNUT"])], "ROTATION_REPEATS"),
        (
            "MAHA",
            2026,
            [("MAHA", 2026, ["GROUNDNUT"]), ("YALA", 2027, ["GROUNDNUT"])],
            "ROTATION_NOT_CHECKED",
        ),
    ],
)
def test_rotation_looks_at_the_seasons_just_before(season, year, history, reason):
    groundnut = RULES.model_copy(update={"crops": [c for c in RULES.crops if c.code == "GROUNDNUT"]})
    result = run(season=season, year=year, history=history, soil={"ph": 6}, rules=groundnut)
    assert reason in crop(result, "GROUNDNUT").reasons
    assert ("CROP_HISTORY" in result.missingInputs) == (reason == "ROTATION_NOT_CHECKED")


def test_nutrients_add_advice_and_never_change_the_rating():
    low = run(landType="PADDY_LAND", soil={"ph": 6, "nitrogen": 19.9, "phosphorus": 9, "potassium": 0})
    enough = run(landType="PADDY_LAND", soil={"ph": 6, "nitrogen": 20, "phosphorus": 10, "potassium": 80})
    assert crop(low, "PADDY").advice == ["LOW_NITROGEN", "LOW_PHOSPHORUS", "LOW_POTASSIUM"]
    assert crop(enough, "PADDY").advice == []
    assert [(c.crop, c.suitability) for c in low.crops] == [(c.crop, c.suitability) for c in enough.crops]


def test_crops_with_the_same_rating_share_a_rank():
    history = [("MAHA", 2026, ["COWPEA"]), ("YALA", 2026, ["OTHER"])]
    result = run(soil={"ph": 7.2}, history=history)
    assert [(c.crop, c.suitability, c.rank) for c in result.crops] == [
        ("MAIZE", "HIGH", 1),
        ("SESAME", "HIGH", 1),
        ("GREEN_GRAM", "MEDIUM", 2),
        ("GROUNDNUT", "MEDIUM", 2),
        ("TOMATO", "MEDIUM", 2),
        ("COWPEA", "LOW", 3),
    ]


def test_sources_are_the_claims_of_the_rules_that_were_used():
    maize = crop(run(), "MAIZE")
    assert maize.sources == ["C-901"]
    maize = crop(run(soil={"ph": 6, "nitrogen": 5}, history=GOOD_HISTORY), "MAIZE")
    assert maize.sources == ["C-901", "C-902", "C-903", "C-904"]


def test_s1_9_and_s1_10_every_combination_is_repeatable_and_explained():
    soils = [None, {"ph": 4}, {"ph": 6.5, "nitrogen": 1, "phosphorus": 1, "potassium": 1}]
    histories = [(), GOOD_HISTORY, [("MAHA", 2026, ["MAIZE", "CHILLI"])]]
    shown = 0
    for land, zone, water, season, soil, history in itertools.product(
        LandType, Zone, WaterSource, Season, soils, histories
    ):
        field = {"landType": land, "climaticZone": zone, "waterSource": water}
        result = run(season=season, soil=soil, history=history, **field)
        assert result == run(season=season, soil=soil, history=history, **field)
        ranks = [c.rank for c in result.crops]
        assert ranks == sorted(ranks) and set(ranks) == set(range(1, len(set(ranks)) + 1))
        for item in result.crops:
            shown += 1
            assert len(item.reasons) >= 5 and item.sources
    assert shown > 300
