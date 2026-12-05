#!/usr/bin/env bash
# Initialise les utilisateurs et comptes de démonstration H2 (arrêt obligatoire du serveur avant exécution).
# Usage recommandé (saisie masquée) : ./scripts/seed-demo.sh

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

check_jdk21
ensure_runtime_classpath "bank-server"

exec "$JAVA_BIN" -cp "$RUNTIME_CP" com.banque.db.SeedDemoData "$@"
