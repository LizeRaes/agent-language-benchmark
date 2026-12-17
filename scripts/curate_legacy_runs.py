#!/usr/bin/env python3
"""Backfill operator-confirmed defaults for version-1 historical benchmark runs."""
import argparse
from collections import Counter
from contextlib import closing
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import sqlite3
from urllib.request import urlopen


def cli_version(value):
    # Store only product names and version numbers, never arbitrary CLI output.
    return value.strip() if isinstance(value, str) and re.fullmatch(
        r"[\w .()+-]{1,80}", value.strip(), re.ASCII
    ) and re.search(r"\d+\.\d+", value) else None


def get_profiles(agents, port, installed_versions):
    profiles = {}
    for agent in agents:
        with urlopen(f"http://127.0.0.1:{port}/api/agents/{agent}/config", timeout=15) as response:
            payload = json.load(response)
        current = installed_versions.get(agent) or cli_version(payload["status"].get("version"))
        profiles[agent] = (payload["defaultSettings"], current)
    return profiles


def curate(config, environment, row, defaults, current, recovered):
    changes = {}
    if not any((row["model"], config.get("model"), config.get("modelState"))):
        config["modelState"] = "agent_default"
        changes["modelState"] = "operator-confirmed default selection"
    if not config.get("agentSettings"):
        config["agentSettings"] = defaults
        changes["agentSettings"] = "operator-confirmed adapter defaults"
    if not any((row["skill_id"], config.get("skillId"))) and config.get("skillState") in (None, "unknown"):
        config["skillState"] = "disabled"
        changes["skillState"] = "operator-confirmed no skill"
    if not any(config.get(key) for key in ("mcp", "mcpBinding", "mcpFingerprint", "mcpState")):
        config["mcpState"] = "disabled"
        changes["mcpState"] = "operator-confirmed no MCP"
    if not cli_version(environment.get("agentCliVersion")):
        if version := (cli_version(recovered) or current):
            environment["agentCliVersion"] = version
            changes["agentCliVersion"] = "recorded CLI event" if cli_version(recovered) else "operator-confirmed same as installed CLI"
    if changes:
        config.setdefault("historicalCuration", {}).update(changes)
    return changes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("database", type=Path)
    parser.add_argument("--port", type=int, default=8085, help="Local dashboard port")
    parser.add_argument("--cli-version", action="append", default=[], metavar="AGENT=VERSION",
                        help="Verified installed CLI version when the dashboard has no version")
    parser.add_argument("--apply", action="store_true", help="Back up the database and apply the updates")
    args = parser.parse_args()
    path = args.database.resolve(strict=True)
    installed_versions = {}
    for pair in args.cli_version:
        agent, _, value = pair.partition("=")
        if not agent or not (version := cli_version(value)):
            parser.error("--cli-version requires AGENT=VERSION")
        installed_versions[agent] = version
    with closing(sqlite3.connect(path.as_uri() + "?mode=rw", uri=True, timeout=15)) as db:
        db.row_factory = sqlite3.Row
        if not args.apply:
            db.execute("PRAGMA query_only = ON")
        rows = db.execute("""
            SELECT id, agent, model, skill_id, config_json, environment_json,
                   CASE WHEN agent = 'claude-code' THEN (
                       SELECT json_extract(CASE WHEN json_valid(payload_json) THEN payload_json END, '$.claude_code_version')
                       FROM events
                       WHERE run_id = runs.id AND json_extract(CASE WHEN json_valid(payload_json) THEN payload_json END,
                                                               '$.claude_code_version') IS NOT NULL
                       ORDER BY seq LIMIT 1
                   ) END AS telemetry_version
            FROM runs
            WHERE json_valid(config_json)
              AND json_extract(config_json, '$.historical') = 1
              AND json_extract(config_json, '$.schemaVersion') = 1
            """).fetchall()
        profiles = get_profiles(sorted({row["agent"] for row in rows}), args.port, installed_versions)
        changes = Counter()
        missing_versions = Counter()
        updates = []
        for row in rows:
            config = json.loads(row["config_json"])
            environment = json.loads(row["environment_json"] or "{}") or {}
            defaults, current = profiles[row["agent"]]
            fields = curate(config, environment, row, defaults, current, row["telemetry_version"])
            changes.update(fields.keys())
            if not cli_version(environment.get("agentCliVersion")):
                missing_versions[row["agent"]] += 1
            if fields:
                updates.append((json.dumps(config, separators=(",", ":")), json.dumps(environment, separators=(",", ":")),
                                row["id"], row["config_json"], row["environment_json"]))
        if args.apply and updates:
            backup_dir = path.parent / "backups"
            backup_dir.mkdir(exist_ok=True, mode=0o700)
            stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
            backup = backup_dir / f"before-legacy-curation-{stamp}.sqlite"
            backup.touch(mode=0o600, exist_ok=False)
            with closing(sqlite3.connect(backup)) as snapshot:
                db.backup(snapshot)
            with db:
                cursor = db.executemany("""
                    UPDATE runs SET config_json = ?, environment_json = ?
                    WHERE id = ? AND config_json IS ? AND environment_json IS ?
                    """, updates)
                if cursor.rowcount != len(updates):
                    raise RuntimeError("Run metadata changed during curation. No updates were committed.")
            print(f"Backup: {backup}")
        print(json.dumps({"historicalRuns": len(rows), "changedRuns": len(updates), "fields": changes,
                          "missingCliVersions": missing_versions, "applied": args.apply}, sort_keys=True))


if __name__ == "__main__":
    main()
