import json
import tempfile
import unittest
from pathlib import Path

from modcheck.report import Report, changed_share, write_sheet
from PIL import Image

STATE = {'cmd': 'state', 'ok': True, 'lod': {'drawing': True, 'drawn': 433}}
UNDRAWN = {'cmd': 'state', 'ok': True, 'lod': {'drawing': True, 'drawn': 0}}
OFF = {'cmd': 'state', 'ok': True, 'lod': {'drawing': False, 'drawn': 433}}
SHOT = {'cmd': 'screenshot high', 'ok': True}
QUIT = {'cmd': 'quit', 'ok': True}


class ReportTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def report(self, log, *replies, **options):
        (self.folder / 'latest.log').write_text(log, 'utf-8')
        (self.folder / 'outbox.jsonl').write_text('\n'.join(map(json.dumps, replies)), 'utf-8')
        return Report(self.folder, **options)

    def test_a_clean_run(self):
        report = self.report('\t- fog 1.11.0\n', STATE, SHOT, QUIT, mod_ids={'fog': 'Fog-1.jar'})
        self.assertEqual([], report.problems)
        self.assertEqual({'high': 433}, report.drawn)

    def test_a_mod_that_did_not_load_is_a_problem(self):
        # Another mod's id that holds it is not the mod.
        report = self.report('\t- fog-lib 1.0\n\t- my_fog 2.0\n', STATE, QUIT, mod_ids={'fog': 'Fog-1.jar'})
        self.assertEqual(['not named in the log: fog'], report.problems)

    def test_forge_names_its_mods_in_the_debug_log(self):
        (self.folder / 'debug.log').write_text('Found mod file with {fog} mods\n', 'utf-8')
        self.assertEqual([], self.report('', STATE, QUIT, mod_ids={'fog': 'Fog-1.jar'}).problems)

    def test_a_forge_production_client_names_the_jars(self):
        log = '[main/INFO]: Found mod file Fog-1.jar of type MOD with provider {mods folder}\n'
        self.assertEqual([], self.report(log, STATE, QUIT, mod_ids={'fog': 'Fog-1.jar'}).problems)
        self.assertEqual(['not named in the log: fog'],
                         self.report(log, STATE, QUIT, mod_ids={'fog': 'Fog-1.jar.old'}).problems)

    def test_the_same_error_at_other_coordinates_is_one(self):
        report = self.report('[10:00:00] [main/ERROR] at [12, -4]\n[10:00:01] [main/ERROR] at [3, 40]\n', STATE, QUIT)
        self.assertEqual([2], list(report.errors.values()))

    def test_a_scene_cut_short_is_a_problem(self):
        self.assertEqual(['the scene did not reach its end'], self.report('', STATE).problems)

    def test_a_run_that_drew_no_lod_is_a_problem(self):
        for states in ((), (UNDRAWN,), (OFF,)):
            with self.subTest(states):
                self.assertEqual(['no `state` of the scene saw an LOD drawn'],
                                 self.report('', *states, QUIT).problems)

    def test_a_crash_of_the_server_is_a_problem(self):
        (self.folder / 'server.log').write_text('[10:00:00] [main/ERROR] Crash report saved to x\n', 'utf-8')
        report = self.report('', STATE, QUIT)
        self.assertEqual((['the game crashed'], 1), (report.problems, sum(report.errors.values())))

    def test_no_log_is_a_problem(self):
        self.assertEqual(['no game log'], Report(self.folder).problems)

    def test_a_failed_command_is_a_problem_and_an_unsettled_wait_is_not(self):
        report = self.report('', {'cmd': 'wait stable 60 3', 'ok': False}, {'cmd': 'command fog toggle', 'ok': False},
                             STATE, QUIT)
        self.assertEqual(['failed commands: command fog toggle'], report.problems)
        self.assertEqual(1, report.unsettled)

    def test_errors_and_mixin_failures_are_counted(self):
        report = self.report('[10:00:00] [main/ERROR] (Farfield) broken\n[10:00:01] [main/ERROR] (other) x\n'
                             '[10:00:02] [main/WARN] Mixin apply failed farfield.mixins.json\n', STATE, QUIT)
        self.assertEqual((2, 1, 1), (sum(report.errors.values()), report.farfield_errors, report.mixin_failures))
        self.assertEqual(['1 mixin failure lines'], report.problems)

    def test_a_shot_without_its_own_state_has_no_count(self):
        report = self.report('', STATE, SHOT, {'cmd': 'screenshot low', 'ok': True}, QUIT)
        self.assertEqual({'high': 433, 'low': None}, report.drawn)

    def test_a_half_written_reply_is_left_out(self):
        (self.folder / 'latest.log').write_text('', 'utf-8')
        (self.folder / 'outbox.jsonl').write_text(f'{json.dumps(STATE)}\n{json.dumps(QUIT)}\n{{"cmd":"sta', 'utf-8')
        self.assertEqual([], Report(self.folder).problems)

    def test_the_share_of_pixels_that_differ(self):
        first, second = Image.new('RGB', (10, 10)), Image.new('RGB', (10, 10))
        for x in range(5):
            second.putpixel((x, 0), (255, 255, 255))
        second.putpixel((9, 9), (4, 4, 4))  # under the threshold
        first.save(self.folder / 'a.png')
        second.save(self.folder / 'b.png')
        self.assertAlmostEqual(0.05, changed_share(self.folder / 'a.png', self.folder / 'b.png'))

    def test_the_sheet_has_a_row_per_run_and_a_column_per_shot(self):
        for run, shots in {'fabric-26.3': ('high', 'low'), 'forge-1.20.1': ('high',)}.items():
            (self.folder / run).mkdir()
            for shot in shots:
                Image.new('RGB', (32, 18)).save(self.folder / run / f'{shot}.png')
        runs = [self.folder / 'fabric-26.3', self.folder / 'forge-1.20.1']
        with Image.open(write_sheet(runs, self.folder / 'sheet.png', width=160)) as sheet:
            self.assertEqual((320, 2 * (90 + 14)), sheet.size)


if __name__ == '__main__':
    unittest.main()
