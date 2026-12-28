"""Reads the field and its crop history with the farmer's own token, so their services check who owns them."""

import asyncio
import logging
from uuid import UUID

import httpx
from pydantic import TypeAdapter, ValidationError

from app.errors import UNAVAILABLE, ApiError, not_found
from app.model import Field, PastSeason
from app.settings import Settings

log = logging.getLogger(__name__)

CONNECT_SECONDS = 1
RESPONSE_SECONDS = 3
RETRY_AFTER_SECONDS = 0.2
LOST_CONNECTION = (httpx.NetworkError, httpx.ConnectTimeout, httpx.RemoteProtocolError)

_FIELD = TypeAdapter(Field)
_HISTORY = TypeAdapter(list[PastSeason])


class FarmClient:
    def __init__(self, settings: Settings):
        self._field_url = settings.field_service_url
        self._cultivation_url = settings.cultivation_service_url
        timeout = httpx.Timeout(RESPONSE_SECONDS, connect=CONNECT_SECONDS)
        self._http = httpx.AsyncClient(timeout=timeout, trust_env=False)

    async def close(self) -> None:
        await self._http.aclose()

    async def field(self, field_id: UUID, token: str) -> Field:
        return await self._read("field-service", f"{self._field_url}/api/v1/fields/{field_id}", token, _FIELD)

    async def crop_history(self, field_id: UUID, token: str) -> list[PastSeason]:
        url = f"{self._cultivation_url}/api/v1/crop-history/{field_id}"
        return await self._read("cultivation-service", url, token, _HISTORY)

    async def _read(self, service: str, url: str, token: str, shape: TypeAdapter):
        response = None
        for attempt in (1, 2):
            problem = None
            try:
                async with asyncio.timeout(CONNECT_SECONDS + RESPONSE_SECONDS):
                    response = await self._http.get(url, headers={"Authorization": f"Bearer {token}"})
            except LOST_CONNECTION as error:
                problem = type(error).__name__
            except (httpx.HTTPError, TimeoutError) as error:
                raise self._unavailable(service, type(error).__name__) from error  # A retry makes it slower.
            if problem is None and response.status_code != 503:
                break
            if attempt == 1:
                await asyncio.sleep(RETRY_AFTER_SECONDS)
            else:
                raise self._unavailable(service, problem or "503")
        if response.status_code == 404:
            raise not_found()
        if response.status_code != 200:
            raise self._unavailable(service, str(response.status_code))
        try:
            return shape.validate_json(response.content)
        except ValidationError as error:
            raise self._unavailable(service, "unexpected answer") from error

    @staticmethod
    def _unavailable(service: str, reason: str) -> ApiError:
        log.warning("%s did not answer properly: %s", service, reason)
        return ApiError(503, UNAVAILABLE)
