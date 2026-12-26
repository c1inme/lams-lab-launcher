#!/bin/bash
# Test EngineModel (Java thuần) trên Mac – không cần Android SDK.
set -e
cd "$(dirname "$0")/.."
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
javac -nowarn -source 8 -target 8 -encoding UTF-8 -d "$T" \
  src/com/lamslab/launcher/EngineModel.java \
  test/EngineModelTest.java
java -cp "$T" EngineModelTest
