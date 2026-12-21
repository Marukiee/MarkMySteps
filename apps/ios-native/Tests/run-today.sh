#!/bin/sh
# Compiles Today.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-today"
swiftc -o "$out" MarkMySteps/Today.swift Tests/Today/main.swift
"$out"
