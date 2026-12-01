#!/usr/bin/env python3
"""Collect actual build outputs with hashes; never treat a missing installer as a build."""
import argparse
import glob
import hashlib
import json
import pathlib
import re
import shutil

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('platform', choices=['android', 'linux-x64', 'windows-x64', 'macos-x64', 'macos-arm64'])
parser.add_argument('commit')
parser.add_argument('patterns', nargs='+')
args = parser.parse_args()
assert re.fullmatch(r'[0-9a-f]{40}', args.commit), 'Supply the full source commit'
files = []
for pattern in args.patterns:
    matches = sorted(pathlib.Path(p) for p in glob.glob(pattern) if pathlib.Path(p).is_file())
    assert matches, f'No package was built for {pattern}'
    files.extend(matches)
assert len({p.name for p in files}) == len(files), 'Package filenames must be distinct'
out = pathlib.Path('dist/cross-platform') / args.platform
out.mkdir(parents=True, exist_ok=True)
entries = []
for source in files:
    assert source.stat().st_size > 0, f'Empty package: {source}'
    target = out / source.name
    shutil.copy2(source, target)
    digest = hashlib.sha256()
    with target.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    entries.append({'file': target.name, 'bytes': target.stat().st_size, 'sha256': digest.hexdigest()})
manifest = {'platform': args.platform, 'sourceCommit': args.commit, 'productionSigned': False,
            'signing': 'local development debug key' if args.platform == 'android' else 'no production code signing or notarization',
            'physicalInstallationTested': False, 'packages': entries}
(out / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
print(json.dumps(manifest, indent=2))
