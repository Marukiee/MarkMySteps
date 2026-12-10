#!/bin/sh
# Compiles FollowLogic.swift with its checks and runs them; no Xcode project, no simulator.
set -e
cd "$(dirname "$0")/.."
out="${TMPDIR:-/tmp}/mms-follow-logic"
swiftc -o "$out" MarkMySteps/FollowLogic.swift Tests/FollowLogic/main.swift
"$out"
