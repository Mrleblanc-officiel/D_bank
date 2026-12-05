#!/usr/bin/env bash
# Fonctions communes aux scripts Bash de DAOBANK (Ubuntu / Linux / macOS)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

resolve_java_bin() {
    if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
        echo "${JAVA_HOME}/bin/java"
    elif command -v java >/dev/null 2>&1; then
        command -v java
    else
        echo "ERREUR : Java introuvable. Installez JDK 21 (ex. sudo apt install openjdk-21-jdk) ou définissez JAVA_HOME." >&2
        exit 1
    fi
}

check_jdk21() {
    local java_bin
    java_bin="$(resolve_java_bin)"
    local ver_line major=""
    ver_line="$("$java_bin" -version 2>&1 | head -n 1)"
    if [[ "$ver_line" =~ \"([0-9]+) ]]; then
        major="${BASH_REMATCH[1]}"
    fi
    if ! [[ "$major" =~ ^[0-9]+$ ]] || (( major < 21 )); then
        echo "ERREUR : JDK 21 ou supérieur requis (version détectée : $ver_line)." >&2
        echo "Sous Ubuntu : sudo apt update && sudo apt install -y openjdk-21-jdk" >&2
        exit 1
    fi
    JAVA_BIN="$java_bin"
    export JAVA_BIN
}

ensure_mvnw_executable() {
    if [[ ! -f "$REPO_ROOT/mvnw" ]]; then
        echo "ERREUR : Maven Wrapper (mvnw) introuvable à la racine $REPO_ROOT." >&2
        exit 1
    fi
    chmod +x "$REPO_ROOT/mvnw"
}

# Construit le module ciblé et génère target/runtime.cp si nécessaire
ensure_runtime_classpath() {
    local module="$1"
    local cp_file="$REPO_ROOT/$module/target/runtime.cp"
    local jar_file="$REPO_ROOT/$module/target/${module}-1.0-SNAPSHOT.jar"

    ensure_mvnw_executable
    if [[ ! -f "$jar_file" ]]; then
        echo "Compilation initiale du module '$module' (et de ses dépendances)..."
        "$REPO_ROOT/mvnw" -B -q -pl "$module" -am -DskipTests package
    fi
    if [[ ! -f "$cp_file" || "$REPO_ROOT/$module/pom.xml" -nt "$cp_file" || "$REPO_ROOT/pom.xml" -nt "$cp_file" ]]; then
        "$REPO_ROOT/mvnw" -B -q -pl "$module" dependency:build-classpath -Dmdep.includeScope=runtime -Dmdep.outputFile="$cp_file"
    fi
    RUNTIME_CP="$(cat "$cp_file"):$jar_file"
    export RUNTIME_CP
}
