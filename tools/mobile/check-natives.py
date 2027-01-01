"""Fails the build when a Java native method has no exported function: provided.txt, then the Java files."""
import pathlib
import re
import sys

provided = set(pathlib.Path(sys.argv[1]).read_text().split())
wanted = ['Java_org_smsunified_mobile_%s_%s' % (path.stem, name) for path in map(pathlib.Path, sys.argv[2:])
          for name in re.findall(r'\bnative\s+[\w\[\]]+\s+(\w+)\s*\(', path.read_text(encoding='utf-8'))]
missing = [name for name in wanted if name not in provided]
if missing:
    sys.exit('native methods missing from the libraries: ' + ' '.join(missing))
print(len(wanted), 'native methods: all found')
