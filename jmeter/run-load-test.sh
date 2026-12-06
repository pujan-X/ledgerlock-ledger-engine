#!/usr/bin/env bash
set -euo pipefail

BASE_HOST="${BASE_HOST:-localhost}"
BASE_PORT="${BASE_PORT:-8080}"
DURATION_SECONDS="${DURATION_SECONDS:-30}"
SETUP_USERS="${SETUP_USERS:-50}"
HOT_THREADS="${HOT_THREADS:-100}"
SPREAD_THREADS="${SPREAD_THREADS:-200}"
RETRY_THREADS="${RETRY_THREADS:-100}"
MIXED_THREADS="${MIXED_THREADS:-100}"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@ledgerlock.local}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-replace-with-strong-16char-admin-passphrase}"
JMETER_BIN="${JMETER_BIN:-jmeter}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
RESULTS_FILE="${SCRIPT_DIR}/results-${TIMESTAMP}.jtl"
REPORT_DIR="${SCRIPT_DIR}/report-${TIMESTAMP}"

echo "Running LedgerLock JMeter load test in non-GUI mode..."
"${JMETER_BIN}" -n \
  -t "${SCRIPT_DIR}/ledger-load-test.jmx" \
  -l "${RESULTS_FILE}" \
  -e -o "${REPORT_DIR}" \
  "-JbaseHost=${BASE_HOST}" \
  "-JbasePort=${BASE_PORT}" \
  "-JdurationSeconds=${DURATION_SECONDS}" \
  "-JsetupUsers=${SETUP_USERS}" \
  "-JhotThreads=${HOT_THREADS}" \
  "-JspreadThreads=${SPREAD_THREADS}" \
  "-JretryThreads=${RETRY_THREADS}" \
  "-JmixedThreads=${MIXED_THREADS}" \
  "-JadminEmail=${ADMIN_EMAIL}" \
  "-JadminPassword=${ADMIN_PASSWORD}"

if [[ "${SKIP_SQL_CHECK:-false}" != "true" ]]; then
  echo "Verifying PostgreSQL zero-sum currency conservation..."
  DB_USER="${POSTGRES_USER:-ledgerlock}"
  DB_NAME="${POSTGRES_DB:-ledgerlock}"
  NON_ZERO=$(cd "${REPO_ROOT}" && docker compose exec -T postgres psql -U "${DB_USER}" -d "${DB_NAME}" -Atc \
    "SELECT COUNT(*) FROM (SELECT currency FROM accounts GROUP BY currency HAVING SUM(cached_balance) <> 0) t;")
  if [[ "${NON_ZERO}" != "0" ]]; then
    echo "Conservation check failed: ${NON_ZERO} currencies have non-zero account sum!" >&2
    exit 1
  fi
  echo "SQL Conservation Check PASSED (all currencies sum to 0.0000)."
fi

echo "HTML Dashboard generated at: ${REPORT_DIR}/index.html"
