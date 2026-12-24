#!/bin/bash

# Pushes the web app to the live servers over ssh (push-dir), into the same WEB_DEPLOY_DIR that local.conf names, so the
# servers need no checkout of this repository and no credential for this machine.
#
# Each copy of the repository is one deployment, so its local.conf says where to put it (WEB_DEPLOY_DIR). What to build
# (the generated .htaccess and CGI links depend on it, for example whether the Java backend is proxied) comes from the
# server's own $WEB_DEPLOY_DIR/local.conf, so the release matches how that server is configured. It is read over ssh
# into the temporary build directory and never pushed back. LOCAL_CONF=1 builds from the local local.conf instead.
# Not touched on the servers: local.data/ (the password files of the team sites, which the virtual hosts name), www/data/ (except its .htaccess) and the site's own www/local.* files (local.js, local.css,
# the logo and background). The web server writes local.js.
# With TOMCAT_BACKEND_URL in local.conf, release the Java backend too: make release-war.
#
# Usage: script/release-web.sh
# Environment: LOCAL_CONF=1 builds from the local local.conf. PUSH_DRY_RUN=1 shows what would change. PUSH_SERVERS limits the servers. See push-dir.

set -e

LOCAL_CONF="${LOCAL_CONF:-}"
cd "$(dirname "$0")/.."

if [ ! -e local.conf ]
then
	echo "local.conf not found. Run from the repository root."
	exit 1
fi
if ! which push-dir &> /dev/null
then
	echo "push-dir not found on the PATH."
	exit 1
fi
WEB_DEPLOY_DIR=`(source ./local.conf; echo "$WEB_DEPLOY_DIR")`
case "$WEB_DEPLOY_DIR" in
	/*/*[!/]) ;;
	*) echo "local.conf needs WEB_DEPLOY_DIR set to an absolute directory, such as /var/www/viper"; exit 1 ;;
esac

STAGE=`mktemp -d`
trap 'rm -rf "$STAGE"' EXIT

# A copy of the code to build in, with the live settings as its local.conf.
rsync -a --exclude='/www/data/*' --exclude='/www/local.*' --exclude='/www/**.cgi' ./script ./www ./cgi ./pm "$STAGE/"
mkdir -p "$STAGE/www/data"
if [ -n "$LOCAL_CONF" ]
then
	cp local.conf "$STAGE/local.conf"
else
	LIVE_HOST="${PUSH_SERVERS:-}"
	[ -n "$LIVE_HOST" ] || LIVE_HOST=`foreachserver --quiet --list "${PUSH_TAG:-live}" | head -n 1`
	LIVE_HOST="${LIVE_HOST%% *}"
	if [ -z "$LIVE_HOST" ] || ! ssh "$LIVE_HOST" "cat '$WEB_DEPLOY_DIR/local.conf'" > "$STAGE/local.conf" || [ ! -s "$STAGE/local.conf" ]
	then
		echo "Could not read $WEB_DEPLOY_DIR/local.conf from ${LIVE_HOST:-a live server}. Put the server's local.conf there first, or set LOCAL_CONF=1 to build from the local local.conf."
		exit 1
	fi
fi
(cd "$STAGE" && ./script/htaccess-setup.sh && ./script/cgi-setup.sh)
# Only the database tools go to the servers (new-hosted-site.sh imports a team there)
find "$STAGE/script" -type f \( ! -name 'db-*' -o -name 'db-to-git*' \) -delete
find "$STAGE/script" -type d -empty -delete
rm -f "$STAGE/local.conf"

PUSH_ROOT="${WEB_DEPLOY_DIR%/*}" push-dir "$STAGE" "${WEB_DEPLOY_DIR##*/}" -- \
	--exclude=/local.conf --exclude=/local.data --include=/www/data/.htaccess '--exclude=/www/data/*' '--exclude=/www/local.*'
