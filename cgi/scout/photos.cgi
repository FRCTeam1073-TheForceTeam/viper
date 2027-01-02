#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use Data::Dumper;
use File::Temp;
use File::Slurp;
use lib '../../pm';
use datafile;
use webutil;
use validate;
use db;
use dbimport;
use postbody;

my $cgi = postbody->new->cgi();
my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $db = db->new;
my $dbimport = dbimport->new;

my $season = $cgi->param("season");
$validate->validateSeason($season);

my $dbh = $db->dbConnection();
my $dir = "../data/$season/";

if (!$dbh and ! -e $dir){
	mkdir $dir;
}

my $teams = [];

for my $team ($cgi->param){
	if ($validate->isTeam($team)){
		my $success = 0;
		for my $suffix ("", "-top"){
			my $param = "$team$suffix";
			my $upload_fh = $cgi->upload($param);
			my $info = $cgi->uploadInfo($upload_fh);
			if ($info){
				$validate->validateImageType($info->{'Content-Type'});
				my $teamPicFile = "../data/$season/$param.jpg";
				# Keep the File::Temp object: once it is destroyed it deletes the file it names.
				my $teamPicTemp;
				if ($dbh){
					$teamPicTemp = File::Temp->new(TEMPLATE => 'viperXXXXXXX', SUFFIX => '.jpg', TMPDIR => 1, OPEN => 0);
					$teamPicFile = $teamPicTemp->filename;
				}
				my $upload_file = $cgi->tmpFileName(scalar $cgi->param($param));
				# In the database case this is a private temporary file.
				my $lock;
				if (!$dbh){
					$lock = eval { datafile->lock($teamPicFile) } or $webutil->error("Cannot save $teamPicFile", $@);
				}
				`convert "$upload_file" -auto-orient -resize 1000x1000 "$teamPicFile"`;
				$lock->unlock() if ($lock);
				if ($dbh){
					$dbimport->importImageFile("$season/$param.jpg", scalar(read_file($teamPicFile, {binmode=>':raw'})));
				}
				$success = 1;
			}
		}
		push(@$teams, $team) if ($success);
	}
}

$webutil->redirect("/bot-photos.html#season=$season&teams=".join(",",@$teams));
