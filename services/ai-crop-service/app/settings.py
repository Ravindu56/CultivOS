"""Settings from environment variables. The defaults are for local development only."""

from pathlib import Path

from pydantic_settings import BaseSettings
from sqlalchemy import URL, make_url

ROOT = Path(__file__).resolve().parent.parent


class Settings(BaseSettings):
    host: str = "127.0.0.1"
    port: int = 8083

    db_url: str = "postgresql://localhost:5432/cultivos_ai_crop"
    db_username: str = "cultivos"
    db_password: str = "cultivos_dev"
    kafka_bootstrap: str = "localhost:9092"

    # The issuer is the address in the token. The key address can differ inside containers.
    jwt_issuer: str = "http://localhost:8180/realms/cultivos"
    jwt_keys_url: str = "http://localhost:8180/realms/cultivos/protocol/openid-connect/certs"
    jwt_audience: str = "cultivos-api"

    field_service_url: str = "http://localhost:8082"
    cultivation_service_url: str = "http://localhost:8084"

    rules_file: Path = ROOT / "rules" / "test-rules.json"
    allow_test_rules: bool = False
    """Invented rules must never reach a real farmer by accident, so they need this setting."""

    def database(self) -> URL:
        return make_url(self.db_url).set(
            drivername="postgresql+asyncpg", username=self.db_username, password=self.db_password
        )
