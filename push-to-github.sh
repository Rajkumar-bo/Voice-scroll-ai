#!/usr/bin/env bash
set -e

# ==============================================================================
# Push to GitHub Helper Script for Remote MCP
#
# Use this script when the AI Studio "Push to GitHub" UI button is disabled,
# greyed out, or failing.
#
# Usage:
#   ./push-to-github.sh <GITHUB_REPO_URL_OR_SLUG> [PERSONAL_ACCESS_TOKEN]
#
# Examples:
#   ./push-to-github.sh https://github.com/myusername/remote-mcp.git
#   ./push-to-github.sh myusername/remote-mcp ghp_yourPersonalAccessToken123
# ==============================================================================

REPO_INPUT="$1"
TOKEN="$2"

if [ -z "$REPO_INPUT" ]; then
  echo "Usage: ./push-to-github.sh <repo-url-or-slug> [personal-access-token]"
  echo ""
  echo "Examples:"
  echo "  ./push-to-github.sh https://github.com/myusername/remote-mcp.git"
  echo "  ./push-to-github.sh myusername/remote-mcp ghp_xxxxxxxxxxxxxxxxxxxx"
  echo ""
  echo "Tip: Create a new empty repository on https://github.com/new first (do not initialize with README)."
  exit 1
fi

# Normalize repo URL
if [[ "$REPO_INPUT" =~ ^https://github.com/ ]]; then
  CLEAN_URL="${REPO_INPUT%.git}.git"
elif [[ "$REPO_INPUT" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
  CLEAN_URL="https://github.com/${REPO_INPUT}.git"
else
  CLEAN_URL="$REPO_INPUT"
fi

# Inject personal access token into HTTPS URL if provided
if [ -n "$TOKEN" ]; then
  AUTH_URL=$(echo "$CLEAN_URL" | sed "s#https://#https://${TOKEN}@#")
else
  AUTH_URL="$CLEAN_URL"
fi

echo "==> Configuring Git repository..."
git config --global --add safe.directory "$PWD" 2>/dev/null || true
git config user.name "${GIT_AUTHOR_NAME:-Remote MCP Builder}"
git config user.email "${GIT_AUTHOR_EMAIL:-builder@remotemcp.local}"

if [ ! -d ".git" ]; then
  git init -b main
else
  git branch -M main 2>/dev/null || true
fi

echo "==> Staging project files..."
git add .

if git diff-index --quiet HEAD -- 2>/dev/null; then
  echo "==> No changes to commit."
else
  echo "==> Creating commit..."
  git commit -m "Remote MCP v2.0 with automated GitHub Actions APK release workflow"
fi

echo "==> Setting remote origin..."
if git remote | grep -q "^origin$"; then
  git remote set-url origin "$AUTH_URL"
else
  git remote add origin "$AUTH_URL"
fi

echo "==> Pushing to GitHub (main branch)..."
git push -u origin main

echo ""
echo "=============================================================================="
echo " SUCCESS! Project pushed to GitHub."
echo " The automated APK build workflow (.github/workflows/build-and-release-apk.yml)"
echo " is now running in your GitHub repository Actions tab."
echo "=============================================================================="
