#!/usr/bin/perl

# Unit tests for pm/validate.pm. ParamaterValidatorTest.java checks the same inputs, titles and help
# against the Java copy. Change both together.

use strict;
use warnings;
use FindBin;
use lib "$FindBin::Bin/../../pm";
use Test::More;
use validate;

# Stands in for webutil, whose badRequest prints a response and exits. This one dies with the failure instead.
package StubWebutil {
	sub new { return bless {}, shift }
	sub badRequest {
		my ($self, $title, $help) = @_;
		die {title => $title, help => $help};
	}
}

my $validate = validate->new(StubWebutil->new);

# A readable version of a value for a test name.
sub show {
	my ($value) = @_;
	return 'undef' if (!defined $value);
	$value =~ s/\r/\\r/g;
	$value =~ s/\n/\\n/g;
	return "'$value'";
}

# Calls a validate method and returns its failure, or undef when it passed.
sub failure {
	my ($method, @args) = @_;
	return undef if (eval { $validate->$method(@args); 1 });
	die $@ if (ref $@ ne 'HASH');
	return $@;
}

sub fails {
	my ($title, $help, $method, @args) = @_;
	my $name = "$method(".join(", ", map { show($_) } @args).") fails with $title";
	is_deeply(failure($method, @args), {title => $title, help => $help}, $name);
}

# The value goes first, followed by any further arguments.
sub passes {
	my ($method, @args) = @_;
	is_deeply(failure($method, @args), undef, "$method(".join(", ", map { show($_) } @args).") passes");
}

sub passesEach {
	my ($method, @values) = @_;
	passes($method, $_) foreach (@values);
}

sub malformed {
	my ($method, $title, @values) = @_;
	fails($title, $_, $method, $_) foreach (@values);
}

# A required value: undef and '' are missing, anything else that does not match is malformed.
sub required {
	my ($method, $name, @bad) = @_;
	fails("Missing $name", undef, $method, undef);
	fails("Missing $name", undef, $method, '');
	malformed($method, "Malformed $name", @bad);
}

sub groups {
	my ($method, $value, @expected) = @_;
	is_deeply([$validate->$method($value)], \@expected, "$method(".show($value).") returns its parts");
}

sub alliances {
	my ($header) = @_;
	return "$header\n".join("", map { "$_,101,201,301,1,0,0\n" } 1..8);
}

my $photoTitle = "Photo is not 'data:image/jpeg;base64,'";
my $alliances = alliances("Alliance,Captain,First Pick,Second Pick,Won Quarter-Finals,Won Semi-Finals,Won Finals");

subtest 'season' => sub {
	passesEach('validateSeason', '2026', '2026-27');
	required('validateSeason', 'season', '0', '26', '1999', '2026-1', '2026x', "2026\n");
};

subtest 'ftcSeason' => sub {
	passesEach('validateFtcSeason', '2026-27');
	required('validateFtcSeason', 'season', '0', '2026', '2026-2', "2026-27\n");
};

subtest 'year' => sub {
	passesEach('validateYear', '2026');
	required('validateYear', 'year', '0', '26', '2026-27', "2026\n");
};

subtest 'date' => sub {
	passes('validateDate', '2026-03-01', 'start');
	fails('Missing start', undef, 'validateDate', undef, 'start');
	fails('Missing start', undef, 'validateDate', '', 'start');
	fails('Malformed start', $_, 'validateDate', $_, 'start') foreach ('0', '2026-3-1', '03/01/2026', "2026-03-01\n");
	fails('Malformed end', 'tomorrow', 'validateDate', 'tomorrow', 'end');
};

subtest 'event' => sub {
	passesEach('validateEvent', '2026casj', '2026-27usca-cmp');
	required('validateEvent', 'event ID', '0', '2026', 'casj', '2026ca_sj', "2026casj\n");
};

subtest 'ftcEvent' => sub {
	passesEach('validateFtcEvent', '2026-27usca');
	required('validateFtcEvent', 'event ID', '0', '2026casj', '2026-27', "2026-27usca\n");
};

subtest 'sbEvent' => sub {
	passesEach('validateSbEvent', '2026casj');
	required('validateSbEvent', 'sbevent ID', '0', 'casj', "2026casj\n");
};

subtest 'firstEvent' => sub {
	groups('validateFirstEvent', '2026casj', '2026', 'casj');
	groups('validateFirstEvent', '2026/CASJ', '2026', 'CASJ');
	required('validateFirstEvent', 'first event ID', '0', '2026', '2026//casj', "2026casj\n");
};

subtest 'confirmation' => sub {
	passes('validateConfirmation', '2026casj', '2026casj');
	fails('Confirmation must match the event ID', undef, 'validateConfirmation', '2026casj', $_) foreach (undef, '', '2026other');
};

subtest 'team' => sub {
	ok($validate->isTeam($_), "isTeam(".show($_).")") foreach ('1678', '0');
	ok(!$validate->isTeam($_), "not isTeam(".show($_).")") foreach (undef, '', 'a', '1678-top', "1678\n");
	passesEach('validateTeam', '0', '1678');
	required('validateTeam', 'team', 'a', '-1', "1678\n");
};

subtest 'ourTeam' => sub {
	passesEach('validateOurTeam', undef, '', '0', '99999');
	malformed('validateOurTeam', 'Malformed team', 'abc', "1\n");
	fails('ourTeam must be 0-99999', undef, 'validateOurTeam', $_) foreach ('100000', '99999999999999999999');
};

subtest 'match' => sub {
	passesEach('validateMatch', 'qm1', '1p3', 'pm12');
	required('validateMatch', 'match name', '0', 'qm', '12', 'QM1', "qm1\n");
};

subtest 'fileName' => sub {
	passesEach('validateFileName', '0', 'anything');
	fails('Missing file name', undef, 'validateFileName', $_) foreach (undef, '');
};

subtest 'csvFileName' => sub {
	passesEach('validateCsvFileName', map { "2026casj.$_.csv" } qw(scouting pit subjective event schedule alliances));
	passes('validateCsvFileName', '2026-27usca.scouting.csv');
	required('validateCsvFileName', 'file name', '0', '2026casj.csv', '../2026casj.pit.csv', "2026casj.pit.csv\n");
	# Only the data file types, so that a file name cannot select any other table.
	malformed('validateCsvFileName', 'Malformed file name',
		map { "2026casj.$_.csv" } qw(sites images siteconf apijson other pitx xpit PIT));
};

subtest 'dataCsvFileName' => sub {
	groups('validateDataCsvFileName', '2026casj.pit.csv', '2026', 'casj', 'pit');
	groups('validateDataCsvFileName', '2026-27usca.scouting.csv', '2026-27', 'usca', 'scouting');
	groups('validateDataCsvFileName', '2026combined.scouting.csv', '2026', 'combined', 'scouting');
	required('validateDataCsvFileName', 'file name', '0', '2026casj.other.csv', '2026.pit.csv', "2026casj.pit.csv\n");
};

# Perl only: revisions.cgi and revert.cgi
subtest 'historyFileName' => sub {
	passesEach('validateHistoryFileName', '2026casj.pit.csv', '2026casj.csv', '2026ca.sj.scouting.csv');
	required('validateHistoryFileName', 'file name', '0', '../2026casj.pit.csv', '2026casj;ls.csv', '2026casj.pit.json', "2026casj.pit.csv\n");
};

# Perl only: revisions.cgi and revert.cgi
subtest 'revision' => sub {
	passesEach('validateRevision', undef, '', '0', '12');
	malformed('validateRevision', 'Malformed revision', 'a', '1;ls', '-1', "1\n");
};

subtest 'photoFileName' => sub {
	groups('validatePhotoFileName', '2026/1678.jpg', '2026', '1678', undef);
	groups('validatePhotoFileName', '2026-27/1678-top.jpg', '2026-27', '1678', 'top');
	required('validatePhotoFileName', 'file name', '0', '2026/team.jpg', '1678.jpg', '2026/1678.png', "2026/1678.jpg\n");
};

subtest 'siteConfFileName' => sub {
	groups('validateSiteConfFileName', '2026/stats.json', '2026', 'stats');
	required('validateSiteConfFileName', 'file name', '0', '2026/Stats.json', '2026/a/b.json', "2026/stats.json\n");
};

subtest 'apiFileName' => sub {
	groups('validateApiFileName', '2026casj.schedule.qualification.json', '2026casj', 'schedule.qualification');
	groups('validateApiFileName', '2026.events.json', '2026', 'events');
	required('validateApiFileName', 'file name', '0', '2026casj.json', 'casj.teams.json', "2026casj.teams.json\n");
};

subtest 'importPath' => sub {
	ok($validate->isImportPath($_), "isImportPath(".show($_).")") foreach ('data/2026casj.pit.csv', '/data/2026/1678.jpg', 'data/a.json',
		'/data/2026/2026-27usca.scouting.csv', 'data/2026-27/1678.jpg', '/data/2026-27/1678-top.jpg', map { "data/2026casj.$_.csv" } qw(scouting subjective event schedule alliances));
	ok(!$validate->isImportPath($_), "not isImportPath(".show($_).")") foreach (undef, '', 'data/../x.csv', 'data/2026casj.pit.exe', 'x/a.csv', "data/a.json\n",
		'data/2026casj.sites.csv', 'data/2026casj.images.csv', 'data/2026casj.pitx.csv', 'data/2026casj.x.pit.csv',
		'data/sites.csv', 'data/2026/lovat.csv', 'data/casj.pit.csv', "data/2026casj.pit.csv\n",
		'data/2026-/1678.jpg', 'data/2026-2/1678.jpg', 'data/2026-277/1678.jpg', 'data/2026-27-28/1678.jpg');
};

subtest 'csv' => sub {
	passesEach('validateCsv', "a,b\n");
	fails('Missing CSV', undef, 'validateCsv', $_) foreach (undef, '', '0');
};

subtest 'alliancesCsv' => sub {
	passesEach('validateAlliancesCsv', $alliances, alliances(
		"Alliance,Captain,First Pick,Second Pick,Won Playoffs Round 1,Won Playoffs Round 2,"
		."Won Playoffs Round 3,Won Playoffs Round 4,Won Playoffs Round 5,Won Finals"));
	fails('Missing alliances CSV', undef, 'validateAlliancesCsv', $_) foreach (undef, '', '0');
	(my $crlf = $alliances) =~ s/\n/\r\n/g;
	malformed('validateAlliancesCsv', 'Malformed alliances CSV', "Alliance\n", "$alliances\n", $crlf);
};

subtest 'playoffScheduleCsv' => sub {
	my $header = "Match,R1,R2,R3,B1,B2,B3\n";
	my $csv = $header."qf1,1,2,3,4,5,6\n";
	passesEach('validatePlayoffScheduleCsv', $csv);
	required('validatePlayoffScheduleCsv', 'playoffs CSV', '0', $header, $header."qm1,1,2,3,4,5,6\n", "$csv\n");
};

subtest 'scheduleCsv' => sub {
	my $frc = "Match,R1,R2,R3,B1,B2,B3\nqm1,1,2,3,4,5,6\n";
	my $ftc = "Match,R1,R2,B1,B2\nqm1,1,2,3,4\n";
	passes('validateScheduleCsv', $_, 0) foreach ('', $frc);
	passes('validateScheduleCsv', $_, 1) foreach ('', $ftc);
	fails('Malformed FRC CSV', $_, 'validateScheduleCsv', $_, 0) foreach ('0', $ftc, "$frc\n");
	fails('Malformed FTC CSV', $_, 'validateScheduleCsv', $_, 1) foreach ('0', $frc, "$ftc\n");
};

subtest 'uploadHeaders' => sub {
	passes('validateUploadHeaders', ['event', 'team', 'auto_score']);
	fails('Missing column', 'Expected event CSV heading', 'validateUploadHeaders', ['team']);
	fails('Missing column', 'Expected team CSV heading', 'validateUploadHeaders', ['event']);
	fails('Unexpected CSV heading', 'a b', 'validateUploadHeaders', ['event', 'team', 'a b']);
	fails('Unexpected CSV heading', '', 'validateUploadHeaders', ['event', 'team', '']);
};

subtest 'uploadRow' => sub {
	my $columns = {event => 0, team => 1};
	passes('validateUploadRow', $columns, ['2026casj', '1678']);
	fails("Didn't find a header row starting with 'event' before other data", undef, 'validateUploadRow', undef, ['2026casj']);
	fails('Bad row size', "CSV row size (1) doesn't match heading row size(2)\nevent,team\n2026casj", 'validateUploadRow', $columns, ['2026casj']);
};

subtest 'uploadPhotoFields' => sub {
	groups('uploadPhotoField', '2026/1678', '2026', '1678');
	groups('uploadPhotoField', '2026-27/1678-top', '2026-27', '1678-top');
	groups('uploadPhotoField', $_) foreach ('csv', '2026/1678-side', '2026/1678.jpg', "2026/1678\n");
};

subtest 'photoData' => sub {
	passesEach('validatePhotoData', 'data:image/jpeg;base64,AAAA');
	fails($photoTitle, undef, 'validatePhotoData', undef);
	malformed('validatePhotoData', $photoTitle, '', 'data:image/png;base64,AAAA');
};

subtest 'imageType' => sub {
	passesEach('validateImageType', 'image/jpeg', 'image/png');
	fails('Expected image photo upload', undef, 'validateImageType', undef);
	malformed('validateImageType', 'Expected image photo upload', '', 'text/plain');
};

subtest 'importJson' => sub {
	passes('validateImportJson', 1, undef);
	passes('validateImportJson', 0, '{}');
	fails('Missing json', undef, 'validateImportJson', 0, $_) foreach (undef, '', '0');
};

subtest 'post' => sub {
	passesEach('validatePost', 'POST');
	fails('POST method required', undef, 'validatePost', $_) foreach (undef, '', 'GET', 'post');
};

subtest 'returnPath' => sub {
	passesEach('validateReturnPath', '/', '/event.html', '/event.html#event=2026casj&a=b-c_d');
	required('validateReturnPath', 'return', '0', '//evil.example', 'http://evil.example/', '/event.php', "/\n");
};

subtest 'transferHosts' => sub {
	is_deeply($validate->validateTransferHosts($_), [], "no hosts for ".show($_)) foreach (undef, '', '0', '[]');
	is_deeply($validate->validateTransferHosts('["a.example.com","https://b.example.com:8080/",5]'),
		['a.example.com', 'https://b.example.com:8080/', '5'], 'returns the hosts');
	fails('Invalid transfer hosts format', undef, 'validateTransferHosts', $_) foreach ('nope', ' ', '[] []');
	fails('transferHosts must be an array', undef, 'validateTransferHosts', $_) foreach ('{}', '"a"', 'null');
	fails("Invalid hostname in transferHosts: 'a b'", undef, 'validateTransferHosts', '["a b"]');
	fails("Invalid hostname in transferHosts: '[1]'", undef, 'validateTransferHosts', '[[1]]');
};

subtest 'statsType' => sub {
	passesEach('validateStatsType', 'team', 'stats', 'whiteboard', 'predictor');
	required('validateStatsType', 'type', '0', 'pie', "team\n");
};

sub conf {
	my ($type, $conf, $title, $help) = @_;
	fails($title, $help, 'validateStatsConf', $type, $conf);
}

subtest 'statsConfAccepts' => sub {
	passes('validateStatsConf', 'whiteboard', '["a","b_c"]');
	passes('validateStatsConf', 'predictor', '{"Auto":{"data":["a"]}}');
	passes('validateStatsConf', 'stats', '{"x":{"graph":"bar","data":["a"]}}');
	passes('validateStatsConf', 'team', '{}');
};

subtest 'statsConfFormat' => sub {
	conf('stats', undef, 'Missing conf', undef);
	conf('stats', '', 'Missing conf', undef);
	conf('stats', $_, 'conf not in json format', undef) foreach ('{nope', ' ', '{} {}');
};

subtest 'statsConfWhiteboard' => sub {
	conf('whiteboard', '{}', 'Expected outer array', undef);
	conf('whiteboard', '["a b"]', 'Unexpected stat', 'a b');
	conf('whiteboard', '[null]', 'Unexpected stat', '');
	conf('whiteboard', '[["a"]]', 'Unexpected stat', '["a"]');
};

subtest 'statsConfPredictor' => sub {
	conf('predictor', '[]', 'Expected outer map', undef);
	conf('predictor', '{"s":1}', "Expected :{ following 's'", undef);
	conf('predictor', '{"s":{}}', 'Expected [ following data:', undef);
	conf('predictor', '{"s":{"data":[]}}', 'Empty data array', undef);
	conf('predictor', '{"s":{"data":["a"],"x":1}}', 'Expected only data field', undef);
	conf('predictor', '{"s":{"data":["a b"]}}', 'Unexpected stat', 'a b');
};

subtest 'statsConfGraphs' => sub {
	my $kinds = 'x.graph should be one of bar|boxplot|heatmap|stacked|stacked_percent|timeline';
	conf('stats', '["a"]', 'Expected outer map', undef);
	conf('stats', '{"":{}}', 'Empty graph name', undef);
	conf('stats', '{"x":[]}', "Expected :{ following 'x'", undef);
	conf('stats', '{"x":{}}', 'Expected only graph and data fields', 'x');
	conf('stats', '{"x":{"graph":"pie","data":["a"]}}', $kinds, 'pie');
	conf('stats', '{"x":{"other":1,"data":["a"]}}', $kinds, '');
	conf('stats', '{"x":{"graph":"bar","data":1}}', 'Expected [ following data:', undef);
	conf('stats', '{"x":{"graph":"bar","data":[]}}', 'Empty data array', undef);
	conf('team', '{"x":{"graph":"bar","data":["a b"]}}', 'Unexpected graph field', 'a b');
};

done_testing;
