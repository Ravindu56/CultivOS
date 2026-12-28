"""Accepts tokens from the configured issuer: signature, issuer, expiry, audience and CultivOS user ID."""

import json
import logging
from typing import Annotated, NamedTuple
from uuid import UUID

import jwt
from fastapi import Depends, Header, Request

from app.errors import UNAVAILABLE, ApiError
from app.settings import Settings

log = logging.getLogger(__name__)

USER_ID_CLAIM = "cultivos_id"  # Never use "sub", which belongs to the identity provider.


class Caller(NamedTuple):
    user_id: UUID
    token: str


class TokenChecker:
    def __init__(self, settings: Settings):
        self._issuer = settings.jwt_issuer
        self._audience = settings.jwt_audience
        self._keys = jwt.PyJWKClient(settings.jwt_keys_url, timeout=3)

    def check(self, token: str) -> UUID:
        try:
            key = self._keys.get_signing_key_from_jwt(token)
            claims = jwt.decode(
                token,
                key,
                algorithms=["RS256"],
                issuer=self._issuer,
                audience=self._audience,
                leeway=60,
                options={"require": ["exp", "iss", "aud", USER_ID_CLAIM]},
            )
            return UUID(claims[USER_ID_CLAIM])
        except (jwt.PyJWKClientConnectionError, json.JSONDecodeError) as error:
            log.error("The keys of the identity provider cannot be read")
            raise ApiError(503, UNAVAILABLE) from error
        except (jwt.PyJWTError, ValueError, TypeError, AttributeError) as error:
            raise ApiError(401, "Sign in again") from error


def _caller(request: Request, authorization: Annotated[str | None, Header()] = None) -> Caller:
    """Not async, so FastAPI runs it in a thread: reading the keys can block."""
    scheme, _, token = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise ApiError(401, "Sign in again")
    return Caller(request.app.state.tokens.check(token.strip()), token.strip())


SignedIn = Annotated[Caller, Depends(_caller)]
