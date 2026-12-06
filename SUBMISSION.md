**Submission Header:** Problem 1 – High-Precision Bond Pricing Engine  
**Candidate Name:** Gaddam Pranavi  
**Institution & Roll Identifier:** Vellore Institute of Technology, AP | 23BCE20060  
**GitHub Repository Link:** https://github.com/Pranavi66421/yubi-challenge-bond-pricing  
**Target Commit Hash:** ef1a92f  

---

### 1. Problem Definition
Institutional debt marketplaces require deterministic, auditable fixed-income valuation under high concurrency. Binary floating-point (`double`) introduces rounding drift across multi-year schedules, day-count conventions, and yield solvers. The goal is a high-throughput bond pricing engine handling complex term sheets, yield-curve discounting, cash-flow schedules, risk sensitivities (Duration, DV01, Convexity), and price elasticity of demand while enforcing strict financial invariants.

### 2. Solution Approach with Use Case
1. **Term-Sheet & Market Ingestion:** Submit a `BondTermSheet` (fixed, zero-coupon, step-up, static-index floating, or amortizing) and a `YieldCurve` via REST (`/api/v1/bonds/price`, `/batch`) or CLI (`--benchmark`).
2. **Schedule & Accrual:** `CashFlowScheduleGenerator` preserves end-of-month dates, resolves short/long stubs, enforces cumulative amortization bounds, and computes accrued interest.
3. **Valuation & Risk:** Forward discount factors anchored to `YieldCurve.valuationDate` yield Dirty/Clean prices; Newton-Raphson with verified bracketed Bisection solves YTM and reports `YtmConvergenceStatus`, Modified Duration, DV01, and Convexity.
4. **Demand Elasticity:** `/api/v1/bonds/elasticity` computes arc/point elasticity and yield semi-elasticity per basis point under an explicit `ExtrapolationPolicy` (`REJECT_OUT_OF_RANGE` default).

**Trade-Off:** `BigDecimal` (`DECIMAL128`, `HALF_EVEN`) trades raw FPU speed for zero floating-point drift and exact accounting parity.

### 3. User Interface Design
Zero-build-step fixed-income workbench served at `/` (`index.html`, tabular-numeral tables, SVG demand plot, loading states, and XSS-safe `textContent` DOM updates—no `innerHTML` interpolation), backed by validated JSON REST APIs, `/actuator/health`, and RFC-7807 `ProblemDetail` errors.

### 4. System Architecture & Technical Approach
- **Mathematical Formulation:** Curve discounting uses $DF(t) = (1 + r(t) + s)^{-t}$ in `ACT_365F` years from `valuationDate`, rebased via $DF(\text{val}\to\text{pay})/DF(\text{val}\to\text{settle})$. Fractional powers use `PrecisionMath` range-reduced `exp`/`ln` in `DECIMAL128`. YTM solves $P_d(y)=P_{\text{target}}$ checking both residual (`1E-7`) and yield step (`1E-12`), verifying bracket bounds on `[-0.90, 5.00]` before Bisection.
- **Day-Count & Schedules:** `ACT_360`, `ACT_365F`, `ACT_ACT_ISDA`, `THIRTY_360_US`, `THIRTY_E_360`, and strict `ACT_ACT_ICMA` (rejects missing reference periods; computes notional reference periods for stubs).
- **Concurrency:** Immutable Java 21 `record` models + `BatchPricingService` using bounded Virtual Threads (`Semaphore`, configurable `max-size=10000`) into pre-indexed arrays.

### 5. Invariants, Concurrency & Edge Conditions
**Enforced Invariants:** (1) `dirtyPrice == cleanPrice + accruedInterest` at 8-decimal scale; (2) $\frac{\partial P}{\partial y} < 0$; (3) exact principal conservation (`sum(principal) == faceValue`); (4) bit-for-bit sequential/concurrent parity across all 9 result fields.
**Edge Cases Tested:** Leap-year EOM (`2024-02-29`), `firstCouponDate == maturityDate`, `ACT_ACT_ICMA` short stubs and missing-ref rejection, negative yields, unbracketed YTM failure, duplicate demand prices, out-of-range elasticity rejection, and XSS `isin` payloads.

### 6. Empirical Benchmarks & Performance Metrics
Executed on **Java 21.0.10 LTS** (Windows 11 x64, `--benchmark`) over **5,000 mixed bonds** after 500-bond JIT warmup:
- **Sequential Baseline:** `27,798.96 ms` (`179.9 bonds/sec`)
- **Concurrent Batch:** `3,323.29 ms` (`1,504.5 bonds/sec`, **`8.36x` speedup**)
- **Per-Bond Latency:** p50 = `6,545.7 us`, p95 = `36,326.4 us`, p99 = `46,103.4 us`
- **Parity Audit:** `0` Clean/Dirty/Accrued violations; `0` full-field sequential/concurrent mismatches across all 5,000 bonds.
- **Automated Tests:** `29/29` JUnit 5 & MockMvc tests passing (`0` failures, `0` skipped).

### 7. Trade-Off Analysis & Scalability Limits
- **Trade-Off & Bottleneck:** `DECIMAL128` Taylor-series `pow` + `BigDecimal` allocations create GC pressure at 10× scale (50,000+ bonds/batch).
- **10× Remediation:** Chunk batches over a bounded worker pool, memoize `(dayCount, valuationDate, paymentDate)` year fractions and discount factors per curve snapshot, and scale stateless replicas behind a load balancer.
- **Limitation:** `FLOATING` bonds use a static reference-rate projection rather than a forward-rate curve.

### 8. AI Assistance Audit Log (Mandatory)
- **Tools Used:** Gemini 4 Hydrogen (Medium) via Antigravity IDE.
- **Flaws Diagnosed & Fixed:**
  1. Initial `GlobalExceptionHandler` caught `Exception.class` and turned `NoResourceFoundException` (404 on disabled `/actuator/metrics`) into HTTP `500`. Caught by MockMvc test and fixed with an explicit `NoResourceFoundException` 404 handler.
  2. Initial `DemandElasticityEngine` silently clamped out-of-range prices; uncovered when `BenchmarkRunner`'s shocked price (`956.04`) fell below `960.00`. Added explicit `ExtrapolationPolicy.REJECT_OUT_OF_RANGE` default and widened the benchmark demand curve.
