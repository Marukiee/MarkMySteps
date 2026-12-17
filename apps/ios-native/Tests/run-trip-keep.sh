#!/bin/sh
# Compiles TripKeep.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-trip-keep"
swiftc -o "$out" MarkMySteps/FollowLogic.swift MarkMySteps/TripKeep.swift Tests/TripKeep/main.swift
"$out"
