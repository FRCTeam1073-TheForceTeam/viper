#!/bin/bash

# Builds the Java backend here and pushes the WAR to the live web servers over ssh, so the
# servers do not need a JDK, Maven, or any credential for this machine.
#
#   java/target/viper.war -> $TOMCAT_WEBAPPS/viper.war on every server (atomic replace; Tomcat redeploys it)
#
# It does not touch /etc/viper/local.conf. Run ./script/install.sh on a server when local.conf changes.


set -e
cd "$(dirname "$0")/.."

if ! which push-war &> /dev/null
then
	echo "push-war not found on the PATH"
	exit 1
fi

if ! which java &> /dev/null || ! which mvn &> /dev/null
then
	echo "Building needs JDK 21 and Maven."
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

WEBAPPS="${TOMCAT_WEBAPPS:-/var/lib/tomcat10/webapps}" push-war "$PWD/$WAR" viper.war
