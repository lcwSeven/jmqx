#!/usr/bin/env bash
set -euo pipefail

# Freeze a bilingual documentation snapshot under website/assets/docs/versions/<version-id>/.
# Usage: ./scripts/docs/snapshot-version.sh <version-id> [git-ref] [--set-default]

usage() {
  echo "Usage: $0 <version-id> [git-ref] [--set-default]" >&2
  exit 1
}

if [[ $# -lt 1 ]]; then
  usage
fi

VERSION_ID="$1"
shift

GIT_REF=""
SET_DEFAULT="false"

for arg in "$@"; do
  case "$arg" in
    --set-default)
      SET_DEFAULT="true"
      ;;
    -h|--help)
      usage
      ;;
    *)
      if [[ -z "$GIT_REF" ]]; then
        GIT_REF="$arg"
      else
        echo "Error: unexpected argument '$arg'" >&2
        usage
      fi
      ;;
  esac
done

if [[ ! "$VERSION_ID" =~ ^[a-zA-Z0-9._-]+$ ]]; then
  echo "Error: invalid version-id '$VERSION_ID'" >&2
  exit 1
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DOCS_ROOT="${REPO_ROOT}/website/assets/docs"
TARGET_DIR="${DOCS_ROOT}/versions/${VERSION_ID}"
VERSIONS_FILE="${DOCS_ROOT}/versions.js"

CHAPTER_FILES=(
  "chapters-start.js"
  "chapters-protocol.js"
  "chapters-security.js"
  "chapters-rules.js"
  "chapters-ops.js"
  "chapters-tuning.js"
  "en/chapters-start.js"
  "en/chapters-protocol.js"
  "en/chapters-security.js"
  "en/chapters-rules.js"
  "en/chapters-ops.js"
  "en/chapters-tuning.js"
)

mkdir -p "${TARGET_DIR}" "${TARGET_DIR}/en"

if [[ -n "$GIT_REF" ]]; then
  echo "Extracting snapshot '${VERSION_ID}' from git ref '${GIT_REF}'..."
  for rel in "${CHAPTER_FILES[@]}"; do
    git -C "${REPO_ROOT}" show "${GIT_REF}:website/assets/docs/${rel}" > "${TARGET_DIR}/${rel}"
  done
else
  echo "Copying snapshot '${VERSION_ID}' from working tree..."
  for rel in "${CHAPTER_FILES[@]}"; do
    cp "${DOCS_ROOT}/${rel}" "${TARGET_DIR}/${rel}"
  done
fi

for rel in "${CHAPTER_FILES[@]}"; do
  if [[ ! -s "${TARGET_DIR}/${rel}" ]]; then
    echo "Error: extracted file '${TARGET_DIR}/${rel}' is missing or empty" >&2
    exit 1
  fi
done

if command -v node >/dev/null 2>&1; then
  for rel in "${CHAPTER_FILES[@]}"; do
    node --check "${TARGET_DIR}/${rel}"
  done
  echo "Syntax check passed for all ${#CHAPTER_FILES[@]} chapter files."
else
  echo "Warning: node not found; skipped syntax check." >&2
fi

RESOLVED_REF="${GIT_REF:-${VERSION_ID}}"
if [[ -f "${VERSIONS_FILE}" ]]; then
  python3 - "${VERSIONS_FILE}" "${VERSION_ID}" "${RESOLVED_REF}" "${SET_DEFAULT}" <<'PY'
import re
import sys
from pathlib import Path

versions_path = Path(sys.argv[1])
version_id = sys.argv[2]
git_ref = sys.argv[3]
set_default = sys.argv[4] == "true"

text = versions_path.read_text(encoding="utf-8")

default_match = re.search(r'export const DEFAULT_VERSION = "([^"]+)";', text)
if not default_match:
    raise SystemExit("Could not parse DEFAULT_VERSION in versions.js")
default_version = default_match.group(1)

array_match = re.search(r'export const DOCS_VERSIONS = \[(.*)\];', text, re.S)
if not array_match:
    raise SystemExit("Could not parse DOCS_VERSIONS in versions.js")

entry_pattern = re.compile(r'\{([^{}]|\{[^{}]*\})*\}', re.S)
entries = []
for m in entry_pattern.finditer(array_match.group(1)):
    raw = m.group(0)
    id_m = re.search(r'id:\s*"([^"]+)"', raw)
    short_m = re.search(r'shortLabel:\s*"([^"]+)"', raw)
    base_m = re.search(r'basePath:\s*"([^"]+)"', raw)
    status_m = re.search(r'status:\s*"([^"]+)"', raw)
    ref_m = re.search(r'gitRef:\s*"([^"]+)"', raw)
    en_m = re.search(r'"en-US":\s*"([^"]+)"', raw)
    zh_m = re.search(r'"zh-CN":\s*"([^"]+)"', raw)
    if not all([id_m, short_m, base_m, status_m, ref_m, en_m, zh_m]):
        raise SystemExit(f"Could not parse entry: {raw}")
    entries.append({
        "id": id_m.group(1),
        "en": en_m.group(1),
        "zh": zh_m.group(1),
        "shortLabel": short_m.group(1),
        "basePath": base_m.group(1),
        "status": status_m.group(1),
        "gitRef": ref_m.group(1),
    })

existing = next((e for e in entries if e["id"] == version_id), None)
if existing is None:
    new_entry = {
        "id": version_id,
        "en": version_id,
        "zh": version_id,
        "shortLabel": version_id,
        "basePath": f"./docs/versions/{version_id}",
        "status": "latest" if set_default else "archived",
        "gitRef": git_ref,
    }
    if set_default:
        entries.insert(0, new_entry)
    else:
        next_idx = next((i for i, e in enumerate(entries) if e["id"] == "next"), None)
        insert_idx = next_idx + 1 if next_idx is not None else len(entries)
        entries.insert(insert_idx, new_entry)
else:
    existing["basePath"] = f"./docs/versions/{version_id}"
    existing["gitRef"] = git_ref

if set_default:
    default_version = version_id
    for e in entries:
        if e["id"] == version_id:
            e["status"] = "latest"
            e["en"] = f"{version_id} (Latest)"
            e["zh"] = f"{version_id}（最新）"
        elif e["status"] == "latest":
            e["status"] = "archived"
            e["en"] = e["shortLabel"]
            e["zh"] = e["shortLabel"]

lines = [
    "// Managed version registry for JMQX documentation snapshots.",
    "// Use scripts/docs/snapshot-version.sh <version> [git-ref] [--set-default] on new releases.",
    f'export const DEFAULT_VERSION = "{default_version}";',
    "",
    "export const DOCS_VERSIONS = [",
]
for idx, e in enumerate(entries):
    comma = "," if idx < len(entries) - 1 else ""
    lines.extend([
        "  {",
        f'    id: "{e["id"]}",',
        f'    label: {{ "en-US": "{e["en"]}", "zh-CN": "{e["zh"]}" }},',
        f'    shortLabel: "{e["shortLabel"]}",',
        f'    basePath: "{e["basePath"]}",',
        f'    status: "{e["status"]}",',
        f'    gitRef: "{e["gitRef"]}"',
        f"  }}{comma}",
    ])
lines.append("];")
lines.append("")

versions_path.write_text("\n".join(lines), encoding="utf-8")
PY
  echo "Updated ${VERSIONS_FILE}."
fi

if [[ "$SET_DEFAULT" == "true" ]]; then
  echo "Reminder: update the static <option> fallback in website/docs.html and version badge in website/index.html to ${VERSION_ID}."
fi
