#!/usr/bin/env bash
set -euo pipefail

# Runs TLC against MessageReplacement.tla using a pinned, SHA-256-verified
# tla2tools.jar v1.7.4 (TLC 2.19). Leaves no state files in the repository.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MODEL_DIR="$SCRIPT_DIR/../model"
SPEC_FILE="$MODEL_DIR/MessageReplacement.tla"
CFG_FILE="$MODEL_DIR/MessageReplacement.cfg"

TLA_VERSION="v1.7.4"
TLA_URL="https://github.com/tlaplus/tlaplus/releases/download/${TLA_VERSION}/tla2tools.jar"
TLA_SHA256="936a262061c914694dfd669a543be24573c45d5aa0ff20a8b96b23d01e050e88"
CACHE_DIR="${XDG_CACHE_HOME:-$HOME/.cache}/kor-converter-tla/${TLA_VERSION}"
DEFAULT_JAR="${CACHE_DIR}/tla2tools.jar"

INVARIANT_FILTER=""
CONTINUE_ON_ERROR=0

usage() {
    cat <<EOF
Usage: $(basename "$0") [options]

Options:
  --config FILE          Use an alternate TLC .cfg file (default: model/MessageReplacement.cfg)
  --invariant NAME       Check only a single invariant (useful for isolating one property)
  --continue             Pass -continue to TLC so it checks remaining states after a violation
  -h, --help             Show this help

Environment:
  TLA2TOOLS              Path to an existing tla2tools.jar (skips download; SHA-256 not enforced)
  JAVA                   Path to java binary (default: java on PATH)
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --config)
            CFG_FILE="$2"
            shift 2
            ;;
        --invariant)
            INVARIANT_FILTER="$2"
            shift 2
            ;;
        --continue)
            CONTINUE_ON_ERROR=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "Unknown argument: $1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

JAVA_BIN="${JAVA:-java}"
if ! command -v "$JAVA_BIN" >/dev/null 2>&1; then
    echo "Error: Java runtime not found (set JAVA or add java to PATH)." >&2
    exit 2
fi

if [[ -n "${TLA2TOOLS:-}" ]]; then
    JAR="$TLA2TOOLS"
    if [[ ! -f "$JAR" ]]; then
        echo "Error: TLA2TOOLS file does not exist: $JAR" >&2
        exit 2
    fi
else
    JAR="$DEFAULT_JAR"
    if [[ ! -f "$JAR" ]]; then
        mkdir -p "$CACHE_DIR"
        echo "Downloading tla2tools.jar ${TLA_VERSION} to ${JAR}..." >&2
        curl -fsSL "$TLA_URL" -o "${JAR}.tmp"
        mv "${JAR}.tmp" "$JAR"
    fi
    if ! echo "${TLA_SHA256}  ${JAR}" | sha256sum -c --status -; then
        echo "Error: SHA-256 mismatch for ${JAR} (expected ${TLA_SHA256})." >&2
        exit 2
    fi
fi

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/kor-tla-XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT

cp "$SPEC_FILE" "$WORK_DIR/MessageReplacement.tla"

if [[ -n "$INVARIANT_FILTER" ]]; then
    awk '/^INVARIANTS/{exit} {print}' "$CFG_FILE" > "$WORK_DIR/MessageReplacement.cfg"
    printf '\nINVARIANTS\n    %s\n' "$INVARIANT_FILTER" >> "$WORK_DIR/MessageReplacement.cfg"
else
    cp "$CFG_FILE" "$WORK_DIR/MessageReplacement.cfg"
fi

TLC_ARGS=(
    -cleanup
    -workers 1
    -metadir "$WORK_DIR/states"
    -config "$WORK_DIR/MessageReplacement.cfg"
)
if [[ "$CONTINUE_ON_ERROR" -eq 1 ]]; then
    TLC_ARGS+=(-continue)
fi
TLC_ARGS+=("$WORK_DIR/MessageReplacement.tla")

exec "$JAVA_BIN" -XX:+UseParallelGC -cp "$JAR" tlc2.TLC "${TLC_ARGS[@]}"
