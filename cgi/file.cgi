#!/usr/bin/perl -w

use strict;
use warnings;
use File::Slurp;
use Data::Dumper;
use CGI qw(-utf8);;
use lib '../pm';
use webutil;
use validate;
use db;
use postbody;


my $cgi = postbody->new->cgi();
my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $db = db->new();

my $file = $cgi->param('file');
$validate->validateFileName($file);
if ($file =~ /local\.js$/){
	&localJs();
} elsif ($file =~ /local\.css$/){
	&localCss($file);
} elsif ($file =~ /(local|background|local\.background)\.png$/){
	&backgroundPng();
} elsif ($file =~ /logo\.png$/){
	&logoPng();
} elsif ($file =~ /\.csv$/){
	&csv($file);
} elsif ($file =~ /\.json$/){
	if ($file =~ /^20[0-9]{2}(-[0-9]{2})?\//){
		&siteConfJson($file);
	} else {
		&apiJson($file);
	}
} elsif ($file =~ /\.jpg$/){
	&image($file);
} else {
	$webutil->notfound();
}

sub localJs(){
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `local_js` FROM `sites` WHERE `site`=?");
	$sth->execute($db->getSite());
	my $data = $sth->fetchall_arrayref();

	binmode(STDOUT, ":utf8");
	print "Content-type: text/javascript; charset=UTF-8\n\n";
	print $data->[0]->[0] if scalar(@$data);
}

sub localCss(){
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `local_css` FROM `sites` WHERE `site`=?");
	$sth->execute($db->getSite());
	my $data = $sth->fetchall_arrayref();

	binmode(STDOUT, ":utf8");
	print "Content-type: text/css; charset=UTF-8\n\n";
	print $data->[0]->[0] if scalar(@$data);
}


sub backgroundPng(){
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `background_image` FROM `sites` WHERE `site`=?");
	$sth->execute($db->getSite());
	my $data = $sth->fetchall_arrayref();
	if (scalar(@$data) and $data->[0]->[0]){
		$data = $data->[0]->[0];
	} else {
		$data = read_file('background.png', {binmode=>':raw'})
	}
	binmode(STDOUT, ":raw");
	print "Content-type: image/png\n\n";
	print $data;
}

sub logoPng(){
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `logo_image` FROM `sites` WHERE `site`=?");
	$sth->execute($db->getSite());
	my $data = $sth->fetchall_arrayref();
	if (scalar(@$data) and $data->[0]->[0]){
		$data = $data->[0]->[0];
	} else {
		$data = read_file('logo.png', {binmode=>':raw'})
	}

	binmode(STDOUT, ":raw");
	print "Content-type: image/png\n\n";
	print $data;
}

sub siteConfJson(){
	my ($file) = @_;
	my ($season, $type) = $validate->validateSiteConfFileName($file);
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `conf` FROM `siteconf` WHERE `site`=? AND `season`=? AND `type`=?");
	$sth->execute($db->getSite(), $season, $type);
	my $data = $sth->fetchall_arrayref();
	$webutil->notfound() if (!scalar(@$data));

	binmode(STDOUT, ":utf8");
	print "Content-type: text/json; charset=UTF-8\n\n";
	print $data->[0]->[0];
}

sub apiJson(){
	my ($file) = @_;
	my ($event, $name) = $validate->validateApiFileName($file);
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `json` FROM `apijson` WHERE `site`='' AND `event`=? AND `file`=?");
	$sth->execute($event, $name);
	my $data = $sth->fetchall_arrayref();
	$webutil->notfound() if (!scalar(@$data));

	binmode(STDOUT, ":utf8");
	print "Content-type: text/json; charset=UTF-8\nContent-Disposition: attachment\n\n";
	print $data->[0]->[0];
}

sub image(){
	my ($file) = @_;
	my ($year, $team, $view) = $validate->validatePhotoFileName($file);
	$view = $view||"";
	my $dbh = $db->dbConnection();
	my $sth = $dbh->prepare("SELECT `image` FROM `images` WHERE `site`=? AND `year`=? AND `team`=? AND `view`=?");
	$sth->execute($db->getSite(), $year, $team, $view);
	my $data = $sth->fetchall_arrayref();
	$webutil->notfound() if (!scalar(@$data));

	binmode(STDOUT, ":raw");
	print "Content-type: image/jpeg\n\n";
	print $data->[0]->[0];
}

sub csv(){
	my ($file) = @_;
	my ($season, $event, $table) = $validate->validateDataCsvFileName($file);
	my $tableSeason = $season;
	$tableSeason =~ s/-/_/g;
	my $combined = (($event eq 'combined') and ($table eq 'scouting'));
	$table = "$tableSeason$table" if ($table =~ /^scouting|pit|subjective$/);
	$event = "$season$event";

	my $dbh = $db->dbConnection();
	my $sth;
	if ($combined){
		$sth = $dbh->prepare("SELECT * FROM `$table` WHERE `site`=? AND `event` LIKE '$season%'");
	} else {
		$sth = $dbh->prepare("SELECT * FROM `$table` WHERE `site`=? AND `event`='$event'");
	}
	$sth->execute($db->getSite());
	$webutil->notfound() unless $db->printCsv($sth);
}
