# CampusCore — Zero-Cost (₹0) Production-Style Deployment Guide

This guide documents how to deploy the **CampusCore School Management System** preserving its entire microservices architecture with a strict **₹0 hosting budget** and **zero credit card requirement**.

---

## 1. Architecture Overview

```
                      [ Public HTTPS Internet Traffic ]
                                      │
                                      ▼
                        [ Cloudflare Quick Tunnel ]  (Free, no card)
                                      │  HTTP :80
                                      ▼
                      [ Nginx Reverse Proxy Container ]
                                      │
                 ┌────────────────────┴────────────────────┐
                 │                                         │
                 ▼                                         ▼
         React 19 SPA (Static)                   API Gateway (:8080)
         (Vite build in FRONTEND/dist)                     │
                                                           │ (Eureka Routing)
                 ┌─────────────────────────────────────────┼─────────────────────────┐
                 │                                         │                         │
                 ▼                                         ▼                         ▼
        Student Service (:8082)                  Faculty Service (:8085)     Attendance (:8083) / Results (:8084)
                 │                                         │                         │
                 └─────────────────────────┬───────────────┴─────────────────────────┘
                                           │
                                           ▼
                            PostgreSQL Engine (:5432 Private)
                             ├── studentdb
                             ├── facultydb
                             ├── Attendencedb
                             └── Resultdb
```

### Key Security & Isolation Principles
- **No Direct Port Exposure**: All backend microservices (`8082`, `8085`, `8083`, `8084`), Eureka (`8761`), and PostgreSQL (`5432`) are kept strictly private inside Docker's internal `campuscore-net` network.
- **Single Public Port**: Only the Nginx reverse proxy listens on host port `80`.
- **Zero Hardcoded Credentials**: Database passwords, JWT signing keys, and faculty MFA encryption keys are passed dynamically from `.env`.
- **Schema Validation Maintained**: Spring Boot production profiles retain `ddl-auto=validate`. Schemas and constraints are initialized automatically on database creation via `docker/postgres/init-databases.sql`.

---

## 2. Prerequisites & Installation on macOS

Because Docker is not currently installed on your Mac, choose one of the following two free options to install it:

### Option A: Docker Desktop for Mac (Recommended - GUI)
1. Download Docker Desktop (Apple Silicon) from [docker.com/products/docker-desktop](https://www.docker.com/products/docker-desktop/).
2. Drag and drop Docker to your Applications folder and launch it once to complete system setup.

### Option B: Homebrew CLI Installation
```bash
brew install --cask docker
```

*(Alternative lightweight CLI runtime without Docker Desktop:)*
```bash
brew install colima docker docker-compose
colima start --memory 4 --cpu 2
```

### Optional: Cloudflare Tunnel (For Free Public HTTPS)
```bash
brew install cloudflared
```

---

## 3. Quick Start Deployment (One Command)

1. Navigate to the repository root:
   ```bash
   cd /Users/ganugulanagavenkatavikas/Desktop/Soaproject
   ```
2. Execute the automated deployment script:
   ```bash
   ./deploy-demo.sh
   ```
   *The script will automatically build the React production bundle, generate secure random secrets in `.env`, and launch all containers in proper dependency order.*

---

## 4. Manual Step-by-Step Deployment

If you prefer running commands manually:

### Step 1: Configure Environment Secrets
Create `.env` from the provided example template:
```bash
cp .env.production.example .env
```
Generate secure 32+ character keys for `JWT_SECRET` and `MFA_ENCRYPTION_KEY`:
```bash
# Generate random 48-char keys
openssl rand -base64 36
```
Edit `.env` and set:
- `POSTGRES_USER=postgres`
- `POSTGRES_PASSWORD=<your-secure-password>`
- `JWT_SECRET=<min-32-chars-key>`
- `MFA_ENCRYPTION_KEY=<min-32-chars-key>`
- `PORT=80`
- `FRONTEND_ORIGIN=http://localhost`

### Step 2: Build the React Frontend
```bash
cd FRONTEND
npm run build
cd ..
```

### Step 3: Start Docker Compose
```bash
docker compose up -d --build
```

### Step 4: Verify Service Health
```bash
# Check status of all containers
docker compose ps

# Check unified API Gateway health
curl -s http://localhost:80/actuator/health
```

---

## 5. Exposing Publicly via Cloudflare Quick Tunnel (₹0)

To share your demo with anyone on the internet over secure HTTPS without opening router ports or buying a domain:

```bash
cloudflared tunnel --url http://localhost:80
```

Cloudflare will output a public HTTPS URL:
```text
+--------------------------------------------------------------------------------------------+
|  Your quick Tunnel has been created! Visit it at:                                          |
|  https://campuscore-demo-random-id.trycloudflare.com                                       |
+--------------------------------------------------------------------------------------------+
```

Anyone visiting that link will access your React frontend and API Gateway securely over HTTPS.

> [!NOTE]
> When using a public Cloudflare Tunnel URL, update `FRONTEND_ORIGIN` in `.env` to match your tunnel URL (e.g. `https://campuscore-demo-random-id.trycloudflare.com`) and run `docker compose up -d` so the API Gateway's CORS allowlist permits requests from that domain.

---

## 6. Service Management & Data Maintenance

### Viewing Logs
```bash
# View all logs in real-time
docker compose logs -f

# View logs for a specific microservice
docker compose logs -f student-service
docker compose logs -f faculty-service
docker compose logs -f eureka-server
```

### Stopping and Restarting
```bash
# Stop containers (preserves database data)
docker compose down

# Restart containers
docker compose up -d
```

### Database Persistence & Backups
All database tables and demo records are stored in the persistent Docker volume `campuscore_postgres_data`.

To export a full database backup:
```bash
docker exec -t campuscore-postgres pg_dumpall -c -U postgres > backup_campuscore.sql
```

To restore from a backup:
```bash
cat backup_campuscore.sql | docker exec -i campuscore-postgres psql -U postgres
```

---

## 7. Troubleshooting

| Symptom | Cause | Solution |
| :--- | :--- | :--- |
| `docker command not found` | Docker engine is not installed or running. | Install Docker Desktop via `brew install --cask docker` or launch the Docker app. |
| Port 80 is already in use | Local web server (Apache/Nginx/Mac) occupying port 80. | Change `PORT=8088` in `.env` and access at `http://localhost:8088`. |
| `JWT_SECRET must contain at least 32 characters` | `JWT_SECRET` in `.env` is shorter than 32 characters. | Generate a 48-character key using `openssl rand -base64 36` and update `.env`. |
| Service fails with `Schema-validation: missing table` | Database tables were not initialized. | Ensure `./docker/postgres/init-databases.sql` was mounted when the PostgreSQL container was created. |
| Eureka registry is empty | Services are still completing startup. | Allow 30–45 seconds for all Spring Boot services to complete startup and register with Eureka. |
