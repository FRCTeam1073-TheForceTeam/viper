#!/bin/bash

set -e

# Checked before anything is written, so a bad setting leaves the existing .htaccess files alone.
TOMCAT_BACKEND_URL=`(source ./local.conf; echo "$TOMCAT_BACKEND_URL")`
if [ "z$TOMCAT_BACKEND_URL" != "z" ]
then
	source "$(dirname "$0")/backend-secret.sh"
	(source ./local.conf; require_backend_secret)
fi

mkdir -p www/data

cp script/www-htaccess www/.htaccess
cp script/data-htaccess www/data/.htaccess
DB_SETTINGS_COUNT=`grep -cE '^MYSQL_(HOST|PORT|DATABASE|USER|PASSWORD)=\".+\"' local.conf` || true
if [ $DB_SETTINGS_COUNT -ge 5 ]
then
	echo >> www/.htaccess
	echo 'RewriteRule ^\/?local(?:\.background)?\.(js|css|png)$ /file.cgi?file=local.$1 [L]' >> www/.htaccess
	echo 'RewriteRule ^\/?background\.png$ /file.cgi?file=background.png [L]' >> www/.htaccess
	echo 'RewriteRule ^\/?logo\.png$ /file.cgi?file=logo.png [L]' >> www/.htaccess

	echo >> www/data/.htaccess
	echo 'RewriteEngine on' >> www/data/.htaccess
	echo 'RewriteRule ^\/?(?:data\/)?((?:[0-9\-]+\/)?[^\/]+\.(?:csv|json|jpg))$ /file.cgi?file=$1 [L]' >> www/data/.htaccess
else
	echo >> www/.htaccess
	echo 'RewriteCond %{DOCUMENT_ROOT}/local.background.png -f' >> www/.htaccess
	echo 'RewriteRule ^\/?background\.png$ /local.background.png [L]' >> www/.htaccess
	echo >> www/.htaccess
	echo 'RewriteCond %{DOCUMENT_ROOT}/local.logo.png -f' >> www/.htaccess
	echo 'RewriteRule ^\/?logo\.png$ /local.logo.png [L]' >> www/.htaccess
	echo >> www/.htaccess
	echo 'RewriteCond %{DOCUMENT_ROOT}/local.css !-f' >> www/.htaccess
	echo 'RewriteRule ^\/?local\.css$ /empty.css [L]' >> www/.htaccess
	echo >> www/.htaccess
	echo 'RewriteCond %{DOCUMENT_ROOT}/local.js !-f' >> www/.htaccess
	echo 'RewriteRule ^\/?local\.js$ /empty.js [L]' >> www/.htaccess
fi

# The RewriteConds for one role check: the user must be non-empty when local or IP access
# is configured, and must not match the allowed pattern.
role_conditions() {
	local allowed="$1"
	if [ "$ALLOW_LOCAL" == "1" ] || [ "z$ALLOW_IPS" != "z" ]
	then
		echo 'RewriteCond %{REMOTE_USER} ^.+$'
	fi
	echo "RewriteCond %{REMOTE_USER} !$allowed"
}

# The Java backend (TOMCAT_BACKEND_URL). The .cgi URLs are proxied to it from this file.
# The role checks come first, because the proxy rule ends the rewrite with [L].
# Generated lines are marked, so turning the backend off removes them again.
if [ "z$TOMCAT_BACKEND_URL" != "z" ]
then
	source ./local.conf
	# Role checks for /admin/ and /scout/. The vhost's digest auth has already checked the user is valid.
	# With ALLOW_LOCAL or ALLOW_IPS, the vhost lets unauthenticated requests in, so they are allowed here too.
	ROLE_RULES=""
	if [ "z$ADMIN_USER" != "z" ]
	then
		ROLE_RULES="$ROLE_RULES
RewriteCond %{REQUEST_URI} ^/admin/
$(role_conditions "^$ADMIN_USER\$")
RewriteRule ^ - [F]"
	fi
	if [ "z$SCOUTING_USER" != "z" ]
	then
		ALLOWED="^$SCOUTING_USER\$"
		if [ "z$ADMIN_USER" != "z" ]
		then
			ALLOWED="^($SCOUTING_USER|$ADMIN_USER)\$"
		fi
		ROLE_RULES="$ROLE_RULES
RewriteCond %{REQUEST_URI} ^/scout/
$(role_conditions "$ALLOWED")
RewriteRule ^ - [F]"
	fi
	{
		echo ""
		if [ "z$ROLE_RULES" != "z" ]
		then
			echo ""
			echo "# Role checks: /admin/ and /scout/ return 403 unless the user has the role."
			printf '%s\n' "$ROLE_RULES"
		fi
		echo ""
		echo "# Proxy the .cgi URLs to the Java backend. Apache sends the authenticated user, and the"
		echo "# original host and scheme, which the Java side needs for redirects and DB_SITE_NAME=\"*\"."
		echo "# RequestHeader set replaces anything the client sent with the same name."
		echo "RewriteRule ^(.*\\.cgi)\$ $TOMCAT_BACKEND_URL/\$1 [P,QSA,L,E=VIPER_REMOTE_USER:%{REMOTE_USER},E=VIPER_HOST:%{HTTP_HOST},E=VIPER_SCHEME:%{REQUEST_SCHEME}]"
		echo 'RequestHeader set X-Remote-User "%{VIPER_REMOTE_USER}e"'
		echo 'RequestHeader set X-Forwarded-Host "%{VIPER_HOST}e"'
		echo 'RequestHeader set X-Forwarded-Proto "%{VIPER_SCHEME}e"'
		echo "# The backend rejects requests without this, so it only answers requests that come through Apache."
		echo "RequestHeader set X-Viper-Backend-Secret \"$BACKEND_SECRET\""
	} >> www/.htaccess
fi
