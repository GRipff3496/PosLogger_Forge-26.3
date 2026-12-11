# PosLogger

Minecraft Forge mod (client-side) that periodically scans nearby entities and logs their positions to timestamped text files, plus a companion Python script that consolidates and filters those logs.

## Overview

The project has two independent parts that share one configuration file:

1. **Java mod (`posloggermod`)** — a Forge client mod that every N ticks scans entities within a 256-block radius around the player and writes their type, name, and coordinates to a `.txt` file.
2. **Python filter (`logFilter.py`)** — a standalone script that reads all raw `.txt` logs, keeps only lines matching a configured substring, writes the result to a single output file, and (optionally) deletes the raw sources.

Both read the same `config/settings.json` (`variables` section).

## Requirements

| Part | Requirement |
|---|---|
| Java mod | **JDK 17**, Gradle/Maven (Forge, Gson, SLF4J are resolved by the build tool) |
| Python filter | **Python 3.9+** (uses built-in generics like `list[str]`); no third-party packages |

The Python side has **no external dependencies**, so `pip install -r requirements.txt` is a no-op but supported.

## Repository layout

```
PosLogger_Forge-26.3/
├── config/
│   └── settings.json          # Shared config (Java + Python)
├── src/main/java/net/gripff/posloggermod/
│   ├── PosLoggerMod.java      # Mod entry point, client tick handler
│   ├── ModSettings.java       # Loads config/settings.json
│   ├── EntityScanner.java     # Scans entities in a 256-block AABB
│   ├── FileWriter.java        # Atomic writer for raw logs
│   └── Config.java            # Empty stub (Forge Config not used; safe to delete)
├── logFilter.py               # Python filter script
├── requirements.txt           # Empty (comments only)
├── .gitignore
└── README.md
```

> The exact location of `logFilter.py` matters: it resolves `config/settings.json` relative to its own directory via `../config/settings.json`. Keep it in a subdirectory of the project root, or adjust `CONFIG_FILE` in the script.

## How it works

### Java mod

- On every client tick (`TickEvent.ClientTickEvent.Post`), `PosLoggerMod`:
  1. loads settings once (first tick only),
  2. skips work when no world is loaded,
  3. counts ticks and triggers a scan every `mod_interval_ticks` (default `2400` = 2 minutes).
- `EntityScanner.scanAndLog()` builds an `AABB` spanning ±256 blocks horizontally and the full world height (`-64`..`319`), fetches all entities, and passes them to `FileWriter.writeLog()`.
- `FileWriter` serializes each entity as one line and writes it **atomically** (write to `.tmp`, then rename):

  ```
  [PosLogger] <registry_id> <display_name> <x> <y> <z>
  ```

  Example:

  ```
  [PosLogger] minecraft:zombie Zombie 123.45 64.00 -78.90
  ```

  Files are named `poslogger_dd-MM-yyyy_HH-mm-ss.txt`.

### Python filter

`logFilter.py` performs a single pass:

1. validates config and `mod_logs_path`,
2. collects all `.txt` files in `mod_logs_path`,
3. reads all lines,
4. keeps lines containing `filter_by` (case-insensitive),
5. writes them to `filtered_logs_path`,
6. if writing succeeded and `delete_old_logs` is `true`, deletes the raw `.txt` files.

Raw files are deleted **only after a successful write** — if nothing matches the filter, nothing is written and nothing is deleted.

## Configuration

All settings live in `config/settings.json`:

```json
{
    "comment_": "Global variables for the project. Paths are absolute.",
    "variables": {
        "mod_logs_path": "E:/.../posloggerreports",
        "filtered_logs_path": "E:/.../filtered/filtered.log",
        "logfilter_logs_path": "E:/.../logs/logFilter.log",
        "filter_by": "minecraft:player",
        "delete_old_logs": true,
        "mod_interval_ticks": 2400
    }
}
```

| Key | Used by | Description |
|---|---|---|
| `mod_logs_path` | Java, Python | Directory for raw `poslogger_*.txt` logs. Created by the mod if missing. |
| `filtered_logs_path` | Python | Output file for consolidated filtered lines (overwritten each run). |
| `logfilter_logs_path` | Python | The script's own rotating log (≈1 MB × 3 backups). Empty → logs to console. |
| `filter_by` | Python | Case-insensitive substring; only matching lines are kept. |
| `delete_old_logs` | Python | Delete raw `.txt` files after a successful write. |
| `mod_interval_ticks` | Java | Ticks between scans (min clamped to 20). |

Editing the config while the game is running has no effect until restart (settings are loaded once).

## Usage

### Build and run the mod

```bash
./gradlew build        # or: ./gradlew runClient
```

Install the resulting jar into your Forge client as usual.

### Run the Python filter

```bash
# Optional: create a virtual environment
python -m venv .venv
.venv\Scripts\Activate.ps1      # Windows PowerShell
# source .venv/bin/activate     # Linux/macOS

pip install -r requirements.txt  # no-op, but supported

python logFilter.py
```

Exit codes:

- `0` — success (including "no files to process"),
- `1` — configuration error (missing paths, missing directory, empty `filter_by`).

## Example workflow

1. Start Minecraft with the mod installed.
2. Play; every 2 minutes a `poslogger_*.txt` file appears in `mod_logs_path`.
3. Run `python logFilter.py`.
4. Filtered lines land in `filtered_logs_path`; raw files are removed if `delete_old_logs` is enabled.
5. Check `logfilter_logs_path` for the script's own log of what it did.

## Design notes

- **Atomic writes (Java).** Raw logs are written to a `.tmp` file and renamed into place (`ATOMIC_MOVE`, with a fallback to a regular move on filesystems that don't support it). Readers never see a partially written file.
- **Safe deletion (Python).** Source files are removed only after the filtered output has been written successfully, preventing data loss when the filter matches nothing or the write fails.
- **Client-only.** The mod uses client APIs (`Minecraft.getInstance()`) and is subscribed with `Dist.CLIENT`, so it is never loaded on a dedicated server.
- **No third-party Python packages.** Everything uses the standard library.

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `settings.json not found` in the mod log | Config missing at `config/poslogger/settings.json`, `./settings.json`, or the `-Dposlogger.settings=...` path. |
| Python: `KeyError` / traceback at startup | `config/settings.json` is missing a key or has invalid JSON. The Python script loads config at import time without validation. |
| Python: `mod_logs_path does not exist` | No scan has run yet. Start the mod first, or create the directory. |
| Nothing in `filtered_logs_path` | No lines matched `filter_by`, or there were no `.txt` files. |
| Mod scans too rarely / too often | Adjust `mod_interval_ticks` (20 ticks = 1 second; minimum 20). |
| Logs not written by the mod | `mod_logs_path` is empty or blank in the config. |

## Notes on `.gitignore`

The repository ignores build output, IDE files, the virtual environment, and generated directories (`run/`, `filtered/`, `logs/`, `posloggerreports/`). `config/settings.json` is intentionally tracked so both parts work on a fresh clone. Verify with:

```bash
git check-ignore -v config/settings.json   # should print nothing
```