# DevOps

This folder holds everything that builds, deploys and measures the cluster: the compose files of both designs (`central/`, `replicated/`), the images of the gateway, the broker and the books (`gateway/`, `broker/`, `books/`), the plans of the lab (`plans/`) and the automation app (`automation/`) that drives all of it. The scripts that did this by hand before are kept in the tag `scripts-backup`.

## Images

| Image | Content |
|---|---|
| `stage3-worker` | ingestion, indexing, search, feeder and the load generator, chosen with `ROLE` |
| `stage3-broker` | ActiveMQ 6.2.0 with `docker/activemq/activemq.xml` (redelivery plugin) |
| `stage3-gateway` | Nginx and consul-template. It serves the web app (`webapp/`) at `/`, routes `/search`, `/search/filters` and `/books/{id}` to the search instances that Consul reports healthy, and answers `/cluster/search` with their health from Consul |
| `stage3-books` | the 2,020 benchmark books as `pg<id>.txt`, and their ids in `/books/ids.txt` |

The first three are built and published by the workflows, and `automation deliver` builds them on any PC. The books are not in the repository, so `stage3-books` is built from the Stage 2 benchmark cache and pushed by hand:

```
docker build -f devops/books/Dockerfile -t ghcr.io/big-data-system-management/stage3-books:latest <stage 2 repo>/benchmark/cache
docker push ghcr.io/big-data-system-management/stage3-books:latest
```

## The automation app

`automation/` is a Java app with the same hexagonal layout as the services: `architecture/{model, ports, domain, operations}` and `infrastructure/adapters`. What depends on the operating system (finding `docker`, the address of the PC, the CPU load, open ports) sits behind the `OperatingSystem` port, with a Windows and a Linux adapter chosen from `os.name` when the app starts. The containers are Linux in both cases, so a cluster can mix Windows and Linux PCs.

The lab PCs have no SSH and no administrator rights, so one PC cannot start containers on another by itself. Each PC runs an agent, a small HTTP server that only accepts a fixed set of orders (deploy this role, stop, list containers, check, logs) and only from someone who sends the token of the plan. The coordinator, on the gateway PC, reads the plan and sends the orders.

### Getting it

`mvn package` builds the app and then, with `jlink` and `jpackage`, a folder `target/distribution/automation` with its own reduced Java inside, about 40 MB, for the system where it was built. The workflow `Automation` runs it on Windows and on Linux and compresses the two folders. On every merge to `develop` it publishes them in the release `automation-latest` of the repository, which can be downloaded without logging in. A PC needs the repository folder (the zip from GitHub is enough), Docker, and the package of its system unzipped anywhere:

```
automation\automation.exe ...        (Windows)
automation/bin/automation ...        (Linux)
```

With a JDK 17 or newer, `mvn -f devops/automation/pom.xml package` leaves the same folder in `devops/automation/target/distribution/automation`, and also `target/automation.jar`, which runs with `java -jar` on both systems. `-Ddistribution.skip=true` builds only the jar. On Linux the JDK has to be complete, with its `jmods` folder: some distributions ship it in a separate package (on Fedora `java-25-openjdk-jmods`), and without it `jlink` stops with "java.security has been modified". The packages of the release do not need any of this, since they already carry their Java.

### The plan

A plan file lists the PCs and their role. `plans/lab.example.properties` is the plan of the lab with 7 PCs, `plans/three-pcs.example.properties` a smaller cluster with a gateway that also runs the load and two workers, and `plans/local.example.properties` runs everything on one PC. The `-replicated` variants of the first two use the replicated design, with no MongoDB. The plans of both designs set `search.check.path=/ready`, so that Consul only sends searches to an instance that is ready: one that reaches MongoDB in the central design, one with its whole index in the replicated one. Copy one, set the addresses and change the token.

`plans/make-plans.cmd` on Windows and `plans/make-plans.sh` on Linux write those files from the addresses of the PCs, in the folder they are called from: `central.properties` and `replicated.properties`, with the token `stage3`, and the suite of each design as `central.steps` and `replicated.steps`. The first address is the gateway. With five or more, the next four are workers and the rest clients; with three or four, the next two are workers and the fourth a client, and the suites are the ones of three PCs.

```
devops\plans\make-plans.cmd 10.22.146.10 10.22.146.11 10.22.146.12 10.22.146.13 10.22.146.14 10.22.146.15 10.22.146.16
bash devops/plans/make-plans.sh 10.22.146.10 10.22.146.11 10.22.146.12 10.22.146.13 10.22.146.14 10.22.146.15 10.22.146.16
```

```
design=central
agent.token=change-me
gateway=PC1@10.22.146.10
workers=PC2@10.22.146.11,PC3@10.22.146.12,PC4@10.22.146.13,PC5@10.22.146.14
mongo=PC2,PC3,PC4
clients=PC6@10.22.146.15,PC7@10.22.146.16
```

`book.source` is the folder ingestion reads the books from, `/app/books` (the books image) by default. `search.check.path` is the path Consul checks on every search instance, `/status` by default; with `/ready` the gateway only sends searches to the instances that report ready, in both designs. `java.service`, `java.search` and `mongo.cache.gb` set the memory of the services; with `auto` and `0` each agent works it out from the memory of its Docker VM. In 8 GB that gives a MongoDB cache of 1 GB, `-Xmx768m` for ingestion and indexing and `-Xmx1536m` for search.

### Commands

On every PC, from the repository folder, once:

```
automation agent --token change-me
```

On the coordinator:

| Command | What it does |
|---|---|
| `automation check --plan lab.properties` | Docker, memory, address, clock offset and the ports of the gateway and of the other workers, for every PC |
| `automation deploy --plan lab.properties [--workers 3] [--design replicated]` | Starts the gateway node, every worker with the profiles of its role, initiates the replica set and waits until the search instances are healthy in Consul. Running it again with fewer `--workers` stops the services of the last workers and keeps their MongoDB members |
| `automation status --plan lab.properties` | `/status` and `/ready` of every instance and the catalog of Consul |
| `automation logs --plan lab.properties --node PC3 --container stage3-search` | The last lines of a container of any PC |
| `automation stop --plan lab.properties [--remove-data]` | Stops every PC |
| `automation build [--skip-tests]` | `mvn package` in a Maven container, so the PC needs no JDK |
| `automation deliver [--tag latest] [--push]` | Builds the worker, broker and gateway images, and pushes them after `docker login ghcr.io` |

A port that `check` reports closed from another PC is usually the Windows firewall. The agent listens on port 7900, which also has to be reachable from the coordinator.

### Benchmarks

Every command takes `--plan FILE` and saves its files in `results/<run id>` on the coordinator (`--results DIR` to change it).

| Command | What it does |
|---|---|
| `automation books --plan lab.properties --run-id ID [--count N] [--workers N] [--stall-min 3]` | Requests the first N books of `stage3-books` and waits until the datalake and the search instance of every active worker have them all, or until the counts stop changing for `--stall-min` minutes. It fails at once if an instance does not report its count. Saves the counts every 2 s and a summary. The counts include the books that were already there, so start from a fresh `deploy` |
| `automation load --plan lab.properties --run-id ID [--users 8] [--warmup 10] [--duration 60] [--workers N] [--chaos SPEC] [--notes TEXT]` | Every client PC starts the load against the gateway at the same moment, with `--users` users each that send the next query when the previous one answers. Saves the settings of the run, every request, the CPU of each client, `summary.csv` and `timeline.csv` (one line per second) |
| `automation integrity --plan lab.properties --run-id ID [--count N] [--workers N]` | Checks that the search instance of every worker has every book and gives the same totals for the same queries |
| `automation collect-logs --plan lab.properties --label NAME` | Saves the whole log of every container of every PC, and the Consul catalog, in `results/logs-NAME` |
| `automation suite --plan lab.properties --steps FILE [--keep-going]` | Runs one command per line of FILE with the same plan, and stops at the first one that fails unless `--keep-going` |

`--workers N` and `--design` tell the command what the last `deploy` started, so give the same values to every command after it; the run records them.

`--chaos` stops containers during the load: `NODE:containers:kill|stop|pause:DOWN_SECONDS@AT_SECOND`, several separated by `;`. `PC4:ingestion+indexing+search:kill:30@20` kills the three containers of PC4 20 s after the warm-up and starts them again 30 s later. The agent of that PC records when they went down, when they started and when they answered healthy again.

`plans/benchmark.example.txt` is a suite for the central design: books, scaling with 4, 3 and 2 workers, two failures with an integrity check after each one, and the logs. `plans/benchmark-replicated.example.txt` does the same with the replicated design. `plans/benchmark-three-pcs.example.txt` and its `-replicated` variant are the short version for the plans of three PCs: 200 books, 2 and 1 workers and one failure of PC3.

The loads with `--chaos` last 300 s in the lab suites and 180 s in the three-PC ones, the same in both designs so their runs can be compared. A search instance of the replicated design that comes back after 30 s down waits `SNAPSHOT_WAIT_MS` (60 s) for a snapshot and then receives every book again, so the time grows with the books: it is healthy again about 110 s after it went down with 200 books and about 170 s with 2,000.

The charts and tables come from the results folder:

```powershell
pip install -r devops/benchmark/requirements.txt
python devops/benchmark/cluster_plots.py results
```

They go to `results/plots`:

| File | Content |
|---|---|
| `chaos-ID.png` | Successful requests per second and their p95 in a run with `--chaos`, with the seconds with errors shaded and the chaos events |
| `scaling.png` | Highest successful throughput and its p95 against the number of workers, per design |
| `saturation-DESIGN.png` | Successful throughput and p95 against the number of users, per number of workers |
| `books-ID.png`, `books-scaling.png` | Books in the datalake and in each index over time, and books per second against the number of workers |
| `load-runs.csv`, `chaos-steps.csv`, `books-runs.csv` | The numbers behind the charts |

A failure is measured in seconds with errors, not in number of errors: while a service is down its users get fast errors and send many more requests than when it works.

## Simulated cluster on one PC

`central/cluster.yml` and `replicated/cluster.yml` start the broker, Consul, the gateway and two fake PCs (`pc1`, `pc2`) with ingestion, indexing and search each. The central one also starts a three-member replica set.

```
docker compose -f devops/central/cluster.yml --profile books up -d
curl "http://localhost/search?q=whale"
docker compose -f devops/central/cluster.yml --profile books --profile tools down
```

Set `GATEWAY_PORT=8080` if port 80 is taken. The cluster uses the ports 27017 to 27019, 61616 and 8161 like the development `docker-compose.yml`, so stop that one first. Always stop with the same `--profile` flags you started with, or the `books` container stays and the next start fails with "network not found".

## Rehearsal plan

The statement asks for at least two instances of every service on different physical PCs, at least three scaling configurations counted in physical PCs, and a failure of two or three nodes at once while enough of them stay alive. So the scaling changes the number of workers with the same load, and the clients stay fixed. With 7 PCs, PC1 is the gateway node, PC2 to PC5 are workers (in the central design PC2, PC3 and PC4 also hold one member of the replica set each), and PC6 and PC7 are clients.

The scaling configurations are 4, 3 and 2 workers, with the same clients and users per client, so all of them keep two instances of each service on different PCs. They go down from 4 with `deploy --workers 3` and `--workers 2`; in the central design the MongoDB member of PC4 keeps running. Going down also means that nobody has to wait for a late search instance to catch up.

The lab session lasts two hours, so the plan takes 70 minutes and leaves the rest for problems.

0 to 10 min: start Docker Desktop and the agent on every PC, `check` from the coordinator and fix any port that does not answer.

10 to 20 min: `deploy` the central design, 2,000 books, integrity check.

20 to 32 min: central scaling with 4, 3 and 2 workers, two runs of 60 s each, recording every run.

32 to 42 min: `deploy` with 4 workers again. Central failures under load: one worker down, then PC4 and PC5 down together (two workers stay alive and the replica set keeps its majority). Last, the limit test: two MongoDB members down at once, so the replica set has no primary. Integrity check after each one.

42 to 47 min: save the logs of the central design, `stop`, and `deploy --design replicated`.

47 to 57 min: 2,000 books again, integrity check, the same scaling runs as for central.

57 to 67 min: replicated failures.

67 to 70 min: save the logs of the replicated design and collect every run.

If a client reaches 95 % CPU, the client is the bottleneck: PC5 becomes a client, which leaves 1 gateway, 3 workers and 3 clients, and the scaling is 3, 2 and 1 workers, the one with 1 worker only as a baseline. If the clients have CPU to spare and the cluster is not loaded, raise the users per client. With fewer PCs, clients go before workers; the minimum is 1 gateway, 3 workers (the three MongoDB members) and 1 client. With more PCs, the extra ones become clients. Whatever changes, write it down with the run id, since the report has to give the physical PCs and the instances of every configuration.

## Known limits

A search instance of the replicated design that restarts cannot rely on its own snapshot, even on the same PC. The books it applied after its last snapshot were already acknowledged to the broker, so they are not in its queue anymore. It waits `SNAPSHOT_WAIT_MS` for a newer snapshot and then asks indexing for a resync, and while it waits its index is incomplete. During that time `/ready` answers 503, and since the plans set `search.check.path=/ready`, Consul keeps the instance out of the gateway until it has its whole index. After 30 s down it is healthy again about 110 s after it went down with 200 books and about 170 s with 2,000.

On a Linux PC with `ufw` and an incoming policy of `DROP`, a container that connects to a port published on the address of its own PC is blocked: the connection reaches the host through `docker-proxy`, and `ufw` drops it (`[UFW BLOCK]` in `journalctl -k`). It happens when the same PC holds the MongoDB member and the services that use it, so the central deploy fails while it initiates the replica set. This rule lets the Docker networks reach the ports of the workers:

```
sudo ufw allow from 172.16.0.0/12 to any port 27017,7001,7002,7003 proto tcp comment 'stage3 docker'
```

and this one removes it:

```
sudo ufw delete allow from 172.16.0.0/12 to any port 27017,7001,7002,7003 proto tcp
```

The integration tests run on a PC deployed alone with `plans/local.example.properties` and `book.source=/app/sample_dataset`, since they expect every consumer of the broker to be on that PC and request books of `sample_dataset`. `Stack.java` stops and starts the `stage3-<service>` containers with `docker`, and `ReplicasIT` adds a second indexing container with the same image and settings and removes it at the end. They wait for `/status` of every container they start. The tests write books to the same datalake as the cluster:

```powershell
$env:DATALAKE_BACKEND = "s3"; $env:DATALAKE_S3_ENDPOINT = "http://localhost:7070"
$env:DATALAKE_S3_ACCESS_KEY = "stage3"; $env:DATALAKE_S3_SECRET_KEY = "stage3-secret"
mvn -B -Pintegration -DskipTests install
mvn -B -Pintegration -pl services/integration test
```

`STACK_HOST`, `BROKER_URL` and `MONGO_URI` point them to another PC and `STACK_DOCKER` changes the `docker` command.
