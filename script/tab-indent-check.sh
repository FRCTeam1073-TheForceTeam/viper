#!/bin/bash

set -e

files="$@"
if [ $# -eq 0 ]
then
	files=`git ls-files`
fi

status=0

# The only space allowed in indentation is the single one that lines up the asterisks of a block comment.
tabs_then_space=$'^\t+ ($|[^*])'
starts_with_space='^ ($|[^*])'

for file in $files
do
	if [ -f "$file" ]
	then
		if echo $file | grep -vEq '(\.(yaml|yml|svg|md|png|jpg|json|lock|metadata)$)|jquery|\.min\.' && grep -Eq -e "$tabs_then_space" -e "$starts_with_space" "$file"
		then
			grep -EHn -e "$tabs_then_space" -e "$starts_with_space" "$file"
			status=1
		fi
	fi
done

if [ $status -ne 0 ]
then
	echo "ERROR: found spaces used as indentation"
fi

exit $status
