#!/bin/sh

set -e

./script/local-conf.sh
./script/software-install.sh
DB_SETTINGS_COUNT=`grep -cE '^MYSQL_(HOST|PORT|DATABASE|USER|PASSWORD)=\".+\"' local.conf` || true
if [ $DB_SETTINGS_COUNT -ge 5 ]
then
	./script/db-schema.pl
fi
TOMCAT_BACKEND_URL=`(source ./local.conf; echo "$TOMCAT_BACKEND_URL")`
if [ "z$TOMCAT_BACKEND_URL" != "z" ]
then
	if [ $DB_SETTINGS_COUNT -lt 5 ]
	then
		echo "TOMCAT_BACKEND_URL is set in local.conf, but the MYSQL_* settings are not complete."
		echo "The Java backend only supports MySQL."
		exit 1
	fi
	./script/java-install.sh
else
	./script/cgi-setup.sh
fi
./script/htaccess-setup.sh
./script/web-deploy.sh
./script/permissions.sh
./script/apache-config.sh
./script/static-ip-enable.sh
./script/dhcp-enable.sh
./script/install-git-hooks.sh
