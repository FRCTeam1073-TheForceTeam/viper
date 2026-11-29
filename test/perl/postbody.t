#!/usr/bin/perl

# The upload reader of pm/postbody.pm. PostBodyTest.java checks the same bodies against the Java copy.
# Change both together.

use strict;
use warnings;
use FindBin;
use lib "$FindBin::Bin/../../pm";
use Test::More;
use postbody;

# Stands in for webutil: dies with the answer instead of printing it.
package FakeWebutil {
	sub new { return bless {}, shift }
	sub error { my ($self, $title, $help, $status) = @_; die "$status|$title|$help\n" }
	sub badRequest { my ($self, $title, $help) = @_; $self->error($title, $help || '', '400 Bad Request') }
}

our $postbody = postbody->new(FakeWebutil->new);
my $URLENCODED = 'application/x-www-form-urlencoded';
my $MULTIPART = 'multipart/form-data; boundary=XyZ';
# Chunk sizes that split escapes and boundaries in different places.
my @CHUNKS = (1, 2, 3, 5, 7, 13, 65536);

sub read_body {
	my ($type, $body, $length) = @_;
	local $ENV{CONTENT_TYPE} = $type;
	local $ENV{CONTENT_LENGTH} = defined $length ? $length : length $body;
	open(my $fh, '<', \$body) or die "Cannot read the body: $!";
	return $postbody->readParts($fh);
}

# Each part as [name, filename, content type, content].
sub summary {
	my ($parts) = @_;
	return [ map { [ $_->{name}, $_->{filename}, $_->{type}, $postbody->value($_) ] } @{$parts} ];
}

sub fails {
	my ($expected, $name, @args) = @_;
	foreach my $chunk (@CHUNKS){
		local $postbody::CHUNK = $chunk;
		eval { read_body(@args) };
		is($@, "$expected\n", "$name, in chunks of $chunk");
	}
}

sub parses {
	my ($expected, $name, @args) = @_;
	foreach my $chunk (@CHUNKS){
		local $postbody::CHUNK = $chunk;
		is_deeply(summary(read_body(@args)), $expected, "$name, in chunks of $chunk");
	}
}

parses([
	['csv', undef, undef, "event,team\n1 2"],
	['2026/1678', undef, undef, 'data:image'],
	['empty', undef, undef, ''],
	['bare', undef, undef, ''],
	['x', undef, undef, 'a=b'],
	['p', undef, undef, '100%'],
	['q', undef, undef, '%zz%4'],
	['r', undef, undef, '%A'],
], 'urlencoded fields', $URLENCODED,
	'csv=event%2Cteam%0A1+2&2026%2F1678=data%3Aimage&empty=&bare&&x=a=b&p=100%&q=%zz%4&r=%%41&');
parses([['a', undef, undef, "\xc3\xa9"]], 'urlencoded bytes, with a charset in the type',
	"$URLENCODED; charset=UTF-8", 'a=%C3%A9');
parses([], 'an empty urlencoded body', $URLENCODED, '');

my $binary = join('', map { chr } 0..255)."\r\n--Xy\r\n--";
parses([
	['season', undef, undef, '2026'],
	['empty', undef, undef, ''],
	['1678', 'a; name=c.jpg', 'image/jpeg', $binary],
	['json', '', undef, 'x'],
], 'multipart fields and files', $MULTIPART,
	"--XyZ\r\nContent-Disposition: form-data; name=\"season\"\r\n\r\n2026\r\n"
	."--XyZ\r\nContent-Disposition: form-data; name=\"empty\"\r\n\r\n\r\n"
	."--XyZ\r\nContent-Disposition: form-data; name=\"1678\"; filename=\"a; name=c.jpg\"\r\n"
	."Content-Type: image/jpeg\r\n\r\n$binary\r\n"
	."--XyZ\r\nContent-Disposition: form-data; name=\"json\"; filename=\"\"\r\n\r\nx\r\n"
	."--XyZ--\r\n");
parses([['a', undef, undef, '1']], 'a quoted boundary', 'multipart/form-data; boundary="XyZ"',
	"--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--XyZ--\r\n");
parses([], 'a multipart body without parts', $MULTIPART, "--XyZ--\r\n");
parses([['a', undef, undef, '2']], 'a part without a name is skipped', $MULTIPART,
	"--XyZ\r\nContent-Type: text/plain\r\n\r\n1\r\n"
	."--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n2\r\n--XyZ--\r\n");
parses([], 'another content type', 'text/plain', 'a=1');

subtest 'form fields and files' => sub {
	my $parts = read_body($MULTIPART,
		"--XyZ\r\nContent-Disposition: form-data; name=\"a\"; filename=\"f\"\r\n\r\nfile\r\n"
		."--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nfirst\r\n"
		."--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nsecond\r\n--XyZ--\r\n");
	ok($postbody->isFile($parts->[0]), 'a part with a filename is a file');
	ok(!$postbody->isFile($parts->[1]), 'a part without one is a field');
	is($postbody->value($postbody->field($parts, 'a')), 'first', 'field is the first one that is not a file');
	is($postbody->value($parts->[2], 3), 'sec', 'the start of a value');
	is($postbody->field($parts, 'b'), undef, 'a missing field');
	my @paths = map { $_->{file}->filename } @{$parts};
	undef $parts;
	is(scalar(grep { -e $_ } @paths), 0, 'the temporary files are deleted');
};

fails('400 Bad Request|Malformed upload|', 'a body shorter than its length', $URLENCODED, 'a=1', 4);
fails('400 Bad Request|Malformed upload|', 'a long field name', $URLENCODED, ('n' x 1025).'=1');
fails('400 Bad Request|Malformed upload|', 'no boundary', 'multipart/form-data', 'x');
fails('400 Bad Request|Malformed upload|', 'an empty multipart body', $MULTIPART, '');
fails('400 Bad Request|Malformed upload|', 'no closing boundary', $MULTIPART,
	"--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1");
fails('400 Bad Request|Malformed upload|', 'not multipart data', $MULTIPART, 'garbage');
fails('400 Bad Request|Malformed upload|', 'a closing boundary without its end', $MULTIPART,
	"--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--XyZ");

is($postbody::MAX_BYTES, 20 * 1024 * 1024, 'the limit is 20 MB');
is($postbody::MAX_IMPORT_BYTES, 100 * 1024 * 1024, 'the import limit is 100 MB');
ok($postbody::MAX_DISCARD > $postbody::MAX_IMPORT_BYTES, 'a body just over either limit is discarded whole');
{
	local $postbody::MAX_BYTES = 10;
	parses([['a', undef, undef, '12345678']], 'a body at the limit', $URLENCODED, 'a=12345678');
	fails('413 Content Too Large|Upload too large|The maximum upload size is 10 bytes', 'a body over the limit',
		$URLENCODED, 'a=123456789');
}
{
	# A limit given to new replaces the usual one.
	local $postbody = postbody->new(FakeWebutil->new, 1024 * 1024);
	local $postbody::MAX_BYTES = 10;
	parses([['a', undef, undef, '123456789']], 'a body within its own limit', $URLENCODED, 'a=123456789');
	fails('413 Content Too Large|Upload too large|The maximum upload size is 1 MB', 'a body over its own limit',
		$URLENCODED, 'a=1', 1024 * 1024 + 1);
}
{
	local $postbody::MAX_PARTS = 2;
	parses([['a', undef, undef, ''], ['b', undef, undef, '']], 'parts at the limit', $URLENCODED, 'a&b');
	fails('413 Content Too Large|Upload too large|An upload may have at most 2 parts', 'too many parts',
		$URLENCODED, 'a&b&c');
}

# A refused body is read to its end, up to a limit, so that the web server can pass on the answer.
sub left_unread {
	my ($body) = @_;
	local $ENV{CONTENT_TYPE} = $URLENCODED;
	local $ENV{CONTENT_LENGTH} = length $body;
	open(my $fh, '<', \$body) or die "Cannot read the body: $!";
	eval { $postbody->readParts($fh) };
	return length($body) - tell($fh);
}
{
	local $postbody::MAX_BYTES = 10;
	local $postbody::CHUNK = 3;
	is(left_unread('a' x 100), 0, 'a body over the limit is discarded');
	local $postbody::MAX_DISCARD = 40;
	is(left_unread('a' x 100), 60, 'only so much is discarded');
}
{
	local $postbody::MAX_PARTS = 1;
	local $postbody::CHUNK = 3;
	is(left_unread('a&b&'.('c' x 100)), 0, 'the rest of a body with too many parts is discarded');
}

done_testing;
