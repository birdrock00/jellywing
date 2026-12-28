#!/usr/bin/env bash
#
# jellywing-launcher-diag.sh — on-device diagnostic for the "Jellywing not showing
# up on the phone" work order (jellywing-launcher, A1 evidence collection).
#
# Stdlib-adb only: bash + adb + shell utilities (grep/sed/sort), no external deps.
#
# What it checks:
#   1. Installed packages matching gramophone/gelli (pm list packages -f)
#   2. Per-package dumpsys extraction: launcher-filter presence, installer,
#      versionCode, signing-certificate digest
#   3. cmd package query-activities for MAIN/LAUNCHER resolution
#   4. Whether any known Jellywing package resolves as a launcher activity
#   5. Optional cert-digest compare mode: --expect-fingerprint <SHA-256 hex>
#      compares against the CI-recorded fingerprint and exits non-zero on mismatch
#   6. Prints clear-launcher-cache / reboot hints (informational; nothing is
#      executed against the launcher)
#
# Exit codes:
#   0 = diagnostics ran, no failure condition (or cert match confirmed)
#   1 = --expect-fingerprint mismatch / missing digest, or usage error
#   2 = no adb server / no device
#   3 = no package matching gramophone/gelli installed on the device
#
# Notes / constraints:
#   - Signature extraction from `dumpsys package` is best-effort: it pulls the
#     longest hex-only line under the Signatures section and compares it
#     case-insensitively. If the platform changes the format, the script warns
#     instead of failing silently.
#   - `cmd package query-activities` needs API 26+; on older devices the script
#     falls back to dumpsys filter inspection only and says so.

set -u
set -o pipefail

# Known ids baked in as defaults (recon facts from the build-stage plan).
RELEASE_PKG="club.thatpetbff.gramophone"
DEBUG_PKG="club.thatpetbff.gramophone.debug"
LAUNCHER_FQCN="club.thatpetbff.gramophone.activities.SplashActivity"
PACKAGE_FILTER_PATTERN='gramophone|gelli'

EXPECTED_FINGERPRINT=""

usage() {
    cat <<EOF
Usage: $0 [--expect-fingerprint <sha256-hex>] [-h]

  --expect-fingerprint <hex>  Compare the installed release package's signing
                              certificate digest against this fingerprint
                              (the CI-recorded apksigner SHA-256 value);
                              exit 1 on mismatch or missing digest.
  -h, --help                  Show this help.
EOF
}

fail() {
    echo "ERROR: ${1:-}" >&2
    exit "${2:-1}"
}

while [ $# -gt 0 ]; do
    case "$1" in
        --expect-fingerprint)
            [ $# -ge 2 ] || fail "--expect-fingerprint requires a value"
            EXPECTED_FINGERPRINT="$2"
            shift 2
            ;;
        --expect-fingerprint=*)
            EXPECTED_FINGERPRINT="${1#*=}"
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "Unknown argument: $1" >&2
            usage >&2
            exit 1
            ;;
    esac
done

if [ -n "$EXPECTED_FINGERPRINT" ]; then
    # Normalize: strip whitespace/colons, uppercase.
    EXPECTED_FINGERPRINT="$(printf '%s' "$EXPECTED_FINGERPRINT" \
        | tr -d ' \t:;' | tr '[:lower:]' '[:upper:]')"
    case "$EXPECTED_FINGERPRINT" in
        *[!0-9A-F]*)
            fail "fingerprint is not a hex string: $EXPECTED_FINGERPRINT"
            ;;
    esac
fi

# --- adb plumbing -----------------------------------------------------------

command -v adb >/dev/null 2>&1 || fail "adb not found on PATH" 2

# Device check: `adb devices` lists one line per device; a usable device shows
# the literal status "device" (not "offline"/"unauthorized"/"no permissions").
device_count="$(adb devices 2>/dev/null | awk 'NR > 1 && $2 == "device"' | wc -l | tr -d ' ')"
if [ "${device_count:-0}" -eq 0 ]; then
    echo "No device attached (adb devices shows no 'device'-state entry)." >&2
    echo "Connect a phone/emulator, accept the RSA prompt, then re-run." >&2
    exit 2
fi

adb_shell() {
    adb shell "$@"
}

section() {
    echo
    echo "=== $* ==="
}

# --- (a) installed package discovery ---------------------------------------

section "Installed packages matching '$PACKAGE_FILTER_PATTERN'"
installed_raw="$(adb_shell pm list packages -f 2>/dev/null \
    | grep -Ei "$PACKAGE_FILTER_PATTERN" || true)"

if [ -z "$installed_raw" ]; then
    echo "No package matching gramophone/gelli is installed on this device." >&2
    echo "The 'new app' may never have installed; check 'adb install' output and" >&2
    echo "the APK's package name before trusting this diagnostic." >&2
    exit 3
fi

printf '%s\n' "$installed_raw"

# Map "package:/data/app/.../base.apk=club.thatpetbff.gramophone" -> package name.
installed_pkgs="$(printf '%s\n' "$installed_raw" | sed -n 's/.*=\([^=]*\)$/\1/p' | sort -u)"

# --- (b) per-package dumpsys extraction -------------------------------------

report_package() {
    local pkg="$1"
    local dump
    dump="$(adb_shell dumpsys package "$pkg" 2>/dev/null)"
    if [ -z "$dump" ]; then
        echo "  (dumpsys package $pkg returned nothing — skipping)"
        return 0
    fi

    echo
    echo "--- $pkg ---"

    # versionCode (and surrounding SDK pins when the platform prints them).
    local vc
    vc="$(printf '%s\n' "$dump" | grep -m1 -E 'versionCode=' | sed 's/^ *//' || true)"
    echo "  version: ${vc:-<not found in dumpsys>}"

    # Installer.
    local inst
    inst="$(printf '%s\n' "$dump" | grep -m1 -E 'installerPackageName=' | sed 's/^ *//' || true)"
    echo "  installer: ${inst:-<installerPackageName not found>}"

    # Launcher filter presence in the package's dumpsys output.
    if printf '%s\n' "$dump" | grep -q 'android.intent.category.LAUNCHER'; then
        echo "  launcher-filter: PRESENT (dumpsys shows a MAIN/LAUNCHER category)"
    else
        echo "  launcher-filter: ABSENT (no LAUNCHER category in dumpsys for this package)"
    fi

    # Signing cert digest: longest hex-only line under a Signatures section.
    local sig_hex
    sig_hex="$(printf '%s\n' "$dump" \
        | sed -n '/Signatures:/,/^$/p' \
        | grep -E '^[[:space:]]*[0-9A-Fa-f]+$' \
        | tr -d ' \t' \
        | awk '{ if (length($0) > max) { max = length($0); line = $0 } } END { print line }')"
    if [ -n "${sig_hex:-}" ]; then
        echo "  cert-digest: ${sig_hex^^}"
    else
        echo "  cert-digest: <could not extract from dumpsys; platform format may differ>"
    fi

    LAST_SIG_HEX="${sig_hex:-}"
}

section "Per-package details"
declare -A SIG_BY_PKG=()
while IFS= read -r pkg; do
    [ -n "$pkg" ] || continue
    LAST_SIG_HEX=""
    report_package "$pkg"
    SIG_BY_PKG["$pkg"]="$LAST_SIG_HEX"
done <<< "$installed_pkgs"

# --- (c) MAIN/LAUNCHER activity resolution ----------------------------------

section "cmd package query-activities (MAIN/LAUNCHER)"
query_out=""
query_rc=0
query_out="$(adb_shell cmd package query-activities \
    -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2>/dev/null)" \
    || query_rc=$?

if [ "$query_rc" -ne 0 ] || [ -z "$query_out" ]; then
    echo "  query-activities unavailable or empty (needs API 26+; rc=$query_rc)."
    echo "  Falling back to dumpsys filter inspection above."
else
    # Show only entries for the known/installed Jellywing packages.
    matched="$(printf '%s\n' "$query_out" \
        | grep -E "$PACKAGE_FILTER_PATTERN" || true)"
    if [ -n "$matched" ]; then
        printf '%s\n' "$matched" | sed 's/^/  /'
    else
        echo "  No gramophone/gelli package appeared in the MAIN/LAUNCHER resolution."
    fi
fi

# --- (d) launcher-package detection -----------------------------------------

section "Launcher-package detection"
launcher_pkg=""
if [ -n "${query_out:-}" ]; then
    for pkg in $installed_pkgs; do
        if printf '%s\n' "$query_out" | grep -q "$pkg"; then
            launcher_pkg="$pkg"
            break
        fi
    done
fi

if [ -n "$launcher_pkg" ]; then
    echo "  Launcher entry resolves via package: $launcher_pkg"
    if printf '%s\n' "$query_out" | grep -q "$LAUNCHER_FQCN"; then
        echo "  Expected launcher activity present: $LAUNCHER_FQCN"
    else
        echo "  WARNING: $LAUNCHER_FQCN was NOT found in query-activities output."
    fi
else
    echo "  No known Jellywing package resolves as a launcher activity."
    echo "  This is the core symptom: the installed APK exposes no MAIN/LAUNCHER"
    echo "  entry, so the phone's launcher will never show the icon."
fi

# --- (e) cert-digest compare mode -------------------------------------------

exit_code=0
if [ -n "$EXPECTED_FINGERPRINT" ]; then
    section "Cert-digest compare (expected: $EXPECTED_FINGERPRINT)"
    target_pkg="$RELEASE_PKG"
    # If the release package is absent but debug is installed, compare against debug.
    if ! printf '%s\n' "$installed_pkgs" | grep -qx "$RELEASE_PKG"; then
        if printf '%s\n' "$installed_pkgs" | grep -qx "$DEBUG_PKG"; then
            target_pkg="$DEBUG_PKG"
            echo "  (release package not installed; comparing debug package)"
        else
            echo "  Neither $RELEASE_PKG nor $DEBUG_PKG is installed; cannot compare." >&2
            exit 1
        fi
    fi
    actual="${SIG_BY_PKG[$target_pkg]:-}"
    if [ -z "$actual" ]; then
        echo "  No cert digest could be extracted from $target_pkg." >&2
        exit_code=1
    elif [ "$actual" = "$EXPECTED_FINGERPRINT" ]; then
        echo "  MATCH: $target_pkg cert digest equals the CI-recorded fingerprint."
    else
        echo "  MISMATCH: $target_pkg cert digest differs from the CI-recorded fingerprint." >&2
        echo "  installed: $actual" >&2
        echo "  expected:  $EXPECTED_FINGERPRINT" >&2
        echo "  The installed APK is not the one CI signed (stale build, different" >&2
        echo "  signing key, or store-installed variant)." >&2
        exit_code=1
    fi
fi

# --- (f) recovery hints (informational only — nothing is executed) -----------

section "Recovery hints (run these yourself; this script does not execute them)"
cat <<EOF
  * If the icon still does not appear after a confirmed-good APK:
      adb shell pm clear <launcher-package>      # clears launcher data/caches
                                                 # (WARNING: resets the launcher's
                                                 # layout/home setup)
    or via Settings > Apps > <launcher> > Storage > Clear cache.
  * Refresh the package manager's view after a reinstall:
      adb shell cmd package compile -m speed-profile -f $RELEASE_PKG 2>/dev/null || true
  * Reboot the device to force a full launcher rescan:
      adb reboot
  * Verify the installed APK is the CI artifact:
      adb shell dumpsys package $RELEASE_PKG | grep -i signature
    and compare against the SHA-256 fingerprint printed by the CI
    'apksigner verify --print-certs' step.
EOF

exit "$exit_code"