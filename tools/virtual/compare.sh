set -euo pipefail
root=$(pwd)
folder=$(cd "$1" && pwd)
build(){
 local work="$folder/classes-$1"
 mkdir -p "$work"
 sed -n '/^javac /p' test.sh > "$work/compile.sh"
 source "$work/compile.sh"
 javac --release 8 -encoding UTF-8 -cp "$work" -d "$work" "$root/tools/virtual/VirtualTiming.java"
 java -ea -cp "$work" com.fortegt.obd.VirtualTiming "$folder" > "$folder/timing-$1.csv"
 if [[ "$1" == candidate ]]; then
    javac --release 8 -encoding UTF-8 -cp "$work" -d "$work" "$root/tools/virtual/RoadReplay.java"
    java -Xmx768m -ea -cp "$work" com.fortegt.obd.RoadReplay "$folder" | tee "$folder/replay.txt"
 fi
}
(cd "$2" && build baseline)
build candidate
