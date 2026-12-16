#!/usr/bin/env python3
"""Build or audit a shareable experiment dataset while the dashboard is stopped."""

import argparse
from collections import Counter
import getpass
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import pwd
import re
import shutil
import sqlite3
import subprocess
import tempfile
from contextlib import closing
from functools import lru_cache

MASK = "***"
FILE_TYPES = {".txt", ".log", ".md", ".json", ".jsonl", ".xml", ".csv", ".diff", ".patch"}
CREDENTIAL = r"(?:(?:[\w-]{1,48}[_-])?(?:api[_-]?key|access[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|secret[_-]?key|password|passwd|passphrase|private[_-]?key|auth[_-]?token|token|secret|credential))"
# Generic display names can be task or skill names. Restrict identity masking to user-shaped keys.
PRIVATE_FIELD = re.compile(CREDENTIAL + r"|authorization|cookie|set-cookie|user[_-]?name|(?:first|last|full)[_-]?name|e-?mail|hostname|computer[_-]?name|account[_-]?id|user\.name|javaHome", re.I)
ASSIGNMENT = re.compile(r"(\b" + CREDENTIAL + r"[\"']?\s*[:=]\s*|--" + CREDENTIAL + r"\s+)(\"(?:\\.|[^\r\n\"\\])*\"|'(?:\\.|[^\r\n'\\])*'|[^\s,;\"'}\]]+)", re.I)
IDENTITY_ASSIGNMENT = re.compile(r"(\b(?:user[_-]?name|full[_-]?name|hostname|computer[_-]?name|account[_-]?id|login)[\"']?\s*[:=]\s*)(\"[^\r\n\"]*\"|'[^\r\n']*'|[^\s,;\"'}\]]+)", re.I)
SHAPES = re.compile(r"\b(?:sk-[a-z0-9_-]{8,}|AIza[a-z0-9_-]{20,}|key-[a-z0-9_-]{12,}|gh[pousr]_[a-z0-9_]{12,}|github_pat_[a-z0-9_]{12,}|xox[baprs]-[a-z0-9-]{10,}|(?:AKIA|ASIA)[A-Z0-9]{16}|eyJ[a-z0-9_-]+\.[a-z0-9_-]+\.[a-z0-9_-]+)\b", re.I)
PEM = re.compile(r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?(?:-----END [A-Z0-9 ]*PRIVATE KEY-----|\Z)", re.I | re.S)
AUTH = re.compile(r"(\b(?:Bearer|Basic)\s+)[a-z0-9._+/=-]{6,}", re.I)
URL_AUTH = re.compile(r"(\b[a-z][a-z0-9+.-]*://)[^/@\s]+@", re.I)
HOME = re.compile(r"(?:/Users/|/home/|[A-Z]:[\\/]+Users[\\/]+)[^/\\\s\"'<>]+", re.I)
EMAIL = re.compile(r"[a-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[a-z0-9.-]{1,253}\.[a-z]{2,}", re.I)
BACKUP = re.compile(r"alb-\d{4}-\d{2}-\d{2}\.sqlite")
SAFE_SEGMENT = re.compile(r"[a-zA-Z0-9][a-zA-Z0-9_.-]*")


def quote(name):
    return '"' + name.replace('"', '""') + '"'


def read_only(path):
    if any(Path(str(path) + suffix).is_file() and Path(str(path) + suffix).stat().st_size
           for suffix in ("-wal", "-journal")):
        raise ValueError("A database has pending journal or WAL data. Stop the dashboard before continuing.")
    return sqlite3.connect(path.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)


def configured_identity():
    names = {getpass.getuser(), os.uname().nodename, pwd.getpwuid(os.getuid()).pw_gecos.split(",")[0]}
    for var in ("FULLNAME", "GIT_AUTHOR_NAME", "GIT_COMMITTER_NAME", "LOGNAME"):
        names.add(os.environ.get(var, ""))
    for key in ("user.name", "user.email"):
        git = subprocess.run(["git", "config", "--get", key], capture_output=True, text=True, check=False)
        if git.returncode == 0:
            names.add(git.stdout.strip())
    return names


def configured_secrets():
    values = {value for key, value in os.environ.items() if PRIVATE_FIELD.fullmatch(key) and len(value) >= 4}
    env_file = Path(".env")
    if env_file.is_file():
        for line in env_file.read_text().splitlines():
            key, sep, value = line.removeprefix("export ").partition("=")
            if sep and PRIVATE_FIELD.fullmatch(key.strip()):
                value = value.strip().strip("\"'")
                if len(value) >= 4:
                    values.add(value)
    return values


class Sanitizer:
    def __init__(self, names=()):
        all_names = configured_identity().union(names)
        candidates = sorted((name.strip() for name in all_names if len(name.strip()) >= 3 and name != "root"),
                            key=len, reverse=True)
        self.identity_bytes = [name.lower().encode() for name in candidates]
        self.names = re.compile(r"(?<![\w])(?:" + "|".join(re.escape(name) for name in candidates) + r")(?![\w])",
                                re.I) if candidates else None
        self.secrets = sorted(configured_secrets(), key=len, reverse=True)

    def text(self, value):
        return self.short_text(value) if len(value) <= 256 else self.sanitize_text(value)

    @lru_cache(maxsize=16384)
    def short_text(self, value):
        return self.sanitize_text(value)

    def sanitize_text(self, value):
        for secret in self.secrets:
            value = value.replace(secret, MASK)
        value = PEM.sub(MASK, value)
        value = AUTH.sub(r"\1***", value)
        value = URL_AUTH.sub(r"\1", value)
        value = SHAPES.sub(MASK, value)
        value = ASSIGNMENT.sub(self.mask_assignment, value)
        value = IDENTITY_ASSIGNMENT.sub(self.mask_assignment, value)
        value = HOME.sub("[home]", value)
        value = EMAIL.sub(MASK, value)
        return self.names.sub(MASK, value) if self.names else value

    @staticmethod
    def mask_assignment(match):
        value = match[2]
        if value[0] in ('"', "'"):
            return match[1] + value[0] + MASK + value[0]
        if value in ("null", "true", "false"):
            return match[0]
        if re.search(r'["\']\s*:\s*$', match[1]):
            return match[1] + '"' + MASK + '"'
        return match[1] + MASK

    def structured(self, value):
        if isinstance(value, dict):
            return {self.text(key): MASK if PRIVATE_FIELD.fullmatch(key) and item is not None else self.structured(item)
                    for key, item in value.items()}
        if isinstance(value, list):
            output = []
            pending_credential = False
            for item in value:
                if pending_credential:
                    output.append(MASK)
                else:
                    output.append(self.structured(item))
                pending_credential = isinstance(item, str) and item.startswith("--") and bool(PRIVATE_FIELD.fullmatch(item[2:]))
            return output
        if isinstance(value, str):
            return self.text(value)
        return value

    def json_value(self, text):
        try:
            raw = json.loads(text)
        except (ValueError, RecursionError):
            return self.text(text)
        clean = self.structured(raw)
        return text if raw == clean else json.dumps(clean, ensure_ascii=False)

    def file_text(self, text, suffix):
        if suffix == ".json":
            return self.json_value(text)
        if suffix == ".jsonl":
            # Remove whole PEM blocks before splitting so key material spanning lines is removed.
            return "".join(self.json_value(line.rstrip("\r\n")) + ("\n" if line.endswith("\n") else "")
                           for line in PEM.sub(MASK, text).splitlines(keepends=True))
        return self.text(text)

    def database_bytes_contain_sensitive_text(self, path):
        contents = path.read_bytes()
        if any(secret.encode() in contents for secret in self.secrets):
            return True
        folded = contents.lower()
        if any(identity in folded for identity in self.identity_bytes):
            if self.names and self.names.search(contents.decode("utf-8", errors="replace")):
                return True
        # Check high-confidence signatures on old pages. Generic email detection runs on decoded
        # cells because adjacent fields in a SQLite record can form a spurious address.
        text = contents.decode("utf-8", errors="replace")
        return any(pattern.search(text) for pattern in (PEM, AUTH, SHAPES, HOME))


def portable_artifact(value):
    parts = PurePosixPath(value.replace("\\", "/")).parts
    if "artifacts" not in parts:
        return None
    parts = parts[parts.index("artifacts"):]
    if len(parts) < 3 or not all(SAFE_SEGMENT.fullmatch(part) for part in parts):
        return None
    return PurePosixPath(*parts).as_posix()


def copy_artifacts(source, destination, sanitizer, omitted):
    root = source / "artifacts"
    references = {}
    if not root.is_dir() or root.is_symlink():
        return references
    for path in sorted(root.rglob("*")):
        relative = path.relative_to(source).as_posix()
        if path.is_dir() and not path.is_symlink():
            continue
        if (path.is_symlink() or not path.is_file() or path.suffix not in FILE_TYPES
                or portable_artifact(relative) != relative or sanitizer.text(relative) != relative):
            omitted["unsupported artifact file"] += 1
            continue
        # Keep operational limits independent of the input file's name and contents.
        if path.stat().st_size > 32 * 1024 * 1024:
            omitted["large artifact file"] += 1
            continue
        try:
            content = path.read_text(encoding="utf-8")
        except UnicodeError:
            omitted["non-UTF-8 artifact file"] += 1
            continue
        if "\x00" in content:
            omitted["binary artifact file"] += 1
            continue
        clean = sanitizer.file_text(content, path.suffix).encode()
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(clean)
        references[relative] = (len(clean), hashlib.sha256(clean).hexdigest())
    return references


def tables(connection):
    return [row[0] for row in connection.execute(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")]


def primary_keys(connection, table):
    return [row[1] for row in sorted(connection.execute(f"PRAGMA table_info({quote(table)})"), key=lambda row: row[5]) if row[5]]


def inventory(connection):
    counts = {}
    signature = hashlib.sha256()
    for table in tables(connection):
        key = ", ".join(map(quote, primary_keys(connection, table)))
        counts[table] = connection.execute(f"SELECT count(*) FROM {quote(table)}").fetchone()[0]
        if key:
            for row in connection.execute(f"SELECT {key} FROM {quote(table)} ORDER BY {key}"):
                signature.update(json.dumps(row, ensure_ascii=False).encode() + b"\n")
    return counts, signature.hexdigest()


def clean_row(table, row, sanitizer, references):
    cleaned = {}
    for key, value in row.items():
        if isinstance(value, bytes):
            raise ValueError("Unexpected binary value in a database table")
        if isinstance(value, str):
            if key.endswith("_json") or key == "tracks":
                value = sanitizer.json_value(value)
            else:
                value = sanitizer.text(value)
            cleaned[key] = value
    if table == "runs":
        for key, phase in (("workspace_path", "agent"), ("eval_workspace_path", "eval")):
            if row.get(key):
                cleaned[key] = f"workspaces/{row['id']}/{phase}"
    if table == "artifacts":
        relative = portable_artifact(row["path"])
        if relative in references:
            cleaned["path"] = relative
            cleaned["bytes"], cleaned["sha256"] = references[relative]
        else:
            cleaned["path"] = "artifacts/" + row["run_id"] + "/unavailable-" + hashlib.sha256(row["kind"].encode()).hexdigest()[:16] + ".txt"
            cleaned["bytes"] = cleaned["sha256"] = None
    if table == "perf_sessions" and row.get("stdout_path"):
        relative = portable_artifact(row["stdout_path"])
        cleaned["stdout_path"] = relative if relative in references else None
    return {key: value for key, value in cleaned.items() if row[key] != value}


def verify_database(connection):
    if connection.execute("PRAGMA integrity_check").fetchall() != [("ok",)]:
        raise ValueError("A database failed SQLite's integrity check")
    if connection.execute("PRAGMA foreign_key_check").fetchone() is not None:
        raise ValueError("A database failed SQLite's foreign-key check")


def build_database(source, target, sanitizer, references):
    with closing(read_only(source)) as original, closing(sqlite3.connect(":memory:")) as working:
        before = inventory(original)
        original.backup(working)
        working.row_factory = sqlite3.Row
        for table in tables(working):
            keys = primary_keys(working, table)
            if not keys:
                if working.execute(f"SELECT 1 FROM {quote(table)} LIMIT 1").fetchone():
                    raise ValueError("Cannot sanitize a table without a stable row identity")
                continue
            for raw in working.execute(f"SELECT * FROM {quote(table)}").fetchall():
                row = dict(raw)
                changes = clean_row(table, row, sanitizer, references)
                if any(key in changes for key in keys):
                    raise ValueError("A database primary key contains sensitive information")
                if changes:
                    assignments = ", ".join(f"{quote(key)}=?" for key in changes)
                    predicate = " AND ".join(f"{quote(key)}=?" for key in keys)
                    working.execute(f"UPDATE {quote(table)} SET {assignments} WHERE {predicate}",
                                    [*changes.values(), *(row[key] for key in keys)])
        working.commit()
        working.execute("VACUUM INTO ?", (str(target),))
    with closing(read_only(target)) as clean:
        verify_database(clean)
        after = inventory(clean)
        if before != after:
            raise ValueError("Sanitized database changed row counts or primary keys")
        return after[0]


def check_tree(data, sanitizer):
    findings = Counter()
    references = {}
    databases = []
    for path in data.rglob("*"):
        relative = path.relative_to(data).as_posix()
        if path.is_symlink():
            findings["symlinks"] += 1
            continue
        if path.is_dir():
            if relative not in {"artifacts", "backups"} and not relative.startswith("artifacts/"):
                findings["unexpected directories"] += 1
            continue
        if relative == "alb.sqlite" or (path.parent == data / "backups" and BACKUP.fullmatch(path.name)):
            databases.append(path)
            continue
        if relative == "share-report.json" or (relative.startswith("artifacts/") and path.suffix in FILE_TYPES):
            if sanitizer.text(relative) != relative or (relative.startswith("artifacts/") and portable_artifact(relative) != relative):
                findings["sensitive or unexpected artifact path"] += 1
            try:
                content = path.read_text(encoding="utf-8")
            except UnicodeError:
                findings["uninspectable files"] += 1
                continue
            if "\x00" in content or sanitizer.file_text(content, path.suffix) != content:
                findings["sensitive or uninspectable file contents"] += 1
            if relative.startswith("artifacts/"):
                payload = path.read_bytes()
                references[relative] = (len(payload), hashlib.sha256(payload).hexdigest())
        else:
            findings["unexpected files"] += 1
    if data / "alb.sqlite" not in databases:
        findings["missing primary database"] += 1
    for path in databases:
        if sanitizer.database_bytes_contain_sensitive_text(path):
            findings["database files containing sensitive text on disk"] += 1
        with closing(read_only(path)) as connection:
            verify_database(connection)
            connection.row_factory = sqlite3.Row
            for table in tables(connection):
                for raw in connection.execute(f"SELECT * FROM {quote(table)}"):
                    row = dict(raw)
                    changes = clean_row(table, row, sanitizer, references)
                    if changes:
                        findings["database rows needing cleanup"] += 1
    return findings


def build(source, destination, sanitizer):
    if destination.exists() or destination.is_relative_to(source) or source.is_relative_to(destination):
        raise ValueError("Choose a new destination outside the source directory")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".share-", dir=destination.parent) as temp:
        draft = Path(temp)
        omitted = Counter()
        for item in source.iterdir():
            if item.name not in {"alb.sqlite", "backups", "artifacts"}:
                omitted["local or unrecognized top-level entries"] += 1
        references = copy_artifacts(source, draft, sanitizer, omitted)
        counts = build_database(source / "alb.sqlite", draft / "alb.sqlite", sanitizer, references)
        backups = source / "backups"
        if backups.is_dir() and not backups.is_symlink():
            (draft / "backups").mkdir()
            for backup in sorted(backups.iterdir()):
                if backup.is_file() and not backup.is_symlink() and BACKUP.fullmatch(backup.name):
                    build_database(backup, draft / "backups" / backup.name, sanitizer, references)
                else:
                    omitted["unrecognized backup entries"] += 1
        with closing(read_only(draft / "alb.sqlite")) as connection:
            withheld = connection.execute("SELECT count(*) FROM artifacts WHERE sha256 IS NULL").fetchone()[0]
        report = {"databaseRows": counts, "includedArtifactFiles": len(references),
                  "withheldArtifactReferences": withheld, "omittedEntries": dict(omitted)}
        (draft / "share-report.json").write_text(json.dumps(report, indent=2) + "\n")
        findings = check_tree(draft, sanitizer)
        if findings:
            raise ValueError("Sanitized dataset still has findings: " + json.dumps(findings))
        draft.rename(destination)
        return report


def install(source, sanitizer):
    private = source.with_name(source.name + "-private")
    rollback = private / "legacy-data"
    private.mkdir(mode=0o700, exist_ok=True)
    if rollback.exists() or rollback.is_symlink() or private.is_symlink():
        raise ValueError("The private rollback location is already occupied or is a symbolic link")
    with tempfile.TemporaryDirectory(prefix="install-", dir=private) as temp:
        prepared = Path(temp) / "prepared"
        before = source_state(source)
        report = build(source, prepared, sanitizer)
        if source_state(source) != before:
            raise ValueError("Source data changed during preparation. Stop the dashboard before continuing.")
        source.rename(rollback)
        try:
            prepared.rename(source)
        except OSError:
            rollback.rename(source)
            raise
    return report


def source_state(source):
    return {path.relative_to(source): (path.lstat().st_size, path.lstat().st_mtime_ns)
            for path in source.rglob("*")}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--identities-file", type=Path, help="Local UTF-8 file with additional names or machine identities, one per line")
    subcommands = parser.add_subparsers(dest="command", required=True)
    create = subcommands.add_parser("prepare")
    create.add_argument("source", type=Path)
    create.add_argument("destination", type=Path)
    apply = subcommands.add_parser("install", help="Replace the source with a verified copy and keep the original private")
    apply.add_argument("source", type=Path)
    check = subcommands.add_parser("audit")
    check.add_argument("directory", type=Path)
    args = parser.parse_args()
    sanitizer = Sanitizer(args.identities_file.read_text().splitlines() if args.identities_file else [])
    try:
        if args.command in {"prepare", "install"}:
            if args.source.is_symlink() or (args.source / "alb.sqlite").is_symlink():
                raise ValueError("The data directory and primary database must not be symbolic links")
            source = args.source.resolve()
            if args.command == "install":
                report = install(source, sanitizer)
            else:
                report = build(source, args.destination.resolve(), sanitizer)
            print(json.dumps(report, indent=2))
        else:
            findings = check_tree(args.directory.resolve(), sanitizer)
            print(json.dumps({"findings": dict(findings)}, indent=2))
            return 1 if findings else 0
    except (OSError, sqlite3.Error):
        parser.exit(1, "The dataset could not be read, rebuilt or written. Check file types and permissions.\n")
    except ValueError as failure:
        parser.exit(1, str(failure) + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
