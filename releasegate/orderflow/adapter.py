"""Loopback-only adapter for the owned OrderFlow refund acceptance scenario."""

from base64 import b64encode
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from threading import Thread
from urllib.error import HTTPError, URLError
from urllib.request import build_opener, ProxyHandler, Request
from uuid import UUID, uuid4


class OrderFlow:
    def __init__(self, port, customer_password, operations_password):
        self.base = f"http://127.0.0.1:{port}"
        self.auth = {
            "alice": self.header("alice", customer_password),
            "ops": self.header("ops", operations_password),
        }
        self.idempotency_key = str(uuid4())
        self.order_id = None
        self.client = build_opener(ProxyHandler({}))

    @staticmethod
    def header(user, password):
        return "Basic " + b64encode(f"{user}:{password}".encode()).decode()

    def request(self, method, path, *, role="alice", body=None, extra=None, status=200):
        headers = {"Authorization": self.auth[role], "Accept": "application/json"}
        headers.update(extra or {})
        data = None
        if body is not None:
            data = json.dumps(body).encode()
            headers["Content-Type"] = "application/json"
        request = Request(self.base + path, data=data, method=method, headers=headers)
        with self.client.open(request, timeout=4) as response:
            if response.status != status:
                raise ValueError(f"{method} returned HTTP {response.status}, expected {status}")
            return json.loads(response.read(65536))

    def action(self, method, path):
        if (method, path) == ("POST", "/order") and self.order_id is None:
            order = self.request(
                "POST", "/api/orders", body={"sku": "SKU-1", "quantity": 1, "unitPrice": 123},
                extra={"Idempotency-Key": self.idempotency_key}, status=201,
            )
            self.order_id = str(UUID(order["id"]))
            return {"created": True}
        if self.order_id is None:
            raise ValueError("The order must be created first")
        if (method, path) == ("POST", "/cancel"):
            order = self.request("POST", f"/api/orders/{self.order_id}/cancel", status=202)
            if str(UUID(order["id"])) != self.order_id:
                raise ValueError("Cancel response identity mismatch")
            return {"accepted": True}
        if (method, path) == ("GET", "/state"):
            order = self.request("GET", f"/api/orders/{self.order_id}")
            return {"state": order["state"]["status"]}
        if (method, path) == ("GET", "/balance"):
            value = self.request("GET", f"/api/payments/{self.order_id}/balance", role="ops")
            if str(UUID(value["orderId"])) != self.order_id:
                raise ValueError("Balance response identity mismatch")
            return {field: value[field] for field in ("netCaptured", "refundable", "status")}
        raise ValueError("Unsupported operation")


@contextmanager
def serve(side):
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            self.respond()

        def do_POST(self):
            self.respond()

        def respond(self):
            status = 200
            try:
                payload = side.action(self.command, self.path)
            except HTTPError as error:
                status, payload = 502, {"error": f"ORIGIN_HTTP_{error.code}"}
            except (URLError, OSError, ValueError, KeyError) as error:
                status, payload = 502, {"error": type(error).__name__}
            data = json.dumps(payload).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *_):
            pass

    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}"
        finally:
            server.shutdown()
            thread.join(timeout=3)
