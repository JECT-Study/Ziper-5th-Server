#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# Dedicated project and random ports/credentials protect an existing local setup.
unset COMPOSE_FILE COMPOSE_PROJECT_NAME COMPOSE_PROFILES
unset POSTGRES_PASSWORD DB_PASSWORD MIGRATION_PASSWORD JWT_SECRET_BASE64
unset APP_RUNTIME_MODE SWAGGER_ENABLED PORT
unset SENTRY_ENABLED SENTRY_DSN SENTRY_ENVIRONMENT SENTRY_RELEASE SENTRY_TRACES_SAMPLE_RATE
work=$(mktemp -d)
project="ziper-smoke-$(date +%s)-$$"
export ZIPER_ENV_FILE="$work/local.env"
python3 - "$ZIPER_ENV_FILE" <<'PY'
import base64, pathlib, secrets, sys
text = pathlib.Path('.env.example').read_text()
for name in ('ADMIN', 'APP', 'MIGRATION'):
    text = text.replace(f'REPLACE_WITH_RANDOM_{name}_PASSWORD', secrets.token_hex(32))
text = text.replace('REPLACE_WITH_BASE64_ENCODED_32_RANDOM_BYTES', base64.b64encode(secrets.token_bytes(32)).decode())
pathlib.Path(sys.argv[1]).write_text(text)
PY
export APP_PORT=0 DB_PORT=0
compose() { docker compose --env-file "$ZIPER_ENV_FILE" -f compose.yml -p "$project" "$@"; }
cleanup() {
  result=$?
  if [ "$result" -ne 0 ]; then
    mkdir -p build/reports/container-smoke
    compose logs --no-color > build/reports/container-smoke/compose.log 2>&1 || true
    cat build/reports/container-smoke/compose.log >&2
  fi
  compose down --volumes --remove-orphans >/dev/null 2>&1 || true
  rm -rf "$work"
  exit "$result"
}
trap cleanup EXIT
# CI supplies its tested artifact; local invocation builds once, then packages it.
if [ "${ZIPER_PREBUILT_ARTIFACT:-false}" != true ]; then
  SENTRY_UPLOAD=false ./gradlew --no-daemon bootJar
fi
image="$project:release"
docker build --target release --tag "$image" .
python3 scripts/verify-release-artifact.py --image "$image"
cat > "$work/release.yml" <<YAML
services:
  app:
    image: $image
    read_only: true
    tmpfs:
      - /tmp:size=134217728,mode=1777
    cap_drop: [ALL]
    security_opt: [no-new-privileges:true]
YAML
compose() { docker compose --env-file "$ZIPER_ENV_FILE" -f compose.yml -f "$work/release.yml" -p "$project" "$@"; }
compose up --no-build --wait --wait-timeout 240
address=$(compose port app 8080)
base="http://$address"
probe() {
  local path=$1 expected=$2 code
  code=$(curl --silent --show-error --max-time 15 -D "$work/headers" -o /dev/null -w '%{http_code}' "$base$path") || return 1
  [ "$code" = "$expected" ] || return 1
  tr -d '\r' < "$work/headers" | grep -Eiq '^cache-control:.*no-store' || return 1
}
await_probe() {
  local path=$1 expected=$2
  for ((i=0; i<60; i++)); do
    if probe "$path" "$expected"; then return 0; fi
    sleep 2
  done
  echo "Failed health contract: $path expected $expected with Cache-Control no-store" >&2
  return 1
}
await_probe /livez 200
await_probe /readyz 200
smoke_user_id=$(compose exec -T db psql -q -U ziper_admin -d ziper -tAc "INSERT INTO ziper.users (email, nickname) VALUES ('smoke@example.com', 'smokeuser') RETURNING id;" | head -n 1 | tr -d '[:space:]')
python3 - "$ZIPER_ENV_FILE" "$base" "$smoke_user_id" <<'PY'
import base64, hashlib, hmac, json, pathlib, struct, sys, time, urllib.request, zlib

env_path, base_url, user_id = sys.argv[1], sys.argv[2], sys.argv[3]
env = {}
for line in pathlib.Path(env_path).read_text().splitlines():
    if '=' in line and not line.startswith('#'):
        key, value = line.split('=', 1)
        env[key.strip()] = value.strip()

def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b'=').decode('ascii')

now = int(time.time())
header = b64url(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
payload = b64url(json.dumps({
    'iss': env.get('JWT_ISSUER') or 'ziper-server',
    'aud': [env.get('JWT_AUDIENCE') or 'ziper-api'],
    'sub': user_id,
    'iat': now,
    'exp': now + 300,
    'type': 'access',
}, separators=(',', ':')).encode())
secret = base64.b64decode(env['JWT_SECRET_BASE64'])
signing_input = f'{header}.{payload}'.encode('ascii')
signature = b64url(hmac.new(secret, signing_input, hashlib.sha256).digest())
token = f'{header}.{payload}.{signature}'

def png_chunk(chunk_type: bytes, data: bytes) -> bytes:
    crc = zlib.crc32(chunk_type + data) & 0xffffffff
    return struct.pack('>I', len(data)) + chunk_type + data + struct.pack('>I', crc)

raw_scanlines = b'\x00' + (b'\x30\x60\x90' * 4)
png_bytes = (
    b'\x89PNG\r\n\x1a\n'
    + png_chunk(b'IHDR', struct.pack('>IIBBBBB', 4, 4, 8, 2, 0, 0, 0))
    + png_chunk(b'IDAT', zlib.compress(raw_scanlines * 4))
    + png_chunk(b'IEND', b'')
)

boundary = '----ZiperSmokeBoundary7MA4YWxkTrZu0gW'
body = (
    f'--{boundary}\r\n'
    'Content-Disposition: form-data; name="file"; filename="smoke.png"\r\n'
    'Content-Type: image/png\r\n\r\n'
).encode('ascii') + png_bytes + f'\r\n--{boundary}--\r\n'.encode('ascii')

request = urllib.request.Request(
    f'{base_url}/api/v1/files/images',
    data=body,
    method='POST',
    headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': f'multipart/form-data; boundary={boundary}',
    },
)
with urllib.request.urlopen(request, timeout=15) as response:
    if response.status != 201:
        raise SystemExit(f'Expected 201 from WebP upload smoke test, got {response.status}')
    data = json.loads(response.read().decode('utf-8'))
    if data.get('contentType') != 'image/webp' or not isinstance(data.get('fileSize'), int) or data['fileSize'] <= 0:
        raise SystemExit(f'Unexpected WebP upload response: {data}')
PY
compose stop db
await_probe /readyz 503
probe /livez 200
compose start db
await_probe /readyz 200
probe /livez 200
printf '%s\n' 'Container health, hardened WebP encoding, database outage, and recovery checks passed.'
