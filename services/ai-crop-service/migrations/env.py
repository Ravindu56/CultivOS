import asyncio

import sqlalchemy as sa
from alembic import context
from sqlalchemy.ext.asyncio import create_async_engine

from app.repository import SCHEMA, metadata


def _run(connection: sa.Connection) -> None:
    # Several instances can start at the same time.
    connection.execute(sa.text("SELECT pg_advisory_xact_lock(hashtext('recommendation.migrations'))"))
    connection.execute(sa.text(f"CREATE SCHEMA IF NOT EXISTS {SCHEMA}"))
    context.configure(connection=connection, target_metadata=metadata, version_table_schema=SCHEMA)
    context.run_migrations()


async def _migrate() -> None:
    engine = create_async_engine(context.config.attributes["database"], connect_args={"timeout": 5})
    async with engine.begin() as connection:
        await connection.run_sync(_run)
    await engine.dispose()


asyncio.run(_migrate())
