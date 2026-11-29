#!/usr/bin/perl

# Runs admin/import.cgi without a database, so it writes files. The scripts run from a temporary copy of
# cgi/ and pm/, so no data is touched.

use strict;
use warnings;
use FindBin;
use File::Temp qw(tempdir);
use Test::More;

my $root = "$FindBin::Bin/../..";
my $tree = tempdir(CLEANUP => 1);
system('cp', '-r', "$root/cgi", "$root/pm", $tree) == 0 or die "Cannot copy scripts to $tree";
open(my $conf, '>', "$tree/local.conf") or die "Cannot write local.conf: $!";
close $conf;

# Posts the JSON the way a web server does, and returns the progress page.
sub import_json {
	my ($json) = @_;
	my $body = $json;
	$body =~ s/([^a-zA-Z0-9_.\-])/sprintf("%%%02X", ord($1))/ge;
	$body = "json=$body";
	open(my $fh, '>', "$tree/body") or die "Cannot write the request body: $!";
	print $fh $body;
	close $fh;
	local %ENV = (
		PATH => $ENV{PATH},
		REQUEST_METHOD => 'POST',
		CONTENT_LENGTH => length $body,
		CONTENT_TYPE => 'application/x-www-form-urlencoded',
	);
	return `cd "$tree/cgi/admin" && perl import.cgi < "$tree/body"`;
}

# The season folder photo comes last, as in an export, and must not replace the event name.
my $output = import_json('{"data/2026-27usca.epa.json": "{}", "/data/2026-27/1678.jpg": "data:image/jpeg;base64,SlBFRw=="}');
like($output, qr/2 file\(s\) processed\. No errors\. Event: 2026-27usca</, 'both files are imported for the event');
like($output, qr/window\.location\.href = '\/event\.html#2026-27usca'/, 'redirects to the event');
my $photo = "$tree/cgi/data/2026-27/1678.jpg";
ok(-e $photo, 'the photo is written to the season folder');
is(-s $photo, 4, 'the photo is decoded');

done_testing;
