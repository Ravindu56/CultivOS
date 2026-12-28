"""Runs the real service against PostgreSQL and Kafka, with stand-ins for the services it reads from."""

import json
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from uuid import uuid4

import httpx
import jwt
import pytest
import sqlalchemy as sa
import uvicorn
import yaml
from cryptography.hazmat.primitives.asymmetric import rsa
from openapi_schema_validator import OAS30Validator
from sqlalchemy.ext.asyncio import create_async_engine
from testcontainers.core.container import DockerContainer

from app.main import create_app
from app.settings import Settings

ISSUER = "http://issuer.test"
DROPPED = 0  # the connection closes without an answer
KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)


def wait_until(condition, seconds=20):
    end = time.monotonic() + seconds
    while not condition():
        assert time.monotonic() < end, f"Waited {seconds} seconds"
        time.sleep(0.05)


def free_port() -> int:
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def make_token(user_id, key=KEY, **changes) -> str:
    claims = {
        "iss": ISSUER,
        "aud": "cultivos-api",
        "sub": "provider-id",
        "cultivos_id": str(user_id),
        "roles": ["FARMER"],
        "exp": int(time.time()) + 300,
    }
    claims = {name: value for name, value in {**claims, **changes}.items() if value is not None}
    return jwt.encode(claims, key, algorithm="RS256", headers={"kid": "test"})


class StandIn:
    """Another service over real HTTP. Only the owner in the token gets an answer."""

    def __init__(self, path: str):
        self.answers = {}  # field ID: (owner, content)
        self.port = free_port()
        self._path = path
        self.reset()
        self.start()

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.port}"

    def reset(self):
        self.requests = 0
        self.failures = []  # statuses for the next answers
        self.broken = None
        self.delay = 0
        self.before_answer = None

    def start(self):
        stand_in = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                stand_in.requests += 1
                time.sleep(stand_in.delay)
                if stand_in.failures:
                    status = stand_in.failures.pop(0)
                    if status == DROPPED:
                        self.close_connection = True
                        return None
                    return self.send(status, b"{}")
                if stand_in.broken is not None:
                    return self.send(200, stand_in.broken.encode())
                if self.path == "/jwks":
                    key = json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(KEY.public_key()))
                    return self.send(
                        200, json.dumps({"keys": [{**key, "kid": "test", "use": "sig"}]}).encode()
                    )
                token = self.headers["Authorization"].removeprefix("Bearer ")
                user = jwt.decode(token, options={"verify_signature": False})["cultivos_id"]
                owner, content = stand_in.answers.get(self.path.removeprefix(stand_in._path), (None, None))
                if owner != user:
                    return self.send(404, b"{}")
                if stand_in.before_answer:
                    stand_in.before_answer()
                return self.send(200, json.dumps(content).encode())

            def send(self, status, content):
                self.send_response(status)
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)

            def log_message(self, *_):
                pass

        self._server = ThreadingHTTPServer(("127.0.0.1", self.port), Handler)
        self._server.daemon_threads = True
        threading.Thread(target=self._server.serve_forever, daemon=True).start()

    def stop(self):
        self._server.shutdown()
        self._server.server_close()


@pytest.fixture(scope="session")
def postgres():
    container = (
        DockerContainer("postgres:17.12").with_env("POSTGRES_PASSWORD", "test").with_exposed_ports(5432)
    )
    with container:
        wait_until(lambda: container.exec("pg_isready -h 127.0.0.1 -U postgres").exit_code == 0, 60)
        yield container


@pytest.fixture(scope="session")
def kafka():
    port = free_port()
    container = (
        DockerContainer("apache/kafka:4.3.1")
        .with_bind_ports(9092, port)
        .with_env("KAFKA_NODE_ID", "1")
        .with_env("KAFKA_PROCESS_ROLES", "broker,controller")
        .with_env("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
        .with_env("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER")
        .with_env(
            "KAFKA_LISTENERS", "PLAINTEXT://0.0.0.0:9092,CONTROLLER://localhost:9093,INSIDE://localhost:9094"
        )
        .with_env("KAFKA_ADVERTISED_LISTENERS", f"PLAINTEXT://localhost:{port},INSIDE://localhost:9094")
        .with_env(
            "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
            "PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT,INSIDE:PLAINTEXT",
        )
        .with_env("KAFKA_INTER_BROKER_LISTENER_NAME", "INSIDE")
        .with_env("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1")
        .with_env("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0")
    )
    with container:
        container.address = f"localhost:{port}"
        topics = (
            "/opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9094 --create --topic field.deleted"
        )
        wait_until(lambda: container.exec(topics).exit_code == 0, 60)
        yield container


@pytest.fixture(scope="session")
def issuer():
    return StandIn("")


@pytest.fixture(scope="session")
def fields():
    return StandIn("/api/v1/fields/")


@pytest.fixture(scope="session")
def histories():
    return StandIn("/api/v1/crop-history/")


@pytest.fixture(scope="session")
def settings(postgres, kafka, issuer, fields, histories):
    return Settings(
        port=free_port(),
        db_url=f"postgresql://localhost:{postgres.get_exposed_port(5432)}/postgres",
        db_username="postgres",
        db_password="test",
        kafka_bootstrap=kafka.address,
        jwt_issuer=ISSUER,
        jwt_keys_url=f"{issuer.url}/jwks",
        field_service_url=fields.url,
        cultivation_service_url=histories.url,
        allow_test_rules=True,
    )


@pytest.fixture(scope="session")
def service(settings):
    server = uvicorn.Server(uvicorn.Config(create_app(settings), port=settings.port, log_config=None))
    thread = threading.Thread(target=server.run)
    thread.start()
    wait_until(lambda: server.started or not thread.is_alive())
    assert server.started
    yield f"http://127.0.0.1:{settings.port}"
    server.should_exit = True
    thread.join(20)


@pytest.fixture
def query(settings, service):
    """Runs one SQL statement and returns its rows."""
    import asyncio

    def run(sql, **values):
        async def execute():
            engine = create_async_engine(settings.database())
            async with engine.begin() as connection:
                result = await connection.execute(sa.text(sql), values)
                rows = result.all() if result.returns_rows else []
            await engine.dispose()
            return rows

        return asyncio.run(execute())

    return run


def _resolve(node, root):
    """Replaces every $ref, because the contract has no cycles."""
    if isinstance(node, dict):
        if "$ref" in node:
            target = root
            for part in node["$ref"].removeprefix("#/").split("/"):
                target = target[part]
            return _resolve(target, root)
        return {name: _resolve(value, root) for name, value in node.items()}
    return [_resolve(item, root) for item in node] if isinstance(node, list) else node


CONTRACT = yaml.safe_load(
    (Path(__file__).parent / "contract/ai-crop-service.yaml").read_text(encoding="utf-8")
)
OPERATIONS = _resolve(CONTRACT, CONTRACT)["paths"]["/recommendations"]


class Api:
    def __init__(self, url, fields, histories):
        self.farmer = str(uuid4())
        self._http = httpx.Client(base_url=url, timeout=20)
        self._fields = fields
        self._histories = histories

    def new_field(self, history=(), soil=None, **changes) -> str:
        field_id = str(uuid4())
        field = {
            "id": field_id,
            "name": "Private name",
            "boundary": {"type": "Polygon"},
            "version": 3,
            "landType": "HIGHLAND",
            "climaticZone": "DRY",
            "waterSource": "RAIN",
            **changes,
        }
        if soil is not None:
            field["latestSoil"] = {
                "id": str(uuid4()),
                "testedOn": "2026-01-01",
                "source": "FIELD_KIT",
                **soil,
            }
        self._fields.answers[field_id] = (self.farmer, field)
        self._histories.answers[field_id] = (self.farmer, list(history))
        return field_id

    def create(self, field_id, season="YALA", year=2027, user=None, language=None, **changes):
        body = {"fieldId": field_id, "season": season, "seasonYear": year, **changes}
        body = {name: value for name, value in body.items() if value is not None}
        return self.call("POST", user=user, language=language, json=body)

    def list(self, field_id, user=None, language=None, **query):
        return self.call("GET", user=user, language=language, params={"fieldId": field_id, **query})

    def call(self, method, user=None, language=None, token=None, **request):
        headers = {"Authorization": f"Bearer {token or make_token(user or self.farmer)}"}
        if language:
            headers["Accept-Language"] = language
        response = self._http.request(method, "/api/v1/recommendations", headers=headers, **request)
        expected = OPERATIONS[method.lower()]["responses"].get(str(response.status_code))
        assert expected, f"{response.status_code} is not in the contract: {response.text}"
        OAS30Validator(expected["content"]["application/json"]["schema"]).validate(response.json())
        return response

    def raw(self, method, path, **request):
        return self._http.request(method, path, **request)


@pytest.fixture
def api(service, issuer, fields, histories):
    for stand_in in (issuer, fields, histories):
        stand_in.reset()
    return Api(service, fields, histories)
