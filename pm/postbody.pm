#!/usr/bin/perl

# Request bodies, with an upload size limit. readParts streams a POST body to disk in chunks, one
# temporary file for each part, so an upload is never held in memory as a whole. Scripts that read
# parameters with CGI.pm use cgi, which applies the same size limit.
#
# java/.../PostBody.java is the Java copy: the limits, titles and help text must stay identical in
# both, and both test suites should change together.

package postbody;

use strict;
use warnings;
use CGI;
use File::Temp;
use lib '.';
use webutil;

# The largest request body, 20 MB, and the larger one for import.cgi, 100 MB, as an event export with
# photos needs. script/www-htaccess gives Apache the same limits.
our $MAX_BYTES = 20 * 1024 * 1024;
our $MAX_IMPORT_BYTES = 100 * 1024 * 1024;
# The most parts of one upload.
our $MAX_PARTS = 1000;
# The longest name of a urlencoded field, before decoding.
our $MAX_NAME = 1024;
# How much of the body is read at a time.
our $CHUNK = 65536;
# The most of a refused body that is read and discarded. More than the largest limit.
our $MAX_DISCARD = 200 * 1024 * 1024;

# The largest body is $MAX_BYTES unless another limit is given. Tests may pass their own object in place
# of webutil. Its error and badRequest methods must not return.
sub new {
	my ($class, $webutil, $maxBytes) = @_;
	my $self = {webutil => $webutil || webutil->new, maxBytes => $maxBytes};
	bless $self, $class;
	return $self;
}

sub maxBytes {
	my ($self) = @_;
	return $self->{maxBytes} || $MAX_BYTES;
}

# Reads and discards what is left of a refused body. A web server that is still sending the body when the
# script ends reports its own error instead of the script's answer.
sub discard {
	my ($self) = @_;
	my $input = $self->{input} || \*STDIN;
	my $remaining = contentLength() - ($self->{read} || 0);
	$remaining = $MAX_DISCARD if ($remaining > $MAX_DISCARD);
	while ($remaining > 0){
		my $got = read($input, my $chunk, $remaining < $CHUNK ? $remaining : $CHUNK);
		last if (!$got);
		$remaining -= $got;
		$self->{read} += $got;
	}
}

# A number of bytes as text, in MB when it is a whole number of them.
sub sizeText {
	my ($bytes) = @_;
	my $mb = 1024 * 1024;
	return $bytes % $mb ? "$bytes bytes" : ($bytes / $mb)." MB";
}

sub tooLarge {
	my ($self, $help) = @_;
	$self->discard();
	$help ||= "The maximum upload size is ".sizeText($self->maxBytes());
	$self->{webutil}->error("Upload too large", $help, "413 Content Too Large");
}

sub malformed {
	my ($self) = @_;
	$self->discard();
	$self->{webutil}->badRequest("Malformed upload");
}

sub contentLength {
	return ($ENV{'CONTENT_LENGTH'} || '') =~ /\A([0-9]+)\z/ ? $1 : 0;
}

sub checkSize {
	my ($self) = @_;
	$self->tooLarge() if (contentLength() > $self->maxBytes());
}

# A CGI.pm request object, once the body is known to be small enough for it to read.
sub cgi {
	my ($self) = @_;
	$self->checkSize();
	return CGI->new;
}

# Reads a multipart/form-data or urlencoded body from standard input (or the given handle), and
# returns its parts in order, each {name, filename, type, file}. The filename and content type are
# undef when not sent. The file is a File::Temp, deleted once the part is no longer used. A body of
# any other content type has no parts.
sub readParts {
	my ($self, $input) = @_;
	$input ||= \*STDIN;
	binmode $input;
	$self->{input} = $input;
	$self->{read} = 0;
	$self->checkSize();
	# A script ended by a signal skips cleanup. Exit instead when the web server stops it, or when the
	# client leaves while output is being written, so that the temporary files are still deleted.
	$SIG{PIPE} = $SIG{TERM} = sub { exit 1 };
	my $type = $ENV{'CONTENT_TYPE'} || '';
	my $parts = [];
	if ($type =~ /\Amultipart\/form-data\s*(?:;|\z)/i){
		$self->readMultipart($input, $type, $parts);
	} elsif ($type =~ /\Aapplication\/x-www-form-urlencoded\s*(?:;|\z)/i){
		$self->readUrlencoded($input, $parts);
	}
	return $parts;
}

# Whether a part is an uploaded file, rather than a form field.
sub isFile {
	my ($self, $part) = @_;
	return defined $part->{filename} && $part->{filename} ne '';
}

# The first form field with a name, or undef.
sub field {
	my ($self, $parts, $name) = @_;
	my ($part) = grep { $_->{name} eq $name && !$self->isFile($_) } @{$parts};
	return $part;
}

# A part's content as bytes, or only its first bytes when a length is given.
sub value {
	my ($self, $part, $length) = @_;
	my $path = $part->{file}->filename;
	open(my $fh, '<:raw', $path) or die "Cannot open $path: $!";
	local $/ = defined $length ? \$length : undef;
	my $value = <$fh>;
	close $fh;
	return defined $value ? $value : '';
}

# Calls the consumer with each chunk of the body, which is never longer than the content length.
sub readChunks {
	my ($self, $input, $consume) = @_;
	my $remaining = contentLength();
	while ($remaining > 0){
		my $got = read($input, my $chunk, $remaining < $CHUNK ? $remaining : $CHUNK);
		# The body ended before its content length.
		$self->malformed() if (!$got);
		$remaining -= $got;
		$self->{read} += $got;
		$consume->($chunk);
	}
}

# Adds a part and returns the handle to write its content to, which the caller closes.
sub addPart {
	my ($self, $parts, $name, $filename, $type) = @_;
	$self->tooLarge("An upload may have at most $MAX_PARTS parts") if (@{$parts} >= $MAX_PARTS);
	my $file = File::Temp->new(TEMPLATE => 'viperpostXXXXXXXX', TMPDIR => 1);
	binmode $file;
	push(@{$parts}, {name => $name, filename => $filename, type => $type, file => $file});
	return $file;
}

sub writePart {
	my ($file, $content) = @_;
	print {$file} $content or die "Cannot write an upload to disk: $!";
}

sub closePart {
	my ($file) = @_;
	close($file) or die "Cannot write an upload to disk: $!";
}

sub readMultipart {
	my ($self, $input, $type, $parts) = @_;
	# Loaded only here, so that scripts which take no uploads run without it.
	require HTTP::MultiPartParser;
	my ($quoted, $plain) = $type =~ /;\s*boundary=(?:"([^"]*)"|([^;\s]*))/i;
	my $boundary = defined $quoted ? $quoted : $plain;
	my $file; # the current part's, or undef for a part without a name, which is skipped
	my $parser = eval {
		HTTP::MultiPartParser->new(
			boundary => $boundary,
			on_header => sub {
				my ($lines) = @_;
				my ($disposition, $contentType);
				foreach my $line (@{$lines}){
					$disposition = $1 if ($line =~ /\AContent-Disposition\s*:\s*(.*)\z/i);
					$contentType = $1 if ($line =~ /\AContent-Type\s*:\s*(.*?)\s*\z/i);
				}
				my %param;
				# Quoted values are matched as a whole, so their contents are not read as parameters.
				while (($disposition || '') =~ /;\s*([^\s=;"]+)\s*=\s*(?:"((?:\\"|[^"])*)"|([^;]*))/g){
					$param{lc $1} = defined $2 ? $2 : $3;
				}
				$file = defined $param{name}
					? $self->addPart($parts, $param{name}, $param{filename}, $contentType) : undef;
			},
			on_body => sub {
				my ($chunk, $final) = @_;
				return if (!$file);
				writePart($file, $chunk);
				closePart($file) if ($final);
			},
			on_error => sub { $self->malformed() },
		);
	};
	# The boundary is missing or has characters that are not allowed.
	$self->malformed() if (!$parser);
	$self->readChunks($input, sub { $parser->parse($_[0]) });
	# Fails unless the closing boundary was read.
	$parser->finish();
}

# Percent escapes and + decoded.
sub urlDecode {
	my ($text) = @_;
	$text =~ tr/+/ /;
	$text =~ s/%([0-9A-Fa-f]{2})/chr(hex($1))/ge;
	return $text;
}

sub readUrlencoded {
	my ($self, $input, $parts) = @_;
	my $name = '';    # the current field's name, as sent
	my $file;         # set once the current field's = is read
	my $pending = ''; # the start of a percent escape that a chunk boundary split
	my $startValue = sub {
		$self->malformed() if (length $name > $MAX_NAME);
		$file = $self->addPart($parts, urlDecode($name));
	};
	my $endField = sub {
		$startValue->() if (!$file && $name ne '');
		if ($file){
			writePart($file, urlDecode($pending));
			closePart($file);
		}
		$name = '';
		$pending = '';
		undef $file;
	};
	$self->readChunks($input, sub {
		my ($chunk) = @_;
		my $first = 1;
		foreach my $field (split(/&/, $chunk, -1)){
			$endField->() if (!$first);
			$first = 0;
			if (!$file){
				my $equals = index($field, '=');
				if ($equals < 0){
					$name .= $field;
					$self->malformed() if (length $name > $MAX_NAME);
					next;
				}
				$name .= substr($field, 0, $equals);
				$field = substr($field, $equals + 1);
				$startValue->();
			}
			my $text = $pending.$field;
			$pending = $text =~ s/(%[0-9A-Fa-f]?)\z// ? $1 : '';
			writePart($file, urlDecode($text));
		}
	});
	$endField->();
}

1;
