"""Rates crops with transparent rules. The same inputs and rules always give the same result."""

from app.model import Crop, CropResult, Inputs, Nutrient, Result, Season, Soil, Suitability
from app.rules import CropRules, RuleFile

LEVELS = [Suitability.HIGH, Suitability.MEDIUM, Suitability.LOW]
ORDER = {crop: position for position, crop in enumerate(Crop)}


def recommend(rules: RuleFile, inputs: Inputs) -> Result:
    results = [_rate(crop, inputs) for crop in rules.crops if _is_possible(crop, inputs)]
    results.sort(key=lambda result: (LEVELS.index(result.suitability), ORDER[result.crop]))
    levels = sorted({LEVELS.index(result.suitability) for result in results})
    for result in results:
        result.rank = levels.index(LEVELS.index(result.suitability)) + 1
    return Result(missingInputs=_missing_inputs(inputs, results), crops=results)


def _is_possible(crop: CropRules, inputs: Inputs) -> bool:
    field = inputs.field
    return (
        field.landType in crop.landTypes
        and field.climaticZone in crop.zones
        and inputs.season in crop.seasons
        and field.waterSource in crop.waterSources
    )


def _rate(crop: CropRules, inputs: Inputs) -> CropResult:
    field = inputs.field
    soil = field.latestSoil or Soil.model_construct()
    reasons = [
        f"SUITS_{value}" for value in (field.landType, field.climaticZone, inputs.season, field.waterSource)
    ]
    claims = crop.claims
    sources = {claims.landTypes, claims.zones, claims.seasons, claims.waterSources}
    level = 0
    best = 0

    if crop.ph is None:
        reasons.append("PH_RULE_MISSING")
        best = 1
    elif soil.ph is None:
        reasons.append("PH_UNKNOWN")
        best = 1
    else:
        sources.add(claims.ph)
        if crop.ph.min <= soil.ph <= crop.ph.max:
            reasons.append("PH_IN_RANGE")
        else:
            reasons.append("PH_OUT_OF_RANGE")
            level += 1

    if crop.rotation is not None:
        rotation = _check_rotation(crop, inputs)
        reasons.append(rotation)
        if rotation != "ROTATION_NOT_CHECKED":
            sources.add(claims.rotation)
        if rotation == "ROTATION_REPEATS":
            level += 1

    advice = []
    for nutrient, limit in sorted(
        (crop.nutrients or {}).items(), key=lambda item: list(Nutrient).index(item[0])
    ):
        value = getattr(soil, nutrient)
        if value is not None:
            sources.add(claims.nutrients)
            if value < limit.lowBelow:
                advice.append(f"LOW_{nutrient.name}")

    return CropResult(
        crop=crop.code,
        names=crop.names.model_dump(),
        rank=1,
        suitability=LEVELS[min(max(level, best), len(LEVELS) - 1)],
        reasons=reasons,
        advice=advice,
        sources=sorted(sources),
    )


def _check_rotation(crop: CropRules, inputs: Inputs) -> str:
    now = _position(inputs.season, inputs.seasonYear)
    history = {_position(past.season, past.seasonYear): past.crops for past in inputs.cropHistory}
    recent = [history.get(now - back) for back in range(1, crop.rotation.seasons + 1)]
    if any(set(crop.rotation.avoidAfter) & set(crops) for crops in recent if crops is not None):
        return "ROTATION_REPEATS"
    return "ROTATION_NOT_CHECKED" if None in recent else "ROTATION_GOOD"


def _position(season: Season, year: int) -> int:
    """Seasons in the order they happen. Maha starts after Yala in the same year."""
    return 2 * year + (season == Season.MAHA)


def _missing_inputs(inputs: Inputs, results: list[CropResult]) -> list[str]:
    soil = inputs.field.latestSoil or Soil.model_construct()
    missing = [name.upper() for name in ("ph", *Nutrient) if getattr(soil, name) is None]
    if not inputs.cropHistory or any("ROTATION_NOT_CHECKED" in result.reasons for result in results):
        missing.append("CROP_HISTORY")
    return missing
