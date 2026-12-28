import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

from alembic import command
from alembic.config import Config
from fastapi import FastAPI
from sqlalchemy.ext.asyncio import create_async_engine

from app import api, errors, events, rules
from app.auth import TokenChecker
from app.clients import FarmClient
from app.repository import Repository
from app.settings import ROOT, Settings


def migrate(settings: Settings) -> None:
    config = Config()
    config.set_main_option("script_location", str(ROOT / "migrations"))
    config.attributes["database"] = settings.database()
    command.upgrade(config, "head")


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("aiokafka").setLevel(logging.CRITICAL)  # app.events reports problems once
    loaded = rules.load(settings.rules_file, settings.allow_test_rules)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        await asyncio.to_thread(migrate, settings)
        database = create_async_engine(
            settings.database(),
            pool_pre_ping=True,
            pool_timeout=2,
            connect_args={"timeout": 2, "command_timeout": 3},
        )
        app.state.repository = Repository(database)
        app.state.farm = FarmClient(settings)
        app.state.tokens = TokenChecker(settings)
        app.state.rules = loaded
        following = asyncio.create_task(events.follow(settings, app.state.repository))
        yield
        following.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await following
        await app.state.farm.close()
        await database.dispose()

    app = FastAPI(title="CultivOS ai-crop-service", lifespan=lifespan, openapi_url=None)
    errors.register(app)
    app.include_router(api.router)
    return app
