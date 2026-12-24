#!/bin/bash

# Builds the Java backend, deploys it to Tomcat, and installs the configuration it reads.
# install.sh runs this only when TOMCAT_BACKEND_URL is set in local.conf.
#
#   local.conf                -> $VIPER_CONF_DIR/local.conf (default /etc/viper), readable by root and Tomcat's group only
#                                (world-readable when this machine has no tomcat group)
#   java/target/viper.war     -> $TOMCAT_WEBAPPS/viper.war  (served at /viper)
#
# Tomcat deploys a WAR dropped into its webapps directory without a restart. This script waits
# for Tomcat's log to report the deployment, so the install only succeeds once the backend is live.
# Settings: TOMCAT_WEBAPPS and TOMCAT_LOG come from local.conf.
# VIPER_CONF_DIR and SUDO can be set in the environment, for testing.

set -e

if [ ! -e local.conf ]
then
	echo "local.conf not found. Run from the repository root."
	exit 1
fi
source ./local.conf

if [ "z$TOMCAT_BACKEND_URL" == "z" ]
then
	echo "TOMCAT_BACKEND_URL is not set; nothing to install."
	exit 0
fi

source "$(dirname "$0")/backend-secret.sh"
require_backend_secret

DB_SETTINGS_COUNT=`grep -cE '^MYSQL_(HOST|PORT|DATABASE|USER|PASSWORD)=\".+\"' local.conf` || true
if [ $DB_SETTINGS_COUNT -lt 5 ]
then
	echo "TOMCAT_BACKEND_URL needs all of the MYSQL_* settings in local.conf. The Java backend only supports MySQL."
	exit 1
fi

if [ -z "${SUDO+x}" ]
then
	SUDO=""
	# Windows has its own sudo command, which is disabled by default and is not needed here.
	if [[ "$OSTYPE" != msys* && "$OSTYPE" != cygwin* ]] && which sudo &> /dev/null
	then
		SUDO=sudo
	fi
fi

VIPER_CONF_DIR=${VIPER_CONF_DIR:-/etc/viper}
TOMCAT_WEBAPPS=${TOMCAT_WEBAPPS:-/var/lib/tomcat10/webapps}
TOMCAT_LOG=${TOMCAT_LOG:-/var/log/tomcat10/catalina.out}
TOMCAT_WAIT=${TOMCAT_WAIT:-120}

# The Java backend needs JDK 21 to build and run.
if ! which java &> /dev/null
then
	echo "Java is not installed. Install JDK 21 (software-install.sh does this when TOMCAT_BACKEND_URL is set)."
	exit 1
fi
JAVA_MAJOR=`java -version 2>&1 | head -1 | sed -E 's/.*version "([0-9]+).*/\1/'`
if [ "$JAVA_MAJOR" -lt 21 ] 2>/dev/null
then
	echo "The Java backend needs JDK 21 or later; found Java $JAVA_MAJOR."
	exit 1
fi
if ! which mvn &> /dev/null
then
	echo "Maven is not installed (software-install.sh installs it when TOMCAT_BACKEND_URL is set)."
	exit 1
fi

echo "Building the Java backend..."
mvn -q -B -f java/pom.xml package
WAR=java/target/viper.war
if [ ! -e $WAR ]
then
	echo "Build did not produce $WAR"
	exit 1
fi

# The config file is generated from local.conf each time, so the two stay in step.
# WWW_DIR lets the Java backend read the default background and logo images from disk.
CONF_TMP=`mktemp`
cp local.conf $CONF_TMP
WWW_DIR="`pwd`/www"
if [ "z$WEB_DEPLOY_DIR" != "z" ]
then
	WWW_DIR="$WEB_DEPLOY_DIR/www"
fi
echo "WWW_DIR=\"$WWW_DIR\"" >> $CONF_TMP
$SUDO mkdir -p "$VIPER_CONF_DIR"
# It holds the database password and BACKEND_SECRET, so only Tomcat (the tomcat group) may read it.
if getent group tomcat > /dev/null 2>&1
then
	$SUDO install -m 640 -o root -g tomcat $CONF_TMP "$VIPER_CONF_DIR/local.conf"
else
	$SUDO install -m 644 $CONF_TMP "$VIPER_CONF_DIR/local.conf"
fi
rm -f $CONF_TMP
echo "Installed $VIPER_CONF_DIR/local.conf"

# Where the log stood before the copy, so only new lines are checked.
LOG_START=`$SUDO wc -l < "$TOMCAT_LOG" 2>/dev/null || echo 0`
$SUDO cp $WAR "$TOMCAT_WEBAPPS/viper.war"
echo "Copied viper.war to $TOMCAT_WEBAPPS; waiting for Tomcat to deploy it (log: $TOMCAT_LOG)"

# Tomcat logs "Deployment of web application archive [...viper.war] has finished" on success,
# and an error line when deployment fails.
WAITED=0
while true
do
	NEW_LINES=`$SUDO tail -n +$((LOG_START + 1)) "$TOMCAT_LOG" 2>/dev/null || true`
	if echo "$NEW_LINES" | grep -q "viper\.war.*has finished"
	then
		echo "Tomcat has deployed viper.war"
		break
	fi
	if echo "$NEW_LINES" | grep -qE "(Error deploying|Failed to deploy|Exception).*viper"
	then
		echo "Tomcat reported an error deploying viper.war. See $TOMCAT_LOG"
		echo "$NEW_LINES" | grep -E "viper" | tail -5
		exit 1
	fi
	if [ $WAITED -ge $TOMCAT_WAIT ]
	then
		echo "Tomcat did not report viper.war as deployed within $TOMCAT_WAIT seconds. Is Tomcat running? See $TOMCAT_LOG"
		exit 1
	fi
	sleep 1
	WAITED=$((WAITED + 1))
done
