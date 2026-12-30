#!/usr/bin/env python3
"""Backs up the panel's MySQL database to a file, and restores one. See "Backups" in docs/operations.md.

    DATABASE_URL=mysql://user:password@host:3306/database python3 tools/db_backup.py backup <directory> [--keep-days 30]
    DATABASE_URL=mysql://...an empty database... python3 tools/db_backup.py restore <file.sql.gz>

Uses the machine's mysqldump and mysql, or with --docker <image> those of an image such as mysql:8.4.
The password is passed in the environment, never on a command line, where other users of the machine could see it.
"""
import argparse
import gzip
import os
import re
import shutil
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import unquote, urlsplit

NAME = re.compile(r"^aibuilder-\d{8}T\d{6}Z\.sql\.gz$")
END = b"-- Dump completed"


class BackupError(Exception):
    pass


def parse_url(url):
    """(connection arguments, password, database) of a mysql:// URL."""
    u = urlsplit(url or "")
    database = unquote(u.path.lstrip("/"))
    if u.scheme != "mysql" or not u.hostname or not u.username or not re.fullmatch(r"[A-Za-z0-9_$-]+", database):
        raise BackupError("set DATABASE_URL to mysql://user:password@host:3306/database")
    return [f"--host={u.hostname}", f"--port={u.port or 3306}", f"--user={unquote(u.username)}", "--protocol=TCP"], unquote(u.password or ""), database


def command(program, args, options):
    if options.docker:
        return ["docker", "run", "--rm", "-i", "--network", options.docker_network, "-e", "MYSQL_PWD", options.docker, program, *args]
    if not shutil.which(program):
        raise BackupError(f"{program} is not installed; install the MySQL 8 client or add --docker mysql:8.4")
    return [program, *args]


def ended(file):
    """Whether the dump is whole: mysqldump writes a last line only when it got through."""
    tail = b""
    try:
        with gzip.open(file) as f:
            while chunk := f.read(1 << 20):
                tail = (tail + chunk)[-300:]
    except (OSError, EOFError):
        return False
    return END in tail


def expired(names, keep_days, now):
    """The backups among `names` older than keep_days; the newest always stays, and other files are never named."""
    ours = sorted(n for n in names if NAME.match(n))
    def age(n):
        made = datetime.strptime(n, "aibuilder-%Y%m%dT%H%M%SZ.sql.gz").replace(tzinfo=timezone.utc)
        return (now - made).total_seconds() / 86400
    return [n for n in ours[:-1] if age(n) > keep_days]


def backup(options, url):
    connection, password, database = parse_url(url)
    directory = Path(options.directory)
    directory.mkdir(parents=True, exist_ok=True)
    file = directory / time.strftime("aibuilder-%Y%m%dT%H%M%SZ.sql.gz", time.gmtime())
    partial = file.with_suffix(".partial")
    # One transaction, so the copy is of one moment and nobody waits for it.
    dump = command("mysqldump", [*connection, "--single-transaction", "--quick", "--hex-blob", "--no-tablespaces",
                                 "--set-gtid-purged=OFF", database], options)
    try:
        # It holds personal data: only this user may read it.
        with os.fdopen(os.open(partial, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "wb") as raw, gzip.open(raw, "wb") as out:
            process = subprocess.Popen(dump, stdout=subprocess.PIPE, env={**os.environ, "MYSQL_PWD": password})
            shutil.copyfileobj(process.stdout, out, 1 << 20)
            if process.wait():
                raise BackupError("mysqldump failed; no backup was made")
        if not ended(partial):
            raise BackupError("the dump is cut short; no backup was made")
        partial.rename(file)
    finally:
        partial.unlink(missing_ok=True)
    print(f"{file} ({file.stat().st_size:,} bytes)")
    for name in expired(os.listdir(directory), options.keep_days, datetime.now(timezone.utc)):
        (directory / name).unlink()
        print(f"deleted {name}, older than {options.keep_days} days")


def restore(options, url):
    connection, password, database = parse_url(url)
    if not ended(options.file):
        raise BackupError(f"{options.file} is not a whole backup")
    env = {**os.environ, "MYSQL_PWD": password}

    def ask(sql):
        r = subprocess.run(command("mysql", [*connection, "--batch", "--skip-column-names", f"--execute={sql}", database], options),
                           stdout=subprocess.PIPE, stdin=subprocess.DEVNULL, env=env)
        if r.returncode:
            raise BackupError("could not reach the database")
        return r.stdout.decode().split("\n")[:-1]

    # A dump drops the tables it replaces, so it never goes over a database in use.
    if tables := ask("SHOW TABLES"):
        raise BackupError(f"database '{database}' has {len(tables)} tables; restore into an empty one, then point the panel at it")
    with gzip.open(options.file) as dump:
        process = subprocess.Popen(command("mysql", [*connection, database], options), stdin=subprocess.PIPE, env=env)
        try:
            shutil.copyfileobj(dump, process.stdin, 1 << 20)
            process.stdin.close()
        except BrokenPipeError:
            pass  # mysql stopped; its exit status says so
        if process.wait():
            raise BackupError("the restore failed; drop the database and start again")
    tables = ask("SHOW TABLES")
    for line in ask(" UNION ALL ".join(f"SELECT '{t}', COUNT(*) FROM `{t}`" for t in tables)):
        print(line.replace("\t", ": "))


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--docker", metavar="IMAGE", help="run the MySQL client from this image")
    common.add_argument("--docker-network", default="host", help="the network the image reaches the database on (default host)")
    commands = p.add_subparsers(dest="command", required=True)
    b = commands.add_parser("backup", parents=[common])
    b.add_argument("directory")
    b.add_argument("--keep-days", type=int, default=30)
    r = commands.add_parser("restore", parents=[common])
    r.add_argument("file")
    options = p.parse_args(argv)
    try:
        {"backup": backup, "restore": restore}[options.command](options, os.environ.get("DATABASE_URL"))
    except BackupError as e:
        sys.exit(f"error: {e}")


if __name__ == "__main__":
    main()
