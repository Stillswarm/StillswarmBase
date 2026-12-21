#!/usr/bin/env bash
# Configures (creates or updates) the GitHub Branch Ruleset on master for StillswarmBase.
# - Protects refs/heads/master only (feature/* and other branches are unaffected).
# - Requires a PR, 1 approving review (dismissed on push), and an up-to-date green "CI" check.
# - Grants Repository Admin (actor_id=5) pull_request-only bypass so the solo owner can
#   explicitly bypass self-approval on their own PRs while direct pushes to master stay blocked.
set -euo pipefail

REPO="${1:-Stillswarm/StillswarmBase}"
RULESET_NAME="Protect master (Option A CI Gate)"

PAYLOAD=$(cat <<JSON
{
  "name": "${RULESET_NAME}",
  "target": "branch",
  "enforcement": "active",
  "bypass_actors": [
    {
      "actor_id": 5,
      "actor_type": "RepositoryRole",
      "bypass_mode": "pull_request"
    }
  ],
  "conditions": {
    "ref_name": {
      "include": ["refs/heads/master"],
      "exclude": []
    }
  },
  "rules": [
    { "type": "deletion" },
    { "type": "non_fast_forward" },
    {
      "type": "pull_request",
      "parameters": {
        "required_approving_review_count": 1,
        "dismiss_stale_reviews_on_push": true,
        "require_code_owner_review": false,
        "require_last_push_approval": false,
        "required_review_thread_resolution": false
      }
    },
    {
      "type": "required_status_checks",
      "parameters": {
        "strict_required_status_checks_policy": true,
        "required_status_checks": [
          { "context": "CI" }
        ]
      }
    }
  ]
}
JSON
)

EXISTING_ID=$(gh api "repos/${REPO}/rulesets" --jq ".[] | select(.name == \"${RULESET_NAME}\") | .id" | head -n 1 || true)

if [[ -n "${EXISTING_ID}" ]]; then
  echo "Updating existing ruleset ${EXISTING_ID} on ${REPO}..."
  gh api -X PUT "repos/${REPO}/rulesets/${EXISTING_ID}" --input - <<< "${PAYLOAD}"
else
  echo "Creating ruleset '${RULESET_NAME}' on ${REPO}..."
  gh api -X POST "repos/${REPO}/rulesets" --input - <<< "${PAYLOAD}"
fi
