#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use File::Slurp;
use File::Temp;
use lib '../../pm';
use datafile;
use webutil;
use validate;
use db;
use dbimport;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $cgi = postbody->new->cgi();
my $db = db->new;
my $dbimport = dbimport->new;

my $file = $cgi->param('file');
my $rotateClockwise = $cgi->param('rotate-clockwise');
my $rotateCounterClockwise = $cgi->param('rotate-counter-clockwise');
my $delete = $cgi->param('delete');
my ($year, $team, $view) = $validate->validatePhotoFileName($file);
$view = "" if (!$view);
my $filePath = "../data/${file}";
my $tempFile;
my $dbh = $db->dbConnection();

if ($delete){
	if ($dbh){
		$dbh->prepare("DELETE FROM `images` WHERE `site`=? AND `year`=? AND `team`=? and `view`=?")->execute($db->getSite(), $year, $team, $view);
		$db->commit();
	} else {
		eval {
			my $lock = datafile->lock($filePath);
			unlink $filePath;
			$lock->unlock();
			1;
		} or $webutil->error("Cannot delete $file", $@);
	}
	$webutil->redirect("/photo-edit.html?");
} else {
	if ($dbh){
		# Keep the File::Temp object: once it is destroyed it deletes the file, and the file must
		# outlive this statement to be rewritten, rotated and imported.
		$tempFile = File::Temp->new(TEMPLATE => 'viperXXXXXXX', SUFFIX => '.jpg', TMPDIR => 1);
		$filePath = $tempFile->filename;
		my $sth = $dbh->prepare("SELECT `image` FROM `images` WHERE `site`=? AND `year`=? AND `team`=? AND `view`=?");
		$sth->execute($db->getSite(), $year, $team, $view);
		my $data = $sth->fetchall_arrayref();
		$webutil->notfound() if (!scalar(@$data));
		open my $fh, '>:raw', $filePath or die;
		print $fh $data->[0]->[0];
		close $fh;
	}

	# In the database case this is a private temporary file.
	my $lock;
	if (!$dbh){
		$lock = eval { datafile->lock($filePath) } or $webutil->error("Cannot rotate $file", $@);
	}

	if ($rotateClockwise){
		`jpegtran -rotate 90 -trim -outfile "$filePath" "$filePath"`;
	}

	if ($rotateCounterClockwise){
		`jpegtran -rotate 270 -trim -outfile "$filePath" "$filePath"`;
	}

	$lock->unlock() if ($lock);

	if ($dbh){
		$dbimport->importImageFile($file, scalar(read_file($filePath, {binmode=>':raw'})));
	}
	$webutil->redirect("/photo-edit.html#$file");
}
