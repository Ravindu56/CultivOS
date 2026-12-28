"""The file with crop rules. The service refuses to start when it is not valid."""

import re
from pathlib import Path
from typing import Annotated

from pydantic import AfterValidator, BaseModel, ConfigDict, StringConstraints, model_validator
from pydantic import Field as Limit

from app.model import Crop, LandType, Nutrient, Season, WaterSource, Zone

Text = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1)]
ClaimId = Annotated[str, StringConstraints(pattern=r"^C-[0-9]{3,}$")]
RESERVED_FOR_TESTS = re.compile(r"^C-9[0-9]{2}$")


def _each_once[T](values: list[T]) -> list[T]:
    if len(set(values)) < len(values):
        raise ValueError("list each value once")
    return values


type Some[T] = Annotated[list[T], Limit(min_length=1), AfterValidator(_each_once)]


class _Part(BaseModel):
    model_config = ConfigDict(extra="forbid", frozen=True)


class Names(_Part):
    en: Text
    si: Text
    ta: Text


class PhRange(_Part):
    min: Annotated[float, Limit(ge=0, le=14)]
    max: Annotated[float, Limit(ge=0, le=14)]

    @model_validator(mode="after")
    def _in_order(self):
        if self.min >= self.max:
            raise ValueError("min must be below max")
        return self


class Rotation(_Part):
    avoidAfter: Some[Crop]
    seasons: Annotated[int, Limit(ge=1, le=10)]


class NutrientLimit(_Part):
    lowBelow: Annotated[float, Limit(gt=0)]


class Claims(_Part):
    """The knowledge base claim behind each rule."""

    landTypes: ClaimId
    zones: ClaimId
    seasons: ClaimId
    waterSources: ClaimId
    ph: ClaimId | None = None
    rotation: ClaimId | None = None
    nutrients: ClaimId | None = None


class CropRules(_Part):
    code: Crop
    names: Names
    landTypes: Some[LandType]
    zones: Some[Zone]
    seasons: Some[Season]
    waterSources: Some[WaterSource]
    ph: PhRange | None = None
    rotation: Rotation | None = None
    nutrients: Annotated[dict[Nutrient, NutrientLimit], Limit(min_length=1)] | None = None
    claims: Claims

    @model_validator(mode="after")
    def _names_a_source_for_every_rule(self):
        for rule in ("ph", "rotation", "nutrients"):
            if (getattr(self, rule) is None) != (getattr(self.claims, rule) is None):
                raise ValueError(f"{self.code}: {rule} needs both a rule and a claim, or neither")
        return self


class RuleFile(_Part):
    version: Text
    testData: bool
    crops: Annotated[list[CropRules], Limit(min_length=1)]

    @model_validator(mode="after")
    def _is_consistent(self):
        _each_once([crop.code for crop in self.crops])
        for crop in self.crops:
            for claim in crop.claims.model_dump(exclude_none=True).values():
                if not self.testData and RESERVED_FOR_TESTS.match(claim):
                    raise ValueError(f"{crop.code}: {claim} is reserved for tests")
        return self


class RulesNotAllowed(Exception):
    pass


def load(path: Path, allow_test_rules: bool) -> RuleFile:
    rules = RuleFile.model_validate_json(path.read_text(encoding="utf-8"))
    if rules.testData and not allow_test_rules:
        raise RulesNotAllowed(f"{path.name} holds invented test rules. Set ALLOW_TEST_RULES=true to use them")
    return rules
