# Yubi High-Precision Bond Pricing Engine

**Problem Statement 1 — High-Precision Bond Pricing Engine**  
Deterministic, high-throughput fixed-income pricing, risk analytics, and demand-elasticity engine built in **Java 21 LTS** and **Spring Boot 3.4.3**.

---

## Architecture Overview

```text
yubi-challenge-bond-pricing/
├── README.md                 # Architecture, conventions & one-command run instructions
├── SUBMISSION.md             # 8-section technical report (<= 800 words)
├── Dockerfile                # Multi-stage reproducible Java 21 container
├── Makefile                  # One-command build, test, and benchmark targets
├── pom.xml                   # Pinned Spring Boot 3.4.3 / Java 21 dependencies
├── mvnw / mvnw.cmd           # Maven Wrapper (Apache Maven 3.9.9)
└── src/
    ├── main/
    │   ├── java/com/yubi/pricing/
    │   │   ├── engine/
    │   │   │   ├── math/         # PrecisionMath (IEEE 754R DECIMAL128 + HALF_EVEN)
    │   │   │   ├── calendar/     # BusinessDayConvention & HolidayCalendar
    │   │   │   ├── daycount/     # ACT/360, ACT/365F, ACT/ACT ISDA & ICMA, 30/360, 30E/360
    │   │   │   ├── model/        # Immutable term sheets, YieldCurve, CashFlow, PricingResult
    │   │   │   ├── schedule/     # CashFlowScheduleGenerator (EOM, stubs, step-up, amortizing)
    │   │   │   └── pricing/      # BondPricingEngine, DemandElasticityEngine, BatchPricingService
    │   │   ├── api/              # REST endpoints + Bean Validation + RFC-7807 ProblemDetail errors
    │   │   └── cli/              # BenchmarkRunner (--benchmark / YUBI_MODE=benchmark)
    │   └── resources/static/     # XSS-safe Bond Pricing Workbench UI (served at /)
    └── test/java/com/yubi/pricing/
        ├── engine/               # Unit, edge-case, day-count, elasticity & invariant suites
        └── api/                  # Spring Boot MockMvc integration, validation & security tests
```

---

## Financial Conventions & Explicit Limitations
- **Precision:** `BigDecimal` (`MathContext.DECIMAL128`, `RoundingMode.HALF_EVEN`); rounded only at output boundaries (`8` decimals for prices, `10` for rates).
- **Yield Curve Policy:** Annual compounding $DF(t) = (1 + r(t) + s)^{-t}$ with piecewise-linear interpolation and flat extrapolation in `ACT_365F` years from `YieldCurve.valuationDate`. Settlement before `valuationDate` is rejected; settlement after `valuationDate` uses forward discounting $DF(\text{val} \to \text{pay}) / DF(\text{val} \to \text{settle})$.
- **YTM Solver:** Newton-Raphson checking both price residual (`1E-7`) and yield step (`1E-12`), with explicit bracketed Bisection fallback on `[-0.90, 5.00]`. Unbracketed or non-convergent cases throw explicit errors and report `YtmConvergenceStatus`.
- **ACT/ACT ICMA:** Strictly requires reference period & frequency (no silent fallback to `ACT_365F`); supports short/long stubs using notional regular reference periods.
- **Floating-Rate Limitation:** `FLOATING` bonds currently use a static `referenceIndexRate + floatingSpreadBps` projection rather than a forward-rate curve.

---

## One-Command Execution

### Option 1: Docker (Recommended for Evaluation)
```bash
docker build -t yubi-bond-pricing:1.0.0 . && docker run --rm yubi-bond-pricing:1.0.0
```

### Option 2: Native Java 21 (Maven Wrapper)
```bash
# Linux / macOS
./mvnw test -B
./mvnw spring-boot:run -Dspring-boot.run.arguments="--benchmark"

# Windows PowerShell
.\mvnw.cmd test -B
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--benchmark"
```

### Option 3: Start the Web Workbench & REST API (`http://localhost:8080/`)
```bash
.\mvnw.cmd spring-boot:run
# or via Docker:
docker run --rm -p 8080:8080 -e YUBI_MODE=server yubi-bond-pricing:1.0.0
```

---

## REST API Endpoints

| Method | Path | Description |
| :--- | :--- | :--- |
| `POST` | `/api/v1/bonds/price` | Price a single bond (Dirty, Clean, Accrued, YTM + `ytmStatus`, Duration, DV01, Convexity, Schedule) |
| `POST` | `/api/v1/bonds/batch` | Bounded concurrent batch pricing (max 10,000 bonds) with throughput & p50/p95/p99 metrics |
| `POST` | `/api/v1/bonds/elasticity` | Arc/point price elasticity, yield semi-elasticity per bp, revenue delta & explicit `ExtrapolationPolicy` |
| `GET` | `/actuator/health` | Public health check (other actuator endpoints disabled) |
