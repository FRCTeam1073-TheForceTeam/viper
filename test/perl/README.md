# Perl tests

Run from the repository root:

```sh
prove -Ipm test/perl
```

They need the Perl packages that `script/software-install.sh` installs. No web server or database is used.

| File | What it tests |
|---|---|
| `validate.t` | Each method of `pm/validate.pm`: what it accepts, and the title and help text it rejects with. |
| `validate-cgi.t` | The CGI scripts answer 400 Bad Request to bad parameters. |
| `import-cgi.t` | `admin/import.cgi` writes photos in a season folder such as `data/2026-27/`. It runs without a database. |
| `dbimport.t` | The tables that `pm/dbimport.pm` lets a CSV file name select. |

`pm/validate.pm` and `java/.../ParamaterValidator.java` must behave the same way, because the
[parity tests](../parity/README.md) compare their error responses. `validate.t` and
`ParamaterValidatorTest.java` check the same inputs, so change both together. The same goes for
`dbimport.t` and `DbImportTest.java`.
