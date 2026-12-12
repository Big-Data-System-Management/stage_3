# Stage 3 — Distributed Search Cluster

Search Engine Project · Big Data · Grado en Ciencia e Ingeniería de Datos · Universidad de Las Palmas de Gran Canaria

This repository takes the search engine over [Project Gutenberg](https://www.gutenberg.org/) books built in [Stage 2](https://github.com/Big-Data-System-Management/stage_2) and runs it on a cluster of several PCs, with every service replicated across machines. Two distributed designs are deployed, measured under the same load and under node failures, and compared to choose one for the tested workload.

The services are those of the final Stage 2 system (`main` at `b55b6d2`), cooperating microservices (Java 17, Javalin, Gson, MongoDB, ActiveMQ), extended to run on the cluster:

- an **ingestion service** that downloads books and stores them in the datalake,
- an **indexing service** that extracts their metadata and keeps an inverted index in MongoDB,
- a **search service** with the HTTP API for the front-end: keyword search with filters and pagination,
- **events** through an ActiveMQ broker that coordinate the services without a central controller,
- a **gateway** (Nginx with consul-template) that sends each search to an instance that Consul reports ready,
- an **automation app** that deploys either design from a plan file and runs the benchmarks and failure tests,
- **validation tests** of the APIs and events, and **benchmarks** of each component and of the whole cluster.

**Demonstration video:** [[Stage 3] Search Engine Project – Big Data System & Management (ULPGC)](https://youtu.be/qP-U7Bz62eQ)

**Group:** Big Data System & Management

**Members:**

- Adrián Rodríguez Pérez
- Pablo Castillo Garcerá
- Pablo Martín Perdomo
- Joel López Guillén

---

## Table of contents

1. [Stage 3 summary](#stage-3-summary)
2. [Repository layout](#repository-layout)
3. [Architecture](#architecture)
4. [Endpoints](#endpoints)
5. [Requirements](#requirements)
6. [Build](#build)
7. [Run](#run)
8. [Configuration](#configuration)
9. [Validation](#validation)
10. [Benchmarks](#benchmarks)
11. [Sample dataset](#sample-dataset)
12. [Code documentation](#code-documentation)
13. [Known limitations](#known-limitations)

---

## Stage 3 summary

| Goal | How it is done |
|---|---|
| At least two instances of ingestion, indexing and search, each on a different PC | Every worker runs one instance of each service; the lab run used 4, 3 and 2 workers |
| Any worker able to ingest, index and search, with its role chosen by configuration | One worker image; the deployment gives each worker its Compose profiles (`devops/<design>/worker-node.yml`) |
| Shared storage, so that a worker on any PC can read every book | The datalake is an S3 object store on the gateway node (`DATALAKE_BACKEND=s3`) |
| Discovery of instances and a gateway that routes searches only to ready instances | Every instance registers in Consul, which checks its `/ready`; consul-template rewrites the Nginx upstream with the ready search instances |
| Two distributed designs, each with its own deployment configuration | `devops/central/` and `devops/replicated/`, chosen by the plan file |
| Comparative benchmark and node-failure tests with data-integrity checks | `automation suite` runs both designs with the same steps; the results are in the release [`lab-results-2026-12-09`](#lab-results) |

### Compared designs

The two designs differ in where the inverted index lives, how updates reach the search instances and where queries are computed. They share the same service code and differ in the adapters selected by configuration (`INDEX_BACKEND`) and in their deployment.

| Design | Index placement | Update propagation | Query computation |
|---|---|---|---|
| **Central index** (`central`) | One MongoDB replica set of three members, on three of the workers, that every instance reads and writes | Indexers write to the primary and the write is acknowledged by a majority; search reads a secondary | Partly in MongoDB, which the search instances query over the network |
| **Replicated index** (`replicated`) | A full copy in the memory of every search instance; no MongoDB | Indexers publish each processed book as `BookProcessed`, and the broker delivers a copy to every search instance; a restarted instance loads a snapshot of its own PC or asks for a resync from the datalake | Entirely inside each search instance, on its local copy |

### Results

Both designs ran the same 17 steps on seven PCs on 9 December 2026: 1 gateway node, 4 workers and 2 load clients with 8 closed-loop users each.

| Measure | Central | Replicated |
|---|---|---|
| Search with 4 workers (queries/s) | 1,043–1,110 | 3,964–3,967 |
| p95 latency (ms) | 20.9–23.9 | 5.1 |
| Indexing of 2,000 books (books/s) | 1.24 | 18.1 |
| Freshness | instances up to 10.9 s apart | median 0.2 s, p95 2.3 s |
| CPU per query/s of load | 6.5–7.3 millicores | 0.7–0.8 millicores |
| One worker lost: gateway errors | 0 | 0 |
| Two workers lost: gateway errors | 51 in 2 s | 123 in 2 s |
| Restarted worker serving again | 32–34 s | 367–402 s |
| Data loss | none | none |

For the tested workload the replicated index was chosen: it serves more queries with lower latency and less CPU, and indexes faster. Its price is the recovery of a restarted search instance, which has to receive the whole index again before Consul sends it searches.

---

## Repository layout

```
stage_3/
├── pom.xml                  Parent Maven project (Java 17) with the benchmark and integration profiles
├── Dockerfile               Worker image: every service, the feeder and the load generator, selected with ROLE
├── docker-compose.yml       Development: MongoDB 8.3.17 (single or replica set), ActiveMQ 6.2.0 and an S3 server
├── .github/workflows/       Build and test, worker image, gateway and broker images, automation packages
├── services/
│   ├── common/              Shared library: events, datalake, broker client, HTTP server, readiness, tokenizer
│   ├── ingestion-service/   Downloads books from Project Gutenberg and stores them in the datalake
│   ├── indexing-service/    Builds the inverted index in MongoDB or sends it to the search replicas
│   ├── search-service/      Answers queries from MongoDB or from its own in-memory replica
│   ├── feeder/              Command-line tool that publishes BookRequested and IndexRebuildRequested
│   └── integration/         Validation tests (*IT) and load tools (load generator, pipeline probe)
├── api/                     Contracts: OpenAPI per service, AsyncAPI for the events
│   └── requests/            Runnable HTTP requests for every endpoint
├── devops/                  Automation app, cluster plans, per-node compose files, gateway, broker and books images
│   ├── automation/          Java app that deploys the cluster and runs the benchmarks from a plan file
│   ├── central/             Compose files of the central design: gateway node, worker node, replica set
│   ├── replicated/          Compose files of the replicated design
│   ├── gateway/             Nginx and consul-template image
│   ├── plans/               Example plans and suites for 1, 3 and 7 PCs
│   └── benchmark/
│       ├── run.sh           Runs the JMH benchmarks: dataset, micro, smoke, drop-db
│       ├── books.csv        The 2020 benchmark books and their role
│       ├── queries.txt      Queries of the search load
│       ├── *.py             Book download, JMH to CSV, run information, task matrix, JMH and cluster plots
│       ├── cache/           (generated) downloaded books
│       ├── results/         (generated) CSV results per run
│       ├── plots/           (generated) PNG plots per run
│       └── logs/            (generated) logs of the benchmarks
├── docker/                  Broker configuration and the worker entrypoint
├── webapp/                  Search page served by the gateway at /
└── sample_dataset/          27 Gutenberg books to run everything offline
```

Every service follows a hexagonal architecture, with the same packages under `bdsm.<service>`:

```
bdsm.<service>/
├── App                      Wires the adapters to the operations and starts the service
├── architecture/            The inside of the hexagon, without any framework or infrastructure
│   ├── model/               Records the service works with
│   ├── ports/               Interfaces the inside needs from the outside (datalake, index, repository...)
│   ├── domain/              Business rules (Gutenberg splitting, metadata parsing, tokenizer, index replica)
│   └── operations/          Use cases (ingest a book, index a book, rebuild, resync, search)
└── infrastructure/
    └── adapters/            One package per technology: http, broker, mongo, datalake, filesystem...
```

The `architecture` packages never import from `infrastructure`: adapters implement the ports, and `App` is the only place that knows both. `common` follows the same split for the code the services share. The JMH benchmarks are in `src/test/java/.../benchmark` of each module. Folders marked as *generated* are git-ignored, as is `datalake/`.

---

## Architecture

The services coordinate by choreography through an ActiveMQ broker: there is no central controller, and no service calls another one over HTTP. Each service reacts to the events it consumes and publishes the next one.

```
          BookRequested             BookDownloaded
[feeder] ---------------> [ingestion] ---------------> [indexing] --- central: writes ----> MongoDB replica set
   |                           |                        ^  ^  |                                 ^
   |                           v       reads books      |  |  |                                 | reads
   |                       datalake (S3) ---------------+  |  |                             [search]
   |                                                       |  |
   +------------- IndexRebuildRequested -------------------+  +--- replicated: BookProcessed --> every [search]
```

On the cluster, every PC has one of three roles, given by the plan file:

```
 load clients ---- GET /search ----> gateway node: Nginx + consul-template :80, Consul :8500,
                                                   ActiveMQ :61616, datalake object store (S3) :7070
                                                           |
                       +-----------------------+-----------+-----------+-----------------------+
                       |                       |                       |                       |
                   worker 1                worker 2                worker 3                worker N
          ingestion, indexing, search  (and a MongoDB member on three workers, central design only)
```

Every instance registers in Consul with its node and instance name, and Consul checks its `/ready`. consul-template writes the search instances that pass the check into the Nginx upstream, so the gateway balances searches round robin over the ready ones and retries a failed connection once on another. Ingestion and indexing need no balancer: their instances compete for the queues of the broker. The lab run used 1 gateway node, 4 workers and 2 load clients, but a plan can list any number of workers and clients.

| Module | Port | Responsibility |
|---|---|---|
| `common` | - | Shared code: model, events and broker client, tokenizer, datalake (local time hierarchy or S3), HTTP helpers, configuration |
| `feeder` | - | Command-line tool that publishes `BookRequested` and `IndexRebuildRequested` |
| `ingestion-service` | 7001 | Consumes `BookRequested`, downloads the book, stores header and body in the datalake, publishes `BookDownloaded` |
| `indexing-service` | 7002 | Consumes `BookDownloaded`, extracts metadata, updates the inverted index in MongoDB (central) or publishes `BookProcessed` (replicated), publishes `BookIndexed`; consumes `IndexRebuildRequested` and `IndexResyncRequested` |
| `search-service` | 7003 | Front-end API: keyword search with filters and pagination, over MongoDB (central) or over its own copy of the index, kept up to date with `BookProcessed` (replicated) |
| gateway | 80 | Nginx: the web app, the public endpoints and `/cluster/search`, routed to the ready search instances |
| `automation` | 7900 (agent) | Deploys, checks and stops the cluster, and runs the benchmarks; see [`devops/README.md`](devops/README.md) |
| `integration` | - | Validation tests and load tools, built only with the `integration` profile |

How the events flow:

- Every event goes to an ActiveMQ virtual topic `VirtualTopic.<Event>`. Each consuming service reads its own queue `Consumer.<group>.VirtualTopic.<Event>`, so every service gets one copy and the replicas of a service share it.
- Consumers use transacted sessions: a message is acknowledged only when its handler finishes, together with the events the handler published. A failure rolls both back and the message goes back to the broker at once, so the consumer goes on with the next messages. The broker redelivers it up to 5 times (after 1.1, 2.2, 4.4, 8.8 and 17.6 s), then it goes to `ActiveMQ.DLQ`. The retries are configured in the broker, in [`docker/activemq/activemq.xml`](docker/activemq/activemq.xml).
- Delivery is at least once, so every handler is idempotent: a stored book is not downloaded again, a published book is not indexed again, and postings are updated with `$addToSet`.
- Indexing writes a book with status `indexing` and switches it to `published` when its postings are written. Search only returns published books.
- On a new broker, start the services before the feeder: the broker only copies events into queues that already exist.

The full rules per event are in [`api/events.yaml`](api/events.yaml).

---

## Endpoints

There are no internal HTTP endpoints: the services talk only through the broker. No HTTP request triggers work either; the feeder publishes the events instead, so there is no `POST /ingest/{book_id}` or `POST /index/rebuild`.

### Front-end

Consumed by the front-end, through the gateway on port 80 (each search instance also answers them on 7003). Contract: [`api/search.yaml`](api/search.yaml).

| Method and path | Service | Purpose |
|---|---|---|
| `GET /search?q=&author=&language=&year=&offset=&limit=` | search (7003) | Books that contain every term of `q`, with optional filters, ordered by `book_id` |
| `GET /search/filters` | search (7003) | Languages and years available for the filters |
| `GET /books/{book_id}` | search (7003) | Metadata of one published book |
| `GET /cluster/search` | gateway (80) | Health of every search instance, from Consul |

`author` is a case-insensitive partial match, `language` an ISO 639-1 code and `year` an exact year. `limit` goes from 1 to 100 (default 20). Errors return `400 bad_request`, `404 not_found` or `503 service_unavailable` when MongoDB is down. The gateway answers `503 service_unavailable` when no search instance is ready.

### Internal

Consumed by the services, through the broker. Contract: [`api/events.yaml`](api/events.yaml).

| Event | Producer | Consumer | Payload |
|---|---|---|---|
| `BookRequested` | feeder | ingestion | `{"book_id": 11, "node": "pc4"}` |
| `BookDownloaded` | ingestion | indexing | `{"book_id": 11, "path": "20261028/10", "node": "pc1"}`, location of the book in the datalake: a folder relative to `DATALAKE_PATH` with the local backend, a key prefix with s3 |
| `BookIndexed` | indexing | none in the services; the pipeline probe of `integration` | `{"book_id": 11, "node": "pc2"}` |
| `IndexRebuildRequested` | feeder | indexing | `{"node": "pc4"}` |
| `BookProcessed` | indexing | every search instance | `{"book_id": 11, "node": "pc2", "metadata": {...}, "terms": [...]}`, replicated design only |
| `IndexResyncRequested` | search | indexing | `{"node": "pc5", "instance": "pc5-search-1"}`, replicated design only |
| `IndexResyncCompleted` | indexing | every search instance | `{"node": "pc2", "instances": ["pc5-search-1"]}`, replicated design only |

`node` is the `NODE_ID` of the instance that published the event.

### Operational

Consumed by operators, scripts, Consul and the gateway. Contracts: [`api/ingestion.yaml`](api/ingestion.yaml), [`api/indexing.yaml`](api/indexing.yaml), [`api/search.yaml`](api/search.yaml).

| Method and path | Service | Purpose |
|---|---|---|
| `GET /status` | every service | Health check: `{"service": "...", "status": "running"}` as soon as the process runs |
| `GET /ready` | every service | `200` when the instance can serve requests, `503` otherwise: `{"node": "pc1", "role": "ingestion", "ready": false, "reason": "broker not connected"}` |
| `GET /ingest/status/{book_id}` | ingestion (7001) | `available` or `missing` in the datalake |
| `GET /ingest/list` | ingestion (7001) | Identifiers of the books in the datalake |
| `GET /index/status` | indexing (7002) | Published books, last update and index size |

`/ready` runs the checks of the service in order and answers with the `reason` of the first one that fails. Ingestion and indexing check that the broker is connected and that the datalake answers. Search checks that MongoDB answers in the central design, and that the broker is connected and its copy of the index is loaded and caught up in the replicated design; it also returns `books` and, in the replicated design, `last_book`. A check that takes longer than `READY_CHECK_TIMEOUT_MS` counts as failed.

Every response of every service carries the header `X-Node` with the `NODE_ID` of the machine that answered.

Runnable requests for every endpoint are in [`api/requests/`](api/requests).

---

## Requirements

| Component | Needed for | Version used |
|---|---|---|
| JDK | Building and running everything | 17 or newer (built and measured with 25) |
| Maven | Build | 3.9 (the one bundled with IntelliJ IDEA works) |
| MongoDB | Index and metadata, on `localhost:27017` | 8.3.17 (8.3.11 does not start on Linux kernel 6.19 and newer) |
| ActiveMQ Classic | Events, on `localhost:61616` | 6.2.0 |
| Docker Desktop, or Docker Engine on Linux | Every PC of the cluster; optional for development | Docker Engine 29.4 on the lab PCs |
| Bash | Scripts (Git Bash on Windows) | - |
| Python | Benchmarks and plots only | 3.12, with `python -m pip install -r devops/benchmark/requirements.txt` |
| Internet | Downloading books, unless `BOOK_SOURCE` points to a folder | - |

The lab run used seven Windows 11 PCs with Docker Desktop, each with 8 CPUs and 7.7 GB for the Docker VM. The automation app has a Windows and a Linux adapter, so a cluster can mix both systems.

### Cluster components

On the cluster, every component runs in a container, so a PC only needs Docker and the `automation` package. The images of the project are public in `ghcr.io/big-data-system-management` and `deploy` pulls them.

| Component | Image | Version |
|---|---|---|
| Ingestion, indexing, search, feeder, load generator | `stage3-worker`, on `eclipse-temurin:17-jre` | Java 17, built with Maven 3.9.9 |
| Nginx | `stage3-gateway`, on `nginx:1.30.8-alpine` | 1.30.8 |
| consul-template | `stage3-gateway`, from `hashicorp/consul-template:0.42.1` | 0.42.1 |
| Consul | `hashicorp/consul:2.0.4` | 2.0.4 |
| ActiveMQ Classic | `stage3-broker`, on `apache/activemq-classic:6.2.0` | 6.2.0 |
| MongoDB (central design) | `mongo:8.3.17` | 8.3.17 |
| Datalake (S3 object store) | `versity/versitygw:v1.11.0` | 1.11.0 |
| Books of the benchmarks | `stage3-books` | 2,020 books |
| Docker Engine and Compose | installed on every PC | 29.4 and 5.1.3 in the lab run |

### Tool configuration

| Tool | Configuration | What it sets |
|---|---|---|
| Nginx | [`devops/gateway/gateway.ctmpl`](devops/gateway/gateway.ctmpl) | Upstream of the ready search instances with `max_fails=0`, round robin, 1 s to connect, 30 s to answer, one retry on another instance, `503` when no instance is ready, a request id and the backend of every request in the log |
| consul-template | [`devops/gateway/gateway-entrypoint.sh`](devops/gateway/gateway-entrypoint.sh) | Renders `gateway.ctmpl` with the passing search instances and reloads Nginx when they change |
| Consul | `consul` in [`devops/central/gateway-node.yml`](devops/central/gateway-node.yml) and [`docker/entrypoint.sh`](docker/entrypoint.sh) | One server on the gateway node; every instance registers itself with an HTTP check every 2 s, timeout 1 s, on `/ready` for search when the plan sets `search.check.path=/ready`, and is removed after 1 min critical |
| ActiveMQ | [`docker/activemq/activemq.xml`](docker/activemq/activemq.xml) | Redelivery plugin: 5 redeliveries, then `ActiveMQ.DLQ` |
| MongoDB | `mongo` and `replica-set-init` in [`devops/central/worker-node.yml`](devops/central/worker-node.yml), [`devops/central/replica-set-init.js`](devops/central/replica-set-init.js) | Replica set `rs0` with one member on each PC listed in `mongo` of the plan, and its WiredTiger cache (`mongo.cache.gb`) |
| Datalake | `storage` in [`devops/central/gateway-node.yml`](devops/central/gateway-node.yml) | S3 server on the gateway node, bucket `datalake` |
| Services | [`devops/central/worker-node.yml`](devops/central/worker-node.yml), [`devops/replicated/worker-node.yml`](devops/replicated/worker-node.yml) | The environment of each service in each design; the variables are in [Configuration](#configuration) |
| Cluster | [`devops/plans/`](devops/plans) | The plan of each design: gateway, workers, MongoDB members, clients and memory |

### MongoDB and ActiveMQ with Docker

With [Docker Desktop](https://www.docker.com/products/docker-desktop/) running, from the project folder:

```bash
docker compose up -d
```

This starts MongoDB 8.3.17, ActiveMQ 6.2.0 and an S3 server (versitygw v1.11.0) on port 7070, with access key `stage3` and secret key `stage3-secret`. Stop them with `docker compose down`. Data is kept in Docker volumes between runs; `docker compose down -v` deletes it. The ActiveMQ web console is at `http://localhost:8161` (user `admin`, password `admin`). ActiveMQ uses [`docker/activemq/activemq.xml`](docker/activemq/activemq.xml), which turns on the redelivery plugin; every broker of the project must use that file.

The S3 tests of `common` create their own buckets in that server, and are skipped if it is not running; `DATALAKE_S3_TEST_ENDPOINT` points them to another one. To run the services with `DATALAKE_BACKEND=s3`, create the bucket first:

```bash
curl --aws-sigv4 aws:amz:us-east-1:s3 --user stage3:stage3-secret -X PUT http://localhost:7070/datalake
```

### MongoDB as a replica set

The central index design runs MongoDB as a replica set of three members. For development on one machine, the `replica-set` profile starts the three members in one container, on ports 27017, 27018 and 27019. It uses the same port 27017 as the single MongoDB, so stop that one first:

```bash
docker compose stop mongodb
docker compose --profile replica-set up -d mongodb-replica-set activemq
```

Then point the services to the replica set:

```bash
export MONGO_URI="mongodb://localhost:27017,localhost:27018,localhost:27019/?replicaSet=rs0"
```

Add `&readPreference=secondaryPreferred` to the URI of the search service to read from the secondaries. Writes need no extra setting: a replica set acknowledges a write only when a majority of its members have it (the default write concern is `majority`). Data is kept in the `mongo-rs-data` volume.

The members announce themselves as `localhost`, so this replica set only serves clients on the same machine. On the cluster, each member runs on its own machine and announces its address.

### MongoDB and ActiveMQ installed manually

- MongoDB Community Server from [mongodb.com](https://www.mongodb.com/try/download/community)
- ActiveMQ Classic from [activemq.apache.org](https://activemq.apache.org/components/classic/download/): unzip it, copy [`docker/activemq/activemq.xml`](docker/activemq/activemq.xml) over its `conf/activemq.xml` and run `java -jar bin/activemq.jar start` from its folder

Do not run Docker and a manual installation at the same time: they use the same ports.

---

## Build

```bash
mvn clean package
```

Each module produces an executable jar in `services/<module>/target/<module>-1.0.0.jar`. The unit tests run during the build; the MongoDB tests skip themselves when no MongoDB is running.

---

## Run

### On the cluster

The `automation` app deploys either design on any number of PCs, or on one PC, from a plan file. These are the steps used in the lab run; [`devops/README.md`](devops/README.md) explains every command and option.

1. On every PC: Docker running, the repository folder and the `automation` package of its system, from the release [`automation-latest`](https://github.com/Big-Data-System-Management/stage_3/releases/tag/automation-latest). From the repository folder, start the agent:
   ```
   automation agent --token stage3
   ```
2. On the gateway PC, write the plans and suites of both designs from the addresses of the PCs, gateway first (`make-plans.sh` on Linux), and check every PC:
   ```
   devops\plans\make-plans.cmd 10.22.146.120 10.22.146.119 10.22.146.117 10.22.146.124 10.22.146.123 10.22.146.125 10.22.146.122
   automation check --plan central.properties
   ```
3. Run the suite of the central design, which deploys it and runs its 17 steps (books, integrity, scaling with 4, 3 and 2 workers, failures and logs), then stop it, removing its data:
   ```
   automation suite --plan central.properties --steps central.steps
   automation stop --plan central.properties --remove-data
   ```
4. The same with the replicated design:
   ```
   automation suite --plan replicated.properties --steps replicated.steps
   automation stop --plan replicated.properties --remove-data
   ```

Results go to `results/<run id>` and logs to `results/logs-<design>` on the gateway PC.

### By hand

Start MongoDB and ActiveMQ, then each service in its own terminal:

```bash
java -jar services/ingestion-service/target/ingestion-service-1.0.0.jar
java -jar services/indexing-service/target/indexing-service-1.0.0.jar
java -jar services/search-service/target/search-service-1.0.0.jar
```

### Request books

Request books 1 to 15, or a full index rebuild from the datalake:

```bash
java -jar services/feeder/target/feeder-1.0.0.jar request 1 15
java -jar services/feeder/target/feeder-1.0.0.jar rebuild
```

Then search:

```bash
curl "http://localhost:7003/search?q=alice&language=en"
```

---

## Configuration

Settings are read from environment variables or `-D` system properties.

### Services

| Setting | Default | Used by |
|---|---|---|
| `INGESTION_PORT` / `INDEXING_PORT` / `SEARCH_PORT` | 7001 / 7002 / 7003 | each service |
| `INGESTION_HTTP_THREADS` / `INDEXING_HTTP_THREADS` / `SEARCH_HTTP_THREADS` | 8 / 8 / 32 | HTTP threads of each service |
| `INGESTION_WORKERS` / `INDEXING_WORKERS` | 1 / 2 | event consumers per process |
| `BROKER_URL` | `tcp://localhost:61616` | every module that uses the broker; a plain `tcp://host:port` is used as `failover:(tcp://host:port)`, so the services reconnect by themselves after the broker restarts, while a service started without a broker still fails at once |
| `ROLE` | service name without `-service` | every service; `role` in `/ready` |
| `READY_CHECK_TIMEOUT_MS` | 1500 | every service; time each check of `/ready` has to answer before it counts as failed |
| `NODE_ID` | hostname | every module; name of the machine, sent as `node` in every event and in `/ready`, and as the `X-Node` header of every HTTP response |
| `INSTANCE_ID` | hostname | every module; name of this replica of a service, for example `pc1-search-2`; must be unique in the cluster |
| `QUEUE_PREFETCH` | 1 | messages each consumer reserves in advance |
| `DATALAKE_BACKEND` | `local` | ingestion, indexing: `local` keeps the books in folders under `DATALAKE_PATH`, `s3` keeps them in an S3 bucket shared by every machine |
| `DATALAKE_PATH` | `datalake` | ingestion, indexing, with the `local` backend |
| `DATALAKE_S3_ENDPOINT` | none, required with `s3` | ingestion, indexing: URL of the S3 server, such as `http://localhost:7070` |
| `DATALAKE_S3_BUCKET` | `datalake` | ingestion, indexing: bucket of the books; it must exist before the services start |
| `DATALAKE_S3_ACCESS_KEY` / `DATALAKE_S3_SECRET_KEY` | none, required with `s3` | ingestion, indexing: S3 credentials |
| `BOOK_SOURCE` | `gutenberg` | ingestion; a folder such as `sample_dataset` reads books offline |
| `MONGO_URI` | `mongodb://localhost:27017` | indexing, search |
| `MONGO_DATABASE` | `search_engine` | indexing, search |
| `INDEX_BACKEND` | `mongo` | indexing, search: `mongo` is the central index in MongoDB; `memory` is the replicated index, where indexing publishes `BookProcessed` and each search instance keeps its own copy |
| `RESYNC_GATHER_MS` | 5000 | indexing with `INDEX_BACKEND=memory`: how long to wait after a resync request so that the requests of other search instances are answered by the same resync |
| `SEARCH_CORS_ORIGIN` | `*` | search |
| `SNAPSHOT_DIR` | `snapshots` | search with `INDEX_BACKEND=memory`: folder of the snapshots of its copy of the index |
| `SNAPSHOT_INTERVAL_BOOKS` / `SNAPSHOT_MAX_AGE_MS` | 500 / 30000 | search with `INDEX_BACKEND=memory`: a ready instance writes a snapshot after that many new books, or when the last one is that old |
| `SNAPSHOT_WAIT_MS` | 60000 | search with `INDEX_BACKEND=memory`: how long a starting instance waits for a snapshot newer than its subscription before it asks for a resync |
| `SNAPSHOT_CLOCK_MARGIN_MS` | 2000 | search with `INDEX_BACKEND=memory`: how much newer than the subscription a snapshot must be to be used |

With `BOOK_SOURCE=gutenberg`, ingestion downloads from the `gutenberg.pglaf.org` mirror, about one request per second, because Project Gutenberg does not allow automated access to its main site.

### Threads and replicas

There are two ways to process more events in parallel:

- More workers in one process: `INDEXING_WORKERS=4` runs 4 consumers of the indexing queue.
- More replicas: extra processes of the same service. Replicas share the queue, so each event is processed by only one of them. With `QUEUE_PREFETCH=1` they share the work evenly.

By hand, start another process with a different port, for example `java -DINDEXING_PORT=7012 -jar services/indexing-service/target/indexing-service-1.0.0.jar`. Started by hand, search has no load balancer: each replica answers on its own port. On the cluster, the gateway balances the searches.

---

## Validation

The validation tests run against the containers of one PC deployed with `automation`, reading books from `sample_dataset`, so they need no network access. They take about 6 minutes, most of it waiting for the broker retries. To run one class only, add `-Dtest=SearchApiIT`.

Expected result: 49 tests, 0 failures.

| Class | Tests | Checks | Expected result |
|---|---|---|---|
| `SearchApiIT` | 32 | Keywords, each filter, combined filters, author as literal text, empty results, 12 invalid parameters, pagination, `/books/{book_id}`, `/search/filters`, unpublished books stay hidden | 200 with the exact books, 400 `bad_request`, 404 `not_found` |
| `OperationalApiIT` | 7 | `/status` of the three services, `/index/status`, `/ingest/status/{book_id}`, `/ingest/list` | The values of the contracts |
| `PipelineIT` | 1 | `feeder request 13` ends up in `/search` | The book appears in less than 60 s |
| `IdempotencyIT` | 3 | The same book requested twice, `BookDownloaded` repeated, two copies at the same time | One record in `books`, one document per term, the id once in its postings, `books_indexed` equal to 1 |
| `QueueDurabilityIT` | 2 | With indexing or ingestion stopped, the event waits in its queue | Processed when the service starts again |
| `DeadLetterIT` | 2 | An event that always fails and a message that is not JSON | Both end in `ActiveMQ.DLQ` after 5 redeliveries |
| `RedeliveryIT` | 1 | A failing event with the broker redelivery plugin | Tried 6 times (1 + 5 redeliveries) before `ActiveMQ.DLQ` |
| `ReplicasIT` | 1 | Two indexing replicas with 12 books | Each `BookIndexed` arrives once and both replicas work |

These tests do not run in `mvn clean package`: the `integration` module only exists with the `-Pintegration` profile. How to deploy that PC and run them is explained in [`devops/README.md`](devops/README.md).

---

## Benchmarks

The cluster benchmarks (books, load, node failures and integrity) run with `automation`, as explained in [`devops/README.md`](devops/README.md#benchmarks). This section links their results and covers the JMH micro-benchmarks of one PC.

### Lab results

The results of the run on 9 December 2026, where both designs ran their 17-step suites on seven PCs, are in the release [`lab-results-2026-12-09`](https://github.com/Big-Data-System-Management/stage_3/releases/tag/lab-results-2026-12-09), tagged on the commit they ran with. Its zip holds `results/<run id>/` per run, the logs of every container per PC in `results/logs-central/` and `results/logs-replicated/`, the console output of each suite, the cluster plans and `check.log` with the hardware of every PC.

| Run id (`central-*` or `replicated-*`) | What it measured | In the report |
|---|---|---|
| `books` | 2,000 books requested and indexed with four workers | Table 9, Figure 3, freshness |
| `integrity` | Every requested book present in every search instance | Table 8 |
| `w4-r1`, `w4-r2`, `w3-r1`, `w3-r2`, `w2-r1`, `w2-r2` | Search load with 4, 3 and 2 workers, two repetitions each | Tables 5, 10 and 11, Figures 4 to 6 |
| `chaos-pc5`, `chaos-pc4-pc5` | Search load while PC5, or PC4 and PC5, are killed and restarted | Tables 13 and 14, Figures 7 to 11 |
| `integrity-pc5`, `integrity-pc4-pc5` | Integrity check after each failure | Table 8 |
| `logs-central`, `logs-replicated` | Log of every container of every PC, and the Consul catalog | Tables 5, 11 and 13, Figures 6 to 11 |

### Expected query results

With the first 2,000 books of `stage3-books` (`automation books --count 2000`), every search instance gave these totals in both designs, before and after the failures; `automation integrity` checks that all instances have every book and give the same totals:

| Query | Books |
|---|---|
| `whale` | 220 |
| `love war` | 1,110 |
| `independence` | 586 |
| `science` | 956 |
| `king queen` | 841 |

The validation tests check the exact books returned for `sample_dataset`.

### JMH micro-benchmarks

The book list is fixed in `devops/benchmark/books.csv` (2020 books). Download them once into `devops/benchmark/cache/`; it takes about 3 hours and can be stopped and resumed:

```bash
bash devops/benchmark/run.sh dataset
```

Then, with MongoDB and ActiveMQ running:

| Command | What it does | Time on the measurement PC |
|---|---|---|
| `bash devops/benchmark/run.sh micro` | Every JMH benchmark with 5 warm-up and 10 measurement iterations | 1 h 30 min |
| `bash devops/benchmark/run.sh smoke` | Every JMH benchmark once, only to check that it works; its numbers are not valid | 3 min |
| `bash devops/benchmark/run.sh drop-db` | Drops the `bench_*` databases left by an interrupted run | - |
| `python devops/benchmark/plot.py --run <folder>` | Draws the JMH plots of one results folder | - |

Each run writes to `devops/benchmark/results/<date>-<kind>/`: one CSV per experiment, the raw JMH JSON in `raw/` and `run.json` with the hardware, versions, commit and settings. Plots go to `devops/benchmark/plots/<folder>/`. Rows with `valid=false` mean that the run gave wrong results. `BENCH_ONLY` runs only the experiments that match a regular expression, for example `BENCH_ONLY='^index-growth$' bash devops/benchmark/run.sh micro`. Keep the PC free while measuring.

| Setting | Default | Purpose |
|---|---|---|
| `BENCH_XMX` | 4G | heap of the JMH processes |
| `BENCH_WARMUP` / `BENCH_ITERATIONS` / `BENCH_FORKS` | 5 / 10 / 1 | JMH settings |
| `BENCH_INDEX_SIZES` | 100,500,1000,2000 | index sizes, in books |
| `BENCH_THREADS` / `BENCH_THREADS_INDEX` | 1,2,4,8 / 1000 | indexing threads, and the index size used to compare them |
| `BENCH_REBUILD` | false | `true` rebuilds the benchmark jars |
| `BENCH_KEEP_DB` | false | `true` keeps the `bench_*` databases |
| `MONGO_HOST_PORT` / `BROKER_HOST_PORT` | `localhost:27017` / `localhost:61616` | where the MongoDB and broker benchmarks look for them |
| `PYTHON` / `MVN` | `python` / `mvn` | commands to use |

### Tasks per node

Ingestion and indexing write one line to standard output for each task they finish, whatever its result:

```
node=pc3 instance=pc3-indexing-1 role=indexing task=index book=11 result=ok ms=142
```

`node` is `NODE_ID`, `instance` is `INSTANCE_ID`, `role` is `ROLE` or the service name without `-service`, `book` is `-` for tasks of the whole index, and `ms` is the time spent on the whole event, measured with `System.nanoTime`. A failed task still raises its error, so the event goes back to the broker and its retry writes another line.

| Task | Service | Results |
|---|---|---|
| `download` | ingestion | `ok` stored now, `skipped` already stored by this or another instance, `missing` the book does not exist, `invalid` no Project Gutenberg markers, `error` |
| `index` | indexing | `ok` indexed now, `skipped` already published, `error` |
| `rebuild` | indexing | `ok`, `skipped` when the replicated design ignores it, `error` |
| `resync` | indexing | `ok`, `error` |

Search writes no line per query, because that would change the measures; which instance answered each search comes from the `X-Node` header in the load client.

`devops/benchmark/task_matrix.py` needs only Python 3. It reads log files or folders, finds the task lines anywhere in each line, so the prefix of `docker compose logs` does not matter, and prints the matrix of `ok` tasks per node and task as a Markdown table:

```bash
python devops/benchmark/task_matrix.py logs/pc1-20261202-1012.log logs/pc2-20261202-1013.log
python devops/benchmark/task_matrix.py logs/ --by-instance
```

It writes `tasks_by_node.csv`, with the count of each result, the total and the mean `ms` per node and task, and `matrix_by_node.csv` to `devops/benchmark/results/task-matrix/` (`--out-dir` changes it). `--by-instance` groups by instance instead, in `*_by_instance.csv`.

---

## Sample dataset

`sample_dataset/` holds 27 Gutenberg books to run the pipeline without network access (`BOOK_SOURCE=sample_dataset`):

- `pg1.txt` to `pg15.txt`, and 12 recent books with a publication year: 70000, 70500, 71000, 71250, 72500, 73500, 73666, 73750, 74750, 75000, 75500 and 75888
- 23 in English, 2 in Spanish, 1 in Finnish and 1 in German

The cluster benchmarks use the 2,020 books of [`devops/benchmark/books.csv`](devops/benchmark/books.csv), the list of the Stage 2 benchmarks. They are packed in the public image `stage3-books`, which the deployment pulls, so the benchmarks need no access to Project Gutenberg. To build it again, download the books with `bash devops/benchmark/run.sh dataset` and follow [`devops/README.md`](devops/README.md#images).

---

## Code documentation

The source code has no comments by decision of the team. The behaviour is documented in the contracts of [`api/`](api), in this README and in the names of the tests, which describe each rule they check.

---

## Known limitations

- **Docker Desktop on Windows.** It adds about 44 ms to every MongoDB message larger than about 2 KB and slows down the confirmations to ActiveMQ, because of the port forwarding between Windows and its virtual machine. It shows in large searches and in the broker throughput. The Stage 2 report compares those results with a MongoDB and ActiveMQ installed natively.
- **Start-up order.** On a new broker, events published before a service has subscribed once are dropped, because their queue does not exist yet. Start the services before the feeder.
- **No ranking.** Results are ordered by `book_id`, not by relevance.
- **Gateway node.** Nginx, Consul, ActiveMQ and the datalake run on one PC, so both designs stop working if that PC fails.
- **Recovery of the replicated design.** A restarted search instance cannot use its own snapshot, because the books applied after it were already acknowledged. It waits `SNAPSHOT_WAIT_MS` and then receives the whole index again from the datalake; with 2,000 books it served again 367 to 402 s after it went down. Snapshots stay on the volume of each PC.
- **Not tested.** Failures of MongoDB members or of the gateway node, the loss of three workers, failures during ingestion and indexing, and the load at which each design saturates.
- **Index rebuild.** The rebuild replaces the index and the metadata collections one after the other, so a search in that instant can combine the new index with the previous metadata.
