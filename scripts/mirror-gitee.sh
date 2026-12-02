#!/usr/bin/env bash
# Sao lưu kho mã nguồn sang Gitee: tự tạo kho nếu chưa có, đẩy main và mọi tag, tùy chọn tạo Gitee Release kèm APK.
#
# Cách dùng:
#   GITEE_TOKEN=xxxx ./scripts/mirror-gitee.sh                    # Tạo kho (nếu chưa có) + đẩy main và tag
#   GITEE_TOKEN=xxxx ./scripts/mirror-gitee.sh --release v0.3.35   # Tạo thêm Release và tải APK từ release-artifacts
#
# Token: Gitee -> Settings -> Private Tokens, cấp quyền projects.
# Biến môi trường tùy chọn: GITEE_REPO (mặc định StudyOnTV), GITEE_LOGIN (mặc định lấy từ chủ sở hữu token).
set -euo pipefail

TOKEN="${GITEE_TOKEN:-}"
REPO="${GITEE_REPO:-StudyOnTV}"
RELEASE_TAG=""
[[ "${1:-}" == "--release" ]] && RELEASE_TAG="${2:-}"

if [[ -z "$TOKEN" ]]; then
  echo "Thiếu GITEE_TOKEN: Gitee -> Settings -> Private Tokens (quyền projects)" >&2
  exit 1
fi

PYTHON_BIN="$(command -v python3 || command -v python || true)"
if [[ -z "$PYTHON_BIN" ]]; then
  echo "Thiếu python3 hoặc python để phân tích phản hồi API" >&2
  exit 1
fi

export GITEE_TOKEN="$TOKEN"

api() { curl -q -sS -H "Content-Type: application/json" "$@"; }
curl_escape() { printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g'; }
ESCAPED_TOKEN="$(curl_escape "$TOKEN")"

if [[ -n "${GITEE_LOGIN:-}" ]]; then
  LOGIN="$GITEE_LOGIN"
else
  LOGIN="$(
    printf 'header = "Authorization: token %s"\n' "$ESCAPED_TOKEN" \
      | api -K - "https://gitee.com/api/v5/user" \
      | "$PYTHON_BIN" -c 'import sys,json;print(json.load(sys.stdin).get("login",""))'
  )"
fi

if [[ -z "$LOGIN" ]]; then
  echo "Token không hợp lệ hoặc không có quyền đọc thông tin tài khoản" >&2
  exit 1
fi
echo "Tài khoản Gitee: $LOGIN, kho: $REPO"

# 1. Tạo kho (nếu đã tồn tại thì bỏ qua)
created="$(
  GITEE_REPO="$REPO" "$PYTHON_BIN" - <<'PY' | api -X POST "https://gitee.com/api/v5/user/repos" -d @- | "$PYTHON_BIN" -c 'import sys,json;d=json.load(sys.stdin);print("ok" if d.get("full_name") else d.get("message",""))'
import json, os
print(json.dumps({
    "access_token": os.environ["GITEE_TOKEN"],
    "name": os.environ["GITEE_REPO"],
    "has_issues": True,
    "has_wiki": False,
    "private": False,
    "auto_init": False,
}))
PY
)"
echo "Tạo kho: $created"

# Đặt lại chế độ công khai một lần nữa để đảm bảo kho không bị đặt riêng tư mặc định
GITEE_REPO="$REPO" "$PYTHON_BIN" - <<'PY' | api -X PATCH "https://gitee.com/api/v5/repos/$LOGIN/$REPO" -d @- >/dev/null || true
import json, os
print(json.dumps({
    "access_token": os.environ["GITEE_TOKEN"],
    "private": False,
    "name": os.environ["GITEE_REPO"],
}))
PY

REMOTE_URL="https://gitee.com/$LOGIN/$REPO.git"
# 2. Đẩy main và mọi tag qua credential helper tạm từ biến môi trường
git -c credential.helper= \
    -c 'credential.helper=!f() { [ "${1:-}" = get ] || exit 0; printf "username=oauth2\npassword=%s\n" "$GITEE_TOKEN"; }; f' \
    push "$REMOTE_URL" main --tags 2>&1 | sed "s#$TOKEN#***#g"
git remote remove gitee >/dev/null 2>&1 || true
git remote add gitee "$REMOTE_URL"

# 3. Tùy chọn: tạo Gitee Release và đính kèm tệp APK
if [[ -n "$RELEASE_TAG" ]]; then
  desc_file="release-artifacts/RELEASE_NOTES-$RELEASE_TAG.md"
  if [[ -f "$desc_file" ]]; then desc="$(cat "$desc_file")"; else desc="$(git tag -l --format='%(contents)' "$RELEASE_TAG")"; fi
  commit="$(git rev-list -n1 "$RELEASE_TAG")"
  rid="$(
    RELEASE_TAG="$RELEASE_TAG" RELEASE_BODY="$desc" RELEASE_COMMIT="$commit" "$PYTHON_BIN" - <<'PY' | api -X POST "https://gitee.com/api/v5/repos/$LOGIN/$REPO/releases" -d @- | "$PYTHON_BIN" -c 'import sys,json;d=json.load(sys.stdin);print(d.get("id",""))'
import json, os
tag = os.environ["RELEASE_TAG"]
print(json.dumps({
    "access_token": os.environ["GITEE_TOKEN"],
    "tag_name": tag,
    "name": tag,
    "body": os.environ["RELEASE_BODY"],
    "target_commitish": os.environ["RELEASE_COMMIT"],
    "prerelease": False,
}))
PY
  )"
  if [[ -z "$rid" ]]; then
    echo "Tạo Release thất bại (tag có thể đã có Release), bỏ qua đính kèm" >&2
  else
    for f in release-artifacts/*"$RELEASE_TAG".apk; do
      [[ -f "$f" ]] || continue
      echo "Đang tải lên: $(basename "$f")"
      printf 'form = "access_token=%s"\n' "$ESCAPED_TOKEN" \
        | curl -q -sS -K - -X POST "https://gitee.com/api/v5/repos/$LOGIN/$REPO/releases/$rid/attach_files" \
          -F "file=@$f" >/dev/null
    done
  fi
fi

echo "Hoàn tất: https://gitee.com/$LOGIN/$REPO"
