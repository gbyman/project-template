#!/usr/bin/env python3
"""Create a backup of the bundled production DB and check it in an isolated restore."""

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import secrets
import shutil
import signal
import subprocess
import sys
import tarfile


ROOT = Path(__file__).resolve().parent.parent
DATABASE = "database.dump"
ATTACHMENTS = "attachments.tar.gz"
MANIFEST = "manifest.json"
DUMP_FILES = (DATABASE, ATTACHMENTS)


def run(command, *args, **kwargs):
    return subprocess.run([*command, *args], cwd=ROOT, check=True, **kwargs)


def output(command, *args):
    return run(command, *args, stdout=subprocess.PIPE, text=True).stdout.strip()


def compose(env_file):
    return ["docker", "compose", "-f", str(ROOT / "docker-compose.prod.yml"),
            "--env-file", str(env_file.resolve())]


def sha256(stream):
    digest = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
    return digest.hexdigest()


def file_hash(path):
    with path.open("rb") as data:
        return sha256(data)


def attachment_hashes(stream):
    hashes = {}
    seen = set()
    with tarfile.open(fileobj=stream, mode="r|gz") as archive:
        for member in archive:
            name = PurePosixPath(member.name)
            if name.is_absolute() or ".." in name.parts or name in seen:
                raise ValueError("첨부파일 아카이브에 잘못된 경로가 있습니다.")
            seen.add(name)
            if member.isdir():
                continue
            if not member.isfile() or not name.parts:
                raise ValueError("첨부파일 아카이브는 일반 파일과 디렉터리만 지원합니다.")
            with archive.extractfile(member) as data:
                hashes[name] = sha256(data)
    return hashes


def ensure_stopped(project):
    running = output(["docker", "ps"], "--filter", f"label=com.docker.compose.project={project}",
                     "--format", '{{.Label "com.docker.compose.service"}}')
    if {"backend", "frontend"}.intersection(running.splitlines()):
        raise ValueError("백업 전에 frontend와 backend를 중지하고 쓰기 작업을 멈추세요.")


def create_backup(stack, config, destination):
    project = config["name"]
    services = config["services"]
    vendor = services["backend"]["environment"].get("SPRING_PROFILES_INCLUDE")
    if vendor == "oracle":
        raise ValueError("외부 Oracle DB는 운영 환경의 백업 도구를 사용하세요.")
    mysql = vendor == "mysql"
    service = "mysql" if mysql else "postgres"
    database = services.get(service)
    if not database:
        raise ValueError("백업은 선택한 DB의 내장 Compose 서비스를 통해 실행하세요.")
    db_name = database["environment"]["MYSQL_DATABASE" if mysql else "POSTGRES_DB"]
    db_url = f"jdbc:mysql://mysql:3306/{db_name}" if mysql else f"jdbc:postgresql://postgres:5432/{db_name}"
    if services["backend"]["environment"]["DB_URL"] != db_url:
        raise ValueError("backend의 DB_URL이 내장 DB를 가리켜야 합니다.")
    ensure_stopped(project)
    backend_id = output(stack, "ps", "-aq", "backend")
    if backend_id:
        deployed = json.loads(output(["docker", "inspect"], "--format", "{{json .Config.Env}}", backend_id))
        if f"DB_URL={db_url}" not in deployed:
            raise ValueError("배포된 backend의 DB_URL이 내장 DB 설정과 다릅니다.")

    volume = config["volumes"]["backend-files"]["name"]
    labels = json.loads(output(["docker", "volume", "inspect"], "--format", "{{json .Labels}}", volume))
    if not labels or labels.get("com.docker.compose.project") != project:
        raise ValueError("이 Compose 프로젝트의 첨부파일 볼륨을 찾지 못했습니다.")

    destination.mkdir(mode=0o700)
    try:
        with (destination / DATABASE).open("wb") as dump:
            command = ('test "$MYSQL_DATABASE" = "$1"; export MYSQL_PWD="$MYSQL_PASSWORD"; '
                       'exec mysqldump --single-transaction --no-tablespaces --set-gtid-purged=OFF '
                       '-u "$MYSQL_USER" "$MYSQL_DATABASE"') if mysql else (
                       'test "$POSTGRES_DB" = "$1"; exec pg_dump -w -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"')
            run(stack, "exec", "-T", service, "sh", "-ec", command, "backup", db_name, stdout=dump)
        with (destination / ATTACHMENTS).open("wb") as archive:
            run(["docker", "run"], "--rm", "--network", "none",
                "--mount", f"type=volume,src={volume},dst=/data,readonly",
                "--entrypoint", "tar", "postgres:17-alpine", "-czf", "-", "-C", "/data", ".", stdout=archive)
        ensure_stopped(project)
        with (destination / ATTACHMENTS).open("rb") as archive:
            count = len(attachment_hashes(archive))
        manifest = {
            "version": 1,
            "vendor": "mysql" if mysql else "postgresql",
            "db_user": database["environment"]["MYSQL_USER"] if mysql else None,
            "sha256": {name: file_hash(destination / name) for name in DUMP_FILES},
        }
        (destination / MANIFEST).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    except BaseException:
        shutil.rmtree(destination)
        raise
    print(f"✔ DB와 파일 {count}개 백업 완료: {destination}")


def check_bundle(source):
    manifest = json.loads((source / MANIFEST).read_text(encoding="utf-8"))
    if manifest["version"] != 1:
        raise ValueError("지원하지 않는 백업 형식입니다.")
    for name in DUMP_FILES:
        if file_hash(source / name) != manifest["sha256"][name]:
            raise ValueError(f"백업 파일 SHA-256이 일치하지 않습니다: {name}")
    with (source / ATTACHMENTS).open("rb") as archive:
        return manifest, attachment_hashes(archive)


def restore_check(config, source):
    manifest, expected_files = check_bundle(source)
    vendor = manifest.get("vendor", "postgresql")
    if vendor not in {"postgresql", "mysql"}:
        raise ValueError("지원하지 않는 백업 DB입니다.")
    mysql = vendor == "mysql"
    service = "mysql" if mysql else "postgres"
    backend = config["services"]["backend"]
    # Compose 보간 환경에는 운영 DB·볼륨·프로젝트를 바꿀 수 있는 값이 필요하지 않다.
    env = {name: value for name, value in os.environ.items()
           if name in {"PATH", "HOME", "USER", "TMPDIR"} or name.startswith("DOCKER_")}
    env.update({
        "COMPOSE_PROFILES": "mysql" if mysql else "db",
        "DB_VENDOR": vendor,
        "DB_NAME": "app",
        "DB_URL": "jdbc:mysql://mysql:3306/app" if mysql else "jdbc:postgresql://postgres:5432/app",
        "DB_USERNAME": manifest["db_user"] if mysql else "app",
        "DB_PASSWORD": secrets.token_hex(16),
        "JWT_SECRET": secrets.token_hex(32),
        "JWT_COOKIE_SECURE": "true",
        "AES_KEY": backend["environment"]["AES_KEY"],
        "BACKEND_IMAGE": backend["image"],
    })
    project = "backup-check-" + secrets.token_hex(10)
    stack = [*compose(Path(os.devnull)), "-f", str(ROOT / "scripts/backup-restore/restore.yml"), "-p", project]

    # 복원 점검을 지원하는 백엔드 이미지는 운영과 같은 버전을 사용한다.
    run(["docker", "image", "inspect"], backend["image"], stdout=subprocess.DEVNULL)
    try:
        run(stack, "up", "-d", "--no-build", "--wait", "--wait-timeout", "120", service, env=env)
        with (source / DATABASE).open("rb") as dump:
            if mysql:
                run(stack, "exec", "-T", service, "sh", "-ec",
                    'export MYSQL_PWD="$MYSQL_PASSWORD"; exec mysql -u "$MYSQL_USER" "$MYSQL_DATABASE"',
                    stdin=dump, env=env)
            else:
                run(stack, "exec", "-T", service, "pg_restore", "-w", "-U", "app", "-d", "app",
                    "--single-transaction", "--no-owner", "--no-privileges", stdin=dump, env=env)
        files = [*stack, "run", "--rm", "-T", "--no-deps", "restore-files"]
        with (source / ATTACHMENTS).open("rb") as archive:
            run(files, "-xzf", "-", "--numeric-owner", "-C", "/data", stdin=archive, env=env)
        with subprocess.Popen([*files, "-czf", "-", "-C", "/data", "."],
                              cwd=ROOT, env=env, stdout=subprocess.PIPE) as restored:
            try:
                actual_files = attachment_hashes(restored.stdout)
                # tar EOF 뒤 남은 gzip 바이트도 소비하여 컨테이너의 종료 코드를 확인한다.
                while restored.stdout.read(1024 * 1024):
                    pass
            finally:
                restored.stdout.close()
            if restored.wait() != 0:
                raise ValueError("복원한 첨부파일을 읽지 못했습니다.")
        if actual_files != expected_files:
            raise ValueError("복원 전후 첨부파일의 SHA-256이 일치하지 않습니다.")
        print(f"✔ 복원 전후 첨부파일 SHA-256 일치: {len(actual_files)}개", flush=True)
        run(stack, "run", "--rm", "-T", "--no-deps", "--pull", "never", "backend", "verify-backup", env=env)
    finally:
        run(stack, "down", "-v", "--remove-orphans", env=env)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("backup", "verify"))
    parser.add_argument("--env-file", required=True, type=Path)
    parser.add_argument("directory", type=Path, help="Directory containing the backup")
    args = parser.parse_args()
    os.umask(0o077)
    stack = compose(args.env_file)
    try:
        config = json.loads(output(stack, "config", "--format", "json"))
        if args.action == "backup":
            create_backup(stack, config, args.directory)
        else:
            restore_check(config, args.directory)
    except (OSError, ValueError, KeyError, tarfile.TarError, subprocess.CalledProcessError) as error:
        message = "Docker 명령에 실패했습니다. 위의 로그를 확인하세요." if isinstance(
            error, subprocess.CalledProcessError) else str(error)
        print(f"✖ {message}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("백업 또는 복원 점검을 중단했습니다.", file=sys.stderr)
        return 130
    return 0


def interrupt(_signal, _frame):
    raise KeyboardInterrupt


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, interrupt)
    sys.exit(main())
