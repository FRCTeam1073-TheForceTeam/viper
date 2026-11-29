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

# Posts a body the way a web server does, and returns the progress page.
sub post {
	my ($type, $body) = @_;
	open(my $fh, '>:raw', "$tree/body") or die "Cannot write the request body: $!";
	print $fh $body;
	close $fh;
	local %ENV = (
		PATH => $ENV{PATH},
		REQUEST_METHOD => 'POST',
		CONTENT_LENGTH => length $body,
		CONTENT_TYPE => $type,
	);
	return `cd "$tree/cgi/admin" && perl import.cgi < "$tree/body"`;
}

# Posts the JSON as a urlencoded field.
sub import_json {
	my ($json) = @_;
	my $body = $json;
	$body =~ s/([^a-zA-Z0-9_.\-])/sprintf("%%%02X", ord($1))/ge;
	return post('application/x-www-form-urlencoded', "json=$body");
}

# Posts the JSON as a multipart part: a file when a file name is given, otherwise a form field.
sub import_multipart {
	my ($json, $filename) = @_;
	my $disposition = 'form-data; name="json"'.(defined $filename ? "; filename=\"$filename\"" : '');
	return post('multipart/form-data; boundary=XyZ',
		"--XyZ\r\nContent-Disposition: $disposition\r\n\r\n$json\r\n--XyZ--\r\n");
}

sub contents {
	my ($path) = @_;
	open(my $fh, '<:raw', $path) or return undef;
	local $/;
	return <$fh>;
}

# The season folder photo comes last, as in an export, and must not replace the event name.
my $output = import_json('{"data/2026-27usca.epa.json": "{}", "/data/2026-27/1678.jpg": "data:image/jpeg;base64,SlBFRw=="}');
like($output, qr/2 file\(s\) processed\. No errors\. Event: 2026-27usca</, 'both files are imported for the event');
like($output, qr/window\.location\.href = '\/event\.html#2026-27usca'/, 'redirects to the event');
my $photo = "$tree/cgi/data/2026-27/1678.jpg";
ok(-e $photo, 'the photo is written to the season folder');
is(-s $photo, 4, 'the photo is decoded');

# A value much longer than the 8192-character chunks, which starts with characters that are skipped
# between values and has escaped quotes throughout.
my $long = '{ \\"a\\": '.('\\"b\\" ' x 5000).'}';
my $stored = '{ "a": '.('"b" ' x 5000).'}';
foreach my $case (['a file upload', sub { import_multipart($_[0], 'export.json') }],
		['a multipart field', sub { import_multipart($_[0]) }],
		['a urlencoded field', \&import_json]){
	my ($name, $import) = @{$case};
	unlink("$tree/cgi/data/2026casj.long.json");
	$output = $import->("{\"data/2026casj.long.json\": \"$long\", \"data/2026casj.after.json\": \"{}\"}");
	like($output, qr/2 file\(s\) processed\. No errors\. Event: 2026casj</, "$name is imported");
	ok((contents("$tree/cgi/data/2026casj.long.json")||'') eq $stored, "$name: a long value arrives intact");
}

$output = import_multipart('{'.('x' x 100000));
like($output, qr/<p class="error">Invalid import data<\/p>/, 'data without a key stops the import');

# A file over 2 MB is skipped, and the files around it are imported. Its escaped quotes and backslashes,
# split by chunks, must not be taken for its end.
my $limit = 2 * 1024 * 1024;
my $oversized = '\\"\\\\' x ($limit / 4 + 5000);
unlink glob("$tree/cgi/data/2026casj.*.json");
$output = import_multipart('{"data/2026casj.big.json": "'.$oversized.'", "data/2026casj.max.json": "'
	.('m' x $limit).'", "data/2026casj.over.json": "'.('o' x ($limit + 1)).'", "data/2026casj.after.json": "{}"}', 'big.json');
like($output, qr/<h2>2026casj\.big\.json<\/h2>\n<p class="error">File is larger than 2 MB<\/p>/, 'a large file is reported');
like($output, qr/<h2>2026casj\.over\.json<\/h2>\n<p class="error">File is larger than 2 MB<\/p>/, 'a file one over the limit');
like($output, qr/4 file\(s\) processed\. 2 error\(s\)\. Event: 2026casj</, 'each file is counted once');
ok(!-e "$tree/cgi/data/2026casj.big.json" && !-e "$tree/cgi/data/2026casj.over.json", 'large files are not stored');
is(-s "$tree/cgi/data/2026casj.max.json", $limit, 'a file at the limit is stored');
is(contents("$tree/cgi/data/2026casj.after.json"), '{}', 'the file after them is stored');

$output = import_multipart('{"data/2026casj.cut.json": "'.('c' x ($limit + 20000)));
like($output, qr/File is larger than 2 MB.*1 file\(s\) processed\. 1 error\(s\)/s, 'a large file that is cut off is reported');

like(import_multipart('', 'empty.json'), qr/No files imported have an event name/, 'an empty file imports nothing');
like(import_multipart(''), qr/\AStatus: 400 Bad Request\n.*Missing json/s, 'an empty field is a missing json');

# A client that leaves during the progress page ends the script, which must still delete the upload.
SKIP: {
	skip 'needs SIGPIPE', 1 if ($^O eq 'MSWin32');
	my $temp = tempdir(CLEANUP => 1);
	local $ENV{TMPDIR} = $temp;
	local $SIG{PIPE} = 'DEFAULT';
	my $json = '{'.join(', ', map { "\"data/2026casj.$_.json\": \"{}\"" } 1..2000).'}';
	open(my $body, '>:raw', "$tree/body") or die "Cannot write the request body: $!";
	print $body "json=$json";
	close $body;
	local @ENV{qw(REQUEST_METHOD CONTENT_LENGTH CONTENT_TYPE)} =
		('POST', length "json=$json", 'application/x-www-form-urlencoded');
	system(qq{cd "$tree/cgi/admin" && perl import.cgi < "$tree/body" 2>/dev/null | head -c 100 > /dev/null});
	is(scalar(() = glob("$temp/*")), 0, 'no temporary files are left when the client leaves');
}

done_testing;
