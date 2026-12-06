// Tab switching
document.querySelectorAll(".tab-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
        document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
        document.querySelectorAll(".tab-panel").forEach((p) => p.classList.remove("active"));
        btn.classList.add("active");
        document.getElementById(`tab-${btn.dataset.tab}`).classList.add("active");
    });
});

// Health check
async function checkHealth() {
    const pill = document.getElementById("health-status");
    try {
        const res = await fetch("/actuator/health");
        if (res.ok) {
            const data = await res.json();
            pill.textContent = `Engine: ${data.status}`;
            pill.classList.add("ok");
            return;
        }
    } catch (_) {}
    pill.textContent = "Engine: Offline";
}
checkHealth();

// Helpers
function parseCurve(text, valuationDate) {
    const points = text
        .split(",")
        .map((pair) => pair.trim())
        .filter(Boolean)
        .map((pair) => {
            const [t, r] = pair.split(":").map((s) => Number(s.trim()));
            if (Number.isNaN(t) || Number.isNaN(r)) {
                throw new Error(`Invalid curve point: "${pair}"`);
            }
            return { tenorYears: t, zeroRate: r };
        });
    if (points.length === 0) {
        throw new Error("Yield curve requires at least one point.");
    }
    return { valuationDate, points };
}

function showError(id, msg) {
    const el = document.getElementById(id);
    el.textContent = msg;
    el.classList.remove("hidden");
}

function clearError(id) {
    const el = document.getElementById(id);
    el.textContent = "";
    el.classList.add("hidden");
}

function setLoading(button, isLoading, loadingLabel, defaultLabel) {
    button.disabled = isLoading;
    button.textContent = isLoading ? loadingLabel : defaultLabel;
}

function appendCell(row, text, isNumeric) {
    const td = document.createElement("td");
    td.textContent = text;
    if (isNumeric) {
        td.className = "num";
    }
    row.appendChild(td);
}

function clearTableWithMessage(tbody, colSpan, message) {
    tbody.replaceChildren();
    const tr = document.createElement("tr");
    const td = document.createElement("td");
    td.colSpan = colSpan;
    td.className = "empty-cell";
    td.textContent = message;
    tr.appendChild(td);
    tbody.appendChild(tr);
}

// Single Bond Pricing
const singleForm = document.getElementById("single-form");
singleForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    clearError("single-error");
    const submitBtn = singleForm.querySelector('button[type="submit"]');
    setLoading(submitBtn, true, "Calculating...", "Calculate Valuation");

    const fd = new FormData(singleForm);
    try {
        const settlementDate = fd.get("settlementDate");
        const payload = {
            bond: {
                isin: fd.get("isin"),
                faceValue: Number(fd.get("faceValue")),
                annualCouponRate: Number(fd.get("annualCouponRate")),
                couponType: fd.get("couponType"),
                frequency: fd.get("frequency"),
                dayCount: fd.get("dayCount"),
                businessDayConvention: fd.get("businessDayConvention"),
                issueDate: fd.get("issueDate"),
                maturityDate: fd.get("maturityDate"),
                firstCouponDate: fd.get("firstCouponDate") || null,
                creditSpreadBps: Number(fd.get("creditSpreadBps") || 0)
            },
            yieldCurve: parseCurve(document.getElementById("curve-input").value, settlementDate),
            settlementDate
        };

        const res = await fetch("/api/v1/bonds/price", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
        });
        const data = await res.json();
        if (!res.ok) {
            throw new Error(data.detail || data.title || "Pricing request failed");
        }
        renderSingleResult(data);
    } catch (err) {
        showError("single-error", err.message);
    } finally {
        setLoading(submitBtn, false, "Calculating...", "Calculate Valuation");
    }
});

function renderSingleResult(data) {
    document.getElementById("single-isin-tag").textContent = `${data.isin} @ ${data.settlementDate}`;
    document.querySelectorAll("[data-field]").forEach((cell) => {
        const val = data[cell.dataset.field];
        cell.textContent = val !== undefined && val !== null ? Number(val).toFixed(6) : "—";
    });
    document.querySelectorAll("[data-text]").forEach((cell) => {
        const val = data[cell.dataset.text];
        cell.textContent = val !== undefined && val !== null ? String(val) : "—";
    });

    const tbody = document.getElementById("schedule-body");
    if (!data.schedule || data.schedule.length === 0) {
        clearTableWithMessage(tbody, 6, "No remaining cash flows.");
        return;
    }

    tbody.replaceChildren();
    data.schedule.forEach((cf) => {
        const tr = document.createElement("tr");
        appendCell(tr, String(cf.paymentDate), false);
        appendCell(tr, Number(cf.yearFraction).toFixed(4), true);
        appendCell(tr, Number(cf.couponAmount).toFixed(2), true);
        appendCell(tr, Number(cf.principalAmount).toFixed(2), true);
        appendCell(tr, Number(cf.totalAmount).toFixed(2), true);
        appendCell(tr, Number(cf.remainingNotional).toFixed(2), true);
        tbody.appendChild(tr);
    });
}

document.getElementById("load-sample-btn").addEventListener("click", () => {
    singleForm.elements["isin"].value = "INE001YUBI01";
    singleForm.elements["faceValue"].value = "1000.00";
    singleForm.elements["annualCouponRate"].value = "0.0800";
    singleForm.elements["creditSpreadBps"].value = "100.0";
    singleForm.elements["couponType"].value = "FIXED";
    singleForm.elements["frequency"].value = "SEMI_ANNUAL";
    singleForm.elements["dayCount"].value = "ACT_ACT_ISDA";
    singleForm.elements["businessDayConvention"].value = "MODIFIED_FOLLOWING";
    singleForm.elements["issueDate"].value = "2024-01-15";
    singleForm.elements["maturityDate"].value = "2029-01-15";
    singleForm.elements["settlementDate"].value = "2026-06-15";
    singleForm.elements["firstCouponDate"].value = "";
    document.getElementById("curve-input").value = "0.5:0.0620, 1.0:0.0650, 3.0:0.0690, 5.0:0.0720, 10.0:0.0755";
});

// Batch Portfolio
const sampleBatchPayload = {
    settlementDate: "2026-06-15",
    yieldCurve: {
        valuationDate: "2026-06-15",
        points: [
            { tenorYears: 0.5, zeroRate: 0.062 },
            { tenorYears: 2.0, zeroRate: 0.067 },
            { tenorYears: 5.0, zeroRate: 0.072 },
            { tenorYears: 10.0, zeroRate: 0.076 }
        ]
    },
    bonds: [
        {
            isin: "INE001BATCH01",
            faceValue: 1000,
            annualCouponRate: 0.08,
            couponType: "FIXED",
            frequency: "SEMI_ANNUAL",
            dayCount: "ACT_ACT_ISDA",
            businessDayConvention: "MODIFIED_FOLLOWING",
            issueDate: "2024-01-15",
            maturityDate: "2029-01-15",
            creditSpreadBps: 100
        },
        {
            isin: "INE001BATCH02",
            faceValue: 1000,
            annualCouponRate: 0.0,
            couponType: "ZERO_COUPON",
            frequency: "ZERO",
            dayCount: "ACT_365F",
            businessDayConvention: "FOLLOWING",
            issueDate: "2025-01-15",
            maturityDate: "2028-01-15",
            creditSpreadBps: 75
        },
        {
            isin: "INE001BATCH03",
            faceValue: 1000,
            annualCouponRate: 0.075,
            couponType: "AMORTIZING",
            frequency: "ANNUAL",
            dayCount: "THIRTY_360_US",
            businessDayConvention: "MODIFIED_FOLLOWING",
            issueDate: "2025-06-15",
            maturityDate: "2030-06-15",
            creditSpreadBps: 125,
            amortizationRules: [
                { paymentDate: "2027-06-15", principalFractionRepaid: 0.25 },
                { paymentDate: "2028-06-15", principalFractionRepaid: 0.25 }
            ]
        }
    ]
};

const batchJsonArea = document.getElementById("batch-json");

document.getElementById("batch-sample-btn").addEventListener("click", () => {
    batchJsonArea.value = JSON.stringify(sampleBatchPayload, null, 2);
});

const runBatchBtn = document.getElementById("run-batch-btn");
runBatchBtn.addEventListener("click", async () => {
    clearError("batch-error");
    setLoading(runBatchBtn, true, "Running Batch...", "Run Batch");
    try {
        const payload = JSON.parse(batchJsonArea.value);
        const res = await fetch("/api/v1/bonds/batch", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
        });
        const data = await res.json();
        if (!res.ok) {
            throw new Error(data.detail || data.title || "Batch pricing failed");
        }
        const m = data.metrics;
        const summary = document.getElementById("batch-summary");
        summary.textContent = `Priced ${m.totalBonds} bonds in ${(m.totalDurationNanos / 1e6).toFixed(2)} ms | Throughput: ${m.throughputBondsPerSec.toFixed(1)} bonds/s | p50: ${m.p50Micros.toFixed(1)} us | p99: ${m.p99Micros.toFixed(1)} us`;
        summary.classList.remove("hidden");

        const tbody = document.getElementById("batch-body");
        tbody.replaceChildren();
        data.results.forEach((r) => {
            const tr = document.createElement("tr");
            appendCell(tr, String(r.isin), false);
            appendCell(tr, Number(r.dirtyPrice).toFixed(4), true);
            appendCell(tr, Number(r.cleanPrice).toFixed(4), true);
            appendCell(tr, Number(r.accruedInterest).toFixed(4), true);
            appendCell(tr, Number(r.yieldToMaturity).toFixed(6), true);
            appendCell(tr, Number(r.modifiedDuration).toFixed(4), true);
            appendCell(tr, Number(r.dv01).toFixed(4), true);
            tbody.appendChild(tr);
        });
    } catch (err) {
        showError("batch-error", err.message);
    } finally {
        setLoading(runBatchBtn, false, "Running Batch...", "Run Batch");
    }
});

// Demand Elasticity
const elasticityForm = document.getElementById("elasticity-form");
document.getElementById("elasticity-sample-btn").addEventListener("click", () => {
    elasticityForm.elements["isin"].value = "INE001YUBI01";
    elasticityForm.elements["baseCleanPrice"].value = "995.00";
    elasticityForm.elements["priceShock"].value = "-5.00";
    elasticityForm.elements["yieldShockBps"].value = "12.50";
    document.getElementById("demand-points-input").value = "960:18000, 990:14000, 1010:11000, 1040:7200";
});

elasticityForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    clearError("elasticity-error");
    const submitBtn = elasticityForm.querySelector('button[type="submit"]');
    setLoading(submitBtn, true, "Evaluating...", "Evaluate Elasticity");

    const fd = new FormData(elasticityForm);
    try {
        const points = document.getElementById("demand-points-input").value
            .split(",")
            .map((s) => s.trim())
            .filter(Boolean)
            .map((pair) => {
                const [p, q] = pair.split(":").map((v) => Number(v.trim()));
                if (Number.isNaN(p) || Number.isNaN(q)) {
                    throw new Error(`Invalid demand point: "${pair}"`);
                }
                return { cleanPrice: p, quantity: q };
            });

        const payload = {
            isin: fd.get("isin"),
            demandCurve: points,
            baseCleanPrice: Number(fd.get("baseCleanPrice")),
            priceShock: Number(fd.get("priceShock")),
            yieldShockBps: Number(fd.get("yieldShockBps"))
        };

        const res = await fetch("/api/v1/bonds/elasticity", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
        });
        const data = await res.json();
        if (!res.ok) {
            throw new Error(data.detail || data.title || "Elasticity evaluation failed");
        }

        document.getElementById("elasticity-regime").textContent = data.elasticityRegime;
        document.querySelectorAll("[data-efield]").forEach((cell) => {
            const val = data[cell.dataset.efield];
            cell.textContent = val !== undefined && val !== null ? Number(val).toFixed(4) : "—";
        });
        drawDemandSvg(points, data.baseCleanPrice, data.baseQuantity, data.shockedCleanPrice, data.shockedQuantity);
    } catch (err) {
        showError("elasticity-error", err.message);
    } finally {
        setLoading(submitBtn, false, "Evaluating...", "Evaluate Elasticity");
    }
});

function createSvgEl(tag, attrs) {
    const el = document.createElementNS("http://www.w3.org/2000/svg", tag);
    Object.entries(attrs).forEach(([k, v]) => el.setAttribute(k, String(v)));
    return el;
}

function drawDemandSvg(points, baseP, baseQ, shockP, shockQ) {
    const svg = document.getElementById("demand-svg");
    svg.replaceChildren();

    const sorted = [...points].sort((a, b) => a.cleanPrice - b.cleanPrice);
    const minP = Math.min(...sorted.map((p) => p.cleanPrice));
    const maxP = Math.max(...sorted.map((p) => p.cleanPrice));
    const minQ = 0;
    const maxQ = Math.max(...sorted.map((p) => p.quantity)) * 1.1;

    const pad = 26;
    const w = 420 - pad * 2;
    const h = 180 - pad * 2;
    const mapX = (p) => pad + ((p - minP) / Math.max(1e-6, maxP - minP)) * w;
    const mapY = (q) => pad + h - ((q - minQ) / Math.max(1e-6, maxQ - minQ)) * h;

    const poly = sorted.map((pt) => `${mapX(pt.cleanPrice).toFixed(1)},${mapY(pt.quantity).toFixed(1)}`).join(" ");
    svg.appendChild(createSvgEl("line", { x1: pad, y1: pad + h, x2: pad + w, y2: pad + h, stroke: "#c9c5ba", "stroke-width": 1 }));
    svg.appendChild(createSvgEl("line", { x1: pad, y1: pad, x2: pad, y2: pad + h, stroke: "#c9c5ba", "stroke-width": 1 }));
    svg.appendChild(createSvgEl("polyline", { fill: "none", stroke: "#1d3557", "stroke-width": 2, points: poly }));
    svg.appendChild(createSvgEl("circle", { cx: mapX(baseP), cy: mapY(baseQ), r: 4, fill: "#1d3557" }));
    svg.appendChild(createSvgEl("circle", { cx: mapX(shockP), cy: mapY(shockQ), r: 4, fill: "#8b1e1e" }));

    const label = createSvgEl("text", { x: pad + w / 2, y: pad + h + 18, "text-anchor": "middle", "font-size": 10, fill: "#66635b" });
    label.textContent = "Clean Price";
    svg.appendChild(label);
}
