#!/bin/bash
# Rebuild one parity database: drop, create, apply the real schema (script/db-schema.pl), seed.
# Usage: setup-db.sh <database-name> <tree-dir-with-local.conf>
# The tree dir holds a copy of pm/, script/, and www/ with a local.conf that points at <database-name>.
set -e
set -uo pipefail
DB="$1"; TREE="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
: "${PARITY_MYSQL_HOST:=127.0.0.1}" "${PARITY_MYSQL_PORT:=33306}" "${PARITY_MYSQL_ROOT_PASSWORD:=parityroot}"
ROOT=(mysql -h"$PARITY_MYSQL_HOST" -P"$PARITY_MYSQL_PORT" -uroot "-p$PARITY_MYSQL_ROOT_PASSWORD")

"${ROOT[@]}" -e "DROP DATABASE IF EXISTS \`$DB\`; CREATE DATABASE \`$DB\`; GRANT ALL ON \`$DB\`.* TO 'viper'@'%';"
# db-schema.pl reads MYSQL_DATABASE from the tree's local.conf, so point it at this database for the
# schema step, then put the original line back so the tree still points where it did before.
ORIGINAL_CONF="$(cat "$TREE/local.conf")"
trap 'printf "%s\n" "$ORIGINAL_CONF" > "$TREE/local.conf"' EXIT
sed -i "s/^MYSQL_DATABASE=.*/MYSQL_DATABASE=\"$DB\"/" "$TREE/local.conf"
(cd "$TREE" && perl script/db-schema.pl >/dev/null)
printf "%s\n" "$ORIGINAL_CONF" > "$TREE/local.conf"
"${ROOT[@]}" "$DB" < "$HERE/fixtures/seed.sql"
echo "seeded $DB"
