#!/usr/bin/perl -w

use strict;
use warnings;
use CGI;
use File::Slurp;
use lib '../../pm';
use webutil;
use validate;
use db;
use postbody;

my $webutil = webutil->new;
my $validate = validate->new($webutil);
my $cgi = postbody->new->cgi();
my $db = db->new();
my $localJsPath = '../../www/local.js';

$validate->validatePost(scalar $cgi->request_method);

# Parse form parameters into config object
my $config = {
	ourTeam => scalar $cgi->param('ourTeam'),
	showScoutingComments => $cgi->param('showScoutingComments') ? 1 : 0,
	showReviewRequest => $cgi->param('showReviewRequest') ? 1 : 0,
	analyticsOptOut => $cgi->param('analyticsOptOut') ? 1 : 0,
	transferHosts => [],
};

# Validate configuration
$validate->validateOurTeam($config->{ourTeam});
# transferHosts is a JSON array from a textarea
$config->{transferHosts} = $validate->validateTransferHosts(scalar $cgi->param('transferHosts'));

# Read current JS, update with new config, save back
my $dbh = $db->dbConnection();
if ($dbh) {
	# Load from database
	my $sth = $dbh->prepare("SELECT `local_js` FROM `sites` WHERE `site`=?");
	$sth->execute($db->getSite());
	my $data = $sth->fetchall_arrayref();
	my $currentJs = ($data && @$data) ? $data->[0]->[0] : '';
	# Update and save to database
	my $newJs = &updateLocalJs($currentJs, $config);
	$db->upsert('sites', {
		'site' => $db->getSite(),
		'local_js' => $newJs,
	});
	$db->commit();
} else {
	# Load from file
	my $currentJs = '';
	if (-f $localJsPath) {
		$currentJs = read_file($localJsPath);
	}
	# Update and save to file
	my $newJs = &updateLocalJs($currentJs, $config);
	write_file($localJsPath, $newJs);
}

print "Location: ../local-config.html#saved\n\n";
exit 0;

sub updateLocalJs {
	my ($js, $config) = @_;

	# Build new variable assignments to append
	my $updates = '';

	if (exists $config->{ourTeam}) {
		$js =~ s/^var\s+ourTeam\s*=\s*.*?\n//m;
		if (defined $config->{ourTeam} && $config->{ourTeam} ne '') {
			my $val = $config->{ourTeam};
			$updates .= "var ourTeam = $val\n";
		}
	}
	if (exists $config->{showScoutingComments}) {
		$js =~ s/^var\s+showScoutingComments\s*=\s*.*?\n//m;
		my $val = $config->{showScoutingComments} ? 'true' : 'false';
		$updates .= "var showScoutingComments = $val\n";
	}
	if (exists $config->{showReviewRequest}) {
		$js =~ s/^var\s+showReviewRequest\s*=\s*.*?\n//m;
		my $val = $config->{showReviewRequest} ? 'true' : 'false';
		$updates .= "var showReviewRequest = $val\n";
	}
	if (exists $config->{transferHosts}) {
		$js =~ s/^var\s+transferHosts\s*=\s*\[[\s\S]*?\]\n//m;
		$updates .= "var transferHosts = [\n";
		if (@{$config->{transferHosts}}) {
			foreach my $host (@{$config->{transferHosts}}) {
				$updates .= "\t\"$host\",\n";
			}
			$updates =~ s/,\n$/\n/;  # Remove trailing comma
		}
		$updates .= "]\n";
	}

	# Append updates to the end
	$js .= $updates;

	return $js;
}

1;
