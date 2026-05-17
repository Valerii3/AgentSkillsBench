#!/usr/bin/env bash
# Reproduce https://github.com/openai/codex/issues/18526 across multiple
# @openai/codex CLI versions and models. For each (version, model) pair, runs
#     codex exec "Say hello world"
# in a fresh Docker container, captures the rollout jsonl, and writes a per-
# trial result.json. Then prints a comparison table.
#
# Usage:
#     export OPENAI_API_KEY=sk-...
#     ./run_repro.sh                       # all default versions x models
#     ./run_repro.sh --versions 0.130.0 --models gpt-5.4
#
# Requires: docker, jq, python3, OPENAI_API_KEY env var.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
OUT_ROOT="$HERE/out"
PROMPT="Say hello world"

VERSIONS=(0.128.0 0.129.0 0.130.0)
MODELS=(gpt-5.4 gpt-5.4-mini)

while [[ $# -gt 0 ]]; do
    case "$1" in
        --versions) shift; VERSIONS=(); while [[ $# -gt 0 && "$1" != --* ]]; do VERSIONS+=("$1"); shift; done ;;
        --models)   shift; MODELS=();   while [[ $# -gt 0 && "$1" != --* ]]; do MODELS+=("$1");   shift; done ;;
        --prompt)   shift; PROMPT="$1"; shift ;;
        -h|--help)
            grep '^#' "$0" | sed 's/^# \{0,1\}//' | head -20
            exit 0 ;;
        *) echo "unknown arg: $1" >&2; exit 2 ;;
    esac
done

: "${OPENAI_API_KEY:?must set OPENAI_API_KEY in env}"

command -v docker >/dev/null || { echo "docker required" >&2; exit 1; }
command -v jq     >/dev/null || { echo "jq required"     >&2; exit 1; }

mkdir -p "$OUT_ROOT"

build_image() {
    local v="$1" tag="codex-repro:$v"
    if docker image inspect "$tag" >/dev/null 2>&1; then
        echo "[build] $tag already exists, skipping"
        return
    fi
    echo "[build] $tag"
    docker build \
        --build-arg "CODEX_VERSION=$v" \
        -f "$HERE/Dockerfile.codex" \
        -t "$tag" \
        "$HERE" >&2
}

run_trial() {
    local v="$1" model="$2"
    local out_dir="$OUT_ROOT/$v/$model"
    mkdir -p "$out_dir"
    local sessions_mount="$out_dir/sessions"
    mkdir -p "$sessions_mount"

    # Per the official Codex CLI, ~/.codex/sessions/ stores rollout JSONLs.
    # We bind-mount our trial dir there so the artifact lands on host.
    # The auth.json gets written into ~/.codex (in-container only) by
    # `codex login --with-api-key`.
    local cmd
    cmd=$(cat <<INNER
set -e
mkdir -p \$HOME/.codex
echo "\$OPENAI_API_KEY" | codex login --with-api-key >/dev/null
codex exec --dangerously-bypass-approvals-and-sandbox \\
    --model "$model" \\
    -c model_verbosity=medium \\
    "$PROMPT" 2>&1 | tee /tmp/codex.out
INNER
)

    echo "[run]   version=$v model=$model"
    set +e
    docker run --rm \
        -e OPENAI_API_KEY \
        -v "$sessions_mount:/home/dev/.codex/sessions" \
        "codex-repro:$v" \
        bash -lc "$cmd" \
        > "$out_dir/codex.out" 2>&1
    local rc=$?
    set -e

    # Find the rollout jsonl just produced.
    local jsonl
    jsonl=$(find "$sessions_mount" -name "*.jsonl" -type f | head -n1 || true)

    if [[ -z "$jsonl" ]]; then
        echo "  ! no rollout jsonl produced (rc=$rc) — see $out_dir/codex.out"
        jq -n --arg version "$v" --arg model "$model" --argjson rc "$rc" \
            '{version:$version, model:$model, exit_code:$rc, error:"no rollout jsonl"}' \
            > "$out_dir/result.json"
        return
    fi

    # Extract the LAST total_token_usage event from the rollout jsonl.
    local result
    result=$(jq -s --arg version "$v" --arg model "$model" --argjson rc "$rc" '
        map(select(.payload.type == "token_count"))
        | last
        | .payload.info.total_token_usage as $t
        | {
            version: $version,
            model:   $model,
            exit_code: $rc,
            input_tokens:        ($t.input_tokens // 0),
            cached_input_tokens: ($t.cached_input_tokens // 0),
            fresh_input_tokens:  (($t.input_tokens // 0) - ($t.cached_input_tokens // 0)),
            output_tokens:       ($t.output_tokens // 0),
            reasoning_output_tokens: ($t.reasoning_output_tokens // 0),
            total_tokens:        ($t.total_tokens // 0)
          }
    ' <(grep '"type":"token_count"' "$jsonl"))

    # Also count "steps" = number of function_call events in the rollout.
    local steps
    steps=$(grep -c '"type":"function_call"' "$jsonl" || true)
    result=$(jq --argjson steps "$steps" '. + {function_call_steps:$steps}' <<<"$result")

    echo "$result" | tee "$out_dir/result.json"
}

echo "== Building images =="
for v in "${VERSIONS[@]}"; do build_image "$v"; done

echo "== Running trials =="
for v in "${VERSIONS[@]}"; do
    for m in "${MODELS[@]}"; do
        run_trial "$v" "$m" || true
    done
done

echo "== Summary =="
python3 "$HERE/parse_results.py" "$OUT_ROOT"