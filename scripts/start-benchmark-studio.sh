#!/usr/bin/env bash
# Démarre l'application indépendante DAOBANK Benchmark Studio (benchmark-ui).
# Usage : ./scripts/start-benchmark-studio.sh

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    echo "Usage : ./scripts/start-benchmark-studio.sh"
    exit 0
fi

check_jdk21
ensure_mvnw_executable

echo "Démarrage de DAOBANK Benchmark Studio..."
if [[ ! -f "$REPO_ROOT/benchmark-core/target/benchmark-core-1.0-SNAPSHOT.jar" ]]; then
    "$REPO_ROOT/mvnw" -B -q -pl benchmark-core -am -DskipTests install
fi
exec "$REPO_ROOT/mvnw" -B -pl benchmark-ui javafx:run
