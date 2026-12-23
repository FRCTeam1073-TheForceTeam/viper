#!/bin/bash

set -e

team=$1

if [[ ! "$team" =~ ^(ftc)?[0-9]+$ ]]
then
	echo "Expected team number as first argument";
	exit 1;
fi

teamNum="${team#ftc}"

if [ ! -e local.data/viper$team ]
then
	# The team data repositories are bare repositories in /git on this machine
	if [ ! -e /git/viper${team}data.git ]
	then
		cp -vr /git/viperbasedata.git /git/viper${team}data.git
	fi
	git clone /git/viper${team}data.git local.data/viper$team
fi

sed -i "s/TEAM/$team/g" local.data/viper$team/.*ht*
sed -i "s/TEAM/$teamNum/g" local.data/viper$team/local.css local.data/viper$team/local.js

cd local.data/viper$team
git pull
if ! grep -q admin .htpasswd
then
	echo "Enter admin password"
	htpasswd -B .htpasswd admin
fi
if ! grep -q scouter .htpasswd
then
	echo "Enter scouter password"
	htpasswd -B .htpasswd scouter
fi
if ! grep -q guest .htpasswd
then
	echo "Enter guest password"
	htpasswd -B .htpasswd guest
fi
git add .
git commit -m 'initial setup' || true
git push || true

cd ../..
# The team's files go to the deployed copy in /var/www/viper (see WEB_DEPLOY_DIR in local.conf), outside the web root.
# Its .htsite names the checkout it was written for, so the paths are rewritten as the virtual host is installed.
for server in `foreachserver --list --quiet live`
do
	echo $server
	rsync local.data/viper$team/ $server:/var/www/viper/local.data/$team -avz --delete --exclude=.git
done
foreachserver live "sed -E 's#/home/[^/ ]+/sites/viper/(www|local\\.data)#/var/www/viper/\\1#g' /var/www/viper/local.data/$team/.htsite | sudo tee /etc/apache2/sites-available/viper$team.conf > /dev/null; sudo a2ensite viper$team; sudo service apache2 reload"

# The import needs the scripts (script/db-*) that web-deploy.sh and release-web.sh put in /var/www/viper.
# The database is shared by the servers, so importing on one of them is enough.
ssh `foreachserver --list --quiet live | head -n 1` "cd /var/www/viper/; ./script/db-import-site.sh local.data/$team"
cd ../..
echo "Your team's cloud hosted viper site is ready:

https://$team.viperscout.com/

You can use these user names to access the site
using the passwords you chose:

admin - Full access: create events and edit data

scouter - Can upload scouting data

guest - Read-only access"
