"""The error body shared by all CultivOS services."""

import logging
from datetime import UTC, datetime

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from sqlalchemy.exc import DBAPIError, InterfaceError, OperationalError
from sqlalchemy.exc import TimeoutError as PoolTimeoutError
from starlette.exceptions import HTTPException

log = logging.getLogger(__name__)

INVALID = "Some values are not valid"
UNAVAILABLE = "The service is unavailable. Try again"
DATABASE_DOWN = (OperationalError, InterfaceError, PoolTimeoutError, OSError, TimeoutError)


class ApiError(Exception):
    def __init__(self, status: int, message: str, errors: list[dict[str, str]] | None = None):
        super().__init__(message)
        self.status = status
        self.message = message
        self.errors = errors or []


def not_found() -> ApiError:
    """The field is missing or belongs to someone else. The response never says which."""
    return ApiError(404, "Not found")


def invalid(field: str, message: str) -> ApiError:
    return ApiError(400, INVALID, [{"field": field, "message": message}])


def is_database_down(error: Exception) -> bool:
    return isinstance(error, DATABASE_DOWN) or (
        isinstance(error, DBAPIError) and error.connection_invalidated
    )


def _body(status: int, message: str, errors: list | None = None, headers=None) -> JSONResponse:
    timestamp = datetime.now(UTC).isoformat().replace("+00:00", "Z")
    content = {"status": status, "message": message, "errors": errors or [], "timestamp": timestamp}
    return JSONResponse(content, status, headers)


async def _api_error(_: Request, error: ApiError):
    headers = {"WWW-Authenticate": "Bearer"} if error.status == 401 else None
    return _body(error.status, error.message, error.errors, headers)


async def _wrong_request(_: Request, error: RequestValidationError):
    errors = []
    for problem in error.errors():
        name = ".".join(str(part) for part in problem["loc"][1:])
        if problem["type"] == "json_invalid" or not name:
            return _body(400, "The request body is not valid JSON")
        text = "Enter a value" if problem["type"] == "missing" else "This value is not valid"
        errors.append({"field": name, "message": text})
    return _body(400, INVALID, errors)


async def _http_error(_: Request, error: HTTPException):
    return _body(error.status_code, str(error.detail), headers=error.headers)


async def _database_error(_: Request, error: Exception):
    if is_database_down(error):
        log.error("The database is unavailable: %s", type(error).__name__)
        return _body(503, UNAVAILABLE)
    return await _other(_, error)


async def _other(_: Request, error: Exception):
    log.error("Request failed", exc_info=error)
    return _body(500, "Something went wrong. Try again")


def register(app: FastAPI) -> None:
    app.add_exception_handler(ApiError, _api_error)
    app.add_exception_handler(RequestValidationError, _wrong_request)
    app.add_exception_handler(HTTPException, _http_error)
    for kind in (DBAPIError, *DATABASE_DOWN):
        app.add_exception_handler(kind, _database_error)
    app.add_exception_handler(Exception, _other)
