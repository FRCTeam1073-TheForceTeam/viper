#!/bin/bash

set -e

# Shared access rules, for the Apache vhost (apache-vhost.sh) and the .htaccess files
# that htaccess-setup.sh writes. Sourced, not run. These use the local.conf variables
# APACHE_SITE_NAME, APACHE_DIR_CONF, GUEST_USER, SCOUTING_USER, ADMIN_USER, ALLOW_LOCAL and ALLOW_IPS.

# The digest auth settings, which the site's access blocks all use.
emit_digest() {
	local indent="$1"
	echo "${indent}AuthName \"$APACHE_SITE_NAME\""
	echo "${indent}AuthType Digest"
	echo "${indent}AuthDigestDomain /"
	echo "${indent}AuthDigestProvider file"
	echo "${indent}AuthUserFile $APACHE_DIR_CONF/$APACHE_SITE_NAME.auth"
}

# Who may use a block of URLs: guests, scouters and admins, or only one role.
# The "guest" rule is the default for the whole site.
emit_access() {
	local indent="$1" role="$2"
	if [ "$role" == "guest" ]
	then
		echo "${indent}<RequireAny>"
		if [ "z$GUEST_USER" == "z" ]
		then
			echo "${indent}	Require all granted"
		else
			echo "${indent}	Require valid-user"
			if [ "$ALLOW_LOCAL" == "1" ]
			then
				echo "${indent}	Require local"
			fi
			if [ "z$ALLOW_IPS" != "z" ]
			then
				echo "${indent}	Require ip $ALLOW_IPS"
			fi
		fi
		echo "${indent}</RequireAny>"
	elif [ "$role" == "scout" ]
	then
		echo "${indent}<RequireAny>"
		echo "${indent}	Require user $SCOUTING_USER"
		if [ "z$ADMIN_USER" != "z" ]
		then
			echo "${indent}	Require user $ADMIN_USER"
		fi
		if [ "$ALLOW_LOCAL" == "1" ]
		then
			echo "${indent}	Require local"
		fi
		if [ "z$ALLOW_IPS" != "z" ]
		then
			echo "${indent}	Require ip $ALLOW_IPS"
		fi
		echo "${indent}</RequireAny>"
	elif [ "$role" == "admin" ]
	then
		echo "${indent}<RequireAny>"
		echo "${indent}	Require user $ADMIN_USER"
		if [ "$ALLOW_LOCAL" == "1" ]
		then
			echo "${indent}	Require local"
		fi
		if [ "z$ALLOW_IPS" != "z" ]
		then
			echo "${indent}	Require ip $ALLOW_IPS"
		fi
		echo "${indent}</RequireAny>"
	fi
}

