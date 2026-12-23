"""A loader and a Minecraft version, and what a kit folder gives them."""
import json
import re
import tomllib
import zipfile
from dataclasses import dataclass
from pathlib import Path

LOADERS = ('fabric', 'neoforge', 'forge')


@dataclass(frozen=True)
class Pair:
    loader: str
    mc: str

    @classmethod
    def parse(cls, text):
        loader, _, mc = text.partition(':')
        if loader not in LOADERS or not re.fullmatch(r'\d+(\.\d+)+', mc):
            raise ValueError(f'{text!r} is not <loader>:<minecraft version>, for example fabric:1.21.1')
        return cls(loader, mc)

    @property
    def name(self):
        return f'{self.loader}-{self.mc}'

    def client_dir(self, root):
        """The dev client's run dir, as the loaders' build.gradle name it."""
        if self.loader == 'fabric':
            return Path(root, 'fabric/runs', *self._version_folder(), 'client')
        if self == Pair('neoforge', '1.21.1'):
            return Path(root, 'neoforge/run')
        return Path(root, self.loader, 'runs', self.mc, 'run')

    def server_dir(self, root):
        if self.loader == 'neoforge':
            raise ValueError('a NeoForge dev server and client share one run dir: no server run on NeoForge')
        return Path(root, self.loader, 'runs', *self._version_folder(), 'server')

    def _version_folder(self):
        return () if self == Pair('fabric', '1.21.1') else (self.mc,)


class Kit:
    """<kit>/<loader>-<mc>/: mods/*.jar, config/, shaderpacks/, versions.properties."""

    def __init__(self, folder, pair):
        self.folder = Path(folder, pair.name) if folder else None
        if self.folder and not self.folder.is_dir():
            raise FileNotFoundError(f'the kit has no folder {self.folder}')

    @property
    def mods(self):
        return sorted((self.folder / 'mods').glob('*.jar')) if self.folder else []

    def part(self, name):
        """The folder of that name, or None."""
        part = self.folder / name if self.folder else None
        return part if part and part.is_dir() else None

    @property
    def versions(self):
        file = self.folder / 'versions.properties' if self.folder else None
        return read_properties(file.read_text('utf-8')) if file and file.exists() else {}

    def mod_ids(self, loader):
        """The name of its jar for each mod id."""
        found = {jar.name: mod_ids(jar, loader) for jar in self.mods}
        if found and not any(found.values()):
            raise ValueError(f'no jar of {self.folder} holds a mod for {loader}')
        for name, ids in found.items():
            if not ids:
                print(f'warning: {name} holds no mod for {loader}: a library, or a jar of another loader')
        return {mod_id: name for name, ids in found.items() for mod_id in ids}


def mod_ids(jar, loader):
    """The ids a jar declares for the loader, its nested jars left out; none for a plain library."""
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        if loader == 'fabric' and 'fabric.mod.json' in names:
            # Some mods ship raw line breaks in their description.
            return [json.loads(archive.read('fabric.mod.json').decode('utf-8-sig'), strict=False)['id']]
        for toml in ('META-INF/neoforge.mods.toml', 'META-INF/mods.toml'):
            if toml in names and loader in ('forge', 'neoforge') and (loader == 'neoforge' or toml.endswith('/mods.toml')):
                mods = tomllib.loads(archive.read(toml).decode('utf-8-sig')).get('mods', [])
                return [mod['modId'] for mod in mods]
    return []


def read_properties(text):
    pairs = (line.split('=', 1) for line in text.splitlines() if '=' in line and not line.lstrip().startswith('#'))
    return {key.strip(): value.strip() for key, value in pairs}


def with_keys(text, values, separator):
    """The text of a key and value file with the values set: in their line, or in a new one."""
    lines, left = text.splitlines(), dict(values)
    for index, line in enumerate(lines):
        key = line.split(separator, 1)[0]
        if separator in line and key in left:
            lines[index] = f'{key}{separator}{left.pop(key)}'
    lines += [f'{key}{separator}{value}' for key, value in left.items()]
    return '\n'.join(lines) + '\n'


def split_versions(wanted, version_file_text):
    """A kit's versions, split into the keys of versions/<mc>.properties and Gradle's -P ones.

    -Pneoforge_version reaches the nodes of every Minecraft version, and the others refuse it.
    """
    known = read_properties(version_file_text)
    return ({key: value for key, value in wanted.items() if key in known},
            {key: value for key, value in wanted.items() if key not in known})
