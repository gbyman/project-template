#!/usr/bin/env python3
"""Validate the database settings in a resolved production Compose model."""

import json
import sys
from urllib.parse import unquote, urlsplit


BUNDLED = {
    "postgres": ("postgresql", "db", 5432, "POSTGRES_DB"),
    "mysql": ("mysql", "mysql", 3306, "MYSQL_DATABASE"),
}


def validate(services):
    backend = services["backend"]["environment"]
    vendor = backend["SPRING_PROFILES_INCLUDE"]
    jdbc_url = backend["DB_URL"]
    if vendor not in {"postgresql", "mysql", "oracle"}:
        return "DB_VENDOR는 postgresql, mysql, oracle 중 하나여야 합니다."
    prefix = f"jdbc:{vendor}:"
    if not jdbc_url.startswith(prefix) or not jdbc_url[len(prefix):].strip():
        return "DB_VENDOR와 DB_URL의 JDBC 종류가 일치해야 합니다."

    active = BUNDLED.keys() & services.keys()
    if len(active) > 1:
        return "COMPOSE_PROFILES에서 내장 DB는 하나만 활성화하세요."

    # Check the network address for bundled services, retaining JDBC driver options in the URL.
    address = None
    if vendor != "oracle" and jdbc_url.startswith(f"jdbc:{vendor}://"):
        address = urlsplit(jdbc_url.partition(":")[2])
    if not active:
        if address and address.hostname in BUNDLED:
            profile = BUNDLED[address.hostname][1]
            return f"DB_URL이 내장 DB 서비스를 가리킵니다. COMPOSE_PROFILES={profile}이 필요합니다."
        return None

    service = next(iter(active))
    expected_vendor, profile, port, db_key = BUNDLED[service]
    if vendor != expected_vendor:
        return f"COMPOSE_PROFILES={profile}에는 DB_VENDOR={expected_vendor}이 필요합니다."

    db_name = services[service]["environment"][db_key]
    if (address is None or address.hostname != service or address.port not in (None, port)
            or unquote(address.path) != f"/{db_name}"):
        return f"내장 DB 사용 시 DB_URL의 서비스·포트·DB 이름이 Compose 설정과 일치해야 합니다 (COMPOSE_PROFILES={profile})."
    return None


def main():
    raw = sys.stdin.read()
    if not raw.strip():
        return 1
    try:
        error = validate(json.loads(raw)["services"])
    except (ValueError, KeyError, TypeError, AttributeError):
        error = "배포 Compose 설정의 DB_URL 또는 DB 설정을 읽을 수 없습니다."

    if error:
        print(f"✖ {error} (docs/DATABASES.md)", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
