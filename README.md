# Bulkhead Pattern Demo (Java / Spring Boot)

A self-contained Java demo that showcases the
[Azure Architecture Center: Bulkhead pattern](https://learn.microsoft.com/en-us/azure/architecture/patterns/bulkhead).

A bulkhead isolates elements of an application into pools so that a failure in one part does not
sink the whole system. This demo lets you compare three layouts side by side:

1. **Shared pool** — every dependency competes for one pool. A slow dependency can consume it all
   and cascade into unrelated calls.
2. **Per-dependency bulkheads** — each dependency gets its own bounded pool. A slow dependency can
   only fill its own compartment.
3. **Cells** — each tenant belongs to a cell with its own set of pools. A noisy tenant can exhaust
   its cell without affecting another cell.

It uses **Spring Boot 3.2** and **Java 21** (virtual threads), with no external dependencies such as
Redis or Resilience4j, so the whole demo runs as one process.

---

## Architecture

```mermaid
flowchart LR
    UI["Dashboard<br/>http://localhost:8091"] --> API["POST /api/checkout<br/>POST /api/scenarios/*"]

    subgraph APP["Bulkhead demo :8091"]
        direction TB
        API --> WF["Checkout workflow<br/>inventory + pricing + recommendations"]

        WF --> SHARED["SHARED<br/>one pool of 12 permits"]
        WF --> BH["BULKHEAD<br/>4 permits per dependency"]
        WF --> CELLS["CELL<br/>per-cell pools<br/>cell-a: acme, initech<br/>cell-b: globex, umbrella"]

        SHARED --> SIM["Simulated dependencies<br/>inventory 80 ms<br/>pricing 120 ms<br/>recommendations 200 ms"]
        BH --> SIM
        CELLS --> SIM
    end
```

Each `Bulkhead` models a bounded connection pool: a number of permits, a bounded wait queue, and a
maximum wait time. A checkout calls all three dependencies concurrently, and each call must acquire
a permit from the selected layout.

### Why the shared pool fails

The demo's comparison keeps the **total capacity equal**:

- shared layout: one pool of `4 × 3 = 12` permits and `8 × 3 = 24` queue slots;
- bulkhead layout: three pools of 4 permits and 8 queue slots each.

A background batch of slow recommendations calls occupies the shared pool. Checkout calls for
inventory and pricing then have nowhere to run: they wait for the configured 300 ms and are
rejected. With per-dependency pools, the batch only fills the recommendations pool. Inventory and
pricing still get permits, so the checkout succeeds with a cached recommendations fallback.

---

## Quick start

Requirements: **JDK 21** and **curl** (used by `run-demo.sh` for the health check). Gradle comes
from the wrapper, so no local install is needed.

```bash
cd bulkhead-pattern-demo
./run-demo.sh
```

The script builds the jar, starts it on port **8091**, and waits for `/actuator/health`. Then open:

**http://localhost:8091** — the interactive dashboard.

Press `Ctrl+C` to stop the service. Logs are written to `logs/app.log`.

### Manual start

```bash
./gradlew build

java -jar build/libs/bulkhead-pattern-demo.jar
```

---

## What to try

The dashboard has one-click scenarios. Every behaviour is also available through the API.

| Scenario | What to run | What it shows |
|---|---|---|
| Shared pool collapse | **Shared pool collapse** | A slow recommendations batch takes the shared permits; all 12 checkouts fail |
| Bulkhead isolation | **Bulkhead isolation** | The batch only fills the recommendations pool; 0 checkouts fail, 12 degrade gracefully |
| Compare both | **Compare both** | The same total capacity produces different outcomes depending on partitioning |
| Cell isolation | **Cell isolation** | Cell A is flooded; a tenant in cell A is degraded, while a tenant in cell B is fully healthy |
| Normal traffic | **Single checkout** | With recommendations at 200 ms, the checkout completes with no fallback |
| Manual load | **Run load** | Fire 1–32 concurrent checkouts in any layout |
| Runtime limits | Change pool size, queue, timeout, or latency | Limits apply immediately, without a restart |

### curl examples

```bash
# Compare shared vs per-dependency bulkheads with the same total capacity
curl -s -X POST 'http://localhost:8091/api/scenarios/compare?tenant=acme&batchSize=12&checkouts=12&slowRecommendationsMs=1500' \
  | python3 -m json.tool

# Shared layout on its own: expect failed = 12
curl -s -X POST 'http://localhost:8091/api/scenarios/isolation?tenant=acme&mode=SHARED&batchSize=12&checkouts=12' \
  | python3 -c "import json,sys; d=json.load(sys.stdin); print(d['load']['failed'], d['verdict'])"

# Bulkhead layout on its own: expect failed = 0, degraded = 12
curl -s -X POST 'http://localhost:8091/api/scenarios/isolation?tenant=acme&mode=BULKHEAD&batchSize=12&checkouts=12' \
  | python3 -c "import json,sys; d=json.load(sys.stdin); print(d['load']['failed'], d['load']['degraded'], d['verdict'])"

# Cell isolation: cell A is noisy, cell B stays healthy
curl -s -X POST 'http://localhost:8091/api/scenarios/cells?noisyTenant=acme&cellMateTenant=initech&quietTenant=globex&requests=16' \
  | python3 -m json.tool

# A normal checkout (recommendations are fast by default)
curl -si -X POST 'http://localhost:8091/api/checkout?tenant=acme&mode=BULKHEAD'

# A manual load
curl -s -X POST 'http://localhost:8091/api/load?tenant=acme&mode=BULKHEAD&requests=12' \
  | python3 -m json.tool

# Live metrics and events
curl -s http://localhost:8091/api/metrics | python3 -m json.tool
curl -s 'http://localhost:8091/api/events?limit=10' | python3 -m json.tool

# Change limits at runtime
curl -s -X PUT http://localhost:8091/api/admin/config \
  -H 'Content-Type: application/json' \
  -d '{"maxConcurrent":6,"maxQueue":10,"maxWaitMs":250,"downstreamTimeoutMs":800,
       "latencies":{"inventory":60,"pricing":90,"recommendations":180}}'
```

A ready-to-run IntelliJ HTTP Client file is included at [`requests.http`](requests.http).

---

## API

| Endpoint | Description |
|---|---|
| `GET /` | Interactive dashboard |
| `POST /api/checkout?tenant=&mode=` | Run one checkout. `200` if critical calls succeed, `503` otherwise |
| `POST /api/load?tenant=&mode=&requests=` | Run 1–32 concurrent checkouts and return a summary |
| `POST /api/scenarios/isolation?tenant=&mode=&batchSize=&checkouts=&slowRecommendationsMs=` | Fill the recommendations pool with a slow batch, then run checkouts |
| `POST /api/scenarios/compare?tenant=&batchSize=&checkouts=&slowRecommendationsMs=` | Run the isolation scenario in `SHARED` and `BULKHEAD` and compare |
| `POST /api/scenarios/cells?noisyTenant=&cellMateTenant=&quietTenant=&requests=&slowRecommendationsMs=` | Flood one cell and check a cell-mate and a tenant in another cell |
| `GET /api/metrics` | Per-pool gauges, counters, workflow totals, latencies |
| `GET /api/events?limit=30` | Recent checkout outcomes |
| `GET /api/admin/config` | Current limits, latencies, cells, and tenant mapping |
| `PUT /api/admin/config` | Replace pool sizes, wait time, timeout, and latencies at runtime |
| `POST /api/admin/reset` | Reset counters when every pool is idle (`409` if busy) |

`mode` is `SHARED`, `BULKHEAD`, or `CELL` (default `BULKHEAD`). `tenant` must be one of the
configured tenants.

### Checkout response

```json
{
  "requestId": "…",
  "tenant": "acme",
  "cell": "cell-a",
  "mode": "BULKHEAD",
  "success": true,
  "degraded": true,
  "totalMs": 1004,
  "calls": [
    { "dependency": "inventory", "critical": true, "status": "OK", "fallback": false, "latencyMs": 82 },
    { "dependency": "pricing", "critical": true, "status": "OK", "fallback": false, "latencyMs": 121 },
    { "dependency": "recommendations", "critical": false, "status": "TIMEOUT", "fallback": true, "latencyMs": 1001 }
  ],
  "at": "2026-11-26T22:10:00Z"
}
```

- `inventory` and `pricing` are **critical**: a rejection or timeout fails the checkout (`503`).
- `recommendations` is **non-critical**: a rejection or timeout is replaced by a cached fallback,
  and the checkout still succeeds with `degraded: true`.
- A call can be `OK`, `REJECTED_QUEUE`, `REJECTED_TIMEOUT`, `TIMEOUT`, or `ERROR`.

---

## How the pattern is implemented

### Bounded pools with a queue and a timeout

[`Bulkhead`](src/main/java/com/example/bulkheaddemo/core/Bulkhead.java) is a fair `Semaphore` with
three controls:

| Control | Meaning |
|---|---|
| `maxConcurrent` | Permits available to admitted calls |
| `maxQueue` | Maximum callers waiting for a permit |
| `maxWaitMs` | How long a caller may wait before it is rejected |

A caller either acquires a permit immediately, waits in the bounded queue, or is rejected. The
pool can be resized while calls are in flight; reducing capacity below current usage makes the
available permits negative, so new callers wait until enough calls finish.

### Same capacity, different partitioning

[`BulkheadManager`](src/main/java/com/example/bulkheaddemo/service/BulkheadManager.java) builds the
layouts:

- `shared`: one pool, sized `maxConcurrent × 3`, shared by all dependencies.
- `bulkhead`: one pool per dependency, each sized `maxConcurrent`.
- `cell-a` / `cell-b`: one per-dependency set per cell.

The shared and bulkhead layouts therefore have the same total permits. The only difference is
whether a single slow dependency can occupy all of them. Cells deliberately duplicate capacity:
that is the cost of isolating tenants from each other.

### Cells and granularity

Tenants are mapped to cells in `application.yml`:

```yaml
cells:
  cell-a:
    tenants: [acme, initech]
  cell-b:
    tenants: [globex, umbrella]
```

A noisy tenant in `cell-a` shares that cell's pools with its cell mate, but `cell-b` is untouched.
Putting one tenant per cell is the extreme end of the granularity spectrum; grouping several
tenants per cell trades some isolation for better resource utilisation.

### Timeouts and fallback

A call's deadline starts when the call begins. If the downstream latency exceeds the remaining
timeout, the call returns `TIMEOUT` and releases its permit. Recommendations then use cached data;
inventory and pricing fail the checkout. This is the same idea as pairing bulkheads with timeouts,
retries, and circuit breakers in the article: a bulkhead limits the blast radius, while the other
patterns decide how to handle the failure.

### Monitoring each partition

Every pool tracks admitted, completed, failed, queue rejections, wait timeouts, average latency,
maximum latency, in-flight calls, and waiting callers. The dashboard polls `/api/metrics` once per
second, and `/api/events` records a checkout outcome with the status of each dependency.

---

## Mapping to the Microsoft article

| Article guidance | Where it appears in this demo |
|---|---|
| Isolate elements into pools so one failure does not cascade | `SHARED` vs `BULKHEAD` comparison |
| A consumer can assign a connection pool per service | Each `Bulkhead` models a per-dependency connection pool |
| Partition service instances by consumer | `cell-a` / `cell-b` tenant isolation |
| Use processes, thread pools, and semaphores | Fair semaphore permits with bounded waiting; virtual threads for the calls |
| Consider containers or separate deployments for stronger isolation | Documented as the production step; this demo isolates in-process |
| Asynchronous queues can isolate work | The queue here is an admission queue; use dedicated queues and workers for async workloads |
| Decide the granularity of bulkheads | Several tenants per cell, with a note on one-tenant-per-cell |
| Monitor each partition's performance and SLA | Per-pool gauges, counters, latency, and event log |
| Combine with retry, circuit breaker, and throttling | Timeout + fallback are included; the other patterns are noted as complements |
| Bulkheads trade efficiency for isolation | Shared and bulkhead layouts have the same total capacity; cells multiply it |
| Use platform controls rather than rebuilding them | Production caveats point to containers, AKS resource limits, and API Management quotas |
| AI/inference workloads need strict bulkheads | Isolate model deployments or inference resources per workload or tenant |

The article also warns that bulkheads can be less efficient and add complexity. The demo makes that
trade-off visible: the bulkhead layout preserves critical checkout calls, but it reserves capacity
per dependency, and cells reserve a full set of pools per cell.

---

## Configuration

Defaults live in [`src/main/resources/application.yml`](src/main/resources/application.yml):

| Property | Default | Meaning |
|---|---|---|
| `server.port` | `8091` | HTTP port |
| `bulkhead.max-concurrent` | `4` | Permits per dependency pool |
| `bulkhead.max-queue` | `8` | Waiters per pool |
| `bulkhead.max-wait-ms` | `300` | Maximum wait for a permit |
| `bulkhead.downstream-timeout-ms` | `1000` | Deadline for each dependency call |
| `bulkhead.latencies.inventory` | `80` | Simulated inventory latency |
| `bulkhead.latencies.pricing` | `120` | Simulated pricing latency |
| `bulkhead.latencies.recommendations` | `200` | Simulated recommendations latency |
| `bulkhead.cells` | `cell-a`, `cell-b` | Tenant-to-cell mapping |

The scenario endpoints accept `slowRecommendationsMs` (default `1500`) to make the background batch
slow without changing the latency used by normal checkout traffic.

---

## Tests

```bash
./gradlew test
```

Included tests:

- `BulkheadTest` — immediate admission, queue-full rejection, waiting for a permit, bounded-wait
  timeout, runtime resize, utilization, and reset behaviour.
- `BulkheadManagerTest` — shared vs per-dependency layouts, equal total capacity, cell resolution,
  runtime resizing, unknown tenants, and duplicate cell membership.

---

## Project structure

```
bulkhead-pattern-demo/
├── build.gradle
├── settings.gradle
├── gradlew, gradlew.bat
├── run-demo.sh                     # build + start on :8091 + health check
├── requests.http                   # IntelliJ HTTP Client examples
└── src/
    ├── main/
    │   ├── java/com/example/bulkheaddemo/
    │   │   ├── BulkheadDemoApplication.java
    │   │   ├── config/             # configuration properties
    │   │   ├── core/               # Bulkhead, groups, enums, snapshots
    │   │   ├── model/              # request/response DTOs
    │   │   ├── service/            # checkout, load, scenarios, metrics, config
    │   │   └── web/                # demo and admin controllers
    │   └── resources/
    │       ├── application.yml
    │       └── static/index.html   # dashboard
    └── test/java/com/example/bulkheaddemo/core/
```

---

## Production caveats

This project is intentionally in-memory and single-instance so it is easy to run and read. Before
using the same ideas for real:

- **Isolate beyond the JVM.** A semaphore limits concurrent calls, but it does not isolate CPU,
  memory, or garbage collection. Use separate containers or deployments for strong isolation, and
  set Kubernetes resource requests/limits.
- **Put pools at the right boundary.** Partition by dependency, tenant, workload, or model
  deployment. Align the boundaries with business impact and SLAs.
- **Size from measurements.** Too-small pools reject healthy traffic; too-large pools weaken the
  isolation. Load-test each partition and review the limits as traffic changes.
- **Do not retry into a saturated pool.** Combine bulkheads with timeouts, circuit breakers, and
  retries with jitter and a budget. A retry storm can fill every compartment.
- **Use dedicated async queues.** For background work, isolate queues and workers per workload
  instead of sharing one queue.
- **Monitor every partition.** Alert on saturation, queue depth, rejection rate, and latency per
  pool, not just on the aggregate service.
- **Account for the cost.** Cells and per-dependency pools reserve capacity; they can be less
  efficient than a shared pool. Choose the granularity deliberately.
- **Harden the boundaries.** Cells can limit a security incident's blast radius, but they also need
  separate credentials, network policies, and data boundaries where appropriate.
- **Prefer platform controls where they fit.** API gateways, container resource limits, database
  request-unit isolation, and managed inference quotas can provide isolation without custom code.
