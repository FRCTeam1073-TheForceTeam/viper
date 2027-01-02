#!/usr/bin/perl -w

# Displays a list of files associated with a particular event

use strict;
use warnings;
use File::Slurp;
use CGI;
use Data::Dumper;
use lib '../pm';
use webutil;
use validate;
use db;
use postbody;

my $cgi = postbody->new->cgi();
my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $db = db->new;

my $season = $cgi->param('season');

$validate->validateSeason($season);

# print web page beginning
print "Content-type: text/csv; charset=UTF-8\n\n";

# list all of the event files
foreach my $name (glob("$season/*.*")){
	print "/$name\n" if $name !~ /\.lock$/;
}
