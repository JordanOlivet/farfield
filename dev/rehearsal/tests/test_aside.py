import tempfile
import unittest
from pathlib import Path
from unittest import mock

from modcheck.aside import Aside


class AsideTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.game = Path(folder.name, 'game')
        self.backup = Path(folder.name, 'backup')
        (self.game / 'config').mkdir(parents=True)
        (self.game / 'config/a.json').write_text('mine')
        (self.game / 'options.txt').write_bytes(b'fov:0.5\r\n')
        self.aside = Aside(self.backup, retry_seconds=0)
        self.aside.start()

    def state(self):
        return {p.relative_to(self.game).as_posix(): p.read_bytes() for p in self.game.rglob('*') if p.is_file()}

    def play(self, aside):
        for name in ('config', 'options.txt', 'mods'):
            aside.take(self.game / name)
        (self.game / 'config').mkdir()
        (self.game / 'config/a.json').write_text('the run')
        (self.game / 'config/b.json').write_text('the run')
        (self.game / 'options.txt').write_text('fov:1.0')
        (self.game / 'mods').mkdir()
        (self.game / 'mods/other.jar').write_text('jar')

    def test_everything_is_put_back_as_it_was(self):
        before = self.state()
        self.play(self.aside)
        self.aside.restore()
        self.assertEqual(before, self.state())
        self.assertFalse((self.game / 'mods').exists())
        self.assertFalse(self.backup.exists())

    def test_a_killed_run_is_put_back_from_its_manifest(self):
        before = self.state()
        self.play(self.aside)
        Aside.load(self.backup).restore()
        self.assertEqual(before, self.state())

    def test_a_file_whose_move_never_happened_stays(self):
        before = self.state()
        with mock.patch.object(Path, 'rename', side_effect=KeyboardInterrupt), self.assertRaises(KeyboardInterrupt):
            self.aside.take(self.game / 'options.txt')
        Aside.load(self.backup).restore()
        self.assertEqual(before, self.state())

    def test_a_restore_that_stopped_halfway_can_run_again(self):
        before = self.state()
        self.play(self.aside)
        rename, calls = Path.rename, []

        def fails_the_second_time(path, target):
            calls.append(path)
            if len(calls) == 2:
                raise PermissionError('held by the game')
            return rename(path, target)

        with mock.patch.object(Path, 'rename', fails_the_second_time), self.assertRaises(PermissionError):
            self.aside.restore()
        Aside.load(self.backup, retry_seconds=0).restore()
        self.assertEqual(before, self.state())

    def test_a_second_run_refuses_to_start_over_a_backup(self):
        with self.assertRaises(FileExistsError):
            Aside(self.backup).start()


if __name__ == '__main__':
    unittest.main()
