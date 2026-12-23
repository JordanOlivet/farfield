"""Downloads mods for a test run from Modrinth, each checked against its
sha512, into a folder of runs/ (gitignored): the mods a production check
needs beside Farfield (dev/rehearsal/prod-client.sh), or a kit's
(dev/rehearsal/mod-check.py).

    python -I dev/rehearsal/fetch-mods.py [--strip-logo] <game version> <out dir> <slug>=<version number>=<loader> ...

    python -I dev/rehearsal/fetch-mods.py 1.20.1 runs/test-mods-1.20.1/forge \
        embeddium=0.3.31+mc1.20.1=forge oculus=1.20.1-1.8.0=forge

`latest` as the version number takes the newest release, or the newest version
of a mod without one. A number that does not exist prints the ones Modrinth
has. What each jar needs is printed: a mod left out stops the game at its start.

--strip-logo removes the logoFile key from the NeoForge jars, in these test
copies only: NeoForge 26.2 and later stop on a warning screen when a jar has it.
"""
import hashlib
import io
import json
import os
import re
import sys
import tomllib
import urllib.parse
import urllib.request
import zipfile

HEADERS = {'User-Agent': 'mod-dev-test-fetch/1.0'}
NEOFORGE_TOML = 'META-INF/neoforge.mods.toml'


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=HEADERS), timeout=60).read()


def pick(versions, number):
    """The version asked for, or None."""
    if number == 'latest':
        releases = [v for v in versions if v['version_type'] == 'release']
        return max(releases or versions, key=lambda v: v['date_published'], default=None)
    return next((v for v in versions if v['version_number'] == number), None)


def requirements(data, loader):
    """What a jar says it needs, as `id range` texts."""
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        names = jar.namelist()
        if loader == 'fabric' and 'fabric.mod.json' in names:
            # Some mods ship raw line breaks in their description.
            depends = json.loads(jar.read('fabric.mod.json').decode('utf-8-sig'), strict=False).get('depends', {})
            return [f'{mod} {wanted}' for mod, wanted in depends.items()]
        for toml in (NEOFORGE_TOML, 'META-INF/mods.toml'):
            if toml in names:
                blocks = tomllib.loads(jar.read(toml).decode('utf-8-sig')).get('dependencies', {}).values()
                return [f"{d['modId']} {d.get('versionRange', '')}".strip() for block in blocks for d in block
                        if d.get('type', 'required') == 'required' and d.get('mandatory', True)]
    return []


def without_logo(data):
    """The jar without its logoFile keys, and how many went."""
    removed, result = 0, io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as source, zipfile.ZipFile(result, 'w', zipfile.ZIP_DEFLATED) as target:
        for item in source.infolist():
            content = source.read(item)
            if item.filename == NEOFORGE_TOML:
                content, removed = re.subn(rb'(?m)^\s*logoFile\s*=.*(\r?\n|$)', b'', content)
            target.writestr(item, content)
    return (result.getvalue(), removed) if removed else (data, 0)


def main():
    arguments = sys.argv[1:]
    strip_logo = '--strip-logo' in arguments
    if strip_logo:
        arguments.remove('--strip-logo')
    if len(arguments) < 3:
        sys.exit(__doc__)
    game, out = arguments[0], arguments[1]
    os.makedirs(out, exist_ok=True)
    failed = False
    for spec in arguments[2:]:
        slug, number, loader = spec.split('=')
        query = urllib.parse.urlencode({'loaders': json.dumps([loader]), 'game_versions': json.dumps([game])})
        versions = json.loads(get(f'https://api.modrinth.com/v2/project/{slug}/version?{query}'))
        version = pick(versions, number)
        if version is None:
            print(f'{slug}: no version {number} for {loader}; Modrinth has',
                  [v['version_number'] for v in versions][:12])
            failed = True
            continue
        files = version['files']
        file = next((f for f in files if f.get('primary')), files[0])
        data = get(file['url'])
        if hashlib.sha512(data).hexdigest() != file['hashes']['sha512']:
            print(f'{slug}: sha512 mismatch, not written')
            failed = True
            continue
        print(f"{slug}: {file['filename']} ({len(data) // 1024} KB), sha512 checked")
        print('    needs', ', '.join(requirements(data, loader)) or 'nothing')
        if strip_logo:
            data, removed = without_logo(data)
            if removed:
                print('    logoFile removed from this test copy')
        with open(os.path.join(out, os.path.basename(file['filename'])), 'wb') as f:
            f.write(data)
    sys.exit(1 if failed else 0)


if __name__ == '__main__':
    main()
