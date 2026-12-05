#!/usr/bin/env bash
# Démarre le serveur bancaire gRPC DAOBANK (port par défaut : 50051).
# Usage : ./scripts/start-server.sh [port]

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    echo "Usage : ./scripts/start-server.sh [port]"
    exit 0
fi

check_jdk21
ensure_runtime_classpath "bank-server"

if [[ -n "${1:-}" ]]; then
    export BANK_PORT="$1"
fi

exec "$JAVA_BIN" -cp "$RUNTIME_CP" com.banque.BankServer
