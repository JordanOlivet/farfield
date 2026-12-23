import contextlib
import io
import os
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

from modcheck import launch
from modcheck.pair import Kit, Pair

VERSIONS = '# Minecraft 26.3\r\nneoforge_version=1\r\n'


class DevClientTest(unittest.TestCase):
    """The run dir around a run, the game itself replaced."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name, 'checkout')
        self.game = self.root / 'neoforge/runs/26.3/run'
        self.kit = Path(folder.name, 'kit')
        self.write(self.root / 'versions/26.3.properties', VERSIONS)
        self.write(self.root / 'dev/client/options.txt', 'renderDistance:32\nsoundCategory_master:0.0\n')
        self.write(self.root / 'dev/client/saves/farfield-test/level.dat', 'template')
        self.write(self.game / 'saves/explored/level.dat', 'explored')
        self.write(self.game / 'saves/explored/session.lock', '')
        self.write(self.game / 'options.txt', 'renderDistance:12\n')
        self.write(self.game / 'config/farfield-client.properties', 'fog=false\n')
        self.write(self.game / 'mods/sodium.jar_disabled', '')
        self.write(self.kit / 'neoforge-26.3/mods/other.jar', '')
        self.write(self.kit / 'neoforge-26.3/config/other.json', '{}')
        self.write(self.kit / 'neoforge-26.3/shaderpacks/pack.zip', '')
        self.write(self.kit / 'neoforge-26.3/versions.properties', 'neoforge_version=2\nfabric_loader_version=3\n')
        self.scene = self.write(Path(folder.name, 'scene.cmd'), 'state\nquit\n')
        self.out = Path(folder.name, 'out')
        self.out.mkdir()

    def write(self, file, text):
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, 'utf-8', newline='')
        return file

    def run_with(self, play, **values):
        pair = Pair('neoforge', '26.3')
        run = launch.Run(self.root, pair, self.scene, self.out, Kit(self.kit, pair), **values)
        with mock.patch.object(launch, 'play', play):
            launch.dev_client(run)

    def state(self):
        return {p.relative_to(self.root).as_posix(): p.read_bytes() for p in self.root.rglob('*') if p.is_file()}

    def test_the_game_starts_from_the_kit_and_the_template(self):
        seen = {}

        def play(_run, game, arguments, scene):
            self.assertTrue((game / 'shaderpacks/pack.zip').exists())
            seen.update(arguments=arguments, scene=scene.read_text(), world=(game / 'saves/mod-check/level.dat').read_text(),
                        mods=[p.name for p in (game / 'mods').iterdir()], options=(game / 'options.txt').read_text(),
                        config=sorted(p.name for p in (game / 'config').iterdir()),
                        settings=(game / 'config/farfield-client.properties').read_text(),
                        versions=(self.root / 'versions/26.3.properties').read_text())

        self.run_with(play, options={'fov': '0.0'})
        self.assertEqual(['-Pfabric_loader_version=3', '-PquickPlay=mod-check'], seen['arguments'])
        self.assertEqual(('state\nquit\n', 'template', ['other.jar']), (seen['scene'], seen['world'], seen['mods']))
        self.assertEqual('renderDistance:8\nsoundCategory_master:0.0\noverrideWidth:0\noverrideHeight:0\nfov:0.0\n',
                         seen['options'])
        self.assertEqual(['farfield-client.properties', 'other.json'], seen['config'])
        self.assertEqual('performance_logs=true\nfog=true\nfog_distance=4096\n', seen['settings'])
        self.assertIn('neoforge_version=2', seen['versions'])

    def test_the_checkout_is_as_before_after_a_failure(self):
        before = self.state()

        def play(_run, game, _arguments, _scene):
            (game / 'config/made-by-the-mod.json').write_text('')
            raise launch.RunFailed('the game crashed')

        with self.assertRaises(launch.RunFailed):
            self.run_with(play)
        self.assertEqual(before, self.state())

    def test_a_missing_world_leaves_the_checkout_alone(self):
        before = self.state()
        with self.assertRaises(launch.RunFailed):
            self.run_with(mock.Mock(side_effect=AssertionError('launched')), world='nowhere')
        self.assertEqual(before, self.state())

    def test_a_save_is_named_and_its_lock_left(self):
        def play(_run, game, _arguments, _scene):
            self.assertEqual(['level.dat'], [p.name for p in (game / 'saves/mod-check').iterdir()])
            self.assertEqual('explored', (game / 'saves/mod-check/level.dat').read_text())

        self.run_with(play, world='explored')

    def test_what_a_mod_leaves_is_named(self):
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            self.run_with(lambda _run, game, _arguments, _scene: (game / 'mru').mkdir())
        self.assertIn('left there: mru\n', said.getvalue())

    def test_a_new_world_is_made_by_the_scene(self):
        def play(_run, _game, arguments, scene):
            self.assertNotIn('-PquickPlay=mod-check', arguments)
            self.assertEqual('world mod-check create 12345\nstate\nquit\n', scene.read_text())

        self.run_with(play, seed='12345')


class EndGameTest(unittest.TestCase):
    """No process may outlive a run: it would work on the files put back."""

    def end(self, failure, process):
        run = mock.Mock()
        run.rehearsal_dir.return_value = Path('rehearsal')
        with mock.patch.object(launch.subprocess, 'call') as call:
            launch.end_game(run, Path('game'), process, 12.5, failure)
        return [c.args[0][0] for c in call.call_args_list]

    def test_a_game_that_quit_is_only_waited_for(self):
        self.assertEqual([], self.end(None, mock.Mock()))

    def test_a_failed_run_ends_its_gradle_then_its_game(self):
        process = mock.Mock()
        process.poll.return_value = None
        self.assertEqual(['taskkill', 'powershell'], self.end('the client ended', process))

    def test_a_game_is_looked_for_when_gradle_is_already_gone(self):
        process = mock.Mock()
        process.poll.return_value = 1
        self.assertEqual(['powershell'], self.end('BUILD FAILED', process))

    def test_a_server_is_looked_for_when_its_gradle_is_gone(self):
        with tempfile.TemporaryDirectory() as folder:
            server = launch.DevServer(mock.Mock(out=Path(folder)), Path(folder), [])
            server.process, server.log, server.started = mock.Mock(), mock.Mock(), 12.5
            server.process.poll.return_value = 1
            with mock.patch.object(launch, 'close_game') as close:
                server.__exit__()
            close.assert_called_once()

    @unittest.skipUnless(os.name == 'nt', "Windows' process trees")
    def test_the_scene_s_script_is_really_gone(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / 'scripts').mkdir()
            (root / 'scripts/run-commands.sh').write_text(
                'cd "$1"\nfor i in $(seq 60); do echo $i > beat; sleep 0.1; done\n', newline='\n')
            run = mock.Mock(root=root, timeout=1)
            run.rehearsal_dir.return_value = root
            process = launch.start_scene(run, root, root / 'scene.cmd')
            deadline = time.monotonic() + 20
            while not (root / 'beat').exists() and time.monotonic() < deadline:
                time.sleep(0.05)
            launch.kill_tree(process)
            time.sleep(0.5)
            last = (root / 'beat').read_text()
            time.sleep(0.5)
            self.assertEqual(last, (root / 'beat').read_text())

    def test_a_second_run_on_the_machine_is_refused(self):
        # A port of this test's own: a real run may hold the tool's.
        with launch.socket.socket() as free:
            free.bind(('127.0.0.1', 0))
            port = free.getsockname()[1]
        with mock.patch.object(launch, 'LOCK_PORT', port), launch.lock(), self.assertRaises(launch.RunFailed):
            launch.lock()


class FollowTest(unittest.TestCase):
    def follow(self, log, client_ended=False, commands_exit=None):
        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder, 'gradle.log')
            file.write_text(log)
            commands = mock.Mock(returncode=commands_exit)
            commands.poll.return_value = commands_exit
            client = mock.Mock()
            client.poll.return_value = 1 if client_ended else None
            clock = iter(range(0, 1000, 5))
            # A wait that never ends fails here, where a plain mock would loop and record calls for ever.
            with mock.patch.object(launch.time, 'sleep', side_effect=[None] * 20), \
                    mock.patch.object(launch.time, 'monotonic', lambda: next(clock)):
                return launch.follow(client, commands, file)

    def test_a_scene_that_ended(self):
        self.assertIsNone(self.follow('', commands_exit=0))
        self.assertEqual('run-commands.sh exit 2', self.follow('', commands_exit=2))

    def test_a_loader_dialog_ends_the_wait(self):
        self.assertEqual('Incompatible mods found', self.follow('[main/ERROR]: Incompatible mods found!'))

    def test_a_client_that_left_ends_the_wait(self):
        self.assertEqual('the client ended before the scene did', self.follow('', client_ended=True))


if __name__ == '__main__':
    unittest.main()
