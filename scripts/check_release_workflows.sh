#!/usr/bin/env bash
# Fails if a workflow job that can read the release signing key, or that may publish a release, also runs an
# action that is not GitHub's own or from this repository, or if a signing secret is written where later steps see it.
set -euo pipefail
cd "$(dirname "$0")/.."
hits=$(awk '
  function report() {
    if (guarded) for (i = 1; i <= n; i++) print found[i]
    guarded = 0; n = 0
  }
  FNR == 1 { report(); in_jobs = 0 }
  /^jobs:/ { in_jobs = 1; next }
  in_jobs && /^  [A-Za-z0-9_-]+:/ { report() }
  /^[[:space:]]*#/ { next }
  /secrets\.SONORA_|contents:[[:space:]]*write/ { guarded = 1 }
  /uses:/ && !/uses:[[:space:]]*(actions\/|\.\/)/ { found[++n] = FILENAME ":" FNR ": third-party action: " $0 }
  # The shared Gradle setup runs a third-party action unless told not to.
  /uses:[[:space:]]*\.\/\.github\/actions\/gradle-setup/ { setup = FILENAME ":" FNR; getline a; getline b
    if ((a b) !~ /gradle-action:[[:space:]]*"false"/) found[++n] = setup ": gradle-setup without gradle-action: \"false\"" }
  /SONORA_KEY.*(GITHUB_ENV|GITHUB_OUTPUT)|echo "SONORA_KEY/ { print FILENAME ":" FNR ": signing secret passed on to later steps: " $0 }
  END { report() }
' .github/workflows/*.yml)
if [ -n "$hits" ]; then
  echo "Release workflows must keep the signing key and write access away from third-party actions:" >&2
  echo "$hits" >&2
  exit 1
fi
echo "Release workflow check passed."
