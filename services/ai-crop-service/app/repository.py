"""Recommendations in PostgreSQL. A saved recommendation never changes."""

from typing import Any, NamedTuple
from uuid import UUID

import sqlalchemy as sa
from sqlalchemy.dialects.postgresql import JSONB, insert
from sqlalchemy.ext.asyncio import AsyncConnection, AsyncEngine

from app.errors import not_found

SCHEMA = "recommendation"
metadata = sa.MetaData(schema=SCHEMA)

recommendation = sa.Table(
    "recommendation",
    metadata,
    sa.Column("id", sa.Uuid, primary_key=True),
    sa.Column("field_id", sa.Uuid, nullable=False),
    sa.Column("owner_id", sa.Uuid, nullable=False),
    sa.Column("season", sa.Text, nullable=False),
    sa.Column("season_year", sa.Integer, nullable=False),
    sa.Column("rules_version", sa.Text, nullable=False),
    sa.Column("test_data", sa.Boolean, nullable=False),
    sa.Column("inputs", JSONB, nullable=False),
    sa.Column("result", JSONB, nullable=False),
    sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    sa.Index("recommendation_field_idx", "field_id", "created_at"),
)

deleted_field = sa.Table(
    "deleted_field",
    metadata,
    sa.Column("field_id", sa.Uuid, primary_key=True),
    sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
)


class Page(NamedTuple):
    items: list[Any]
    total: int


class Repository:
    def __init__(self, engine: AsyncEngine):
        self._engine = engine

    async def ping(self) -> None:
        async with self._engine.connect() as connection:
            await connection.execute(sa.select(1))

    async def save(self, row: dict[str, Any]) -> None:
        async with self._engine.begin() as connection:
            await self._lock(connection, row["field_id"])
            # The field can be deleted while its service is answering.
            known = sa.select(deleted_field.c.field_id).where(deleted_field.c.field_id == row["field_id"])
            if await connection.scalar(known):
                raise not_found()
            await connection.execute(sa.insert(recommendation).values(**row))

    async def list(self, field_id: UUID, owner_id: UUID, page: int, size: int) -> Page:
        mine = (recommendation.c.field_id == field_id) & (recommendation.c.owner_id == owner_id)
        newest_first = (recommendation.c.created_at.desc(), recommendation.c.id)
        rows = sa.select(recommendation).where(mine).order_by(*newest_first).limit(size)
        async with self._engine.connect() as connection:
            total = await connection.scalar(sa.select(sa.func.count()).where(mine))
            if page * size >= total:
                return Page([], total)
            return Page((await connection.execute(rows.offset(page * size))).all(), total)

    async def delete_field(self, field_id: UUID) -> None:
        """Safe to repeat. Remembers the field, so a recommendation being made now is not saved."""
        async with self._engine.begin() as connection:
            await self._lock(connection, field_id)
            await connection.execute(insert(deleted_field).values(field_id=field_id).on_conflict_do_nothing())
            await connection.execute(sa.delete(recommendation).where(recommendation.c.field_id == field_id))

    @staticmethod
    async def _lock(connection: AsyncConnection, field_id: UUID) -> None:
        """Saving and deleting the same field never overlap. The lock ends with the transaction."""
        await connection.execute(
            sa.select(sa.func.pg_advisory_xact_lock(sa.func.hashtextextended(str(field_id), 0)))
        )
