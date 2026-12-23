#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 ]]; then
    echo 'Usage: bash build-legacy-fallback.sh IMAGE_TAG' >&2
    exit 2
fi

root=$(cd -- "$(dirname -- "$0")/../.." && pwd)
legacy_commit=2c477c0d1c9ddd3ca72eb6051af4d7de43631c80
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT

git -C "$root" archive "$legacy_commit" project/quarkus-java | tar -xf - -C "$stage"
backend="$stage/project/quarkus-java"
resources="$backend/src/main/resources"
java="$backend/src/main/java/at/htl/repository"
current="$root/project/quarkus-java"

rm -- "$resources/import.sql"
cp -- "$current/src/main/resources/application.properties" "$resources/application.properties"
cp -- "$current/pom.xml" "$backend/pom.xml"
cp -- "$current/src/main/java/at/htl/repository/"{MqttHealth,ProductionConfiguration,SensorConsumerHealth}.java "$java/"

python3 - "$java" <<'PY'
from pathlib import Path
import sys

directory = Path(sys.argv[1])

def edit(path, old, new):
    source = path.read_text()
    if source.count(old) != 1:
        raise SystemExit(f"Legacy fallback patch no longer matches {path.name}")
    path.write_text(source.replace(old, new))

seat = directory / "SeatRepository.java"
edit(seat, """        Instant now = clock.instant();
        if (seat.getStatus()) {""", """        if (!seat.getStatus() && !hasTiming(seatId)) {
            return false;
        }
        Instant now = clock.instant();
        if (seat.getStatus()) {""")
edit(seat, """        Instant now = clock.instant();
        boolean becomingFree = !seat.getStatus();""", """        if (!seat.getStatus() && !hasTiming(id)) {
            return false;
        }
        Instant now = clock.instant();
        boolean becomingFree = !seat.getStatus();""")
edit(seat, "                completeOccupancy(seat, now);\n                changed = true;",
     "                completeOccupancy(seat, lastSeen.plusSeconds(durationSeconds));\n                changed = true;")
edit(seat, """    private SeatInformationDTO toDto(Seat seat) {""", """    boolean hasTiming(long id) {
        return inactiveCheckMap.containsKey(id);
    }

    private SeatInformationDTO toDto(Seat seat) {""")
edit(seat, 'seat.getStatus() ? "FREE" : "OCCUPIED"',
     'seat.getStatus() ? "FREE" : (hasTiming(seat.getId()) ? "OCCUPIED" : "UNKNOWN")')

history = directory / "HistoryRepository.java"
edit(history, "    public long addHistories(HistoryDTO data) {",
     "    public long addHistories(HistoryDTO data) {\n        if (io.quarkus.runtime.LaunchMode.current() == io.quarkus.runtime.LaunchMode.NORMAL) {\n            return 403;\n        }")
edit(history, "    private static final Random RANDOM = new Random();",
     "    private static final Random RANDOM = new Random();\n\n    @Inject\n    SeatRepository seatRepository;")
edit(history, "row.get(2, Boolean.class) ? null : row.get(3, Instant.class)",
     "Boolean.FALSE.equals(row.get(2, Boolean.class)) && seatRepository.hasTiming(id) ? row.get(3, Instant.class) : null")
PY

docker build --platform linux/amd64 --provenance=false \
    --label "org.opencontainers.image.revision=$legacy_commit" \
    --label "org.opencontainers.image.description=SmartSeat pre-cutover schema fallback" \
    -t "$1" "$backend"
