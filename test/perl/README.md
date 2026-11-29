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

`pm/validate.pm` and `java/.../ParamaterValidator.java` must behave the same way, because the
[parity tests](../parity/README.md) compare their error responses. `validate.t` and
`ParamaterValidatorTest.java` check the same inputs, so change both together.
