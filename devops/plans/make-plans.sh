#!/bin/bash
set -eu
if [ $# -lt 3 ]; then
    echo "Usage: bash devops/plans/make-plans.sh GATEWAY_IP WORKER_IP WORKER_IP [MORE_IPS]"
    echo "With 3 or 4 addresses: PC1 is the gateway, PC2 and PC3 are workers, PC4 runs the load."
    echo "With 5 or more: PC1 is the gateway, PC2 to PC5 are workers, the rest run the load."
    exit 64
fi
here=$(cd "$(dirname "$0")" && pwd)
worker_count=2
mongo=PC2
steps=benchmark-three-pcs
if [ $# -ge 5 ]; then
    worker_count=4
    mongo=PC2,PC3,PC4
    steps=benchmark
fi
gateway=PC1@$1
shift
index=1
workers=
clients=
for address in "$@"; do
    index=$((index + 1))
    if [ $index -le $((worker_count + 1)) ]; then
        workers=$workers,PC$index@$address
    else
        clients=$clients,PC$index@$address
    fi
done
common="search.check.path=/ready\nagent.token=stage3\ngateway=$gateway\nworkers=${workers#,}\n"
if [ -n "$clients" ]; then
    common="${common}clients=${clients#,}\n"
fi
printf "design=central\nmongo=$mongo\n$common" > central.properties
printf "design=replicated\n$common" > replicated.properties
cp "$here/$steps.example.txt" central.steps
cp "$here/$steps-replicated.example.txt" replicated.steps
echo "Wrote central.properties, replicated.properties, central.steps and replicated.steps."
echo "Plan of the central design:"
cat central.properties
