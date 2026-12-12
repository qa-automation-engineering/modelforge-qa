"""Own a disposable Compose stack for one side of the OrderFlow control."""

from contextlib import contextmanager
import json
from pathlib import Path
import subprocess
import tarfile
import tempfile
from uuid import uuid4

from .adapter import OrderFlow


PATCH = Path("services/payment-service/src/main/java/io/orderflow/payment/PaymentQueries.java")
ORIGINAL = "long net=Math.subtractExact(p.captured(),p.refunded());"
DEFECT = "long net=Math.addExact(Math.subtractExact(p.captured(),p.refunded()),1);"


def checked(args, cwd, timeout):
    return subprocess.run(
        args, cwd=cwd, timeout=timeout, check=True, capture_output=True, text=True,
    ).stdout


def unpack_source(source, destination, defect):
    with tempfile.TemporaryFile() as archive:
        subprocess.run(["git", "archive", "HEAD"], cwd=source, stdout=archive,
                       check=True, timeout=30)
        archive.seek(0)
        with tarfile.open(fileobj=archive) as tar:
            tar.extractall(destination, filter="data")
    if defect:
        path = destination / PATCH
        code = path.read_text(encoding="utf-8")
        if code.count(ORIGINAL) != 1:
            raise ValueError("Frozen refundable-balance control no longer matches")
        path.write_text(code.replace(ORIGINAL, DEFECT), encoding="utf-8")


class Stack:
    def __init__(self, source, prefix, image, defect):
        self.source = source
        self.prefix = prefix
        self.image = image
        self.defect = defect
        self.project = "releasegate-" + uuid4().hex

    def compose(self, *args):
        return [
            "docker", "compose", "--project-name", self.project,
            "--file", "docker-compose.yml", "--file", "releasegate.compose.yml", *args,
        ]

    def configure(self):
        checked(["bash", "scripts/init-env.sh"], self.source, 30)
        (self.source / "releasegate.compose.yml").write_text(
            "services:\n"
            '  gateway:\n    ports: !override ["127.0.0.1::8080"]\n'
            "  postgres:\n    ports: !reset []\n"
            "  kafka:\n    ports: !reset []\n"
            "  jaeger:\n    ports: !reset []\n"
            + "".join(f"  {item}:\n    image: {self.image}\n" for item in
                      ("order", "inventory", "payment", "delivery", "notification")),
            encoding="utf-8",
        )
        self.secrets = dict(
            entry.split("=", 1) for entry in
            (self.source / ".env").read_text(encoding="utf-8").splitlines()
        )

    def build(self):
        with self.prefix.with_suffix(".build.log").open("w", encoding="utf-8") as log:
            subprocess.run(
                ["docker", "build", "--tag", self.image, "--file", "infrastructure/Dockerfile", "."],
                cwd=self.source, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=900,
            )

    @contextmanager
    def open(self):
        try:
            with self.prefix.with_suffix(".compose.log").open("w", encoding="utf-8") as log:
                subprocess.run(
                    self.compose(
                        "up", "--detach", "--wait", "--wait-timeout", "200", "--no-build",
                        "gateway", "redis", "payment-provider", "notification-provider", "jaeger",
                    ),
                    cwd=self.source, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=420,
                )
            address = checked(self.compose("port", "gateway", "8080"), self.source, 15).strip()
            host, _, port = address.rpartition(":")
            if host != "127.0.0.1" or not port.isdecimal():
                raise ValueError("Gateway is not bound to a private loopback port")
            yield OrderFlow(int(port), self.secrets["ALICE_PASSWORD"], self.secrets["OPS_PASSWORD"])
        finally:
            with self.prefix.with_suffix(".cleanup.log").open("w", encoding="utf-8") as log:
                subprocess.run(
                    self.compose("down", "--volumes", "--remove-orphans"), cwd=self.source,
                    stdout=log, stderr=subprocess.STDOUT, check=True, timeout=120,
                )

    def facts(self, order_id):
        # The trusted adapter validates order IDs as UUIDs before producing this value.
        query = (
            "select row_to_json(p) from (select captured,refunded,status from payments "
            f"where order_id = '{order_id}'::uuid) p"
        )
        sql = checked(self.compose(
            "exec", "-T", "postgres", "sh", "-c",
            'PGPASSWORD="$DB_READER_PASSWORD" exec psql -h 127.0.0.1 -U payment_reader '
            '-d payment_db -v ON_ERROR_STOP=1 -Atc "$1"', "sql", query,
        ), self.source, 15)
        log = subprocess.run(self.compose(
            "exec", "-T", "kafka", "/opt/kafka/bin/kafka-console-consumer.sh",
            "--bootstrap-server", "kafka:9092", "--topic", "orderflow.events.v1",
            "--from-beginning", "--max-messages", "30", "--timeout-ms", "5000",
        ), cwd=self.source, capture_output=True, text=True, timeout=30)
        records = [json.loads(row) for row in log.stdout.splitlines() if row.startswith("{")]
        if not records:
            raise ValueError("Kafka yielded no retained event records")
        return {"orderId": order_id, "payment": json.loads(sql), "events": records}
