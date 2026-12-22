#!/bin/bash

# Updates this deployment after a code change: the same steps as install.sh that depend on the code, without installing
# software or touching the Apache and network configuration. Builds the Java backend or links the CGI scripts, writes
# .htaccess, and copies the web app to WEB_DEPLOY_DIR if local.conf sets one (see web-deploy.sh).
# Run from the repository root, or with make deploy.

set -e

cd "$(dirname "$0")/.."

./script/local-conf.sh
TOMCAT_BACKEND_URL=`(source ./local.conf; echo "$TOMCAT_BACKEND_URL")`
if [ "z$TOMCAT_BACKEND_URL" != "z" ]
then
	./script/java-install.sh
else
	./script/cgi-setup.sh
fi
./script/htaccess-setup.sh
./script/web-deploy.sh
./script/permissions.sh
