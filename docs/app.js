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

    function statusClass(status) {
        switch (status) {
            case "NORMAL": return "status-normal";
            case "LOW_FLOW_WARNING": return "status-warning";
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
        updateFreshnessPill(snapshot.freshnessState);

        const gwPill = el("gatewayPill");
        gwPill.className = "pill " + (snapshot.gatewayOnline ? "pill-live" : "pill-offline");
        gwPill.textContent = "GATEWAY: " + (snapshot.gatewayOnline ? "ONLINE" : "OFFLINE");

        const espPill = el("esp32Pill");
        espPill.className = "pill " + (snapshot.esp32Connected ? "pill-live" : "pill-offline");
        espPill.textContent = "ESP32: " + (snapshot.esp32Connected ? "CONNECTED" : "DISCONNECTED");

        el("lastUpdate").textContent = formatTime(snapshot.lastUploadAt || snapshot.gatewayLastSeenAt);
        el("dataAge").textContent = snapshot.dataAgeSeconds != null ? `${snapshot.dataAgeSeconds}s ago` : "—";
        el("gatewayId").textContent = snapshot.gatewayId || "—";
        el("comPort").textContent = snapshot.comPort || "—";

        const reading = snapshot.latestReading;
        const card = el("statusCard");

        if (!snapshot.hasData || !reading) {
            card.className = "card hero-card status-error";
            el("blockageStatus").textContent = "NO TELEMETRY YET";
            el("blockageDescription").textContent = "No readings have been stored in the cloud database yet.";
            el("blockageExplanation").textContent = snapshot.gatewayMessage || "Start the Windows laptop gateway with the ESP32 connected.";
            el("flowRate").textContent = "—";
            el("pulsesPerSecond").textContent = "—";
            el("distanceCm").textContent = "—";
            el("totalPulses").textContent = "—";
            el("sensorHealth").textContent = "—";
            setAlert("Waiting for the laptop gateway to send the first ESP32 reading.", false);
            return;
        }

        card.className = "card hero-card " + statusClass(reading.blockageStatus);
        el("blockageStatus").textContent = reading.blockageDisplayName || reading.blockageStatus;
        el("blockageDescription").textContent = reading.blockageDescription || "";
        el("blockageExplanation").textContent = reading.explanation || "";
        el("sensorHealth").textContent = reading.sensorHealth || "—";

        el("flowRate").textContent = reading.flowRateLpm != null ? reading.flowRateLpm.toFixed(2) : "ERR";
        el("pulsesPerSecond").textContent = reading.pulsesPerSecond >= 0 ? String(reading.pulsesPerSecond) : "ERR";
        el("distanceCm").textContent = reading.distanceCm != null ? reading.distanceCm.toFixed(1) : "ERR";
        el("totalPulses").textContent = reading.totalPulses >= 0 ? String(reading.totalPulses) : "ERR";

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

    async function refreshDashboard() {
        try {
            const [latestRes, historyRes] = await Promise.all([
                fetch(`${apiBase}/api/v1/readings/latest`, { cache: "no-store" }),
                fetch(`${apiBase}/api/v1/readings/history?limit=${historyLimit}`, { cache: "no-store" })
            ]);

            if (!latestRes.ok) {
                throw new Error(`Backend returned HTTP ${latestRes.status} for /readings/latest`);
            }
            const snapshot = await latestRes.json();
            renderSnapshot(snapshot);

            if (historyRes.ok) {
                const history = await historyRes.json();
                renderHistory(history);
            }
        } catch (err) {
            updateFreshnessPill("OFFLINE");
            setAlert(`Unable to reach cloud backend at ${apiBase}: ${err.message}`, true);
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
        initCharts();
        initNotificationSettings();
        refreshDashboard();
        setInterval(refreshDashboard, pollIntervalMs);
    });

    const EMAIL_REGEX = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;
    let currentNotificationState = {
        configured: false,
        recipientEmail: null,
        maskedEmail: null,
        enabled: false,
        mailProviderConfigured: true
    };

    function isValidEmail(value) {
        return typeof value === "string" && value.length <= 254 && EMAIL_REGEX.test(value);
    }

    function setNotificationFeedback(message, type) {
        const box = el("notificationFeedback");
        if (!box) return;
        if (!message) {
            box.className = "notification-feedback hidden";
            box.textContent = "";
            return;
        }
        box.className = `notification-feedback ${type || "info"}`;
        box.textContent = message;
    }

    function renderNotificationSettings(data) {
        currentNotificationState = {
            configured: Boolean(data && data.configured),
            recipientEmail: data ? data.recipientEmail : null,
            maskedEmail: data ? data.maskedEmail : null,
            enabled: Boolean(data && data.enabled),
            mailProviderConfigured: data ? Boolean(data.mailProviderConfigured) : false
        };

        const pill = el("notificationStatusPill");
        const emailInput = el("notificationEmailInput");
        const toggle = el("notificationEnabledToggle");
        const savedText = el("savedRecipientText");
        const providerHint = el("mailProviderHint");
        const testBtn = el("sendTestEmailBtn");

        if (emailInput && currentNotificationState.recipientEmail) {
            emailInput.value = currentNotificationState.recipientEmail;
        }
        if (toggle) {
            toggle.checked = currentNotificationState.configured
                ? currentNotificationState.enabled
                : true;
        }
        if (savedText) {
            savedText.textContent = currentNotificationState.configured
                ? (currentNotificationState.maskedEmail || currentNotificationState.recipientEmail)
                : "None";
        }
        if (testBtn) {
            testBtn.disabled = !currentNotificationState.configured;
        }
        if (pill) {
            pill.className = "pill";
            if (!currentNotificationState.configured) {
                pill.classList.add("pill-offline");
                pill.textContent = "NOT CONFIGURED";
            } else if (currentNotificationState.enabled) {
                pill.classList.add("pill-live");
                pill.textContent = "ENABLED";
            } else {
                pill.classList.add("pill-stale");
                pill.textContent = "DISABLED";
            }
        }
        if (providerHint) {
            providerHint.textContent = currentNotificationState.mailProviderConfigured
                ? ""
                : "SMTP credentials not configured on backend yet.";
        }
    }

    async function loadNotificationSettings() {
        try {
            const res = await fetch(`${apiBase}/api/v1/notifications/settings`, { cache: "no-store" });
            if (!res.ok) {
                throw new Error(`HTTP ${res.status}`);
            }
            const data = await res.json();
            renderNotificationSettings(data);
        } catch (err) {
            setNotificationFeedback(`Unable to load notification settings: ${err.message}`, "error");
        }
    }

    async function saveNotificationSettings(recipientEmail, enabled, successMessage) {
        const saveBtn = el("saveNotificationBtn");
        if (saveBtn) saveBtn.disabled = true;
        try {
            const res = await fetch(`${apiBase}/api/v1/notifications/settings`, {
                method: "PUT",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ recipientEmail, enabled })
            });
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                const msg = data.error || "Email update failed.";
                setNotificationFeedback(msg, "error");
                return false;
            }
            renderNotificationSettings(data);
            setNotificationFeedback(successMessage, "success");
            return true;
        } catch (err) {
            setNotificationFeedback("Email update failed.", "error");
            return false;
        } finally {
            if (saveBtn) saveBtn.disabled = false;
        }
    }

    async function handleTestEmail() {
        const testBtn = el("sendTestEmailBtn");
        if (testBtn) {
            testBtn.disabled = true;
            testBtn.textContent = "Sending...";
        }
        setNotificationFeedback("Sending test email...", "info");
        try {
            const res = await fetch(`${apiBase}/api/v1/notifications/test`, {
                method: "POST",
                headers: { "Content-Type": "application/json" }
            });
            const data = await res.json().catch(() => ({}));
            if (!res.ok || !data.success) {
                setNotificationFeedback(data.message || "Test email delivery failed.", "error");
                return;
            }
            setNotificationFeedback(data.message || "Test email sent successfully.", "success");
        } catch (err) {
            setNotificationFeedback(`Test email failed: ${err.message}`, "error");
        } finally {
            if (testBtn) {
                testBtn.disabled = !currentNotificationState.configured;
                testBtn.textContent = "Send Test Email";
            }
        }
    }

    function initNotificationSettings() {
        const form = el("notificationForm");
        const emailInput = el("notificationEmailInput");
        const toggle = el("notificationEnabledToggle");
        const testBtn = el("sendTestEmailBtn");

        loadNotificationSettings();

        if (form) {
            form.addEventListener("submit", async (event) => {
                event.preventDefault();
                const email = (emailInput ? emailInput.value : "").trim();
                if (!isValidEmail(email)) {
                    setNotificationFeedback("Invalid email address.", "error");
                    return;
                }
                const enabled = toggle ? toggle.checked : true;
                await saveNotificationSettings(email, enabled, "Email saved successfully.");
            });
        }

        if (toggle) {
            toggle.addEventListener("change", async () => {
                const desiredEnabled = toggle.checked;
                const inputEmail = (emailInput ? emailInput.value : "").trim();
                const targetEmail = isValidEmail(inputEmail)
                    ? inputEmail
                    : currentNotificationState.recipientEmail;

                if (!targetEmail || !isValidEmail(targetEmail)) {
                    toggle.checked = !desiredEnabled;
                    setNotificationFeedback("Invalid email address.", "error");
                    return;
                }

                const msg = desiredEnabled
                    ? "Email notifications enabled."
                    : "Email notifications disabled.";
                const ok = await saveNotificationSettings(targetEmail, desiredEnabled, msg);
                if (!ok) {
                    toggle.checked = !desiredEnabled;
                }
            });
        }

        if (testBtn) {
            testBtn.addEventListener("click", handleTestEmail);
        }
    }
})();
