import asyncio
from datetime import UTC, datetime
from typing import Annotated
from uuid import UUID, uuid4
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Header, Query, Request
from pydantic import BaseModel
from pydantic import Field as Limit

from app import engine
from app.auth import SignedIn
from app.errors import ApiError, invalid
from app.model import Inputs, Result, Season
from app.texts import choose_language, message

SRI_LANKA = ZoneInfo("Asia/Colombo")
FIRST_YEAR = 2026

router = APIRouter()
Language = Annotated[str | None, Header(alias="Accept-Language")]


class NewRecommendation(BaseModel):
    fieldId: UUID
    season: Season
    seasonYear: Annotated[int, Limit(strict=True)]


@router.post("/api/v1/recommendations", status_code=201)
async def create(
    request: Request, caller: SignedIn, body: NewRecommendation, accept_language: Language = None
):
    if not FIRST_YEAR <= body.seasonYear <= datetime.now(SRI_LANKA).year + 1:
        raise invalid("seasonYear", f"Choose a year from {FIRST_YEAR} to next year")
    farm = request.app.state.farm
    # Both are needed. A result without crop history would look complete when it is not.
    field, history = await asyncio.gather(
        farm.field(body.fieldId, caller.token),
        farm.crop_history(body.fieldId, caller.token),
        return_exceptions=True,
    )
    for answer in (field, history):
        if isinstance(answer, BaseException):
            raise answer

    rules = request.app.state.rules
    inputs = Inputs(season=body.season, seasonYear=body.seasonYear, field=field, cropHistory=history)
    row = {
        "id": uuid4(),
        "field_id": body.fieldId,
        "owner_id": caller.user_id,
        "season": body.season,
        "season_year": body.seasonYear,
        "rules_version": rules.version,
        "test_data": rules.testData,
        "inputs": inputs.model_dump(mode="json"),
        "result": engine.recommend(rules, inputs).model_dump(mode="json"),
        "created_at": datetime.now(UTC),
    }
    await request.app.state.repository.save(row)
    return _present(row, choose_language(accept_language))


@router.get("/api/v1/recommendations")
async def list_for_field(
    request: Request,
    caller: SignedIn,
    fieldId: UUID,
    page: Annotated[int, Query(ge=0)] = 0,
    size: Annotated[int, Query(ge=1, le=100)] = 20,
    accept_language: Language = None,
):
    await request.app.state.farm.field(fieldId, caller.token)  # 404 when it is not the farmer's field
    found = await request.app.state.repository.list(fieldId, caller.user_id, page, size)
    language = choose_language(accept_language)
    return {"items": [_present(row._mapping, language) for row in found.items], "total": found.total}


@router.get("/health", include_in_schema=False)
async def health(request: Request):
    try:
        await request.app.state.repository.ping()
    except Exception as error:
        raise ApiError(503, "The database is unavailable") from error
    return {"status": "UP"}


def _present(row, language: str) -> dict:
    result = Result.model_validate(row["result"])
    return {
        "id": row["id"],
        "fieldId": row["field_id"],
        "season": row["season"],
        "seasonYear": row["season_year"],
        "engine": {"type": "RULES", "version": row["rules_version"], "testData": row["test_data"]},
        "missingInputs": result.missingInputs,
        "crops": [
            {
                "crop": crop.crop,
                "name": crop.names[language],
                "rank": crop.rank,
                "suitability": crop.suitability,
                "reasons": [message(code, language) for code in crop.reasons],
                "advice": [message(code, language) for code in crop.advice],
                "sources": crop.sources,
            }
            for crop in result.crops
        ],
        "createdAt": row["created_at"].astimezone(UTC).isoformat().replace("+00:00", "Z"),
    }
