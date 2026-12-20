#!/bin/sh
# Compiles ServerAddress.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-server-address"
swiftc -o "$out" MarkMySteps/ServerAddress.swift Tests/ServerAddress/main.swift
"$out"
