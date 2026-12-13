#!/usr/bin/env bash
# Sends the "a new build is out" push (Firebase Cloud Messaging, topic app-updates) so phones
# update right away instead of at their next check. Needs FCM_SERVICE_ACCOUNT: the JSON key of a
# Firebase service account (see FIREBASE.md). Without it this does nothing.
# Usage: notify-update.sh <versionCode>
set -euo pipefail
version="${1:?versionCode}"
if [ -z "${FCM_SERVICE_ACCOUNT:-}" ]; then
  echo "FCM_SERVICE_ACCOUNT not set: skipping the instant update push (phones still update on their next check)."
  exit 0
fi

key_file="$(mktemp)"; trap 'rm -f "$key_file"' EXIT
printf '%s' "$FCM_SERVICE_ACCOUNT" | jq -r .private_key > "$key_file"
email="$(printf '%s' "$FCM_SERVICE_ACCOUNT" | jq -r .client_email)"
project="$(printf '%s' "$FCM_SERVICE_ACCOUNT" | jq -r .project_id)"

b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
now="$(date +%s)"
header="$(printf '{"alg":"RS256","typ":"JWT"}' | b64url)"
claims="$(jq -cn --arg iss "$email" --argjson iat "$now" --argjson exp "$((now + 600))" \
  '{iss: $iss, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: "https://oauth2.googleapis.com/token", iat: $iat, exp: $exp}' | b64url)"
signature="$(printf '%s.%s' "$header" "$claims" | openssl dgst -sha256 -sign "$key_file" | b64url)"
jwt="$header.$claims.$signature"

token="$(curl -sS --fail-with-body https://oauth2.googleapis.com/token \
  --data-urlencode grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer \
  --data-urlencode "assertion=$jwt" | jq -r .access_token)"

jq -n --arg v "$version" '{message: {topic: "app-updates", data: {type: "app-update", versionCode: $v}, android: {priority: "high", ttl: "3600s"}}}' |
  curl -sS --fail-with-body -X POST "https://fcm.googleapis.com/v1/projects/$project/messages:send" \
    -H "Authorization: Bearer $token" -H "Content-Type: application/json" --data @-
echo
echo "Sent the update push for build $version."
