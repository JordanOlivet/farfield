import importlib.util
import io
import json
import unittest
import zipfile
from pathlib import Path

SPEC = importlib.util.spec_from_file_location('fetch_mods', Path(__file__).parents[1] / 'fetch-mods.py')
fetch_mods = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(fetch_mods)


def jar(**files):
    data = io.BytesIO()
    with zipfile.ZipFile(data, 'w') as archive:
        for name, text in files.items():
            archive.writestr({'toml': 'META-INF/neoforge.mods.toml', 'fabric': 'fabric.mod.json', 'other': 'a.txt'}[name],
                             text)
    return data.getvalue()


def version(number, kind, date):
    return {'version_number': number, 'version_type': kind, 'date_published': date}


class FetchModsTest(unittest.TestCase):
    def test_latest_is_the_newest_release_or_the_newest_of_all(self):
        old, new = version('1', 'release', '2026-01-01'), version('2', 'release', '2026-02-01')
        beta = version('3', 'beta', '2026-03-01')
        self.assertEqual(new, fetch_mods.pick([old, beta, new], 'latest'))
        self.assertEqual(beta, fetch_mods.pick([beta], 'latest'))
        self.assertIsNone(fetch_mods.pick([], 'latest'))
        self.assertEqual(old, fetch_mods.pick([new, old], '1'))

    def test_only_what_is_required_is_a_requirement(self):
        toml = ('[[dependencies.a]]\nmodId="yacl"\ntype="required"\nversionRange="[3,)"\n'
                '[[dependencies.a]]\nmodId="sodium"\ntype="optional"\n')
        self.assertEqual(['yacl [3,)'], fetch_mods.requirements(jar(toml=toml), 'neoforge'))
        self.assertEqual(['mru *'], fetch_mods.requirements(jar(fabric=json.dumps({'depends': {'mru': '*'}})), 'fabric'))

    def test_the_logo_key_goes_and_the_rest_stays(self):
        data, removed = fetch_mods.without_logo(jar(toml='a="1"\nlogoFile="x.png"\nb="2"\n', other='logoFile=kept'))
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            self.assertEqual((1, b'a="1"\nb="2"\n', b'logoFile=kept'),
                             (removed, archive.read('META-INF/neoforge.mods.toml'), archive.read('a.txt')))

    def test_a_jar_without_the_key_is_not_rewritten(self):
        data = io.BytesIO(jar(toml='a="1"\n'))
        with zipfile.ZipFile(data, 'a') as archive:
            archive.comment = b'a rewrite would lose this'
        original = data.getvalue()
        self.assertEqual((original, 0), fetch_mods.without_logo(original))


if __name__ == '__main__':
    unittest.main()
