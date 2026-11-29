#!/bin/bash

# Runs the Perl / Java parity tests (test/parity/README.md) from start to finish: builds the WAR,
# starts a separate Tomcat, runs the cases while showing each result, then stops that Tomcat.
#
#   script/backend-parity-tests.sh                    all cases
#   script/backend-parity-tests.sh --only rejected    only cases whose name contains "rejected"
#
# The arguments are passed to test/parity/parity.py. Needs the MySQL server described in the README.
# Settings can be set in the environment:
#   PARITY_WORK  directory for configs, Tomcat and the log (default ~/.cache/viper-parity)
#   PARITY_PORT  port for the test Tomcat (default 18080)
#   PARITY_MYSQL_HOST, PARITY_MYSQL_PORT, PARITY_MYSQL_ROOT_PASSWORD

set -e
set -o pipefail

cd "$(dirname "$0")/.."

export PARITY_WORK="${PARITY_WORK:-$HOME/.cache/viper-parity}"
PORT="${PARITY_PORT:-18080}"
export PARITY_MYSQL_HOST="${PARITY_MYSQL_HOST:-127.0.0.1}"
export PARITY_MYSQL_PORT="${PARITY_MYSQL_PORT:-33306}"
export PARITY_MYSQL_ROOT_PASSWORD="${PARITY_MYSQL_ROOT_PASSWORD:-parityroot}"
CATALINA_DIR="$PARITY_WORK/catalina"
LOG="$PARITY_WORK/parity.log"

# The password goes on the command line, as in setup-db.sh, so that ~/.my.cnf cannot override it.
if ! error=$(mysql -h"$PARITY_MYSQL_HOST" -P"$PARITY_MYSQL_PORT" -uroot "-p$PARITY_MYSQL_ROOT_PASSWORD" -e 'SELECT 1' 2>&1)
then
	echo "$error" | grep -v 'Using a password on the command line' >&2 || true
	echo "Cannot connect to MySQL at $PARITY_MYSQL_HOST:$PARITY_MYSQL_PORT. See test/parity/README.md." >&2
	exit 1
fi

mkdir -p "$PARITY_WORK"

# Stop a Tomcat left over from an earlier run that was killed.
test/parity/java-server.sh stop "$CATALINA_DIR"

# Otherwise the tests would run against whatever else is listening.
if (echo > "/dev/tcp/127.0.0.1/$PORT") 2>/dev/null
then
	echo "Port $PORT is already in use. Stop that server or set PARITY_PORT." >&2
	exit 1
fi

echo "Building the WAR..."
(cd java && mvn -q package -DskipTests)

# Tomcat needs java.conf when it starts.
python3 -u test/parity/parity.py --config-only

trap 'test/parity/java-server.sh stop "$CATALINA_DIR"' EXIT
test/parity/java-server.sh start "$CATALINA_DIR" java/target/viper.war "$PORT" "$PARITY_WORK/java.conf"

# -u shows each result as soon as the case finishes. The mysql password warnings are noise.
status=0
python3 -u test/parity/parity.py --java-url "http://127.0.0.1:$PORT" "$@" 2>&1 \
	| { grep --line-buffered -v 'Using a password on the command line' || true; } \
	| tee "$LOG" || status=$?

echo
if grep -q '^FAIL' "$LOG"
then
	echo "Failing cases:"
	grep '^FAIL' "$LOG"
fi
echo "Full log: $LOG"
exit $status
