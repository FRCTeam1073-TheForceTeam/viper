#!/bin/bash

# Pushes the web app to the live servers over ssh (push-dir), into the same WEB_DEPLOY_DIR that local.conf names, so the
# servers need no checkout of this repository and no credential for this machine.
#
# Each copy of the repository is one deployment, so its local.conf says what to build (the generated .htaccess and CGI
# links depend on it) and where to put it. local.conf itself is not pushed: the servers keep their own at
# $WEB_DEPLOY_DIR/local.conf, with the secrets.
# Not touched on the servers: www/data/ (except its .htaccess) and the site's own www/local.* files (local.js, local.css,
# the logo and background). The web server writes local.js.
# With TOMCAT_BACKEND_URL in local.conf, release the Java backend too: make release-war.
#
# Usage: script/release-web.sh
# Environment: PUSH_DRY_RUN=1 shows what would change. PUSH_SERVERS limits the servers. See push-dir.

set -e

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
cp local.conf "$STAGE/local.conf"
(cd "$STAGE" && ./script/htaccess-setup.sh && ./script/cgi-setup.sh)
rm -rf "$STAGE/script" "$STAGE/local.conf"

PUSH_ROOT="${WEB_DEPLOY_DIR%/*}" push-dir "$STAGE" "${WEB_DEPLOY_DIR##*/}" -- \
	--exclude=/local.conf --include=/www/data/.htaccess '--exclude=/www/data/*' '--exclude=/www/local.*'
