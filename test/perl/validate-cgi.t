#!/usr/bin/perl

# Runs the real CGI scripts with bad parameters and checks for 400 Bad Request, which shows that each
# script is wired to pm/validate.pm. Only failing requests are made, so no data or database is touched.
# The scripts run from a temporary copy of cgi/ and pm/ with its own local.conf.

use strict;
use warnings;
use FindBin;
use File::Temp qw(tempdir);
use Test::More;

my $root = "$FindBin::Bin/../..";
my $tree = tempdir(CLEANUP => 1);
system('cp', '-r', "$root/cgi", "$root/pm", $tree) == 0 or die "Cannot copy scripts to $tree";
# The API scripts refuse to start without credentials.
open(my $conf, '>', "$tree/local.conf") or die "Cannot write local.conf: $!";
print $conf map { "$_=\"test\"\n" } qw(FRC_API_USER FRC_API_TOKEN FTC_API_USER FTC_API_TOKEN);
close $conf;

sub encode {
	my ($text) = @_;
	$text =~ s/([^a-zA-Z0-9_.\-])/sprintf("%%%02X", ord($1))/ge;
	return $text;
}

# Runs a script the way a web server does, from its own directory, and returns its output.
sub request {
	my ($script, $method, %params) = @_;
	my ($dir, $file) = $script =~ /\A(.*?)([^\/]+)\z/;
	local %ENV = (
		PATH => $ENV{PATH},
		REQUEST_METHOD => $method,
		QUERY_STRING => join('&', map { "$_=".encode($params{$_}) } sort keys %params),
		CONTENT_LENGTH => 0,
		CONTENT_TYPE => 'application/x-www-form-urlencoded',
	);
	# POST scripts read the body, which is passed on standard input.
	if ($method eq 'POST'){
		my $body = $ENV{QUERY_STRING};
		$ENV{QUERY_STRING} = '';
		$ENV{CONTENT_LENGTH} = length $body;
		open(my $fh, '>', "$tree/body") or die "Cannot write the request body: $!";
		print $fh $body;
		close $fh;
		return `cd "$tree/cgi/$dir" && perl "$file" < "$tree/body"`;
	}
	return `cd "$tree/cgi/$dir" && perl "$file" < /dev/null`;
}

sub rejects {
	my ($title, $script, $method, %params) = @_;
	my $name = "$script ".join(' ', %params).": $title";
	my $output = request($script, $method, %params);
	subtest $name => sub {
		like($output, qr/\AStatus: 400 Bad Request\n/, 'status is 400');
		like($output, qr/<title>\Q$title\E<\/title>/, 'title');
	};
}

rejects('Missing file name', 'file.cgi', 'GET');
rejects('Malformed file name', 'file.cgi', 'GET', file => 'bad.csv');
rejects('Malformed file name', 'file.cgi', 'GET', file => 'bad.jpg');
rejects('Malformed file name', 'file.cgi', 'GET', file => 'bad.json');
rejects('Malformed file name', 'file.cgi', 'GET', file => '2026/BAD.json');
rejects('Missing season', 'season-files.cgi', 'GET');
rejects('Malformed season', 'season-scouting.cgi', 'GET', year => '26');
rejects('Malformed event ID', 'event-files.cgi', 'GET', event => 'bad');

rejects('Missing file name', 'revisions.cgi', 'GET');
rejects('Malformed file name', 'revisions.cgi', 'GET', file => '../x.csv');
rejects('Malformed revision', 'revisions.cgi', 'GET', file => '2026casj.pit.csv', revision => '1;ls');
rejects('Missing file name', 'admin/revert.cgi', 'GET');
rejects('Malformed file name', 'admin/revert.cgi', 'GET', file => '2026$(ls).csv');
rejects('Malformed revision', 'admin/revert.cgi', 'GET', file => '2026casj.pit.csv', revision => 'x');

rejects('Malformed season', 'scout/photos.cgi', 'POST', season => '26');
rejects('Malformed team', 'scout/upload.cgi', 'POST', csv => "event,team\n2026casj,abc\n");

rejects('Malformed event ID', 'admin/add-event.cgi', 'POST', event => 'bad');
rejects('POST method required', 'admin/delete-event.cgi', 'GET', event => '2026casj');
rejects('Confirmation must match the event ID', 'admin/delete-event.cgi', 'POST', event => '2026casj');
rejects('Malformed file name', 'admin/edit.cgi', 'POST', file => 'bad');
rejects('Malformed file name', 'admin/edit.cgi', 'POST', file => '2026casj.sites.csv', csv => "event\n2026casj\n");
rejects('Malformed file name', 'admin/edit.cgi', 'POST', file => '2026casj.sites.csv', delete => '1');
rejects('Missing alliances CSV', 'admin/playoffs.cgi', 'POST', event => '2026casj');
rejects('Malformed file name', 'admin/photo-edit.cgi', 'POST', file => 'bad');
rejects('Malformed return', 'admin/stats-config.cgi', 'POST', return => 'bad');
rejects('Malformed type', 'admin/stats-config.cgi', 'POST', season => '2026', type => 'pie');
rejects('POST method required', 'admin/local-config.cgi', 'GET');
rejects('Malformed team', 'admin/local-config.cgi', 'POST', ourTeam => 'abc');
rejects('transferHosts must be an array', 'admin/local-config.cgi', 'POST', transferHosts => '{}');
rejects('Missing json', 'admin/import.cgi', 'POST');
rejects('Malformed first event ID', 'admin/frc-api-event.cgi', 'GET', event => '2026casj', first => 'bad');
rejects('Malformed event ID', 'admin/ftc-api-event.cgi', 'GET', event => '2026casj');
rejects('Malformed year', 'admin/frc-api-season.cgi', 'GET', year => '26');
rejects('Malformed season', 'admin/ftc-api-season.cgi', 'GET', season => '2026');
rejects('Missing sbevent ID', 'admin/statbotics-event.cgi', 'GET', event => '2026casj');

# import.cgi answers with a progress page, so a bad file is reported there instead of with a 400.
subtest 'admin/import.cgi rejects other CSV types' => sub {
	my $output = request('admin/import.cgi', 'POST', json => '{"data/2026casj.sites.csv": "event\\n2026casj\\n"}');
	like($output, qr/<h2>2026casj\.sites\.csv<\/h2>\n<p class="error">Invalid file path<\/p>/, 'reported as invalid');
	ok(!-e "$tree/cgi/data", 'nothing is written');
};

# A body over the limit, 100 MB for an import and 20 MB otherwise, is refused before it is read, so none
# needs to be sent.
foreach my $case (['admin/import.cgi', 100], ['scout/upload.cgi', 20], ['scout/photos.cgi', 20],
		['admin/edit.cgi', 20], ['event-files.cgi', 20]){
	my ($script, $mb) = @{$case};
	my ($dir, $file) = $script =~ /\A(.*?)([^\/]+)\z/;
	local %ENV = (
		PATH => $ENV{PATH},
		REQUEST_METHOD => 'POST',
		CONTENT_LENGTH => $mb * 1024 * 1024 + 1,
		CONTENT_TYPE => 'multipart/form-data; boundary=XyZ',
	);
	my $output = `cd "$tree/cgi/$dir" && perl "$file" < /dev/null`;
	subtest "$script refuses a large upload" => sub {
		like($output, qr/\AStatus: 413 Content Too Large\n/, 'status is 413');
		like($output, qr/<title>Upload too large<\/title>/, 'title');
		like($output, qr/The maximum upload size is $mb MB/, 'help');
	};
}

done_testing;
