# Perl tests

Run from the repository root:

```sh
prove -Ipm test/perl
```

They need the Perl packages that `script/software-install.sh` installs. No web server or database is used.

| File | What it tests |
|---|---|
| `validate.t` | Each method of `pm/validate.pm`: what it accepts, and the title and help text it rejects with. |
| `validate-cgi.t` | The CGI scripts answer 400 Bad Request to bad parameters, and 413 to a large upload. |
| `import-cgi.t` | `admin/import.cgi` writes photos in a season folder such as `data/2026-27/`, and reads each kind of request body. It runs without a database. |
| `postbody.t` | The upload reader of `pm/postbody.pm`: both body encodings, and its size and part limits. |
| `datafile.t` | The locking of `pm/datafile.pm`, with several processes that change one file. |
| `csv.t` | The row and column bounds of `pm/csv.pm`. |
| `dbimport.t` | The tables that `pm/dbimport.pm` lets a CSV file name select. |

`pm/validate.pm` and `java/.../ParamaterValidator.java` must behave the same way, because the
[parity tests](../parity/README.md) compare their error responses. `validate.t` and
`ParamaterValidatorTest.java` check the same inputs, so change both together. The same goes for
`dbimport.t` and `DbImportTest.java`, and for `postbody.t` and `PostBodyTest.java`.
