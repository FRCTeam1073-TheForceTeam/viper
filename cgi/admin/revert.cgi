#!/usr/bin/perl -w

# Reverts file

use strict;
use warnings;
use CGI;
use Fcntl qw(:flock SEEK_END);
use lib '../../pm';
use webutil;
use validate;
use postbody;

my $cgi = postbody->new->cgi();
my $webutil = webutil->new;
my $validate = validate->new($webutil);

my $file = $cgi->param('file');
my $revision = $cgi->param('revision');

$validate->validateHistoryFileName($file);
$validate->validateRevision($revision);
chdir "../data";
$webutil->error("File does not exist") if ( ! -e $file);

my $lockFile = "$file.lock";
open(my $lock, '>', $lockFile) or $webutil->error("Cannot open $lockFile", "$!\n");
flock($lock, LOCK_EX) or $webutil->error("Cannot lock $lockFile", "$!\n");
my $content = `src cat "$revision" "$file"`;
$webutil->error("Could not get revision content") if ( ! $content);
$webutil->error("Error opening $file for writing", "$!") if (!open my $fh, ">", $file);
print $fh $content;
close $fh;
$webutil->commitDataFile("../data/$file", "revert to revision $revision");
close $lock;
unlink($lockFile);
$webutil->redirect("/revisions.html#file=$file");
