# Deployment

This folder runs the two designs on several PCs, or on one PC as a simulated cluster. Every PC only needs Docker Desktop and this folder; the images come from ghcr.io.

## Images

| Image | Content |
|---|---|
| `stage3-worker` | ingestion, indexing, search, feeder and the load generator, chosen with `ROLE` |
| `stage3-broker` | ActiveMQ 6.2.0 with `docker/activemq/activemq.xml` (redelivery plugin) |
| `stage3-gateway` | Nginx and consul-template, routing `/search`, `/search/filters` and `/books/{id}` to the search instances that Consul reports healthy |
| `stage3-books` | the 2,020 benchmark books as `pg<id>.txt`, and their ids in `/books/ids.txt` |

The first three are built and published by the workflows. The books are not in the repository, so `stage3-books` is built from the Stage 2 benchmark cache and pushed by hand:

```
docker build -f deploy/books/Dockerfile -t ghcr.io/big-data-system-management/stage3-books:latest <stage 2 repo>/benchmark/cache
docker push ghcr.io/big-data-system-management/stage3-books:latest
```

## Simulated cluster on one PC

`central/cluster.yml` and `replicated/cluster.yml` start the broker, Consul, the gateway and two fake PCs (`pc1`, `pc2`) with ingestion, indexing and search each. The central one also starts a three-member replica set.

```
docker compose -f deploy/central/cluster.yml --profile books up -d
powershell -File deploy/scripts/request-books.ps1 -Count 200
curl "http://localhost/search?q=whale"
docker compose -f deploy/central/cluster.yml --profile books --profile tools down
```

Set `GATEWAY_PORT=8080` if port 80 is taken. The cluster uses the ports 27017 to 27019, 61616 and 8161 like the development `docker-compose.yml`, so stop that one first. Always stop with the same `--profile` flags you started with, or the `books` container stays and the next start fails with "network not found".

## Lab cluster

One PC is the gateway node. It runs the broker, Consul, the gateway and versitygw, the S3 storage on port 7070 that holds the datalake and the benchmark results. The other PCs are worker nodes, and each one chooses what it runs with profiles: `books`, `mongo` (central only), `ingestion`, `indexing` and `search`. Client PCs only run the load generator.

`scripts/start-node.ps1` writes the `.env` of the PC (its name, its 10.22 address, the gateway address, the profiles) and starts its compose file. `scripts/stop-node.ps1` stops it again with every profile. Each service registers itself in Consul with the address of its PC, so the gateway reaches it through the published port.

Check every PC first. It reports Docker, the kernel, memory, the lab address, the clock offset with the gateway PC and whether the ports of the gateway and of the other PCs answer. A port that does not answer from another PC is usually the Windows firewall.

```
.\deploy\scripts\check-lab.ps1 -GatewayIp 10.22.146.10 -Peers 10.22.146.11,10.22.146.12
```

The memory that matters is the memory of the Docker Desktop VM, which `check-lab.ps1` prints, often half of the PC. By default MongoDB takes half of it for its cache and each Java service may grow to 2 GB, which does not fit in 8 GB next to three services. `check-lab.ps1` prints a memory plan for that PC, for example `-MongoCacheGB 1 -ServiceJavaOpts -Xmx768m -SearchJavaOpts -Xmx1792m` for 8 GB, and those values go to `start-node.ps1` as they are.

Central design, in this order:

```
.\deploy\scripts\start-node.ps1 -Role gateway
.\deploy\scripts\start-node.ps1 -GatewayIp 10.22.146.10 -Profiles books,mongo,ingestion,indexing,search -MongoMembers 10.22.146.11:27017,10.22.146.12:27017,10.22.146.13:27017
```

The second line runs on every worker; the ones without a MongoDB member leave `mongo` out of the profiles. When the three members are up, run it once more on one of them with `-InitReplicaSet`. The replicated design is the same with `-Design replicated` and without MongoDB, and with `-SearchCheckPath /ready`, so that Consul and the gateway only send searches to replicas that have caught up; with `/status`, a replica that is still catching up answers with missing books.

## Loading books

The feeder only requests ranges and the benchmark ids are not consecutive, so `request-books.ps1` publishes `BookRequested` for a list of ids through the web API of the broker. With `-Count 500` it takes the first 500 ids of the books image.

```
.\deploy\scripts\request-books.ps1 -BrokerHost 10.22.146.10 -Count 2000
.\deploy\scripts\check-integrity.ps1 -Targets 10.22.146.11:7003,10.22.146.12:7003 -Count 2000 -Report integrity.json
```

`check-integrity.ps1` asks every search instance for `/books/{id}` of each book and compares the totals of a few queries between instances. It exits with 1 if a book is missing or two instances disagree.

## Benchmarks

Every client PC runs the same command with the same run id and start time. The load generator waits until that time, so all clients start together (the report shows the spread in `start_spread_ms`, a few ms in the tests). It writes one line per request with its latency and status, and uploads the file to the storage of the gateway node.

```
.\deploy\scripts\run-load.ps1 -GatewayIp 10.22.146.10 -RunId central-4c-run1 -StartAt 11:42:00 -Users 8 -DurationSeconds 60
.\deploy\scripts\collect-results.ps1 -GatewayIp 10.22.146.10 -RunId central-4c-run1
```

`collect-results.ps1` downloads the files of the run and writes `summary.csv`, with the global p50, p95 and p99 over the raw latencies of all clients, and `timeline.csv`, with requests, errors and p95 per second. The clocks must agree for the timeline and the start time; `check-lab.ps1` warns above 5 s.

`run-load.ps1` also samples the CPU of the client PC every 2 s and uploads the average and maximum. `collect-results.ps1` prints them and warns when a client reached 95 %, because then the client may be the bottleneck and not the cluster. Before the clients start, one PC records the configuration of the run, since the report has to give the physical PCs and the instances of every configuration:

```
.\deploy\scripts\record-run.ps1 -RunId central-w4-run1 -Design central -GatewayIp 10.22.146.10 -WorkerPcs PC2,PC3,PC4,PC5 -MongoPcs PC2,PC3,PC4 -ClientPcs PC6,PC7 -UsersPerClient 8 -Notes "first run"
```

Every request sent inside the window is counted, also when its answer arrives after the window ends, so a request that hangs at the end shows up as slow or as an error (status 0 after the 30 s timeout). The load model is closed: each simulated user waits for its answer before sending the next request. When the system slows down, the clients also send less, so the throughput falls instead of a queue growing. The report has to say this next to the numbers.

## Failures

`chaos.ps1` runs on the PC of the containers to break. It kills, stops, pauses or disconnects them from the network, waits, brings them back, waits for their health URLs and uploads the times of these events with the same run id, so they appear in the timeline next to the errors. Several containers go down in the same `docker` call, so a whole worker fails at once. With `-StartAt` it waits until a given time, and two PCs given the same time fail together.

```
.\deploy\scripts\chaos.ps1 -Container stage3-search -Action kill -DownSeconds 20 -CheckUrl http://localhost:7003/status -RunId central-w4-chaos1 -GatewayIp 10.22.146.10
.\deploy\scripts\chaos.ps1 -Container stage3-ingestion,stage3-indexing,stage3-search,stage3-mongo -StartAt 12:10:00 -DownSeconds 30 -CheckUrl http://localhost:7003/status -RunId central-w4-chaos2 -GatewayIp 10.22.146.10
```

The second line, run on PC4 and PC5 with the same time, takes down two workers together. PC5 has no MongoDB, so there `stage3-mongo` is left out.

On one PC with a single search instance, killing it for 10 s gave 2 s of requests waiting for the 1 s connect timeout of the gateway, then fast 503 answers, and normal answers again in the same second the instance was healthy. With two instances the gateway removes a stopped one in about 4 s and no request fails.

Between two runs of the replicated design, stop the search instances, delete the `snapshots` volume of each worker and remove the queues of instances that are gone:

```
.\deploy\scripts\remove-orphan-queues.ps1 -BrokerHost 10.22.146.10 -WhatIf
```

Without `-WhatIf` it asks before removing each queue, since a queue without consumer can also belong to an instance that is only down for a moment.

## Logs for the node by task matrix

Ingestion and indexing write one line per task (`node=PC2 instance=PC2-indexing-1 role=indexing task=index book=11 result=ok ms=512`), and the gateway writes one line per request with the search instance that answered it (`backend=10.22.146.11:7003`). `docker compose down` deletes these logs together with the containers, so at the end of each design, before `stop-node.ps1`, save them on every PC, starting with the gateway node:

```
.\deploy\scripts\save-logs.ps1 -GatewayIp 10.22.146.10 -Label central
```

It saves the logs of the `stage3-*` containers of the PC in `.\logs` and uploads them to the `results` bucket of the gateway node. On the gateway node it also saves the search instances registered in Consul, which give the PC behind each backend address, so run it there while the workers are still up. Before leaving, one PC downloads the logs of each design to `.\logs\<label>` and builds the matrix with `benchmark/task_matrix.py`, in a container so that the PC needs no Python:

```
.\deploy\scripts\save-logs.ps1 -GatewayIp 10.22.146.10 -Label central -Download
docker run --rm -v "${PWD}\logs\central:/logs" -v "${PWD}\benchmark:/benchmark:ro" python:3.12-slim python /benchmark/task_matrix.py /logs --out-dir /logs/matrix
```

The PCs are wiped when they restart, so copy the `results` and `logs` folders off the lab before leaving.

## Rehearsal plan

The statement asks for at least two instances of every service on different physical PCs, at least three scaling configurations counted in physical PCs, and a failure of two or three nodes at once while enough of them stay alive. So the scaling changes the number of workers with the same load, and the clients stay fixed. With 7 PCs:

PC1 is the gateway node. PC2 to PC5 are workers with ingestion, indexing and search; in the central design PC2, PC3 and PC4 also hold one member of the replica set each. PC6 and PC7 are clients, and one of them also runs `record-run.ps1`, `check-integrity.ps1` and `collect-results.ps1`.

The scaling configurations are 4, 3 and 2 workers, with the same clients and users per client, so all of them keep two instances of each service on different PCs. They go down from 4 and not up from 2: in the replicated design a search instance that joins late misses the books published before its queue existed while the resync is still simulated. To leave a configuration, stop the services of PC5 and then of PC4 with `docker stop stage3-ingestion stage3-indexing stage3-search`; in the central design the MongoDB member of PC4 keeps running.

The lab session lasts two hours, so the plan takes 70 minutes and leaves the rest for problems.

0 to 10 min: start Docker Desktop on every PC, start the pulls (the books image is about 1 GB), run `check-lab.ps1` on all PCs and fix any port that does not answer.

10 to 20 min: central design on PC2 to PC5, replica set initiated, 2,000 books requested, integrity check.

20 to 32 min: central scaling with 4, 3 and 2 workers, two runs of 60 s each, recording every run.

32 to 42 min: start the services of PC4 and PC5 again. Central failures under load: one worker down, then PC4 and PC5 down together with `-StartAt` (two workers stay alive and the replica set keeps its majority). Last, the limit test: two MongoDB members down at once, so the replica set has no primary. Integrity check after each one.

42 to 47 min: save the logs of the central design on every PC, then stop the central workers and start the replicated design on PC2 to PC5.

47 to 57 min: 2,000 books again, integrity check, the same scaling runs as for central.

57 to 67 min: replicated failures: one worker down, two workers down together, then all search instances restarted with `SNAPSHOT_WAIT_MS=10000` (each one asks for a resync, see the known limits). Integrity check after each one.

67 to 70 min: save the logs of the replicated design on every PC, collect every run, check that each one has its configuration recorded, and download the logs of both designs.

If something changes during the session, the run id and `record-run.ps1` keep track of it. If the clients do not load the cluster enough and their CPU stays low, raise the users per client. If a client reaches 95 % CPU, the client is the bottleneck: PC5 becomes a client (`stop-node.ps1` and nothing else to start, since clients only run `run-load.ps1`), which leaves 1 gateway, 3 workers and 3 clients. Then the scaling is 3, 2 and 1 workers, the one with 1 worker only as a baseline, and the failure of two nodes leaves one alive. With fewer PCs, clients go before workers; the minimum is 1 gateway, 3 workers (the three MongoDB members) and 1 client. With more PCs, the extra ones become clients.

## Known limits

A search instance of the replicated design that restarts cannot rely on its own snapshot, even on the same PC. The books it applied after its last snapshot were already acknowledged to the broker, so they are not in its queue anymore. It waits `SNAPSHOT_WAIT_MS` for a newer snapshot and then asks indexing for a resync. In the tests it came back in 12 s with every book only because the resync is still simulated; with the real resync events every restart makes indexing send the 2,020 books again. For the step where all search instances restart at once, indexing will answer all the requests with a single resend.
