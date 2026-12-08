(() => {
    const cfg = window.FLOWMIND_CONFIG || {};
    const params = new URLSearchParams(window.location.search);
    const apiBase = (params.get("api") || cfg.apiBaseUrl || "http://localhost:8080").replace(/\/+$/, "");
    const pollIntervalMs = Number(cfg.pollIntervalMs) || 3000;
    const historyLimit = Number(cfg.historyLimit) || 60;

    const el = (id) => document.getElementById(id);

    el("apiEndpointLabel").textContent = apiBase;
    el("pollIntervalLabel").textContent = String(Math.round(pollIntervalMs / 1000));

    let flowChart = null;
    let distanceChart = null;

    function initCharts() {
        if (typeof Chart === "undefined") {
            return;
        }
        const commonOptions = {
            responsive: true,
            maintainAspectRatio: false,
            animation: false,
            scales: {
                x: {
                    ticks: { color: "#94A3B8", maxTicksLimit: 8 },
                    grid: { color: "rgba(30, 45, 74, 0.5)" }
                },
                y: {
                    ticks: { color: "#94A3B8" },
                    grid: { color: "rgba(30, 45, 74, 0.5)" },
                    beginAtZero: true
                }
            },
            plugins: {
                legend: { display: false }
            }
        };

        flowChart = new Chart(el("flowChart"), {
            type: "line",
            data: {
                labels: [],
                datasets: [{
                    label: "Flow (L/min)",
                    data: [],
                    borderColor: "#38BDF8",
                    backgroundColor: "rgba(56, 189, 248, 0.15)",
                    fill: true,
                    tension: 0.25,
                    pointRadius: 2
                }]
            },
            options: commonOptions
        });

        distanceChart = new Chart(el("distanceChart"), {
            type: "line",
            data: {
                labels: [],
                datasets: [{
                    label: "Distance (cm)",
                    data: [],
                    borderColor: "#4ADE80",
                    backgroundColor: "rgba(74, 222, 128, 0.15)",
                    fill: true,
                    tension: 0.25,
                    pointRadius: 2
                }]
            },
            options: commonOptions
        });
    }

    function classifyFlowSensor(flowRateLpm, pulses) {
        const rate = flowRateLpm != null ? flowRateLpm : (pulses != null && pulses >= 0 ? pulses / 7.5 : null);
        if (rate == null || Number.isNaN(rate) || rate < 0) {
            return { severity: "UNAVAILABLE", label: "SENSOR UNAVAILABLE" };
        }
        if (rate > 0.80) {
            return { severity: "NORMAL", label: "NORMAL FLOW" };
        }
        if (rate > 0) {
            return { severity: "MODERATE_BLOCKAGE", label: "MODERATE BLOCKAGE" };
        }
        return { severity: "SEVERE_BLOCKAGE", label: "SEVERE BLOCKAGE" };
    }

    function classifyUltrasonicSensor(distanceCm) {
        if (distanceCm == null || Number.isNaN(distanceCm) || distanceCm < 0 || distanceCm > 500) {
            return { severity: "UNAVAILABLE", label: "SENSOR UNAVAILABLE" };
        }
        if (distanceCm < 4.0) {
            return { severity: "NORMAL", label: "NORMAL" };
        }
        if (distanceCm <= 7.0) {
            return { severity: "MODERATE_BLOCKAGE", label: "MODERATE BLOCKAGE" };
        }
        return { severity: "SEVERE_BLOCKAGE", label: "SEVERE BLOCKAGE" };
    }

    function flowOnlyDisplayName(reading) {
        switch (reading.blockageStatus) {
            case "NORMAL":
            case "REVIEW":
            case "WATER_LEVEL_WARNING":
                return "NORMAL FLOW";
            case "POSSIBLE_BLOCKAGE":
            case "NEEDS_CONFIRMATION":
            case "LOW_FLOW_WARNING":
                return "MODERATE BLOCKAGE";
            case "SEVERE_BLOCKAGE":
                return "SEVERE BLOCKAGE";
            default:
                return reading.blockageDisplayName || reading.blockageStatus || "SENSOR ERROR";
        }
    }

    function renderSensorBadge(elementId, severity, label, isPrimary) {
        const badge = el(elementId);
        if (!badge) return;
        badge.className = isPrimary ? "sensor-badge sensor-badge-primary" : "sensor-badge";
        switch (severity) {
            case "NORMAL":
                badge.classList.add("sensor-normal");
                break;
            case "MODERATE_BLOCKAGE":
                badge.classList.add("sensor-moderate");
                break;
            case "SEVERE_BLOCKAGE":
                badge.classList.add("sensor-severe");
                break;
            case "REVIEW":
            case "UNCLASSIFIED":
                badge.classList.add("sensor-unclassified");
                break;
            default:
                badge.classList.add("sensor-unknown");
                break;
        }
        badge.textContent = label || "—";
    }

    function statusClass(status) {
        switch (status) {
            case "NORMAL": return "status-normal";
            case "REVIEW":
            case "LOW_FLOW_WARNING": return "status-warning";
            case "NEEDS_CONFIRMATION":
            case "WATER_LEVEL_WARNING": return "status-water-warning";
            case "POSSIBLE_BLOCKAGE": return "status-minor";
            case "SEVERE_BLOCKAGE": return "status-severe";
            default: return "status-error";
        }
    }

    function formatTime(isoString) {
        if (!isoString) return "—";
        const d = new Date(isoString);
        return Number.isNaN(d.getTime()) ? "—" : d.toLocaleString();
    }

    function formatShortTime(isoString) {
        if (!isoString) return "";
        const d = new Date(isoString);
        return Number.isNaN(d.getTime()) ? "" : d.toLocaleTimeString();
    }

    function setAlert(message, isError) {
        const banner = el("alertBanner");
        if (!message) {
            banner.classList.add("hidden");
            banner.textContent = "";
            return;
        }
        banner.textContent = message;
        banner.classList.toggle("error", Boolean(isError));
        banner.classList.remove("hidden");
    }

    function updateFreshnessPill(state) {
        const pill = el("freshnessPill");
        pill.className = "pill";
        switch (state) {
            case "LIVE":
                pill.classList.add("pill-live");
                pill.textContent = "LIVE HARDWARE";
                break;
            case "STALE":
                pill.classList.add("pill-stale");
                pill.textContent = "STALE DATA";
                break;
            case "SIMULATED":
                pill.classList.add("pill-simulated");
                pill.textContent = "SIMULATED DATA";
                break;
            default:
                pill.classList.add("pill-offline");
                pill.textContent = "OFFLINE / LAST STORED";
                break;
        }
    }

    function renderSnapshot(snapshot) {
        const reading = snapshot.latestReading;
        updateFreshnessPill(snapshot.freshnessState);

        const gwPill = el("gatewayPill");
        gwPill.className = "pill " + (snapshot.gatewayOnline ? "pill-live" : "pill-offline");
        gwPill.textContent = "GATEWAY: " + (snapshot.gatewayOnline ? "ONLINE" : "OFFLINE");

        const espPill = el("esp32Pill");
        espPill.className = "pill " + (snapshot.esp32Connected ? "pill-live" : "pill-offline");
        espPill.textContent = "ESP32: " + (snapshot.esp32Connected ? "CONNECTED" : "DISCONNECTED");

        el("lastUpdate").textContent = formatTime((reading && reading.recordedAt) || snapshot.lastUploadAt || snapshot.gatewayLastSeenAt);
        el("dataAge").textContent = snapshot.dataAgeSeconds != null ? `${snapshot.dataAgeSeconds}s ago` : "—";
        el("gatewayId").textContent = snapshot.gatewayId || "—";
        el("comPort").textContent = snapshot.comPort || "—";

        const card = el("statusCard");

        if (!snapshot.hasData || !reading) {
            card.className = "card hero-card status-error";
            el("blockageStatus").textContent = "NO TELEMETRY YET";
            const confEl = el("confirmationStatus");
            if (confEl) {
                confEl.textContent = snapshot.confirmationMessage || "Waiting for 10s continuous flow confirmation...";
                confEl.classList.remove("confirmed");
            }
            el("blockageDescription").textContent = "No readings have been stored in the cloud database yet.";
            el("blockageExplanation").textContent = snapshot.gatewayMessage || "Start the Windows laptop gateway with the ESP32 connected.";
            el("flowRate").textContent = "—";
            el("pulsesPerSecond").textContent = "—";
            el("distanceCm").textContent = "—";
            el("totalPulses").textContent = "—";
            el("sensorHealth").textContent = "—";
            renderSensorBadge("flowSensorStatus", "UNAVAILABLE", "—", true);
            renderSensorBadge("ultrasonicSensorStatus", "UNAVAILABLE", "—", false);
            setAlert("Waiting for the laptop gateway to send the first ESP32 reading.", false);
            return;
        }

        card.className = "card hero-card " + statusClass(reading.blockageStatus);
        const displayStatus = flowOnlyDisplayName(reading);
        el("blockageStatus").textContent = displayStatus;
        const confEl = el("confirmationStatus");
        if (confEl) {
            confEl.textContent = snapshot.confirmationMessage || (reading.blockageStatus === "SENSOR_ERROR"
                ? "Flow sensor reading unavailable."
                : `${displayStatus} – confirmed by flow sensor`);
            confEl.classList.toggle("confirmed", Boolean(snapshot.confirmationConfirmed));
        }
        el("blockageDescription").textContent = reading.blockageDescription || "";
        el("blockageExplanation").textContent = reading.explanation || "";
        el("sensorHealth").textContent = reading.sensorHealth || "—";

        el("flowRate").textContent = reading.flowRateLpm != null ? reading.flowRateLpm.toFixed(2) : "ERR";
        el("pulsesPerSecond").textContent = reading.pulsesPerSecond >= 0 ? String(reading.pulsesPerSecond) : "ERR";
        el("distanceCm").textContent = reading.distanceCm != null ? reading.distanceCm.toFixed(1) : "ERR";
        el("totalPulses").textContent = reading.totalPulses >= 0 ? String(reading.totalPulses) : "ERR";

        const flowFallback = classifyFlowSensor(reading.flowRateLpm, reading.pulsesPerSecond);
        renderSensorBadge(
            "flowSensorStatus",
            reading.flowStatus || flowFallback.severity,
            reading.flowStatusLabel || flowFallback.label,
            true
        );

        const ultrasonicFallback = classifyUltrasonicSensor(reading.distanceCm);
        renderSensorBadge(
            "ultrasonicSensorStatus",
            reading.ultrasonicStatus || ultrasonicFallback.severity,
            reading.ultrasonicStatusLabel || ultrasonicFallback.label,
            false
        );

        if (snapshot.freshnessState === "OFFLINE") {
            setAlert(
                `Gateway is offline (last update ${formatTime(snapshot.lastUploadAt || reading.recordedAt)}). Displaying the last stored reading.`,
                false
            );
        } else if (snapshot.freshnessState === "STALE") {
            setAlert(`Data is stale (${snapshot.dataAgeSeconds}s since last reading). Checking gateway connection...`, false);
        } else if (snapshot.freshnessState === "SIMULATED") {
            setAlert("Displaying SIMULATED telemetry (not live hardware).", false);
        } else {
            setAlert(null, false);
        }
    }

    function renderHistory(readings) {
        if (!Array.isArray(readings)) return;
        const labels = readings.map((r) => formatShortTime(r.recordedAt));
        const flowValues = readings.map((r) => (r.flowRateLpm != null ? Number(r.flowRateLpm.toFixed(2)) : null));
        const distValues = readings.map((r) => (r.distanceCm != null ? Number(r.distanceCm.toFixed(1)) : null));

        if (flowChart) {
            flowChart.data.labels = labels;
            flowChart.data.datasets[0].data = flowValues;
            flowChart.update("none");
        }
        if (distanceChart) {
            distanceChart.data.labels = labels;
            distanceChart.data.datasets[0].data = distValues;
            distanceChart.update("none");
        }
    }

    let requestSeq = 0;
    let latestAppliedSeq = 0;
    let latestRenderedId = null;
    let latestRenderedTs = 0;
    let lastHistoryReadingId = null;
    let pollInFlight = false;

    function isStaleReading(snapshot) {
        const reading = snapshot && snapshot.latestReading;
        if (!reading) return false;
        const ts = reading.recordedAt ? Date.parse(reading.recordedAt) : 0;
        if (latestRenderedId != null && reading.id != null && reading.id < latestRenderedId && ts <= latestRenderedTs) {
            return true;
        }
        if (latestRenderedTs > 0 && ts > 0 && ts < latestRenderedTs) {
            return true;
        }
        return false;
    }

    async function refreshDashboard() {
        if (pollInFlight) {
            return;
        }
        pollInFlight = true;
        const mySeq = ++requestSeq;
        try {
            const latestRes = await fetch(`${apiBase}/api/v1/readings/latest`, { cache: "no-store" });
            if (!latestRes.ok) {
                throw new Error(`Backend returned HTTP ${latestRes.status} for /readings/latest`);
            }
            const snapshot = await latestRes.json();
            if (mySeq < latestAppliedSeq || isStaleReading(snapshot)) {
                return;
            }
            latestAppliedSeq = mySeq;

            const reading = snapshot.latestReading;
            if (reading) {
                if (reading.id != null) {
                    latestRenderedId = reading.id;
                }
                const ts = reading.recordedAt ? Date.parse(reading.recordedAt) : 0;
                if (!Number.isNaN(ts) && ts > latestRenderedTs) {
                    latestRenderedTs = ts;
                }
            }

            renderSnapshot(snapshot);

            const currentId = reading ? reading.id : null;
            if (lastHistoryReadingId === null || (currentId != null && currentId !== lastHistoryReadingId)) {
                const historyRes = await fetch(`${apiBase}/api/v1/readings/history?limit=${historyLimit}`, { cache: "no-store" });
                if (historyRes.ok && mySeq === latestAppliedSeq) {
                    const history = await historyRes.json();
                    renderHistory(history);
                    lastHistoryReadingId = currentId;
                }
            }
        } catch (err) {
            updateFreshnessPill("OFFLINE");
            setAlert(`Unable to reach cloud backend at ${apiBase}: ${err.message}`, true);
        } finally {
            pollInFlight = false;
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
        initCharts();
        refreshDashboard();
        setInterval(refreshDashboard, pollIntervalMs);
    });
})();
