import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from modcheck.pair import Kit, Pair, mod_ids, split_versions, with_keys


class PairTest(unittest.TestCase):
    def test_run_dirs_are_those_of_the_build_files(self):
        dirs = {text: Pair.parse(text).client_dir('').as_posix()
                for text in ('neoforge:1.21.1', 'neoforge:26.3', 'fabric:1.21.1', 'fabric:26.3', 'forge:1.20.1')}
        self.assertEqual({'neoforge:1.21.1': 'neoforge/run', 'neoforge:26.3': 'neoforge/runs/26.3/run',
                          'fabric:1.21.1': 'fabric/runs/client', 'fabric:26.3': 'fabric/runs/26.3/client',
                          'forge:1.20.1': 'forge/runs/1.20.1/run'}, dirs)
        self.assertEqual('fabric/runs/server', Pair('fabric', '1.21.1').server_dir('').as_posix())
        self.assertEqual('forge/runs/1.20.1/server', Pair('forge', '1.20.1').server_dir('').as_posix())

    def test_a_neoforge_server_is_refused(self):
        with self.assertRaises(ValueError):
            Pair('neoforge', '26.3').server_dir('')

    def test_what_is_not_a_pair_is_refused(self):
        for text in ('quilt:1.21.1', 'fabric', 'fabric:', 'fabric:../..'):
            with self.subTest(text), self.assertRaises(ValueError):
                Pair.parse(text)

    def test_keys_are_set_in_place_or_added(self):
        text = '# fog=old\nfog=false\nfog_distance=512\n'
        self.assertEqual('# fog=old\nfog=true\nfog_distance=512\nlogs=true\n',
                         with_keys(text, {'fog': 'true', 'logs': 'true'}, '='))

    def test_only_the_keys_of_the_versions_file_go_in_it(self):
        in_file, arguments = split_versions({'neoforge_version': '2', 'fabric_loader_version': '3'},
                                            '# NeoForge\nneoforge_version=1\n')
        self.assertEqual(({'neoforge_version': '2'}, {'fabric_loader_version': '3'}), (in_file, arguments))


class KitTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def jar(self, **files):
        path = self.folder / 'mod.jar'
        with zipfile.ZipFile(path, 'w') as jar:
            for name, text in files.items():
                jar.writestr({'fabric': 'fabric.mod.json', 'neoforge': 'META-INF/neoforge.mods.toml',
                              'forge': 'META-INF/mods.toml'}[name], text)
        return path

    def test_the_ids_are_those_of_the_loader(self):
        jar = self.jar(fabric=json.dumps({'id': 'on_fabric'}), neoforge='[[mods]]\nmodId="on_neoforge"\n',
                       forge='[[mods]]\nmodId="on_forge"\n')
        self.assertEqual([['on_fabric'], ['on_neoforge'], ['on_forge']],
                         [mod_ids(jar, loader) for loader in ('fabric', 'neoforge', 'forge')])

    def test_a_raw_line_break_in_a_description_is_read(self):
        self.assertEqual(['a'], mod_ids(self.jar(fabric='{"id":"a","description":"one\ntwo"}'), 'fabric'))

    def test_a_jar_of_another_loader_gives_no_id(self):
        for loader, other in {'fabric': 'neoforge', 'neoforge': 'fabric', 'forge': 'neoforge'}.items():
            jar = self.jar(**{other: '{"id":"a"}' if other == 'fabric' else '[[mods]]\nmodId="a"\n'})
            with self.subTest(loader):
                self.assertEqual([], mod_ids(jar, loader))

    def test_a_kit_may_hold_a_library_but_not_only_that(self):
        mods = self.folder / 'fabric-1.21.1/mods'
        mods.mkdir(parents=True)
        self.jar(neoforge='[[mods]]\nmodId="a"\n').rename(mods / 'library.jar')
        kit = Kit(self.folder, Pair('fabric', '1.21.1'))
        with self.assertRaises(ValueError):
            kit.mod_ids('fabric')
        self.jar(fabric='{"id":"a"}').rename(mods / 'mod.jar')
        self.assertEqual({'a': 'mod.jar'}, kit.mod_ids('fabric'))

    def test_a_kit_without_the_pair_is_refused(self):
        with self.assertRaises(FileNotFoundError):
            Kit(self.folder, Pair('fabric', '1.21.1'))

    def test_no_kit_gives_nothing(self):
        kit = Kit(None, Pair('fabric', '1.21.1'))
        self.assertEqual(([], None, {}, {}), (kit.mods, kit.part('config'), kit.versions, kit.mod_ids('fabric')))


if __name__ == '__main__':
    unittest.main()
