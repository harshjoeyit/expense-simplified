#!/usr/bin/env bash
set -e

# Ensure script runs from the project root directory
PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${PROJECT_ROOT}"

mvn spring-boot:run -Dspring-boot.run.jvmArguments="-Dspring.profiles.active=dev" "$@"
