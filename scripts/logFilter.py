'''
Script that filters raw logs produced by the Java mod.
Run manually: processes all .txt files in mod_logs_path,
filters by filter_by, and writes the result to filtered_logs_path.
'''

import json
import logging
import os
import sys
from logging.handlers import RotatingFileHandler

# Directory of this script, used to locate settings.json relative to it.
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
# Settings live one level up, in config/settings.json (shared with the Java mod).
CONFIG_FILE = os.path.join(BASE_DIR, "..", "config", "settings.json")

# Load the "variables" section of the shared settings file at import time.
# Note: this runs on import, so any error here (missing file, bad JSON,
# missing key) will crash the script before main() — see notes below.
with open(CONFIG_FILE, 'r', encoding='utf-8') as configFile:
    settings = json.load(configFile)["variables"]

# Pull all configuration values into module-level globals.
modLogsPath = settings['mod_logs_path']           # Where raw .txt logs live
filteredLogsPath = settings['filtered_logs_path'] # Output file for filtered lines
logfilterLogsPath = settings['logfilter_logs_path'] # Log for this script's own actions
deleteOldLogs = settings['delete_old_logs']       # Whether to delete raw files after success
filterBy = settings['filter_by']                  # Substring to match (case-insensitive)


def setupLogging(logPath: str) -> logging.Logger:
    '''Registers logging for the script's actions.'''
    logger = logging.getLogger("logFilter")
    logger.setLevel(logging.DEBUG)
    # Clear existing handlers so repeated calls don't duplicate log output.
    logger.handlers.clear()

    if not logPath:
        # No path configured -> log to console instead of a file.
        handler = logging.StreamHandler()
    else:
        # Ensure the log directory exists before creating the rotating handler.
        os.makedirs(os.path.dirname(os.path.abspath(logPath)), exist_ok=True)
        # Rotate at ~1 MB, keep 3 backups (so at most ~4 MB total).
        handler = RotatingFileHandler(
            logPath,
            maxBytes=1_000_000,
            backupCount=3,
            encoding="utf-8",
        )

    handler.setFormatter(logging.Formatter(
        "%(asctime)s [%(levelname)s] %(message)s",
        datefmt="%Y-%m-%d %H:%M:%S",
    ))
    logger.addHandler(handler)
    return logger


# Logger is created at import time, so all functions below can use the global.
log = setupLogging(logfilterLogsPath)


def createFilesList(rawLogsPath: str) -> list[str]:
    '''Returns a list of .txt files in the given path.'''
    filesList = []
    try:
        # scandir is more efficient than listdir for large directories.
        for item in os.scandir(rawLogsPath):
            if item.is_file() and item.name.endswith('.txt'):
                filesList.append(item.name)
    except OSError as e:
        log.error("Failed to read directory %s: %s", rawLogsPath, e)

    log.debug("Files found: %d (%s)", len(filesList), filesList)
    return filesList


def readLog(rawFilesList: list[str], rawLogsPath: str) -> list[str]:
    '''Reads the listed files and returns a list of lines.'''
    logStrings = []
    for name in rawFilesList:
        fullPath = os.path.join(rawLogsPath, name)
        try:
            # errors='replace' prevents a single bad byte from aborting the read;
            # undecodable bytes become U+FFFD instead of raising UnicodeDecodeError.
            with open(fullPath, 'r', encoding='utf-8', errors='replace') as f:
                lines = f.readlines()
                logStrings.extend(lines)
                log.debug("Read %s: %d lines", name, len(lines))
        except OSError as e:
            # Missing/unreadable file -> warn and continue with the rest.
            log.warning("Failed to read %s: %s", fullPath, e)
    return logStrings


def createLog(filterLogsStrings: list[str], filteredLogsPath: str) -> bool:
    '''Overwrites the output file with filtered lines. True on success.'''
    if not filterLogsStrings:
        log.warning("Nothing to write: 0 filtered lines")
        return False
    try:
        os.makedirs(os.path.dirname(os.path.abspath(filteredLogsPath)), exist_ok=True)
        # Mode 'w' truncates the file: each run replaces the previous output.
        with open(filteredLogsPath, 'w', encoding='utf-8') as f:
            f.writelines(filterLogsStrings)
        log.info("Wrote lines: %d -> %s", len(filterLogsStrings), filteredLogsPath)
        return True
    except OSError as e:
        log.error("Failed to write %s: %s", filteredLogsPath, e)
        return False


def filterLog(rawLogStrings: list[str], filter_str: str) -> list[str]:
    '''Applies case-insensitive substring filtering.'''
    needle = filter_str.lower()
    result = [line for line in rawLogStrings if needle in line.lower()]
    log.debug("Filtered %d of %d lines by '%s'",
              len(result), len(rawLogStrings), filter_str)
    return result


def deleteOldLog(rawLogsPath: str, filesToDelete: list[str]) -> None:
    '''Deletes the specified .txt files. Call only after a successful write.'''
    if not deleteOldLogs:
        return
    removed = 0
    for name in filesToDelete:
        # Re-check the extension defensively — the caller passes names, but
        # this guard ensures only .txt files can ever be deleted.
        if not name.endswith('.txt'):
            continue
        fullPath = os.path.join(rawLogsPath, name)
        try:
            os.remove(fullPath)
            log.debug("Deleted %s", name)
            removed += 1
        except OSError as e:
            log.warning("Failed to delete %s: %s", fullPath, e)
    log.info("Source files deleted: %d", removed)


def main() -> int:
    '''One pass: read -> filter -> write -> (optionally) delete.'''
    # Validate required config before doing any work. Returning 1 signals
    # failure to the shell / scheduler.
    if not modLogsPath or not filteredLogsPath:
        log.critical("mod_logs_path or filtered_logs_path is not set")
        return 1

    if not os.path.isdir(modLogsPath):
        log.critical("mod_logs_path does not exist: %s", modLogsPath)
        return 1

    if not filterBy:
        log.critical("filter_by is empty in settings.json")
        return 1

    log.info("=== logFilter start ===")
    log.info("mod_logs_path: %s", modLogsPath)
    log.info("filtered_logs_path: %s", filteredLogsPath)
    log.info("filter_by: %s | delete_old_logs: %s", filterBy, deleteOldLogs)

    rawLogFiles = createFilesList(modLogsPath)
    if not rawLogFiles:
        # No input files is not an error — just report and exit successfully.
        log.warning("No .txt files in %s — nothing to process", modLogsPath)
        return 0

    rawLogs = readLog(rawLogFiles, modLogsPath)
    filteredLogs = filterLog(rawLogs, filterBy)

    # Only delete source files if writing the filtered output succeeded —
    # this prevents data loss when the write fails.
    if createLog(filteredLogs, filteredLogsPath):
        deleteOldLog(modLogsPath, rawLogFiles)

    log.info("=== Done: files=%d, lines=%d, filtered=%d ===",
             len(rawLogFiles), len(rawLogs), len(filteredLogs))
    return 0


if __name__ == "__main__":
    # Exit code from main() is passed to the OS; useful for cron/schedulers.
    sys.exit(main())