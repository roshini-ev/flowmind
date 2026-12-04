# FLOWMIND — Smart Drainage Monitoring System

FLOWMIND is an end-to-end IoT drainage monitoring platform combining an **ESP32-S3** sensor node, a **JavaFX desktop dashboard**, a **Windows laptop USB-serial gateway**, a **Dockerized Spring Boot + PostgreSQL cloud backend**, and a **public GitHub Pages web dashboard**.

---

## Architecture

```text
ESP32-S3 (YF-S201 + HC-SR04)
   │  USB Serial (115200 baud: distance,pulses,totalPulses)
   ▼
Windows Laptop Gateway (gateway/)
   │  HTTPS POST /api/v1/readings (X-API-Key)
   ▼
Dockerized Cloud Backend (backend/ - Java 21 / Spring Boot)
   │  JPA / JDBC
   ▼
PostgreSQL Database (docker/postgres/init.sql + persistent volume)
   │  Public Read-Only REST API (GET /api/v1/readings/latest, /history, /status)
   ▼
GitHub Pages Public Frontend (docs/)
```

- **GitHub Pages** hosts the static frontend (`docs/`) only. No backend code or API keys are stored there.
- **Cloud Backend + PostgreSQL** run in Docker containers on a cloud host (or locally via Docker Compose).
- **Windows Laptop Gateway** runs natively on Windows to reliably access the physical ESP32 COM port without Docker Desktop USB passthrough issues.
- **JavaFX Desktop Application** (`src/`) remains fully intact with both hardware serial mode and simulation mode.

---

## Hardware Configuration

| Component | Pin / Setting | Notes |
|---|---|---|
| Microcontroller | ESP32-S3 | Connected via USB |
| YF-S201 Water Flow Sensor (Primary) | GPIO 27 | Calibration factor `7.5` (`pulses/sec = 7.5 * L/min`) |
| HC-SR04 Ultrasonic Sensor (Secondary) | TRIG: GPIO 5, ECHO: GPIO 18 | Water clearance in `cm` |
| Serial Baud Rate | `115200` (8N1) | Prints one line per second |

Existing ESP32 serial output format:

```text
distance,pulses,totalPulses
```

Example: `24.5,14,128`

---

## Prerequisites

- **Java 21** (JDK 21)
- **Apache Maven 3.8+**
- **ESP32 USB-to-UART Drivers** (CP210x / CH340) on Windows
- **Docker Desktop** (for running the backend and PostgreSQL locally with Docker)
- **Git & GitHub CLI (`gh`)** (for repository and GitHub Pages deployment)

---

## 1. Run the JavaFX Desktop Application

```powershell
mvn test
mvn javafx:run
```

> **Note:** Only one process can open the ESP32 COM port at a time. Close Arduino IDE Serial Monitor and stop the laptop gateway before connecting from the JavaFX desktop app.

---

## 2. Configure Environment Variables

Copy `.env.example` to `.env` and fill in strong values:

```powershell
Copy-Item .env.example .env
```

Key variables in `.env`:
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`: PostgreSQL database credentials
- `FLOWMIND_DEVICE_API_KEY`: Shared secret sent by the gateway in `X-API-Key` (never put this in `docs/`)
- `FLOWMIND_CORS_ALLOWED_ORIGINS`: Comma-separated allowed origins (e.g., `https://<username>.github.io`)
- `FLOWMIND_BACKEND_URL`: Cloud backend URL used by the Windows laptop gateway (e.g., `http://localhost:8080` locally or `https://your-backend.onrender.com` in production)
- `FLOWMIND_COM_PORT`: Set to `AUTO` or a specific port like `COM3`

---

## 3. Run Backend & PostgreSQL with Docker

Build and start the backend and PostgreSQL containers:

```powershell
docker compose up --build -d
```

View live container logs:

```powershell
docker compose logs -f
```

Stop containers **without deleting database data** (preserves the `flowmind_pgdata` volume):

```powershell
docker compose down
```

### Intentionally Deleting Database Data

> **WARNING:** Adding `-v` permanently deletes the `flowmind_pgdata` volume and **erases all stored sensor readings**:
> ```powershell
> docker compose down -v
> ```

### Production Docker Configuration

Use the production compose override (hides Postgres port from the host, enforces `validate` DDL, and sets memory limits):

```powershell
docker compose -f docker-compose.yml -f docker-compose.prod.yml up --build -d
```

---

## 4. Windows Laptop Gateway (Start & Stop)

### Why Native Windows (Gateway Docker Compatibility)

Docker Desktop on Windows runs Linux containers inside a WSL2/Hyper-V VM, which **cannot directly access Windows COM ports (`COM3`, `COM4`, etc.)** without fragile third-party `usbipd-win` USB/IP forwarding. Therefore:
- **Supported:** Run `Start FLOWMIND Gateway.bat` natively on Windows while the backend and PostgreSQL run in Docker.
- **Unsupported:** Passing `COM3` directly into Docker Desktop on Windows.

### Start the Gateway

1. Plug the ESP32-S3 into your laptop via USB (Arduino IDE does **not** need to be open).
2. Double-click **`Start FLOWMIND Gateway.bat`** (or run it from terminal).
   - You can also pass a specific COM port: `Start FLOWMIND Gateway.bat COM3`
3. The console displays the detected COM port, parsed readings, and the latest successful cloud upload timestamp.
4. If internet or the cloud backend is temporarily unavailable, readings are buffered in memory and automatically flushed when connectivity returns. If the ESP32 is unplugged, the gateway waits and reconnects automatically.

### Stop the Gateway

- Press `Ctrl+C` in the gateway window, **or** double-click **`Stop FLOWMIND Gateway.bat`**.

---

## 5. GitHub Pages Public Frontend (`docs/`)

1. Edit `docs/config.js` and set `apiBaseUrl` to your deployed HTTPS backend URL:
   ```js
   window.FLOWMIND_CONFIG = {
       apiBaseUrl: "https://your-deployed-backend-url",
       pollIntervalMs: 3000,
       historyLimit: 60
   };
   ```
   *(Visitors can also test another backend URL using `?api=https://...` in the browser URL.)*
2. Push to `main`. The GitHub Actions workflow `.github/workflows/deploy-pages.yml` automatically deploys `docs/` to GitHub Pages.
3. Anyone with the GitHub Pages link can view live readings, historical charts, blockage status, and gateway/ESP32 online status without logging in. When the gateway is offline, the dashboard displays the last stored reading with an **OFFLINE / LAST STORED** banner.

---

## 6. Cloud Backend Deployment (Docker)

Deploy `backend/Dockerfile` to any Docker-capable cloud host (e.g., **Render**, **Railway**, **Fly.io**, or a cloud VM) with a managed PostgreSQL database:

1. Create a managed PostgreSQL instance and copy its JDBC URL (`jdbc:postgresql://<host>:<port>/<db>`).
2. Deploy `backend/` as a Docker Web Service using `backend/Dockerfile`.
3. Set environment variables on the cloud host:
   - `SPRING_DATASOURCE_URL`
   - `SPRING_DATASOURCE_USERNAME`
   - `SPRING_DATASOURCE_PASSWORD`
   - `FLOWMIND_DEVICE_API_KEY`
   - `FLOWMIND_CORS_ALLOWED_ORIGINS` (your GitHub Pages origin, e.g. `https://roshini-ev.github.io`)
4. Verify `GET https://<your-backend>/api/v1/health` returns `{"status":"UP","database":"UP"}`.

---

## Troubleshooting

### COM Port Issues
- **Port busy / failed to open:** Close Arduino IDE Serial Monitor, PuTTY, and the JavaFX desktop app before starting the gateway.
- **No COM port detected:** Check Device Manager → *Ports (COM & LPT)*. Install CP210x or CH340 USB-to-UART drivers and use a data-capable USB cable.

### Docker Issues
- **Backend cannot connect to Postgres:** Wait for `postgres` healthcheck (`docker compose ps`) and verify `.env` credentials match.
- **Port 8080 already in use:** Change `BACKEND_PORT` in `.env` (e.g., `8081`).

### Checking Gateway & Cloud Connection Status
- **Backend health:** `curl http://localhost:8080/api/v1/health`
- **Latest snapshot & gateway status:** `curl http://localhost:8080/api/v1/status`
