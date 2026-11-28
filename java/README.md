# Java backend (Tomcat)

A Java servlet version of the Perl CGI backend, for MySQL installs. It serves the same URLs
and produces the same responses. Perl stays the default. The Java backend is enabled by
setting `TOMCAT_BACKEND_URL` in `local.conf`.

## Enabling it

`local.conf` needs all of the `MYSQL_*` settings, plus:

```sh
TOMCAT_BACKEND_URL="http://127.0.0.1:8080/viper"
TOMCAT_WEBAPPS="/var/lib/tomcat10/webapps"
TOMCAT_LOG="/var/log/tomcat10/catalina.out"
TOMCAT_GROUP="tomcat10"   # the group Tomcat runs as
```

Then run `./script/install.sh`. With `TOMCAT_BACKEND_URL` set, it:

1. installs OpenJDK 21, Maven and Tomcat 10 (`software-install.sh`);
2. builds `java/target/viper.war` and deploys it to `TOMCAT_WEBAPPS` as `viper.war`. Tomcat
   picks it up without a restart, and the script waits until `TOMCAT_LOG` shows the
   deployment has finished (`java-install.sh`);
3. writes `/etc/viper/local.conf` from the repo's `local.conf`, plus `WWW_DIR`, readable by
   `TOMCAT_GROUP` (mode 640);
4. generates the Apache virtual host with the proxy routes and enables `proxy` and
   `proxy_http` (`apache-config.sh`, using `apache-vhost.sh`).

With `TOMCAT_BACKEND_URL` empty, nothing here runs, and the Perl CGI backend is configured
as before. `install.sh` refuses to continue if the URL is set without the `MYSQL_*` settings.

## How requests reach Tomcat

Apache keeps doing the work it did before: digest authentication, the role rules for
`/`, `/scout/` and `/admin/`, and static files. Only `.cgi` URLs are proxied:

- `ProxyPassMatch` forwards `/<path>.cgi` to `TOMCAT_BACKEND_URL/<path>.cgi`.
- `ProxyPreserveHost On`, so the Java side sees the site's host name, which redirects and
  `DB_SITE_NAME="*"` use.
- The access rules are repeated in `LocationMatch` blocks, because Directory sections do
  not apply to proxied URLs.
- Apache sets `X-Remote-User` from the authenticated user, and overwrites any value the
  client sent. `user.cgi` reads that header.
- `X-Forwarded-Proto` is set to `http` or `https`, from whether `HTTPS_INCLUDE` is set.

Tomcat should only accept connections from Apache, because it trusts `X-Remote-User`.
Bind it to the loopback address, or firewall it.

## Testing

The parity suite in `test/parity` runs each request against both backends and compares
the status, headers, body and resulting database state. See `test/parity/README.md`.

The Apache routing was checked by hand, against a sandbox Apache with digest users and a
running Tomcat. Anonymous, guest, scouter and admin requests were tried against static files,
scouting `.cgi` URLs and admin `.cgi` URLs. Automating that check is still to do.

## Known differences from the Perl backend

- `.htaccess` cache headers (`max-age=10, stale-if-error=432000`) are set in the proxy
  block, but the Perl's `no-store` for localhost and `DEBUG` is not reproduced.
- `season-files.cgi` lists files on disk in Perl. The Java backend has no disk files in DB
  mode, so it returns an empty list. See `test/parity/README.md`.
- The Perl's `season-scouting.cgi` has no DB path, and in DB mode the stats page is served
  by `file.cgi`. Only file mode uses it. See `test/parity/README.md`.
