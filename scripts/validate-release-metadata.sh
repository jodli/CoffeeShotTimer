#!/bin/bash
# Validate CHANGELOG.md [Unreleased] extraction and Play Store whatsnew/* limits.
# Mirrors the release-note checks in .github/workflows/cd.yml so blockers fail on PRs.
#
# Environment variables (optional):
#   BASE_SHA  Base commit SHA for pull_request diffs to detect release-bearing changes.

set -euo pipefail

CHANGELOG_FILE="CHANGELOG.md"
WHATSNEW_DIR="whatsnew"
MAX_CHARS=500

if [[ ! -f "$CHANGELOG_FILE" ]]; then
    echo "ERROR: $CHANGELOG_FILE not found." >&2
    exit 1
fi

if ! grep -q '^## \[Unreleased\]' "$CHANGELOG_FILE"; then
    echo "ERROR: $CHANGELOG_FILE is missing a '## [Unreleased]' section." >&2
    exit 1
fi

# Extract bullet items under [Unreleased] (heading-only sections without bullets count as empty)
unreleased_bullets=$(
    awk '
        BEGIN { p = 0 }
        /^## \[/ {
            if (p == 1) exit
            if ($0 ~ /^## \[Unreleased\]/) p = 1
            next
        }
        p == 1 && /^[[:space:]]*-[[:space:]]+/ { print }
    ' "$CHANGELOG_FILE"
)

# Check whether changed files include anything outside cd.yml's paths-ignore
is_release_bearing_change() {
    if [[ -z "${BASE_SHA:-}" ]]; then
        return 0
    fi

    local changed_files
    changed_files=$(git diff --name-only "$BASE_SHA"...HEAD)
    if [[ -z "$changed_files" ]]; then
        return 1
    fi

    while IFS= read -r file; do
        case "$file" in
            docs/*|.github/*|.kiro/*|.impeccable/*|.claude/*)
                continue
                ;;
            */*.md)
                return 0
                ;;
            *.md)
                continue
                ;;
            *)
                return 0
                ;;
        esac
    done <<< "$changed_files"

    return 1
}

if [[ -n "$unreleased_bullets" ]]; then
    extracted=$(./scripts/extract-whatsnew.sh unreleased "$MAX_CHARS")
    if [[ -z "$extracted" ]]; then
        echo "ERROR: scripts/extract-whatsnew.sh produced empty output for [Unreleased]." >&2
        exit 1
    fi

    extracted_chars=$(printf '%s\n' "$extracted" | wc -m | tr -d ' ')
    if (( extracted_chars > MAX_CHARS )); then
        echo "ERROR: Extracted [Unreleased] whatsnew is $extracted_chars chars (max $MAX_CHARS)." >&2
        exit 1
    fi
    echo "OK: [Unreleased] whatsnew extraction succeeded ($extracted_chars/$MAX_CHARS chars)."
else
    if is_release_bearing_change; then
        echo "ERROR: CHANGELOG.md [Unreleased] has no entries on a release-bearing PR (cd.yml will fail on merge)." >&2
        exit 1
    fi
    echo "INFO: [Unreleased] has no entries on a non-release-bearing PR; skipping extraction."
fi

# Validate all committed whatsnew/* files stay within Play Store's 500-char limit (including trailing newline)
if [[ -d "$WHATSNEW_DIR" ]]; then
    shopt -s nullglob
    whatsnew_files=("$WHATSNEW_DIR"/whatsnew-*)
    shopt -u nullglob

    if (( ${#whatsnew_files[@]} == 0 )); then
        echo "ERROR: No whatsnew-* files found in $WHATSNEW_DIR/." >&2
        exit 1
    fi

    for file in "${whatsnew_files[@]}"; do
        if [[ ! -s "$file" ]]; then
            echo "ERROR: $file is empty." >&2
            exit 1
        fi
        char_count=$(wc -m < "$file" | tr -d ' ')
        if (( char_count > MAX_CHARS )); then
            echo "ERROR: $file is $char_count chars (max $MAX_CHARS including trailing newline)." >&2
            exit 1
        fi
        echo "OK: $file ($char_count/$MAX_CHARS chars)."
    done
fi
