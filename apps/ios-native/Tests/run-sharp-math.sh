#!/bin/sh
# Compiles SharpMath.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-sharp-math"
swiftc -o "$out" MarkMySteps/SharpMath.swift Tests/SharpMath/main.swift
"$out"
