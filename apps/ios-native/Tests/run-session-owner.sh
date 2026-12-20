#!/bin/sh
# Compiles SessionOwner.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-session-owner"
swiftc -o "$out" MarkMySteps/SessionOwner.swift Tests/SessionOwner/main.swift
"$out"
