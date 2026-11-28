#!/bin/bash
# Run the Java WAR in an isolated Tomcat instance for parity tests.
#   java-server.sh start <base-dir> <war> <port> <viper-conf>
#   java-server.sh stop  <base-dir>
# The Tomcat PID is kept in <base-dir>/tomcat.pid, so stop only ever signals that instance.
set -e
set -uo pipefail
CMD="$1"; BASE="$2"
CATALINA_HOME="${CATALINA_HOME:-/usr/share/tomcat10}"
TOMCAT_DEFAULTS="${TOMCAT_DEFAULTS:-/usr/share/tomcat10/etc}"

case "$CMD" in
start)
	WAR="$3"; PORT="$4"; CONF="$5"
	rm -rf "$BASE"; mkdir -p "$BASE"/{conf,webapps,logs,temp,work}
	cp -r "$TOMCAT_DEFAULTS"/* "$BASE/conf/"
	sed -i "s/port=\"8080\"/port=\"$PORT\"/" "$BASE/conf/server.xml"
	sed -i 's/<Server port="8005"/<Server port="-1"/' "$BASE/conf/server.xml"
	cp "$WAR" "$BASE/webapps/${CONTEXT_NAME:-ROOT}.war"
	(
	export CATALINA_HOME CATALINA_BASE="$BASE" VIPER_CONF="$CONF"
	export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
	nohup "$CATALINA_HOME/bin/catalina.sh" run > "$BASE/logs/console.log" 2>&1 &
	echo $! > "$BASE/tomcat.pid"
	)
	for _ in $(seq 1 60); do
	curl -s -o /dev/null "http://127.0.0.1:$PORT/" 2>/dev/null && { echo "java backend up on $PORT"; exit 0; }
	sleep 1
	done
	echo "java backend did not start; see $BASE/logs/console.log" >&2; exit 1
	;;
stop)
	if [ -f "$BASE/tomcat.pid" ]; then
	PID="$(cat "$BASE/tomcat.pid")"
	kill "$PID" 2>/dev/null || true
	for _ in $(seq 1 20); do kill -0 "$PID" 2>/dev/null || break; sleep 0.5; done
	rm -f "$BASE/tomcat.pid"
	echo "java backend stopped"
	fi
	;;
*)
	echo "usage: $0 start|stop ..." >&2; exit 2;;
esac
