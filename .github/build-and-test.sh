#!/usr/bin/env bash
# Runs the Gradle tasks named, and every test class that is red after that once more, alone on the machine.
# While others run beside it, a test may look at a window before it is painted: red twice means broken, red once means
# impatient. Nothing gets lost: both runs stand in the log, and who was red only once is a warning on the page of the build.
cd "$(dirname "$0")/.."
set -o pipefail
log=$(mktemp) started=$(mktemp)
./gradlew "$@" --continue --no-daemon --console=plain 2>&1 | tee "$log" && exit 0

# The second chance is for red tests only. A module that does not compile or a Java that has crashed stays a failure.
(( $(grep -c '^Execution failed for task' "$log") == $(grep -c '^> There were failing tests' "$log") )) || exit 1
mapfile -t red < <(find . -path '*/build/test-results/test/*.xml' -newer "$started" -exec grep -lE '<testsuite [^>]* (failures|errors)="[1-9]' {} + | sort)
(( ${#red[@]} > 0 && ${#red[@]} <= 10 )) || exit 1

result=0
for report in "${red[@]}"; do
    module=${report#./}
    module=${module%%/build/*}
    test=$(basename "$report" .xml)
    test=${test#TEST-}
    # Gradle clears the results of the first run before it starts again.
    for folder in "$module/build/test-results" "$module/build/reports/tests"; do
        [[ -d $folder/first-run ]] || mv "$folder/test" "$folder/first-run"
    done
    echo "Once more, alone: $test"
    if AITRADER_FX_SCREENS=1 timeout 300 ./gradlew ":$module:test" --tests "$test" --no-daemon --console=plain; then
        echo "::warning title=Ungeduldiger Test::$test war rot, solange andere Tests mitliefen, und ist allein grün."
    else
        echo "::error title=Roter Test::$test ist auch allein nicht grün geworden."
        result=1
    fi
done
exit $result
