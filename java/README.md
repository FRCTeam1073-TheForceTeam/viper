# Java backend (Tomcat)

A Java servlet version of the Perl CGI backend, for MySQL installs. It serves the same URLs
and produces the same responses. Perl stays the default. The Java backend is enabled by
setting `TOMCAT_BACKEND_URL` in `local.conf`.

## Enabling it

`local.conf` needs all of the `MYSQL_*` settings, plus:

```sh
TOMCAT_BACKEND_URL="http://127.0.0.1:8080/viper"
BACKEND_SECRET="<output of: openssl rand -hex 32>"
TOMCAT_WEBAPPS="/var/lib/tomcat10/webapps"
TOMCAT_LOG="/var/log/tomcat10/catalina.out"
```

`BACKEND_SECRET` must be at least 32 letters, digits, `_` or `-`. To change it, edit
`local.conf` and run `./script/install.sh` again.

Then run `./script/install.sh`. With `TOMCAT_BACKEND_URL` set, it:

1. installs OpenJDK 21, Maven and Tomcat 10 (`software-install.sh`);
2. builds `java/target/viper.war` and deploys it to `TOMCAT_WEBAPPS` as `viper.war`. Tomcat
   picks it up without a restart, and the script waits until `TOMCAT_LOG` shows the
   deployment has finished (`java-install.sh`);
3. writes `/etc/viper/local.conf` from the repo's `local.conf`, plus `WWW_DIR`, mode 644. The
   file holds the MySQL password and `BACKEND_SECRET`, so any user on the machine can read them;
4. writes the proxy rules to `www/.htaccess` (`htaccess-setup.sh`);
5. configures the Apache virtual host and enables `proxy` and `proxy_http`
   (`apache-config.sh`, using `apache-vhost.sh`).

With `TOMCAT_BACKEND_URL` empty, nothing here runs, and the Perl CGI backend is configured
as before. `install.sh` refuses to continue if the URL is set without the `MYSQL_*` settings
and a valid `BACKEND_SECRET`.

## How requests reach Tomcat

Apache keeps doing the work it did before: digest authentication, the role rules for
`/`, `/scout/` and `/admin/`, and static files. Only `.cgi` URLs are proxied:

- A `RewriteRule` in `www/.htaccess` proxies `/<path>.cgi` to `TOMCAT_BACKEND_URL/<path>.cgi`.
- The role rules are repeated as rewrite conditions ahead of that rule.
- Apache sends the site's host name in `X-Forwarded-Host`, which redirects and
  `DB_SITE_NAME="*"` use.
- Apache sets `X-Remote-User` from the authenticated user, and overwrites any value the
  client sent. `user.cgi` reads that header.
- `X-Forwarded-Proto` is set to `http` or `https`, from the scheme of the request.
- Apache sends `BACKEND_SECRET` in `X-Viper-Backend-Secret`.

The Java backend trusts `X-Remote-User` and leaves authorization to Apache. It therefore
answers 403 to any request without the right secret, including every request when no secret
is configured. This protects only the Viper webapp. If nothing else needs to reach Tomcat
over the network, binding it to the loopback address or firewalling it is still worthwhile.

## Upload limits

A request body may be at most 20 MB, or 100 MB for `import.cgi`, since an event export with
photos can be large. Each file inside an import may be at most 2 MB; a larger one is reported
and skipped. `LimitRequestBody` in `www/.htaccess` and both backends enforce the request
limits, and answer 413. Apache does not apply that setting to proxied requests, so for this
backend the webapp's check is the one that counts.

- `import.cgi`, `scout/upload.cgi` and `scout/photos.cgi` read the body with `PostBody`, which
  streams each part to a temporary file. The Perl scripts do the same with `pm/postbody.pm`.
- The other servlets use the servlet API, with `MultipartConfig` limits. Tomcat's `maxPostSize`
  (2 MB by default) still limits their form fields.
- No `server.xml` change is needed.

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
