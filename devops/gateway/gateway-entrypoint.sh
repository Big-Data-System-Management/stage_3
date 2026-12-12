#!/bin/sh
set -e
exec consul-template \
    -consul-addr="$CONSUL_ADDR" \
    -consul-retry-attempts=0 \
    -template "/etc/consul-template/gateway.ctmpl:/etc/nginx/conf.d/gateway.conf" \
    -exec "nginx -g 'daemon off;'" \
    -exec-reload-signal=SIGHUP \
    -log-level=info
