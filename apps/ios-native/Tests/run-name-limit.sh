#!/bin/sh
# Compiles NameLimit.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-name-limit"
swiftc -o "$out" MarkMySteps/NameLimit.swift Tests/NameLimit/main.swift
"$out"
