**Submission Header:** Problem 1 – High-Precision Bond Pricing Engine  
**Candidate Name:** Gaddam Pranavi  
**Institution & Roll Identifier:** Vellore Institute of Technology, AP | 23BCE20060  
**GitHub Repository Link:** https://github.com/Pranavi66421/yubi-challenge-bond-pricing  
**Target Commit Hash:** 7adcfd2  

---

### 1. Problem Definition
Institutional debt marketplaces require deterministic, auditable fixed-income valuation under high concurrency. Standard binary floating-point (`double`) introduces rounding drift across multi-year coupon schedules, day-count conventions, and yield solvers. The problem requires building a high-throughput bond pricing engine handling complex term sheets, yield-curve interpolation, cash-flow schedules, risk sensitivities (Duration, DV01, Convexity), and price elasticity of demand while enforcing strict financial invariants.

### 2. Solution Approach with Use Case
From an institutional desk perspective:
1. **Term-Sheet & Market Ingestion:** Submit a `BondTermSheet` (fixed, zero-coupon, step-up, floating, or amortizing) and a `YieldCurve` via REST (`/api/v1/bonds/price`, `/batch`) or CLI (`--benchmark`).
2. **Schedule & Accrual:** The engine adjusts payment dates via `HolidayCalendar` and `BusinessDayConvention`, then computes contractual cash flows and accrued interest.
3. **Deterministic Valuation & Risk:** Present value is discounted along the interpolated zero curve + credit spread; Newton-Raphson (with Bisection fallback) solves YTM, yielding Modified Duration, DV01, and Convexity.
4. **Demand Elasticity:** `/api/v1/bonds/elasticity` evaluates institutional order-book sensitivity (`ELASTIC` / `INELASTIC`), arc/point elasticity, and revenue impact.

**Key Decision Trade-Off:** Selected `BigDecimal` (`DECIMAL128`, `HALF_EVEN`) over `double` primitives—sacrificing raw FPU speed to guarantee zero floating-point drift and exact accounting parity.

### 3. User Interface Design
Provides a clean, zero-build-step fixed-income workbench served at `/` (`index.html`, tabular-numeral tables, SVG demand plot) covering Single Bond Valuation, Batch Portfolio benchmarking, and Demand Elasticity, backed by validated JSON REST endpoints (`/api/v1/bonds/*`), `/actuator/health`, and RFC-7807 `ProblemDetail` errors.

### 4. System Architecture & Technical Approach
- **Mathematical Formulation:** Dirty price $P_d = \sum_i CF_i (1 + r(t_i) + s)^{-t_i}$. Fractional exponents $(1+r)^{-t}$ are computed in `PrecisionMath` via $e^{-t \ln(1+r)}$ using range-reduced Taylor/atanh series in `DECIMAL128` (34 significant digits). YTM solves $P_d(y) = P_{\text{target}}$ via Newton-Raphson ($10^{-12}$ tolerance) with a guaranteed Bisection fallback on $[-0.90, 5.00]$.
- **Day-Count & Schedules:** Supports `ACT/360`, `ACT/365F`, `ACT/ACT_ISDA` (leap-year splitting), `ACT/ACT_ICMA`, `30/360_US`, and `30E/360`, plus short/long stub periods, step-ups, and amortization.
- **Data Structures & Concurrency:** Immutable Java 21 `record` types eliminate shared mutable state. `BatchPricingService` fans out pricing across Java 21 Virtual Threads into pre-indexed arrays, preserving deterministic ordering without lock contention.

### 5. Invariants, Concurrency & Edge Conditions
**Guaranteed System Invariants:**
1. **Clean/Dirty/Accrued Parity:** `dirtyPrice == cleanPrice + accruedInterest` at 8-decimal scale.
2. **Price–Yield Monotonicity:** $\frac{\partial P}{\partial y} < 0$ across negative, zero, and positive yields.
3. **Principal Conservation:** Sum of scheduled principal repayments equals `faceValue` for bullet and amortizing bonds.
4. **Concurrency Determinism:** Virtual-thread batch results are bit-for-bit identical to sequential execution.

**Edge Cases Tested:** Leap-year `ACT/ACT_ISDA` transitions, month-end `MODIFIED_FOLLOWING` rollbacks, `30/360` 31st-day rules, settlement on issue/maturity dates, short stub coupons, negative yields, and malformed JSON/term-sheet validation.

### 6. Empirical Benchmarks & Performance Metrics
Executed on **Java 21.0.10 LTS** (Windows 11, x64, `--benchmark` mode) over **5,000 synthetic mixed bonds** (fixed, zero-coupon, step-up, amortizing across all 6 day-count conventions) after a 500-bond JIT warmup:
- **Total Wall Time:** `2,569.71 ms`
- **Throughput:** `1,945.7 bonds/sec`
- **Per-Bond Latency:** p50 = `3,519.4 us`, p95 = `31,399.0 us`, p99 = `59,493.4 us`
- **Invariant Audit:** `0` Clean/Dirty/Accrued violations across 5,000 bonds; `0` concurrency mismatches across 200-bond sequential parity audit.
- **Automated Tests:** `20/20` JUnit 5 & MockMvc tests passing (`0` failures, `0` skipped).

### 7. Trade-Off Analysis & Scalability Limits
- **Trade-Off:** `BigDecimal` Taylor-series `pow` vs. `Math.pow` trades ~10x CPU per discount factor for deterministic 34-digit decimal accuracy.
- **10× Scale Bottlenecks (50,000+ bonds/batch):** Spawning 50k virtual threads simultaneously creates GC pressure from `BigDecimal` allocations and Newton-Raphson iterations.
- **Remediation Architecture:** Partition batches into fixed-size chunks over a bounded worker pool, memoize `(dayCount, settlementDate, paymentDate)` year-fraction and discount-factor lookups per curve snapshot, and expose horizontal stateless replicas behind a load balancer.

### 8. AI Assistance Audit Log (Mandatory)
- **Tools Used:** Gemini 4 Hydrogen (Medium) via Antigravity IDE.
- **Flawed Logic Diagnosed & Fixed:**
  1. In `BenchmarkRunner.buildSyntheticPortfolio`, the initial generator set `maturity = issue.plusYears(2 + (i % 8))` starting `2024-01-15`, producing a `2026-01-15` maturity that preceded the `2026-06-15` settlement date and triggered `IllegalArgumentException` at runtime. Diagnosed from stack trace and fixed minimum tenor to `3 + (i % 8)` years.
  2. In `BondPricingApplication`, running `--benchmark` initially kept the embedded web server alive; fixed by setting `WebApplicationType.NONE` in benchmark mode for clean CLI/Docker exit.
