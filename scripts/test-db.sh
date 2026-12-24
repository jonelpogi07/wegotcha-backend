#!/usr/bin/env bash
# Throwaway PostgreSQL for tests that need a real database. Usage: scripts/test-db.sh start|stop
set -e
PG="${PG_BIN:-/c/Program Files/PostgreSQL/19/bin}"
DATA="${TMPDIR:-/tmp}/wegotcha-test-db"
case "$1" in
  start)
    if [ ! -f "$DATA/PG_VERSION" ]; then
      "$PG/initdb" -D "$DATA" -U postgres -A trust -E UTF8 --locale=C >/dev/null
    fi
    "$PG/pg_ctl" -D "$DATA" status >/dev/null 2>&1 ||
      "$PG/pg_ctl" -D "$DATA" -l "$DATA/log.txt" -o "-p 55432 -c listen_addresses=127.0.0.1 -c fsync=off" -w start >/dev/null
    echo "Test database ready on 127.0.0.1:55432" ;;
  stop) "$PG/pg_ctl" -D "$DATA" -m fast -w stop ;;
  *) echo "Usage: $0 start|stop"; exit 1 ;;
esac
