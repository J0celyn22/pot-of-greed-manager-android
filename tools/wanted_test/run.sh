#!/bin/sh
# From the repository root of the Android project (the folder that holds app/ and tools/).
# kotlinc must be on the PATH. Argument (optional): path of a real OuicheListCompact.txt.
set -e
SRC=app/src/main/java/io/github/j0celyn22/potofgreedmanager/wanted
kotlinc $SRC/MiniJson.kt $SRC/WantedList.kt $SRC/CompactList.kt $SRC/CompactListConverter.kt tools/wanted_test/CompactListTest.kt -include-runtime -d /tmp/compact_test.jar
java -cp /tmp/compact_test.jar CompactListTestKt "$@"
