#!/usr/bin/env bash
# Démarre le client bancaire JavaFX DAOBANK.
# Usage : ./scripts/start-client.sh [hote_serveur] [port]

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    echo "Usage : ./scripts/start-client.sh [hote_serveur] [port]"
    echo "Exemple distant (serveur Windows 11) : ./scripts/start-client.sh 192.168.1.20"
    exit 0
fi

check_jdk21
ensure_mvnw_executable

if [[ -n "${1:-}" ]]; then
    export BANK_HOST="$1"
fi
if [[ -n "${2:-}" ]]; then
    export BANK_PORT="$2"
fi

echo "Démarrage du client JavaFX DAOBANK (cible : ${BANK_HOST:-localhost}:${BANK_PORT:-50051})..."
if [[ ! -f "$REPO_ROOT/bank-proto/target/bank-proto-1.0-SNAPSHOT.jar" ]]; then
    "$REPO_ROOT/mvnw" -B -q -pl bank-proto -DskipTests install
fi
exec "$REPO_ROOT/mvnw" -B -pl bank-client javafx:run
