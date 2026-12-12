#!/bin/sh
set -e
case "$ROLE" in
    ingestion) default_port=7001 ;;
    indexing) default_port=7002 ;;
    search) default_port=7003 ;;
    feeder) default_port= ;;
    loadgen) exec java $JAVA_OPTS -cp /app/loadgen.jar bdsm.integration.load.ClusterLoad "$@" ;;
    loadreport) exec java $JAVA_OPTS -cp /app/loadgen.jar bdsm.integration.load.ClusterReport "$@" ;;
    *) echo "ROLE must be one of: ingestion, indexing, search, feeder, loadgen, loadreport (got '$ROLE')" >&2; exit 64 ;;
esac

register() {
    host="${ADVERTISE_HOST:-$(hostname -i | cut -d' ' -f1)}"
    port="${ADVERTISE_PORT:-$default_port}"
    id="${INSTANCE_ID:-$(hostname)}"
    body=$(cat <<EOF
{"ID":"$id","Name":"$ROLE","Address":"$host","Port":$port,"Meta":{"node":"${NODE_ID:-$(hostname)}"},
 "Check":{"HTTP":"http://$host:$port${CONSUL_CHECK_PATH:-/status}","Interval":"2s","Timeout":"1s","DeregisterCriticalServiceAfter":"1m"}}
EOF
)
    while true; do
        curl -sf -o /dev/null --max-time 3 -X PUT --data "$body" "http://$CONSUL_ADDR/v1/agent/service/register" \
            || echo "Could not register $id in Consul at $CONSUL_ADDR" >&2
        sleep "${CONSUL_REGISTER_INTERVAL_S:-30}"
    done
}

if [ -n "$CONSUL_ADDR" ] && [ -n "$default_port" ]; then
    register &
fi

exec java $JAVA_OPTS -jar "/app/$ROLE.jar" "$@"
