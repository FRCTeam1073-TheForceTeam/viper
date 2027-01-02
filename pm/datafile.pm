#!/usr/bin/perl

# Exclusive access to the files in www/data. Every CGI script that changes a data file must hold its lock
# from before it reads the old contents until after it writes the new ones:
#
#   my $lock = datafile->lock($file);
#   ... read $file ...
#   $lock->write($contents, ':encoding(UTF-8)');
#   $lock->unlock();
#
# The lock file is deleted while the lock is still held. A script that was waiting then holds a lock on
# a deleted file, which excludes nobody, so lock() checks for that and starts over. Deleting the lock
# file after releasing it, or without that check, lets two scripts write at once.
#
# On Windows the lock file is not deleted, so there is nothing to check. Windows can't delete a file that
# is open, and before Perl 5.34 (XAMPP 8.2.12 has 5.32) stat of a handle and of a name never agree there.

package datafile;

use strict;
use warnings;
use Cwd;
use Fcntl qw(:flock);
use IO::Handle;

sub lock {
	my ($class, $file) = @_;
	my $lockFile = "$file.lock";
	while (1){
		open(my $handle, '>', $lockFile) or die "Cannot open $lockFile: $!\n";
		flock($handle, LOCK_EX) or die "Cannot lock $lockFile: $!\n";
		return bless {file => $file, lockFile => $lockFile, handle => $handle}, $class if (isCurrent($handle, $lockFile));
		close $handle;
	}
}

# Whether the open lock file is still the one that has the name.
sub isCurrent {
	my ($handle, $lockFile) = @_;
	return 1 if ($^O eq 'MSWin32');
	my @held = stat($handle);
	my @named = stat($lockFile);
	return @held && @named && $held[0] == $named[0] && $held[1] == $named[1];
}

# Replaces the contents in one step, so that a reader gets either the old file or the new one, and a full
# disk leaves the old one in place. The layer is a PerlIO layer such as ':raw' or ':encoding(UTF-8)'.
sub write {
	my ($self, $contents, $layer) = @_;
	my $file = -l $self->{file} ? Cwd::realpath($self->{file}) : $self->{file};
	# The leading dot keeps an unfinished file out of the event's file list.
	my $temp = $file =~ s/([^\/]+)\z/.~$1.$$/r;
	eval {
		open(my $handle, '>'.($layer||''), $temp) or die "Cannot open $temp: $!\n";
		chmod((stat($file))[2] & 07777, $temp) if (-e $file);
		print {$handle} $contents or die "Cannot write $temp: $!\n";
		$handle->flush() or die "Cannot write $temp: $!\n";
		# Not available on Windows
		eval { $handle->sync() };
		close($handle) or die "Cannot write $temp: $!\n";
		# Windows refuses while another script is reading the file, so keep trying for up to 5 seconds.
		my $tries = 50;
		until (rename($temp, $file)){
			die "Cannot replace $file: $!\n" if ($^O ne 'MSWin32' || !--$tries);
			select(undef, undef, undef, 0.1);
		}
		1;
	} or do {
		my $error = $@;
		unlink($temp);
		die $error;
	};
}

sub unlock {
	my ($self) = @_;
	unlink($self->{lockFile}) if ($^O ne 'MSWin32');
	close $self->{handle};
}

# Deletes a lock file left behind by a script that was stopped, unless the lock is in use.
sub deleteStaleLock {
	my ($class, $lockFile) = @_;
	open(my $handle, '>>', $lockFile) or return 0;
	return 0 if (!flock($handle, LOCK_EX | LOCK_NB) || !isCurrent($handle, $lockFile));
	# Windows can only delete it once closed, and refuses while any other script has it open.
	close $handle if ($^O eq 'MSWin32');
	return unlink($lockFile);
}

1;
