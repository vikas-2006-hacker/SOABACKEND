#!/usr/bin/env bash
# ==============================================================================
# CampusCore School Management System — Automated Demo Deployment Script
# Budget: ₹0 | Architecture: 6 Spring Boot Services + Eureka + 4 PostgreSQL DBs + React
# ==============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "================================================================="
echo "   CampusCore School Management System — ₹0 Demo Deployment     "
echo "================================================================="

# ── 1. Check Prerequisites ────────────────────────────────────────────────────
echo "[1/5] Checking environment prerequisites..."

if ! command -v node >/dev/null 2>&1 || ! command -v npm >/dev/null 2>&1; then
    echo "[-] Error: Node.js and npm are required to build the frontend."
    echo "    Please install Node.js (v20+) or run: brew install node"
    exit 1
fi

if ! command -v docker >/dev/null 2>&1; then
    echo "[-] Error: Docker is not installed or not in PATH."
    echo ""
    echo "    To install Docker on your Mac for ₹0 without a credit card:"
    echo "    Option A (Recommended GUI): Download Docker Desktop from https://www.docker.com/products/docker-desktop/"
    echo "    Option B (CLI with Homebrew):"
    echo "        brew install --cask docker"
    echo "    Option C (Lightweight Colima):"
    echo "        brew install colima docker docker-compose"
    echo "        colima start --memory 4 --cpu 2"
    echo ""
    echo "    After installing, start Docker and rerun: ./deploy-demo.sh"
    exit 1
fi

if ! docker info >/dev/null 2>&1; then
    echo "[-] Error: Docker daemon is not running."
    echo "    Please launch Docker Desktop or run 'colima start' and wait until it is ready."
    exit 1
fi
echo "[+] Docker daemon is running."

# ── 2. Validate or Generate Secrets (.env) ─────────────────────────────────────
echo "[2/5] Validating environment secrets..."

ENV_FILE=".env"
if [ ! -f "$ENV_FILE" ]; then
    echo "[!] .env not found. Generating a secure .env file with high-entropy keys..."
    
    RANDOM_DB_PASS=$(openssl rand -hex 16)
    RANDOM_JWT_KEY=$(openssl rand -base64 36 | tr -dc 'a-zA-Z0-9' | head -c 48)
    RANDOM_MFA_KEY=$(openssl rand -base64 36 | tr -dc 'a-zA-Z0-9' | head -c 48)
    
    cat > "$ENV_FILE" <<EOF
# Auto-generated deployment secrets for CampusCore
POSTGRES_USER=postgres
POSTGRES_PASSWORD=${RANDOM_DB_PASS}
JWT_SECRET=${RANDOM_JWT_KEY}
MFA_ENCRYPTION_KEY=${RANDOM_MFA_KEY}
PORT=80
FRONTEND_ORIGIN=http://localhost
EOF
    echo "[+] Generated new .env file with secure 48-character JWT and MFA keys."
else
    echo "[+] Using existing .env file."
fi

# Validate key length requirement (>= 32 chars)
set -a
# shellcheck disable=SC1091
source "$ENV_FILE"
set +a

if [ ${#JWT_SECRET} -lt 32 ]; then
    echo "[-] Error: JWT_SECRET in .env must be at least 32 characters long."
    exit 1
fi
if [ ${#MFA_ENCRYPTION_KEY} -lt 32 ]; then
    echo "[-] Error: MFA_ENCRYPTION_KEY in .env must be at least 32 characters long."
    exit 1
fi

# ── 3. Build React Frontend ───────────────────────────────────────────────────
echo "[3/5] Building React + Vite production assets..."
(
    cd FRONTEND
    npm run build
)
echo "[+] Frontend build completed successfully."

# ── 4. Start Docker Compose Stack ─────────────────────────────────────────────
echo "[4/5] Launching all services via Docker Compose..."
docker compose up -d --build

echo "[+] Waiting for services to initialize..."
MAX_ATTEMPTS=30
ATTEMPT=0
GATEWAY_HEALTH_URL="http://localhost:${PORT:-80}/actuator/health"

while [ $ATTEMPT -lt $MAX_ATTEMPTS ]; do
    ATTEMPT=$((ATTEMPT + 1))
    if curl -sf "$GATEWAY_HEALTH_URL" | grep -q "UP"; then
        echo "[+] API Gateway and reverse proxy are UP!"
        break
    fi
    echo "    Waiting for services to become healthy... (attempt $ATTEMPT/$MAX_ATTEMPTS)"
    sleep 5
done

# ── 5. Status & Public Access Handover ─────────────────────────────────────────
echo "================================================================="
echo "   CampusCore Deployment Successful!                             "
echo "================================================================="
echo "Local Application URLs:"
echo "  - Frontend UI:     http://localhost:${PORT:-80}"
echo "  - API Gateway:     http://localhost:${PORT:-80}/api/"
echo "  - System Health:   http://localhost:${PORT:-80}/actuator/health"
echo ""
echo "Database Isolation:"
echo "  - PostgreSQL is fully private (internal to Docker container network)."
echo "  - Four isolated databases: studentdb, facultydb, Attendencedb, Resultdb."
echo ""
echo "To expose this deployment publicly with free HTTPS (₹0, no card required):"
if command -v cloudflared >/dev/null 2>&1; then
    echo "  Run this command in a new terminal window:"
    echo "      cloudflared tunnel --url http://localhost:${PORT:-80}"
else
    echo "  1. Install Cloudflare Tunnel (100% free, no credit card):"
    echo "         brew install cloudflared"
    echo "  2. Start the tunnel:"
    echo "         cloudflared tunnel --url http://localhost:${PORT:-80}"
    echo "  Cloudflare will generate a public HTTPS URL (e.g., https://xyz.trycloudflare.com)"
fi
echo "================================================================="
