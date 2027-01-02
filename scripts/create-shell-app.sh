#!/usr/bin/env bash
# Scaffolds a standalone, buildable Stillswarm Play Store shell-app repository from starter-template.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEFAULT_FOUNDATION_VERSION="$(sed -n 's/^foundationVersion=//p' "$REPO_ROOT/gradle.properties" | tr -d '[:space:]')"

APP_NAME=""
PACKAGE_NAME=""
OUTPUT_DIR=""
DEEP_LINK_SCHEME=""
FOUNDATION_VERSION="$DEFAULT_FOUNDATION_VERSION"
INIT_GIT=false

usage() {
  cat <<'USAGE'
Usage:
  bash scripts/create-shell-app.sh \
    --name "Focus Timer" \
    --package com.stillswarm.focustimer \
    --output ../FocusTimer \
    [--scheme stillswarm-focustimer] \
    [--foundation-version 0.1.3] \
    [--init-git]
USAGE
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --name)
      APP_NAME="${2:-}"
      shift 2
      ;;
    --package)
      PACKAGE_NAME="${2:-}"
      shift 2
      ;;
    --output)
      OUTPUT_DIR="${2:-}"
      shift 2
      ;;
    --scheme)
      DEEP_LINK_SCHEME="${2:-}"
      shift 2
      ;;
    --foundation-version)
      FOUNDATION_VERSION="${2:-}"
      shift 2
      ;;
    --init-git)
      INIT_GIT=true
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "ERROR: Unknown argument: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

[[ -n "$APP_NAME" ]] || { echo "ERROR: --name is required" >&2; usage >&2; exit 1; }
[[ -n "$PACKAGE_NAME" ]] || { echo "ERROR: --package is required" >&2; usage >&2; exit 1; }
[[ -n "$OUTPUT_DIR" ]] || { echo "ERROR: --output is required" >&2; usage >&2; exit 1; }

if [[ ! "$PACKAGE_NAME" =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]]; then
  echo "ERROR: --package must be a valid lowercase dot-separated Android package name (e.g. com.stillswarm.focustimer)" >&2
  exit 1
fi
if [[ "$PACKAGE_NAME" == com.stillswarm.base* || "$PACKAGE_NAME" == "com.stillswarm.starter" ]]; then
  echo "ERROR: --package must not reuse com.stillswarm.base or com.stillswarm.starter" >&2
  exit 1
fi
if [[ ! "$FOUNDATION_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "ERROR: --foundation-version must be SemVer x.y.z (got '$FOUNDATION_VERSION')" >&2
  exit 1
fi

if [[ -z "$DEEP_LINK_SCHEME" ]]; then
  slug="$(printf '%s' "$APP_NAME" | tr '[:upper:]' '[:lower:]' | sed -E 's/[^a-z0-9]+/-/g; s/^-+//; s/-+$//')"
  [[ -n "$slug" ]] || slug="app"
  DEEP_LINK_SCHEME="stillswarm-${slug}"
fi
if [[ ! "$DEEP_LINK_SCHEME" =~ ^[a-z][a-z0-9+.-]*$ ]]; then
  echo "ERROR: --scheme must be a valid RFC URI scheme (got '$DEEP_LINK_SCHEME')" >&2
  exit 1
fi

if [[ -e "$OUTPUT_DIR" ]]; then
  if [[ ! -d "$OUTPUT_DIR" ]] || [[ -n "$(ls -A "$OUTPUT_DIR")" ]]; then
    echo "ERROR: --output '$OUTPUT_DIR' already exists and is not empty" >&2
    exit 1
  fi
fi

mkdir -p "$OUTPUT_DIR"
OUTPUT_ABS="$(cd "$OUTPUT_DIR" && pwd)"

# 1. Gradle wrapper & version catalog
mkdir -p "$OUTPUT_ABS/gradle/wrapper" "$OUTPUT_ABS/config/detekt" "$OUTPUT_ABS/scripts" \
  "$OUTPUT_ABS/.github/workflows" "$OUTPUT_ABS/.agents/skills/triage-feedback"
cp "$REPO_ROOT/gradlew" "$REPO_ROOT/gradlew.bat" "$OUTPUT_ABS/"
chmod +x "$OUTPUT_ABS/gradlew"
cp "$REPO_ROOT/gradle/wrapper/"* "$OUTPUT_ABS/gradle/wrapper/"
cp "$REPO_ROOT/gradle/gradle-daemon-jvm.properties" "$OUTPUT_ABS/gradle/"
cp "$REPO_ROOT/gradle/libs.versions.toml" "$OUTPUT_ABS/gradle/"
cp "$REPO_ROOT/config/detekt/detekt.yml" "$OUTPUT_ABS/config/detekt/"

# 2. Minimal Detekt-only build-logic included build
mkdir -p "$OUTPUT_ABS/build-logic/src/main/groovy/com/stillswarm/buildlogic"
cp "$REPO_ROOT/build-logic/settings.gradle.kts" "$OUTPUT_ABS/build-logic/"
cp "$REPO_ROOT/build-logic/src/main/groovy/com/stillswarm/buildlogic/DetektConventionPlugin.groovy" \
  "$OUTPUT_ABS/build-logic/src/main/groovy/com/stillswarm/buildlogic/"
cat > "$OUTPUT_ABS/build-logic/build.gradle.kts" <<'BUILD_LOGIC'
plugins { `groovy-gradle-plugin` }

repositories {
    mavenCentral()
    google()
}

gradlePlugin {
    plugins {
        register("detekt") {
            id = "stillswarm.detekt"
            implementationClass = "com.stillswarm.buildlogic.DetektConventionPlugin"
        }
    }
}
BUILD_LOGIC

# 3. Root Gradle files & .gitignore
cat > "$OUTPUT_ABS/settings.gradle.kts" <<SETTINGS
pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\\\.android.*")
                includeGroupByRegex("com\\\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository {
                maven {
                    name = "Stillswarm"
                    url = uri(
                        providers.environmentVariable("FOUNDATION_MAVEN_URL")
                            .orElse("https://maven.pkg.github.com/Stillswarm/StillswarmBase")
                            .get(),
                    )
                    if (url.scheme == "https") {
                        credentials {
                            username = providers.gradleProperty("githubPackagesUsername")
                                .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
                            password = providers.gradleProperty("githubPackagesToken")
                                .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
                        }
                    }
                }
            }
            filter { includeGroup("com.stillswarm.base") }
        }
    }
}

rootProject.name = "${APP_NAME}"
include(":app")
SETTINGS

cat > "$OUTPUT_ABS/build.gradle.kts" <<'ROOT_BUILD'
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
}
ROOT_BUILD

cat > "$OUTPUT_ABS/gradle.properties" <<GRADLE_PROPS
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
org.gradle.configuration-cache=true
kotlin.code.style=official

foundationGroup=com.stillswarm.base
foundationVersion=${FOUNDATION_VERSION}
GRADLE_PROPS

cat > "$OUTPUT_ABS/.gitignore" <<'GITIGNORE'
*.iml
.gradle/
.kotlin/
**/build/
local.properties
.DS_Store
/.idea/caches
/.idea/libraries
/.idea/modules.xml
/.idea/workspace.xml
/.idea/navEditor.xml
/.idea/assetWizardSettings.xml

# Secrets & environment-specific config
**/google-services.json
*.jks
*.keystore
GITIGNORE

# 4. Copy starter-template into app/ (excluding monorepo/template-only directories and local artifacts)
mkdir -p "$OUTPUT_ABS/app"
python3 - "$REPO_ROOT/starter-template" "$OUTPUT_ABS/app" "$PACKAGE_NAME" "$APP_NAME" "$DEEP_LINK_SCHEME" <<'PY'
import re
import shutil
import sys
from pathlib import Path

src_root = Path(sys.argv[1])
dst_root = Path(sys.argv[2])
pkg = sys.argv[3]
app_name = sys.argv[4]
scheme = sys.argv[5]

theme_suffix = "".join(part.capitalize() for part in re.split(r"[^A-Za-z0-9]+", app_name) if part) or "App"
theme_name = f"Theme.{theme_suffix}"
pkg_rel = Path(*pkg.split("."))
old_pkg_rel = Path("com", "stillswarm", "starter")

skip_top = {"build", ".gradle", "ci-templates", "AGENTS.md", ".agents", "README.md", "google-services.json"}
text_suffixes = {".kt", ".kts", ".java", ".xml", ".json", ".properties", ".pro", ".md"}

for src_path in src_root.rglob("*"):
    rel = src_path.relative_to(src_root)
    if rel.parts[0] in skip_top:
        continue
    if src_path.is_dir() or src_path.name == "google-services.json":
        continue

    rel_str = rel.as_posix()
    for split in ("src/main/java", "src/debug/java", "src/release/java", "src/test/java", "src/androidTest/java"):
        prefix = f"{split}/{old_pkg_rel.as_posix()}/"
        if rel_str.startswith(prefix):
            tail = rel_str[len(prefix):]
            rel = Path(split) / pkg_rel / tail
            break

    dst_path = dst_root / rel
    dst_path.parent.mkdir(parents=True, exist_ok=True)
    if src_path.suffix.lower() in text_suffixes:
        content = src_path.read_text(encoding="utf-8")
        if rel_str == "build.gradle.kts":
            content = content.replace("alias(libs.plugins.android.application)", "alias(libs.plugins.android.application)\n    alias(libs.plugins.play.publisher)", 1)
        content = content.replace("com.stillswarm.starter", pkg)
        content = content.replace("Theme.StillswarmStarter", theme_name)
        content = content.replace("stillswarm-starter-ci-placeholder", f"{scheme}-ci-placeholder")
        content = content.replace("stillswarm-starter", scheme)
        content = content.replace("Stillswarm Starter", app_name)
        dst_path.write_text(content, encoding="utf-8")
    else:
        shutil.copy2(src_path, dst_path)
PY

# 5. Root AGENTS.md, triage skill, workflows, helper scripts, and README.md
python3 - "$REPO_ROOT/starter-template/AGENTS.md" "$OUTPUT_ABS/AGENTS.md" "$APP_NAME" "$PACKAGE_NAME" "$DEEP_LINK_SCHEME" <<'PY'
import sys
from pathlib import Path

src = Path(sys.argv[1]).read_text(encoding="utf-8")
src = src.replace("Stillswarm Starter", sys.argv[3])
src = src.replace("com.stillswarm.starter", sys.argv[4])
src = src.replace("stillswarm-starter", sys.argv[5])
Path(sys.argv[2]).write_text(src, encoding="utf-8")
PY

cp "$REPO_ROOT/starter-template/.agents/skills/triage-feedback/SKILL.md" \
  "$OUTPUT_ABS/.agents/skills/triage-feedback/SKILL.md"
for check in verify-release-config.py test-release-config.py; do
  sed "s/com\\.stillswarm\\.starter/$PACKAGE_NAME/g" "$REPO_ROOT/starter-template/ci-templates/$check" > "$OUTPUT_ABS/scripts/$check"
done
cp "$REPO_ROOT/starter-template/ci-templates/ci.yml" "$OUTPUT_ABS/.github/workflows/ci.yml"
cp "$REPO_ROOT/starter-template/ci-templates/release.yml" "$OUTPUT_ABS/.github/workflows/release.yml"

for script_name in \
  verify-release-version.py \
  verify-play-screenshots.py \
  check-artifact-size.py \
  configure-branch-ruleset.sh; do
  cp "$REPO_ROOT/scripts/$script_name" "$OUTPUT_ABS/scripts/$script_name"
done
chmod +x "$OUTPUT_ABS/scripts/configure-branch-ruleset.sh"

cat > "$OUTPUT_ABS/README.md" <<README
# ${APP_NAME}

Play Store shell app generated from \`StillswarmBase/starter-template\` using \`com.stillswarm.base:foundation-*:${FOUNDATION_VERSION}\`.

- **Application ID:** \`${PACKAGE_NAME}\`
- **Deep link scheme:** \`${DEEP_LINK_SCHEME}://app/{home|premium|settings|about}\`

## Local Setup & Verification

Configure GitHub Packages credentials in \`~/.gradle/gradle.properties\` (\`githubPackagesUsername\` / \`githubPackagesToken\` with classic \`read:packages\`), then run:

\`\`\`sh
./gradlew detekt testDebugUnitTest lintRelease assembleDebug assembleRelease
\`\`\`

See \`AGENTS.md\` for architecture conventions, Firebase/Play Billing/Feedback setup, and Option A releases.
README

if [[ "$INIT_GIT" == "true" ]]; then
  git -C "$OUTPUT_ABS" init -b master >/dev/null
  git -C "$OUTPUT_ABS" add -A
  git -C "$OUTPUT_ABS" commit -m "chore: scaffold ${APP_NAME} from StillswarmBase starter-template" >/dev/null
fi

echo "Scaffolded ${APP_NAME} (${PACKAGE_NAME}) at ${OUTPUT_ABS}"
