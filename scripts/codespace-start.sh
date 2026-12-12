#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
state="$root/.local-run/codespace"
mkdir -p "$state"
chmod 700 "$state"
exec 9>"$state/start.lock"
flock 9
umask 077
if [[ ! -f "$state/secrets.env" ]]; then
  secret_file=$(mktemp "$state/secrets.XXXXXX")
  printf 'POSTGRES_PASSWORD=%s\nJWT_SECRET=%s\nERCP_LOCAL_ADMIN_PASSWORD=%s\n' \
    "$(openssl rand -hex 32)" "$(openssl rand -base64 48)" "$(openssl rand -hex 24)" > "$secret_file"
  mv "$secret_file" "$state/secrets.env"
fi
set -a
source "$state/secrets.env"
set +a
for jdk in /usr/local/sdkman/candidates/java/21* /usr/lib/jvm/java-21*; do
  if [[ -x "$jdk/bin/java" ]]; then export JAVA_HOME="$jdk"; break; fi
done
export PATH="${JAVA_HOME:?Java 21 required}/bin:$PATH"
java -version
export RDS_PASSWORD="$POSTGRES_PASSWORD" SPRING_DATASOURCE_PASSWORD="$POSTGRES_PASSWORD" SPRING_DATASOURCE_USERNAME=ercp_dev
export SPRING_PROFILES_ACTIVE=local ERCP_LOCAL_ADMIN_USERNAME=local-admin ERCP_SPATIAL_ENABLED=true
if [[ -z "${CODESPACE_NAME:-}" && -r /workspaces/.codespaces/shared/environment-variables.json ]]; then
  CODESPACE_NAME=$(python3 -c 'import json; print(json.load(open("/workspaces/.codespaces/shared/environment-variables.json")).get("CODESPACE_NAME", ""))')
fi
export CORS_ORIGINS="http://localhost:4200,http://127.0.0.1:4200,https://${CODESPACE_NAME:?}-4200.${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN:-app.github.dev}"
export SPRING_JPA_SHOW_SQL=false EUREKA_CLIENT_ENABLED=false SPRING_CLOUD_DISCOVERY_ENABLED=false
export ERCP_SERVICES_INCIDENTURL=http://127.0.0.1:8080 ERCP_SERVICES_RESPONDERURL=http://127.0.0.1:8081
export ERCP_SERVICES_LOCATIONURL="$ERCP_SERVICES_RESPONDERURL" ERCP_SERVICES_VICTIMURL=http://127.0.0.1:8082
export ERCP_SERVICES_AUDITURL=http://127.0.0.1:8084 SERVER_ADDRESS=127.0.0.1
export ERCP_ERSS_SIMULATOR_ENABLED=false
db=ercp-spatial-db
for ((i=0;i<60;i++)); do
  if docker info >/dev/null 2>&1; then break; fi
  sleep 1
done
if ! docker image inspect ercp-spatial:pg17 >/dev/null 2>&1; then
  docker build -t ercp-spatial:pg17 .devcontainer/database
fi
if ! docker container inspect "$db" >/dev/null 2>&1; then
  docker run -d --name "$db" -e POSTGRES_PASSWORD -e POSTGRES_USER=ercp_dev \
    -p 127.0.0.1:55432:5432 -v ercp-spatial-data:/var/lib/postgresql/data ercp-spatial:pg17 >/dev/null
else
  docker start "$db" >/dev/null
fi
for ((i=0;i<60;i++)); do
  if docker exec "$db" pg_isready -U ercp_dev >/dev/null 2>&1; then break; fi
  sleep 1
done
for suffix in gateway incident responder victim location log user; do
  if [[ $(docker exec "$db" psql -U ercp_dev -d postgres -Atc "SELECT 1 FROM pg_database WHERE datname='ercp_$suffix'") != 1 ]]; then
    docker exec "$db" createdb -U ercp_dev "ercp_$suffix"
  fi
done
docker exec -i "$db" psql -v ON_ERROR_STOP=1 -U ercp_dev -d ercp_location < scripts/sql/address-directory.sql

services=(Api-Gateway-Server Incident-Service Responder-Service Victim-Service Audit-Service)
ports=(8888 8080 8081 8082 8084)
databases=(gateway incident responder victim log)
front="$root/Frontend-ERCP/emergency-response-platform"
revision=$(git rev-parse HEAD)
if [[ ! -f "$state/built" || $(cat "$state/built") != "$revision" || ! -f "$front/dist/emergency-response-platform/browser/index.html" ]]; then
  (cd "$front" && npm ci --no-audit --no-fund && npm run build)
  for svc in "${services[@]}"; do
    mvn -B -ntp -f "$root/Backend-ERCP/pom.xml" -pl "$svc" -am -DskipTests package > "$state/$svc-build.log" || { tail -30 "$state/$svc-build.log"; exit 1; }
  done
  printf '%s' "$revision" > "$state/built"
fi

# Restart only processes this script owns when their artifact revision changes.
start_one() {
  local name=$1 expected=$2 pidfile="$state/$1.pid" marker="$state/$1.revision"
  shift 2
  if [[ -f "$pidfile" ]]; then
    local pid; pid=$(cat "$pidfile")
    if [[ "$pid" =~ ^[0-9]+$ && -r "/proc/$pid/cmdline" ]] && tr '\0' '\n' < "/proc/$pid/cmdline" | grep -Fxq "$expected"; then
      if [[ -f "$marker" && $(cat "$marker") == "$revision" ]]; then return; fi
      kill "$pid"
      for ((attempt=0;attempt<60;attempt++)); do
        kill -0 "$pid" 2>/dev/null || break
        sleep 0.5
      done
    fi
  fi
  nohup "$@" > "$state/$name.log" 2>&1 < /dev/null 9>&- &
  echo $! > "$pidfile"
  printf '%s' "$revision" > "$marker"
}
# Stop only obsolete JVMs previously launched from this checkout.
for old in Log-Service Location-Service Eureka-Server User-Service; do
  [[ -f "$state/$old.pid" ]] || continue
  old_pid=$(cat "$state/$old.pid")
  if [[ "$old_pid" =~ ^[0-9]+$ && -r "/proc/$old_pid/cmdline" ]]; then
    while IFS= read -r -d '' arg; do
      if [[ "$arg" == "$root/Backend-ERCP/$old/target/"*.jar ]]; then
        kill "$old_pid"
        for ((i=0; i<60; i++)); do kill -0 "$old_pid" 2>/dev/null || break; sleep 0.5; done
        break
      fi
    done < "/proc/$old_pid/cmdline"
  fi
done
for i in "${!services[@]}"; do
  svc=${services[$i]}
  export SERVER_PORT=${ports[$i]} SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:55432/ercp_${databases[$i]}"
  jars=("$root/Backend-ERCP/$svc/target/"*.jar)
  role_env=()
  case "$svc" in
    Responder-Service) role_env=(ERCP_LOCATION_ENABLED=true ERCP_LOCATION_POOL_JDBCURL=jdbc:postgresql://127.0.0.1:55432/ercp_location
                                ERCP_LOCATION_POOL_USERNAME=ercp_dev ERCP_LOCATION_POOL_PASSWORD="$POSTGRES_PASSWORD");;
    Victim-Service) role_env=(ERCP_DIRECTORY_ENABLED=true ERCP_DIRECTORY_POOL_JDBCURL=jdbc:postgresql://127.0.0.1:55432/ercp_user
                             ERCP_DIRECTORY_POOL_USERNAME=ercp_dev ERCP_DIRECTORY_POOL_PASSWORD="$POSTGRES_PASSWORD");;
  esac
  start_one "$svc" "${jars[0]}" env "${role_env[@]}" "$JAVA_HOME/bin/java" -Xms32m -Xmx160m -XX:MaxMetaspaceSize=160m -XX:+UseSerialGC -jar "${jars[0]}"

done
start_one frontend "$root/scripts/serve-frontend.cjs" node "$root/scripts/serve-frontend.cjs"
for ((i=0;i<120;i++)); do
  if python3 scripts/codespace-ready.py; then
    echo "Ready: https://${CODESPACE_NAME}-4200.${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN:-app.github.dev}"
    exit 0
  fi
  sleep 3
done
echo "Startup timed out. Inspect $state/*-Service.log and $state/Api-Gateway-Server.log." >&2
exit 1
