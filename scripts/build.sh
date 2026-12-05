#!/usr/bin/env bash
# Compile et installe tous les modules DAOBANK avec Maven Wrapper.
# Usage : ./scripts/build.sh [--skip-tests]

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/_common.sh"

check_jdk21
ensure_mvnw_executable

EXTRA_ARGS=()
for arg in "$@"; do
    case "$arg" in
        --skip-tests) EXTRA_ARGS+=("-DskipTests") ;;
        -h|--help)
            echo "Usage : ./scripts/build.sh [--skip-tests]"
            exit 0
            ;;
        *) EXTRA_ARGS+=("$arg") ;;
    esac
done

echo "=== DAOBANK : compilation et tests via Maven Wrapper ==="
"$REPO_ROOT/mvnw" -B clean install "${EXTRA_ARGS[@]}"
