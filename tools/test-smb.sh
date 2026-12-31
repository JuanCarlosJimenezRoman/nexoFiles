#!/usr/bin/env bash
# Usage: test-smb.sh [screens]. Tests SmbShare, or the app itself, against a throwaway Samba server on localhost. Needs root and the "samba" package.
set -euo pipefail
export LC_ALL=C.UTF-8 # File names with accents need it.
cd "$(dirname "$0")/.."
command -v smbd >/dev/null || { echo "Instala samba: apt-get install samba" >&2; exit 1; }
[ "$(id -u)" = 0 ] || { echo "Ejecútalo como root: smbd necesita cambiar de usuario" >&2; exit 1; }
bash tools/fetch-libs.sh
libs=build/test-libs
port="${SMB_PORT:-14450}"
work="$(mktemp -d)"
server=
created=
cleanup() {
  [ -z "$server" ] || kill "$server" 2>/dev/null || true
  [ -z "$created" ] || userdel nexosmbtest 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT
if ! id nexosmbtest >/dev/null 2>&1; then useradd -M -s /usr/sbin/nologin nexosmbtest; created=1; fi
mkdir -p "$work"/{datos,estado,clases}
chmod 755 "$work"; chown nexosmbtest "$work/datos"
echo "nexosmbtest = ana" > "$work/users.map"
cat > "$work/smb.conf" <<CONF
[global]
  smb ports = $port
  interfaces = lo
  bind interfaces only = yes
  server role = standalone server
  server min protocol = ${SMB_MIN:-SMB2_02}
  server max protocol = ${SMB_MAX:-SMB3}
  server smb encrypt = ${SMB_ENCRYPT:-default}
  username map = $work/users.map
  map to guest = Bad User
  guest account = nexosmbtest
  private dir = $work/estado
  state directory = $work/estado
  cache directory = $work/estado
  lock directory = $work/estado
  pid directory = $work/estado
  ncalrpc dir = $work/estado/ncalrpc
  log file = $work/estado/log
  load printers = no
  disable spoolss = yes
[datos]
  path = $work/datos
  read only = no
[lectura]
  path = $work/datos
  read only = yes
[publico]
  path = $work/datos
  guest ok = yes
CONF
printf 'clave\nclave\n' | smbpasswd -c "$work/smb.conf" -s -a nexosmbtest >/dev/null
smbd -F -s "$work/smb.conf" >/dev/null 2>&1 &
server=$!
for _ in $(seq 50); do (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null && break; sleep 0.2; done
if [ "${1:-}" = screens ]; then
  # The same server, used from the app's screens on Robolectric.
  NEXO_SMB_PORT="$port" NEXO_SMB_DIR="$work/datos" bash gradlew :app:testDebugUnitTest --tests '*NetworkTest*' --rerun
  exit
fi
javac -encoding UTF-8 -cp "$libs/*" -d "$work/clases" app/src/main/java/com/nexofiles/app/core/*.java tools/SmbSmokeTest.java
java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -cp "$work/clases:$libs/*" SmbSmokeTest "$port" "$work/datos"
