#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.100 -- build the test image (JDK 21 + Maven 3.9 + Ghostscript)
#
# Host:    any machine with Docker (no sudo).
# Who:     agent or owner.
# Effect:  builds the local image ${TEST_IMAGE} from ${BASE_IMAGE} with the Debian/Ubuntu `ghostscript` package.
#          Nothing in the repository changes. OpenCV and ONNX Runtime natives come from the Maven jars, not the image.
# Inputs:  env.sh. Outputs: the image; stdout shows base digest, Java, Maven and gs versions.
# Usage:   bin/100-100-00-build-test-image.sh
set -euo pipefail
source "$(dirname "$0")/env.sh"
docker pull -q "${BASE_IMAGE}"
docker build -q -t "${TEST_IMAGE}" - <<DOCKERFILE
FROM ${BASE_IMAGE}
RUN apt-get update && apt-get install -y --no-install-recommends ghostscript && rm -rf /var/lib/apt/lists/*
DOCKERFILE
echo "base:  $(docker image inspect --format '{{index .RepoDigests 0}}' "${BASE_IMAGE}")"
echo "image: ${TEST_IMAGE} $(docker image inspect --format '{{.Id}}' "${TEST_IMAGE}")"
docker run --rm "${TEST_IMAGE}" bash -c 'java -version 2>&1 | head -1; mvn -v | head -1; echo "gs $(gs --version)"'
