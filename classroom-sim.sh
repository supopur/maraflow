#!/usr/bin/env bash
# Development only: simulate a classroom on this one machine.
# One teacher PC and three student workstations, each a separate MaraFlow process with its own
# machine ID, classroom key and home folder. Every simulated PC sees "shared" in its home folder,
# standing in for a USB stick, so projects can be passed between them.
#
#   ./classroom-sim.sh start          set up (first time only) and open all four windows
#   ./classroom-sim.sh one HOME       open one more PC; a name never set up acts as a home PC
#   ./classroom-sim.sh tool PC-01     open the classroom setup tool as PC-01
#   ./classroom-sim.sh stop           close every simulated PC
#   ./classroom-sim.sh reset          stop and delete the whole simulated classroom
#
# State lives in target/classroom-sim, so "mvn clean" also resets it.
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
MVN="mvn"
command -v mvn >/dev/null 2>&1 || MVN="/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn"
SIM="target/classroom-sim"
PCS=(TEACHER PC-01 PC-02 PC-03)

build() {
    "$MVN" -o -q test-compile
    mkdir -p "$SIM"
    "$MVN" -o -q dependency:build-classpath -Dmdep.includeScope=test -Dmdep.outputFile="$SIM/cp.txt"
}

run() {
    "$JAVA_HOME/bin/java" -cp "target/classes:target/test-classes:$(cat "$SIM/cp.txt")" \
        -Dclassroom.sim.root="$SIM" cz.maramat.classroom.ClassroomSim "$@"
}

open_pc() {
    nohup bash -c "$(declare -f run); JAVA_HOME='$JAVA_HOME' SIM='$SIM' run $*" > "$SIM/$1.log" 2>&1 &
    echo "Opened $1 (log: $SIM/$1.log)"
}

stop() {
    pkill -f "cz.maramat.classroom.ClassroomSim" || true
}

case "${1:-start}" in
    start)
        build
        if [ ! -d "$SIM/${PCS[0]}/classroom" ]; then
            run setup "${PCS[@]}"
        fi
        for pc in "${PCS[@]}"; do open_pc "$pc"; done
        echo "Shared folder (the USB stick): $SIM/shared"
        ;;
    one)
        build
        open_pc "${2:?name the PC, e.g. HOME}"
        ;;
    tool)
        build
        open_pc "${2:?name the PC, e.g. PC-01}" --classroom-setup
        ;;
    stop)
        stop
        ;;
    reset)
        stop
        rm -rf "$SIM"
        echo "Simulated classroom deleted."
        ;;
    *)
        sed -n '2,15p' "$0"
        exit 2
        ;;
esac
