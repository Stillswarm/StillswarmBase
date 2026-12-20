#!/usr/bin/env bash
# Configures GitHub Branch Ruleset on master for StillswarmBase (requires repo admin gh auth).
set -euo pipefail

REPO="${1:-Stillswarm/StillswarmBase}"

gh api -X POST "repos/${REPO}/rulesets" \
  --input - <<'JSON'
{
  "name": "Protect master (Option A CI Gate)",
  "target": "branch",
  "enforcement": "active",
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
        "required_approving_review_count": 0,
        "dismiss_stale_reviews_on_push": false,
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
