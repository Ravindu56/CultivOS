"""Token issuer for automated tests. Never use it outside tests: anyone can ask it for any token.

GET  /.well-known/openid-configuration
GET  /jwks
POST /token    JSON claims that replace the defaults; null removes a claim.
               "expires_in" sets the lifetime in seconds; a negative value gives an expired token.
"""
import json
import os
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import jwt
from cryptography.hazmat.primitives.asymmetric import rsa

ISSUER = os.environ.get("ISSUER", "http://localhost:8190")
KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
KEY_ID = uuid.uuid4().hex
JWK = {**json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(KEY.public_key())), "kid": KEY_ID, "use": "sig", "alg": "RS256"}
JWK.pop("key_ops", None)


def make_token(changes):
    now = int(time.time())
    claims = {
        "iss": ISSUER,
        "sub": "test-farmer",
        "aud": "cultivos-api",
        "cultivos_id": "00000000-0000-4000-8000-000000000001",
        "roles": ["FARMER"],
        "preferred_language": "en",
        "phone": "+94700000001",
        "iat": now,
        "exp": now + int(changes.pop("expires_in", 900)),
    }
    claims.update(changes)
    claims = {name: value for name, value in claims.items() if value is not None}
    return jwt.encode(claims, KEY, algorithm="RS256", headers={"kid": KEY_ID})


class Handler(BaseHTTPRequestHandler):
    def reply(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/jwks":
            self.reply(200, {"keys": [JWK]})
        elif self.path == "/.well-known/openid-configuration":
            self.reply(200, {
                "issuer": ISSUER,
                "jwks_uri": f"{ISSUER}/jwks",
                "token_endpoint": f"{ISSUER}/token",
                "response_types_supported": ["code"],
                "subject_types_supported": ["public"],
                "id_token_signing_alg_values_supported": ["RS256"],
            })
        else:
            self.reply(404, {"error": "not_found"})

    def do_POST(self):
        if self.path != "/token":
            return self.reply(404, {"error": "not_found"})
        try:
            changes = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            token = make_token(dict(changes))
        except (ValueError, TypeError) as problem:
            return self.reply(400, {"error": "invalid_request", "error_description": str(problem)})
        self.reply(200, {"access_token": token, "token_type": "Bearer"})

    def log_message(self, *_):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("", 8190), Handler).serve_forever()
