#!/usr/bin/env bash
# Tells Coolify to pull the image tagged latest and restart the panel. Used by the build and the rollback workflow.
# COOLIFY_WEBHOOK is the resource's Deploy Webhook (Webhooks tab: .../api/v1/deploy?uuid=...), not the GitHub webhook,
# which answers 200 "Nothing to do" to anything that is not a GitHub event.
set -euo pipefail
response=$(curl --fail-with-body --silent --show-error --max-time 60 --request POST "$COOLIFY_WEBHOOK" \
  --header "Authorization: Bearer $COOLIFY_TOKEN") || { echo "$response"; exit 1; }
echo "$response"
grep -q '"deployments"' <<< "$response"
