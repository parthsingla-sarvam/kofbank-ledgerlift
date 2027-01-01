#!/usr/bin/env bash
#
# LedgerLift mutation gate.
#
# Seeds the nine defects from docs/IMPLEMENTATION_PLAN.md section 6 into temporary
# copies of the live source tree (never the working tree), then runs the Java
# test suite, the OpenJML proof set, and the relevant upstream COBOL checks.
# Writes reports/mutants.json as a JSON array of exactly nine entries with
# property, tests_failed, proof_failed, and killed.
#
# The harness fails loudly if a baseline check does not pass, if a mutant
# anchor cannot be located in the live source, or if a mutation does not
# compile. Temporary copies live under mktemp and are removed on exit.

set -uo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$ROOT" || exit 2

REPORT="$ROOT/reports/mutants.json"
# Remove any previous report so a failed run can never upload a stale all-killed
# result; a fresh report is written before the script exits.
rm -f "$REPORT"

die() {
    echo "[mutants] ERROR: $*" >&2
    exit 2
}

log() {
    echo "[mutants] $*"
}

# ---------------------------------------------------------------------------
# Tool discovery (works on Ubuntu CI and on the local Windows/MSYS2 toolchain)
# ---------------------------------------------------------------------------

# Make common POSIX tools reachable when invoked from a non-login shell.
for _p in /usr/bin /bin; do
    if [ -d "$_p" ]; then
        case ":$PATH:" in
            *":$_p:"*) ;;
            *) PATH="$PATH:$_p" ;;
        esac
    fi
done

# Local JDK 17 and Maven fallbacks next to the repository checkout.
if ! command -v java >/dev/null 2>&1 && [ -d "$ROOT/../tools/jdk17/jdk-17.0.21.1+2/bin" ]; then
    export JAVA_HOME="$ROOT/../tools/jdk17/jdk-17.0.21.1+2"
    PATH="$JAVA_HOME/bin:$PATH"
fi
if ! command -v mvn >/dev/null 2>&1 && [ -d "$ROOT/../tools/maven/apache-maven-3.9.9/bin" ]; then
    PATH="$ROOT/../tools/maven/apache-maven-3.9.9/bin:$PATH"
fi
export PATH

# Local GnuCOBOL (MSYS2 ucrt64) configuration when present.
if [ -x /c/msys64/ucrt64/bin/cobc.exe ]; then
    PATH="$PATH:/c/msys64/ucrt64/bin"
    export PATH
    if [ -d /c/msys64/ucrt64/share/gnucobol/config ]; then
        export COB_CONFIG_DIR="${COB_CONFIG_DIR:-C:/msys64/ucrt64/share/gnucobol/config}"
    fi
    if [ -d /c/msys64/ucrt64/share/gnucobol/copy ]; then
        export COB_COPY_DIR="${COB_COPY_DIR:-C:/msys64/ucrt64/share/gnucobol/copy}"
    fi
fi

# Share one OpenJML work directory (and download/extraction) across mutants.
export OPENJML_WORK_DIR="${OPENJML_WORK_DIR:-$ROOT/build/openjml}"
mkdir -p "$OPENJML_WORK_DIR" 2>/dev/null || true

# Local Windows OpenJML is outside the temporary copy's parent directory, so
# point run-openjml.sh at it explicitly when available. In CI it downloads the
# pinned Ubuntu release into OPENJML_WORK_DIR.
if [ -z "${OPENJML_BIN:-}" ] && [ -f "$ROOT/../tools/openjml-win/openjml.bat" ]; then
    export OPENJML_BIN="$ROOT/../tools/openjml-win/openjml.bat"
fi

command -v mvn >/dev/null 2>&1 || die "mvn not found on PATH and no local Maven fallback exists"
command -v cobc >/dev/null 2>&1 || die "cobc not found on PATH and no local GnuCOBOL fallback exists"
[ -f "$ROOT/tools/run-openjml.sh" ] || die "tools/run-openjml.sh not found"
[ -f "$ROOT/harness/mutants/btxnstt_probe.cbl" ] || die "BTXNSTT probe driver not found"

log "repo root: $ROOT"
log "openjml work dir: $OPENJML_WORK_DIR"
log "maven: $(command -v mvn)"
log "cobc: $(command -v cobc)"

# ---------------------------------------------------------------------------
# Temporary tree helpers
# ---------------------------------------------------------------------------

WORK=$(mktemp -d "${TMPDIR:-/tmp}/ledgerlift-mutants.XXXXXX") || die "mktemp failed"
cleanup() {
    rm -rf "$WORK"
}
trap cleanup EXIT

copy_repo() {
    local dest="$1"
    local item
    mkdir -p "$dest" || return 1
    for item in java proofs harness tools cobol copybooks tests etc operations docs Makefile; do
        if [ -e "$ROOT/$item" ]; then
            cp -R "$ROOT/$item" "$dest/" || return 1
        fi
    done
    rm -rf "$dest/java/target" "$dest/build" "$dest/var" 2>/dev/null || true
    mkdir -p "$dest/build" "$dest/var" 2>/dev/null || true
    return 0
}

# Replace every literal occurrence of old with new in a single-line context.
# Exits loudly when the file or anchor is missing.
replace_literal() {
    local file="$1"
    local old="$2"
    local new="$3"
    local label="$4"
    local count
    [ -f "$file" ] || die "$label: target file not found: $file"
    count=$(awk -v old="$old" 'index($0, old) { n += 1 } END { print n + 0 }' "$file")
    if [ "$count" -lt 1 ]; then
        die "$label: mutant anchor not found in $file (expected literal: $old)"
    fi
    awk -v old="$old" -v new="$new" '
        {
            line = $0
            out = ""
            while ((idx = index(line, old)) > 0) {
                out = out substr(line, 1, idx - 1) new
                line = substr(line, idx + length(old))
            }
            print out line
        }
    ' "$file" > "$file.mut.tmp" || die "$label: awk failed on $file"
    mv "$file.mut.tmp" "$file" || die "$label: could not replace $file"
    log "  mutation: $label ($count replacement(s) in ${file#"$ROOT"/})"
}

# Insert one line immediately after the unique anchor line.
insert_after_line() {
    local file="$1"
    local anchor="$2"
    local inserted="$3"
    local label="$4"
    local count
    [ -f "$file" ] || die "$label: target file not found: $file"
    count=$(awk -v anchor="$anchor" 'index($0, anchor) { n += 1 } END { print n + 0 }' "$file")
    if [ "$count" -ne 1 ]; then
        die "$label: expected exactly one anchor line in $file, found $count (anchor: $anchor)"
    fi
    awk -v anchor="$anchor" -v inserted="$inserted" '
        {
            print
            if (index($0, anchor) > 0) {
                print inserted
            }
        }
    ' "$file" > "$file.mut.tmp" || die "$label: awk failed on $file"
    mv "$file.mut.tmp" "$file" || die "$label: could not insert into $file"
    log "  mutation: $label (inserted after anchor in ${file#"$ROOT"/})"
}

# ---------------------------------------------------------------------------
# Mutation definitions (nine defects from docs/IMPLEMENTATION_PLAN.md section 6)
# ---------------------------------------------------------------------------

mutate_balance() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/PostingRules.java" \
        'return debits == credits;' \
        'return true;' \
        'C1 remove debit/credit balance check'
}

mutate_duplicate() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/PostingRules.java" \
        'return !journalAlreadyExists;' \
        'return true;' \
        'C4 remove duplicate journal check'
}

mutate_sign() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/PostingRules.java" \
        "if (glType == 'A' && dc == 'C') {" \
        "if (glType == 'A' && dc == 'D') {" \
        'C5 flip asset sign rule'
}

mutate_postings_log() {
    local d="$1"
    insert_after_line \
        "$d/java/src/main/java/io/ledgerlift/core/PostingEngine.java" \
        'private void appendPostings(Journal journal) {' \
        '        if (true) return; // mutant: skip postings log append' \
        'C6 skip postings log append'
}

mutate_audit_event() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/IdempotencyGuard.java" \
        'emitAudit(request, result);' \
        'if (false) emitAudit(request, result);' \
        'C6 skip idempotency audit emission'
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/IdempotencyGuard.java" \
        'emitEvent(request, result);' \
        'if (false) emitEvent(request, result);' \
        'C6 skip idempotency event emission'
    insert_after_line \
        "$d/java/src/main/java/io/ledgerlift/core/PostingEngine.java" \
        'private void emitAccepted(Journal journal) {' \
        '        if (true) return; // mutant: skip posting audit/event emission' \
        'C6 skip posting audit/event emission'
}

mutate_auth() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/PostingRules.java" \
        'return operatorPresent && roleAllowed;' \
        'return true;' \
        'S1 allow unauthorized operator in rule predicate'
    insert_after_line \
        "$d/java/src/main/java/io/ledgerlift/core/AuthorizationGuard.java" \
        'public static ValidationResult authorize(Journal journal) {' \
        '        if (true) return ValidationResult.ok(); // mutant: allow unauthorized operator' \
        'S1 allow unauthorized operator in boundary guard'
}

mutate_amount_bound() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/PostingRules.java" \
        'return amount <= MAX_AMOUNT_PAISE;' \
        'return true;' \
        'S3 remove PIC S9(15)V99 amount bound'
}

mutate_state_transition() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/TransactionLifecycle.java" \
        'return new TransitionResult("20", "", "INVALID STATE TRANSITION");' \
        'return new TransitionResult("00", "CP", ""); // mutant: allow invalid transition' \
        'C7 allow invalid Java transaction state transition'
    local cobol="$d/cobol/transactions/BTXNSTT.cbl"
    [ -f "$cobol" ] || die "C7: target file not found: $cobol"
    awk '
        BEGIN { block = 0; rc_repl = 0; nxt_repl = 0 }
        {
            if ($0 ~ /^SET-INVALID\./) {
                block = 1
            }
            if (block && index($0, "MOVE \"20\" TO LS-RC") > 0) {
                sub(/MOVE "20" TO LS-RC/, "MOVE \"00\" TO LS-RC")
                rc_repl += 1
            }
            if (block && index($0, "MOVE SPACES TO LS-NXT") > 0) {
                sub(/MOVE SPACES TO LS-NXT/, "MOVE \"PO\" TO LS-NXT")
                nxt_repl += 1
            }
            print
        }
        END {
            if (rc_repl != 1 || nxt_repl != 1) {
                exit 3
            }
        }
    ' "$cobol" > "$cobol.mut.tmp"
    if [ $? -ne 0 ]; then
        rm -f "$cobol.mut.tmp"
        die "C7: BTXNSTT SET-INVALID anchors not found in $cobol"
    fi
    mv "$cobol.mut.tmp" "$cobol" || die "C7: could not replace $cobol"
    log "  mutation: C7 allow invalid COBOL transaction state transition (SET-INVALID)"
}

mutate_interest_rounding() {
    local d="$1"
    replace_literal \
        "$d/java/src/main/java/io/ledgerlift/core/InterestCalculator.java" \
        'if (remainder >= denominator - remainder) {' \
        'if (remainder > denominator - remainder) {' \
        'C8 change Java interest rounding on ties'
    local cobol="$d/cobol/interest/BINT.cbl"
    [ -f "$cobol" ] || die "C8: target file not found: $cobol"
    local count
    count=$(awk 'index($0, "ROUNDED") { n += 1 } END { print n + 0 }' "$cobol")
    if [ "$count" -lt 1 ]; then
        die "C8: ROUNDED anchor not found in $cobol"
    fi
    awk '
        {
            line = $0
            out = ""
            while ((idx = index(line, "ROUNDED")) > 0) {
                out = out substr(line, 1, idx - 1) "ROUNDED MODE IS NEAREST-EVEN"
                line = substr(line, idx + length("ROUNDED"))
            }
            print out line
        }
    ' "$cobol" > "$cobol.mut.tmp" || die "C8: awk failed on $cobol"
    mv "$cobol.mut.tmp" "$cobol" || die "C8: could not replace $cobol"
    log "  mutation: C8 change COBOL interest rounding on ties ($count ROUNDED clause(s))"
}

# ---------------------------------------------------------------------------
# Check runners
# ---------------------------------------------------------------------------

JAVA_TEST_FAILED=0
PROOF_FAILED=0
COBOL_TEST_FAILED=0

run_java_tests() {
    local tree="$1"
    local logfile="$2"
    local rc
    JAVA_TEST_FAILED=0

    log "  java tests: mvn -B -q test"
    ( cd "$tree/java" && mvn -B -q test ) > "$logfile" 2>&1
    rc=$?

    if grep -qE 'COMPILATION ERROR|Compilation failure|maven-compiler-plugin.*failed' "$logfile"; then
        echo "[mutants] Java compilation failed:" >&2
        tail -40 "$logfile" >&2
        die "mutated source tree did not compile"
    fi

    if grep -Eq '<<< (FAILURE|ERROR)|Failures: [1-9]|Errors: [1-9]' "$logfile"; then
        JAVA_TEST_FAILED=1
    elif [ "$rc" -ne 0 ]; then
        # A non-zero Maven exit must correspond to a real test failure, not a
        # harness or environment error.
        if grep -REq 'Failures: [1-9]|Errors: [1-9]' "$tree/java/target/surefire-reports" 2>/dev/null; then
            JAVA_TEST_FAILED=1
        else
            echo "[mutants] Maven failed without a test failure:" >&2
            tail -40 "$logfile" >&2
            die "maven failure was not a test failure"
        fi
    fi

    if [ "$JAVA_TEST_FAILED" -eq 1 ]; then
        local failed
        failed=$(grep -Eho 'tests? (failed|errored)[^,]*|Failures: [0-9]+|Errors: [0-9]+' "$logfile" \
            | tr '\n' ' ' | sed 's/[[:space:]]\+/ /g')
        log "  java tests: FAILED${failed:+ ($failed)}"
    else
        log "  java tests: passed"
    fi
}

run_proofs() {
    local tree="$1"
    local logfile="$2"
    local rc
    PROOF_FAILED=0

    log "  proofs: bash tools/run-openjml.sh"
    ( cd "$tree" && OPENJML_LOG="$logfile.esc.log" bash tools/run-openjml.sh ) > "$logfile" 2>&1
    rc=$?

    if [ "$rc" -ne 0 ] \
        || grep -Eiq 'unproven|cannot establish|verification failures|\[openjml\] ESC (failed|reported)|^[[:space:]]*Invalid:[[:space:]]+[1-9]|^[[:space:]]*Timeout:[[:space:]]+[1-9]|^[[:space:]]*Error[s]?:[[:space:]]+[1-9]' "$logfile"; then
        PROOF_FAILED=1
        log "  proofs: FAILED (exit $rc)"
    else
        log "  proofs: passed"
    fi
}

run_bint_cobol_tests() {
    local tree="$1"
    local logfile="$2"
    local rc
    COBOL_TEST_FAILED=0

    log "  upstream COBOL BINT suite: tests/test_bint.sh"
    ( cd "$tree" && bash tests/test_bint.sh ) > "$logfile" 2>&1
    rc=$?
    if [ "$rc" -ne 0 ] \
        || grep -Eq '^FAIL |tests finished: [0-9]+ passed, [1-9][0-9]* failed' "$logfile"; then
        COBOL_TEST_FAILED=1
        log "  upstream COBOL BINT suite: FAILED"
    else
        log "  upstream COBOL BINT suite: passed"
    fi
}

run_state_cobol_tests() {
    local tree="$1"
    local logfile="$2"
    local buildlog="$2.build.log"
    local rc
    COBOL_TEST_FAILED=0

    if [ "$(uname -s)" = "Linux" ] && command -v make >/dev/null 2>&1; then
        log "  upstream COBOL suite: make build + tests/run.sh"
        ( cd "$tree" && make build ) > "$buildlog" 2>&1
        rc=$?
        if [ "$rc" -ne 0 ]; then
            tail -40 "$buildlog" >&2
            die "upstream COBOL build failed for mutated tree"
        fi
        ( cd "$tree" && BANK_HOME="$tree" COB_LIBRARY_PATH="$tree/build" bash tests/run.sh ) \
            > "$logfile" 2>&1
        rc=$?
        if [ "$rc" -ne 0 ] || grep -Eq '^FAIL |tests: [0-9]+ passed: [0-9]+ failed: [1-9]' "$logfile"; then
            COBOL_TEST_FAILED=1
            log "  upstream COBOL suite: FAILED"
        else
            log "  upstream COBOL suite: passed"
        fi
        return
    fi

    # On Windows/MSYS2 the full suite takes too long; compile and run the
    # upstream BTXNSTT module directly with the lifecycle probe.
    log "  upstream COBOL module probe: BTXNSTT"
    ( cd "$tree" && cobc -free -I copybooks -x \
        -o build/btxnstt_probe \
        harness/mutants/btxnstt_probe.cbl \
        cobol/transactions/BTXNSTT.cbl ) > "$buildlog" 2>&1
    rc=$?
    if [ "$rc" -ne 0 ]; then
        tail -40 "$buildlog" >&2
        die "BTXNSTT probe compilation failed for mutated tree"
    fi
    if [ -x "$tree/build/btxnstt_probe.exe" ]; then
        ( cd "$tree" && ./build/btxnstt_probe.exe ) > "$logfile" 2>&1
        rc=$?
    else
        ( cd "$tree" && ./build/btxnstt_probe ) > "$logfile" 2>&1
        rc=$?
    fi
    if [ "$rc" -ne 0 ] || grep -Eq '^FAIL|probe failed' "$logfile"; then
        COBOL_TEST_FAILED=1
        log "  upstream COBOL module probe: FAILED"
    else
        log "  upstream COBOL module probe: passed"
    fi
}

# ---------------------------------------------------------------------------
# Baseline verification on an unmutated temporary copy
# ---------------------------------------------------------------------------

log "baseline: copying unmutated tree"
BASE_TREE="$WORK/baseline"
copy_repo "$BASE_TREE" || die "could not create baseline temporary tree"

run_java_tests "$BASE_TREE" "$WORK/baseline-java.log"
if [ "$JAVA_TEST_FAILED" -ne 0 ]; then
    tail -60 "$WORK/baseline-java.log" >&2
    die "baseline Java tests must pass before mutation testing"
fi

run_proofs "$BASE_TREE" "$WORK/baseline-proofs.log"
if [ "$PROOF_FAILED" -ne 0 ]; then
    tail -60 "$WORK/baseline-proofs.log" >&2
    die "baseline OpenJML proofs must pass before mutation testing"
fi

log "baseline: Java tests and OpenJML proofs passed"

# ---------------------------------------------------------------------------
# Run the nine mutants
# ---------------------------------------------------------------------------

MUTANT_IDS=(
    balance
    duplicate
    sign
    postings_log
    audit_event
    auth
    amount_bound
    state_transition
    interest_rounding
)
MUTANT_PROPS=(
    "C1 double-entry balance check removed"
    "C4 duplicate journal check removed"
    "C5 asset/liability sign rule flipped"
    "C6 postings log append skipped"
    "C6 audit/event emission skipped"
    "S1 unauthorized operator allowed"
    "S3 amount bound removed"
    "C7 invalid transaction state transition allowed"
    "C8 interest rounding on ties changed"
)

TOTAL=${#MUTANT_IDS[@]}
[ "$TOTAL" -eq 9 ] || die "expected exactly 9 mutant definitions, found $TOTAL"

TESTS_CAUGHT=0
TESTS_ONLY_CAUGHT=0
TESTS_PLUS_PROOFS_CAUGHT=0
PROOF_CAUGHT=0

JSON="$WORK/mutants.json"
printf '[\n' > "$JSON"

for i in "${!MUTANT_IDS[@]}"; do
    id="${MUTANT_IDS[$i]}"
    property="${MUTANT_PROPS[$i]}"
    tree="$WORK/mutant-$id"
    log "mutant $((i + 1))/$TOTAL: $property"

    copy_repo "$tree" || die "$id: could not create temporary tree"

    case "$id" in
        balance) mutate_balance "$tree" ;;
        duplicate) mutate_duplicate "$tree" ;;
        sign) mutate_sign "$tree" ;;
        postings_log) mutate_postings_log "$tree" ;;
        audit_event) mutate_audit_event "$tree" ;;
        auth) mutate_auth "$tree" ;;
        amount_bound) mutate_amount_bound "$tree" ;;
        state_transition) mutate_state_transition "$tree" ;;
        interest_rounding) mutate_interest_rounding "$tree" ;;
        *) die "unknown mutant id: $id" ;;
    esac

    run_java_tests "$tree" "$WORK/$id-java.log"
    run_proofs "$tree" "$WORK/$id-proofs.log"

    case "$id" in
        state_transition)
            run_state_cobol_tests "$tree" "$WORK/$id-cobol.log"
            ;;
        interest_rounding)
            run_bint_cobol_tests "$tree" "$WORK/$id-cobol.log"
            ;;
    esac

    tests_failed=false
    proof_failed=false
    killed=false
    if [ "$JAVA_TEST_FAILED" -ne 0 ] || [ "$COBOL_TEST_FAILED" -ne 0 ]; then
        tests_failed=true
    fi
    if [ "$PROOF_FAILED" -ne 0 ]; then
        proof_failed=true
    fi
    if [ "$tests_failed" = "true" ] || [ "$proof_failed" = "true" ]; then
        killed=true
    fi

    if [ "$tests_failed" = "true" ]; then
        TESTS_CAUGHT=$((TESTS_CAUGHT + 1))
        if [ "$proof_failed" = "false" ]; then
            TESTS_ONLY_CAUGHT=$((TESTS_ONLY_CAUGHT + 1))
        fi
    fi
    if [ "$killed" = "true" ]; then
        TESTS_PLUS_PROOFS_CAUGHT=$((TESTS_PLUS_PROOFS_CAUGHT + 1))
    fi
    if [ "$proof_failed" = "true" ]; then
        PROOF_CAUGHT=$((PROOF_CAUGHT + 1))
    fi

    log "  result: tests_failed=$tests_failed proof_failed=$proof_failed killed=$killed"

    if [ "$i" -gt 0 ]; then
        printf ',\n' >> "$JSON"
    fi
    {
        printf '  {\n'
        printf '    "property": "%s",\n' "$property"
        printf '    "tests_failed": %s,\n' "$tests_failed"
        printf '    "proof_failed": %s,\n' "$proof_failed"
        printf '    "killed": %s\n' "$killed"
        printf '  }'
    } >> "$JSON"
done

printf '\n]\n' >> "$JSON"

mkdir -p "$ROOT/reports" || die "could not create reports directory"
mv "$JSON" "$REPORT" || die "could not write $REPORT"
log "wrote $REPORT ($TOTAL entries)"

log "caught summary:"
echo "tests-only caught: $TESTS_ONLY_CAUGHT/$TOTAL"
echo "tests-plus-proofs caught: $TESTS_PLUS_PROOFS_CAUGHT/$TOTAL"
echo "proof failures (mutants caught by OpenJML proofs): $PROOF_CAUGHT/$TOTAL"
echo "tests failed (mutants caught by tests at all): $TESTS_CAUGHT/$TOTAL"
echo "tests-only caught: $TESTS_ONLY_CAUGHT of $TOTAL mutants killed by tests alone"
echo "tests-plus-proofs caught: $TESTS_PLUS_PROOFS_CAUGHT of $TOTAL mutants killed by tests plus proofs"

if [ "$TESTS_PLUS_PROOFS_CAUGHT" -ne "$TOTAL" ]; then
    echo "[mutants] ERROR: $((TOTAL - TESTS_PLUS_PROOFS_CAUGHT)) mutant(s) survived" >&2
    exit 1
fi
if [ "$PROOF_CAUGHT" -lt 1 ]; then
    echo "[mutants] ERROR: no mutant failed the OpenJML proofs" >&2
    exit 1
fi
if [ "$TESTS_CAUGHT" -lt 1 ]; then
    echo "[mutants] ERROR: no mutant was caught by tests" >&2
    exit 1
fi
exit 0
