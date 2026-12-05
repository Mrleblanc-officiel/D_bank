#!/usr/bin/env bash
# Exécute le moteur de benchmark gRPC en ligne de commande (saisie masquée du mot de passe).
# Usage : ./scripts/run-benchmark-cli.sh <hote_serveur> <identifiant> <scenario> [options]

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

check_jdk21
ensure_runtime_classpath "benchmark-core"

exec "$JAVA_BIN" -cp "$RUNTIME_CP" com.banque.benchmark.core.cli.BenchmarkCli "$@"
