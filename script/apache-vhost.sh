#!/bin/bash

# Writes this site's Apache virtual host to stdout. apache-config.sh installs it.
# Run from the repository root, with local.conf in place.
# The Java backend's proxy rules are in .htaccess (see htaccess-setup.sh), not here.

set -e

source ./local.conf

SERVER_NAME=${SERVER_NAMES%% *}
SERVER_ALIASES=${SERVER_NAMES#* }
DOCUMENT_ROOT=`pwd`/www
if [ "z$WEB_DEPLOY_DIR" != "z" ]
then
	# Apache serves the copy that web-deploy.sh made
	DOCUMENT_ROOT="$WEB_DEPLOY_DIR/www"
fi
DOCUMENT_ROOT=${DOCUMENT_ROOT/#\/c\//C:\/}
if [ "z$APACHE_SITE_NAME" == "z" ]
then
	APACHE_SITE_NAME="webscout"
fi

APACHE_DIR=""
if [ -e /etc/apache2 ]
then
	APACHE_DIR=/etc/apache2
elif [ -e /c/xampp/apache/conf ]
then
	APACHE_DIR=/c/xampp/apache/conf
fi
# Lets the tests point the generated AuthUserFile somewhere else.
APACHE_DIR=${VIPER_APACHE_DIR:-$APACHE_DIR}
APACHE_DIR_CONF=$APACHE_DIR
APACHE_DIR_CONF=${APACHE_DIR_CONF/#\/c\//C:\/}

source "$(dirname "$0")/access-rules.sh"

echo '<VirtualHost *:80>'
if [ "z$SERVER_NAME" != "z" ]
then
	echo "	Servername $SERVER_NAME"
fi
for SERVER_ALIAS in $SERVER_ALIASES
do
	echo "	ServerAlias $SERVER_ALIAS"
done
if [ "z$HTTPS_INCLUDE" != "z" ]
then
	echo "	Redirect / https://$SERVER_NAME/"
	echo '</VirtualHost>'
	echo '<VirtualHost *:443>'
	if [ "z$SERVER_NAME" != "z" ]
	then
		echo "	Servername $SERVER_NAME"
	fi
	for SERVER_ALIAS in $SERVER_ALIASES
	do
		echo "	ServerAlias $SERVER_ALIAS"
	done
	echo "	Include $HTTPS_INCLUDE"
fi
echo "	DocumentRoot $DOCUMENT_ROOT"
echo "	<Directory $DOCUMENT_ROOT/>"
echo '		AllowOverride All'
emit_digest '		'
echo '		<RequireAny>'
if [ "z$GUEST_USER" == "z" ]
then
	echo '			Require all granted'
else
	echo '			Require valid-user'
	if [ "$ALLOW_LOCAL" == "1" ]
	then
		echo '			Require local'
	fi
	if [ "z$ALLOW_IPS" != "z" ]
	then
		echo "			Require ip $ALLOW_IPS"
	fi
fi
echo '		</RequireAny>'
echo '	</Directory>'
if [ "z$SCOUTING_USER" != "z" ]
then
	echo "	<Directory $DOCUMENT_ROOT/scout/>"
	echo '		<RequireAny>'
	echo "			Require user $SCOUTING_USER"
	if [ "z$ADMIN_USER" != "z" ]
	then
		echo "			Require user $ADMIN_USER"
	fi
	if [ "$ALLOW_LOCAL" == "1" ]
	then
		echo '			Require local'
	fi
	if [ "z$ALLOW_IPS" != "z" ]
	then
		echo "			Require ip $ALLOW_IPS"
	fi
	echo '		</RequireAny>'
	echo '	</Directory>'
fi
if [ "z$ADMIN_USER" != "z" ]
then
	echo "	<Directory $DOCUMENT_ROOT/admin/>"
	echo '		<RequireAny>'
	echo "			Require user $ADMIN_USER"
	if [ "$ALLOW_LOCAL" == "1" ]
	then
		echo '			Require local'
	fi
	if [ "z$ALLOW_IPS" != "z" ]
	then
		echo "			Require ip $ALLOW_IPS"
	fi
	echo '		</RequireAny>'
	echo '	</Directory>'
fi
echo '	</VirtualHost>'
