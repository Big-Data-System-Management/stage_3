#!/bin/sh
set -e
case "$ROLE" in
    ingestion|indexing|search|feeder) ;;
    *) echo "ROLE must be one of: ingestion, indexing, search, feeder (got '$ROLE')" >&2; exit 64 ;;
esac
exec java $JAVA_OPTS -jar "/app/$ROLE.jar" "$@"
