"""Values shared by the rules, the engine and the API. The names match the API contract."""

from datetime import date
from enum import StrEnum

from pydantic import BaseModel


class Crop(StrEnum):
    """In the order in which crops with the same rating are listed."""

    PADDY = "PADDY"
    MAIZE = "MAIZE"
    GREEN_GRAM = "GREEN_GRAM"
    COWPEA = "COWPEA"
    GROUNDNUT = "GROUNDNUT"
    CHILLI = "CHILLI"
    BIG_ONION = "BIG_ONION"
    TOMATO = "TOMATO"
    SESAME = "SESAME"


class Season(StrEnum):
    MAHA = "MAHA"
    YALA = "YALA"


class LandType(StrEnum):
    PADDY_LAND = "PADDY_LAND"
    HIGHLAND = "HIGHLAND"


class Zone(StrEnum):
    WET = "WET"
    INTERMEDIATE = "INTERMEDIATE"
    DRY = "DRY"


class WaterSource(StrEnum):
    RAIN = "RAIN"
    MAJOR_SCHEME = "MAJOR_SCHEME"
    TANK_OR_ANICUT = "TANK_OR_ANICUT"
    WELL_OR_PUMP = "WELL_OR_PUMP"


class Nutrient(StrEnum):
    NITROGEN = "nitrogen"
    PHOSPHORUS = "phosphorus"
    POTASSIUM = "potassium"


class Suitability(StrEnum):
    HIGH = "HIGH"
    MEDIUM = "MEDIUM"
    LOW = "LOW"


class Soil(BaseModel):
    testedOn: date
    ph: float | None = None
    nitrogen: float | None = None
    phosphorus: float | None = None
    potassium: float | None = None


class Field(BaseModel):
    """What the rules need to know about a field. The name and boundary are left out on purpose."""

    version: int
    landType: LandType
    climaticZone: Zone
    waterSource: WaterSource
    latestSoil: Soil | None = None


class PastSeason(BaseModel):
    season: Season
    seasonYear: int
    crops: list[str]
    """Crop codes, and also OTHER and NOT_CULTIVATED."""


class Inputs(BaseModel):
    season: Season
    seasonYear: int
    field: Field
    cropHistory: list[PastSeason]


class CropResult(BaseModel):
    crop: Crop
    names: dict[str, str]
    rank: int
    suitability: Suitability
    reasons: list[str]
    advice: list[str]
    sources: list[str]


class Result(BaseModel):
    """Holds codes only. Text is added in the reader's language."""

    missingInputs: list[str]
    crops: list[CropResult]
