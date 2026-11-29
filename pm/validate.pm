#!/usr/bin/perl

# Request parameter validation for the CGI scripts. A failed validate method answers with
# 400 Bad Request through webutil, which ends the script.
#
# java/.../ParamaterValidator.java is the Java copy: titles and help text must stay identical
# in both, and both test suites should change together.

use strict;
use warnings;
package validate;
use JSON::PP;
use webutil;

# A season: 2000-2099, optionally followed by a -NN suffix (e.g. 2026 or 2026-01).
our $SEASON = qr/\A20[0-9]{2}(-[0-9]{2})?\z/;
# An FTC season, which always has the -NN suffix.
our $FTC_SEASON = qr/\A20[0-9]{2}-[0-9]{2}\z/;
# The season at the start of an event ID.
our $SEASON_PREFIX = qr/\A(20[0-9]{2}(?:-[0-9]{2})?)/;
# A year: 2000-2099.
our $YEAR = qr/\A20[0-9]{2}\z/;
# A date: YYYY-MM-DD.
our $DATE = qr/\A20[0-9]{2}-[0-9]{2}-[0-9]{2}\z/;

# An event ID: a year followed by more letters, digits or dashes.
our $EVENT = qr/\A20[0-9]{2}[a-zA-Z0-9\-]+\z/;
# An FTC event ID: an FTC season followed by the event.
our $FTC_EVENT = qr/\A20[0-9]{2}-[0-9]{2}[a-zA-Z0-9\-]+\z/;
# A FIRST event ID such as 2026casj or 2026/casj. Groups: year, event code.
our $FIRST_ID = qr/\A(20[0-9]{2})\/?([a-zA-Z0-9\-]+)\z/;

# A team number: one or more digits.
our $TEAM = qr/\A[0-9]+\z/;
# A team with an optional photo view, such as 1234-top. Groups: team, view.
our $TEAM_VIEW = qr/\A([0-9]+)(?:-([a-z]+))?\z/;
# A match name such as qm12 or 1p3.
our $MATCH = qr/\A[0-9]*[a-z]+[0-9]+\z/;
# A CSV heading or statistic name.
our $NAME = qr/\A[a-zA-Z0-9_\-]+\z/;
# A revision number of a data file.
our $REVISION = qr/\A[0-9]+\z/;

# The data file types. A CSV file name selects a database table, so no other type may be accepted.
our $CSV_TYPE = qr/(?:scouting|pit|subjective|event|schedule|alliances)/;
# An <event>.<type>.csv file name.
our $CSV_FILE = qr/\A20[0-9]{2}[a-zA-Z0-9\-]+\.$CSV_TYPE\.csv\z/;
# A CSV file served from /data/. Groups: season, event without the season, type.
our $DATA_CSV_FILE = qr/\A(20[0-9]{2}(?:-[0-9]{2})?)([a-zA-Z0-9\-]+)\.($CSV_TYPE)\.csv\z/;
# A CSV file with revision history.
our $HISTORY_FILE = qr/\A20[0-9]{2}[a-zA-Z0-9\-\.]+\.csv\z/;
# A team photo, <season>/<team>[-<view>].jpg. Groups: season, team, view.
our $PHOTO_FILE = qr/\A(20[0-9]{2}(?:-[0-9]{2})?)\/([0-9]+)(?:-([a-z]+))?\.jpg\z/;
# A site configuration file, <season>/<type>.json. Groups: season, type.
our $SITE_CONF_FILE = qr/\A(20[0-9]{2}(?:-[0-9]{2})?)\/([a-z\-]+)\.json\z/;
# An API data file, <event>.<name>.json. Groups: event, name.
our $API_FILE = qr/\A(20[0-9]{2}[a-zA-Z0-9\-]*)\.([a-z0-9.]+)\.json\z/;
# A file path inside an import upload. A CSV file must be named <event>.<type>.csv.
our $IMPORT_PATH = qr/\A\/?data(?:\/20[0-9]{2}(?:-[0-9]{2})?)?\/(?:[.a-zA-Z0-9\-]+\.(?:json|jpg|webp)|20[0-9]{2}[a-zA-Z0-9\-]+\.$CSV_TYPE\.csv)\z/;
# A photo field of upload.cgi, <season>/<team>[-top]. Groups: season, team with view.
our $UPLOAD_PHOTO_FIELD = qr/\A([0-9]+(?:-[0-9]{2})?)\/([0-9]+(?:-top)?)\z/;
# The required start of an uploaded photo's data.
our $PHOTO_DATA_PREFIX = "data:image/jpeg;base64,";

our $ALLIANCES_CSV = qr/\AAlliance,Captain,First Pick,Second Pick,(?:(?:Won Quarter-Finals,Won Semi-Finals)|(?:Won Playoffs Round 1,Won Playoffs Round 2,Won Playoffs Round 3,Won Playoffs Round 4,Won Playoffs Round 5)),Won Finals\n(?:[0-9]+(?:,[0-9]+){3}(,[01]?){3,6}\n){8}\z/;
our $PLAYOFF_SCHEDULE_CSV = qr/\AMatch,R1,R2,R3,B1,B2,B3\n(?:(?:f|sf|qf|1p|2p|3p|4p|5p)[0-9]+(?:,[0-9]+){6}\n)+\z/;
our $FRC_SCHEDULE_CSV = qr/\A(Match,R1,R2,R3,B1,B2,B3\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){6}\n)*)?\z/;
our $FTC_SCHEDULE_CSV = qr/\A(Match,R1,R2,B1,B2\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){4}\n)*)?\z/;

# A page on this site to return to: / or /page.html with an optional query or fragment.
our $RETURN_PATH = qr/\A\/([a-z]+\.html([#?][#?a-zA-Z0-9\-_=&]+)?)?\z/;
our $STATS_TYPE = qr/\A(team|stats|whiteboard|predictor)\z/;
our $GRAPH_KIND = qr/\A(bar|boxplot|heatmap|stacked|stacked_percent|timeline)\z/;
# A transfer host: a host name or address, optionally with a scheme, port and trailing slash.
our $HOST = qr/\A((https?:\/\/)?)([a-zA-Z0-9\-.:]+)(\/?)\z/;
our $MAX_TEAM = 99999;

# Tests may pass their own object in place of webutil. It needs a badRequest method that does not return.
sub new {
	my ($class, $webutil) = @_;
	my $self = {webutil => $webutil || webutil->new};
	bless $self, $class;
	return $self;
}

sub fail {
	my ($self, $title, $help) = @_;
	$self->{webutil}->badRequest($title, $help);
}

sub missing {
	my ($value) = @_;
	return !defined $value || $value eq '';
}

# The common check: the value was given and matches the pattern. The name completes the title,
# as in "Missing season" or "Malformed season". Returns the pattern's groups.
sub checkPattern {
	my ($self, $value, $pattern, $name) = @_;
	$self->fail("Missing $name") if (missing($value));
	my @groups = ($value =~ $pattern);
	$self->fail("Malformed $name", $value) if (!@groups);
	return @groups;
}

# Seasons, years and dates

sub validateSeason {
	my ($self, $season) = @_;
	$self->checkPattern($season, $SEASON, "season");
}

sub validateFtcSeason {
	my ($self, $season) = @_;
	$self->checkPattern($season, $FTC_SEASON, "season");
}

sub validateYear {
	my ($self, $year) = @_;
	$self->checkPattern($year, $YEAR, "year");
}

# The name is the parameter being checked: start or end.
sub validateDate {
	my ($self, $date, $name) = @_;
	$self->checkPattern($date, $DATE, $name);
}

# Events, teams and matches

sub validateEvent {
	my ($self, $event) = @_;
	$self->checkPattern($event, $EVENT, "event ID");
}

sub validateFtcEvent {
	my ($self, $event) = @_;
	$self->checkPattern($event, $FTC_EVENT, "event ID");
}

sub validateSbEvent {
	my ($self, $sbevent) = @_;
	$self->checkPattern($sbevent, $EVENT, "sbevent ID");
}

# Returns the year and event code.
sub validateFirstEvent {
	my ($self, $first) = @_;
	return $self->checkPattern($first, $FIRST_ID, "first event ID");
}

# The confirm parameter must repeat the event ID.
sub validateConfirmation {
	my ($self, $event, $confirm) = @_;
	$self->fail("Confirmation must match the event ID") if (!defined $confirm || $confirm ne $event);
}

sub isTeam {
	my ($self, $team) = @_;
	return defined $team && $team =~ $TEAM;
}

sub validateTeam {
	my ($self, $team) = @_;
	$self->checkPattern($team, $TEAM, "team");
}

# The site's own team is optional, and limited to five digits.
sub validateOurTeam {
	my ($self, $team) = @_;
	return if (missing($team));
	$self->validateTeam($team);
	$self->fail("ourTeam must be 0-99999") if ($team > $MAX_TEAM);
}

sub validateMatch {
	my ($self, $match) = @_;
	$self->checkPattern($match, $MATCH, "match name");
}

# File names

# Only checks that a file name was given. The format depends on what kind of file it is.
sub validateFileName {
	my ($self, $file) = @_;
	$self->fail("Missing file name") if (missing($file));
}

sub validateCsvFileName {
	my ($self, $file) = @_;
	$self->checkPattern($file, $CSV_FILE, "file name");
}

# Returns the season, event without the season, and type.
sub validateDataCsvFileName {
	my ($self, $file) = @_;
	return $self->checkPattern($file, $DATA_CSV_FILE, "file name");
}

# Used by revisions.cgi and revert.cgi, which have no Java copy.
sub validateHistoryFileName {
	my ($self, $file) = @_;
	$self->checkPattern($file, $HISTORY_FILE, "file name");
}

# Optional. Used by revisions.cgi and revert.cgi, which have no Java copy.
sub validateRevision {
	my ($self, $revision) = @_;
	return if (missing($revision));
	$self->checkPattern($revision, $REVISION, "revision");
}

# Returns the season, team and view (undef when there is none).
sub validatePhotoFileName {
	my ($self, $file) = @_;
	return $self->checkPattern($file, $PHOTO_FILE, "file name");
}

# Returns the season and type.
sub validateSiteConfFileName {
	my ($self, $file) = @_;
	return $self->checkPattern($file, $SITE_CONF_FILE, "file name");
}

# Returns the event and name.
sub validateApiFileName {
	my ($self, $file) = @_;
	return $self->checkPattern($file, $API_FILE, "file name");
}

sub isImportPath {
	my ($self, $path) = @_;
	return defined $path && $path =~ $IMPORT_PATH;
}

# CSV content

sub validateCsv {
	my ($self, $csv) = @_;
	$self->fail("Missing CSV") if (!$csv);
}

# Expects line endings already converted to \n.
sub validateAlliancesCsv {
	my ($self, $csv) = @_;
	$self->fail("Missing alliances CSV") if (!$csv);
	$self->checkPattern($csv, $ALLIANCES_CSV, "alliances CSV");
}

# Expects line endings already converted to \n.
sub validatePlayoffScheduleCsv {
	my ($self, $csv) = @_;
	$self->checkPattern($csv, $PLAYOFF_SCHEDULE_CSV, "playoffs CSV");
}

# A match schedule, which may be empty. Expects line endings already converted to \n.
sub validateScheduleCsv {
	my ($self, $csv, $ftc) = @_;
	my $pattern = $ftc ? $FTC_SCHEDULE_CSV : $FRC_SCHEDULE_CSV;
	$self->fail($ftc ? "Malformed FTC CSV" : "Malformed FRC CSV", $csv) if ($csv !~ $pattern);
}

# Uploads

# A header row of upload.cgi, which starts with "event".
sub validateUploadHeaders {
	my ($self, $headers) = @_;
	foreach my $key (qw(event team)){
		$self->fail("Missing column", "Expected $key CSV heading") if (!grep { $_ eq $key } @{$headers});
	}
	foreach my $name (@{$headers}){
		$self->fail("Unexpected CSV heading", $name) if ($name !~ $NAME);
	}
}

# A data row of upload.cgi must follow a header row and be the same size.
# The columns are the header names mapped to their index, or undef before any header row.
sub validateUploadRow {
	my ($self, $columns, $row) = @_;
	$self->fail("Didn't find a header row starting with 'event' before other data") if (!$columns);
	my $size = scalar @{$row};
	my $headerSize = scalar keys %{$columns};
	if ($headerSize != $size){
		my @names = sort { $columns->{$a} <=> $columns->{$b} } keys %{$columns};
		$self->fail("Bad row size", "CSV row size ($size) doesn't match heading row size($headerSize)\n".join(",", @names)."\n".join(",", @{$row}));
	}
}

# The season and team with view for a photo field name, or an empty list for other fields.
sub uploadPhotoField {
	my ($self, $name) = @_;
	return ($name =~ $UPLOAD_PHOTO_FIELD);
}

sub validatePhotoData {
	my ($self, $data) = @_;
	$self->fail("Photo is not '$PHOTO_DATA_PREFIX'", $data) if (!defined $data || index($data, $PHOTO_DATA_PREFIX) != 0);
}

sub validateImageType {
	my ($self, $contentType) = @_;
	$self->fail("Expected image photo upload", $contentType) if (!defined $contentType || $contentType !~ /\Aimage\//);
}

# An import needs its JSON, either as an uploaded file or as a parameter.
sub validateImportJson {
	my ($self, $uploaded, $json) = @_;
	$self->fail("Missing json") if (!$uploaded && !$json);
}

# Requests and site configuration

sub validatePost {
	my ($self, $method) = @_;
	$self->fail("POST method required") if (!defined $method || $method ne 'POST');
}

sub validateReturnPath {
	my ($self, $path) = @_;
	$self->checkPattern($path, $RETURN_PATH, "return");
}

# Returns whether the text is one JSON value, and the value.
sub parseJson {
	my ($text) = @_;
	my $value;
	my $ok = eval { $value = JSON::PP->new->utf8->allow_nonref->decode($text); 1 };
	return ($ok, $value);
}

# A JSON value as the text to check and report.
sub jsonText {
	my ($value) = @_;
	return '' if (!defined $value);
	return JSON::PP->new->canonical->allow_nonref->encode($value) if (ref $value);
	return "$value";
}

# The optional JSON array of transfer hosts. Returns the hosts, or an empty array when there are none.
sub validateTransferHosts {
	my ($self, $json) = @_;
	return [] if (!$json);
	my ($ok, $parsed) = parseJson($json);
	$self->fail("Invalid transfer hosts format") if (!$ok);
	$self->fail("transferHosts must be an array") if (ref $parsed ne 'ARRAY');
	my $hosts = [];
	foreach my $value (@{$parsed}){
		my $host = jsonText($value);
		$self->fail("Invalid hostname in transferHosts: '$host'") if ($host !~ $HOST);
		push(@{$hosts}, $host);
	}
	return $hosts;
}

sub validateStatsType {
	my ($self, $type) = @_;
	$self->checkPattern($type, $STATS_TYPE, "type");
}

# The JSON configuration for stats-config.cgi. Its expected shape depends on the type.
sub validateStatsConf {
	my ($self, $type, $conf) = @_;
	$self->fail("Missing conf") if (missing($conf));
	my ($ok, $parsed) = parseJson($conf);
	$self->fail("conf not in json format") if (!$ok);
	if ($type eq 'whiteboard'){
		$self->checkWhiteboard($parsed);
	} elsif ($type eq 'predictor'){
		$self->checkPredictor($parsed);
	} else {
		$self->checkGraphs($parsed);
	}
}

sub checkStatNames {
	my ($self, $fields, $title) = @_;
	foreach my $field (@{$fields}){
		my $name = jsonText($field);
		$self->fail($title, $name) if ($name !~ $NAME);
	}
}

sub checkDataArray {
	my ($self, $data) = @_;
	$self->fail("Expected [ following data:") if (ref $data ne 'ARRAY');
	$self->fail("Empty data array") if (!@{$data});
}

sub checkWhiteboard {
	my ($self, $parsed) = @_;
	$self->fail("Expected outer array") if (ref $parsed ne 'ARRAY');
	$self->checkStatNames($parsed, "Unexpected stat");
}

sub checkPredictor {
	my ($self, $parsed) = @_;
	$self->fail("Expected outer map") if (ref $parsed ne 'HASH');
	foreach my $name (sort keys %{$parsed}){
		my $section = $parsed->{$name};
		$self->fail("Expected :{ following '$name'") if (ref $section ne 'HASH');
		$self->checkDataArray($section->{"data"});
		$self->fail("Expected only data field") if (scalar keys %{$section} != 1);
		$self->checkStatNames($section->{"data"}, "Unexpected stat");
	}
}

sub checkGraphs {
	my ($self, $parsed) = @_;
	$self->fail("Expected outer map") if (ref $parsed ne 'HASH');
	foreach my $graph (sort keys %{$parsed}){
		my $graphConf = $parsed->{$graph};
		$self->fail("Empty graph name") if ($graph eq '');
		$self->fail("Expected :{ following '$graph'") if (ref $graphConf ne 'HASH');
		$self->fail("Expected only graph and data fields", $graph) if (scalar keys %{$graphConf} != 2);
		my $kind = jsonText($graphConf->{"graph"});
		$self->fail("$graph.graph should be one of bar|boxplot|heatmap|stacked|stacked_percent|timeline", $kind) if ($kind !~ $GRAPH_KIND);
		$self->checkDataArray($graphConf->{"data"});
		$self->checkStatNames($graphConf->{"data"}, "Unexpected graph field");
	}
}

1;
