#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
'mvn' '--batch-mode' '--no-transfer-progress' '--quiet' 'dependency:go-offline'
'java' 'scripts/Check.java'
