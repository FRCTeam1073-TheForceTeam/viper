# Perl / Java parity tests

These tests check that the Perl CGI backend and the Java (Tomcat) backend give the same answers.
Each case sends one HTTP request to both backends and compares the results.

## What is compared

- **Status**, plus `Content-Type`, `Content-Disposition` and `Location` (the saved-keys fragment of
  redirects is compared as a set).
- **Body**, for responses below 500. For 5xx only the status is compared, because error text is not part of the contract.
- **Database state** after every write case: each table's columns (as a set, since ALTER TABLE column
  order differs) and all of its rows, with BLOB columns compared as hex.

Cases in `parity.py` marked `known_diff` are reported but do not fail the run. These are intentional or
unavoidable differences, and the reason is printed each time.

## Running

Prerequisites:

- MySQL reachable as root, with a `viper` user that uses `mysql_native_password`. The defaults
  are `127.0.0.1:33306`, user `root`, password `parityroot`. Override with `PARITY_MYSQL_HOST`,
  `PARITY_MYSQL_PORT`, `PARITY_MYSQL_ROOT_PASSWORD`.
- Perl with DBI, DBD::mysql, CGI, JSON::PP, File::Slurp and HTML::Entities. ImageMagick (`convert`).
- JDK 21 and Maven, to build the WAR.
- Tomcat 10.1 for the Java backend (`CATALINA_HOME`, default `/usr/share/tomcat10`).

```sh
cd java && mvn -q package -DskipTests && cd ..
test/parity/java-server.sh start "$WORK/catalina" java/target/viper.war 18080 "$WORK/java.conf"
PARITY_WORK="$WORK" python3 test/parity/parity.py
test/parity/java-server.sh stop "$WORK/catalina"
```

`parity.py` writes `$WORK/java.conf` and `$WORK/perl-tree/`, so start Tomcat only after the first
run. `--only <text>` runs the matching cases. `setup-db.sh` rebuilds each database from the real
schema (`script/db-schema.pl`) and `fixtures/seed.sql`, so every run starts from the same data.

## Known differences

| Case | Difference |
|---|---|
| season files | Perl lists files on disk. The DB backend has none. |
| season scouting | Perl's version reads merged files and has no DB path. The DB equivalent is `file.cgi` combined.scouting. |
| upload bad row size | Perl prints header names in random hash order. Status matches. |

## Perl behaviours found by these tests

- In DB mode, `/data/<season>combined.scouting.csv` is served by `file.cgi` (via `www/data/.htaccess`).
  The `season-scouting.cgi` rule in `www/.htaccess` is never used there. `season-scouting.cgi` only runs
  in file mode. Its Java port is therefore only reachable by a direct request.
- Upload adds unknown columns in random hash order (`ALTER TABLE`), so the column order in the DB varies between runs.
- `csv.pm` `toString` drops the comma after an empty first cell, which shifts the rest of the row left.
  The Java port keeps this so the output matches.
