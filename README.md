# Yubi High-Precision Bond Pricing Engine

**Problem Statement 1 — High-Precision Bond Pricing Engine**  
Deterministic, high-throughput fixed-income pricing, risk analytics, and demand-elasticity engine built in **Java 21 LTS** and **Spring Boot 3.4.3**.

---

## Architecture Overview

```text
yubi-challenge-bond-pricing/
├── README.md                 # Architecture & one-command run instructions
├── SUBMISSION.md             # 8-section technical report (<= 800 words)
├── Dockerfile                # Multi-stage reproducible Java 21 container
├── Makefile                  # One-command build, test, and benchmark targets
├── pom.xml                   # Pinned Spring Boot 3.4.3 / Java 21 dependencies
├── mvnw / mvnw.cmd           # Maven Wrapper (Apache Maven 3.9.9)
└── src/
    ├── main/java/com/yubi/pricing/
    │   ├── engine/
    │   │   ├── math/         # PrecisionMath (IEEE 754R DECIMAL128 + HALF_EVEN)
    │   │   ├── calendar/     # BusinessDayConvention & HolidayCalendar
    │   │   ├── daycount/     # ACT/360, ACT/365F, ACT/ACT ISDA & ICMA, 30/360, 30E/360
    │   │   ├── model/        # Immutable term sheets, YieldCurve, CashFlow, PricingResult
    │   │   ├── schedule/     # CashFlowScheduleGenerator (fixed, zero, step-up, floating, amortizing, stubs)
    │   │   └── pricing/      # BondPricingEngine, DemandElasticityEngine, BatchPricingService
    │   ├── api/              # REST endpoints + Bean Validation + RFC-7807 ProblemDetail errors
    │   └── cli/              # BenchmarkRunner (--benchmark / YUBI_MODE=benchmark)
    └── test/java/com/yubi/pricing/
        ├── engine/           # Unit, edge-case, day-count, elasticity & 6 system invariant suites
        └── api/              # Spring Boot MockMvc integration & validation tests
```

---

## One-Command Execution

### Option 1: Docker (Recommended for Evaluation)
Builds the pinned container and runs the 5,000-bond end-to-end benchmark & invariant audit in under 3 minutes:
```bash
make docker-run
# or directly:
docker build -t yubi-bond-pricing:1.0.0 . && docker run --rm yubi-bond-pricing:1.0.0
```

### Option 2: Native Java 21 (Maven Wrapper)
```bash
# Linux / macOS
./mvnw test -B
./mvnw spring-boot:run -Dspring-boot.run.arguments="--benchmark"

# Windows PowerShell
.\mvnw.cmd test -B
.\mvnw.cmd spring-boot:run -Dspring-boot.run.arguments="--benchmark"
```

### Option 3: Start the Web Workbench & REST API (`http://localhost:8080/`)
```bash
# Windows PowerShell
.\mvnw.cmd spring-boot:run

# or via Docker:
docker run --rm -p 8080:8080 -e YUBI_MODE=server yubi-bond-pricing:1.0.0
```
Open `http://localhost:8080/` in your browser for the Bond Pricing Workbench UI (Single Bond, Batch Portfolio, and Demand Elasticity).

---

## REST API Endpoints

| Method | Path | Description |
| :--- | :--- | :--- |
| `POST` | `/api/v1/bonds/price` | Price a single bond (Dirty, Clean, Accrued, YTM, Duration, DV01, Convexity, Schedule) |
| `POST` | `/api/v1/bonds/batch` | Price a portfolio concurrently via Java 21 Virtual Threads with p50/p95/p99 metrics |
| `POST` | `/api/v1/bonds/elasticity` | Evaluate arc/point price elasticity of demand, yield-spread sensitivity & revenue delta |
| `GET` | `/actuator/health` | Service health check |

---

## Core Financial Invariants Enforced
1. **Clean/Dirty/Accrued Parity:** `dirtyPrice == cleanPrice + accruedInterest` (exact to scale).
2. **Price–Yield Monotonicity:** Strictly decreasing price for increasing yield.
3. **YTM Round-Trip Exactness:** Newton-Raphson with guaranteed Bisection fallback (`1e-12` tolerance).
4. **Principal Conservation:** Sum of principal cash flows equals `faceValue`, including amortizing schedules.
5. **Concurrency Determinism:** Virtual-thread batch execution is bit-for-bit identical to sequential pricing.
