#!/usr/bin/perl -w

# Reverts file

use strict;
use warnings;
use CGI;
use lib '../../pm';
use datafile;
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

my $lock = eval { datafile->lock($file) } or $webutil->error("Cannot lock $file", $@);
my $content = `src cat "$revision" "$file"`;
$webutil->error("Could not get revision content") if ( ! $content);
eval { $lock->write($content); 1 } or $webutil->error("Cannot save $file", $@);
$webutil->commitDataFile("../data/$file", "revert to revision $revision");
$lock->unlock();
$webutil->redirect("/revisions.html#file=$file");
