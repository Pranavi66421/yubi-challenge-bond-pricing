**Submission Header:** Problem 1 – High-Precision Bond Pricing Engine  
**Candidate Name:** Gaddam Pranavi  
**Institution & Roll Identifier:** Vellore Institute of Technology, AP | 23BCE20060  
**GitHub Repository Link:** https://github.com/Pranavi66421/yubi-challenge-bond-pricing  
**Target Commit Hash:** 4cbfdd2fb73cdf4c5a2cd676e49b287877154eaa  

---

### 1. Problem Definition
Institutional debt marketplaces require deterministic, auditable fixed-income valuation under high concurrency. Binary floating-point (`double`) introduces rounding drift across multi-year schedules, day-count conventions, and yield solvers. This project implements a high-throughput Java 21 bond pricing engine handling complex term sheets, yield-curve discounting, cash-flow schedules, risk sensitivities (Duration, DV01, Convexity), and demand elasticity while enforcing strict financial invariants.

### 2. Solution Approach with Use Case
1. **Ingestion:** Submit a `BondTermSheet` (fixed, zero-coupon, step-up, static-index floating, or amortizing) and `YieldCurve` via REST (`/api/v1/bonds/price`, `/batch`) or CLI (`--benchmark`).
2. **Schedule & Accrual:** `CashFlowScheduleGenerator` preserves end-of-month dates, splits multi-period short/long stubs, enforces cumulative amortization bounds, and computes accrued interest.
3. **Valuation & Risk:** Forward discount factors anchored to `YieldCurve.valuationDate` yield Dirty/Clean prices; Newton-Raphson with verified bracketed Bisection solves YTM and reports `YtmConvergenceStatus`, Duration, DV01, and Convexity.
4. **Demand Elasticity:** `/api/v1/bonds/elasticity` computes arc/point elasticity and yield semi-elasticity per basis point under `ExtrapolationPolicy.REJECT_OUT_OF_RANGE` (default).

### 3. User Interface Design
Zero-build-step fixed-income workbench served at `/` (`index.html`, tabular-numeral tables, SVG demand plot, loading states, and XSS-safe `textContent` DOM updates), backed by validated JSON REST APIs, `/actuator/health`, and RFC-7807 `ProblemDetail` errors.

### 4. System Architecture & Technical Approach
- **Pricing Methodology:** Curve discounting uses annual compounding $DF(t)=(1+r(t)+s)^{-t}$ in `ACT_365F` years from `valuationDate`, rebased via $DF(\text{val}\to\text{pay})/DF(\text{val}\to\text{settle})$. Fractional powers use `PrecisionMath` range-reduced `exp`/`ln` in `DECIMAL128` (`HALF_EVEN`), rounding only at output boundaries (`8` decimals for prices, `10` for rates). YTM solves $P_d(y)=P_{\text{target}}$ checking both price residual (`1E-7`) and yield step (`1E-12`), verifying `[-0.90, 5.00]` bracketing before Bisection.
- **Conventions:** `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `THIRTY_360_US` (SIA 31-day rule), `THIRTY_E_360`, and strict `ACT_ACT_ICMA` (rejects missing reference periods; walks notional periods for multi-period stubs).
- **Concurrency:** Immutable Java 21 `record` models + `BatchPricingService` using bounded Virtual Threads (`Semaphore`, `max-size=10000`) into pre-indexed arrays.

### 5. Invariants, Testing Strategy & Edge Conditions
**Enforced Invariants:** (1) `dirtyPrice == cleanPrice + accruedInterest` at 8-decimal scale; (2) $\frac{\partial P}{\partial y} < 0$; (3) exact principal conservation (`sum(principal) == faceValue`); (4) bit-for-bit sequential/concurrent parity across all 9 result fields.
**Testing Strategy:** `34/34` JUnit 5 & MockMvc tests passing (`0` failures, `0` skipped), including closed-form analytical checks (par, zero-coupon, amortizing, accrued interest, finite-difference Duration/Convexity), multi-period stubs, batch limits, and XSS payloads.

### 6. Empirical Benchmarks & Performance Metrics
Measured on the candidate's local machine over **5,000 mixed bonds** (`--benchmark`, after 500-bond warmup):

| Metric | Result |
|---|---:|
| Sequential time / throughput | 22,925.11 ms (218.1/sec) |
| Concurrent time / throughput | 3,096.16 ms (1,614.9/sec, **7.40x** speedup) |
| Latency (p50 / p95 / p99) | 5,825.9 µs / 33,368.9 µs / 49,418.7 µs |
| Heap delta observed | 125.70 MB |
| Invariant / full-field mismatches | 0 / 0 |

### 7. Trade-Offs, 10× Scalability & Limitations
- **Trade-Off & Bottlenecks:** `DECIMAL128` Taylor-series `pow` + `BigDecimal` allocations trade raw FPU speed for zero floating-point drift; at 10× scale (50,000+ bonds/batch), `BigDecimal` allocation rate and GC pressure become the primary bottleneck.
- **10× Remediation:** Chunk batches over a bounded worker pool, memoize `(dayCount, valuationDate, paymentDate)` year fractions and discount factors per curve snapshot, and scale stateless replicas behind a load balancer.
- **Limitations:** `FLOATING` bonds use a static reference-rate projection rather than a forward-rate curve; `YieldCurve` uses piecewise-linear interpolation.

### 8. AI Assistance Audit Log (Mandatory)
- **Tools Used:** Gemini 4 Hydrogen (Medium) via Antigravity IDE.
- **Flaws Diagnosed & Fixed:**
  1. `GlobalExceptionHandler` caught `Exception.class` and turned `NoResourceFoundException` (404 on disabled `/actuator/metrics`) into HTTP `500`. Caught by MockMvc test and fixed with an explicit `NoResourceFoundException` 404 handler.
  2. `DemandElasticityEngine` initially clamped out-of-range prices silently; uncovered when `BenchmarkRunner`'s shocked price (`956.04`) fell below `960.00`. Added `ExtrapolationPolicy.REJECT_OUT_OF_RANGE` default and widened the benchmark demand curve.
