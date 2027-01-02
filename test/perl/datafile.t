#!/usr/bin/perl

# Tests the locking of pm/datafile.pm with several processes that change one file.

use strict;
use warnings;
use FindBin;
use lib "$FindBin::Bin/../../pm";
use File::Temp qw(tempdir);
use Test::More;
use datafile;

# Windows emulates fork with threads, so the children can't exit, and it can't delete an open lock file.
plan skip_all => 'needs Unix processes and file deletion' if ($^O eq 'MSWin32');

my $dir = tempdir(CLEANUP => 1);
my $file = "$dir/2027test.scouting.csv";
my ($processes, $times) = (6, 200);

sub contents {
	open(my $fh, '<', $file) or return '';
	local $/;
	return scalar(<$fh>) // '';
}

my @children;
for my $process (1..$processes){
	my $pid = fork();
	die "Cannot fork: $!" if (!defined $pid);
	if (!$pid){
		for my $time (1..$times){
			my $lock = datafile->lock($file);
			$lock->write(contents()."$process,$time\n");
			$lock->unlock();
		}
		require POSIX;
		POSIX::_exit(0);
	}
	push(@children, $pid);
}
waitpid($_, 0) for @children;

my %seen = map { $_ => 1 } split(/\n/, contents());
is(scalar(keys %seen), $processes * $times, 'no line is lost');
is_deeply([glob("$dir/* $dir/.~*")], [$file], 'no lock or temporary file is left');

chmod(0640, $file);
my $lock = datafile->lock($file);
ok(!datafile->deleteStaleLock("$file.lock"), 'a lock in use is not stale');
$lock->write("caf\x{e9}\n", ':encoding(UTF-8)');
$lock->unlock();
is(contents(), "caf\xc3\xa9\n", 'the layer is applied');
is((stat($file))[2] & 07777, 0640, 'permissions are kept');

open(my $left, '>', "$file.lock") or die $!;
close $left;
ok(datafile->deleteStaleLock("$file.lock"), 'a lock left behind is stale');

$lock = datafile->lock("$dir/missing/2027test.pit.csv") if (mkdir "$dir/missing");
rmdir "$dir/missing" if (unlink "$dir/missing/2027test.pit.csv.lock");
ok(!eval { $lock->write("x"); 1 }, 'a failed write dies');

done_testing();
