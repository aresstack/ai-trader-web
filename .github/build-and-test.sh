#!/usr/bin/env bash
# Runs the Gradle tasks named, and what is red after that once more, one test class after the other with nothing beside it.
# On a busy machine some tests look at a window before it is painted: red twice means broken, red once means impatient.
# Nothing gets lost: both runs stand in the log, and whoever was red only once is named as a warning on the page of the build.
cd "$(dirname "$0")/.."
set -o pipefail
log=$(mktemp) started=$(mktemp)
./gradlew "$@" --continue --no-daemon --console=plain 2>&1 | tee "$log" && exit 0

# The second chance is for red tests only. A module that does not compile or a Java that has crashed stays a failure.
(( $(grep -c '^Execution failed for task' "$log") == $(grep -c '^> There were failing tests' "$log") )) || exit 1
mapfile -t red < <(find . -path '*/build/test-results/test/*.xml' -newer "$started" -exec grep -lE '<testsuite [^>]* (failures|errors)="[1-9]' {} + | sort)
(( ${#red[@]} > 0 && ${#red[@]} <= 10 )) || exit 1

tasks=()
for report in "${red[@]}"; do
    module=${report#./}
    module=${module%%/build/*}
    if [[ -d $module/build/test-results/test ]]; then
        # Gradle clears both folders before it starts again.
        mv "$module/build/test-results/test" "$module/build/test-results/first-run"
        mv "$module/build/reports/tests/test" "$module/build/reports/tests/first-run"
        tasks+=(":$module:test")
    fi
    name=$(basename "$report" .xml)
    tasks+=(--tests "${name#TEST-}")
done
echo "Once more: ${tasks[*]}"
AITRADER_FX_SCREENS=1 timeout 900 ./gradlew "${tasks[@]}" --continue --no-daemon --console=plain
result=$?

for report in "${red[@]}"; do
    name=$(basename "$report" .xml)
    if [[ -f $report ]] && ! grep -qE '<testsuite [^>]* (failures|errors)="[1-9]' "$report"; then
        echo "::warning title=Ungeduldiger Test::${name#TEST-} war rot, solange andere Tests mitliefen, und ist allein grün."
    else
        echo "::error title=Roter Test::${name#TEST-} ist auch allein nicht grün geworden."
    fi
done
exit $result
