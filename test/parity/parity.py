#!/usr/bin/env python3
"""
Parity tests: the same HTTP request must give the same answer from the Perl CGI and the Java servlet.

Each case runs twice against freshly seeded databases (one per backend, same seed):
	* Perl: the real cgi/*.cgi script, run as a CGI process in a sandbox copy of the repo tree.
	* Java: HTTP to a running Tomcat with the WAR deployed (see java-server.sh).

Compared: status, Content-Type, Content-Disposition, Location, and the body. For 5xx responses only the
status is compared, since error text is not part of the contract. Cases marked known_diff are reported
but do not fail the run, so intentional differences stay visible.

Requires: a MySQL server reachable as root (PARITY_MYSQL_* env vars) and a running Java backend.
"""
import argparse
import http.server
import threading
import base64
import json
import difflib
import os
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
HOST = "parity.test"
PERL_DB = "viper_perl"
JAVA_DB = "viper_java"
BACKEND_SECRET = "parity-backend-secret-0123456789abcdef"


@dataclass
class Case:
	name: str
	path: str                      # script path under cgi/, e.g. "event-list.cgi"
	query: dict = field(default_factory=dict)
	method: str = "GET"
	user: str | None = None        # REMOTE_USER for Perl, X-Remote-User for Java
	accept: str | None = None
	known_diff: str | None = None  # reason Java is intentionally different; reported, not failed
	body: bytes | None = None      # POST body
	content_type: str | None = None
	writes: bool = False           # compare database state after the request


CASES = [
	# identity
	Case("user with user", "user.cgi", user="alice"),
	Case("user anonymous", "user.cgi"),
	# event list and files
	Case("event list", "event-list.cgi"),
	Case("event files", "event-files.cgi", {"event": "2026casf"}),
	Case("event files without schedule", "event-files.cgi", {"event": "2026ariz"}),
	Case("event files missing event", "event-files.cgi"),
	Case("event files bad event", "event-files.cgi", {"event": "casf"}),
	Case("season files lists www/<season> on disk", "season-files.cgi", {"season": "2026"},
			known_diff="Perl lists files on disk; the DB backend has no disk files to list. Both are empty in DB mode."),
	Case("season files bad season", "season-files.cgi", {"season": "26"}),
	# file.cgi: local config and images
	Case("file local.js", "file.cgi", {"file": "local.js"}),
	Case("file local.css no row", "file.cgi", {"file": "local.css"}),
	Case("file background from disk", "file.cgi", {"file": "background.png"}),
	Case("file logo from disk", "file.cgi", {"file": "logo.png"}),
	Case("file team jpg", "file.cgi", {"file": "2026/1073.jpg"}),
	Case("file team top jpg", "file.cgi", {"file": "2026/254-top.jpg"}),
	Case("file missing jpg", "file.cgi", {"file": "2026/9999.jpg"}),
	Case("file bad jpg name", "file.cgi", {"file": "2026/x.jpg"}),
	Case("file site conf", "file.cgi", {"file": "2026/team.json"}),
	Case("file missing site conf", "file.cgi", {"file": "2026/stats.json"}),
	Case("file api json", "file.cgi", {"file": "2026casf.epa.json"}),
	Case("file missing api json", "file.cgi", {"file": "2026casf.nope.json"}),
	Case("file bad site conf name", "file.cgi", {"file": "2026/Bad_Name.json"}),
	# file.cgi: CSV exports
	Case("csv scouting", "file.cgi", {"file": "2026casf.scouting.csv"}),
	Case("csv pit", "file.cgi", {"file": "2026casf.pit.csv"}),
	Case("csv schedule", "file.cgi", {"file": "2026casf.schedule.csv"}),
	Case("csv alliances", "file.cgi", {"file": "2026casf.alliances.csv"}),
	Case("csv event", "file.cgi", {"file": "2026casf.event.csv"}),
	Case("csv subjective empty", "file.cgi", {"file": "2026casf.subjective.csv"}),
	Case("csv combined scouting", "file.cgi", {"file": "2026combined.scouting.csv"}),
	Case("csv no rows", "file.cgi", {"file": "2026-27casf.scouting.csv"}),
	Case("csv bad type", "file.cgi", {"file": "2026casf.bogus.csv"}),
	Case("file unknown extension", "file.cgi", {"file": "whatever.txt"}),
	Case("file missing parameter", "file.cgi"),
	# season scouting: Perl reads merged files on disk; DB backend reads the table.
	Case("season scouting", "season-scouting.cgi", {"season": "2026"},
			known_diff="Perl season-scouting.cgi reads merged files and has no DB path. The DB equivalent is "
					"file.cgi combined.scouting, which is covered by 'csv combined scouting'."),
	Case("season scouting missing", "season-scouting.cgi"),
	Case("season scouting malformed", "season-scouting.cgi", {"season": "26"}),
]




def form(fields: dict) -> tuple:
	"""urlencoded POST body."""
	return urllib.parse.urlencode(fields).encode(), "application/x-www-form-urlencoded"


def multipart(fields: dict, files: tuple = ()) -> tuple:
	"""multipart/form-data POST body, as the Flutter client sends. files: (field, filename, content-type, bytes)."""
	boundary = "viperparityboundary"
	body = b""
	for name, value in fields.items():
		body += (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n').encode()
	for name, filename, ctype, data in files:
		body += (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
					f"Content-Type: {ctype}\r\n\r\n").encode() + data + b"\r\n"
	body += f"--{boundary}--\r\n".encode()
	return body, f"multipart/form-data; boundary={boundary}"


def make_image(fmt: str) -> bytes:
	"""A real test image, generated with ImageMagick so the resize step does real work."""
	return subprocess.run(["convert", "-size", "1600x900", "gradient:blue-red", f"{fmt}:-"],
							capture_output=True, check=True).stdout


JPEG_1678 = "data:image/jpeg;base64," + __import__("base64").b64encode(b"\xff\xd8\xff\xe0 fake jpeg 1678").decode()
JPEG_1073_TOP = "data:image/jpeg;base64," + __import__("base64").b64encode(b"\xff\xd8\xff\xe0 fake jpeg 1073 top").decode()

LARGE_JPEG = "data:image/jpeg;base64," + __import__("base64").b64encode(bytes(range(256)) * 9000).decode()

UPLOAD_GOOD = (
	"event,team,match,scouter,comments,created,modified\n"
	"2026casf,1678,qm5,Dee,great robot,2026-03-05 13:00:00,2026-03-05 13:00:00\n"
	"2026casf,1073,qm1,Ann,older text,2026-03-05 09:00:00,2026-03-05 09:00:00\n"
	"2026casf,1073,qm10,Bo,faster now,2026-03-06 09:00:00,2026-03-06 09:00:00\n"
	"2026ariz,973,qm2,Eve,tucson,2026-03-12 10:00:00,2026-03-12 10:00:00\n"
	"event,team,scouter,team_name,new_field,created,modified\n"
	"2026casf,1678,Dee,Citrus,hello,2026-03-05 13:05:00,2026-03-05 13:05:00\n"
	"event,team,scouter,defense_tips,created,modified\n"
	"2026casf,1678,Dee,play defense early,2026-03-05 13:10:00,2026-03-05 13:10:00\n"
)

WRITE_CASES = [
	Case("upload scouting pit subjective", "scout/upload.cgi", method="POST", user="scout",
			body=form({"csv": UPLOAD_GOOD, "2026/1678": JPEG_1678, "2026/1073-top": JPEG_1073_TOP})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload multipart like the app", "scout/upload.cgi", method="POST", user="scout",
			body=multipart({"csv": "event,team,match,scouter\n2026casf,254,qm7,Cy\n"})[0],
			content_type=multipart({})[1], writes=True),
	Case("upload empty csv redirects", "scout/upload.cgi", method="POST",
			body=form({"csv": ""})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload missing team column", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,match\n2026casf,qm1\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload row before header", "scout/upload.cgi", method="POST",
			body=form({"csv": "2026casf,1073\n"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload bad heading name", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,team,bad name\n2026casf,1073,x\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload bad event name", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,team\ncasf,1073\n"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload bad team name", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,team\n2026casf,10x73\n"})[0], content_type="application/x-www-form-urlencoded",
			writes=True),
	Case("upload bad match name", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,team,match\n2026casf,1073,xx\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload bad row size", "scout/upload.cgi", method="POST",
			body=form({"csv": "event,team,scouter\n2026casf,1073\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload bad photo prefix", "scout/upload.cgi", method="POST",
			body=form({"csv": UPLOAD_GOOD, "2026/254": "data:image/png;base64,AAAA"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# Over Tomcat's 2 MB maxPostSize, which must not apply: the limit is 20 MB.
	Case("upload over 2 MB multipart", "scout/upload.cgi", method="POST",
			body=multipart({"csv": "event,team,scouter\n2026casf,254,Cy\n", "2026/254": LARGE_JPEG})[0],
			content_type=multipart({})[1], writes=True),
	Case("upload over 2 MB urlencoded", "scout/upload.cgi", method="POST",
			body=form({"csv": "", "2026/254": LARGE_JPEG})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("upload over 20 MB", "scout/upload.cgi", method="POST",
			body=multipart({"csv": "x" * (20 * 1024 * 1024)})[0], content_type=multipart({})[1], writes=True),
	Case("upload broken multipart", "scout/upload.cgi", method="POST",
			body=multipart({"csv": "event,team\n2026casf,254\n"})[0][:-10], content_type=multipart({})[1], writes=True),
]

FRC_STUB_PORT = int(os.environ.get("PARITY_FRC_PORT", "18990"))
FRC_USER = "parityuser"
FRC_TOKEN = "paritytoken"


def frc_route(path: str):
	"""Canned FRC API responses. Returns (status, body) for a path under /v3.0/ (including the query)."""
	parts = urllib.parse.urlsplit(path)
	segs = parts.path.split("/")[2:]  # drop "", "v3.0"
	q = urllib.parse.parse_qs(parts.query)
	year = segs[0]
	if year == "2024":
		return 200, '{"x":[]}'
	if len(segs) == 1:
		return 200, '{"seasonYear":2026,"name":"2026"}'
	kind = segs[1]
	if kind == "events":
		code = q.get("eventCode", [""])[0]
		if code == "missing":
			return 404, ""
		if code == "empty":
			return 200, '{"Events":[]}'
		return 200, '{"Events":[{"code":"%s"}]}' % code.upper()
	if kind == "districts":
		return 200, '{"districts":[{"code":"PNW"}]}'
	if kind == "schedule":
		code, level = segs[2], q.get("tournamentLevel", [""])[0]
		if code in ("nosched", "empty"):
			return 200, '{"Schedule":[]}'
		if level == "playoff":
			return 200, '{"Schedule":[{"matchLevel":"Playoff","matchNumber":1}]}' if code == "casf" else '{"Schedule":[]}'
		return 200, '{"Schedule":[{"matchNumber":1,"teams":[1073,254,1678]}]}'
	if kind == "scores":
		code = segs[2]
		if code in ("nosched", "empty"):
			return 200, '{"MatchScores":[]}'
		return 200, '{"MatchScores":[{"matchNumber":1}]}'
	if kind == "teams":
		code = q.get("eventCode", [""])[0]
		if code == "big":
			page = q.get("page", ["1"])[0]
			return 200, '{"pageTotal":2,"teams":[{"teamNumber":%s}]}' % (1000 + int(page))
		if code == "empty":
			return 200, '{"teams":[]}'
		return 200, '{"teams":[{"teamNumber":1073}]}'
	if kind == "alliances":
		code = segs[2]
		if code == "noall":
			return 404, ""
		if code in ("nosched", "empty"):
			return 200, '{"Alliances":[]}'
		return 200, '{"Alliances":[{"number":1}]}'
	return 404, ""


def statbotics_route(path: str):
	"""Canned Statbotics responses, keyed on the sbevent in the query string."""
	event = urllib.parse.parse_qs(urllib.parse.urlsplit(path).query).get("event", [""])[0]
	code = event[4:]  # the event code without its year
	if code == "missing":
		return 404, ""
	if code == "nodata":
		return 200, "[]"
	if code == "null":
		return 200, "null"
	if code == "notjson":
		return 200, "{bad"
	if code == "scalar":
		return 200, "5"
	return 200, json.dumps([{"team": 1073, "event": code, "epa": {"total_points": 42.5}},
							{"team": 254, "event": code, "epa": {"total_points": 39.0}}])


class FrcStubHandler(http.server.BaseHTTPRequestHandler):
	def do_GET(self):
		if self.path.startswith("/v3/team_events"):
			status, body = statbotics_route(self.path)
			self.send_response(status)
			data = body.encode()
			self.send_header("Content-Type", "application/json")
			self.send_header("Content-Length", str(len(data)))
			self.end_headers()
			self.wfile.write(data)
			return
		expected = "Basic " + base64.b64encode(f"{FRC_USER}:{FRC_TOKEN}".encode()).decode()
		if self.headers.get("Authorization") != expected:
			self.send_error(401)
			return
		status, body = frc_route(self.path)
		if status != 200:
			self.send_error(status)  # the standard reason phrase, as LWP reports it
			return
		data = body.encode()
		self.send_response(200)
		self.send_header("Content-Type", "application/json")
		self.send_header("Content-Length", str(len(data)))
		self.end_headers()
		self.wfile.write(data)

	def log_message(self, *args):
		pass


def start_frc_stub():
	server = http.server.ThreadingHTTPServer(("127.0.0.1", FRC_STUB_PORT), FrcStubHandler)
	threading.Thread(target=server.serve_forever, daemon=True).start()
	return server


def build_perl_tree(work: str) -> str:
	"""Sandbox copy of the repo's Perl backend. Perl finds local.conf and www/ relative to its own paths."""
	tree = os.path.join(work, "perl-tree")
	shutil.rmtree(tree, ignore_errors=True)
	for d in ("pm", "script", "cgi"):
		shutil.copytree(os.path.join(REPO, d), os.path.join(tree, d))
	shutil.copytree(os.path.join(REPO, "www"), os.path.join(tree, "www"),
					ignore=shutil.ignore_patterns("data", "*.tar.gz", "*.cgi"))
	return tree


def write_configs(work: str, tree: str) -> str:
	"""local.conf for the Perl tree and the Java backend. Both point at the same seeded schema, different DBs."""
	host = os.environ.get("PARITY_MYSQL_HOST", "127.0.0.1")
	port = os.environ.get("PARITY_MYSQL_PORT", "33306")
	common = (f'DB_SITE_NAME="parity"\nMYSQL_HOST="{host}"\nMYSQL_PORT="{port}"\n'
				f'MYSQL_USER="viper"\nMYSQL_PASSWORD="parityviper"\n')
	api = (f'STATBOTICS_BASE="http://127.0.0.1:{FRC_STUB_PORT}/v3"\n'
			f'FRC_API_USER="{FRC_USER}"\nFRC_API_TOKEN="{FRC_TOKEN}"\n'
			f'FRC_API_BASE="http://127.0.0.1:{FRC_STUB_PORT}/v3.0"\nFRC_API_DELAY="0"\n'
			f'FTC_API_USER="{FRC_USER}"\nFTC_API_TOKEN="{FRC_TOKEN}"\n'
			f'FTC_API_BASE="http://127.0.0.1:{FRC_STUB_PORT}/v2.0"\nFTC_API_DELAY="0"\n')
	with open(os.path.join(tree, "local.conf"), "w") as f:
		f.write(common + api + f'MYSQL_DATABASE="{PERL_DB}"\n')
	java_conf = os.path.join(work, "java.conf")
	with open(java_conf, "w") as f:
		f.write(common + api + f'MYSQL_DATABASE="{JAVA_DB}"\nBACKEND_SECRET="{BACKEND_SECRET}"\n'
				f'WWW_DIR="{os.path.join(tree, "www")}"\n')
	return java_conf


def mysql_rows(db: str, sql: str) -> list:
	"""
	Run SQL with the mysql client and return rows as lists of strings (NULL becomes None). The SQL may hold
	several statements, whose rows are returned together.
	"""
	host = os.environ.get("PARITY_MYSQL_HOST", "127.0.0.1")
	port = os.environ.get("PARITY_MYSQL_PORT", "33306")
	password = os.environ.get("PARITY_MYSQL_ROOT_PASSWORD", "parityroot")
	# The SQL goes on standard input because it can be too long for a command line argument.
	out = subprocess.run(["mysql", "-h", host, "-P", port, "-uroot", f"-p{password}", "-N", "-B", db],
							input=sql.encode(), capture_output=True, check=True).stdout.decode("utf-8", errors="surrogateescape")
	rows = []
	for line in out.rstrip("\n").split("\n") if out.strip("\n") else []:
		rows.append([None if c == "NULL" else c for c in line.split("\t")])
	return rows


def snapshot(db: str) -> dict:
	"""
	Every table: its columns (as a sorted set) and its rows. Each row is keyed by column name, so the
	physical column order (which differs with ALTER TABLE) does not matter. BLOB columns are compared as hex.
	This runs after every write case, so it starts mysql only twice. A process per table is slow.
	"""
	tables = {}
	for table, name, kind in mysql_rows(db, "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS "
										"WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME, ORDINAL_POSITION"):
		tables.setdefault(table, []).append((name, kind))
	# One SELECT per table, each row starting with its table name.
	selects = []
	for table, cols in tables.items():
		select = ", ".join(f"HEX(`{name}`)" if "blob" in kind.lower() else f"`{name}`" for name, kind in cols)
		selects.append(f"SELECT '{table}', {select} FROM `{table}`;")
	rows = {table: [] for table in tables}
	for table, *row in mysql_rows(db, "\n".join(selects)):
		names = [name for name, _ in tables[table]]
		rows[table].append(tuple(sorted(zip(names, row), key=lambda kv: kv[0])))
	return {table: {"columns": sorted(cols), "rows": sorted(rows[table], key=repr)} for table, cols in tables.items()}


def diff_snapshots(a: dict, b: dict) -> list:
	diffs = []
	for t in sorted(set(a) | set(b)):
		if t not in a or t not in b:
			diffs.append(f"table {t}: only in {'perl' if t in a else 'java'}")
		elif a[t]["columns"] != b[t]["columns"]:
			diffs.append(f"table {t}: columns perl={a[t]['columns']} java={b[t]['columns']}")
		elif a[t]["rows"] != b[t]["rows"]:
			diffs.append(f"table {t}: rows differ\n  perl={a[t]['rows']}\n  java={b[t]['rows']}")
	return diffs


def seed_databases(tree: str) -> None:
	script = os.path.join(HERE, "setup-db.sh")
	for db in (PERL_DB, JAVA_DB):
		subprocess.run(["bash", script, db, tree], check=True)


def run_perl(tree: str, case: Case):
	env = {
		"PATH": os.environ.get("PATH", "/usr/bin:/bin"),
		"REQUEST_METHOD": case.method,
		"QUERY_STRING": urllib.parse.urlencode(case.query),
		"HTTP_HOST": HOST,
		"SERVER_NAME": HOST,      # webutil::redirect builds absolute URLs from these
		"SERVER_PORT": "80",
	}
	if case.user:
		env["REMOTE_USER"] = case.user
	if case.accept:
		env["HTTP_ACCEPT"] = case.accept
	stdin = b""
	if case.body is not None:
		stdin = case.body
		env["CONTENT_TYPE"] = case.content_type or ""
		env["CONTENT_LENGTH"] = str(len(stdin))
	# Apache runs each script from its own directory, and the scripts use relative paths to pm/ and local.conf.
	cwd = os.path.join(tree, "www", os.path.dirname(case.path))
	proc = subprocess.run(["perl", os.path.join(tree, "cgi", case.path)],
							cwd=cwd, env=env, input=stdin, capture_output=True)
	if proc.returncode != 0:
		raise RuntimeError(f"perl exited {proc.returncode} for {case.name}: {proc.stderr.decode(errors='replace')}")
	return parse_cgi_output(proc.stdout)


def parse_cgi_output(raw: bytes):
	"""Split CGI output into status, headers and body. A 'Status:' header sets the status line."""
	sep = raw.find(b"\r\n\r\n")
	sep_len = 4
	if sep < 0:
		sep = raw.find(b"\n\n")
		sep_len = 2
	if sep < 0:
		head, body = raw, b""
	else:
		head, body = raw[:sep], raw[sep + sep_len:]
	headers = {}
	status = 200
	for line in head.decode("utf-8", errors="replace").splitlines():
		if ":" not in line:
			continue
		name, value = line.split(":", 1)
		name, value = name.strip().lower(), value.strip()
		if name == "status":
			status = int(value.split()[0])
		else:
			headers[name] = value
	if status == 200 and "location" in headers:
		status = 302  # Apache turns a Location header with no Status into a 302
	return {"status": status, "headers": headers, "body": body}


class NoRedirect(urllib.request.HTTPRedirectHandler):
	def redirect_request(self, *args, **kwargs):
		return None


_opener = urllib.request.build_opener(NoRedirect)


def run_java(base: str, case: Case):
	qs = urllib.parse.urlencode(case.query)
	url = f"{base}/{case.path}" + (f"?{qs}" if qs else "")
	req = urllib.request.Request(url, data=case.body, method=case.method)
	req.add_header("Host", HOST)
	req.add_header("X-Viper-Backend-Secret", BACKEND_SECRET)
	if case.user:
		req.add_header("X-Remote-User", case.user)
	if case.accept:
		req.add_header("Accept", case.accept)
	if case.body is not None:
		req.add_header("Content-Type", case.content_type or "")
	try:
		resp = _opener.open(req, timeout=30)
	except urllib.error.HTTPError as e:
		resp = e
	headers = {k.lower(): v for k, v in resp.headers.items()}
	return {"status": resp.status if hasattr(resp, "status") else resp.code,
			"headers": headers, "body": resp.read()}


def media_type(value):
	if value is None:
		return None
	parts = [p.strip() for p in value.split(";")]
	params = []
	for p in parts[1:]:
		if "=" in p:
			k, v = p.split("=", 1)
			params.append((k.strip().lower(), v.strip().strip('"').lower()))
	return parts[0].lower(), tuple(sorted(params))


def location(value):
	"""Redirect targets. The saved-keys fragment is a list built from hash order, so compare it as a set."""
	if value is None:
		return None
	base, sep, frag = value.partition("#")
	if not sep:
		return value
	return base + "#" + ",".join(sorted(frag.split(","))) if frag else value


COMPARED_HEADERS = {
	"content-type": media_type,
	"content-disposition": lambda v: v.strip() if v else None,
	"location": location,
}


def compare(perl, java):
	"""Returns a list of difference descriptions. Empty means parity."""
	diffs = []
	if perl["status"] != java["status"]:
		diffs.append(f"status: perl={perl['status']} java={java['status']}")
	if perl["status"] >= 500:
		return diffs
	for header, norm in COMPARED_HEADERS.items():
		a = norm(perl["headers"].get(header))
		b = norm(java["headers"].get(header))
		if a != b:
			diffs.append(f"{header}: perl={a!r} java={b!r}")
	if perl["body"] != java["body"]:
		pt = perl["body"].decode("utf-8", errors="replace").splitlines(keepends=True)
		jt = java["body"].decode("utf-8", errors="replace").splitlines(keepends=True)
		diffs.append("body:\n" + "".join(difflib.unified_diff(pt, jt, "perl", "java", n=2)))
	return diffs


PHOTO_CASES = [
	Case("photos team and top", "scout/photos.cgi", method="POST", user="scout",
			body=multipart({"season": "2026"}, [("1073", "a.jpg", "image/jpeg", make_image("jpeg")),
												("1073-top", "b.png", "image/png", make_image("png")),
												("254", "c.jpg", "image/jpeg", make_image("jpeg"))])[0],
			content_type=multipart({})[1], writes=True),
	Case("photos text field ignored", "scout/photos.cgi", method="POST",
			body=multipart({"season": "2026", "1678": "not a file"})[0], content_type=multipart({})[1], writes=True),
	Case("photos wrong content type", "scout/photos.cgi", method="POST",
			body=multipart({"season": "2026"}, [("1678", "x.txt", "text/plain", b"hello")])[0],
			content_type=multipart({})[1], writes=True),
	Case("photos missing season", "scout/photos.cgi", method="POST",
			body=multipart({}, [("1678", "x.jpg", "image/jpeg", make_image("jpeg"))])[0],
			content_type=multipart({})[1], writes=True),
	Case("photos bad season", "scout/photos.cgi", method="POST",
			body=multipart({"season": "26"})[0], content_type=multipart({})[1], writes=True),
	# A browser sends an empty file name for a file input with nothing chosen.
	Case("photos empty file input", "scout/photos.cgi", method="POST",
			body=multipart({"season": "2026"}, [("1678", "", "application/octet-stream", b""),
												("254", "c.jpg", "image/jpeg", make_image("jpeg"))])[0],
			content_type=multipart({})[1], writes=True),
]

def alliances_csv() -> str:
	"""Eight alliance rows in the format the admin scripts accept."""
	header = "Alliance,Captain,First Pick,Second Pick,Won Quarter-Finals,Won Semi-Finals,Won Finals\n"
	rows = "".join(f"{i},{1000 + i},{2000 + i},{3000 + i},1,0,{1 if i == 1 else 0}\n" for i in range(1, 9))
	return header + rows


PLAYOFF_CSV = ("Match,R1,R2,R3,B1,B2,B3\n"
				"sf1,1073,254,1678,118,148,973\n"
				"f1,254,1678,973,1073,118,148\n")

FRC_SCHEDULE_NEW = ("Match,R1,R2,R3,B1,B2,B3\n"
					"pm1,1,2,3,4,5,6\n"
					"qm1,1073,254,1678,118,148,973\n"
					"qm2,254,148,1678,1073,118,973\n"
					"qf1,1073,254,1678,118,148,973\n")

FTC_SCHEDULE_NEW = "Match,R1,R2,B1,B2\nqm1,1,2,3,4\nqm2,5,6,7,8\n"

ADMIN_CASES = [
	# edit: replace a CSV, then delete one, then the schedule delete redirects home
	Case("edit replace pit", "admin/edit.cgi", method="POST", user="admin",
			body=form({"file": "2026casf.pit.csv", "csv": "event,team,scouter,team_name\n"
					"2026casf,1073,Ann,Viper Renamed\n2026casf,254,Cy,Cheesy Poofs\n"
					"2026casf,1690,Eve,Orbit\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("edit replace scouting drops empty timestamps", "admin/edit.cgi", method="POST",
			body=form({"file": "2026casf.scouting.csv", "csv": "event,match,team,scouter,comments,created,modified\n"
					"2026casf,qm7,254,Cy,back in,,\n2026casf,qm1,1073,Ann,edited,2026-03-05 10:00:00,2026-03-05 10:00:00\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("edit missing file", "admin/edit.cgi", method="POST",
			body=form({"csv": "x"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("edit malformed file", "admin/edit.cgi", method="POST",
			body=form({"file": "casf.pit.csv", "csv": "x"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("edit missing csv", "admin/edit.cgi", method="POST",
			body=form({"file": "2026casf.pit.csv", "csv": ""})[0], content_type="application/x-www-form-urlencoded",
			writes=True),
	Case("edit delete pit", "admin/edit.cgi", method="POST",
			body=form({"file": "2026casf.pit.csv", "delete": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("edit delete schedule redirects home", "admin/edit.cgi", method="POST",
			body=form({"file": "2026casf.schedule.csv", "delete": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# playoffs: alliances always, schedule when given
	Case("playoffs alliances and schedule", "admin/playoffs.cgi", method="POST", user="admin",
			body=form({"event": "2026casf", "alliancesCsv": alliances_csv(), "scheduleCsv": PLAYOFF_CSV})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("playoffs alliances only", "admin/playoffs.cgi", method="POST",
			body=form({"event": "2026casf", "alliancesCsv": alliances_csv()})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("playoffs missing alliances", "admin/playoffs.cgi", method="POST",
			body=form({"event": "2026casf", "alliancesCsv": ""})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("playoffs malformed alliances", "admin/playoffs.cgi", method="POST",
			body=form({"event": "2026casf", "alliancesCsv": "nope"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("playoffs malformed schedule", "admin/playoffs.cgi", method="POST",
			body=form({"event": "2026casf", "alliancesCsv": alliances_csv(), "scheduleCsv": "Match\nqm1\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# add-event: FRC and FTC, new and existing events, and the validation errors
	Case("add event frc with schedule and alliances", "admin/add-event.cgi", method="POST", user="admin",
			body=form({"event": "2027test", "name": "Test, Event", "location": "Here", "start": "2027-03-01",
					"end": "2027-03-03", "csv": FRC_SCHEDULE_NEW, "alliancesCsv": alliances_csv()})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("add event frc default name and keeps ids", "admin/add-event.cgi", method="POST",
			body=form({"event": "2026casf", "start": "2026-03-05", "end": "2026-03-07", "location": "Fresno"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("add event ftc", "admin/add-event.cgi", method="POST",
			body=form({"event": "2026-27ftcx", "name": "FTC Test", "location": "Here", "start": "2026-11-01",
					"end": "2026-11-02", "csv": FTC_SCHEDULE_NEW})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("add event missing id", "admin/add-event.cgi", method="POST",
			body=form({"start": "2026-03-05", "end": "2026-03-07"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("add event malformed start", "admin/add-event.cgi", method="POST",
			body=form({"event": "2027x", "start": "03/05/2027", "end": "2027-03-07"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("add event malformed frc schedule", "admin/add-event.cgi", method="POST",
			body=form({"event": "2027x", "start": "2027-03-05", "end": "2027-03-07", "csv": "Match\nqm1\n"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# photo-edit: rotate a stored photo, delete one, and the missing-row 404
	Case("photo-edit rotate", "admin/photo-edit.cgi", method="POST",
			body=form({"file": "2026/1073.jpg", "rotate-clockwise": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("photo-edit missing photo", "admin/photo-edit.cgi", method="POST",
			body=form({"file": "2026/9999.jpg", "rotate-counter-clockwise": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("photo-edit delete", "admin/photo-edit.cgi", method="POST",
			body=form({"file": "2026/254-top.jpg", "delete": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("photo-edit malformed", "admin/photo-edit.cgi", method="POST",
			body=form({"file": "1073.jpg"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	# stats-config: each type, and the validation errors
	Case("stats config stats", "admin/stats-config.cgi", method="POST", user="admin",
			body=form({"season": "2026", "type": "stats", "return": "/stats.html",
					"conf": '{"Scoring":{"graph":"bar","data":["auto_fuel_score","tele_fuel_score"]}}'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config team", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "team", "conf": '{"Climb":{"graph":"heatmap","data":["tele_climb_level"]}}'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config whiteboard", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "whiteboard", "conf": '["auto_fuel_score","tele_fuel_score"]'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config predictor", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "predictor", "conf": '{"epa":{"data":["tele_fuel_score"]}}'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config bad return", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "stats", "return": "http://evil.example/", "conf": "{}"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config bad type", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "pie", "conf": "{}"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config bad graph kind", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "stats",
					"conf": '{"Scoring":{"graph":"pie","data":["a"]}}'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config outer array for stats", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "stats", "conf": '["a"]'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config empty data", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "stats", "conf": '{"x":{"graph":"bar","data":[]}}'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("stats config invalid json", "admin/stats-config.cgi", method="POST",
			body=form({"season": "2026", "type": "stats", "conf": "{nope"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# local-config: writes local.js, with checks for each rule
	Case("local config save", "admin/local-config.cgi", method="POST", user="admin",
			body=form({"ourTeam": "1073", "showScoutingComments": "1",
					"transferHosts": '["a.example.com","https://b.example.com/"]'})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config save again clears hosts", "admin/local-config.cgi", method="POST",
			body=form({"ourTeam": "254", "transferHosts": "[]"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config get rejected", "admin/local-config.cgi", writes=True),
	Case("local config non numeric team", "admin/local-config.cgi", method="POST",
			body=form({"ourTeam": "abc"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config team too big", "admin/local-config.cgi", method="POST",
			body=form({"ourTeam": "100000"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config bad hosts json", "admin/local-config.cgi", method="POST",
			body=form({"transferHosts": "[oops"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config hosts not array", "admin/local-config.cgi", method="POST",
			body=form({"transferHosts": "{}"})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("local config bad host", "admin/local-config.cgi", method="POST",
			body=form({"transferHosts": '["bad host!"]'})[0], content_type="application/x-www-form-urlencoded",
			writes=True),
	# delete-event last: it removes the 2026ariz event
	Case("delete event needs post", "admin/delete-event.cgi", {"event": "2026ariz", "confirm": "2026ariz"}, writes=True),
	Case("delete event confirm mismatch", "admin/delete-event.cgi", method="POST",
			body=form({"event": "2026ariz", "confirm": "2026casf"})[0], content_type="application/x-www-form-urlencoded",
			writes=True),
	Case("delete event malformed", "admin/delete-event.cgi", method="POST",
			body=form({"event": "casf", "confirm": "casf"})[0], content_type="application/x-www-form-urlencoded",
			writes=True),
	Case("delete event", "admin/delete-event.cgi", method="POST", user="admin",
			body=form({"event": "2026ariz", "confirm": "2026ariz"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
]

def import_json(files: dict) -> str:
	return json.dumps(files, indent=1)


def b64_data_url(mime: str, data: bytes) -> str:
	return f"data:{mime};base64," + base64.b64encode(data).decode()


BIG_SCOUTING = "event,match,team,scouter,comments,created,modified\n" + "".join(
	f"2026ariz,qm{i},{1000 + i},Bulk{i},comment number {i} with \\\"quotes\\\" and a \\\\ backslash,"
	f"2026-03-12 10:00:00,2026-03-12 10:00:00\n" for i in range(1, 121))

IMPORT_CASES = [
	Case("import csv pit and event and json", "admin/import.cgi", method="POST", user="admin",
			body=form({"json": import_json({
				"data/2026casf.pit.csv": "event,team,scouter,team_name\n2026casf,1073,Ann,Imported Viper\n",
				"data/2026ariz.event.csv": "name,location,blue_alliance_id,end,first_inspires_id,start\n"
										"Arizona Imported,Tucson,,2026-03-14,,2026-03-12\n",
				"data/2026casf.epa.json": "{\"teams\":[]}",
			})})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("import large scouting csv spans chunks", "admin/import.cgi", method="POST",
			body=form({"json": import_json({"data/2026ariz.scouting.csv": BIG_SCOUTING})})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("import base64 csv and image", "admin/import.cgi", method="POST",
			body=form({"json": import_json({
				"data/2026casf.scouting.csv": b64_data_url("text/csv", "event,match,team,scouter\n2026casf,qm9,118,Fay\n".encode()),
				"data/2026/148.jpg": b64_data_url("image/jpeg", make_image("jpeg")),
			})})[0], content_type="application/x-www-form-urlencoded", writes=True),
	Case("import multipart file upload", "admin/import.cgi", method="POST",
			body=multipart({}, [("json", "upload.json", "application/json", import_json({
				"data/2026casf.pit.csv": "event,team,scouter,team_name\n2026casf,254,Cy,Uploaded\n"}).encode())])[0],
			content_type=multipart({})[1], writes=True),
	Case("import multipart field like the export page", "admin/import.cgi", method="POST",
			body=multipart({"json": import_json({
				"data/2026casf.pit.csv": "event,team,scouter,team_name\n2026casf,254,Cy,From a field\n"})})[0],
			content_type=multipart({})[1], writes=True),
	Case("import over 2 MB", "admin/import.cgi", method="POST",
			body=form({"json": import_json({
				"data/2026/148.jpg": b64_data_url("image/jpeg", bytes(range(256)) * 9000),
				"data/2026casf.pit.csv": "event,team,scouter\n2026casf,254,Cy\n"})})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# Over the limit of the other uploads, but within the import's. The JSON files are not stored.
	Case("import over 20 MB", "admin/import.cgi", method="POST",
			body=multipart({"json": import_json({
				**{f"data/2026casf.part{i}.json": "y" * (1900 * 1024) for i in range(12)},
				"data/2026casf.pit.csv": "event,team,scouter\n2026casf,254,Cy\n"})})[0],
			content_type=multipart({})[1], writes=True),
	Case("import file over 2 MB", "admin/import.cgi", method="POST",
			body=multipart({"json": import_json({
				"data/2026casf.big.json": "\"\\" * (1024 * 1024),
				"data/2026casf.pit.csv": "event,team,scouter\n2026casf,254,Cy\n"})})[0],
			content_type=multipart({})[1], writes=True),
	Case("import data without a key", "admin/import.cgi", method="POST",
			body=multipart({"json": "{" + "x" * 100000})[0], content_type=multipart({})[1], writes=True),
	Case("import invalid path", "admin/import.cgi", method="POST",
			body=form({"json": import_json({"../etc/passwd.csv": "x", "data/2026casf.pit.csv":
											"event,team,scouter\n2026casf,1073,Ann\n"})})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("import without an event name", "admin/import.cgi", method="POST",
			body=form({"json": import_json({"data/2026/9999.jpg": "not really"})})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	# The season folder photos come last, as in an export, and must not replace the event name.
	Case("import season folder with suffix", "admin/import.cgi", method="POST",
			body=form({"json": import_json({
				"/data/2026-27casf.pit.csv": "event,team,scouter\n2026-27casf,1073,Ann\n",
				"/data/2026-27/1073.jpg": b64_data_url("image/jpeg", make_image("jpeg")),
				"/data/2026-27/1073-top.jpg": b64_data_url("image/jpeg", make_image("jpeg")),
			})})[0], content_type="application/x-www-form-urlencoded", writes=True),
	# Only the data file types are tables that a file name may select. The valid file is still imported.
	Case("import unknown csv types", "admin/import.cgi", method="POST",
			body=form({"json": import_json({
				"data/2026casf.sites.csv": "event,local_js\n2026casf,changed\n",
				"data/2026casf.images.csv": "event,team\n2026casf,1073\n",
				"data/2026casf.pit.csv": "event,team,scouter\n2026casf,1073,Ann\n"})})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
	Case("import missing json", "admin/import.cgi", method="POST", body=b"",
			content_type="application/x-www-form-urlencoded", writes=True),
]

FRC_CASES = [
	Case("frc event casf", "admin/frc-api-event.cgi", {"event": "2026casf"}, user="admin", writes=True),
	Case("frc event uppercase with first", "admin/frc-api-event.cgi", {"event": "2026CASF", "first": "2026/casf"},
			writes=True),
	Case("frc event custom key", "admin/frc-api-event.cgi", {"event": "2026casf2", "first": "2026casf"}, writes=True),
	Case("frc event no schedule redirects to import", "admin/frc-api-event.cgi", {"event": "2026nosched"}, writes=True),
	Case("frc event pagination", "admin/frc-api-event.cgi", {"event": "2026big"}, writes=True),
	Case("frc event alliance error continues", "admin/frc-api-event.cgi", {"event": "2026noall"}, writes=True),
	Case("frc event info 404", "admin/frc-api-event.cgi", {"event": "2026missing"}, writes=True),
	Case("frc event nothing returned", "admin/frc-api-event.cgi", {"event": "2026empty"}, writes=True),
	Case("frc event missing id", "admin/frc-api-event.cgi", {}, writes=True),
	Case("frc event malformed id", "admin/frc-api-event.cgi", {"event": "casf"}, writes=True),
	Case("frc event malformed first", "admin/frc-api-event.cgi", {"event": "2026casf", "first": "casf"}, writes=True),
	Case("frc season 2026", "admin/frc-api-season.cgi", {"year": "2026"}, writes=True),
	Case("frc season param nothing returned", "admin/frc-api-season.cgi", {"season": "2024"}, writes=True),
	Case("frc season missing year", "admin/frc-api-season.cgi", {}, writes=True),
	Case("frc season malformed year", "admin/frc-api-season.cgi", {"year": "26"}, writes=True),
]

FTC_CASES = [
	Case("ftc event 2026-27 casf", "admin/ftc-api-event.cgi", {"event": "2026-27casf"}, user="admin", writes=True),
	Case("ftc event uppercase with first", "admin/ftc-api-event.cgi", {"event": "2026-27CASF", "first": "2026/casf"},
			writes=True),
	Case("ftc event no schedule redirects to import", "admin/ftc-api-event.cgi", {"event": "2026-27nosched"},
			writes=True),
	Case("ftc event pagination", "admin/ftc-api-event.cgi", {"event": "2026-27big"}, writes=True),
	Case("ftc event info 404 is fatal", "admin/ftc-api-event.cgi", {"event": "2026-27missing"}, writes=True),
	Case("ftc event nothing returned", "admin/ftc-api-event.cgi", {"event": "2026-27empty"}, writes=True),
	Case("ftc event missing id", "admin/ftc-api-event.cgi", {}, writes=True),
	Case("ftc event malformed id", "admin/ftc-api-event.cgi", {"event": "2026casf"}, writes=True),
	Case("ftc event malformed first", "admin/ftc-api-event.cgi", {"event": "2026-27casf", "first": "casf"}, writes=True),
	Case("ftc season 2026-27", "admin/ftc-api-season.cgi", {"season": "2026-27"}, writes=True),
	Case("ftc season nothing returned", "admin/ftc-api-season.cgi", {"season": "2024-25"}, writes=True),
	Case("ftc season missing", "admin/ftc-api-season.cgi", {}, writes=True),
	Case("ftc season malformed", "admin/ftc-api-season.cgi", {"season": "2026"}, writes=True),
]

STATBOTICS_CASES = [
	Case("statbotics casf", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "2026CASF"}, writes=True),
	Case("statbotics keeps event case", "admin/statbotics-event.cgi", {"event": "2026CASF", "sbevent": "2026casf"},
			writes=True),
	Case("statbotics missing event", "admin/statbotics-event.cgi", {"sbevent": "2026casf"}, writes=True),
	Case("statbotics malformed event", "admin/statbotics-event.cgi", {"event": "casf", "sbevent": "2026casf"},
			writes=True),
	Case("statbotics missing sbevent", "admin/statbotics-event.cgi", {"event": "2026casf"}, writes=True),
	Case("statbotics malformed sbevent", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "x"},
			writes=True),
	Case("statbotics http error", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "2026missing"},
			writes=True),
	Case("statbotics empty array", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "2026nodata"},
			writes=True),
	Case("statbotics null", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "2026null"}, writes=True),
	Case("statbotics invalid json", "admin/statbotics-event.cgi", {"event": "2026casf", "sbevent": "2026notjson"},
			writes=True),
	Case("statbotics scalar accepted (JSON::PP allows a bare number)", "admin/statbotics-event.cgi",
			{"event": "2026casf", "sbevent": "2026scalar"}, writes=True),
]


def rejected(name: str, path: str, fields: dict, accept: str | None = None) -> Case:
	"""A POST that fails parameter validation."""
	body, content_type = form(fields)
	return Case("rejected " + name, path, method="POST", body=body, content_type=content_type, accept=accept, writes=True)


def stats_conf(name: str, kind: str, conf: str) -> Case:
	return rejected("stats config " + name, "admin/stats-config.cgi", {"season": "2026", "type": kind, "conf": conf})


DATES = {"event": "2027x", "start": "2027-03-05", "end": "2027-03-07"}

# Checks not covered by the cases above. Both backends answer 400, so the error bodies are compared too.
VALIDATION_CASES = [
	Case("rejected season files missing season", "season-files.cgi"),
	Case("rejected file api name", "file.cgi", {"file": "nope.json"}),
	Case("rejected file csv name", "file.cgi", {"file": "nope.csv"}),
	Case("rejected html escaping", "event-files.cgi", {"event": "<b>\"'&"}),
	Case("rejected as json", "event-files.cgi", {"event": "casf"}, accept="application/json"),
	rejected("upload as json", "scout/upload.cgi", {"csv": "event,team\n2026casf,x\n"}, accept="application/json"),
	rejected("upload missing team value", "scout/upload.cgi", {"csv": "event,team\n2026casf,\n"}),
	rejected("add event malformed end", "admin/add-event.cgi", {**DATES, "end": "soon"}),
	rejected("add event malformed ftc schedule", "admin/add-event.cgi",
			{**DATES, "event": "2026-27x", "csv": "Match\nqm1\n"}),
	rejected("add event malformed alliances", "admin/add-event.cgi", {**DATES, "alliancesCsv": "nope"}),
	rejected("playoffs missing event", "admin/playoffs.cgi", {}),
	rejected("playoffs alliances extra newline", "admin/playoffs.cgi",
			{"event": "2026casf", "alliancesCsv": alliances_csv() + "\n"}),
	rejected("edit event with newline", "admin/edit.cgi", {"file": "2026casf.pit.csv\n", "csv": "x"}),
	rejected("edit unknown csv type", "admin/edit.cgi", {"file": "2026casf.sites.csv", "csv": "event\n2026casf\n"}),
	rejected("edit delete unknown csv type", "admin/edit.cgi", {"file": "2026casf.sites.csv", "delete": "1"}),
	rejected("photo-edit missing file", "admin/photo-edit.cgi", {}),
	rejected("delete event missing id", "admin/delete-event.cgi", {}),
	rejected("stats config missing season", "admin/stats-config.cgi", {}),
	rejected("stats config missing type", "admin/stats-config.cgi", {"season": "2026"}),
	rejected("stats config missing conf", "admin/stats-config.cgi", {"season": "2026", "type": "stats"}),
	stats_conf("whiteboard not array", "whiteboard", "{}"),
	stats_conf("whiteboard bad stat", "whiteboard", '[["a"]]'),
	stats_conf("predictor not map", "predictor", "[]"),
	stats_conf("predictor section not map", "predictor", '{"s":1}'),
	stats_conf("predictor no data", "predictor", '{"s":{}}'),
	stats_conf("predictor extra field", "predictor", '{"s":{"data":["a"],"x":1}}'),
	stats_conf("empty graph name", "stats", '{"":{}}'),
	stats_conf("graph not map", "stats", '{"x":[]}'),
	stats_conf("graph missing fields", "stats", '{"x":{}}'),
	stats_conf("graph bad field", "team", '{"x":{"graph":"bar","data":["a b"]}}'),
	rejected("local config hosts null", "admin/local-config.cgi", {"transferHosts": "null"}),
	# Not rejected: ourTeam is optional.
	Case("local config without ourTeam", "admin/local-config.cgi", method="POST", body=form({"showReviewRequest": "1"})[0],
			content_type="application/x-www-form-urlencoded", writes=True),
]


def main() -> int:
	ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
	ap.add_argument("--java-url", default=os.environ.get("PARITY_JAVA_URL", "http://127.0.0.1:18080"))
	ap.add_argument("--work", default=os.environ.get("PARITY_WORK", os.path.join(os.path.expanduser("~"), ".cache", "viper-parity")))
	ap.add_argument("--only", help="run cases whose name contains this text")
	ap.add_argument("--config-only", action="store_true",
					help="write the config files, such as java.conf for starting Tomcat, then exit")
	args = ap.parse_args()

	os.makedirs(args.work, exist_ok=True)
	tree = build_perl_tree(args.work)
	write_configs(args.work, tree)
	if args.config_only:
		return 0
	start_frc_stub()
	print("seeding databases...")
	seed_databases(tree)

	failed = 0
	cases = [c for c in CASES + WRITE_CASES + PHOTO_CASES + ADMIN_CASES + IMPORT_CASES + FRC_CASES + FTC_CASES + STATBOTICS_CASES + VALIDATION_CASES if not args.only or args.only in c.name]
	for case in cases:
		start = time.monotonic()
		perl = run_perl(tree, case)
		java = run_java(args.java_url, case)
		diffs = compare(perl, java)
		if case.writes:
			diffs += diff_snapshots(snapshot(PERL_DB), snapshot(JAVA_DB))
		took = f"({time.monotonic() - start:.0f}s)"  # both requests and any database comparison
		if not diffs:
			print(f"PASS  {case.name}  [{perl['status']}] {took}")
		elif case.known_diff:
			print(f"KNOWN {case.name}  {case.known_diff} {took}")
			for d in diffs:
				print("      " + d.replace("\n", "\n      "))
		else:
			failed += 1
			print(f"FAIL  {case.name} {took}")
			for d in diffs:
				print("      " + d.replace("\n", "\n      "))
	print(f"\n{len(cases) - failed} of {len(cases)} cases match ({failed} failing)")
	return 1 if failed else 0


if __name__ == "__main__":
	sys.exit(main())
