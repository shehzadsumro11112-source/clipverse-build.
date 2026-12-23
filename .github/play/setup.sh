#!/usr/bin/env bash
# ClipVerse -> Google Play: run ONCE in Google Cloud Shell (https://shell.cloud.google.com), with the Google account of the Firebase project.
# Makes a helper account ("play-upload") that has no password and no key file. Only the branch "play" of the GitHub project
# shehzadsumro11112-source/clipverse-build. can use it. It cannot touch the database, users or videos of ClipVerse.
# What it may do on Google Play is decided in Play Console (Users and permissions), and can be taken away there at any time.
set -uo pipefail
PROJECT="${1:-clipverse-df27c}"
REPO_ID=1478276854                       # the project's number on GitHub: stays the same even if it is renamed
NAME=play-upload
MAIL="$NAME@$PROJECT.iam.gserviceaccount.com"
ok()   { printf '  \033[32mOK\033[0m  %s\n' "$*"; }
fail() { printf '\n\033[31mSTOPPED: %s\033[0m\n' "$*"; exit 1; }
G() { gcloud --project="$PROJECT" --quiet "$@"; }
try() { # what, command ... : a new account needs a few seconds until Google knows it everywhere
  local what="$1" out; shift
  for i in 1 2 3 4 5 6; do if out="$("$@" 2>&1)"; then ok "$what"; return 0; fi; sleep "${WAIT:-6}"; done
  printf '%s\n' "$out" | tail -n 4; fail "$what"
}
echo "ClipVerse -> Google Play, one-time setup"
command -v gcloud >/dev/null || fail "Please run this in Google Cloud Shell: https://shell.cloud.google.com"
NUMBER="$(gcloud projects describe "$PROJECT" --format='value(projectNumber)' 2>/dev/null)"
[ -n "$NUMBER" ] || fail "The project $PROJECT is not visible for $(gcloud config get-value account 2>/dev/null). Open Cloud Shell with the Google account that you use for Firebase."
ok "project $PROJECT"
try "Google services switched on" G services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
G iam service-accounts describe "$MAIL" >/dev/null 2>&1 || try "helper account made" G iam service-accounts create "$NAME" --display-name="ClipVerse Play upload"
G iam workload-identity-pools describe github --location=global >/dev/null 2>&1 || try "trust for GitHub made" G iam workload-identity-pools create github --location=global --display-name=GitHub
RULES=(--location=global --workload-identity-pool=github --attribute-mapping="google.subject=assertion.sub,attribute.repo=assertion.repository_id" --attribute-condition="assertion.repository_id == '$REPO_ID' && assertion.ref == 'refs/heads/play'")
if G iam workload-identity-pools providers describe clipverse --location=global --workload-identity-pool=github >/dev/null 2>&1; then
  try "only this project, only the branch play" G iam workload-identity-pools providers update-oidc clipverse "${RULES[@]}"
else
  try "only this project, only the branch play" G iam workload-identity-pools providers create-oidc clipverse --issuer-uri=https://token.actions.githubusercontent.com "${RULES[@]}"
fi
try "GitHub may use the helper account" G iam service-accounts add-iam-policy-binding "$MAIL" --role=roles/iam.workloadIdentityUser --member="principalSet://iam.googleapis.com/projects/$NUMBER/locations/global/workloadIdentityPools/github/attribute.repo/$REPO_ID"
printf '\n\033[1mDONE. Two things are needed now:\033[0m\n\n1) Invite this email in Play Console:\n\n   %s\n\n2) Send this number to Claude (it is not a secret):\n\n   PROJECT NUMBER: %s\n\n' "$MAIL" "$NUMBER"
